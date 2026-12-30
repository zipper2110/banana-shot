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
import org.litvin.points.reviewed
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
    fun clipsOf(reviewed: Int, count: Int) = tr("detect.focus.clips.of", "reviewed" to reviewed, "count" to count)
    fun clipsAll(count: Int) = tr("detect.focus.clips.all", "count" to count)
    fun clipsSome(count: Int) = tr("detect.focus.clips.some", "count" to count)
    fun clipsNone(count: Int) = tr("detect.focus.clips.none", "count" to count)
    val RUN_STEPS get() = tr("detect.focus.runSteps")
    val OPEN_POINTS get() = tr("detect.focus.openPoints")
    val STAGE_DONE get() = tr("detect.focus.stage.done")
    val STAGE_WAITING get() = tr("detect.focus.stage.waiting")
    val PICK_FORMAT get() = tr("detect.players.formatTip")
    val IN_REVIEW get() = tr("detect.focus.result.inReview")
    val OPTIONAL get() = tr("detect.focus.result.optional")
}

/** The parts of the steps in the focus layout. */
internal object FocusPages {
    /** .b-hero .chips of step 5: 12 px of margin over the 8 px gap of the text column. */
    private const val CHIPS_GAP = 20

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
        // B-83: the deep search step only for a run that had it or that continues
        return DetectStage.rough(serve, run.showsDeep(serve)).map { stage ->
            DetectTexts.stage(stage) to when {
                stage in again -> SegState.AGAIN
                run.finished || stage in run.doneStages -> SegState.DONE
                stage == run.openStage -> if (run.failed) SegState.FAILED else SegState.STOPPED
                else -> SegState.TODO
            }
        }
    }

    /** True when step 0 shows the clips of the points of the run: the run is finished and its points are added. */
    fun earlierHasClips(run: EarlierRun, auto: List<PointV1>) = run.finished && run.imported && auto.isNotEmpty()

    /** The picture of step 0 with no added points: bars for a result to add, or a pause sign. */
    fun earlierArt(run: EarlierRun): HeroArt = if (run.finished) ResultBarsArt() else PauseArt()

    /**
     * The count under the clips of step 0 (the author, 2026-12-18): all reviewed ("38", "points, all reviewed"), the
     * review in progress ("12 of 38", "points reviewed", and the bar), or not reviewed ("38", "points, not reviewed yet").
     */
    fun earlierCount(auto: List<PointV1>): ClipsCount {
        val reviewed = auto.count { it.auto?.reviewed == true }
        return when (reviewed) {
            auto.size -> ClipsCount(auto.size.toString(), FocusTexts.clipsAll(auto.size))
            0 -> ClipsCount(auto.size.toString(), FocusTexts.clipsNone(auto.size))
            else -> ClipsCount(FocusTexts.clipsOf(reviewed, auto.size), FocusTexts.clipsSome(auto.size), reviewed.toDouble() / auto.size)
        }
    }

    /** The line under the title of step 0: what the run did, or how far the review is. */
    fun earlierLede(run: EarlierRun, auto: List<PointV1>): String {
        val stage = run.openStage?.let(DetectTexts::stage)
        val reviewed = auto.count { it.auto?.reviewed == true }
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

    /**
     * The line under the computer check (the author, 2026-12-18, .what-does of the mockup): what the detection does, and
     * what it leaves to the user. The label is in the text color at weight 600, the rest in the secondary color, 13.5 px.
     */
    fun noticeDoes(): JComponent {
        val label = tr("detect.focus.notice.does.label")
        // A label with the full-width colon of Japanese and Chinese needs no space after it
        val gap = if (label.endsWith('\uFF1A')) "" else " "
        return object : WrapText(listOf(
            org.litvin.ui.commons.TextRun(label + gap, UiKit.font(13.5f, UiKit.Weight.SEMIBOLD), Palette.FG),
            org.litvin.ui.commons.TextRun(tr("detect.focus.notice.does.text"), UiKit.font(13.5f), Palette.FG_2),
        ), 1.5f, 360), DensityAware {
            // A TIGHT card (a low window) has lower lines
            override var density = Density.FULL
                set(value) {
                    field = value
                    lineFactor = if (value == Density.TIGHT) FocusTile.TIGHT_LINE else 1.5f
                }
        }.apply { name = "detect-notice-does" }
    }

    /** The tiles of step 1: the other apps, singles or doubles, and the note "Check the points" with "Send feedback". */
    fun noticeTiles(onFeedback: (message: String) -> Unit): JComponent {
        val feedback = focusLink(WizardTexts.SEND_FEEDBACK, Material2OutlinedAL.FEEDBACK, "detect-notice-feedback") {
            onFeedback(WizardTexts.FEEDBACK_START + " ")
        }
        // .tile .ic of the mockups: a 36 px circle in the color of the tile (yellow: the speed tip, the player color:
        // singles, blue: check the points) with a filled 20 px icon
        fun head(ikon: Ikon, color: java.awt.Color): JComponent = Disc(ikon, color, 36, iconSize = 20)
        return TileRow(listOf(
            FocusTile(head(Material2AL.APPS, Palette.YELLOW), tr("detect.focus.notice.apps"), WizardTexts.NOTICE_APPS,
                textId = "detect-notice-apps", stackable = true),
            FocusTile(head(Material2MZ.PERSON, Palette.PLAYER_2), tr("detect.focus.notice.singles"), WizardTexts.NOTICE_DOUBLES,
                textId = "detect-notice-doubles", stackable = true),
            FocusTile(head(Material2AL.FACT_CHECK, Palette.BLUE), tr("detect.focus.notice.preview"), tr("detect.focus.notice.previewText"),
                leftOf(feedback), id = "detect-notice-preview-block", textId = "detect-notice-preview", stackable = true),
        )).apply { name = "detect-notice-tiles" }
    }

    // ---- The failed or stopped run.

    /** The states of the steps of a failed or stopped run for the picture and the strip. */
    fun failedStages(run: EarlierRun?, stopped: Boolean, serve: Boolean, importFailed: Boolean): List<Pair<String, SegState>> {
        val stages = DetectStage.rough(serve, run?.showsDeep(serve) ?: serve)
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
        // .chip.err or .chip.warn. The run time of an error is a chip too: its "What happened" card has only the error and
        // the log file, because the card with the request for a report needs the space (the author, 2026-12-27). The run
        // time of a stopped run is a line of the card.
        val chips = listOfNotNull(
            stage?.let {
                Chip(if (stopped) WizardTexts.stateStopped(it) else WizardTexts.stateFailed(it),
                    if (stopped) Material2OutlinedMZ.STOP else Material2OutlinedAL.ERROR, tone, "detect-failed-stage")
            },
            run?.runSeconds?.takeIf { !stopped && errorText == null }?.let {
                Chip(DetectTexts.duration(it), Material2OutlinedMZ.TIMER, Tone.NEUTRAL, "detect-failed-time")
            },
        )
        return FocusHero(
            StepDotsArt(states.map { it.second }, FocusTexts.stepsDone(done, states.size)),
            WizardTexts.ROW_DETECTION,
            if (stopped) WizardTexts.STOPPED_TITLE else WizardTexts.FAILED_TITLE,
            note,
            extras = listOfNotNull(chips.takeIf { it.isNotEmpty() }?.let { WrapRow(it) }),
            // the eyebrow of a failed or stopped run is neutral (.eyebrow with no color)
            eyebrowColor = Palette.FG_3,
            extrasGap = CHIPS_GAP,
            titleId = "detect-failed-title",
            ledeId = "detect-failed-note",
        )
    }

    /**
     * The main part of a failed or stopped run: the strip of the steps of the run (.pipe), the [report] card of an error,
     * and the "What happened" card. A failed import has no strip. The chips of the hero and the strip tell the step of an
     * error, so its "What happened" card does not tell it again.
     */
    fun failedMain(run: EarlierRun?, stopped: Boolean, state: DetectState.Failed?, serve: Boolean, errorText: String?, report: JComponent? = null): JComponent? {
        val error = errorText ?: state?.message?.let(DetectTexts::error) ?: run?.error
        val strip = if (run != null && errorText == null) StageStrip(failedStages(run, stopped, serve, false), "detect-failed-stages") else null
        val facts = buildList {
            if (stopped) run?.openStage?.let { add(Fact(WizardTexts.STOPPED_STEP, DetectTexts.stage(it), id = "detect-failed-step")) }
            if (!stopped && error != null) add(Fact(WizardTexts.EARLIER_ERROR, error, Fact.Kind.ERROR, "detect-failed-error"))
            if (stopped) run?.runSeconds?.let { add(Fact(WizardTexts.EARLIER_TIME, DetectTexts.duration(it), id = "detect-failed-time")) }
            if (!stopped) state?.logFile?.let { add(Fact(WizardTexts.LOG_FILE, it.absolutePath, Fact.Kind.PATH, "detect-failed-log")) }
        }
        val card = if (facts.isNotEmpty()) FactsCard(WizardTexts.WHAT_HAPPENED, facts, "detect-failed-facts") else null
        val parts = listOfNotNull(strip, report.takeUnless { stopped }, card)
        return if (parts.isEmpty()) null else TightColumn(parts).apply { name = "detect-failed" }
    }

    // ---- Step 5: the result.

    /**
     * The hero of the Result step: the clips [art], the title, and the chips: the format that the user picked, as
     * the detection confirmed it (.chip.ok), or the format that the detection found (.chip.orange), and the run time.
     */
    fun resultHero(count: Int, format: ResultFormat?, runSeconds: Long?, art: ClipsArt): FocusHero {
        val mismatch = WizardPages.resultMismatchText(format) != null
        val chips = listOfNotNull(
            WizardPages.resultFormatLine(format)?.let {
                Chip(it, if (mismatch) Material2OutlinedAL.ERROR_OUTLINE else Material2OutlinedAL.CHECK, if (mismatch) Tone.ORANGE else Tone.LIME,
                    "detect-result-format")
            },
            runSeconds?.let { Chip(DetectTexts.duration(it), Material2OutlinedMZ.TIMER, Tone.NEUTRAL, "detect-result-time") },
        )
        return FocusHero(
            art, tr("detect.wiz.row.result"), tr("detect.result.title", "count" to count), tr("detect.result.text"),
            extras = listOfNotNull(chips.takeIf { it.isNotEmpty() }?.let { WrapRow(it) }),
            pictureAspect = art.aspect,
            extrasGap = CHIPS_GAP,
            titleId = "detect-result-title",
            ledeId = "detect-result-text",
        )
    }

    /**
     * The main part of the Result step: the format warning (orange: it is not an error) with [startOver] (the user,
     * 2026-12-16), the three tasks of the review (.b-steps), the [warnings] of the run, and the note on the limits.
     * [winners]: the result is of an Advanced run and has winners, so task 2 is to check them (auto-detect, 2026-12-30).
     */
    fun resultMain(format: ResultFormat?, warnings: List<String>, startOver: JComponent, winners: Boolean = false): JComponent = DensityStack(18, 8).apply {
        name = "detect-result"
        WizardPages.resultMismatchText(format)?.let { text ->
            add(Callout(Material2OutlinedAL.ERROR_OUTLINE, tr("detect.result.mismatch.title"), text, Tone.ORANGE, textId = "detect-result-mismatch-title",
                secondId = "detect-result-mismatch-text", action = startOver).apply { name = "detect-result-mismatch" })
        }
        // a TIGHT card (a low tab) does not show the eyebrow: the numbered tasks stay
        add(HiddenWhenTight(eyebrow(FocusTexts.IN_REVIEW, Palette.FG_3)), gapAfter = 8)
        val icons = listOf(Material2OutlinedAL.FACT_CHECK, Material2OutlinedAL.EMOJI_EVENTS, Material2OutlinedMZ.SCORE)
        val step2 = if (winners) "detect.result.step2Advanced" else "detect.result.step2"
        add(TileRow(listOf("detect.result.step1", step2, "detect.result.step3").mapIndexed { i, key ->
            ReviewStep(i + 1, icons[i], tr(key), FocusTexts.OPTIONAL.takeIf { i == 1 }, "detect-result-step${i + 1}")
                .apply { name = "detect-result-tile${i + 1}" }
        }))
        // A197 item 16 (the user, 2026-12-13): the detection can miss points and add false points; how to fix both
        // (.callout.preview: blue, as the tile "Check the points" of step 1)
        val limits = Callout(Material2OutlinedAL.INFO, tr("detect.result.limits.title"), WizardPages.resultLimitsText(), Tone.BLUE,
            textId = "detect-result-limits-title", secondId = "detect-result-limits-text").apply { name = "detect-result-limits" }
        // The warnings of the run (no sound, no court, ...) are next to the limits, so that the page stays low
        val notes = DetectTexts.warnings(warnings)?.let { text ->
            Callout(Material2OutlinedMZ.WARNING, text, null, Tone.YELLOW, textId = "detect-result-warnings-text")
                .apply { name = "detect-result-warnings" }
        }
        add(if (notes != null) TileRow(listOf(notes, limits)) else limits)
    }

    // ---- The import with no new point.

    fun noPointsHero(plan: ImportPlan?): FocusHero = FocusHero(
        ListArt(), tr("detect.wiz.row.result"), WizardTexts.NO_POINTS_TITLE, plan?.let(WizardTexts::noPointsWhy),
        eyebrowColor = Palette.FG_3, titleId = "detect-no-points-title", ledeId = "detect-no-points-why",
    )

    /** The note of the import with no new point when the project has points (.callout.info): the review shows them. */
    fun noPointsMain(hasPoints: Boolean): JComponent? = if (!hasPoints) null else Callout(
        Material2OutlinedMZ.RATE_REVIEW, tr("detect.wiz.noPoints.inProject"), tr("detect.wiz.noPoints.inProjectText"), Tone.BLUE,
        textId = "detect-no-points-in", secondId = "detect-no-points-in-text", iconOnly = true, secondColor = Palette.FG_2,
    ).apply { name = "detect-no-points-note" }
}

