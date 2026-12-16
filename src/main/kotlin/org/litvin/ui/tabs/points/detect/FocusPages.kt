package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.ResultFormat
import org.litvin.i18n.tr
import org.litvin.points.PointV1
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Graphics
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingConstants

// Option B of the wizard redesign ("Focus card", the user, 2026-12-16): the cards of the steps 0, 1 and 3 to 5 of the
// release wizard ([RoughWizard]). The wizard gives the state and the buttons; these functions make the parts. The step
// row of the lab wizard and its pages stay in WizardPages.

/** The texts of the focus pages. */
internal object FocusTexts {
    fun step(n: Int, count: Int) = tr("detect.focus.step", "n" to n, "count" to count)
    fun next(step: String) = tr("detect.focus.next", "step" to step)
    fun stepsDone(done: Int, count: Int) = tr("detect.focus.stepsDone", "done" to done, "count" to count)
    fun runTime(time: String) = tr("detect.focus.runTime", "time" to time)
    fun ringOf(count: Int) = tr("detect.focus.ring.of", "count" to count)
    fun ringAll(count: Int) = tr("detect.focus.ring.all", "count" to count)
    val RUN_STEPS get() = tr("detect.focus.runSteps")
    val OPEN_POINTS get() = tr("detect.focus.openPoints")
    val STAGE_DONE get() = tr("detect.focus.stage.done")
    val STAGE_WAITING get() = tr("detect.focus.stage.waiting")
    val PROGRESS_NOTE get() = tr("detect.focus.progress.note")
    val PICK_FORMAT get() = tr("detect.players.formatTip")
    val IN_REVIEW get() = tr("detect.focus.result.inReview")
    val OPTIONAL get() = tr("detect.focus.result.optional")
}

/** The parts of the steps in the focus layout. */
internal object FocusPages {
    /** A text part of a card: [size] px, [color], with the component name [id]. */
    fun text(text: String, id: String? = null, size: Float = 13.5f, color: java.awt.Color = Palette.FG_2, weight: UiKit.Weight = UiKit.Weight.REGULAR) =
        WrapText(text, UiKit.font(size, weight), color, 1.45f, 520).apply { name = id }

    /** A row with an uppercase [title] at the left and a quiet [value] at the right (the value label has [valueId]). */
    fun headRow(title: String, value: String? = null, valueId: String? = null): JComponent = JPanel(BorderLayout(12, 0)).apply {
        isOpaque = false
        add(eyebrow(title, Palette.FG_3), BorderLayout.WEST)
        value?.let {
            add(JLabel(it).apply {
                name = valueId
                font = UiKit.font(12.5f)
                foreground = Palette.FG_2
            }, BorderLayout.EAST)
        }
    }

    // ---- Step 0: the earlier run.

    /** The states of the Rough steps of [run] for a [StageStrip]. [serve]: the runner has the serve step. */
    fun runStages(run: EarlierRun, serve: Boolean): List<Pair<String, SegState>> {
        val again = run.runAgain.map { it.first }.toSet()
        return DetectStage.ROUGH.filter { serve || it != DetectStage.SERVE }.map { stage ->
            DetectTexts.stage(stage) to when {
                stage in again -> SegState.AGAIN
                run.finished || stage in run.doneStages -> SegState.DONE
                stage == run.openStage -> if (run.failed) SegState.FAILED else SegState.STOPPED
                else -> SegState.TODO
            }
        }
    }

    /** The picture of step 0: the review ring of a run with added points, bars for a result to add, or a pause sign. */
    fun earlierArt(run: EarlierRun, auto: List<PointV1>): HeroArt = when {
        run.finished && run.imported && auto.isNotEmpty() -> {
            val reviewed = auto.count { it.auto?.checked == true }
            if (reviewed == auto.size) RingArt(auto.size.toString(), FocusTexts.ringAll(auto.size), 1.0)
            else RingArt(reviewed.toString(), FocusTexts.ringOf(auto.size), reviewed.toDouble() / auto.size)
        }
        run.finished -> ResultBarsArt()
        else -> PauseArt()
    }

