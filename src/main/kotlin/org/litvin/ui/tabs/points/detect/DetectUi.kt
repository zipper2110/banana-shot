package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.SkipReason
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.ScoreReason
import org.litvin.shared.util.Timecode
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Html
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.SwitchBox
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.tabs.points.PointExtraFields
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Graphics
import java.awt.Image
import java.awt.Insets
import java.awt.KeyboardFocusManager
import java.awt.event.ActionEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import javax.imageio.ImageIO
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.KeyStroke
import javax.swing.Timer
import javax.swing.text.JTextComponent

/*
 * The UI of the automatic point detection (docs/auto-analysis/app-integration.md).
 *
 * This UI shows only on a PC with the lab (`autodetect.json` in the app data folder). Its texts are English only and
 * are not in the message catalog: `HardCodedTextScanTest` ignores this folder, as it ignores the developer test tab.
 * Put the texts into the catalog when the detection becomes a feature for all users.
 */

/** What the detection UI needs from the Points tab. */
internal interface DetectHost {
    /** The folder of the open project, or null when no project is open. */
    val projectDir: File?

    /** The video of the project when it is one file, or null. The detection does not read a match of several files. */
    val video: File?

    /**
     * A197 item 29: the video of the project for the release runner: one file, or the files of a match of several
     * files with their places on the project timeline. Null when the project has no video. The default: [video].
     */
    val detectVideo: org.litvin.autodetect.DetectVideo?
        get() = video?.let { org.litvin.autodetect.DetectVideo.of(it) }

    /** The length of the video in seconds, or null when the tab does not know it. */
    val videoSeconds: Double?

    /** The trim of the video in ms, or null when the video has no trim. */
    val trimRangeMs: LongRange?

    /**
     * A136: the video of the match range step of the wizard, with a player of its own. The tab stops its own video
     * until [RangeVideo.close]. Null when the tab cannot give the video (for example while the review window has it).
     */
    fun openRangeVideo(): RangeVideo?

    /**
     * The user (2026-12-15): the "Send feedback" link of the preview note on step 1 of the wizard. It opens the
     * feedback window with [message] as the start of the text. The default does nothing (tests).
     */
    fun openFeedback(message: String) = Unit

    /**
     * A81: the project trim becomes [range] of a video of [durationMs] (the snap rule of the Adjust tab: an end near
     * the video start or end is no trim at that end).
     */
    fun applyMatchRange(range: org.litvin.adjustments.TrimRange, durationMs: Long)

    /** True when the project uses the advanced scoring mode. The serve fault switch has a choice for each mode (A84). */
    val advancedScoring: Boolean

    /** The names and the colors of the players of the project. */
    val players: ScorePlayers

    /** The clips of the project that came from the detection, in time order. */
    fun autoPoints(): List<PointV1>

    /** Opens the review window of the automatic clips (decision 21). */
    fun openReview()

    /**
     * Writes the pending changes of the tab, adds the clips of [resultFile] to the project, and reads the project
     * again. Returns null when the import failed (the tab then showed the error). [lookSwaps] (A115): [swapped] for
     * each look of the players, or null for one look.
     */
    fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>? = null): ImportPlan?

    /**
     * A150: the names, the colors and the final score of the project, for the "Players and score" step. The default
     * (for the test hosts): the names and the colors of [players], and no final score.
     */
    val playersScore: PlayersScore
        get() = PlayersScore(players.p1Name, players.p2Name, players.p1Color, players.p2Color)

    /** A197 item 32: the sport of the project (the match format of a run comes from it and the names). */
    val sport: org.litvin.scoring.Sport
        get() = org.litvin.scoring.Sport.TENNIS

    /** A150: the scoring rules of the project: the final score of the "Players and score" step follows them. */
    val matchRules: org.litvin.scoring.MatchRulesV1
        get() = org.litvin.scoring.MatchRulesV1()

    /** A150: writes the names, the colors and the final score of the "Players and score" step to the project. */
    fun savePlayersScore(value: PlayersScore) {}

    /**
     * The user (2026-12-10, "Erase and start over"): removes ALL points of the project (detected or not), and the
     * points list and the review show it at once. The wizard calls it after the user said yes to the erase question.
     */
    fun eraseAllPoints() {}
}

/** The texts of the detection UI (catalog texts "detect.ui.*", the user, 2026-12-11). */
internal object DetectTexts {
    /** A135: the note on the system load in the view of a run. */
    val RUN_LOAD get() = tr("detect.ui.runLoad")

