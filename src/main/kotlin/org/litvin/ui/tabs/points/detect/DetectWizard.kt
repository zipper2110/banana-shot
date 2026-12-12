package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectMode
import org.litvin.autodetect.DetectPlan
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectRunner
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.PlanStage
import org.litvin.autodetect.PlanState
import org.litvin.autodetect.SkipReason
import org.litvin.i18n.tr
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Html
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.GraphicsEnvironment
import java.awt.Insets
import java.awt.Rectangle
import java.awt.Window
import java.awt.event.ActionEvent
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import kotlin.concurrent.thread
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.DefaultListCellRenderer
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.KeyStroke
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.WindowConstants

/**
 * The texts of the detection wizard (A136, A147). Casual and simple words, as in the site copy. The user (2026-12-11):
 * all texts are catalog texts ("detect.wiz.*").
 */
internal object WizardTexts {
    val TITLE get() = DetectBar.DETECT
    val SUB get() = tr("detect.wizard.sub")

    val ROW_EARLIER get() = tr("detect.wiz.row.earlier")
    val ROW_NOTICE get() = tr("detect.wiz.row.notice")
    val ROW_RANGE get() = tr("detect.wiz.row.range")
    val ROW_PLAYERS_SCORE get() = tr("detect.wiz.row.playersScore")
    val ROW_SETTINGS get() = tr("detect.wiz.row.settings")
    val ROW_DETECTION get() = tr("detect.wiz.row.detection")
    val ROW_IDENTIFY get() = tr("detect.wiz.row.identify")
    val ROW_REVIEW get() = tr("detect.wiz.row.review")
    val ROW_FAILED get() = tr("detect.wiz.row.failed")
    val ROW_STOPPED get() = tr("detect.wiz.row.stopped")
    val NEXT get() = tr("detect.wiz.next")
    val BACK get() = tr("detect.wiz.back")
    val CANCEL get() = tr("detect.wiz.cancel")
    val CLOSE get() = tr("detect.wiz.close")
    val STOP get() = tr("detect.wiz.stop")
    val EARLIER_TITLE get() = tr("detect.wiz.earlier.title")
    val EARLIER_TITLE_FINISHED get() = tr("detect.wiz.earlier.titleFinished")
    val REVIEW_GROUP get() = tr("detect.wiz.review.group")
    val REVIEW_POINTS get() = tr("detect.wiz.review.points")
    val REVIEW_STATE get() = tr("detect.wiz.review.state")
    val REVIEW_ASK get() = tr("detect.wiz.review.ask")
    val REVIEW_DONE get() = tr("detect.wiz.review.done")
    val START_REVIEW get() = tr("detect.wiz.review.start")
    val CONTINUE_REVIEW get() = tr("detect.wiz.review.continue")
    val BACK_TO_REVIEW get() = tr("detect.wiz.review.backTo")
    val EARLIER_STATE get() = tr("detect.wiz.earlier.state")
    val EARLIER_ERROR get() = tr("detect.wiz.earlier.error")
    val EARLIER_DONE get() = tr("detect.wiz.earlier.done")
    val EARLIER_DETECTED get() = tr("detect.wiz.earlier.detected")
    val EARLIER_ADDED get() = tr("detect.wiz.earlier.added")
    val EARLIER_TIME get() = tr("detect.wiz.earlier.time")
    val EARLIER_AGAIN get() = tr("detect.wiz.earlier.again")
    val EARLIER_CHECKING get() = tr("detect.wiz.earlier.checking")
    val CONTINUE get() = tr("detect.wiz.continue")
    val CONTINUE_TIP get() = tr("detect.wiz.continue.tip")
    val USE_RESULT get() = tr("detect.wiz.useResult")
    val USE_RESULT_TIP get() = tr("detect.wiz.useResult.tip")
    val YES get() = tr("detect.wiz.yes")
    val NOT_YET get() = tr("detect.wiz.notYet")
    val STATE_FINISHED get() = tr("detect.wiz.state.finished")
    val STATE_PARTIAL get() = tr("detect.wiz.state.partial")
    val NOTICE_TITLE get() = tr("detect.wiz.notice.title")
    val NOTICE_APPS get() = tr("detect.wiz.notice.apps")
    val FULL_VIDEO get() = tr("detect.wiz.fullVideo")
    val FULL_VIDEO_TIP get() = tr("detect.wiz.fullVideo.tip")
    val RANGE_NEXT_TIP get() = tr("detect.wiz.range.nextTip")
    val NO_VIDEO get() = tr("detect.wiz.range.noVideo")
    val WHAT get() = tr("detect.wiz.what")
    val CLIPS get() = tr("detect.wiz.clips")
    val BEFORE get() = tr("detect.wiz.clips.before")
    val AFTER get() = tr("detect.wiz.clips.after")
    val START get() = tr("detect.wiz.start")
    val NO_RESULT get() = tr("detect.wiz.noResult")
    val NEEDS_VIDEO get() = tr("detect.wiz.needsVideo")
    val ALREADY_RUNNING get() = tr("detect.wiz.alreadyRunning")
    val STOPPED get() = tr("detect.wiz.stopped")
    val TOTAL get() = tr("detect.wiz.total")
    val STOP_TIP get() = tr("detect.wiz.stop.tip")
    val CLOSE_RUN_TIP get() = tr("detect.wiz.close.runTip")
    val FAILED_TITLE get() = tr("detect.wiz.failed.title")
    val STOPPED_TITLE get() = tr("detect.wiz.stopped.title")
    val WHAT_HAPPENED get() = tr("detect.wiz.failed.whatHappened")
    val FAILED_STEP get() = tr("detect.wiz.failed.step")
    val STOPPED_STEP get() = tr("detect.wiz.stopped.step")
    val LOG_FILE get() = tr("detect.wiz.failed.logFile")
    val SAVED_NOTE get() = tr("detect.wiz.failed.savedNote")
    val TRY_AGAIN get() = tr("detect.wiz.tryAgain")
    val TRY_AGAIN_TIP get() = tr("detect.wiz.tryAgain.tip")
    val NO_POINTS_TITLE get() = tr("detect.wiz.noPoints.title")
    val OPEN_REVIEW get() = tr("detect.wiz.openReview")

    fun reviewCounts(detected: Int, reviewed: Int) = tr("detect.wiz.review.counts", "detected" to detected, "reviewed" to reviewed)
    fun stoppedBefore(stage: String) = tr("detect.wiz.earlier.stoppedBefore", "stage" to stage)

    /** A152: the reason of a step that runs again, from the reason code of its plan stage. */
    fun againReason(stage: PlanStage): String = when (stage.reason) {
        PlanStage.Reason.KEY -> tr("detect.wiz.again.key")
        PlanStage.Reason.RANGE -> tr("detect.wiz.again.range")
        PlanStage.Reason.FOLLOWS -> stage.after?.let(EarlierRun::stage)?.let { tr("detect.wiz.again.after", "stage" to DetectTexts.stage(it)) }
            ?: tr("detect.wiz.again.earlier")
        PlanStage.Reason.FORCE -> tr("detect.wiz.again.force")
        PlanStage.Reason.NO_FILE -> tr("detect.wiz.again.noFile")
        else -> stage.reason
    }

    /** The "Runs again" line: each step with its reason. */
    fun runsAgain(steps: List<Pair<DetectStage, PlanStage>>) =
        steps.joinToString(", ") { (step, stage) -> tr("detect.wiz.again.item", "step" to DetectTexts.stage(step), "reason" to againReason(stage)) }
    fun stateStopped(stage: String?) = if (stage == null) tr("detect.wiz.state.notFinished") else tr("detect.wiz.state.stoppedDuring", "stage" to stage)
    fun stateFailed(stage: String?) = if (stage == null) tr("detect.wiz.state.failed") else tr("detect.wiz.state.failedDuring", "stage" to stage)
    fun doneSteps(done: Int, all: Int) = tr("detect.wiz.doneSteps", "done" to done, "all" to all)
    fun rallies(count: Int) = tr("detect.wiz.rallies", "count" to count)

    /** The close note of the start and run steps (the button name is the text of [DetectBar]). */
    val NOTICE_CLOSE get() = tr("detect.closeNote", "button" to DetectBar.DETECT)

    fun seconds(value: Double) = if (value == value.toLong().toDouble()) tr("detect.wiz.seconds", "n" to value.toLong()) else tr("detect.wiz.seconds", "n" to value)
    fun failed(message: String) = tr("detect.wiz.failedMessage", "message" to message)
    fun otherProject(name: String) = tr("detect.wiz.otherProject", "name" to name)
    fun noVideoFile(message: String?) = tr("detect.wiz.noVideoFile", "message" to message)
    fun noResultFile(message: String?) = tr("detect.wiz.noResultFile", "message" to message)

    fun noPointsWhy(plan: ImportPlan): String {
        val there = plan.rows.count { it.skipped == SkipReason.OVERLAP }
        val outside = plan.rows.count { it.skipped == SkipReason.OUTSIDE_TRIM }
        return when {
            plan.rows.isEmpty() -> tr("detect.wiz.noPoints.noRally")
            there > 0 && outside > 0 -> tr("detect.wiz.noPoints.both", "there" to there, "outside" to outside)
            there > 0 -> tr("detect.wiz.noPoints.there", "there" to there)
            outside > 0 -> tr("detect.wiz.noPoints.outside", "outside" to outside)
            else -> tr("detect.wiz.noPoints.none")
        }
    }
}

/**
 * A148 (S5): the computer check of step 1. The wizard puts [component] under the notice. [belowMinimum] changes the
 * Next button to "Proceed anyway". [setVideoSeconds] gives the length of video that the run detects.
 */
internal interface ComputerCheckSlot {
    val component: JComponent
    val belowMinimum: Boolean

    /** A159: the estimated seconds of a full run (the level Medium) of the range on this computer, or null. */
    val runSeconds: Double? get() = null

    /** A166: the estimated seconds of a Basic Rough run (no ball stages) of the range on this computer, or null. */
    val roughSeconds: Double? get() = null

    /** A166: true when the computer has no usable GPU, so the levels with the ball stages run on the CPU (slow). */
    val noGpu: Boolean get() = false

    /** The name of the class of the computer ("Fast"), or null while the check runs. The settings step shows it. */
    val className: String? get() = null
    fun setVideoSeconds(seconds: Double?)

    /** Runs [action] on the EDT when [belowMinimum] can have changed (the check runs on a thread of its own). */
    fun whenChanged(action: () -> Unit) {}
}

/**
 * A150 (S3): the page of step 3, the players and the final score. [check] gives an error text, or null when the page
 * can go on. [save] writes the names, the colors and the final score into the project.
 */
internal interface PlayersScorePage {
    val component: JComponent
    fun check(): String?
    fun save()
}

/**
 * What the players and score page gets: the project, its video, the match range of step 2, and the players. A150: also
 * the [host] (the rules, the values of the project and their save) and the [lab] (the shirt color check).
 */
internal data class PlayersScoreContext(
    val projectDir: File,
    val video: File?,
    val rangeMs: LongRange?,
    val players: ScorePlayers,
    val host: DetectHost,
    val lab: org.litvin.autodetect.DetectLab?,
)