/**
 * Option B (the user, 2026-12-16): the Detection step (.c4.b4 of the mockup). At the left: one box with the total (a
 * big number, the thick live bar and the times) and a row for each step of the run, then the load note. At the right
 * (360 px): the filming tips and the live load.
 */
internal class FocusProgress {
    // .big-pct: 700 40 px, -.02em, --fg; the "%" is 26 px, 600, --fg-2, 2 px after the number
    private val percent = object : JComponent() {
        var value: String = " "
            set(v) {
                field = v
                revalidate()
                repaint()
            }
        private val numberFont get() = UiKit.trackedFont(40f, -0.02, UiKit.Weight.BOLD)
        private val signFont get() = UiKit.font(26f, UiKit.Weight.SEMIBOLD)
        private val number get() = value.trim().removeSuffix("%").trim()
        private val sign get() = if (value.trim().endsWith("%")) "%" else ""

        override fun getPreferredSize() = Dimension(
            kotlin.math.ceil(UiKit.textWidth(number, numberFont) + (if (sign.isEmpty()) 0f else 2f + UiKit.textWidth(sign, signFont))).toInt(),
            40,
        )

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                // both parts on one baseline
                val fm = g2.getFontMetrics(numberFont)
                val base = (height + fm.ascent - fm.descent) / 2f
                g2.font = numberFont
                g2.color = Palette.FG
                g2.drawString(number, 0f, base)
                if (sign.isNotEmpty()) {
                    g2.font = signFont
                    g2.color = Palette.FG_2
                    g2.drawString(sign, UiKit.textWidth(number, numberFont) + 2f, base)
                }
            } finally {
                g2.dispose()
            }
        }
    }.apply { name = "detect-total-percent" }
    private val totalBar = LiveBar("detect-total-bar", thick = true)
    private val meta = JLabel(" ").apply {
        name = "detect-total"
        font = UiKit.font(13f)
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
        // .c4-total: padding 16 18, a gap of 20, --panel-dim, a line under it; the bar and the times 6 px apart. The parts
        // are children of one panel, so that the glow of the bar is not cut.
        val total = object : JPanel(null), HeightForWidth {
            init {
                isOpaque = false
                add(percent)
                add(totalBar)
                add(meta)
            }

            private val columnHeight get() = BAR + COLUMN_GAP + meta.preferredSize.height

            override fun heightForWidth(width: Int) = PAD_Y + maxOf(percent.preferredSize.height, columnHeight) + PAD_Y + 1

            override fun getPreferredSize() = Dimension(500, heightForWidth(500))

            override fun doLayout() {
                val inner = height - 2 * PAD_Y - 1
                val p = percent.preferredSize
                percent.setBounds(PAD_X, PAD_Y + (inner - p.height) / 2, p.width, p.height)
                val x = PAD_X + p.width + 20
                val w = (width - x - PAD_X).coerceAtLeast(0)
                val top = PAD_Y + (inner - columnHeight) / 2
                totalBar.setBounds(x - LiveBar.MARGIN, top - LiveBar.MARGIN, w + 2 * LiveBar.MARGIN, BAR + 2 * LiveBar.MARGIN)
                meta.setBounds(x, top + BAR + COLUMN_GAP, w, meta.preferredSize.height)
            }

            override fun paintComponent(g: Graphics) {
                g.color = Palette.PANEL_DIM
                g.fillRect(0, 0, width, height)
                g.color = Palette.LINE
                g.fillRect(0, height - 1, width, 1)
            }
        }
        stages.header = total
        val left = Stack(gap = 16).apply {
            add(runState)
            add(stages)
            add(Callout(Material2OutlinedMZ.SPEED, DetectTexts.RUN_LOAD, WizardTexts.NOTICE_CLOSE, small = true).apply { name = "detect-load-note" })
        }
        val right = Stack(gap = 12).apply {
            tips?.let { add(it) }
            liveLoad?.let { add(it) }
        }
        return Columns(left, right, RIGHT_WIDTH, gap = 28).apply { name = "detect-run" }
    }

    /** The bars of the run [state] of the project. [leftSeconds]: the time left to show ([org.litvin.autodetect.LeftTime]). */
    fun showRun(state: DetectState.Running, leftSeconds: Long?) {
        val progress = DetectProgress.of(state)
        runState.isVisible = false
        percent.value = DetectTexts.percent(progress.totalPart)
        totalBar.part = progress.totalPart
        val runTime = tr("detect.wizard.runTime", "time" to DetectTexts.duration((System.currentTimeMillis() - state.startedAtMs) / 1000))
        meta.text = listOf(runTime, DetectTexts.left(leftSeconds)).filter { it.isNotBlank() }.joinToString(" · ")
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
        const val RIGHT_WIDTH = 360
        const val PAD_X = 18
        const val PAD_Y = 16
        const val BAR = 16
        const val COLUMN_GAP = 6
    }
}