    /** The note in place of the video of the Points tab while the review window is open. */
    val REVIEW_BUSY get() = tr("detect.ui.reviewBusy")

    /** The label of the serve fault switch for the scoring mode of the project (A84). */
    fun faults(advanced: Boolean): String = if (advanced) tr("detect.ui.faults.advanced") else tr("detect.ui.faults.basic")

    /** The tooltip of the serve fault switch: what each scoring mode gets. */
    val FAULTS_TIP get() = tr("detect.ui.faults.tip")

    /** The name of a step (A134: from the catalog, so that the disk message names the step in each language). */
    fun stage(stage: DetectStage?): String = when (stage) {
        null -> tr("detect.step.start")
        DetectStage.MEDIA -> tr("detect.step.media")
        DetectStage.AUDIO -> tr("detect.step.audio")
        DetectStage.IMAGE -> tr("detect.step.image")
        DetectStage.COURT -> tr("detect.step.court")
        DetectStage.BALL -> tr("detect.step.ball")
        DetectStage.FLIGHTS -> tr("detect.step.flights")
        DetectStage.POSE -> tr("detect.step.pose")
        DetectStage.RALLIES -> tr("detect.step.rallies")
        DetectStage.WINNERS -> tr("detect.step.winners")
        DetectStage.SERVE -> tr("detect.step.serve")
    }

    /**
     * A134 (e): the text of the "@error" line of a run. The disk stop of detect.py and of the guard is a code,
     * "disk <free GB> <need GB> <stage>" ("-" for a value that is not known; the stage "-" is the run start); it gets
     * a catalog text. Each other error stays as it is.
     */
    fun error(raw: String): String {
        org.litvin.autodetect.DetectErrors.text(raw)?.let { return it }
        val words = raw.trim().split(' ')
        if (words.size != 4 || words[0] != "disk") return raw
        val free = words[1].toDoubleOrNull()
        val need = words[2].toDoubleOrNull()
        val step = stage(DetectStage.of(words[3]) ?: DetectProgress.SUB_STAGES[words[3]]?.parent)
        val gb = { value: Double -> DisplayFormats.decimal(value, 1) }
        return when {
            free == null || need == null -> tr("detect.error.diskFull", "step" to step)
            words[3] == "-" -> tr("detect.error.diskStart", "free" to gb(free), "need" to gb(need))
            else -> tr("detect.error.disk", "free" to gb(free), "need" to gb(need), "step" to step)
        }
    }

    /** A time such as "1 h 05 min" or "42 s". */
    fun duration(seconds: Long): String = when {
        seconds >= 3600 -> tr("detect.ui.duration.hm", "h" to (seconds / 3600).toString(), "m" to (seconds % 3600 / 60).toString().padStart(2, '0'))
        seconds >= 60 -> tr("detect.ui.duration.m", "m" to (seconds / 60).toString())
        else -> tr("detect.ui.duration.s", "s" to seconds.toString())
    }

    /**
     * A154 (the user, 2026-12-09): the text of the "Detect points" button during a run of the project, with the total
     * done part ([DetectProgress.totalPart], the number of the Total bar of the wizard).
     */
    fun runButton(part: Double): String = tr("detect.bar.running", "percent" to (part * 100).toInt().coerceIn(0, 100))

    /** The state of a run in one line, for the bar under the points list. */
    fun running(state: DetectState.Running, nowMs: Long = System.currentTimeMillis()): String {
        val progress = DetectProgress.of(state, nowMs)
        return tr("detect.ui.running", "percent" to percent(progress.totalPart), "step" to stage(state.stage), "left" to left(progress.leftSeconds))
    }

    fun step(state: DetectState.Running, progress: DetectProgress): String =
        tr("detect.ui.step", "n" to progress.step, "of" to progress.steps, "step" to stage(state.stage))

    fun percent(part: Double?): String = if (part == null) "" else tr("detect.ui.percent", "n" to (part * 100).toInt().toString())

    /** The time estimate, in round numbers: an estimate is not exact. */
    fun left(seconds: Long?): String = when {
        seconds == null -> tr("detect.ui.left.estimating")
        seconds < 45 -> tr("detect.ui.left.lessMin")
        seconds < 3600 -> tr("detect.ui.left.m", "m" to ((seconds + 30) / 60).toString())
        else -> tr(
            "detect.ui.left.hm",
            "h" to (seconds / 3600).toString(),
            "m" to ((seconds % 3600 + 30) / 60).coerceAtMost(59).toString().padStart(2, '0'),
        )
    }