/**
 * The parts of other streams in the wizard (A147). Each part is a factory, or null when the part is not there yet:
 * then the wizard works without it (no computer check, no players and score step, no live load).
 */
internal object WizardParts {
    /** A148 (S5): the computer check for the lab work root (its free disk) and the seconds of video of the run. */
    fun computerCheck(roughOnly: Boolean): (File?, Double?) -> ComputerCheckSlot = { workRoot, seconds ->
        ComputerCheckAdapter(ComputerCheckPanel(workRoot, seconds, roughOnly = roughOnly))
    }
    val playersScore: ((PlayersScoreContext) -> PlayersScorePage)? = { PlayersScoreStep.create(it, it.host, it.lab) }

    /** A148 (S5): the live CPU, RAM and GPU load under the bars of the progress step. */
    val liveLoad: (() -> JComponent)? = { LoadStrip() }

    /** A169: the video check of A168 (S5) before the run. */
    val videoCheck: ((org.litvin.autodetect.DetectLab) -> org.litvin.autodetect.VideoCheckSource)? = { org.litvin.autodetect.VideoCheck(it) }
}

/** The computer check of A148 in the slot of step 1. */
internal class ComputerCheckAdapter(private val panel: ComputerCheckPanel) : ComputerCheckSlot {
    override val component: JComponent get() = panel.component
    override val belowMinimum: Boolean get() = panel.belowMinimum
    override val runSeconds: Double? get() = panel.check?.runSeconds
    override val roughSeconds: Double? get() = panel.check?.roughSeconds
    override val noGpu: Boolean
        get() = panel.check?.facts?.gpuKind.let { it == org.litvin.autodetect.GpuKind.OTHER || it == org.litvin.autodetect.GpuKind.NONE }
    override val className: String? get() = panel.check?.speedClass?.let(ComputerCheckTexts::className)
    override fun setVideoSeconds(seconds: Double?) = panel.setRangeSeconds(seconds)
    override fun whenChanged(action: () -> Unit) {
        panel.onResult = { action() }
    }
}

/**
 * The detection wizard (A136, A147; the user's wizard feedback of 2026-12-09). One window with a step row:
 * 0 an earlier run (only when there is one: reuse it or reset all), 1 the notice and the computer check, 2 the match
 * range (A81), 3 the players and the score (A150), 4 the settings, 5 the progress, 6 identify the players (A115, one
 * question for each look). Then the review window opens: it stays a window of its own, and it is the end of the step
 * row. A failed or stopped run ends at the end step "Failed" (or "Stopped"), and the step row crosses out the
 * detection step. An import that adds no point ends at a page that tells why.
 *
 * The window is 80 % of the screen and keeps its size and place on each step. It is a frame with the title bar of the
 * system, as the review window: the maximize button and a double click on the title make it as large as the screen.
 * While it is open, the main window is disabled ([OwnerBlock]), as under a modal dialog. The
 * pages are in a column that grows with the window. The buttons of each step are in one row right under the page, at
 * the left edge of the page (A151). A page that is taller than the window scrolls, and its buttons stay in view.
 *
 * A closed wizard does not stop a run. "Detect points" opens the wizard again at step 5 during a run of the project,
 * at step 6 when the run has a result or when a player question is open (also after an app exit), at step 0 when the
 * project has an earlier run, and else at step 1.
 *
 * Component IDs: detect-wizard, detect-wizard-steps, detect-actions, detect-button-row, detect-earlier (step 0), detect-notice (step 1),
 * before-detect (step 2), detect-players-score (step 3), detect-settings (step 4), detect-run (step 5),
 * detect-identify (step 6), detect-failed, detect-no-points, detect-next, detect-back, detect-cancel, detect-full,
 * detect-start, detect-continue, detect-use-result, detect-reset, detect-stop, detect-close, detect-try-again,
 * detect-open-review, detect-pad-before, detect-pad-after, detect-detail.
 */