/** Two columns: [left] takes the free width, [right] has [rightWidth]. A narrow part puts [right] under [left]. */
internal class Columns(
    private val left: JComponent,
    private val right: JComponent,
    private val rightWidth: Int,
    private val gap: Int = 24,
) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(left)
        add(right)
    }

    private fun stacked(width: Int) = width < rightWidth + gap + MIN_LEFT

    override fun heightForWidth(width: Int): Int = if (stacked(width)) {
        heightAtWidth(left, width) + gap + heightAtWidth(right, width)
    } else {
        maxOf(heightAtWidth(left, width - rightWidth - gap), heightAtWidth(right, rightWidth))
    }

    override fun getPreferredSize() = Dimension(FocusLayout.WIDE_CARD_MAX - 64, heightForWidth(FocusLayout.WIDE_CARD_MAX - 64))

    override fun doLayout() {
        if (stacked(width)) {
            val h = heightAtWidth(left, width)
            left.setBounds(0, 0, width, h)
            right.setBounds(0, h + gap, width, heightAtWidth(right, width))
        } else {
            val lw = width - rightWidth - gap
            left.setBounds(0, 0, lw, heightAtWidth(left, lw))
            right.setBounds(lw + gap, 0, rightWidth, heightAtWidth(right, rightWidth))
        }
    }

    private companion object {
        const val MIN_LEFT = 420
    }
}