    /**
     * The tooltip of the mark of an automatic clip in the points list. [rough] (A195, the release view): a clip has no
     * winner by design, so the text says only the kind.
     */
    fun rowNote(mark: AutoMarkV1, rough: Boolean = false): String {
        val kind = when (mark.kind) {
            AutoKind.RALLY -> tr("detect.ui.mark.rally")
            AutoKind.SHORT -> tr("detect.ui.mark.short")
            AutoKind.FAULT -> tr("detect.ui.mark.fault")
        }
        return when {
            mark.kind == AutoKind.FAULT || rough -> kind
            mark.winnerPercent == null -> tr("detect.ui.mark.noWinner", "kind" to kind)
            else -> tr("detect.ui.mark.confidence", "kind" to kind, "percent" to mark.winnerPercent.toString())
        }
    }

    fun reason(reason: ScoreReason?): String = when (reason) {
        null -> tr("detect.ui.reason.none")
        ScoreReason.PLAYERS_CALL -> tr("detect.ui.reason.playersCall")
        ScoreReason.REPLAYED -> tr("detect.ui.reason.replayed")
        ScoreReason.SCORE_LOST -> tr("detect.ui.reason.scoreLost")
    }

    /** The text of a result that does not import ([org.litvin.autodetect.DetectImport.check]). */
    fun importProblem(problem: org.litvin.autodetect.ImportProblem): String = when (problem) {
        is org.litvin.autodetect.ImportProblem.NewerVersion ->
            tr("detect.import.newerVersion", "version" to problem.version.toString(), "max" to problem.max.toString())
        is org.litvin.autodetect.ImportProblem.OtherVideo -> tr("detect.import.otherVideo", "name" to problem.name)
    }

    fun imported(plan: ImportPlan): String {
        val faults = if (plan.faultCount > 0) ", " + tr("detect.ui.imported.faults", "count" to plan.faultCount) else ""
        val there = plan.rows.count { it.skipped == SkipReason.OVERLAP }
        val outside = plan.rows.count { it.skipped == SkipReason.OUTSIDE_TRIM }
        val skipped = buildString {
            if (there > 0) append(" ").append(tr("detect.ui.imported.there", "count" to there.toString()))
            if (outside > 0) append(" ").append(tr("detect.ui.imported.outside", "count" to outside.toString()))
        }
        // A159: an import after a rallies-only import fills the clips of that import (DetectImport.upgradableClips).
        val filled = if (plan.updatedCount > 0) " " + tr("detect.import.filled", "count" to plan.updatedCount) else ""
        return tr("detect.ui.imported", "count" to plan.rallyCount, "faults" to faults, "filled" to filled, "skipped" to skipped)
    }

    fun result(result: DetectResult): String {
        val total = result.stageSeconds.values.sum().toLong()
        val time = if (total > 0) " · " + tr("detect.ui.result.time", "time" to duration(total)) else ""
        val partial = if (result.partial) " " + tr("detect.ui.result.partial") else ""
        return tr("detect.ui.result", "partial" to partial, "count" to result.rallies.size.toString(), "time" to time)
    }

    /** All warnings of a result (G13), one on each line, or null when there is none. */
    fun warnings(warnings: List<String>): String? =
        warnings.takeIf { it.isNotEmpty() }?.map(::warning)?.joinToString("\n") { if (warnings.size > 1) "• $it" else it }

    /**
     * One warning of a result in the app language when the app knows it, else the English text of the runner. A197 item
     * 29: "no sound in <file>" of the Rough runner (a file of a match of several files with no sound). The serve warnings
     * of the Rough runner: no court found in a doubles match, no serve models.
     */
    fun warning(text: String): String = when (text) {
        org.litvin.autodetect.rough.OnnxRoughRunner.NO_COURT_WARNING -> tr("detect.wiz.noCourt")
        org.litvin.autodetect.rough.OnnxRoughRunner.NO_SERVE_MODELS_WARNING -> tr("detect.wiz.noServeModels")
        org.litvin.autodetect.DetectErrors.SERVE_FAILED -> tr("detect.wiz.serveFailed")
        else -> text.takeIf { it.startsWith(org.litvin.autodetect.rough.OnnxRoughRunner.NO_SOUND_WARNING) }?.let { tr("detect.wiz.noSound", "name" to it.removePrefix(org.litvin.autodetect.rough.OnnxRoughRunner.NO_SOUND_WARNING).trim()) } ?: text
    }


}