    /** The line under the title of step 0: what the run did, or how far the review is. */
    fun earlierLede(run: EarlierRun, auto: List<PointV1>): String {
        val stage = run.openStage?.let(DetectTexts::stage)
        val reviewed = auto.count { it.auto?.checked == true }
        return when {
            run.finished && !run.imported -> run.rallies?.let { tr("detect.focus.earlier.notAddedCount", "rallies" to WizardTexts.rallies(it)) }
                ?: tr("detect.focus.earlier.notAdded")
            run.finished && auto.isNotEmpty() && reviewed == auto.size -> tr("detect.focus.earlier.allReviewed")
            run.finished && auto.isNotEmpty() && reviewed == 0 -> tr("detect.focus.earlier.notReviewed")
            run.finished && auto.isNotEmpty() -> tr("detect.focus.earlier.openReview")
            run.finished && run.partial -> WizardTexts.STATE_PARTIAL
            run.finished -> WizardTexts.STATE_FINISHED
            run.failed -> WizardTexts.stateFailed(stage)
            stage == null && run.nextStage != null -> WizardTexts.stoppedBefore(DetectTexts.stage(run.nextStage))
            stage != null -> tr("detect.focus.earlier.stopped", "stage" to stage)
            else -> WizardTexts.stateStopped(null)
        }
    }

    /**
     * The meta line of step 0 (.b-meta of option B): a timer icon and the run time, 12.5 px in --fg-3, 4 px under the
     * lede. The count of rallies is not here: the picture or the lede gives it (each fact shows one time only).
     */
    fun earlierMeta(run: EarlierRun): JComponent? = run.runSeconds?.let {
        JLabel(FocusTexts.runTime(DetectTexts.duration(it)), UiKit.icon(Material2OutlinedMZ.TIMER, 15, Palette.FG_3), SwingConstants.LEFT).apply {
            name = "detect-earlier-time"
            font = UiKit.font(12.5f)
            foreground = Palette.FG_3
            iconTextGap = 6
            border = javax.swing.BorderFactory.createEmptyBorder(4, 0, 0, 0)
        }
    }

    /**
     * The main part of step 0: the steps of a run that is not finished, the steps that run again, the error, and the
     * box of the next action [next].
     */
    fun earlierMain(run: EarlierRun, serve: Boolean, next: JComponent?): JComponent = Stack(gap = FocusLayout.PART_GAP).apply {
        name = "detect-earlier"
        if (!run.finished) {
            add(headRow(FocusTexts.RUN_STEPS), gapAfter = 10)
            add(StageStrip(runStages(run, serve), "detect-earlier-stages"))
        }
        if (run.runAgain.isNotEmpty()) {
            add(Callout(Material2OutlinedMZ.REPLAY, WizardTexts.EARLIER_AGAIN, WizardTexts.runsAgain(run.runAgain), small = true,
                textId = "detect-earlier-again-title", secondId = "detect-earlier-again"))
        }
        run.error?.let {
            add(Callout(Material2OutlinedAL.ERROR_OUTLINE, it, null, Tone.RED, textId = "detect-earlier-error", small = true))
        }
        next?.let { add(it) }
    }

    // ---- Step 1: before you start.

    /** The tiles of step 1: the other apps, singles or doubles, and the preview note with "Send feedback". */
    fun noticeTiles(onFeedback: (message: String) -> Unit): JComponent {
        val feedback = focusLink(WizardTexts.SEND_FEEDBACK, Material2OutlinedAL.FEEDBACK, "detect-notice-feedback") {
            onFeedback(WizardTexts.FEEDBACK_START + " ")
        }
        // .tile .ic of the mockups: a 36 px circle in the color of the tile (yellow: the speed tip, the player color:
        // singles, blue: the preview) with a filled 20 px icon
        fun head(ikon: Ikon, color: java.awt.Color): JComponent = Disc(ikon, color, 36, iconSize = 20)
        return TileRow(listOf(
            FocusTile(head(Material2AL.APPS, Palette.YELLOW), tr("detect.focus.notice.apps"), WizardTexts.NOTICE_APPS,
                textId = "detect-notice-apps", stackable = true),
            FocusTile(head(Material2MZ.PERSON, Palette.PLAYER_2), tr("detect.focus.notice.singles"), WizardTexts.NOTICE_DOUBLES,
                textId = "detect-notice-doubles", stackable = true),
            FocusTile(head(Material2MZ.SCIENCE, Palette.BLUE), tr("detect.focus.notice.preview"), tr("detect.focus.notice.previewText"),
                leftOf(feedback), id = "detect-notice-preview-block", textId = "detect-notice-preview", stackable = true),
        )).apply { name = "detect-notice-tiles" }
    }