internal class DetectWizard(
    parent: Component,
    private val runner: DetectRunner,
    private val host: DetectHost,
    private val computerCheckPart: ((File?, Double?) -> ComputerCheckSlot)? = WizardParts.computerCheck(runner.lab.roughOnly),
    private val playersScorePart: ((PlayersScoreContext) -> PlayersScorePage)? = WizardParts.playersScore,
    private val liveLoadPart: (() -> JComponent)? = WizardParts.liveLoad,
    /** A152: the plan of `detect.py --plan` for a video, a work folder and the settings of a run; null: no plan. */
    private val planReader: ((File, File, Map<String, Any>) -> DetectPlan?)? = { video, work, settings ->
        org.litvin.autodetect.DetectPlanReader.read(runner.lab, video, work, settings)
    },
    /** The erase question of step 0 (the user, 2026-12-10): true when the user said yes. Tests give an answer. */
    private val confirmErase: (Component) -> Boolean = ::askErase,
    /**
     * A169: the video check after the settings; null: no video check step, and the settings step has the start button.
     * Tests give a fake.
     */
    private val videoCheckPart: ((org.litvin.autodetect.DetectLab) -> org.litvin.autodetect.VideoCheckSource)? = WizardParts.videoCheck,
    /**
     * A194 (the user, 2026-12-12): the view of the first release, Basic Rough only. The wizard has no players and score
     * step, no settings step and no identify step: (earlier run), computer check, match range, "Check and start" (the
     * video check, the run time and the clip times, and the start), detection, review. The points get no winners. False:
     * the lab view with all steps. The lab switch is [org.litvin.autodetect.DetectLab.labTools].
     */
    private val roughOnly: Boolean = runner.lab.roughOnly,
) {
    /** The steps of the wizard, in order. [FAILED] and [NO_POINTS] are end steps. */
    enum class Step { EARLIER, NOTICE, RANGE, PLAYERS_SCORE, SETTINGS, VIDEO_CHECK, PROGRESS, IDENTIFY, FAILED, NO_POINTS }

    /** The main window of the app: disabled while the wizard is open. */
    private val owner: Window? = parent as? Window ?: SwingUtilities.getWindowAncestor(parent)

    /** The wizard window: a frame, so that its title bar has the maximize button, as the review window has. */
    private val frame = JFrame(WizardTexts.TITLE).apply {
        defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
        owner?.iconImages?.takeIf { it.isNotEmpty() }?.let { iconImages = it }
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "detect-escape")
        rootPane.actionMap.put("detect-escape", object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent?) = dispose()
        })
    }
    private val block = OwnerBlock(owner, frame)
    private val saved = runner.loadSettings()

    /** The step that the wizard shows. */
    var step = Step.NOTICE
        private set

    internal val steps = StepRow(emptyList()).apply { name = "detect-wizard-steps" }
    private val page = Stack().apply { name = "detect-wizard-page" }
    private val detail = DialogKit.errorLine("detect-detail")
    /** A151: the buttons of the step, in one row right under the page. The wizard has no bottom button panel. */
    private val actions = JPanel(BorderLayout()).apply {
        isOpaque = false
        name = "detect-actions"
        border = BorderFactory.createEmptyBorder(ACTIONS_TOP, DialogKit.PAD_X, ACTIONS_BOTTOM, DialogKit.PAD_X)
    }

    // Step 0: the earlier run, and "Erase the run results and start over".
    private var earlier: EarlierRun? = null
    private var showsEarlier = false
    private var checkingPlan = false

    /** The earlier run of step 0, or null. */
    internal val earlierRun: EarlierRun? get() = earlier

    // Step 1: the computer check.
    private val computerCheck: ComputerCheckSlot? by lazy {
        computerCheckPart?.invoke(runner.lab.workRoot.takeIf { it.isNotBlank() }?.let(::File), detectSeconds())?.also { check -> check.whenChanged { if (step == Step.NOTICE) setButtons() } }
    }

    // Step 3: the players and the score.
    private var playersScore: PlayersScorePage? = null

    // Step 4: the settings.
    // A159 (the user, 2026-12-10): the level of the run. Each option has its name and what it detects; the note under
    // the choice says more about the selected level and gives its estimated run time.
    private val scope = SegmentedChoice(
        "detect-scope",
        DetectLevel.entries.map { SegmentedChoice.Option(it, tr(LEVEL_KEYS.getValue(it)[0]), tr(LEVEL_KEYS.getValue(it)[1])) },
    ).apply {
        selected = saved.effectiveLevel
        onChange { showLevelNote() }
    }

    // The user (2026-12-10, "Basic has 2 modes", "Mode names"): the switch shows in all levels. Basic: Rough by default,
    // Precise can be chosen. Medium and Advanced: Precise, and Rough is disabled; the note says why.
    private var basicMode: DetectMode = if (saved.effectiveLevel == DetectLevel.BASIC) saved.effectiveMode else DetectMode.ROUGH
    private val mode = SegmentedChoice(
        "detect-mode",
        DetectMode.entries.map { SegmentedChoice.Option(it, tr(MODE_KEYS.getValue(it)[0]), tr(MODE_KEYS.getValue(it)[1])) },
    ).apply {
        onChange { if (scope.selected == DetectLevel.BASIC) basicMode = it; showLevelNote() }
    }
    // The user (2026-12-11, "Settings step time block"): the note of the level is in the normal size and a bright
    // color, so that the user reads it. The time is in a block of its own under the switches ([timeText]).
    private val levelNote = WrapText("", UiKit.font(13.5f), Palette.FG, 1.45f, BODY_WIDTH - 60).apply { name = "detect-level-note" }
    private val timeText = WrapText("", UiKit.font(13.5f), Palette.FG, 1.45f, BODY_WIDTH - 60).apply { name = "detect-time-text" }

    /**
     * A159: the estimated run time of each level, in seconds (empty until the estimate is there, or with no estimate).
     * Basic is Rough Basic; Precise Basic uses the time of Medium.
     */
    internal var levelSeconds: Map<DetectLevel, Double> = emptyMap()
        private set

    /** True while the plans of [estimateLevels] run. */
    private var estimating = false

    /** The plan seconds of each set of run settings (NaN: no estimate from the plan). The plan runs once for each set. */
    private val planCache = java.util.concurrent.ConcurrentHashMap<Map<String, Any>, Double>()
    private val padBefore = padChoice("detect-pad-before", saved.padBeforeMs)
    private val padAfter = padChoice("detect-pad-after", saved.padAfterMs)
    private val status = JLabel(" ").apply {
        name = "detect-status"
        font = UiKit.font(12.5f)
        foreground = Palette.FG
    }

    // A169: the video check step. The check runs once for each wizard: its result has the score of each level.
    private val videoCheck: org.litvin.autodetect.VideoCheckSource? by lazy { videoCheckPart?.invoke(runner.lab) }
    private var checkOutcome: org.litvin.autodetect.VideoCheckOutcome? = null
    private var checking = false
    private val checkBar = ProgressLine("detect-vcheck-bar")
    private val checkCount = JLabel(" ").apply {
        name = "detect-vcheck-count"
        font = UiKit.font(12.5f)
        foreground = Palette.FG_2
    }
    internal val filmingTips by lazy { FilmingTips() }

    // Step 5: the progress.
    private val stepText = progressLabel("detect-step")
    private val stepPercent = progressLabel("detect-step-percent")
    private val stepBar = ProgressLine("detect-step-bar")
    private val totalText = progressLabel("detect-total")
    private val totalPercent = progressLabel("detect-total-percent")
    private val totalBar = ProgressLine("detect-total-bar")
    private val runState = JLabel(" ").apply {
        name = "detect-run-state"
        font = UiKit.font(13f)
        foreground = Palette.FG
    }

    private val noticePage by lazy { noticePage() }
    private val settingsPage by lazy { settingsPage() }
    private val runPage by lazy { runPage() }

    // Step 2: the video of the step, from the Points tab, and the choice of the user.
    private var rangeVideo: RangeVideo? = null
    private var rangeView: BeforeDetection? = null
    private var rangeChoice: MatchRangeChoice? = null

    /** The choice of step 2, or null before the user leaves step 2. */
    internal val choice: MatchRangeChoice? get() = rangeChoice

    // Step 6: the result, its questions (one for each look of the players), and the answers so far.
    private var resultFile: File? = null
    private var result: DetectResult? = null
    private var questions: List<Pair<Int?, DetectedRally>> = emptyList()

    /** True when the result has no rally for a question with a picture, but winners: one plain question (the user, 2026-12-11). */
    private var plainQuestion = false
    private val answers = ArrayList<Pair<Int?, Boolean>>()

    // The end steps: the facts of the failed run, and the plan of an import with no new point.
    private var failure: EarlierRun? = null
    private var failureStopped = false
    private var emptyPlan: ImportPlan? = null

    /** True while the wizard adds the points of a result, so that a second state event does not add them again. */
    private var adding = false

    private val ticker = Timer(1000) { render() }
    private var unlisten: (() -> Unit)? = null

    /** Opens the wizard at the step of the state of the runner. The main window is disabled until the wizard closes. */
    fun open() {
        open(visible = true)
    }

    /**
     * Disables the main window, builds the wizard and shows it when [visible] (the tests build it off the screen). When
     * the build fails, the main window is enabled again.
     */
    internal fun open(visible: Boolean): JFrame {
        block.block()
        try {
            build()
            if (visible) frame.isVisible = true
        } catch (e: Throwable) {
            frame.dispose()
            block.release()
            throw e
        }
        return frame
    }

    /** Builds the wizard at the step of the state of the runner, 80 % of the screen and in its middle, without showing it. */
    internal fun build(): JFrame {
        frame.name = "detect-wizard"
        frame.isResizable = true
        // A195: the release view has the Preview mark in place of "lab feature"
        val title = DialogKit.head(WizardTexts.TITLE, if (roughOnly) tr("detect.wizard.subPreview") else WizardTexts.SUB)
        val head = Stack(gap = 0).apply {
            add(title)
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                border = BorderFactory.createEmptyBorder(6, DialogKit.PAD_X, 10, DialogKit.PAD_X)
                add(steps, BorderLayout.CENTER)
            })
        }
        val body = Stack(pad = Insets(8, DialogKit.PAD_X, 0, DialogKit.PAD_X), gap = 0).apply { add(page) }
        val scroll = DialogKit.scrollBody(body)
        val center = PageAndActions(scroll, actions)
        // The scroll pane is a validate root: a page that grows or shrinks must also move the buttons.
        scroll.viewport.view.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(event: ComponentEvent?) = center.revalidate()
        })
        frame.contentPane = JPanel(BorderLayout()).apply {
            background = Palette.OVERLAY
            add(head, BorderLayout.NORTH)
            add(center, BorderLayout.CENTER)
        }
        // Each way out (a button, the X, Alt+F4, Escape, "Open review") disposes the frame: the main window is enabled again.
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(event: WindowEvent?) {
                try {
                    unlisten?.invoke()
                    ticker.stop()
                    cancelVideoCheck()
                    releaseVideo()
                    runner.saveSettings(settings())
                } finally {
                    block.release()
                }
            }
        })
        unlisten = runner.listen { EventQueue.invokeLater(::render) }
        startStep()
        frame.pack()
        placeOnScreen()
        return frame
    }

    /** The first step: the state of the runner, an open player question, an earlier run, or the notice. */
    private fun startStep() {
        val state = runner.state
        val dir = host.projectDir
        val pending = dir?.let(PendingPlayers::read)
            ?.let { p -> File(File(dir, DetectImport.FOLDER), p.resultFile).takeIf { it.isFile }?.let { it to p } }
        earlier = dir?.let { EarlierRun.read(it, workDir()) }
        // A155: a finished run of now whose result is added to the project is at its review: the wizard opens step 0.
        val finishedNow = state is DetectState.Finished && state.projectDir == dir &&
            !EarlierRun.imported(dir!!, state.resultFile)
        // Step 0 is in the step row only when the wizard starts there: a run of now is not an earlier run.
        showsEarlier = earlier != null && !(state is DetectState.Running && state.projectDir == dir) &&
            !finishedNow && pending == null
        when {
            state is DetectState.Running && state.projectDir == dir -> show(Step.PROGRESS)
            finishedNow && state is DetectState.Finished -> {
                show(Step.NOTICE)
                askPlayers(state.resultFile)
            }
            pending != null -> {
                show(Step.NOTICE)
                askPlayers(pending.first, pending.second.answers.map { it.look to it.swapped })
            }
            earlier != null -> {
                checkPlan()
                show(Step.EARLIER)
            }
            else -> show(Step.NOTICE)
        }
    }

    /**
     * A152: reads the plan of the earlier run outside the event thread (some seconds), with the saved settings and the
     * range of that run, as "Continue the run" uses them. Step 0 shows the facts of the log until the plan is there, and
     * keeps them when there is no plan.
     */
    private fun checkPlan() {
        val run = earlier ?: return
        val read = planReader ?: return
        val video = host.video ?: return
        val work = run.work ?: return
        val settings = runner.settingsJson(settings(), run.rangeMs)
        checkingPlan = true
        thread(name = "autodetect-plan", isDaemon = true) {
            val plan = runCatching { read(video, work, settings) }.getOrNull()
            EventQueue.invokeLater { applyPlan(run, plan) }
        }
    }

    /** Step 0 with the plan of [run] (null: no plan, the facts of the log stay). */
    internal fun applyPlan(run: EarlierRun, plan: DetectPlan?) {
        checkingPlan = false
        if (earlier !== run) return
        if (plan != null) earlier = run.withPlan(plan)
        if (step == Step.EARLIER && frame.isDisplayable) show(Step.EARLIER)
    }

    /** The work folder of the project video in the lab, or null when the project has no single video file. */
    private fun workDir(): File? {
        val dir = host.projectDir ?: return null
        val video = host.video ?: return null
        return runCatching { File(runner.lab.workRoot, DetectRunner.workName(dir, video)) }.getOrNull()
    }

    /** The length of the video that the run detects: the match range, the trim, or the full video. */
    private fun detectSeconds(): Double? {
        (rangeChoice as? MatchRangeChoice.Range)?.range?.let { return (it.endMs - it.startMs) / 1000.0 }
        host.trimRangeMs?.let { return (it.last - it.first) / 1000.0 }
        return host.videoSeconds
    }

    // ---- The window.

    /** 80 % of the screen area of the owner (no taskbar), in the middle of it. */
    private fun placeOnScreen() {
        val area = screenArea()
        val w = (area.width * SCREEN_PART).toInt()
        val h = (area.height * SCREEN_PART).toInt()
        frame.minimumSize = Dimension(minOf(MIN_WIDTH, area.width), minOf(MIN_HEIGHT, area.height))
        frame.setBounds(area.x + (area.width - w) / 2, area.y + (area.height - h) / 2, w, h)
        frame.validate()
    }

    private fun screenArea(): Rectangle = runCatching {
        val config = owner?.graphicsConfiguration
            ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val bounds = config.bounds
        val insets = frame.toolkit.getScreenInsets(config)
        Rectangle(
            bounds.x + insets.left,
            bounds.y + insets.top,
            bounds.width - insets.left - insets.right,
            bounds.height - insets.top - insets.bottom,
        )
    }.getOrElse { Rectangle(0, 0, 1280, 800) }

    // ---- The steps.

    /**
     * A194: the step with the start button in the release view: "Check and start" (the video check step, or the settings
     * step with no video check).
     */
    private fun checkStep(): Step = if (videoCheckPart != null) Step.VIDEO_CHECK else Step.SETTINGS

    /** The steps of the step row, for the end step of the wizard now. */
    private fun rowSteps(): List<Step> {
        val list = ArrayList<Step>()
        if (showsEarlier) list += Step.EARLIER
        list += listOf(Step.NOTICE, Step.RANGE)
        if (roughOnly) {
            // A194: no players and score, no settings step of its own, no identify step
            list += listOf(checkStep(), Step.PROGRESS)
            if (step == Step.FAILED) list += Step.FAILED
            return list
        }
        if (playersScorePart != null) list += Step.PLAYERS_SCORE
        list += Step.SETTINGS
        if (videoCheckPart != null) list += Step.VIDEO_CHECK
        list += Step.PROGRESS
        list += if (step == Step.FAILED) Step.FAILED else Step.IDENTIFY
        return list
    }

    private fun rowLabel(s: Step): String = when (s) {
        Step.EARLIER -> WizardTexts.ROW_EARLIER
        Step.NOTICE -> WizardTexts.ROW_NOTICE
        Step.RANGE -> WizardTexts.ROW_RANGE
        Step.PLAYERS_SCORE -> WizardTexts.ROW_PLAYERS_SCORE
        Step.SETTINGS, Step.VIDEO_CHECK -> when {
            roughOnly -> tr("detect.wiz.row.checkStart")
            s == Step.SETTINGS -> WizardTexts.ROW_SETTINGS
            else -> VideoCheckTexts.ROW
        }
        Step.PROGRESS -> WizardTexts.ROW_DETECTION
        Step.IDENTIFY, Step.NO_POINTS -> WizardTexts.ROW_IDENTIFY
        Step.FAILED -> if (failureStopped) WizardTexts.ROW_STOPPED else WizardTexts.ROW_FAILED
    }

    private fun syncRow() {
        val row = rowSteps()
        val failed = step == Step.FAILED
        // The review window is the last item of the row, but not after a failed run.
        steps.labels = row.map(::rowLabel) + if (failed) emptyList() else listOf(WizardTexts.ROW_REVIEW)
        steps.firstNumber = if (showsEarlier) 0 else 1
        steps.crossed = if (failed) row.indexOf(Step.PROGRESS) else null
        steps.failedEnd = failed
        // A194: the release view has no identify step: a run with no points is at the review item
        steps.current = if (roughOnly && (step == Step.NO_POINTS || step == Step.IDENTIFY)) row.size
            else row.indexOf(if (step == Step.NO_POINTS) Step.IDENTIFY else step).coerceAtLeast(0)
    }

    /** Goes to [next]: the step row, the page and the buttons of that step. The window keeps its size and place. */
    internal fun show(next: Step) {
        if (step == Step.RANGE && next != Step.RANGE) rangeView?.pause()
        step = next
        syncRow()
        say(" ")
        page.removeAll()
        // Step 2 is the trim editor and uses the full width. The other steps are a column in the middle (A138, A147).
        page.add(
            when (next) {
                Step.EARLIER -> Column(earlierPage())
                Step.NOTICE -> Column(noticePage)
                Step.RANGE -> rangePage()
                Step.PLAYERS_SCORE -> Column(playersScorePage())
                Step.SETTINGS -> Column(settingsPage).also { estimateLevels() }
                Step.VIDEO_CHECK -> Column(videoCheckPage()).also { if (roughOnly) estimateLevels() }
                Step.PROGRESS -> Column(runPage)
                Step.IDENTIFY -> Column(identifyPage())
                Step.FAILED -> Column(failedPage())
                Step.NO_POINTS -> Column(noPointsPage())
            },
        )
        render()
        setButtons()
        page.revalidate()
        frame.validate()
        frame.repaint()
    }

    /**
     * The buttons of the step (A151): one row right under the page, close together, at the left edge of the page.
     * The main button is the last one and has the accent color. The message line of the step is over the row.
     */
    private fun setButtons() {
        val left = ArrayList<JComponent>()
        val right = ArrayList<JComponent>()
        fun back(to: Step) = button(WizardTexts.BACK, "detect-back") { show(to) }
        when (step) {
            Step.EARLIER -> {
                val run = earlier
                // The user (2026-12-10): a red button, as each destructive action.
                left += button(tr("detect.erase"), "detect-reset", UiButton.Kind.DANGER, tr("detect.erase.tip")) { eraseAndStartOver() }
                if (run != null && run.finished && run.result != null) {
                    // A155 detail: only while the result is not added; a second import adds nothing.
                    if (!run.imported) {
                        right += button(WizardTexts.USE_RESULT, "detect-use-result", UiButton.Kind.LIME, WizardTexts.USE_RESULT_TIP) {
                            askPlayers(run.result)
                        }
                    }
                } else {
                    right += button(WizardTexts.CONTINUE, "detect-continue", UiButton.Kind.LIME, WizardTexts.CONTINUE_TIP) {
                        continueRun()
                    }.apply { isEnabled = !runner.isRunning }
                }
            }
            Step.NOTICE -> {
                if (showsEarlier) left += back(Step.EARLIER) else left += button(WizardTexts.CANCEL, "detect-cancel") { frame.dispose() }
                val below = computerCheck?.belowMinimum == true
                right += button(if (below) ComputerCheckTexts.PROCEED_ANYWAY else WizardTexts.NEXT, "detect-next", UiButton.Kind.LIME) {
                    show(Step.RANGE)
                }
            }
            Step.RANGE -> {
                left += back(Step.NOTICE)
                left += button(WizardTexts.FULL_VIDEO, "detect-full", tip = WizardTexts.FULL_VIDEO_TIP) {
                    rangeChoice = MatchRangeChoice.FullVideo
                    afterRange()
                }
                right += button(WizardTexts.NEXT, "detect-next", UiButton.Kind.LIME, WizardTexts.RANGE_NEXT_TIP) {
                    rangeView?.let { rangeChoice = MatchRangeChoice.Range(it.range) }
                    afterRange()
                }.apply { isEnabled = rangeView != null }
            }
            Step.PLAYERS_SCORE -> {
                right += back(Step.RANGE)
                right += button(WizardTexts.NEXT, "detect-next", UiButton.Kind.LIME) { savePlayersScore() }
            }
            Step.SETTINGS -> {
                right += back(if (playersScorePart != null && !roughOnly) Step.PLAYERS_SCORE else Step.RANGE)
                if (videoCheckPart != null) {
                    right += button(WizardTexts.NEXT, "detect-next", UiButton.Kind.LIME) { show(Step.VIDEO_CHECK) }
                } else {
                    right += startButton()
                }
            }
            Step.VIDEO_CHECK -> {
                // A169: the start is on this step. A poor score warns, but the user can start.
                right += back(if (roughOnly) Step.RANGE else Step.SETTINGS)
                right += startButton()
            }
            Step.PROGRESS -> {
                // The user (2026-12-09): during a run, the Close text says that the detection does not stop.
                val running = runner.state is DetectState.Running && mine(runner.state)
                if (running) {
                    left += button(WizardTexts.STOP, "detect-stop", UiButton.Kind.DANGER, WizardTexts.STOP_TIP) { runner.stop() }
                } else {
                    right += back(if (roughOnly) checkStep() else Step.SETTINGS)
                }
                val close = if (running) tr("detect.wizard.closeContinue") else WizardTexts.CLOSE
                right += button(close, "detect-close", tip = WizardTexts.CLOSE_RUN_TIP) { frame.dispose() }
            }
            Step.IDENTIFY -> {
                // A147 (10): no "Later". The question stays open after a close, also after an app exit.
                if (answers.isNotEmpty()) {
                    right += button(WizardTexts.BACK, "detect-back") {
                        answers.removeAt(answers.lastIndex)
                        keepPending()
                        show(Step.IDENTIFY)
                    }
                }
            }
            Step.FAILED -> {
                left += button(WizardTexts.CLOSE, "detect-close") { frame.dispose() }
                right += button(WizardTexts.TRY_AGAIN, "detect-try-again", UiButton.Kind.LIME, WizardTexts.TRY_AGAIN_TIP) {
                    startRun()
                }.apply { isEnabled = !runner.isRunning }
            }
            Step.NO_POINTS -> {
                if (host.autoPoints().isNotEmpty()) {
                    left += button(WizardTexts.OPEN_REVIEW, "detect-open-review") {
                        frame.dispose()
                        EventQueue.invokeLater { host.openReview() }
                    }
                }
                right += button(WizardTexts.CLOSE, "detect-close", UiButton.Kind.LIME) { frame.dispose() }
            }
        }
        val row = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            isOpaque = false
            name = "detect-button-row"
            (left + right).forEachIndexed { i, b ->
                if (i > 0) add(Box.createHorizontalStrut(BUTTON_GAP))
                add(b)
            }
            isVisible = componentCount > 0
        }
        val inner = JPanel(BorderLayout(0, DETAIL_GAP)).apply {
            isOpaque = false
            add(detail, BorderLayout.NORTH)
            add(row, BorderLayout.CENTER)
        }
        actions.removeAll()
        // The row is at the left edge of the page: of the column, or of the full width of the trim editor.
        actions.add(if (step == Step.RANGE && rangeView != null) inner else Column(inner), BorderLayout.CENTER)
        actions.revalidate()
        actions.repaint()
    }

    private fun startButton() = UiButton(WizardTexts.START, Material2MZ.PLAY_ARROW, UiButton.Kind.LIME).apply {
        name = "detect-start"
        isEnabled = !runner.isRunning
        addActionListener { startRun() }
    }

    private fun button(text: String, id: String, kind: UiButton.Kind? = null, tip: String? = null, action: () -> Unit) =
        (if (kind == null) UiButton(text) else UiButton(text, kind = kind)).apply {
            name = id
            toolTipText = tip
            addActionListener { action() }
        }

    // ---- Step 0: the earlier run.

    private fun earlierPage(): JComponent {
        val run = earlier ?: return JPanel()
        val stage = run.openStage?.let(DetectTexts::stage)
        val state = when {
            run.finished && run.partial -> WizardTexts.STATE_PARTIAL
            run.finished -> WizardTexts.STATE_FINISHED
            run.failed -> WizardTexts.stateFailed(stage)
            stage == null && run.nextStage != null -> WizardTexts.stoppedBefore(DetectTexts.stage(run.nextStage))
            else -> WizardTexts.stateStopped(stage)
        }
        val facts = DialogGroup(WizardTexts.ROW_EARLIER, Material2AL.HISTORY, labelWidth = earlierLabelWidth()).apply {
            row(WizardTexts.EARLIER_STATE, fact(state, "detect-earlier-state", if (run.failed) Palette.RED_TEXT else Palette.FG))
            run.error?.let { row(WizardTexts.EARLIER_ERROR, fact(it, "detect-earlier-error", Palette.RED_TEXT)) }
            row(WizardTexts.EARLIER_DONE, fact(doneSteps(run), "detect-earlier-done"))
            if (run.runAgain.isNotEmpty()) {
                row(WizardTexts.EARLIER_AGAIN, fact(WizardTexts.runsAgain(run.runAgain), "detect-earlier-again", Palette.YELLOW_TEXT))
            }
            run.rallies?.let { row(WizardTexts.EARLIER_DETECTED, fact(WizardTexts.rallies(it), "detect-earlier-rallies")) }
            if (run.finished) {
                row(WizardTexts.EARLIER_ADDED, fact(if (run.imported) WizardTexts.YES else WizardTexts.NOT_YET, "detect-earlier-added"))
            }
            run.runSeconds?.let { row(WizardTexts.EARLIER_TIME, fact(DetectTexts.duration(it), "detect-earlier-time")) }
        }
        val title = if (run.finished) WizardTexts.EARLIER_TITLE_FINISHED else WizardTexts.EARLIER_TITLE
        return Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
            name = "detect-earlier"
            add(WrapText(title, UiKit.font(20f, UiKit.Weight.BOLD), Palette.FG_STRONG, 1.3f, NOTICE_WIDTH)
                .apply { name = "detect-earlier-title" })
            if (run.finished) reviewGroup()?.let { add(it) }
            add(facts)
            if (checkingPlan) add(JLabel(WizardTexts.EARLIER_CHECKING).apply {
                name = "detect-earlier-checking"
                font = UiKit.font(12.5f)
                foreground = Palette.FG_3
            })
        }
    }

    /**
     * A155: the review of the points of a finished run, or null when the project has no automatic points (the result
     * is not added). The counts are the counts of the review button of the Points tab: the automatic clips, and the
     * reviewed ones.
     */
    private fun reviewGroup(): JComponent? {
        val auto = host.autoPoints()
        if (auto.isEmpty()) return null
        val reviewed = auto.count { it.auto?.checked == true }
        val done = reviewed == auto.size
        val label = when {
            done -> WizardTexts.BACK_TO_REVIEW
            reviewed == 0 -> WizardTexts.START_REVIEW
            else -> WizardTexts.CONTINUE_REVIEW
        }
        val open = button(label, "detect-earlier-review-open", if (done) UiButton.Kind.SECONDARY else UiButton.Kind.LIME_OUTLINE) {
            frame.dispose()
            EventQueue.invokeLater { host.openReview() }
        }
        return DialogGroup(WizardTexts.REVIEW_GROUP, Material2AL.FACT_CHECK, "detect-earlier-review", earlierLabelWidth()).apply {
            row(WizardTexts.REVIEW_POINTS, fact(WizardTexts.reviewCounts(auto.size, reviewed), "detect-earlier-review-counts"))
            row(WizardTexts.REVIEW_STATE, Stack(pad = Insets(2, 0, 2, 0), gap = 10).apply {
                val text = if (done) WizardTexts.REVIEW_DONE else WizardTexts.REVIEW_ASK
                add(fact(text, "detect-earlier-review-text", if (done) Palette.FG else Palette.YELLOW_TEXT))
                add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                    isOpaque = false
                    add(open)
                })
            })
        }
    }

    /** "4 of 9 steps done" of [run]. A194: the release view counts the Rough stages only. */
    private fun doneSteps(run: EarlierRun): String =
        if (roughOnly) {
            WizardTexts.doneSteps(run.doneStages.count { it in DetectStage.ROUGH }, DetectStage.ROUGH.size)
        } else {
            WizardTexts.doneSteps(run.doneStages.size, DetectStage.entries.size)
        }

    private fun fact(text: String, id: String, color: Color = Palette.FG) =
        WrapText(text, UiKit.font(13.5f), color, 1.4f, NOTICE_WIDTH / 2).apply { name = id }

    /** Step 0 "Continue the run": the earlier run again, with the saved settings and the range of that run. */
    private fun continueRun() {
        val run = earlier ?: return
        rangeChoice = null
        launch(settings(), run.rangeMs)
    }

    // ---- Step 1: the notice and the computer check.

    private fun noticePage(): JComponent = Stack(pad = Insets(18, 0, 8, 0), gap = 18).apply {
        name = "detect-notice"
        add(JLabel(UiKit.icon(Material2MZ.SPEED, 56, Palette.YELLOW)).apply {
            name = "detect-notice-icon"
            horizontalAlignment = SwingConstants.LEFT
        })
        add(WrapText(WizardTexts.NOTICE_TITLE, UiKit.font(22f, UiKit.Weight.BOLD), Palette.FG_STRONG, 1.3f, NOTICE_WIDTH)
            .apply { name = "detect-notice-title" })
        add(noticeLine(Material2AL.APPS, WizardTexts.NOTICE_APPS, "detect-notice-apps"))
        // The computer check shows its own note when the computer is below the minimum (A148). The user (2026-12-11):
        // no time and no mode on this step; the run time is only on the settings step.
        computerCheck?.let { add(it.component) }
    }

    private fun noticeLine(icon: Ikon, text: String, id: String, color: Color = Palette.FG, size: Float = 16f) =
        JPanel(BorderLayout(14, 0)).apply {
            isOpaque = false
            add(JLabel(UiKit.icon(icon, 26, Palette.FG_2)).apply { verticalAlignment = SwingConstants.TOP }, BorderLayout.WEST)
            add(WrapText(text, UiKit.font(size), color, 1.45f, NOTICE_WIDTH - 40).apply { name = id }, BorderLayout.CENTER)
        }

    // ---- Step 2: the match range.

    private fun rangePage(): JComponent {
        if (rangeView == null) {
            rangeVideo = host.openRangeVideo()
            rangeView = rangeVideo?.let(::BeforeDetection)
        }
        return rangeView?.component ?: Column(
            WrapText(WizardTexts.NO_VIDEO, UiKit.font(14f), Palette.FG_2, 1.45f, BODY_WIDTH).apply { name = "detect-range-none" },
        )
    }

    /** After step 2: the players and score step, or the settings when that step is not there. */
    private fun afterRange() {
        computerCheck?.setVideoSeconds(detectSeconds())
        if (roughOnly) {
            show(checkStep())
        } else if (playersScorePart != null) {
            playersScore = null
            show(Step.PLAYERS_SCORE)
        } else {
            show(Step.SETTINGS)
        }
    }

    /** Closes the video of step 2, so that the Points tab has it again. */
    private fun releaseVideo() {
        rangeVideo?.close()
        rangeVideo = null
        rangeView = null
    }

    // ---- Step 3: the players and the score (A150).

    private fun playersScorePage(): JComponent {
        val dir = host.projectDir ?: return JPanel()
        val factory = playersScorePart ?: return JPanel()
        val part = playersScore ?: factory(PlayersScoreContext(dir, host.video, rangeMs(), host.players, host, runner.lab)).also { playersScore = it }
        return part.component.apply { if (name == null) name = "detect-players-score" }
    }

    private fun savePlayersScore() {
        val part = playersScore ?: return show(Step.SETTINGS)
        part.check()?.let { problem ->
            say(problem, Palette.RED)
            return
        }
        part.save()
        show(Step.SETTINGS)
    }

    // ---- Step 4: the settings.

    /** The block of the run time (the user, 2026-12-11). */
    private fun timeGroup() = DialogGroup(tr("detect.time.title"), Material2MZ.SCHEDULE, "detect-time").apply { text(timeText) }

    /** The block of the clip times before and after a rally. */
    private fun clipsGroup() =
        DialogGroup(WizardTexts.CLIPS, Material2AL.ADD, labelWidth = rowLabelWidth(WizardTexts.BEFORE, WizardTexts.AFTER)).apply {
            row(WizardTexts.BEFORE, leftAligned(padBefore))
            row(WizardTexts.AFTER, leftAligned(padAfter))
        }

    private fun settingsPage(): JComponent {
        val detect = DialogGroup(WizardTexts.WHAT, Material2AL.INSIGHTS).apply {
            wide(scope)
            wide(mode)
            text(levelNote)
        }
        val time = timeGroup()
        showLevelNote()
        val clips = clipsGroup()
        return Stack(gap = 12).apply {
            name = "detect-settings"
            if (!roughOnly) add(detect)     // A194: the release view has no level and no mode
            add(time)
            add(clips)
            // The user (2026-12-11): the close note is only where the user starts or watches the run. A WrapText in the
            // stack (no icon row): the stack gives it the height for the width of the page. A169: with the video check,
            // the start and the note are on the next step.
            if (videoCheckPart == null) {
                add(WrapText(WizardTexts.NOTICE_CLOSE, UiKit.font(13.5f), Palette.FG_2, 1.45f, BODY_WIDTH - 60).apply { name = "detect-notice-close" })
            }
            add(status)
        }
    }

    /**
     * The settings of the controls (A147 (5), A149): the scope and the clip times. The other fields keep the values
     * of the simple mode: the defaults of [DetectSettings], not the values of an old settings file.
     */
    private fun settings(
        level: DetectLevel = if (roughOnly) DetectLevel.BASIC else scope.selected ?: DetectLevel.MEDIUM,
        runMode: DetectMode = if (level != DetectLevel.BASIC) DetectMode.PRECISE else if (roughOnly) DetectMode.ROUGH else basicMode,
    ): DetectSettings = DetectSettings(
        level = level,
        mode = runMode,
        padBeforeMs = padBefore.selectedItem as? Int ?: 0,
        padAfterMs = padAfter.selectedItem as? Int ?: 0,
    ).normalized()

    /** The settings of the controls now. For the tests. */
    internal fun currentSettings(): DetectSettings = settings()

    private fun rangeMs(): LongRange? = (rangeChoice as? MatchRangeChoice.Range)?.range?.let { it.startMs..it.endMs }

    /**
     * A159: the mode switch of the selected level and the note of the level. The time block (the user, 2026-12-11)
     * says the class of the computer and the estimated run time of the selected level and mode, when it is known.
     * Only Rough runs with no ball stages, so Precise Basic takes the estimate of Medium.
     */
    private fun showLevelNote() {
        val level = if (roughOnly) DetectLevel.BASIC else scope.selected ?: DetectLevel.MEDIUM
        val basic = level == DetectLevel.BASIC
        mode.selected = if (basic) basicMode else DetectMode.PRECISE
        mode.components.firstOrNull { it.name == "detect-mode-${DetectMode.ROUGH.ordinal}" }?.let { rough ->
            rough.isEnabled = basic
            (rough as? JComponent)?.toolTipText = if (basic) null else tr("detect.mode.needsBall")
        }
        mode.repaint()
        val rough = basic && (roughOnly || basicMode == DetectMode.ROUGH)
        val seconds = levelSeconds[if (rough) DetectLevel.BASIC else DetectLevel.MEDIUM]
        val why = if (basic) "" else " " + tr("detect.mode.needsBall")
        levelNote.runs = listOf(org.litvin.ui.commons.TextRun(tr(LEVEL_KEYS.getValue(level)[2]) + why, UiKit.font(13.5f), Palette.FG))
        timeText.runs = listOf(org.litvin.ui.commons.TextRun(timeLine(level, rough, seconds), UiKit.font(13.5f), Palette.FG))
    }

    /**
     * The text of the time block: "Your computer: Fast. With the selected settings (Basic, Rough), the detection takes
     * about 5 min." While the plans run, it says that the estimate is coming. A166: with no usable GPU, a level with
     * the ball stages gets the warning that it runs on the CPU.
     */
    private fun timeLine(level: DetectLevel, rough: Boolean, seconds: Double?): String {
        val parts = ArrayList<String>()
        computerCheck?.className?.let { parts += tr("detect.time.computer", "class" to it) }
        val runMode = if (rough) DetectMode.ROUGH else DetectMode.PRECISE
        parts += when {
            estimating -> tr("detect.level.estimating")
            seconds != null && roughOnly -> tr("detect.time.estimateRough", "time" to DetectTexts.duration(seconds.toLong()))
            seconds != null -> tr(
                "detect.time.estimate",
                "level" to tr(LEVEL_KEYS.getValue(level)[0]), "mode" to tr(MODE_KEYS.getValue(runMode)[0]),
                "time" to DetectTexts.duration(seconds.toLong()),
            )
            else -> tr("detect.time.unknown")
        }
        if (!rough && computerCheck?.noGpu == true) parts += tr("detect.level.cpuSlow")
        return parts.joinToString(" ")
    }

    /**
     * A159: the estimated run time of each level, outside the event thread. The plan of `detect.py --plan` for the
     * settings of the level gives it when the work folder has the time of each stage that runs (an earlier run on this
     * computer). Else the computer check gives the time of a full run (Medium) and of a Rough Basic run (A166). Advanced is the run of Medium for now. The user (2026-12-10, "Time estimate on the level page"): the plan of
     * each set of run settings runs once ([planCache]); while a plan runs, the note says "estimating".
     */
    private fun estimateLevels() {
        // A194: the check step shows again when the video check ends; the plans that run go on
        if (estimating) return showLevelNote()
        val job = levelJob()
        if (levelKeys().all { planCache.containsKey(it) }) return applyLevelSeconds(job())
        estimating = true
        showLevelNote()
        thread(name = "autodetect-level-plans", isDaemon = true) {
            val seconds = runCatching(job).getOrDefault(emptyMap())
            EventQueue.invokeLater { applyLevelSeconds(seconds) }
        }
    }

    /** The job of [estimateLevels]: it takes the inputs on the event thread and runs outside it. */
    internal fun levelJob(): () -> Map<DetectLevel, Double> {
        val video = host.video
        val work = workDir()
        val read = planReader
        val full = computerCheck?.runSeconds
        val roughFull = computerCheck?.roughSeconds
        val keys = levelKeys()
        val runSettings = mapOf(DetectLevel.BASIC to keys[0], DetectLevel.MEDIUM to keys[1])
        return {
            fun planned(level: DetectLevel): Double? {
                if (read == null || video == null || work == null) return null
                val settings = runSettings.getValue(level)
                val seconds = planCache.getOrPut(settings) {
                    val plan = runCatching { read(video, work, settings) }.getOrNull()
                    val unknown = plan == null ||
                        plan.stages.any { (it.state == PlanState.RERUN || it.state == PlanState.MISSING) && it.seconds == null }
                    plan?.seconds?.takeIf { !unknown } ?: Double.NaN
                }
                return seconds.takeUnless { it.isNaN() }
            }
            val medium = planned(DetectLevel.MEDIUM) ?: full
            val basic = planned(DetectLevel.BASIC) ?: roughFull
            buildMap {
                basic?.let { put(DetectLevel.BASIC, it) }
                medium?.let { put(DetectLevel.MEDIUM, it); put(DetectLevel.ADVANCED, it) }
            }
        }
    }

    /** The run settings of the 2 plans of the levels: Rough Basic (no ball stages), and Medium (also Precise Basic and Advanced). */
    private fun levelKeys(): List<Map<String, Any>> = listOf(
        runner.settingsJson(settings(DetectLevel.BASIC, DetectMode.ROUGH), rangeMs()),
        runner.settingsJson(settings(DetectLevel.MEDIUM), rangeMs()),
    )

    /** Shows the estimates of [estimateLevels] in the note of the level. */
    internal fun applyLevelSeconds(seconds: Map<DetectLevel, Double>) {
        levelSeconds = seconds
        estimating = false
        showLevelNote()
    }

    /**
     * The user (2026-12-10, "Erase and start over"): after a yes to the erase question, removes the work folder of the
     * earlier run (its cache), the detection files of the project (results, import records, declined points, notes,
     * the player question), all points of the project, and the run state of the project. Then the wizard is as if no
     * detection happened before: no step 0, step 1 first. A no changes nothing. The settings stay.
     */
    private fun eraseAndStartOver() {
        val dir = host.projectDir ?: return
        if (runner.isRunning) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return
        }
        if (!confirmErase(frame)) return
        val work = earlier?.work ?: workDir()
        val files = File(dir, DetectImport.FOLDER)
        val cleared = (work == null || !work.exists() || EarlierRun.clearWork(File(runner.lab.workRoot), work)) &&
            (!files.exists() || files.deleteRecursively())
        if (!cleared) {
            say(tr("detect.erase.failed"), Palette.RED)
            return
        }
        host.eraseAllPoints()
        val state = runner.state
        if ((state is DetectState.Finished && state.projectDir == dir) || (state is DetectState.Failed && state.projectDir == dir)) {
            runner.reset()
        }
        earlier = null
        showsEarlier = false
        failure = null
        planCache.clear()
        show(Step.NOTICE)
    }

    private fun startRun() {
        // A81: the run detects only in the match range, and the project trim becomes that range.
        val choice = rangeChoice ?: MatchRangeChoice.FullVideo
        val duration = rangeVideo?.durationMs
        val rangeMs = rangeMs() ?: if (step == Step.FAILED) failure?.rangeMs else null
        launch(settings(), rangeMs) { if (choice is MatchRangeChoice.Range && duration != null) host.applyMatchRange(choice.range, duration) }
    }

    /**
     * Starts a run with [settings] in [rangeMs], and goes to the progress. [beforeStart] runs after the checks, just
     * before the start. False when the run did not start (the wizard then shows why).
     */
    private fun launch(settings: DetectSettings, rangeMs: LongRange?, beforeStart: () -> Unit = {}): Boolean {
        val dir = host.projectDir
        val video = host.video
        if (dir == null || video == null) {
            say(WizardTexts.NEEDS_VIDEO, Palette.RED)
            return false
        }
        runner.saveSettings(settings)
        val workName = runCatching { DetectRunner.workName(dir, video) }.getOrElse {
            say(WizardTexts.noVideoFile(it.message), Palette.RED)
            return false
        }
        if (runner.isRunning) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return false
        }
        releaseVideo()
        cancelVideoCheck()
        beforeStart()
        if (!runner.start(dir, workName, video, settings, host.videoSeconds, rangeMs)) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return false
        }
        failure = null
        show(Step.PROGRESS)
        return true
    }

    // ---- A169: the video check.

    /** The page of the video check: the slideshow while the check runs, else the score and the tips. */
    private fun videoCheckPage(): JComponent {
        val key = org.litvin.autodetect.VideoCheckResult.keyOf(settings())
        if (checkOutcome == null && !checking) startVideoCheck()
        val check = if (checking) {
            VideoCheckPage.running(key, checkBar, checkCount, filmingTips, rough = roughOnly)
        } else {
            VideoCheckPage.result(checkOutcome, key, WizardTexts.NOTICE_CLOSE, filmingTips, rough = roughOnly)
        }
        if (!roughOnly) return check
        // A194: "Check and start": the video check, the run time and the clip times (no settings step)
        showLevelNote()
        return Stack(gap = 12).apply {
            name = "detect-check-start"
            add(check)
            add(timeGroup())
            add(clipsGroup())
        }
    }

    /** Starts the video check outside the event thread. The check reads only samples of the video (about 1 min). */
    private fun startVideoCheck() {
        val source = videoCheck ?: return
        val video = host.video
        if (video == null) {
            checkOutcome = org.litvin.autodetect.VideoCheckOutcome.Failed(null)
            return
        }
        checking = true
        checkBar.part = 0.0
        checkCount.text = " "
        val settings = settings()
        thread(name = "autodetect-video-check", isDaemon = true) {
            val outcome = runCatching {
                source.run(video, settings) { done, of -> EventQueue.invokeLater { showCheckProgress(done, of) } }
            }.getOrElse { org.litvin.autodetect.VideoCheckOutcome.Failed(it.message) }
            EventQueue.invokeLater { applyVideoCheck(outcome) }
        }
    }

    /** Shows the progress of the video check: [done] of [of] parts. */
    internal fun showCheckProgress(done: Int, of: Int) {
        checkBar.part = done.toDouble() / of.coerceAtLeast(1)
        checkCount.text = tr("detect.vcheck.count", "n" to done, "of" to of)
    }

    /** Shows the [outcome] of the video check. A stopped check gives no result: the next visit of the step runs it again. */
    internal fun applyVideoCheck(outcome: org.litvin.autodetect.VideoCheckOutcome) {
        checking = false
        if (outcome is org.litvin.autodetect.VideoCheckOutcome.Cancelled) return
        checkOutcome = outcome
        if (step == Step.VIDEO_CHECK && frame.isDisplayable) show(Step.VIDEO_CHECK)
    }

    private fun cancelVideoCheck() {
        if (checking) videoCheck?.cancel()
    }

    // ---- Step 5: the progress.

    private fun runPage(): JComponent {
        fun line(left: JComponent, right: JComponent) = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            add(left, BorderLayout.CENTER)
            add(right, BorderLayout.EAST)
        }
        return Stack(pad = Insets(6, 0, 6, 0), gap = 8).apply {
            name = "detect-run"
            add(runState)
            add(line(stepText, stepPercent))
            add(stepBar)
            add(JPanel().apply { isOpaque = false; preferredSize = Dimension(1, 4) })
            add(line(totalText, totalPercent))
            add(totalBar, gapAfter = 18)
            liveLoadPart?.let { add(it(), gapAfter = 12) }
            add(Callout(Material2MZ.SPEED, DetectTexts.RUN_LOAD, WizardTexts.NOTICE_CLOSE).apply { name = "detect-load-note" })
        }
    }

    // ---- Step 6: identify the players.

    /**
     * Reads the result [file] and asks the player questions of its looks (A115), with the [given] answers so far, or
     * adds the points at once when there is no question.
     */
    private fun askPlayers(file: File, given: List<Pair<Int?, Boolean>> = emptyList()) {
        if (adding) return
        val dir = host.projectDir ?: return
        val read = runCatching { DetectResult.read(file) }.getOrElse {
            say(WizardTexts.noResultFile(it.message), Palette.RED)
            return
        }
        DetectImport.check(read, host.video)?.let { problem ->
            say(DetectTexts.importProblem(problem), Palette.RED)
            return
        }
        resultFile = file
        result = read
        // A194 (the user, 2026-12-12): Rough gives no winners, so the release view asks no player question
        questions = if (roughOnly) emptyList() else DetectImportLab.questionRallies(read, read.rangeMs())
        plainQuestion = !roughOnly && DetectImportLab.needsPlainQuestion(read, read.rangeMs())
        answers.clear()
        answers += given.take(questionCount())
        if (questionCount() == 0 || answers.size >= questionCount()) {
            addPoints()
        } else {
            if (file.parentFile?.canonicalFile == File(dir, DetectImport.FOLDER).canonicalFile) keepPending()
            show(Step.IDENTIFY)
        }
    }

    /** Writes the open question into the project, so that it opens again after an app exit (A147 (10)). */
    private fun keepPending() {
        val dir = host.projectDir ?: return
        val file = resultFile ?: return
        PendingPlayers.write(dir, PendingPlayers(file.name, answers.map { PendingPlayers.PendingAnswer(it.first, it.second) }))
    }

    /** The number of player questions: one plain question, or one for each look with a question rally. */
    private fun questionCount(): Int = if (plainQuestion) 1 else questions.size

    private fun identifyPage(): JComponent {
        val read = result ?: return JPanel()
        val dir = host.projectDir ?: return JPanel()
        if (plainQuestion) {
            return Stack(gap = 18).apply {
                name = "detect-identify"
                add(PlayerQuestion.plainBody())
                add(PlayerQuestion.bigAnswers(host.players, ::answer))
            }
        }
        val k = answers.size.coerceAtMost(questions.lastIndex)
        val (look, rally) = questions[k]
        val picture = runner.frameFile(read, dir, rally.view?.pictureIndex() ?: (rally.start.toInt() + 1))
        val part = if (look != null) PlayerQuestion.Part(k + 1, questions.size, read.looks[look].start) else null
        return Stack(gap = 18).apply {
            name = "detect-identify"
            add(PlayerQuestion.body(picture, rally, part))
            add(PlayerQuestion.bigAnswers(host.players, ::answer))
        }
    }

    private fun answer(near: Int) {
        val k = answers.size
        if (plainQuestion) {
            if (k >= 1) return
            answers += null to DetectImportLab.plainSwapped(near)
            keepPending()
            addPoints()
            return
        }
        if (k >= questions.size) return
        val (look, rally) = questions[k]
        answers += look to DetectImportLab.isSwapped(rally, near)
        keepPending()
        if (answers.size < questions.size) show(Step.IDENTIFY) else addPoints()
    }

    /**
     * Adds the points of the result with the answers. It opens the review window when it added points, and else the
     * end page that tells why no point was added (A147 (12): never back to the settings).
     */
    private fun addPoints() {
        val file = resultFile ?: return
        val read = result ?: return
        val dir = host.projectDir ?: return
        if (adding) return
        adding = true
        try {
            val settings = settings()
            runner.saveSettings(settings)
            val swapped = answers.firstOrNull()?.second ?: false
            val lookSwaps = DetectImportLab.lookSwaps(read.looks.size, answers)
            val plan = host.importResult(file, settings, swapped, read.rangeMs(), lookSwaps) ?: return
            PendingPlayers.clear(dir)
            runner.reset()
            if (plan.points.isNotEmpty()) {
                // The review of the new points is the last item of the step row: a window of its own.
                frame.dispose()
                EventQueue.invokeLater { host.openReview() }
            } else {
                emptyPlan = plan
                show(Step.NO_POINTS)
            }
        } finally {
            adding = false
        }
    }

    // ---- The end steps.

    /** The end step of a failed or stopped run (A147 (9)): what happened, and a red cross on the failed step in the row. */
    private fun failedPage(): JComponent {
        val run = failure
        val stage = run?.openStage?.let(DetectTexts::stage)
        val state = runner.state as? DetectState.Failed
        val error = state?.message?.let(DetectTexts::error) ?: run?.error
        val facts = DialogGroup(
            WizardTexts.WHAT_HAPPENED,
            Material2AL.ERROR_OUTLINE,
            labelWidth = rowLabelWidth(WizardTexts.STOPPED_STEP, WizardTexts.FAILED_STEP, WizardTexts.EARLIER_ERROR, WizardTexts.EARLIER_DONE, WizardTexts.LOG_FILE),
        ).apply {
            stage?.let { row(if (failureStopped) WizardTexts.STOPPED_STEP else WizardTexts.FAILED_STEP, fact(it, "detect-failed-stage")) }
            if (!failureStopped && error != null) row(WizardTexts.EARLIER_ERROR, fact(error, "detect-failed-error", Palette.RED_TEXT))
            run?.let { row(WizardTexts.EARLIER_DONE, fact(doneSteps(it), "detect-failed-done")) }
            run?.runSeconds?.let { row(WizardTexts.EARLIER_TIME, fact(DetectTexts.duration(it), "detect-failed-time")) }
            state?.logFile?.let { row(WizardTexts.LOG_FILE, fact(it.absolutePath, "detect-failed-log", Palette.FG_2)) }
        }
        return Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
            name = "detect-failed"
            add(JLabel(UiKit.icon(Material2AL.ERROR_OUTLINE, 48, Palette.RED)).apply { horizontalAlignment = SwingConstants.LEFT })
            add(WrapText(if (failureStopped) WizardTexts.STOPPED_TITLE else WizardTexts.FAILED_TITLE, UiKit.font(20f, UiKit.Weight.BOLD),
                Palette.FG_STRONG, 1.3f, NOTICE_WIDTH).apply { name = "detect-failed-title" })
            add(facts)
            add(WrapText(WizardTexts.SAVED_NOTE, UiKit.font(13.5f), Palette.FG_2, 1.45f, NOTICE_WIDTH).apply { name = "detect-failed-note" })
        }
    }

    /** The end page of an import that added no point (A147 (12)). */
    private fun noPointsPage(): JComponent {
        val plan = emptyPlan ?: return JPanel()
        return Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
            name = "detect-no-points"
            add(Callout(Material2AL.INFO, WizardTexts.NO_POINTS_TITLE, WizardTexts.noPointsWhy(plan)))
        }
    }

    /** Goes to the end step of a failed or stopped run of the wizard. */
    private fun showFailure(state: DetectState.Failed) {
        failureStopped = state.message == null
        failure = state.logFile?.parentFile?.let { work -> host.projectDir?.let { EarlierRun.read(it, work) } }
        show(Step.FAILED)
    }

    // ---- The state of the runner.

    private fun mine(state: DetectState): Boolean = when (state) {
        is DetectState.Running -> state.projectDir == host.projectDir
        is DetectState.Finished -> state.projectDir == host.projectDir
        is DetectState.Failed -> state.projectDir == host.projectDir
        DetectState.Idle -> true
    }

    /**
     * Shows the state of the run on the steps 4 and 5. At the end of a run of step 5, goes to the player question, or
     * to the end step of a failed run.
     */
    private fun render() {
        val state = runner.state
        val running = state is DetectState.Running
        status.text = when {
            state is DetectState.Running && !mine(state) -> WizardTexts.otherProject(state.projectDir.name)
            state is DetectState.Running -> DetectTexts.running(state)
            state is DetectState.Failed && mine(state) && state.message != null -> WizardTexts.failed(DetectTexts.error(state.message))
            state is DetectState.Failed && mine(state) -> WizardTexts.STOPPED
            else -> host.projectDir?.let(DetectImport::latestResult)
                ?.let { file -> runCatching { DetectTexts.result(DetectResult.read(file)) }.getOrNull() }
                ?: WizardTexts.NO_RESULT
        }
        if (state is DetectState.Running && mine(state)) {
            val progress = DetectProgress.of(state)
            runState.isVisible = false
            stepText.text = DetectTexts.step(state, progress)
            stepPercent.text = DetectTexts.percent(progress.stepPart)
            stepBar.part = progress.stepPart
            totalText.text = WizardTexts.TOTAL
            // The user (2026-12-10): the run time is in the Total line, before the time estimate, in the normal color.
            val runTime = tr("detect.wizard.runTime", "time" to DetectTexts.duration((System.currentTimeMillis() - state.startedAtMs) / 1000))
            totalPercent.text = listOf(DetectTexts.percent(progress.totalPart), runTime, DetectTexts.left(progress.leftSeconds))
                .filter { it.isNotBlank() }.joinToString(" · ")
            totalBar.part = progress.totalPart
        } else if (step == Step.PROGRESS) {
            runState.isVisible = true
            runState.text = status.text
        }
        if (step == Step.PROGRESS && state is DetectState.Finished && mine(state) && !adding) {
            askPlayers(state.resultFile)
            return
        }
        if (step == Step.PROGRESS && state is DetectState.Failed && mine(state)) {
            showFailure(state)
            return
        }
        if (step == Step.PROGRESS && !running && actions.componentCount > 0 && frame.isDisplayable) setButtons()
        if (running) ticker.start() else ticker.stop()
    }

    private fun say(text: String, color: Color = Palette.FG_2) {
        detail.foreground = color
        detail.text = if (color == Palette.RED || text.isBlank()) text else Html.wrappedTooltip(text, BODY_WIDTH * 3 / 4)
        detail.isVisible = text.isNotBlank()
        actions.revalidate()
    }

    /** [box] at its own width, at the left of its row. */
    private fun leftAligned(box: JComponent): JComponent = JPanel(BorderLayout()).apply {
        isOpaque = false
        box.preferredSize = Dimension(PAD_BOX_WIDTH, box.preferredSize.height)
        add(box, BorderLayout.WEST)
    }

    /** A drop-down of the clip time: 0 to 6 s in steps of 0.5 s (A147 (5)). The items are ms. */
    private fun padChoice(id: String, ms: Int): JComboBox<Int> = JComboBox((0..MAX_PAD_MS step PAD_STEP_MS).toList().toTypedArray()).apply {
        name = id
        DialogKit.styleCombo(this)
        renderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(list: JList<*>?, value: Any?, index: Int, isSelected: Boolean, cellHasFocus: Boolean): Component =
                super.getListCellRendererComponent(list, (value as? Int)?.let { WizardTexts.seconds(it / 1000.0) } ?: value, index, isSelected, cellHasFocus)
        }
        selectedItem = padItem(ms)
        maximumRowCount = 13
    }

    /**
     * A page in a column in the middle of the window. The column grows with the window (A147 (3)): [BODY_WIDTH] at
     * least, [SCREEN_PART_BODY] of the window width, and [MAX_BODY_WIDTH] at most.
     */
    private class Column(private val child: JComponent) : JPanel(null), HeightForWidth {
        init {
            isOpaque = false
            add(child)
        }

        private fun columnWidth(width: Int) = minOf(width, (width * SCREEN_PART_BODY).toInt().coerceIn(BODY_WIDTH, MAX_BODY_WIDTH))

        override fun getPreferredSize() = Dimension(BODY_WIDTH, heightAtWidth(child, BODY_WIDTH))

        override fun heightForWidth(width: Int): Int = heightAtWidth(child, columnWidth(width))

        override fun doLayout() {
            val w = columnWidth(width)
            child.setBounds((width - w) / 2, 0, w, height)
        }
    }

    /**
     * The page and, right under it, the buttons of the step (A151). A page that is taller than the window scrolls, and
     * the buttons then stay at the bottom edge of the window, in view. Under a short page the rest of the window is
     * empty.
     */
    private class PageAndActions(private val scroll: JScrollPane, private val actions: JComponent) : JPanel(null) {
        init {
            isOpaque = false
            add(scroll)
            add(actions)
        }

        override fun getPreferredSize(): Dimension {
            val page = scroll.preferredSize
            val buttons = actions.preferredSize
            return Dimension(maxOf(page.width, buttons.width), page.height + buttons.height)
        }

        override fun doLayout() {
            val buttons = heightAtWidth(actions, width).coerceAtMost(height)
            val page = scroll.viewport.view?.let { heightAtWidth(it, width) } ?: 0
            val pageHeight = minOf(page, height - buttons).coerceAtLeast(0)
            scroll.setBounds(0, 0, width, pageHeight)
            actions.setBounds(0, pageHeight, width, buttons)
        }
    }

    internal companion object {
        /** The erase question of step 0: a red "Erase and start over" button; the safe button has the focus. */
        fun askErase(parent: Component): Boolean {
            var yes = false
            val dialog = eraseDialog(parent) { yes = it == 1 }
            dialog.setLocationRelativeTo(SwingUtilities.getWindowAncestor(parent) ?: parent)
            dialog.isVisible = true
            return yes
        }

        /** The erase question, built and not shown. [onClick]: 0 for Cancel, 1 for the erase. */
        internal fun eraseDialog(parent: Component?, onClick: (Int) -> Unit): javax.swing.JDialog = org.litvin.ui.commons.MessageDialog.build(
            parent, org.litvin.ui.commons.MessageKind.DANGER, tr("detect.erase.title"), tr("detect.erase.question"),
            listOf(org.litvin.ui.commons.MessageButton(tr("common.cancel")),
                org.litvin.ui.commons.MessageButton(tr("detect.erase.confirm"), UiButton.Kind.DANGER)),
            defaultIndex = 0, onClick = onClick,
        )

        /** The space between the page and the buttons, between two buttons, and between the message line and the buttons. */
        const val ACTIONS_TOP = 18
        const val ACTIONS_BOTTOM = 16
        const val BUTTON_GAP = 10
        const val DETAIL_GAP = 8

        /** The least width of the pages in a column: the picture of step 6 is 640 px wide at least. */
        const val BODY_WIDTH = 640

        /** The catalog keys of each level: the name, what it detects, and the note. Literal keys, for the key check. */
        private val LEVEL_KEYS = mapOf(
            DetectLevel.BASIC to listOf("detect.level.basic", "detect.level.basic.what", "detect.level.basic.note"),
            DetectLevel.MEDIUM to listOf("detect.level.medium", "detect.level.medium.what", "detect.level.medium.note"),
            DetectLevel.ADVANCED to listOf("detect.level.advanced", "detect.level.advanced.what", "detect.level.advanced.note"),
        )

        /** The catalog keys of each mode: the name and what the user can expect. */
        private val MODE_KEYS = mapOf(
            DetectMode.ROUGH to listOf("detect.mode.rough", "detect.mode.rough.what"),
            DetectMode.PRECISE to listOf("detect.mode.precise", "detect.mode.precise.what"),
        )
        const val MAX_BODY_WIDTH = 1000
        const val SCREEN_PART_BODY = 0.62
        const val NOTICE_WIDTH = BODY_WIDTH - 48

        /** The part of the screen that the window takes (A147 (3)). */
        const val SCREEN_PART = 0.8
        const val MIN_WIDTH = 960
        const val MIN_HEIGHT = 600

        const val MAX_PAD_MS = 6_000
        const val PAD_STEP_MS = 500
        const val PAD_BOX_WIDTH = 110

        /** The item of the clip time drop-down for [ms]: the nearest 0.5 s step from 0 to 6 s. */
        fun padItem(ms: Int): Int = ((ms.coerceIn(0, MAX_PAD_MS) + PAD_STEP_MS / 2) / PAD_STEP_MS) * PAD_STEP_MS
    }
}