/**
 * True for an automatic clip that the user should check first: no winner, a low confidence, or a short point. [rough]
 * (A195, the release view): no winner is normal, so only a short point.
 */
internal fun AutoMarkV1.isWeak(rough: Boolean = false): Boolean =
    kind == AutoKind.SHORT || (!rough && kind == AutoKind.RALLY && (winnerPercent ?: 0) < WEAK_WINNER_PERCENT)

private const val WEAK_WINNER_PERCENT = 70

private val logger = io.github.oshai.kotlinlogging.KotlinLogging.logger {}

/** The "Score reason" row of the Edit point dialog. */
internal class ReasonField(current: ScoreReason?, private val onSave: (ScoreReason?) -> Unit) : PointExtraFields {
    private val choice = SegmentedChoice(
        "points-edit-reason",
        (listOf<ScoreReason?>(null) + ScoreReason.entries).map { SegmentedChoice.Option(it, DetectTexts.reason(it)) },
        columns = 2,
    ).apply { selected = current }
    private val before = current
    private var picked = false

    init {
        choice.onChange { picked = true }
    }

    override val rows: List<JComponent> = listOf(
        DialogKit.field(tr("detect.ui.reasonField"), choice, note = tr("detect.ui.reasonField.note")),
    )

    override fun save() {
        if (picked && choice.selected != before) onSave(choice.selected)
    }
}

/**
 * The row under the points list: one "Detect points" button (A155, the user, 2026-12-10: no review button and no
 * status line). The button has 3 looks:
 * - [Look.IDLE]: no run, or a stopped or failed run of the project: "Detect points".
 * - [Look.RUNNING]: a run of the project goes on: a progress fill and "Detecting points · 37 %" (A154).
 * - [Look.DONE]: the run of the project is finished, the players are not named yet, or the project has automatic
 *   points: a check icon and "Points detected".
 * A click opens the Detect tab ([open], S6), or the wizard window of the lab. The wizard is at the step of the state:
 * the progress, the result, or step 0 of the earlier run (with its review block, S2).
 * The Points tab calls [refresh] when the clips or the project change.
 */