    // ---- The failed or stopped run.

    /** The states of the steps of a failed or stopped run for the picture and the strip. */
    fun failedStages(run: EarlierRun?, stopped: Boolean, serve: Boolean, importFailed: Boolean): List<Pair<String, SegState>> {
        val stages = DetectStage.ROUGH.filter { serve || it != DetectStage.SERVE }
        if (run == null) return stages.map { DetectTexts.stage(it) to SegState.TODO }
        return stages.map { stage ->
            DetectTexts.stage(stage) to when {
                importFailed || stage in run.doneStages -> SegState.DONE
                stage == run.openStage -> if (stopped) SegState.STOPPED else SegState.FAILED
                else -> SegState.TODO
            }
        }
    }

    /**
     * The card parts of a failed or [stopped] run: the hero with the steps of the run, the title and [note], and the main
     * part with the error and the steps.
     */
    fun failedHero(run: EarlierRun?, stopped: Boolean, serve: Boolean, note: String, errorText: String?): FocusHero {
        val states = failedStages(run, stopped, serve, errorText != null)
        val done = states.count { it.second == SegState.DONE }
        val stage = run?.openStage?.takeIf { errorText == null }?.let(DetectTexts::stage)
        val tone = if (stopped) Tone.YELLOW else Tone.RED
        val chips = listOfNotNull(
            stage?.let {
                Chip(if (stopped) WizardTexts.stateStopped(it) else WizardTexts.stateFailed(it),
                    if (stopped) Material2OutlinedMZ.STOP_CIRCLE else Material2OutlinedAL.ERROR_OUTLINE, tone, "detect-failed-stage")
            },
            run?.runSeconds?.let { Chip(FocusTexts.runTime(DetectTexts.duration(it)), Material2OutlinedMZ.TIMER, Tone.NEUTRAL, "detect-failed-time") },
        )
        return FocusHero(
            StepDotsArt(states.map { it.second }, FocusTexts.stepsDone(done, states.size)),
            WizardTexts.ROW_DETECTION,
            if (stopped) WizardTexts.STOPPED_TITLE else WizardTexts.FAILED_TITLE,
            note,
            extras = listOfNotNull(chips.takeIf { it.isNotEmpty() }?.let { WrapRow(it) }),
            eyebrowColor = tone.ink,
            titleId = "detect-failed-title",
            ledeId = "detect-failed-note",
        )
    }

    fun failedMain(run: EarlierRun?, stopped: Boolean, state: DetectState.Failed?, serve: Boolean, errorText: String?): JComponent? {
        val error = errorText ?: state?.message?.let(DetectTexts::error) ?: run?.error
        val parts = Stack(gap = FocusLayout.PART_GAP).apply { name = "detect-failed" }
        if (!stopped && error != null) {
            parts.add(Callout(Material2OutlinedAL.ERROR_OUTLINE, error, state?.logFile?.absolutePath, Tone.RED, textId = "detect-failed-error",
                secondId = "detect-failed-log", small = true))
        }
        if (run != null && errorText == null) {
            val states = failedStages(run, stopped, serve, false)
            parts.add(headRow(FocusTexts.RUN_STEPS, WizardTexts.doneSteps(states.count { it.second == SegState.DONE }, states.size),
                "detect-failed-done"), gapAfter = 10)
            parts.add(StageStrip(states, "detect-failed-stages"))
        }
        return parts.takeIf { it.componentCount > 0 }
    }

    // ---- Step 5: the result.

    fun resultHero(count: Int, format: ResultFormat?, runSeconds: Long?): FocusHero {
        val mismatch = WizardPages.resultMismatchText(format) != null
        val chips = listOfNotNull(
            WizardPages.resultFormatLine(format)?.let {
                Chip(it, if (mismatch) Material2OutlinedMZ.WARNING else Material2OutlinedAL.CHECK, if (mismatch) Tone.YELLOW else Tone.LIME, "detect-result-format")
            },
            runSeconds?.let { Chip(FocusTexts.runTime(DetectTexts.duration(it)), Material2OutlinedMZ.TIMER, Tone.NEUTRAL, "detect-result-time") },
        )
        val art = ClipsArt()
        return FocusHero(
            art, tr("detect.wiz.row.result"), tr("detect.result.title", "count" to count), tr("detect.result.text"),
            extras = listOfNotNull(chips.takeIf { it.isNotEmpty() }?.let { WrapRow(it) }),
            pictureAspect = art.aspect,
            titleId = "detect-result-title",
            ledeId = "detect-result-text",
        )
    }