/**
 * The step row of the wizard (A136, A147): a numbered circle and a label for each item, joined by a line. The items
 * before [current] are done (a check), the [current] one is filled, and the last item (the review window) has an
 * icon. [firstNumber] is the number of the first item (0 when the row starts with step 0). The [crossed] item has a red
 * cross and a red label (the failed step; no line through the label), and with [failedEnd] the last item is the red
 * end step.
 */
/**
 * The width of the row labels of a [DialogGroup] of the wizard: [DialogGroup]'s default, or more for a long label of
 * a language (the label font of [DialogGroup.row] is 12.5 pt; 4 px of slack). At most [MAX_ROW_LABEL_WIDTH].
 */
internal fun rowLabelWidth(vararg labels: String): Int {
    val font = UiKit.font(12.5f)
    val widest = labels.maxOfOrNull { kotlin.math.ceil(UiKit.textWidth(it, font)).toInt() + 4 } ?: 0
    return widest.coerceIn(DialogGroup.LABEL_WIDTH, MAX_ROW_LABEL_WIDTH)
}

/** The facts and the review card of the earlier-run step have one label width, so that their values align. */
private fun earlierLabelWidth() = rowLabelWidth(WizardTexts.EARLIER_STATE, WizardTexts.EARLIER_ERROR, WizardTexts.EARLIER_DONE, WizardTexts.EARLIER_AGAIN, WizardTexts.EARLIER_DETECTED, WizardTexts.EARLIER_ADDED, WizardTexts.EARLIER_TIME, WizardTexts.REVIEW_POINTS, WizardTexts.REVIEW_STATE)