internal class DetectBar(
    /** The detection of the app (A197: the release setup or the lab setup). */
    private val setup: DetectSetup,
    private val host: DetectHost,
    private val nowMs: () -> Long = System::currentTimeMillis,
    /** S6: shows the Detect tab. The default opens the wizard window of the lab ([DetectSetup.openWizard]). */
    private val open: ((DetectBar) -> Unit)? = null,
) : Stack(gap = 6) {
    internal enum class Look { IDLE, RUNNING, DONE }

    private val button = UiButton(DETECT, Material2AL.INSIGHTS).apply { name = "points-detect" }
    private val ticker = Timer(1000) { render() }
    private var unlisten: (() -> Unit)? = null

    /** True when the project has automatic points or a player question that waits (read in [refresh]). */
    private var detected = false

    /** The look of the button now. */
    internal var look = Look.IDLE
        private set

    init {
        name = "points-detect-bar"
        isOpaque = true
        background = Palette.BG
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(8, 12, 8, 12),
        )
        add(JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            add(button, BorderLayout.WEST)
        })
        button.addActionListener { openWizard() }
    }

    /**
     * Opens the detection wizard: the "Detect points" button, and the New project window with the automatic detection
     * (A147, A150 (1)). One wizard for both starts.
     */
    fun openWizard() {
        open?.invoke(this) ?: setup.openWizard(this, host)
    }

    override fun addNotify() {
        super.addNotify()
        unlisten = setup.engine.listen { EventQueue.invokeLater(::refresh) }
        refresh()
    }

    override fun removeNotify() {
        unlisten?.invoke()
        unlisten = null
        ticker.stop()
        super.removeNotify()
    }

    /** Reads the facts of the project (automatic points, a player question that waits) and shows the look. */
    fun refresh() {
        val dir = host.projectDir
        detected = dir != null && (host.autoPoints().isNotEmpty() || PendingPlayers.read(dir) != null)
        render()
    }

    private fun render() {
        val state = setup.engine.state
        if (state is DetectState.Running) ticker.start() else ticker.stop()
        val next = lookOf(state, host.projectDir, detected)
        show(next, if (next == Look.RUNNING) DetectProgress.of(state as DetectState.Running, nowMs()).totalPart else null)
    }

    /** Shows [next]; [part] is the done part of a run for [Look.RUNNING] (A154). */
    internal fun show(next: Look, part: Double? = null) {
        look = next
        button.progress = if (next == Look.RUNNING) part ?: 0.0 else null
        button.kind = if (next == Look.DONE) UiButton.Kind.LIME_OUTLINE else UiButton.Kind.SECONDARY
        button.ikon = if (next == Look.DONE) Material2AL.CHECK_CIRCLE else Material2AL.INSIGHTS
        button.text = when (next) {
            Look.IDLE -> DETECT
            Look.RUNNING -> DetectTexts.runButton(part ?: 0.0)
            Look.DONE -> tr("detect.bar.done")
        }
        button.widthText = if (next == Look.RUNNING) DetectTexts.runButton(1.0) else null
        button.toolTipText = when (next) {
            Look.IDLE -> null
            Look.RUNNING -> tr("detect.bar.running.tooltip")
            Look.DONE -> tr("detect.bar.done.tooltip")
        }
    }

    internal companion object {
        /**
         * The text of the button (also the title of the wizard and the button name in its close note, [DetectWizard]).
         * The user (2026-12-11): in the catalogs, so that a translated close note names the translated button.
         */
        val DETECT get() = tr("detect.bar.detect")

        /**
         * The look for the run [state] and the project [dir]. [detected]: the project has automatic points or a player
         * question that waits. A stopped or failed run of the project shows [Look.IDLE] (A155). A run of another
         * project does not change the look of this project.
         */
        fun lookOf(state: DetectState, dir: File?, detected: Boolean): Look = when {
            dir == null -> Look.IDLE
            state is DetectState.Running && state.projectDir == dir -> Look.RUNNING
            state is DetectState.Failed && state.projectDir == dir -> Look.IDLE
            state is DetectState.Finished && state.projectDir == dir -> Look.DONE
            detected -> Look.DONE
            else -> Look.IDLE
        }
    }
}

internal fun progressLabel(componentName: String) = JLabel(" ").apply {
    name = componentName
    font = UiKit.font(12.5f)
    foreground = Palette.FG
}

/** A progress bar. A null [part] shows an empty bar. */
internal class ProgressLine(componentName: String) : JComponent() {
    var part: Double? = null
        set(value) {
            field = value
            repaint()
        }

    init {
        name = componentName
    }

    override fun getPreferredSize() = Dimension(200, 8)

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = Palette.LINE_2
            g2.fillRoundRect(0, 0, width, height, height, height)
            val filled = ((part ?: 0.0).coerceIn(0.0, 1.0) * width).toInt()
            if (filled > 0) {
                g2.color = Palette.LIME
                g2.fillRoundRect(0, 0, filled.coerceAtLeast(height), height, height, height)
            }
        } finally {
            g2.dispose()
        }
    }
}

/**
 * The question after a run (the players step of the wizard, A136): which player of the project is the player at the
 * near end in one rally? The detection
 * calls the player at the near end of the first rally "player 1", and it follows that player through the end changes.
 * The answer gives its players the names of the project (decision 15).
 *
 * The picture is one where the pose stage found the two players. The player at the near end is bright, and the
 * picture is darker around that player (decision 28). A result with no such picture shows the start of the rally
 * and asks "Who is at the near end?".
 */
internal object PlayerQuestion {
    private const val PICTURE_WIDTH = 640

    /** The wrap width of the question. Swing paints HTML text about 1.3 times wider than the given width. */
    private const val TEXT_WIDTH = PICTURE_WIDTH * 3 / 4

    /** The bright area is the box of the player and this space around it, in px of the shown picture. */
    private const val SPOT_PAD = 10.0
    private const val SPOT_ROUND = 28.0

    /** The dark layers around the bright area: together they take about 65 % of the light. */
    private const val SPOT_LAYERS = 10
    private const val SPOT_LAYER_STEP = 2.0
    private const val SPOT_LAYER_ALPHA = 26

    /**
     * A115: the question [index] of [count], for the look of the players that starts at [lookStart] (s of the video):
     * after a clothes change the shirts do not tell who is who, so the user names the players of each look.
     */
    data class Part(val index: Int, val count: Int, val lookStart: Double)