    /**
     * The main part of the Result step: the format warning with [startOver] (the user, 2026-12-16), the [warnings] of
     * the run, the three tasks of the review, and the limits of the detection.
     */
    fun resultMain(format: ResultFormat?, warnings: List<String>, startOver: JComponent): JComponent = Stack(gap = FocusLayout.PART_GAP).apply {
        name = "detect-result"
        WizardPages.resultMismatchText(format)?.let { text ->
            add(Callout(Material2OutlinedMZ.WARNING, tr("detect.result.mismatch.title"), text, Tone.YELLOW, textId = "detect-result-mismatch-title",
                secondId = "detect-result-mismatch-text", action = startOver, small = true).apply { name = "detect-result-mismatch" })
        }
        add(eyebrow(FocusTexts.IN_REVIEW, Palette.FG_3), gapAfter = 8)
        add(TileRow(listOf("detect.result.step1", "detect.result.step2", "detect.result.step3").mapIndexed { i, key ->
            FocusTile(FocusTile.numberHead(i + 1), null, tr(key), id = "detect-result-tile${i + 1}", textId = "detect-result-step${i + 1}",
                badge = FocusTexts.OPTIONAL.takeIf { i == 1 })
        }))
        // A197 item 16 (the user, 2026-12-13): the detection can miss points and add false points; how to fix both
        val limits = Callout(Material2OutlinedMZ.SCIENCE, tr("detect.result.limits.title"), WizardPages.resultLimitsText(), Tone.BLUE,
            textId = "detect-result-limits-title", secondId = "detect-result-limits-text", small = true).apply { name = "detect-result-limits" }
        // The warnings of the run (no sound, no court, ...) are next to the limits, so that the page stays low
        val notes = DetectTexts.warnings(warnings)?.let { text ->
            Callout(Material2OutlinedMZ.WARNING, text, null, Tone.YELLOW, textId = "detect-result-warnings-text", small = true)
                .apply { name = "detect-result-warnings" }
        }
        add(if (notes != null) TileRow(listOf(notes, limits)) else limits)
    }

    // ---- The import with no new point.

    fun noPointsHero(plan: ImportPlan?): FocusHero = FocusHero(
        ListArt(), tr("detect.wiz.row.result"), WizardTexts.NO_POINTS_TITLE, plan?.let(WizardTexts::noPointsWhy),
        eyebrowColor = Palette.BLUE, titleId = "detect-no-points-title", ledeId = "detect-no-points-why",
    )
}

/**
 * Option B (the user, 2026-12-16): the Detection step. At the left: the total part as a big number, the total bar and
 * the times, a row for each step of the run, and the load note. At the right: the filming tips and the live load.
 */
internal class FocusProgress {
    private val percent = JLabel(" ").apply {
        name = "detect-total-percent"
        font = UiKit.font(40f, UiKit.Weight.BOLD)
        foreground = Palette.FG_STRONG
    }
    private val totalBar = ProgressLine("detect-total-bar")
    private val meta = JLabel(" ").apply {
        name = "detect-total"
        font = UiKit.font(12.5f)
        foreground = Palette.FG_2
    }
    private val runState = JLabel(" ").apply {
        name = "detect-run-state"
        font = UiKit.font(13f)
        foreground = Palette.FG
    }
    private val stages = StageList()

    /** The main part of the card. [liveLoad] is the live load strip, or null; [tips] the filming tips. */
    fun page(liveLoad: JComponent?, tips: JComponent?): JComponent {
        val total = JPanel(BorderLayout(18, 0)).apply {
            isOpaque = false
            add(percent, BorderLayout.WEST)
            add(Stack(gap = 8).apply {
                add(gapPart(4))
                add(totalBar)
                add(meta)
            }, BorderLayout.CENTER)
        }
        val left = Stack(gap = FocusLayout.PART_GAP).apply {
            add(runState)
            add(total)
            add(stages)
            add(Callout(Material2OutlinedMZ.SPEED, DetectTexts.RUN_LOAD, WizardTexts.NOTICE_CLOSE, small = true).apply { name = "detect-load-note" })
        }
        val right = Stack(gap = 12).apply {
            tips?.let { add(it) }
            liveLoad?.let { add(it) }
        }
        return Columns(left, right, RIGHT_WIDTH).apply { name = "detect-run" }
    }