/**
 * The steps of a run on the Detection step (.slist with .srow rows): [header] (the total) on top, then one row for
 * each step: a circle (a check when done, a spinning ring for the step now, else the number), the name, a live bar
 * under the name of the step now, and at the right "Done" (--sage), the percent of the step now (lime), or "Waiting".
 */
internal class StageList : JPanel(null), HeightForWidth {
    private var rows: List<Row> = emptyList()

    /** The part over the rows (the total block), or null. */
    var header: JComponent? = null
        set(value) {
            field?.let { remove(it) }
            field = value
            value?.let { add(it) }
            revalidate()
        }

    init {
        name = "detect-stages"
        isOpaque = false
    }

    /** Shows [stages] with the step [now] (0-based) at [part]; [file] ("file 2 of 3") goes after the name of the step now. */
    fun show(stages: List<DetectStage>, now: Int, part: Double?, file: String?) {
        if (rows.size != stages.size || rows.map { it.stage } != stages) {
            rows.forEach { remove(it) }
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
        revalidate()
        repaint()
    }

    private fun headerHeight(width: Int) = header?.let { heightAtWidth(it, width - 2) } ?: 0

    override fun heightForWidth(width: Int) = 2 + headerHeight(width) + rows.sumOf { it.rowHeight }

    override fun getPreferredSize() = Dimension(500, heightForWidth(500))

    override fun doLayout() {
        var y = 1
        header?.let { h ->
            val hh = headerHeight(width)
            h.setBounds(1, y, width - 2, hh)
            y += hh
        }
        rows.forEach { row ->
            row.setBounds(1, y, width - 2, row.rowHeight)
            y += row.rowHeight
        }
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

    /** One step of the run (.srow: 28 px | the name | 70 px, a gap of 14, padding 14 18). The name label of the step now is "detect-step". */
    private class Row(val stage: DetectStage, private val number: Int) : JPanel(null) {
        private var state = SegState.TODO
        private val label = JLabel(DetectTexts.stage(stage)).apply { font = UiKit.font(13f) }
        private val right = JLabel().apply {
            font = UiKit.font(12.5f)
            horizontalAlignment = SwingConstants.RIGHT
        }
        private val bar = LiveBar("detect-step-bar", thick = false)
        private val spin = javax.swing.Timer(30) { if (isShowing) repaint(PAD_X - 4, 0, DISC + 10, height) }

        /** The row of the step now has its bar under the name. */
        val rowHeight get() = if (state == SegState.NOW) NOW_ROW else ROW

        init {
            isOpaque = false
            add(label)
            add(right)
            add(bar)
        }

        override fun addNotify() {
            super.addNotify()
            spin.start()
        }

        override fun removeNotify() {
            spin.stop()
            super.removeNotify()
        }

        fun set(state: SegState, part: Double?, file: String?) {
            this.state = state
            val now = state == SegState.NOW
            bar.isVisible = now
            bar.part = part
            label.name = if (now) "detect-step" else null
            label.text = listOfNotNull(DetectTexts.stage(stage), file).joinToString(" · ")
            label.font = UiKit.font(13f, if (now) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR)
            label.foreground = when (state) {
                SegState.DONE, SegState.NOW -> Palette.FG
                else -> Palette.FG_3
            }
            right.text = when (state) {
                SegState.DONE -> FocusTexts.STAGE_DONE
                SegState.NOW -> DetectTexts.percent(part).ifBlank { " " }
                else -> FocusTexts.STAGE_WAITING
            }
            right.name = if (now) "detect-step-percent" else null
            right.font = UiKit.font(12.5f, if (now) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR)
            right.foreground = when (state) {
                SegState.DONE -> Palette.DETECT_SAGE
                SegState.NOW -> Palette.LIME
                else -> Palette.FG_3
            }
            revalidate()
            repaint()
        }

        override fun doLayout() {
            // the state column is 70 px, or wider for a longer word ("Aguardando")
            val r = right.preferredSize
            val rw = maxOf(RIGHT, r.width)
            right.setBounds(width - PAD_X - rw, (height - r.height) / 2, rw, r.height)
            val x = PAD_X + DISC_COLUMN + GAP
            val w = (width - x - rw - GAP - PAD_X).coerceAtLeast(0)
            val l = label.preferredSize
            if (state == SegState.NOW) {
                val top = (height - l.height - BAR_TOP - 8) / 2
                label.setBounds(x, top, w, l.height)
                bar.setBounds(x - LiveBar.MARGIN, top + l.height + BAR_TOP - LiveBar.MARGIN, w + 2 * LiveBar.MARGIN, 8 + 2 * LiveBar.MARGIN)
            } else {
                label.setBounds(x, (height - l.height) / 2, w, l.height)
            }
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
                val cy = height / 2f
                val x = PAD_X + 1f
                val disc = java.awt.geom.Ellipse2D.Float(x + 0.75f, cy - DISC / 2f + 0.75f, DISC - 1.5f, DISC - 1.5f)
                g2.stroke = java.awt.BasicStroke(1.5f)
                when (state) {
                    SegState.DONE -> {
                        g2.color = Palette.LIME_TINT_2
                        g2.fill(disc)
                        g2.color = Palette.LIME_LINE
                        g2.draw(disc)
                        val icon = UiKit.icon(Material2OutlinedAL.CHECK, 16, Palette.LIME)
                        icon.paintIcon(this, g2, (x + (DISC - icon.iconWidth) / 2f).toInt(), (cy - icon.iconHeight / 2f).toInt())
                    }
                    else -> {
                        g2.color = if (state == SegState.NOW) Palette.LIME else Palette.LINE_5
                        g2.draw(disc)
                        val f = UiKit.font(11.5f, UiKit.Weight.BOLD)
                        val s = number.toString()
                        UiKit.drawText(g2, s, f, Palette.FG_3, x + (DISC - UiKit.textWidth(s, f)) / 2f, cy - DISC / 2f, DISC.toFloat())
                        if (state == SegState.NOW) {
                            // .st::before: a 2 px ring 4 px out of the circle, lime at its top, that turns once in 1.1 s
                            val angle = (System.currentTimeMillis() % 1100L) / 1100.0 * 360.0
                            g2.color = Palette.LIME
                            g2.stroke = java.awt.BasicStroke(2f)
                            val o = 3f
                            g2.draw(java.awt.geom.Arc2D.Double((x - o).toDouble(), (cy - DISC / 2f - o).toDouble(), DISC + 2.0 * o, DISC + 2.0 * o,
                                45.0 - angle, 90.0, java.awt.geom.Arc2D.OPEN))
                        }
                    }
                }
            } finally {
                g2.dispose()
            }
        }

        private companion object {
            const val PAD_X = 18
            const val DISC_COLUMN = 28
            const val DISC = 26
            const val GAP = 14
            const val RIGHT = 70
            const val BAR_TOP = 8
            /** 14 + 26 + 14, and the line over the row */
            const val ROW = 55
            /** 14 + the name (19) + 8 + the bar (8) + 14 */
            const val NOW_ROW = 63
        }
    }
}