    /** The title of the question: "Who is at the near end?", with "(1 of 2)" for a look of [part]. */
    fun title(part: Part? = null): String =
        if (part == null) tr("detect.identify.title") else tr("detect.identify.titlePart", "n" to part.index, "of" to part.count)

    /**
     * The user (2026-12-11): the question when the result has no picture of the two players: plain words, no picture.
     * The answers are the players of the project, with their names and colors ([bigAnswers]).
     */
    fun plainBody(): JComponent = Stack(gap = 10).apply {
        name = "detect-player-question"
        add(WrapText(tr("detect.identify.plain"), UiKit.font(15f, UiKit.Weight.SEMIBOLD), Palette.FG_STRONG, 1.35f, TEXT_WIDTH)
            .apply { name = "detect-player-question-title" })
        add(WrapText(tr("detect.identify.plainNote"), UiKit.font(13f), Palette.FG, 1.45f, TEXT_WIDTH)
            .apply { name = "detect-player-question-text" })
    }

    /**
     * The picture and the text of the question (A136: the content of the players step of the wizard). The picture is
     * one of [rally], from [picture], or none when the file does not open.
     */
    fun body(picture: File?, rally: DetectedRally, part: Part? = null): JComponent {
        val image = picture?.let { file -> runCatching { ImageIO.read(file) }.getOrNull() }
        // The highlight of the player shows only with a picture and a box of the detection.
        val box = rally.view?.near?.takeIf { it.size == 4 && image != null }
        val time = Timecode.format(((rally.view?.second?.toDouble() ?: rally.start) * 1000).toLong())
        val looks = when {
            part == null -> ""
            part.index == 1 -> tr("detect.identify.firstLook") + " "
            else -> tr("detect.identify.newLook", "time" to Timecode.format((part.lookStart * 1000).toLong())) + " "
        }
        val question = looks + if (box != null) {
            tr("detect.identify.picture", "time" to time)
        } else {
            tr("detect.identify.noPicture", "time" to time)
        }
        return Stack(gap = 10).apply {
            name = "detect-player-question"
            add(JLabel(title(part)).apply {
                name = "detect-player-question-title"
                font = UiKit.font(15f, UiKit.Weight.SEMIBOLD)
                foreground = Palette.FG_STRONG
            })
            if (image != null) add(Picture(image, PICTURE_WIDTH, box).apply { name = "detect-player-picture" })
            add(JLabel(Html.wrappedTooltip(question, TEXT_WIDTH)).apply {
                name = "detect-player-question-text"
                font = UiKit.font(13f)
                foreground = Palette.FG
            })
        }
    }

    /** A button for each player of [players], with the name and the color of the player. [onAnswer] gets the player. */
    fun answers(players: ScorePlayers, onAnswer: (Int) -> Unit): List<UiButton> = (1..2).map { player ->
        UiButton(players.name(player)).apply {
            name = "detect-near-player-$player"
            icon = Dot(players.color(player))
            addActionListener { onAnswer(player) }
        }
    }

    /**
     * A147 (10): the answers of the players step in the middle of the page: a large button for each player of
     * [players], with the name and the color of the player. [onAnswer] gets the player.
     */
    fun bigAnswers(players: ScorePlayers, onAnswer: (Int) -> Unit): JComponent =
        JPanel(java.awt.FlowLayout(java.awt.FlowLayout.CENTER, 24, 4)).apply {
            name = "detect-near-players"
            isOpaque = false
            (1..2).forEach { player ->
                add(PlayerButton(players.name(player), players.color(player)).apply {
                    name = "detect-near-player-$player"
                    toolTipText = tr("detect.identify.answerTip", "name" to players.name(player))
                    addActionListener { onAnswer(player) }
                })
            }
        }

    private const val BIG_BUTTON_HEIGHT = 56
    private const val BIG_BUTTON_WIDTH = 240
    private const val BIG_DOT = 22

    /** A large answer button: a round mark in the color of the player, and the name. */
    private class PlayerButton(text: String, private val color: java.awt.Color) : javax.swing.JButton(text) {
        private val textFont = UiKit.font(17f, UiKit.Weight.SEMIBOLD)

        init {
            isContentAreaFilled = false
            isBorderPainted = false
            isFocusPainted = false
            isOpaque = false
            isRolloverEnabled = true
            cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
        }