    /** The bars of the run [state] of the project. */
    fun showRun(state: DetectState.Running) {
        val progress = DetectProgress.of(state)
        runState.isVisible = false
        percent.text = DetectTexts.percent(progress.totalPart)
        totalBar.part = progress.totalPart
        val runTime = tr("detect.wizard.runTime", "time" to DetectTexts.duration((System.currentTimeMillis() - state.startedAtMs) / 1000))
        meta.text = listOf(runTime, DetectTexts.left(progress.leftSeconds)).filter { it.isNotBlank() }.joinToString(" · ")
            .replaceFirstChar { it.titlecase() }
        // A197 item 29: a video of several files says which file the run reads ("file 2 of 3")
        val file = state.fileNumber?.takeIf { (state.fileCount ?: 0) > 1 }
            ?.let { tr("detect.wiz.filePart", "n" to it, "count" to state.fileCount!!) }
        stages.show(DetectProgress.stages(state), progress.step - 1, progress.stepPart, file)
    }

    /** The state line [text] when no run of the project is active. */
    fun showState(text: String) {
        runState.isVisible = true
        runState.text = text
    }

    private companion object {
        const val RIGHT_WIDTH = 330
    }
}

/** Two columns: [left] takes the free width, [right] has [rightWidth]. A narrow part puts [right] under [left]. */
internal class Columns(private val left: JComponent, private val right: JComponent, private val rightWidth: Int) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(left)
        add(right)
    }

    private fun stacked(width: Int) = width < rightWidth + GAP + MIN_LEFT

    override fun heightForWidth(width: Int): Int = if (stacked(width)) {
        heightAtWidth(left, width) + GAP + heightAtWidth(right, width)
    } else {
        maxOf(heightAtWidth(left, width - rightWidth - GAP), heightAtWidth(right, rightWidth))
    }

    override fun getPreferredSize() = Dimension(FocusLayout.WIDE_CARD_MAX - 64, heightForWidth(FocusLayout.WIDE_CARD_MAX - 64))

    override fun doLayout() {
        if (stacked(width)) {
            val h = heightAtWidth(left, width)
            left.setBounds(0, 0, width, h)
            right.setBounds(0, h + GAP, width, heightAtWidth(right, width))
        } else {
            val lw = width - rightWidth - GAP
            left.setBounds(0, 0, lw, heightAtWidth(left, lw))
            right.setBounds(lw + GAP, 0, rightWidth, heightAtWidth(right, rightWidth))
        }
    }

    private companion object {
        const val GAP = 24
        const val MIN_LEFT = 420
    }
}

/**
 * The steps of a run on the Detection step, one row each: a circle (a check when done, else the number), the name, a
 * bar under the name of the step now, and at the right "Done", the percent of the step now, or "Waiting".
 */
internal class StageList : JPanel(null), HeightForWidth {
    private var rows: List<Row> = emptyList()

    init {
        name = "detect-stages"
        isOpaque = false
    }

    /** Shows [stages] with the step [now] (0-based) at [part]; [file] ("file 2 of 3") goes after the name of the step now. */
    fun show(stages: List<DetectStage>, now: Int, part: Double?, file: String?) {
        if (rows.size != stages.size || rows.map { it.stage } != stages) {
            removeAll()
            rows = stages.mapIndexed { i, s -> Row(s, i + 1).also { add(it) } }
            revalidate()
        }
        rows.forEachIndexed { i, row ->
            row.set(when {
                i < now -> SegState.DONE
                i == now -> SegState.NOW
                else -> SegState.TODO
            }, if (i == now) part else null, if (i == now) file else null)
        }
        repaint()
    }

    override fun heightForWidth(width: Int) = rows.size * ROW + 2

    override fun getPreferredSize() = Dimension(500, heightForWidth(500))

