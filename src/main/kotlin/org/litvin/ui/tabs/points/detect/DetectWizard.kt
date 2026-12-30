package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectImportLab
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
import org.litvin.ui.tabs.points.detect.lab.Column
import org.litvin.ui.tabs.points.detect.lab.PageAndActions
import org.litvin.ui.tabs.points.detect.lab.ProgressView
import org.litvin.ui.tabs.points.detect.lab.WizardLayout
import org.litvin.ui.tabs.points.detect.lab.WizardPages
import org.litvin.ui.tabs.points.detect.lab.WizardTexts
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
    private val padBefore = WizardPages.padChoice("detect-pad-before", saved.padBeforeMs)
    private val padAfter = WizardPages.padChoice("detect-pad-after", saved.padAfterMs)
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
    private val progress = ProgressView()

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
        WizardPages.button(text, id, kind, tip, action)

    // ---- Step 0: the earlier run.

    private fun earlierPage(): JComponent {
        val run = earlier ?: return JPanel()
        val review = if (run.finished) {
            WizardPages.reviewGroup(host.autoPoints()) {
                frame.dispose()
                EventQueue.invokeLater { host.openReview() }
            }
        } else {
            null
        }
        return WizardPages.earlier(run, WizardPages.doneSteps(run, roughOnly), review, checkingPlan)
    }

    /** Step 0 "Continue the run": the earlier run again, with the saved settings and the range of that run. */
    private fun continueRun() {
        val run = earlier ?: return
        rangeChoice = null
        launch(settings(), run.rangeMs)
    }

    // ---- Step 1: the notice and the computer check.

    private fun noticePage(): JComponent = WizardPages.notice(computerCheck?.component)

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
    private fun clipsGroup() = WizardPages.clips(padBefore, padAfter)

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

    private fun runPage(): JComponent = progress.page(liveLoadPart?.invoke())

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
    private fun failedPage(): JComponent =
        WizardPages.failed(failure, failureStopped, runner.state as? DetectState.Failed, roughOnly)

    /** The end page of an import that added no point (A147 (12)). */
    private fun noPointsPage(): JComponent = emptyPlan?.let(WizardPages::noPoints) ?: JPanel()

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
            state is DetectState.Running -> DetectTexts.running(state, DetectProgress.of(state).leftSeconds)
            state is DetectState.Failed && mine(state) && state.message != null -> WizardTexts.failed(DetectTexts.error(state.message))
            state is DetectState.Failed && mine(state) -> WizardTexts.STOPPED
            else -> host.projectDir?.let { dir -> DetectImport.latestResult(dir)?.let { dir to it } }
                ?.let { (dir, file) -> runCatching { DetectTexts.result(DetectResult.read(file), dir) }.getOrNull() }
                ?: WizardTexts.NO_RESULT
        }
        if (state is DetectState.Running && mine(state)) {
            progress.showRun(state)
        } else if (step == Step.PROGRESS) {
            progress.showState(status.text)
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

    internal companion object {
        /** The erase question of step 0 ([WizardPages.askErase]). */
        fun askErase(parent: Component): Boolean = WizardPages.askErase(parent)

        internal fun eraseDialog(parent: Component?, onClick: (Int) -> Unit): javax.swing.JDialog = WizardPages.eraseDialog(parent, onClick)

        const val ACTIONS_TOP = WizardLayout.ACTIONS_TOP
        const val ACTIONS_BOTTOM = WizardLayout.ACTIONS_BOTTOM
        const val BUTTON_GAP = WizardLayout.BUTTON_GAP
        const val DETAIL_GAP = WizardLayout.DETAIL_GAP

        /** The least width of the pages in a column: the picture of step 6 is 640 px wide at least. */
        const val BODY_WIDTH = WizardLayout.BODY_WIDTH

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
        const val MAX_BODY_WIDTH = WizardLayout.MAX_BODY_WIDTH
        const val SCREEN_PART_BODY = WizardLayout.SCREEN_PART_BODY
        const val NOTICE_WIDTH = WizardLayout.NOTICE_WIDTH

        /** The part of the screen that the window takes (A147 (3)). */
        const val SCREEN_PART = WizardLayout.SCREEN_PART
        const val MIN_WIDTH = WizardLayout.MIN_WIDTH
        const val MIN_HEIGHT = WizardLayout.MIN_HEIGHT

        const val MAX_PAD_MS = WizardLayout.MAX_PAD_MS
        const val PAD_STEP_MS = WizardLayout.PAD_STEP_MS
        const val PAD_BOX_WIDTH = WizardLayout.PAD_BOX_WIDTH

        /** The item of the clip time drop-down for [ms]: the nearest 0.5 s step from 0 to 6 s. */
        fun padItem(ms: Int): Int = WizardLayout.padItem(ms)
    }
}