        override fun getPreferredSize(): Dimension {
            val content = BIG_DOT + 14 + kotlin.math.ceil(UiKit.textWidth(text, textFont)).toInt() + 48
            return Dimension(maxOf(BIG_BUTTON_WIDTH, content), BIG_BUTTON_HEIGHT)
        }

        override fun getMinimumSize() = preferredSize
        override fun getMaximumSize() = preferredSize

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val hover = model.isRollover && isEnabled
                g2.color = if (hover) Palette.RAISED_2 else Palette.RAISED
                g2.fillRoundRect(0, 0, width - 1, height - 1, 12, 12)
                g2.color = if (hover) Palette.HOVER_LINE else Palette.LINE_2
                g2.drawRoundRect(0, 0, width - 1, height - 1, 12, 12)
                g2.font = textFont
                val fm = g2.fontMetrics
                val textWidth = fm.stringWidth(text)
                val x = (width - (BIG_DOT + 14 + textWidth)) / 2
                g2.color = color
                g2.fillOval(x, (height - BIG_DOT) / 2, BIG_DOT, BIG_DOT)
                g2.color = Palette.FG_STRONG
                g2.drawString(text, x + BIG_DOT + 14, (height + fm.ascent - fm.descent) / 2)
            } finally {
                g2.dispose()
            }
        }
    }

    /** The highest picture of the question, so that the answers stay in the window (A147 (3)). */
    private const val MAX_PICTURE_HEIGHT = 460

    /**
     * A picture of the video, [shownWidth] wide before the layout. It grows with the width of its column up to
     * [MAX_PICTURE_HEIGHT] (A147 (3)), in the middle of its space. With a [box] (x1, y1, x2, y2 in px of the picture),
     * the picture is darker around the box. The edge of the bright area is soft.
     */
    private class Picture(private val image: Image, private val shownWidth: Int, private val box: List<Double>? = null) :
        JComponent(), org.litvin.ui.commons.HeightForWidth {
        private val aspect = image.getHeight(null).toDouble() / image.getWidth(null).coerceAtLeast(1)

        override fun getPreferredSize() = Dimension(shownWidth, (shownWidth * aspect).toInt())

        override fun heightForWidth(width: Int): Int = minOf((width * aspect).toInt(), maxOf(preferredSize.height, MAX_PICTURE_HEIGHT))

        override fun paintComponent(g: Graphics) {
            val shownWidth = minOf(width, (height / aspect).toInt()).coerceAtLeast(1)
            val shownHeight = (shownWidth * aspect).toInt()
            val g2 = UiKit.smooth(g)
            try {
                g2.translate((width - shownWidth) / 2, 0)
                g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g2.drawImage(image, 0, 0, shownWidth, shownHeight, null)
                if (box != null) {
                    val scale = shownWidth.toDouble() / image.getWidth(null).coerceAtLeast(1)
                    val x = box[0] * scale - SPOT_PAD
                    val y = box[1] * scale - SPOT_PAD
                    val w = (box[2] - box[0]) * scale + 2 * SPOT_PAD
                    val h = (box[3] - box[1]) * scale + 2 * SPOT_PAD
                    // Thin dark layers, each one a little farther from the player: together they make a soft edge.
                    g2.color = Palette.withAlpha(Palette.SCRIM, SPOT_LAYER_ALPHA)
                    for (layer in 0 until SPOT_LAYERS) {
                        val grow = layer * SPOT_LAYER_STEP
                        val round = SPOT_ROUND + 2 * grow
                        val around = java.awt.geom.Area(java.awt.Rectangle(0, 0, shownWidth, shownHeight))
                        around.subtract(java.awt.geom.Area(
                            java.awt.geom.RoundRectangle2D.Double(x - grow, y - grow, w + 2 * grow, h + 2 * grow, round, round),
                        ))
                        g2.fill(around)
                    }
                }
            } finally {
                g2.dispose()
            }
        }
    }

    /** The color of a player as a round icon. */
    private class Dot(private val color: java.awt.Color, private val size: Int = 12) : javax.swing.Icon {
        override fun getIconWidth() = size
        override fun getIconHeight() = size
        override fun paintIcon(component: Component?, g: Graphics, x: Int, y: Int) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = color
                g2.fillOval(x + 1, y + 1, size - 2, size - 2)
            } finally {
                g2.dispose()
            }
        }
    }
}