    override fun doLayout() {
        rows.forEachIndexed { i, row -> row.setBounds(1, 1 + i * ROW, width - 2, ROW) }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width - 1, height - 1, FocusLayout.BOX_RADIUS, Palette.CARD, Palette.LINE)
        } finally {
            g2.dispose()
        }
    }

    override fun paintChildren(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.clip(RoundRectangle2D.Double(1.0, 1.0, width - 2.0, height - 2.0, 2.0 * FocusLayout.BOX_RADIUS - 2, 2.0 * FocusLayout.BOX_RADIUS - 2))
            super.paintChildren(g2)
        } finally {
            g2.dispose()
        }
    }

    /** One step of the run. The name label of the step now is "detect-step". */
    private class Row(val stage: DetectStage, private val number: Int) : JPanel(null) {
        private var state = SegState.TODO
        private var part: Double? = null
        private val label = JLabel(DetectTexts.stage(stage)).apply { font = UiKit.font(13.5f) }
        private val right = JLabel().apply {
            font = UiKit.font(12.5f)
            horizontalAlignment = SwingConstants.RIGHT
        }

        init {
            isOpaque = false
            add(label)
            add(right)
        }

        fun set(state: SegState, part: Double?, file: String?) {
            this.state = state
            this.part = part
            val now = state == SegState.NOW
            label.name = if (now) "detect-step" else null
            label.text = listOfNotNull(DetectTexts.stage(stage), file).joinToString(" · ")
            label.font = UiKit.font(13.5f, if (now) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR)
            label.foreground = when (state) {
                SegState.DONE -> Palette.FG
                SegState.NOW -> Palette.FG_STRONG
                else -> Palette.FG_3
            }
            right.text = when (state) {
                SegState.DONE -> FocusTexts.STAGE_DONE
                SegState.NOW -> DetectTexts.percent(part).ifBlank { " " }
                else -> FocusTexts.STAGE_WAITING
            }
            right.name = if (now) "detect-step-percent" else null
            right.foreground = if (now) Palette.LIME else Palette.FG_3
            revalidate()
            repaint()
        }

        override fun doLayout() {
            val r = right.preferredSize
            val rw = maxOf(r.width, 60)
            right.setBounds(width - PAD - rw, (height - r.height) / 2, rw, r.height)
            val x = PAD + DISC + 14
            val l = label.preferredSize
            val y = if (state == SegState.NOW) height / 2 - l.height + 1 else (height - l.height) / 2
            label.setBounds(x, y, (width - x - rw - PAD - 12).coerceAtLeast(0), l.height)
        }

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                if (state == SegState.NOW) {
                    g2.color = Palette.LIME_WASH
                    g2.fillRect(0, 0, width, height)
                }
                if (number > 1) {
                    g2.color = Palette.LINE
                    g2.fillRect(0, 0, width, 1)
                }
                val cy = height / 2
                val x = PAD
                when (state) {
                    SegState.DONE -> {
                        g2.color = Palette.LIME_TINT_2
                        g2.fillOval(x, cy - DISC / 2, DISC, DISC)
                        g2.color = Palette.LIME_LINE
                        g2.drawOval(x, cy - DISC / 2, DISC, DISC)
                        val icon = UiKit.icon(Material2OutlinedAL.CHECK, 15, Palette.LIME)
                        icon.paintIcon(this, g2, x + (DISC - icon.iconWidth) / 2 + 1, cy - icon.iconHeight / 2)
                    }
                    else -> {
                        g2.color = if (state == SegState.NOW) Palette.LIME else Palette.LINE_5
                        g2.stroke = java.awt.BasicStroke(1.5f)
                        g2.drawOval(x, cy - DISC / 2, DISC, DISC)
                        g2.font = UiKit.font(11.5f, UiKit.Weight.BOLD)
                        g2.color = if (state == SegState.NOW) Palette.FG else Palette.FG_3
                        val s = number.toString()
                        val fm = g2.fontMetrics
                        g2.drawString(s, x + (DISC - fm.stringWidth(s)) / 2f + 0.5f, cy + (fm.ascent - fm.descent) / 2f)
                    }
                }
                if (state == SegState.NOW) {
                    val bx = label.x
                    val bw = label.width.coerceAtMost(360)
                    val by = cy + 5
                    g2.color = Palette.TRACK
                    g2.fillRoundRect(bx, by, bw, 6, 6, 6)
                    g2.color = Palette.LIME_FILL
                    g2.fillRoundRect(bx, by, (bw * (part ?: 0.0).coerceIn(0.0, 1.0)).toInt().coerceAtLeast(6), 6, 6, 6)
                }
            } finally {
                g2.dispose()
            }
        }

        private companion object {
            const val PAD = 16
            const val DISC = 24
        }
    }

    private companion object {
        const val ROW = 44
    }
}