private const val MAX_ROW_LABEL_WIDTH = 200

internal class StepRow(labels: List<String>) : JComponent() {
    var labels: List<String> = labels
        set(value) {
            field = value
            revalidate()
            repaint()
        }

    init {
        // A label of a language can need two lines at one width and one line at another: the height follows.
        addComponentListener(object : java.awt.event.ComponentAdapter() {
            override fun componentResized(e: java.awt.event.ComponentEvent) {
                if (preferredSize.height != height) revalidate()
            }
        })
    }
    var current = 0
        set(value) {
            field = value
            repaint()
        }
    var firstNumber = 1
        set(value) {
            field = value
            repaint()
        }
    var crossed: Int? = null
        set(value) {
            field = value
            repaint()
        }
    var failedEnd = false
        set(value) {
            field = value
            repaint()
        }

    /** Two lines of labels when a label of the row does not fit its slot on one line (a long word of a language). */
    override fun getPreferredSize(): Dimension {
        val metrics = getFontMetrics(UiKit.font(11.5f, UiKit.Weight.SEMIBOLD))
        val slot = if (width > 0 && labels.isNotEmpty()) width / labels.size else Int.MAX_VALUE
        val twoLines = labels.any { lines(it, slot, metrics).size > 1 }
        return Dimension(400, if (twoLines) ROW_HEIGHT + LINE_HEIGHT else ROW_HEIGHT)
    }

    override fun paintComponent(g: Graphics) {
        if (labels.isEmpty()) return
        val g2 = UiKit.smooth(g)
        try {
            val slot = width.toDouble() / labels.size
            val cy = RADIUS + 2
            for (i in labels.indices) {
                val cx = (slot * (i + 0.5)).toInt()
                if (i < labels.lastIndex) {
                    val next = (slot * (i + 1.5)).toInt()
                    g2.color = if (i < current) Palette.LIME_LINE else Palette.LINE_2
                    g2.fillRect(cx + RADIUS + 4, cy - 1, next - cx - 2 * RADIUS - 8, 2)
                }
                val last = i == labels.lastIndex
                val cross = i == crossed
                val failEnd = failedEnd && last
                val done = i < current && !cross
                val now = i == current
                g2.stroke = BasicStroke(1.5f)
                when {
                    cross || (failEnd && !now) -> {
                        g2.color = Palette.RED_TINT
                        g2.fillOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                        g2.color = Palette.RED
                        g2.drawOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                    failEnd -> {
                        g2.color = Palette.RED
                        g2.fillOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                    now -> {
                        g2.color = Palette.LIME_FILL
                        g2.fillOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                    done -> {
                        g2.color = Palette.LIME_TINT_2
                        g2.fillOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                        g2.color = Palette.LIME
                        g2.drawOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                    else -> {
                        g2.color = Palette.LINE_5
                        g2.drawOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                }
                val mark = when {
                    cross -> UiKit.icon(Material2AL.CLOSE, 14, Palette.RED)
                    failEnd -> UiKit.icon(Material2MZ.PRIORITY_HIGH, 14, if (now) Palette.ON_LIME else Palette.RED)
                    done -> UiKit.icon(Material2AL.CHECK, 14, Palette.LIME)
                    last -> UiKit.icon(Material2MZ.OPEN_IN_NEW, 13, if (now) Palette.ON_LIME else Palette.FG_3)
                    else -> null
                }
                if (mark != null) {
                    mark.paintIcon(this, g2, cx - mark.iconWidth / 2, cy - mark.iconHeight / 2)
                } else {
                    g2.font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
                    g2.color = if (now) Palette.ON_LIME else Palette.FG_3
                    val number = "${i + firstNumber}"
                    val fm = g2.fontMetrics
                    g2.drawString(number, cx - fm.stringWidth(number) / 2, cy + (fm.ascent - fm.descent) / 2)
                }
                g2.font = UiKit.font(11.5f, if (now) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR)
                g2.color = when {
                    cross || failEnd -> Palette.RED_TEXT
                    now -> Palette.FG_STRONG
                    done -> Palette.FG_2
                    else -> Palette.FG_3
                }
                val fm = g2.fontMetrics
                val ty = cy + RADIUS + 8 + fm.ascent
                // The user (2026-12-10): no line through the label of the failed step; the red cross and color stay.
                lines(labels[i], slot.toInt(), getFontMetrics(UiKit.font(11.5f, UiKit.Weight.SEMIBOLD))).forEachIndexed { n, line ->
                    g2.drawString(line, cx - fm.stringWidth(line) / 2, ty + n * LINE_HEIGHT)
                }
            }
        } finally {
            g2.dispose()
        }
    }

    internal companion object {
        const val RADIUS = 12
        /** The circles, the labels under them, and the space for the letters under the line (g, p, y). */
        const val ROW_HEIGHT = 54
        /** The added height of the second line of a label. */
        const val LINE_HEIGHT = 15
        /** The space between two labels. */
        const val LABEL_GAP = 8

        /**
         * The lines of [label] in a slot of [slot] px: one line when it fits, else two lines, broken at the space
         * that gives the shortest longer line. A label with no space stays on one line.
         */
        fun lines(label: String, slot: Int, metrics: java.awt.FontMetrics): List<String> {
            if (metrics.stringWidth(label) <= slot - LABEL_GAP) return listOf(label)
            val breaks = label.indices.filter { label[it] == ' ' }
            val best = breaks.minByOrNull { maxOf(metrics.stringWidth(label.substring(0, it)), metrics.stringWidth(label.substring(it + 1))) }
                ?: return listOf(label)
            return listOf(label.substring(0, best), label.substring(best + 1))
        }
    }
}

/** A box with a tinted background, an icon, a main line and a second line: a note that the user must see. */
internal class Callout(icon: Ikon, text: String, second: String? = null) : JPanel(BorderLayout(ICON_GAP, 0)), HeightForWidth {
    private val iconLabel = JLabel(UiKit.icon(icon, 26, Palette.YELLOW)).apply { verticalAlignment = SwingConstants.TOP }
    private val texts = Stack(gap = 4).apply {
        add(WrapText(text, UiKit.font(14.5f, UiKit.Weight.SEMIBOLD), Palette.YELLOW_TEXT, 1.4f, TEXT_WIDTH).apply {
            name = "detect-load-text"
        })
        if (second != null) add(WrapText(second, UiKit.font(13f), Palette.FG_2, 1.4f, TEXT_WIDTH).apply { name = "detect-callout-second" })
    }

    init {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(12, 14, 12, 14)
        add(iconLabel, BorderLayout.WEST)
        add(texts, BorderLayout.CENTER)
    }

    /** A153: the height of the texts at the real width of their column, so that a second line of a text is not cut. */
    override fun heightForWidth(width: Int): Int {
        val pad = insets
        val textWidth = (width - pad.left - pad.right - iconLabel.preferredSize.width - ICON_GAP).coerceAtLeast(1)
        return pad.top + pad.bottom + maxOf(iconLabel.preferredSize.height, heightAtWidth(texts, textWidth))
    }

    override fun getPreferredSize(): Dimension {
        val size = super.getPreferredSize()
        return if (width > 0) Dimension(size.width, heightForWidth(width)) else size
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = Palette.YELLOW_TINT
            g2.fillRoundRect(0, 0, width - 1, height - 1, 12, 12)
            g2.color = Palette.YELLOW_LINE
            g2.drawRoundRect(0, 0, width - 1, height - 1, 12, 12)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val TEXT_WIDTH = 540
        const val ICON_GAP = 12
    }
}

/**
 * The modal behavior of the wizard frame (the user, 2026-12-10: the maximize button of the title bar, as the review
 * window has, needs a frame; a dialog has no such button). While the wizard is open, [owner] is disabled, so it takes
 * no input, also not in its native video. When the system activates [owner] (the taskbar, Alt+Tab), [front] comes to
 * the front. [release] enables [owner] again; the wizard calls it on each way out.
 */
internal class OwnerBlock(private val owner: Window?, private val front: Window) {
    /** True while [owner] is disabled by this block. */
    var blocked = false
        private set

    private val bringFront = object : WindowAdapter() {
        override fun windowActivated(event: WindowEvent?) {
            if (front.isShowing) EventQueue.invokeLater { front.toFront() }
        }
    }

    fun block() {
        val window = owner ?: return
        if (blocked) return
        blocked = true
        window.isEnabled = false
        window.addWindowListener(bringFront)
    }

    fun release() {
        val window = owner ?: return
        if (!blocked) return
        blocked = false
        window.removeWindowListener(bringFront)
        window.isEnabled = true
        if (window.isShowing) window.toFront()
    }
}
