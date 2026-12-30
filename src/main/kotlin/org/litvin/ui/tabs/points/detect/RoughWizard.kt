package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.DisabledAnalytics
import org.litvin.autodetect.rough.OnnxRoughRunner
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectMode
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.MatchFormatChoice
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.LeftTime
import org.litvin.autodetect.VideoIdentity
import org.litvin.i18n.tr
import org.litvin.points.reviewed
import org.litvin.shared.util.Edition
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Html
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.BorderLayout
import java.awt.Color
import java.awt.EventQueue
import java.awt.FlowLayout
import java.awt.Insets
import java.awt.KeyboardFocusManager
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.io.File
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.Timer
import kotlin.concurrent.thread

/**
 * A197 (way B, the manager, 2026-12-13): the detection wizard of the first release, Basic Rough only (A194). It runs
 * the detection with a [DetectEngine]: the in-app runner of the release (S5, A191), or the lab runner with the lab
 * switch off. The old lab wizard window (DetectWizard) is deleted (auto-detect, 2026-12-30).
 *
 * The steps: (0 the earlier run), 1 the notice and the computer check, 2 the match range, 3 "Check and start" (the
 * filming tips, the run time and the clip times, and the start), 4 the detection. Then the review window opens. The
 * points get no winners, so there is no player question. A failed or stopped run ends at the end step "Failed" (or
 * "Stopped"); an import that adds no point ends at a page that tells why.
 *
 * Option B "Focus card" (the user, 2026-12-16): each step is one centered card ([FocusPage], [FocusCard]) with a
 * picture, an eyebrow, a title and a short text at the top ([FocusHero]), short tiles in the middle, and the buttons in
 * a bar at the bottom of the card ([FocusFoot]) that does not scroll away. The progress above the card ([FocusSteps])
 * shows 6 segments, "Step n of 6 · name" and the next step; the failed and stopped pages show no next step. The match
 * range uses the full width, with the button bar at the bottom. When the tab is low, the cards make their pictures
 * smaller or hide them ([Density]). The pages are in [FocusPages] and [FocusProgress].
 *
 * S6 (the user, 2026-12-15, the Detect tab): the wizard is a panel ([view]) of the Detect tab ([DetectTab]), not a
 * window. It has no Close or Cancel buttons: the user goes to another tab, and a run continues. [caption] names the
 * step; [onReview] shows the review in the tab. The tab calls [hidden] and [shown] when the user leaves the tab and
 * comes back, and [dispose] when the project changes.
 *
 * - [workRoot]: the folder of the work files of the runs (the free disk of the computer check), or null.
 * - [workDir]: the work folder of the run of a project video, or null (then step 0 shows no earlier run).
 * - [loadSettings], [saveSettings]: the saved clip times.
 */
internal class RoughWizard(
    private val engine: DetectEngine,
    private val host: DetectHost,
    private val workRoot: File?,
    private val workDir: (projectDir: File, video: org.litvin.autodetect.DetectVideo) -> File?,
    private val loadSettings: () -> DetectSettings,
    private val saveSettings: (DetectSettings) -> Unit,
    private val computerCheckPart: ((File?, Double?) -> ComputerCheckSlot)? = { root, seconds ->
        ComputerCheckAdapter(ComputerCheckPanel(root, seconds, roughOnly = true))
    },
    /**
     * A197 item 24: the live load strip under the progress bars, as in the lab wizard. Rough runs on the CPU, so the
     * strip shows CPU and RAM only (no GPU sampler). Null: no strip (tests).
     */
    private val liveLoadPart: (() -> JComponent)? = {
        LoadStrip { onSample -> org.litvin.autodetect.SystemLoad(gpuKind = { org.litvin.autodetect.GpuKind.NONE }, onSample = onSample) }
    },
    /** The erase question of step 0: true when the user said yes. Tests give an answer. */
    private val confirmErase: (java.awt.Component) -> Boolean = WizardPages::askErase,
) {
    /**
     * The steps of the wizard, in order. [FAILED] and [NO_POINTS] are end steps. A197 item 13: [RESULT] comes after a run
     * that added points; the review opens only from it (Next).
     */
    enum class Step { EARLIER, NOTICE, RANGE, PLAYERS, PROGRESS, RESULT, FAILED, NO_POINTS }

    /** A197 item 21: the players step, made once for each open of the wizard, so Back keeps what the user typed. */
    private var playersStep: PlayersStep? = null

    /** A197 item 24: one load strip for the wizard, so that its line keeps the samples when the page changes. */
    private val liveLoad: JComponent? by lazy { liveLoadPart?.invoke() }

    /**
     * The user (2026-12-15): one step for the players and the settings. The work column has the players, then the clip
     * times; the Start button and the run time are under them. The user (2026-12-22): the clip times are in the
     * "More options" block, closed by default ([OptionsGroup]).
     */
    private fun playersPage(): JComponent {
        val players = playersStep ?: run {
            val group = OptionsGroup(padBefore, padAfter, deepSearch.takeIf { hasDeep() }, useGpu).also {
                it.gpuView = gpuView
                options = it
            }
            PlayersStep(
                host.playersScore, host::savePlayersScore, initialFormat(),
                onFormat = ::formatPicked,
                // Step 4 (auto-detect): the level cards over "More options", only with an Advanced level (the paid app)
                settings = levels?.let { cards -> Stack(gap = 22).apply { add(cards); add(group) } } ?: group,
            )
        }.also { playersStep = it }
        showLevelOff()
        estimate()
        checkReady()
        return FocusPage(focusSteps, FocusCard(players.hero, players.main, foot, "detect-players-card"))
    }

    /** The user picked singles or doubles: Start of the players step is on now. */
    private fun formatPicked() {
        if (step == Step.PLAYERS) setButtons()
        showLevelOff()
        checkReady()
    }

    /**
     * Step 4 of the advanced detection plan (auto-detect): the level cards of the runner with an Advanced level (the paid
     * app), or null: the page of 2.1.0.
     */
    /** The saved settings of the last wizard. */
    private val saved = loadSettings()

    private val levels: LevelCards? = engine.advancedLevel?.let { LevelCards(saved.level == DetectLevel.ADVANCED) { showTime() } }

    /**
     * Step 4: the level that the user started last (the saved settings; a file without the value: Basic). Only a start
     * changes it, so the other saves keep it ([kept]).
     */
    private var startedLevel: DetectLevel = if (saved.level == DetectLevel.ADVANCED) DetectLevel.ADVANCED else DetectLevel.BASIC

    /** The settings [s] to save: with the level cards, with the level of the last start. The release saves [s]. */
    private fun kept(s: DetectSettings): DetectSettings = if (levels == null) s else s.copy(level = startedLevel)

    /** True when the Basic result of this match is ready, so Advanced adds only its part ([checkReady]). */
    private var basicReady = false

    /** The number of the last ready check ([checkReady]); the answer of an older one is not used. */
    private var readyRound = 0

    /**
     * Step 4: looks again, outside the event thread, for a ready Basic result for the settings now: at each change that
     * [org.litvin.autodetect.AdvancedLevel.basicReady] uses (the range, singles or doubles, "Look for missed points").
     * It is the check of the runner, so the time on the card is the time of the run. Until the answer, the card says
     * "not ready".
     */
    private fun checkReady() {
        levels ?: return
        val level = engine.advancedLevel ?: return
        val round = ++readyRound
        val dir = host.projectDir
        val file = runVideo()?.single
        val now = settings()
        val range = rangeMs()
        basicReady = false
        showTime()
        if (dir == null || file == null) return
        thread(name = "autodetect-basic-ready", isDaemon = true) {
            val ready = runCatching { level.basicReady(dir, file, now, range) }.getOrDefault(false)
            EventQueue.invokeLater {
                if (round != readyRound || disposed) return@invokeLater
                basicReady = ready
                showTime()
            }
        }
    }

    /** Step 4, part 5: Advanced is off for doubles, a video of several files, or a PC with no lab tools or CUDA. */
    private fun showLevelOff() {
        val cards = levels ?: return
        val level = engine.advancedLevel ?: return
        val video = host.detectVideo ?: return
        cards.off = level.off(video, playersStep?.format ?: initialFormat())
        showTime()
    }

    /** The level cards. For the tests. */
    internal val levelCards: LevelCards? get() = levels

    /**
     * The user (2026-12-14, "Singles or doubles, no names (user)"): the singles or doubles choice that the project saved
     * ([MatchFormatChoice]), or null: the user picks one. The names of the players do not set it.
     */
    private fun initialFormat(): String? = host.projectDir?.let(MatchFormatChoice::read)

    /** The panel of the wizard: the page of the step (option B: a card with its buttons, or the range step). */
    val view = JPanel(BorderLayout()).apply {
        name = "detect-wizard"
        background = Palette.OVERLAY   // the tab of the mockups (.tab: --overlay)
        isFocusable = true             // [takeFocus]
    }

    /** The name of the step now ("Detect points — Players and settings"). */
    var caption = WizardTexts.TITLE
        private set

    /** Runs when [caption] changes. */
    var onCaption: (String) -> Unit = {}

    /** The tab shows the review (Next of the Result step, "Continue review"). The default: [DetectHost.openReview]. */
    var onReview: () -> Unit = { host.openReview() }

    /** Detection steps (the author, 2026-12-18): the analytics of the wizard ([DetectTab] gives them). */
    var analytics: Analytics = DisabledAnalytics

    /** Detection steps: the step changed ([show]). [DetectTab] tells the analytics the step that shows on the screen. */
    var onStep: () -> Unit = {}

    /**
     * Option B (the user, 2026-12-16): opens the Points tab ("Open the Points tab" of step 0 after the review, and of
     * the page of an import with no new point). Null: the pages show no such button.
     */
    var onPointsTab: (() -> Unit)? = null

    /**
     * True while an export runs or waits in the queue (the user, 2026-12-17). Then no run can start: "Start detection",
     * "Try again" and "Continue the run" are off, and the bar shows why, with "Open Export" ([onOpenExport]). The
     * buttons come back when the queue is empty, on the same page.
     */
    var exportsBusy: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (disposed || view.componentCount == 0) return
            when (step) {
                // The "Continue the run" button of step 0 is in the card
                Step.EARLIER -> show(Step.EARLIER)
                Step.PLAYERS, Step.FAILED -> setButtons()
                else -> Unit
            }
        }

    /** "Open Export" of a start button that waits for the exports, or null for no such button. */
    var onOpenExport: (() -> Unit)? = null

    private var disposed = false

    /** The range of step 2 when the user left the tab: the step shows it again when the user comes back. */
    private var keptRange: org.litvin.adjustments.TrimRange? = null

    /** The step that the wizard shows. */
    var step = Step.NOTICE
        private set

    /**
     * The steps of the wizard: the labels, the step now and the failed end. Option B shows them as [focusSteps]; the
     * Detect tab and the tests read this row.
     */
    internal val steps = StepRow(emptyList()).apply { name = "detect-wizard-steps" }

    /** Option B: the progress row over the card ("Step 2 of 6 · Match range"). */
    private val focusSteps = FocusSteps()

    /** Option B: the action bar of the card of the step now (and the bottom bar of the range step). */
    private val foot = FocusFoot()

    // Step 0: the earlier run.
    private var earlier: EarlierRun? = null
    private var showsEarlier = false

    /** The number of points that the run added: the Result step shows it. */
    internal var resultCount = 0

    /** The match format of the run of the Result step (the user, 2026-12-14), or null. */
    internal var resultFormat: org.litvin.autodetect.ResultFormat? = null

    /** The warnings of the run of the Result step (no sound, no court, serve failed, no serve models). */
    internal var resultWarnings: List<String> = emptyList()

    /** The run time of the run of the Result step in seconds, or null. */
    internal var resultRunSeconds: Long? = null

    /** True when the result of the Result step is of an Advanced run and has winners: task 2 is to check them. */
    internal var resultWinners: Boolean = false

    /** The earlier run of step 0, or null. */
    internal val earlierRun: EarlierRun? get() = earlier

    // Step 1: the computer check.
    private val computerCheck: ComputerCheckSlot? by lazy {
        computerCheckPart?.invoke(workRoot, detectSeconds())?.also { check ->
            check.whenChanged {
                if (step == Step.NOTICE) setButtons()
                if (step == Step.PLAYERS) showTime()
            }
        }
    }

    // Step 2: the video of the step, from the Points tab, and the choice of the user.
    private var rangeVideo: RangeVideo? = null
    private var rangeView: BeforeDetection? = null
    private var rangeChoice: MatchRangeChoice? = null

    /** The view of step 2 while the wizard has the video. For the tests. */
    internal val rangeStep: BeforeDetection? get() = rangeView

    /** The Next button of the range step, while the step shows. */
    private var rangeNext: JComponent? = null

    /** The choice of step 2, or null before the user leaves step 2. */
    internal val choice: MatchRangeChoice? get() = rangeChoice

    // Step 3: the players and the settings. The filming tips are on the Detection step (the user, 2026-12-15).
    internal val filmingTips by lazy { FilmingTips() }
    /** The run time ("about 38 min"): option B shows it in the Start button ([StartButton.estimate]). */
    private val timeText = JLabel().apply {
        name = "detect-time-text"
        font = UiKit.font(13f)
        foreground = Palette.FG_2
    }
    private val padBefore = WizardPages.padChoice("detect-pad-before", saved.padBeforeMs)
    private val padAfter = WizardPages.padChoice("detect-pad-after", saved.padAfterMs)

    /**
     * B-83 (the user, 2026-12-22): "Look for missed points" in "More options", saved like the clip times. The Start
     * button shows the run time of the choice at once ([showTime]).
     */
    private val deepSearch = org.litvin.ui.commons.SwitchBox("").apply {
        isSelected = saved.deepSearch
        addActionListener {
            showTime()
            checkReady()
        }
    }

    /**
     * B-85 (the user, 2026-12-22): "Use the GPU" in "More options", saved like the clip times. The selector of the app
     * reads the saved value at each model open ([org.litvin.autodetect.rough.OrtSelector.allowGpu]).
     */
    private val useGpu = org.litvin.ui.commons.SwitchBox("").apply {
        isSelected = saved.detectGpu
        addActionListener { gpuChanged() }
    }

    /** B-85: the GPU answer of the runner ([askGpu]); asked at the open of the wizard, so step 3 does not jump. */
    private var gpuView: GpuView = GpuView.Unknown
        set(value) {
            field = value
            options?.gpuView = value
        }

    /** The "More options" block of the players step, made with it. */
    private var options: OptionsGroup? = null

    init {
        askGpu()
    }

    /** The estimated run time in seconds for [estimatedFor] (the match range in ms, or null for all), or null. */
    internal var runSeconds: Double? = null
        private set

    /** B-83: the estimated run time without the deep search, for the same range, or null. */
    private var runSecondsNoDeep: Double? = null
    private var estimatedFor: LongRange? = null
    private var estimating = false
    /** B-85: the number of the last estimate ([estimate]); the answer of an older one is not used. */
    private var estimateRound = 0

    // Step 4: the progress.
    private val progress = FocusProgress()

    /** The time left that the page and the status line show. */
    private val leftTime = LeftTime()
    private val status = JLabel(" ").apply { name = "detect-status" }

    // The end steps.
    private var failure: EarlierRun? = null

    /** The text of a failed import (S5), or null when the failed page shows a failed run. */
    private var importError: String? = null

    /** The result file that "Try again" adds again after a failed import, or null. */
    private var importAgain: File? = null

    /** The object of the last failed import: a new one for each failure ([PoorDetection.Failure.source]). */
    private var importFailure = Any()
    private var failureStopped = false
    private var emptyPlan: ImportPlan? = null

    /** True while the wizard adds the points of a result, so that a second state event does not add them again. */
    private var adding = false

    private val ticker = Timer(1000) { render() }
    private var unlisten: (() -> Unit)? = null

    /** Builds the wizard at the step of the state of the runner, and gives its panel ([view]). */
    fun build(): JComponent {
        // The user (2026-12-15): no title row. Option B (2026-12-16): each step builds its card in show().
        view.removeAll()
        unlisten = engine.listen { EventQueue.invokeLater(::render) }
        startStep()
        return view
    }

    /**
     * The project changed, or the app closes: stops the listener and the timer, gives the video of step 2 back, and
     * saves the clip times. A second call does nothing.
     */
    fun dispose() {
        if (disposed) return
        disposed = true
        unlisten?.invoke()
        unlisten = null
        ticker.stop()
        releaseVideo()
        saveSettings(kept(settings()))
    }

    /** The user left the Detect tab: step 2 gives its video back to the Points tab, and keeps the range. */
    fun hidden() {
        if (step != Step.RANGE) return
        rangeView?.let { keptRange = it.range; it.pause() }
        releaseVideo()
    }

    /**
     * The user came back to the Detect tab: step 2 opens its video again. A page with no more use (a run with no points)
     * starts again at the step of the state.
     */
    fun shown() {
        when (step) {
            Step.RANGE -> if (rangeView == null) show(Step.RANGE)
            Step.NO_POINTS -> startStep()
            else -> render()
        }
        takeFocus()
    }

    /**
     * The wizard takes the focus when a page opens. A new page removes the button that had the focus, and Swing then
     * gives the focus to the next control of the window: "Projects" in the sidebar. Space pressed that button and left
     * the tab (the user, 2026-12-23). After a click on "Detect" in the sidebar, Space did nothing.
     * The match range step always takes it, so that Space plays the video. Another page keeps a focus that is in it.
     */
    private fun takeFocus() = EventQueue.invokeLater {
        if (disposed || !view.isShowing) return@invokeLater
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
        if (step == Step.RANGE || owner == null || !javax.swing.SwingUtilities.isDescendingFrom(owner, view)) view.requestFocusInWindow()
    }

    /** The first steps again (after the review): the state of the runner, an earlier run, or the notice. */
    fun restart() {
        if (!disposed) startStep()
    }

    /** The first step: the state of the runner, an earlier run, or the notice. */
    private fun startStep() {
        val state = engine.state
        val dir = host.projectDir
        earlier = dir?.let { EarlierRun.read(it, workFolder()) }
        // The author (2026-12-27): only tennis has the detection. An old project of another sport shows only step 0, with
        // the way to its review. Step 0 is the only start of the wizard then, so no step of a new run can open.
        if (!host.canDetect) {
            earlier = EarlierRun.reviewOnly(earlier)
            showsEarlier = true
            show(Step.EARLIER)
            return
        }
        // A155: a finished run of now whose result is not added yet: the wizard adds it.
        val finishedNow = state is DetectState.Finished && state.projectDir == dir && !EarlierRun.imported(dir!!, state.resultFile)
        // Step 4 (auto-detect): an open player question of an Advanced result comes again after an app exit
        val pending = dir?.let(::pendingResult)
        showsEarlier = earlier != null && !(state is DetectState.Running && state.projectDir == dir) && !finishedNow && pending == null
        when {
            state is DetectState.Running && state.projectDir == dir -> show(Step.PROGRESS)
            finishedNow && state is DetectState.Finished -> {
                show(Step.NOTICE)
                addResult(state.resultFile)
            }
            pending != null -> {
                show(Step.NOTICE)
                addResult(pending)
            }
            earlier?.let(::resultAgain) == true -> {
                showsEarlier = false
                resultCount = host.autoPoints().size
                val newest = dir?.let { org.litvin.autodetect.DetectImport.newestRun(it)?.second }
                resultFormat = newest?.format
                resultWarnings = newest?.warnings.orEmpty()
                resultWinners = newest?.let { advancedWinners(it) } == true
                resultRunSeconds = earlier?.runSeconds
                show(Step.RESULT)
            }
            earlier != null -> show(Step.EARLIER)
            else -> show(Step.NOTICE)
        }
    }

    /**
     * A197 item 13: true when "Detect points" must come back to the Result step: the run of [run] is finished and added,
     * and the user has not reviewed one of its points yet. After the first reviewed point, step 0 shows the run with
     * "Continue review" and "Erase and start over", as before.
     */
    private fun resultAgain(run: EarlierRun): Boolean {
        val auto = host.autoPoints()
        return run.finished && run.imported && auto.isNotEmpty() && auto.none { it.auto?.reviewed == true }
    }

    /** The work folder of the project video, or null when the project has no single video file. */
    private fun workFolder(): File? {
        val dir = host.projectDir ?: return null
        val video = runVideo() ?: return null
        return runCatching { workDir(dir, video) }.getOrNull()
    }

    /**
     * A197 item 29: the video of a run: one file, or several files when the runner takes them
     * ([DetectEngine.supportsSeveralFiles]). Null when the project has no video the runner can read.
     */
    private fun runVideo(): org.litvin.autodetect.DetectVideo? {
        val video = host.detectVideo ?: return null
        return video.takeIf { !it.isJoined || engine.supportsSeveralFiles }
    }

    /** The length of the video that the run detects: the match range, the trim, or the full video. */
    private fun detectSeconds(): Double? {
        (rangeChoice as? MatchRangeChoice.Range)?.range?.let { return (it.endMs - it.startMs) / 1000.0 }
        host.trimRangeMs?.let { return (it.last - it.first) / 1000.0 }
        return host.videoSeconds
    }

    // ---- The steps.

    private fun rowSteps(): List<Step> {
        val list = ArrayList<Step>()
        if (showsEarlier) list += Step.EARLIER
        list += listOf(Step.NOTICE, Step.RANGE, Step.PLAYERS, Step.PROGRESS)
        if (step == Step.FAILED) list += Step.FAILED else list += Step.RESULT
        return list
    }

    private fun rowLabel(s: Step): String = when (s) {
        Step.EARLIER -> WizardTexts.ROW_EARLIER
        Step.NOTICE -> WizardTexts.ROW_NOTICE
        Step.RANGE -> WizardTexts.ROW_RANGE
        Step.PLAYERS -> tr("detect.wiz.row.playersSettings") // the names, the colors and the clip times (the user, 2026-12-15)
        Step.PROGRESS -> WizardTexts.ROW_DETECTION
        Step.RESULT -> tr("detect.wiz.row.result")
        Step.FAILED -> if (failureStopped) WizardTexts.ROW_STOPPED else WizardTexts.ROW_FAILED
        Step.NO_POINTS -> WizardTexts.ROW_REVIEW
    }

    private fun syncRow() {
        val row = rowSteps()
        val failed = step == Step.FAILED
        // The review window is the last item of the row, but not after a failed run.
        steps.labels = row.map(::rowLabel) + if (failed) emptyList() else listOf(WizardTexts.ROW_REVIEW)
        steps.firstNumber = if (showsEarlier) 0 else 1
        steps.crossed = if (failed) row.indexOf(Step.PROGRESS) else null
        steps.failedEnd = failed
        // A run with no points is at the Result item: its page is the result
        steps.current = row.indexOf(if (step == Step.NO_POINTS) Step.RESULT else step).coerceAtLeast(0)
        // The caption: "Detect points — Players", with the name of the step under its circle.
        caption = tr("detect.wiz.windowTitle", "title" to WizardTexts.TITLE, "step" to steps.labels[steps.current])
        onCaption(caption)
        syncFocusSteps()
    }

    /** For the size check (WizardScaleSnapshotMain): step 0 with the earlier run [run]. */
    internal fun showEarlier(run: EarlierRun) {
        earlier = run
        showsEarlier = true
        show(Step.EARLIER)
    }

    /** For the size check: the page of an import that added no point, with [plan]. */
    internal fun showNoPoints(plan: ImportPlan) {
        emptyPlan = plan
        show(Step.NO_POINTS)
    }

    /**
     * Option B: the progress row over the card. It has the six steps from "Before you start" to "Review"; step 0 has
     * no row. A failed or stopped run marks the Detection step and has no "Next" text (the user, 2026-12-16).
     */
    private fun syncFocusSteps() {
        val order = listOf(Step.NOTICE, Step.RANGE, Step.PLAYERS, Step.PROGRESS, Step.RESULT)
        val names = order.map(::rowLabel) + WizardTexts.ROW_REVIEW
        val now = when (step) {
            Step.EARLIER -> return
            Step.FAILED -> order.indexOf(Step.PROGRESS)
            Step.NO_POINTS -> order.indexOf(Step.RESULT)
            else -> order.indexOf(step)
        }
        val end = step == Step.FAILED || step == Step.NO_POINTS
        focusSteps.show(
            FocusTexts.step(now + 1, names.size) + " ·",
            if (step == Step.FAILED) rowLabel(Step.FAILED) else names[now],
            names.getOrNull(now + 1)?.takeUnless { end }?.let(FocusTexts::next),
            names.indices.map { i ->
                when {
                    i < now -> SegState.DONE
                    i > now -> SegState.TODO
                    step == Step.FAILED -> if (failureStopped) SegState.STOPPED else SegState.FAILED
                    else -> SegState.NOW
                }
            },
        )
    }

    /** Goes to [next]: the step row, the page and the buttons of that step. */
    internal fun show(next: Step) {
        if (step == Step.RANGE && next != Step.RANGE) rangeView?.pause()
        step = next
        onStep()
        syncRow()
        say(" ")
        val content = when (next) {
            Step.EARLIER -> earlierPage()
            Step.NOTICE -> noticePage()
            Step.RANGE -> rangePage()
            Step.PLAYERS -> playersPage()
            Step.PROGRESS -> FocusPage(focusSteps, FocusCard(null, progress.page(liveLoad, filmingTipsGroup(filmingTips)), foot, "detect-run-card"),
                FocusLayout.WIDE_CARD_MAX)
            Step.RESULT -> asking?.let { FocusPage(focusSteps, FocusCard(null, questionPage(it), foot, "detect-identify-card")) } ?: FocusPage(focusSteps, FocusCard(
                FocusPages.resultHero(resultCount, resultFormat, resultRunSeconds, resultArt()),
                FocusPages.resultMain(resultFormat, resultWarnings, startOverButton(UiButton.Kind.SECONDARY), resultWinners),
                foot, "detect-result-card",
            ))
            Step.FAILED -> failedPage()
            Step.NO_POINTS -> FocusPage(focusSteps, FocusCard(FocusPages.noPointsHero(emptyPlan),
                FocusPages.noPointsMain(host.autoPoints().isNotEmpty()), foot, "detect-no-points"))
        }
        view.removeAll()
        view.add(content, BorderLayout.CENTER)
        render()
        setButtons()
        view.revalidate()
        view.repaint()
        takeFocus()
    }

    /** Step 1: the computer check, the notes of the detection, and Next. */
    private fun noticePage(): JComponent {
        val hero = FocusHero(
            LaptopArt(), WizardTexts.ROW_NOTICE, WizardTexts.NOTICE_LOCAL_TITLE, WizardTexts.NOTICE_LOCAL_TEXT,
            titleId = "detect-notice-local-title", ledeId = "detect-notice-local-text", tightPicture = true,
        ).apply { name = "detect-notice-local" }
        // The manager (2026-12-18): less space between the parts in a TIGHT card, so that step 1 fits at 1280x700
        val main = TightColumn(listOfNotNull(
            computerCheck?.component,
            FocusPages.noticeDoes(),
            FocusPages.noticeTiles(host::openFeedback),
        )).apply { name = "detect-notice" }
        return FocusPage(focusSteps, FocusCard(hero, main, foot, "detect-notice-card"))
    }

    /**
     * Q-C (the manager, 2026-12-16): the clips picture of the Result step. It shows three detected points of the
     * project (at 20 %, 80 % and 50 % of the list: the left, the right and the front clip) with their lengths, and a
     * frame of the middle of each point, read off the event thread. With no video or no point, the picture shows
     * drawn courts. The frames have no adjustments of the project (the host does not give them).
     */
    private fun resultArt(): ClipsArt = clipsArt()

    /** The clips picture of [resultArt], also for step 0: [check] and [count] as in [ClipsArt]. */
    private fun clipsArt(check: Boolean = true, count: ClipsCount? = null): ClipsArt {
        val points = host.autoPoints().sortedBy { it.startMs }
        val picks = if (points.isEmpty()) emptyList() else listOf(0.2, 0.8, 0.5).map { points[kotlin.math.round((points.size - 1) * it).toInt()] }
        val art = ClipsArt(picks.map { clipLength(it.endMs - it.startMs) }, check, count)
        val video = host.video?.takeIf { it.isFile }
        if (video == null || picks.isEmpty()) return art
        thread(isDaemon = true, name = "detect-result-frames") {
            org.litvin.media.mpv.MpvFrameReader().use { reader ->
                val extract = org.litvin.ui.commons.VideoFrameLoader.mpvOrFfmpeg(reader)
                picks.forEachIndexed { i, p ->
                    val request = org.litvin.ui.commons.VideoFrameRequest(video.absolutePath, (p.startMs + p.endMs) / 2L,
                        org.litvin.adjustments.AdjustmentsV1(), CLIP_FRAME_WIDTH)
                    val image = try {
                        extract(request)
                    } catch (failure: Exception) {
                        null
                    }
                    EventQueue.invokeLater { art.setFrame(i, image) }
                }
            }
        }
        return art
    }

    /** The length of a clip as the tag of the clips picture: "0:12". */
    private fun clipLength(ms: Int): String {
        val s = ((ms + 500) / 1000).coerceAtLeast(0)
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    /** The end step of a failed or stopped run, or of a failed import. */
    private fun failedPage(): JComponent {
        val note = when {
            importError != null && importAgain != null -> WizardTexts.IMPORT_NOTE
            importError != null -> WizardTexts.IMPORT_NOTE_OVER
            tooShort(failure?.rangeMs) -> WizardTexts.rangeTooShortNote(MIN_RANGE_SECONDS)
            else -> WizardTexts.SAVED_NOTE
        }
        val hero = FocusPages.failedHero(failure, failureStopped, hasServe(), note, importError)
        val main = FocusPages.failedMain(failure, failureStopped, engine.state as? DetectState.Failed, hasServe(), importError, reportCard())
        return FocusPage(focusSteps, FocusCard(hero, main, foot, "detect-failed-card"))
    }

    /** The object of the failure of the page ([PoorDetection.Failure.source]), or null after a stop by the user. */
    private fun failureSource(): Any? = when {
        failureStopped -> null
        importError != null -> importFailure
        else -> (engine.state as? DetectState.Failed)?.takeIf { mine(it) && it.message != null }
    }

    /** B-87 (the author, 2026-12-27): the card that asks for a report of the error. Null after a stop by the user. */
    private fun reportCard(): JComponent? {
        val source = failureSource() ?: return null
        return ReportCard(source) { failureReport(source as? DetectState.Failed)?.let(PoorDetectionAsk.report) }
    }

    /** The main button of the failed page: with the lime "Send a report" on the page, it has only a lime border. */
    private fun failedMainKind() = if (failureSource() == null) UiButton.Kind.LIME else UiButton.Kind.LIME_OUTLINE

    /** The failure of the page for a report: the failed import, or the failed run [failed]. */
    private fun failureReport(failed: DetectState.Failed?): PoorDetection.Failure? {
        val import = importError ?: return failed?.let(PoorDetection.Failure::of)
        return PoorDetection.Failure.of(host.projectDir, import, import, workFolder()?.let { File(it, "run.log") }, runVideo()?.files.orEmpty(), importFailure)
    }

    /** A button of the action bar. */
    private fun footButton(text: String, id: String, ikon: org.kordamp.ikonli.Ikon? = null, kind: UiButton.Kind = UiButton.Kind.SECONDARY,
                           tip: String? = null, action: () -> Unit) = focusButton(text, id, ikon, kind, tip, action)

    /** "Erase the run results and start over": red on step 0 (.btn-danger-ghost), quiet on the result page (.btn-ghost). */
    private fun eraseButton(kind: UiButton.Kind = UiButton.Kind.GHOST) =
        footButton(tr("detect.erase"), "detect-reset", Material2OutlinedAL.DELETE_FOREVER, kind, tr("detect.erase.tip")) {
        eraseAndStartOver()
    }

    /** "Change settings and start over" (the user, 2026-12-16): back to step 1 with the choices of the user. */
    private fun startOverButton(kind: UiButton.Kind) = footButton(WizardTexts.START_OVER, "detect-start-over", Material2OutlinedMZ.TUNE, kind,
        WizardTexts.START_OVER_TIP) { startOver() }.apply { isEnabled = !engine.isRunning }

    private fun setButtons() {
        val left = ArrayList<JComponent>()
        val right = ArrayList<JComponent>()
        var note: String? = null
        var noteColor = Palette.FG_2
        var noteIcon: org.kordamp.ikonli.Ikon? = null
        fun back(to: Step, kind: UiButton.Kind = UiButton.Kind.GHOST) = footButton(WizardTexts.BACK, "detect-back", Material2OutlinedAL.ARROW_BACK, kind) {
            analytics.record(AnalyticsEvent.DetectWizardBack(DetectStepAnalytics.step(step)))
            show(to)
        }
        when (step) {
            Step.EARLIER -> {
                // Option B: the next action is in the card; the bar has only the erase button. With no new run possible, "Erase
                // and start over" is not there, and the note tells why.
                if (host.canDetect) left += eraseButton(UiButton.Kind.DANGER_GHOST) else note = WizardTexts.ONLY_TENNIS
                if (exportsBusy && earlierContinues()) {
                    note = waitForExports(right)
                    noteColor = Palette.YELLOW
                    noteIcon = Material2OutlinedAL.HOURGLASS_EMPTY
                }
            }
            Step.NOTICE -> {
                // The Detect tab: no Cancel. The user goes to another tab.
                if (showsEarlier) left += back(Step.EARLIER)
                val check = computerCheck
                val below = check?.belowMinimum == true
                val checking = check?.checking == true
                // Option B: below the minimum, the note tells what can happen (memory or disk), in red with a warning
                note = when {
                    checking -> tr("detect.focus.notice.checking")
                    below && check?.diskBelow == true && check.ramBelow != true -> tr("detect.focus.notice.belowDisk")
                    below -> tr("detect.focus.notice.below")
                    else -> tr("detect.focus.notice.next")
                }
                if (below) {
                    noteColor = Palette.RED
                    noteIcon = Material2OutlinedMZ.WARNING
                }
                right += bigButton(if (below) ComputerCheckTexts.PROCEED_ANYWAY else WizardTexts.NEXT, "detect-next",
                    Material2OutlinedAL.ARROW_FORWARD, if (below) UiButton.Kind.SECONDARY else UiButton.Kind.LIME) {
                    show(Step.RANGE)
                }.apply { isEnabled = !checking }
            }
            Step.RANGE -> {
                // Option B: Back is a .btn, and Next a normal lime button. There is no "Use the full video": Next with
                // nothing cut detects the full video (the manager, 2026-12-17).
                left += back(Step.NOTICE, UiButton.Kind.SECONDARY)
                val view = rangeView
                val busy = view == null && host.videoSeconds != null
                when {
                    busy -> {
                        note = tr("detect.ui.reviewBusy")
                        noteColor = Palette.YELLOW
                        noteIcon = Material2OutlinedMZ.WARNING
                    }
                    view?.isFull == true -> note = tr("detect.wiz.range.fullNote")
                }
                rangeNoteFull = view?.isFull
                right += footButton(WizardTexts.NEXT, "detect-next", Material2OutlinedAL.ARROW_FORWARD, UiButton.Kind.LIME, WizardTexts.RANGE_NEXT_TIP) {
                    // The user (2026-12-16): the runner does not take a range shorter than its minimum
                    val shown = rangeView
                    if (shown?.tooShort == true) return@footButton
                    rangeChoice = if (shown == null || shown.isFull) MatchRangeChoice.FullVideo else MatchRangeChoice.Range(shown.range)
                    afterRange()
                }.apply { isEnabled = !busy }.also { rangeNext = it }
                syncRangeNext()
            }
            Step.PLAYERS -> {
                left += back(Step.RANGE)
                // The user (2026-12-14): Start needs the singles or doubles choice
                val chosen = playersStep?.format != null
                if (exportsBusy) {
                    note = waitForExports(right)
                    noteColor = Palette.YELLOW
                    noteIcon = Material2OutlinedAL.HOURGLASS_EMPTY
                } else if (!chosen) {
                    // .tipnote: the info icon and the text in --yellow
                    note = FocusTexts.PICK_FORMAT
                    noteColor = Palette.YELLOW
                    noteIcon = Material2OutlinedAL.INFO
                }
                right += startButton().apply {
                    isEnabled = chosen && !engine.isRunning && !exportsBusy
                    toolTipText = tr("detect.players.formatTip").takeUnless { chosen }
                }
            }
            Step.PROGRESS -> {
                val running = engine.state is DetectState.Running && mine(engine.state)
                if (running) {
                    right += bigButton(WizardTexts.STOP, "detect-stop", Material2OutlinedMZ.STOP_CIRCLE, UiButton.Kind.DANGER, WizardTexts.STOP_TIP) { engine.stop() }
                } else {
                    left += back(Step.PLAYERS)
                }
                // The Detect tab: no "Close and continue the detection". The load note above says that the other tabs work.
            }
            Step.FAILED -> {
                // The user (2026-12-16): "Try again" continues the same run, so it helps only when the cause can go away
                // (the disk, a stop). A range that is too short fails again each time: then only "start over" shows.
                val again = importAgain
                val retry = if (importError != null) again != null else !tooShort(failure?.rangeMs)
                // "1 of 5 steps are saved." (.b-foot .muted.small)
                failure?.takeIf { importError == null }?.let { run ->
                    val states = FocusPages.failedStages(run, failureStopped, hasServe(), false)
                    note = WizardTexts.stepsSaved(states.count { it.second == SegState.DONE }, states.size)
                }
                if (retry) {
                    left += startOverButton(UiButton.Kind.SECONDARY)
                    // "Try again" of a run (not of an import) waits for the exports
                    val waits = again == null && exportsBusy
                    if (waits) {
                        note = waitForExports(right)
                        noteColor = Palette.YELLOW
                        noteIcon = Material2OutlinedAL.HOURGLASS_EMPTY
                    }
                    right += bigButton(WizardTexts.TRY_AGAIN, "detect-try-again", Material2OutlinedMZ.REPLAY, failedMainKind(),
                        tip = if (again != null) null else WizardTexts.TRY_AGAIN_TIP) {
                        if (again != null) retryImport(again) else startRun()
                    }.apply { isEnabled = !engine.isRunning && !waits }
                } else {
                    right += bigButton(WizardTexts.START_OVER, "detect-start-over", Material2OutlinedMZ.TUNE, failedMainKind(), tip = WizardTexts.START_OVER_TIP) {
                        startOver()
                    }.apply { isEnabled = !engine.isRunning }
                }
            }
            Step.RESULT -> {
                // A197 item 18: "Erase and start over" of step 0 (the same text, question and effect), not the main button
                left += eraseButton()
                // Step 4: while a player question is open, the points are not in the project yet, so Next is off
                note = if (asking != null) tr("detect.identify.nextOff") else tr("detect.result.next")
                // The points are already in the project: the tab comes back to this page until the user reviews a point.
                right += bigButton(WizardTexts.NEXT, "detect-result-next", Material2OutlinedAL.ARROW_FORWARD) {
                    if (asking != null) return@bigButton
                    analytics.record(AnalyticsEvent.DetectResultAction(AnalyticsEvent.DetectResultChoice.REVIEW))
                    EventQueue.invokeLater { onReview() }
                }.apply { isEnabled = asking == null }
            }
            Step.NO_POINTS -> {
                // Option B: the main action is the Points tab, as on step 0; the review is the second action
                onPointsTab?.let { open ->
                    right += bigButton(FocusTexts.OPEN_POINTS, "detect-open-points", Material2OutlinedMZ.SPORTS_TENNIS) { EventQueue.invokeLater { open() } }
                }
                if (host.autoPoints().isNotEmpty()) {
                    right += footButton(WizardTexts.OPEN_REVIEW, "detect-open-review", Material2OutlinedMZ.RATE_REVIEW,
                        if (onPointsTab == null) UiButton.Kind.LIME else UiButton.Kind.SECONDARY) {
                        EventQueue.invokeLater { onReview() }
                    }
                }
            }
        }
        foot.set(left, right, note, noteColor, noteIcon)
    }

    /**
     * The bar of a start button that waits for the exports: "Open Export" (a ghost button, when the app gives
     * [onOpenExport]) goes into [right], and the note text comes back.
     */
    private fun waitForExports(right: MutableList<JComponent>): String {
        onOpenExport?.let { open ->
            right += footButton(WizardTexts.OPEN_EXPORT, "detect-open-export", org.kordamp.ikonli.feather.Feather.FILM, UiButton.Kind.GHOST) {
                EventQueue.invokeLater { open() }
            }
        }
        return WizardTexts.EXPORTS_BUSY
    }

    /** True when step 0 shows "Continue the run" (a stopped run that can continue). */
    private fun earlierContinues(): Boolean {
        val run = earlier ?: return false
        return !run.finished && !tooShort(run.rangeMs)
    }

    /** The Start button of step 3, with the run time in it ([timeText]). */
    private var start: StartButton? = null

    private fun startButton() = StartButton(WizardTexts.START).apply {
        name = "detect-start"
        estimate = timeText.text
        isEnabled = !engine.isRunning
        addActionListener { startFromPlayers() }
    }.also { start = it }

    /** Start of the players step: saves the names, the colors and the format, then starts or continues the run. */
    private fun startFromPlayers() {
        playersStep?.save()
        val format = playersStep?.format
        host.projectDir?.let { dir -> if (format != null) runCatching { MatchFormatChoice.write(dir, format) } }
        if (continueAfterPlayers) continueRun() else startRun()
    }

    // ---- Step 0: the earlier run.

    /**
     * Option B: the card of the earlier run. Its top says what the run did (the picture: the reviewed part of the points,
     * a result to add, or a stopped run). Its main part has the steps of a run that is not finished, and a box with the
     * one next action of the run. Step 0 has no progress row.
     */
    private fun earlierPage(): JComponent {
        val run = earlier ?: return FocusPage(null, FocusCard(null, null, foot, "detect-earlier-card"))
        val auto = host.autoPoints()
        val title = if (run.finished) WizardTexts.EARLIER_TITLE_FINISHED else WizardTexts.EARLIER_TITLE
        // The author (2026-12-18): a run with added points shows the clips of the Result step with the count under them
        val art: HeroArt = if (FocusPages.earlierHasClips(run, auto)) {
            val count = FocusPages.earlierCount(auto)
            clipsArt(check = count.part == null && auto.all { it.auto?.reviewed == true }, count = count)
        } else {
            FocusPages.earlierArt(run)
        }
        val hero = FocusHero(
            art, WizardTexts.ROW_EARLIER, title, FocusPages.earlierLede(run, auto),
            extras = listOfNotNull(FocusPages.earlierMeta(run)), titleId = "detect-earlier-title", ledeId = "detect-earlier-state",
            eyebrowColor = if (run.failed) Palette.RED else Palette.LIME,
            pictureAspect = art.aspect, pictureHeightFactor = art.designHeight / 150.0,
        )
        val main = FocusPages.earlierMain(run, hasServe(), earlierNext(run, auto))
        return FocusPage(null, FocusCard(hero, main, foot, "detect-earlier-card"))
    }

    /** The box of the next action of the earlier run [run], or null when it has none. */
    private fun earlierNext(run: EarlierRun, auto: List<org.litvin.points.PointV1>): JComponent? {
        fun review() = EventQueue.invokeLater { onReview() }
        val free = !engine.isRunning
        return when {
            !run.finished && tooShort(run.rangeMs) ->
                // The user (2026-12-16): the run cannot continue on a range that is too short
                NextBox(Material2OutlinedMZ.TUNE, tr("detect.focus.earlier.nextStartOver"), WizardTexts.rangeTooShortNote(MIN_RANGE_SECONDS),
                    listOf(bigButton(WizardTexts.START_OVER, "detect-start-over", Material2OutlinedMZ.TUNE, tip = WizardTexts.START_OVER_TIP) { startOver() }
                        .apply { isEnabled = free }), Tone.YELLOW, id = "detect-earlier-next")
            !run.finished ->
                NextBox(Material2OutlinedMZ.PLAY_ARROW, tr("detect.focus.earlier.nextContinue"), tr("detect.focus.earlier.nextContinueText"),
                    listOf(bigButton(WizardTexts.CONTINUE, "detect-continue", Material2OutlinedMZ.PLAY_ARROW, tip = WizardTexts.CONTINUE_TIP) { continueRun() }
                        .apply { isEnabled = free && !exportsBusy }), id = "detect-earlier-next")
            run.result != null && !run.imported ->
                // keep: the icon font has no download_done; a check is the nearest icon
                NextBox(Material2OutlinedAL.DONE, tr("detect.focus.earlier.nextAdd"), tr("detect.focus.earlier.nextAddText"),
                    listOf(bigButton(WizardTexts.USE_RESULT, "detect-use-result", Material2OutlinedAL.DONE, tip = WizardTexts.USE_RESULT_TIP) {
                        addResult(run.result)
                    }), id = "detect-earlier-next")
            auto.isEmpty() -> null
            auto.all { it.auto?.reviewed == true } -> {
                // S2 (2026-12-16): the review closes itself after the last open item; then this page shows
                val points = onPointsTab
                val back = footButton(WizardTexts.BACK_TO_REVIEW, "detect-earlier-review-open", Material2OutlinedMZ.UNDO,
                    if (points != null) UiButton.Kind.SECONDARY else UiButton.Kind.LIME) { review() }
                    .apply { if (points == null) preferredSize = java.awt.Dimension(preferredSize.width, FocusLayout.BIG_BUTTON_HEIGHT) }
                val open = points?.let { bigButton(FocusTexts.OPEN_POINTS, "detect-open-points", Material2OutlinedMZ.SPORTS_TENNIS) { EventQueue.invokeLater { it() } } }
                NextBox(Material2OutlinedAL.ARROW_FORWARD, tr("detect.focus.earlier.nextPoints"), tr("detect.focus.earlier.nextPointsText"),
                    listOfNotNull(open, back), id = "detect-earlier-next")
            }
            else -> {
                val started = auto.any { it.auto?.reviewed == true }
                NextBox(Material2OutlinedAL.FACT_CHECK, tr(if (started) "detect.focus.earlier.nextReview" else "detect.focus.earlier.nextStartReview"),
                    tr("detect.focus.earlier.nextReviewText"),
                    listOf(bigButton(if (started) WizardTexts.CONTINUE_REVIEW else WizardTexts.START_REVIEW, "detect-earlier-review-open",
                        Material2OutlinedMZ.PLAY_ARROW) { review() }), id = "detect-earlier-next")
            }
        }
    }

    /**
     * True while the players step asks singles or doubles for "Continue the run": its Start continues the run. The user
     * (2026-12-14): the format of a run comes only from the choice of the user, so a stopped run of a project with no
     * saved choice (from before) does not continue as singles.
     */
    private var continueAfterPlayers = false

    /** Step 0 "Continue the run": the earlier run again, with the clip times and the range of that run. */
    private fun continueRun() {
        val run = earlier ?: return
        if (settings().format == null) {
            continueAfterPlayers = true
            show(Step.PLAYERS)
            return
        }
        continueAfterPlayers = false
        rangeChoice = null
        // B-83: the run continues with its own choice of "Look for missed points" (a run of before: with it)
        launch(settings().copy(deepSearch = run.deepSearch ?: true), run.rangeMs)
    }

    /**
     * "Change settings and start over" (the user, 2026-12-16): back to step 1, so that the user can change the match
     * range, the players and the clip times, and then start a new run. The choices of the user stay: the range step
     * shows the range of the project trim (the range of the last run), and the players step keeps its names, colors and
     * format. The points and the saved steps of the detection stay ("Erase the run results and start over" erases them).
     */
    private fun startOver() {
        if (engine.isRunning) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return
        }
        val state = engine.state
        if ((state is DetectState.Failed || state is DetectState.Finished) && mine(state)) engine.reset()
        failure = null
        importError = null
        importAgain = null
        rangeChoice = null
        continueAfterPlayers = false
        showsEarlier = false
        show(Step.NOTICE)
    }

    /** True when [rangeMs] is shorter than the runner takes: a run on it fails at once. */
    private fun tooShort(rangeMs: LongRange?): Boolean = rangeMs != null && rangeMs.last - rangeMs.first < MIN_RANGE_MS

    /** Sets the Next button of the range step: off, with the reason as its tip, while the range is too short. */
    /** The range of the last foot of step 2 was the full video (the note "Nothing is cut"), or null. */
    private var rangeNoteFull: Boolean? = null

    private fun syncRangeNext() {
        val view = rangeView ?: return
        if (step == Step.RANGE && view.isFull != rangeNoteFull) return setButtons()
        val next = rangeNext ?: return
        next.isEnabled = !view.tooShort
        next.toolTipText = if (view.tooShort) WizardTexts.rangeTooShort(MIN_RANGE_SECONDS) else WizardTexts.RANGE_NEXT_TIP
    }

    private fun eraseAndStartOver() {
        val dir = host.projectDir ?: return
        if (engine.isRunning) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return
        }
        if (!confirmErase(view)) return
        if (step == Step.RESULT) analytics.record(AnalyticsEvent.DetectResultAction(AnalyticsEvent.DetectResultChoice.AGAIN))
        val work = earlier?.work ?: workFolder()
        val files = File(dir, DetectImport.FOLDER)
        val root = workRoot
        val cleared = (work == null || !work.exists() || (root != null && EarlierRun.clearWork(root, work))) &&
            (!files.exists() || files.deleteRecursively())
        if (!cleared) {
            say(tr("detect.erase.failed"), Palette.RED)
            return
        }
        host.eraseAllPoints()
        val state = engine.state
        if ((state is DetectState.Finished && state.projectDir == dir) || (state is DetectState.Failed && state.projectDir == dir)) {
            engine.reset()
        }
        earlier = null
        showsEarlier = false
        failure = null
        asking = null                                                   // the folder of the open question is gone
        show(Step.NOTICE)
    }

    // ---- Step 2: the match range.

    /**
     * Option B: the range step uses the full width: the progress row, the video with the range controls at its side,
     * and the action bar at the bottom.
     */
    private fun rangePage(): JComponent {
        if (rangeView == null) {
            rangeVideo = host.openRangeVideo()?.also { video -> keptRange?.let { video.initial = it } }
            rangeView = rangeVideo?.let { BeforeDetection(it, MIN_RANGE_MS) }?.also { it.onChange = ::syncRangeNext }
        }
        val videoMs = host.videoSeconds?.let { (it * 1000).toLong() }
        val body = rangeView?.component ?: videoMs?.let { ms ->
            // Another window has the video: the range page with no input under a cover (option B, "busy")
            BusyRange(ms, host.trimRangeMs?.let { org.litvin.adjustments.TrimRange(it.first, it.last) }).component
        } ?: Stack(pad = Insets(24, FocusLayout.PAGE_PAD_X, 24, FocusLayout.PAGE_PAD_X)).apply {
            add(WrapText(WizardTexts.NO_VIDEO, UiKit.font(14f), Palette.FG_2, 1.45f, WizardLayout.BODY_WIDTH).apply { name = "detect-range-none" })
        }
        return JPanel(BorderLayout()).apply {
            isOpaque = false
            name = "detect-range-page"
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                // .rb-top: padding 16 40, a line under it, and the steps at most 1100 px wide in the middle
                border = BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Palette.LINE),
                    BorderFactory.createEmptyBorder(16, 40, 16, 40))
                add(object : JPanel(null) {
                    init {
                        isOpaque = false
                        add(focusSteps)
                    }

                    override fun getPreferredSize(): java.awt.Dimension = focusSteps.preferredSize

                    override fun doLayout() {
                        val w = minOf(width, 1100)
                        focusSteps.setBounds((width - w) / 2, 0, w, height)
                    }
                }, BorderLayout.CENTER)
            }, BorderLayout.NORTH)
            add(body, BorderLayout.CENTER)
            add(foot, BorderLayout.SOUTH)
        }
    }

    /** A197 item 21: the players step comes after the match range, where the lab wizard has its players step. */
    private fun afterRange() {
        continueAfterPlayers = false
        computerCheck?.setVideoSeconds(detectSeconds())
        show(Step.PLAYERS)
    }

    /** Closes the video of step 2, so that the Points tab has it again. */
    private fun releaseVideo() {
        rangeVideo?.close()
        rangeVideo = null
        rangeView = null
    }

    // ---- Step 3: the run time of the players and settings step.

    /**
     * The run time of the range on this computer, outside the event thread: the estimate of the runner, else the Rough
     * estimate of the computer check (A166). Once for each range, and [again] after the device of the run changed (B-85:
     * the answer of [askGpu]). The time on the Start button stays until the new estimate comes: it never waits.
     */
    private fun estimate(again: Boolean = false) {
        val video = runVideo()
        val range = rangeMs()
        if (video == null) return showTime()
        if (!again && (estimating || (estimatedFor == range && runSeconds != null))) return showTime()
        // Only the last estimate counts: an older one can have the time of the other device
        val round = ++estimateRound
        if (runSeconds == null || estimatedFor != range) {
            estimating = true
            showTime()
        }
        thread(name = "autodetect-rough-estimate", isDaemon = true) {
            val seconds = runCatching { engine.estimateSeconds(video, range, deepSearch = true) }.getOrNull()
            val noDeep = if (hasDeep()) runCatching { engine.estimateSeconds(video, range, deepSearch = false) }.getOrNull() else seconds
            EventQueue.invokeLater {
                if (round != estimateRound) return@invokeLater
                estimating = false
                estimatedFor = range
                runSeconds = seconds
                runSecondsNoDeep = noDeep
                showTime()
            }
        }
    }

    /**
     * The run time next to the Start button: "about 38 min", or no text when it is not known. A197: no class of the
     * computer (no rating of the speed in the release view).
     */
    private fun showTime() {
        val estimate = if (!hasDeep() || deepSearch.isSelected) runSeconds else runSecondsNoDeep ?: runSeconds
        val basicSeconds = estimate ?: computerCheck?.roughSeconds
        // Step 4 (auto-detect): the level cards show the time of each level; the Start button the time of the selected one
        val added = levels?.let { detectSeconds()?.let { s -> engine.advancedLevel?.addedSeconds(host.videoSeconds ?: s, s) } }
        levels?.showTimes(basicSeconds, added, basicReady, estimating)
        val seconds = when {
            levels?.advancedSelected != true -> basicSeconds
            added == null -> null
            basicReady -> added
            else -> basicSeconds?.let { it + added }
        }
        timeText.text = when {
            estimating -> tr("detect.level.estimating")
            seconds != null -> tr("detect.time.about", "time" to DetectTexts.duration(seconds.toLong()))
            else -> ""
        }
        start?.estimate = timeText.text
    }

    /**
     * B-85: asks the runner for the GPU of the next run. The answer comes on another thread; the UI never waits (the first
     * question starts the WebGPU plugin, about 1 s). A runner that does not tell keeps [GpuView.Unknown].
     */
    private fun askGpu() {
        val answer = runCatching { engine.gpuPreview() }.getOrNull() ?: return
        answer.whenComplete { preview, fault ->
            EventQueue.invokeLater {
                if (disposed) return@invokeLater
                gpuView = GpuView.of(preview, fault)
                // B-85: the estimate uses the GPU of this answer. Before the answer it is the CPU time.
                if (estimating || runSeconds != null) estimate(again = true)
            }
        }
    }

    /**
     * B-85: the user turned "Use the GPU" on or off. The value is saved at once, so that the selector reads it. Then the
     * runner is asked again: for the name of the GPU, and for the time on the Start button ([askGpu]).
     */
    private fun gpuChanged() {
        saveSettings(kept(settings()))
        askGpu()
    }

    /** A197 item 32: the runner has the serve step (its pose models are there). */
    private fun hasServe(): Boolean = engine.stageWeights?.containsKey(org.litvin.autodetect.DetectStage.SERVE) == true

    /** B-83: the runner has the deep search stage, so "More options" has the switch "Look for missed points". */
    private fun hasDeep(): Boolean = engine.stageWeights?.containsKey(org.litvin.autodetect.DetectStage.DEEP) == true

    /**
     * The settings of a run: Basic Rough (no ball stages), with the clip times of step 3. A197 item 32: the match format
     * of the project (the names of the players step, which writes them into the project before this step).
     */
    private fun settings(): DetectSettings = DetectSettings(
        // Step 4 (auto-detect): Advanced only when its card is selected (the paid app); the runner checks the gate again
        level = if (levels?.advancedSelected == true && Edition.isPaid) DetectLevel.ADVANCED else DetectLevel.BASIC,
        mode = DetectMode.ROUGH,
        padBeforeMs = padBefore.selectedItem as? Int ?: 0,
        padAfterMs = padAfter.selectedItem as? Int ?: 0,
        // The user (2026-12-14): only the singles or doubles choice of the players step (also the saved one) sets the format
        format = playersStep?.format ?: host.projectDir?.let(MatchFormatChoice::read),
        // B-83: a runner with no deep search keeps the saved choice
        deepSearch = if (hasDeep()) deepSearch.isSelected else saved.deepSearch,
        detectGpu = useGpu.isSelected,
    ).normalized()

    /** The settings of the controls now. For the tests. */
    internal fun currentSettings(): DetectSettings = settings()

    private fun rangeMs(): LongRange? = (rangeChoice as? MatchRangeChoice.Range)?.range?.let { it.startMs..it.endMs }

    private fun startRun() {
        // A81: the run detects only in the match range, and the project trim becomes that range.
        val choice = rangeChoice ?: MatchRangeChoice.FullVideo
        val duration = rangeVideo?.durationMs
        val rangeMs = rangeMs() ?: if (step == Step.FAILED) failure?.rangeMs else null
        // Detection steps: the computer check of a new run from the Players step (the page reads the check already)
        val fromPlayers = step == Step.PLAYERS
        val started = launch(settings(), rangeMs) { if (choice is MatchRangeChoice.Range && duration != null) host.applyMatchRange(choice.range, duration) }
        if (started && fromPlayers) analytics.record(AnalyticsEvent.DetectRunCheck(DetectStepAnalytics.checkLevel(computerCheck)))
    }

    /**
     * Starts a run with [settings] in [rangeMs], and goes to the progress. [beforeStart] runs after the checks, just
     * before the start. False when the run did not start (the wizard then shows why).
     */
    private fun launch(settings: DetectSettings, rangeMs: LongRange?, beforeStart: () -> Unit = {}): Boolean {
        // The author (2026-12-27): only tennis. The app offers no start for another sport; this is the last check.
        if (!host.canDetect) {
            say(WizardTexts.ONLY_TENNIS, Palette.RED)
            return false
        }
        // The user (2026-12-17): no run starts while an export runs or waits; each start point comes here
        if (exportsBusy) {
            say(WizardTexts.EXPORTS_BUSY, Palette.YELLOW)
            return false
        }
        val dir = host.projectDir
        val video = runVideo()
        if (dir == null || video == null) {
            say(tr("detect.wiz.needsVideoAny"), Palette.RED)
            return false
        }
        // A197 item 29: all files of the video must be on the disk
        video.missingFiles().firstOrNull()?.let { missing ->
            say(tr("detect.wiz.fileMissing", "name" to missing.name), Palette.RED)
            return false
        }
        // The user (2026-12-16): a range shorter than the runner takes fails at once, also with "Continue the run"
        if (tooShort(rangeMs)) {
            say(WizardTexts.rangeTooShort(MIN_RANGE_SECONDS), Palette.RED)
            return false
        }
        // B-83: a continued run can have another deep search choice than the switch; the saved choice is the switch
        saveSettings(settings.copy(deepSearch = settings().deepSearch))
        // Step 4 (auto-detect): the level that the user started last is the first choice of the next wizard
        if (levels != null) startedLevel = settings.effectiveLevel
        val workName = runCatching { VideoIdentity.workName(dir, video) }.getOrElse {
            say(WizardTexts.noVideoFile(it.message), Palette.RED)
            return false
        }
        if (engine.isRunning) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return false
        }
        releaseVideo()
        beforeStart()
        if (!engine.start(dir, workName, video, settings, host.videoSeconds, rangeMs)) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return false
        }
        failure = null
        importError = null
        importAgain = null
        show(Step.PROGRESS)
        return true
    }

    // ---- The result.

    /**
     * Reads the result [file] and adds its points. A Basic result has no winners, so there is no player question (A194).
     * Step 4 (auto-detect): an Advanced result first asks "Who is at the near end?" for each look of the players (A115);
     * the import starts after all answers ([given], else the answers that the project keeps).
     */
    private fun addResult(file: File, given: List<Pair<Int?, Boolean>>? = null) {
        if (adding) return
        val dir = host.projectDir ?: return importFailed(file, tr("detect.wiz.needsVideoAny"), retry = false)
        val read = runCatching { DetectResult.read(file) }.getOrElse {
            return importFailed(file, WizardTexts.noResultFile(it.message), retry = false)
        }
        DetectImport.checkVideo(read, runVideo())?.let { problem ->
            return importFailed(file, DetectTexts.importProblem(problem), retry = false)
        }
        var swapped = false
        var lookSwaps: List<Boolean>? = null
        playerQuestions(file, read)?.let { asked ->
            asked.answers += (given ?: pendingAnswers(dir, file)).take(asked.count)
            if (asked.answers.size < asked.count) return ask(asked)
            swapped = asked.answers.first().second
            lookSwaps = org.litvin.autodetect.DetectImportLab.lookSwaps(read.looks.size, asked.answers)
        }
        asking = null
        adding = true
        try {
            // The user (2026-12-14): the format of the run is the choice of the user; the run keeps it in its result
            val settings = settings().let { s -> if (s.format == null) s.copy(format = read.format?.chosen) else s }
            saveSettings(kept(settings))
            // S5 (2026-12-16): a failed import (the host showed the error) ends on the failed page, not on the progress
            val plan = runCatching { host.importResult(file, settings, swapped = swapped, rangeMs = read.rangeMs(), lookSwaps = lookSwaps) }
                .getOrElse { null }
                ?: return importFailed(file, WizardTexts.IMPORT_FAILED, retry = true)
            PendingPlayers.clear(dir)
            val runSeconds = workFolder()?.let { EarlierRun.read(dir, it) }?.runSeconds
            engine.reset()
            if (!host.canDetect) {
                // The result page offers a new run, so a project that cannot run goes back to step 0
                startStep()
            } else if (plan.points.isNotEmpty()) {
                // A197 item 13: the Result step first; the review window (the last item of the row) opens with Next.
                resultCount = plan.points.size
                resultFormat = read.format
                resultWarnings = read.warnings
                resultWinners = advancedWinners(read)
                resultRunSeconds = runSeconds
                show(Step.RESULT)
            } else {
                emptyPlan = plan
                show(Step.NO_POINTS)
            }
            // B-87: the first moment of the poor-detection check, after the step of the result shows
            org.litvin.autodetect.ReviewStatsRecord.newestImport(dir)?.first?.let { name ->
                runCatching { PoorDetectionAsk.detected(dir, name, PoorDetection.foundPoints(read), PoorDetection.rangeSeconds(read), org.litvin.autodetect.LabelMode.isOn()) }
            }
        } finally {
            adding = false
        }
    }

    /**
     * Step 4 (auto-detect, the manager 2026-12-30): the open player question of the Advanced result [file]: the
     * [questions] (look index and question rally) or one [plain] question, and the [answers] so far (look index, swap).
     */
    private class Asking(
        val file: File,
        val read: DetectResult,
        val questions: List<Pair<Int?, org.litvin.autodetect.DetectedRally>>,
        val plain: Boolean,
    ) {
        val answers = mutableListOf<Pair<Int?, Boolean>>()
        val count: Int get() = if (plain) 1 else questions.size
    }

    /** The open player question, or null. */
    private var asking: Asking? = null

    /** The player questions of an Advanced result [read], or null: a Basic result, or a result with no winners. */
    private fun playerQuestions(file: File, read: DetectResult): Asking? {
        if (DetectImport.levelOf(read) != DetectLevel.ADVANCED) return null
        val questions = org.litvin.autodetect.DetectImportLab.questionRallies(read, read.rangeMs())
        val plain = questions.isEmpty() && org.litvin.autodetect.DetectImportLab.needsPlainQuestion(read, read.rangeMs())
        return if (questions.isEmpty() && !plain) null else Asking(file, read, questions, plain)
    }

    /** The answers that the project keeps for the result [file]. */
    private fun pendingAnswers(dir: File, file: File): List<Pair<Int?, Boolean>> =
        PendingPlayers.read(dir)?.takeIf { it.resultFile == file.name }?.answers?.map { it.look to it.swapped }.orEmpty()

    /** The result of the project with an open player question that is not added yet, or null. */
    private fun pendingResult(dir: File): File? {
        val pending = PendingPlayers.read(dir) ?: return null
        val file = File(File(dir, DetectImport.FOLDER), pending.resultFile)
        return file.takeIf { pending.resultFile.isNotBlank() && it.isFile && !EarlierRun.imported(dir, it) }
    }

    /** Shows the next question of [asked] on the Result step, and keeps the answers so far in the project. */
    private fun ask(asked: Asking) {
        asking = asked
        keepPending(asked)
        show(Step.RESULT)
    }

    /** Writes the open question into the project, so that it opens again after an app exit (A147 (10)). */
    private fun keepPending(asked: Asking) {
        val dir = host.projectDir ?: return
        if (asked.file.parentFile?.canonicalFile != File(dir, DetectImport.FOLDER).canonicalFile) return
        PendingPlayers.write(dir, PendingPlayers(asked.file.name, asked.answers.map { PendingPlayers.PendingAnswer(it.first, it.second) }))
    }

    /** The page of the question: the picture of the players (or of the start of the rally) and a button for each player. */
    private fun questionPage(asked: Asking): JComponent {
        val dir = host.projectDir
        val body = if (asked.plain) PlayerQuestion.plainBody() else {
            val k = asked.answers.size.coerceAtMost(asked.questions.lastIndex)
            val (look, rally) = asked.questions[k]
            val picture = dir?.let { engine.advancedLevel?.frameFile(asked.read, it, rally.view?.pictureIndex() ?: (rally.start.toInt() + 1)) }
            val part = if (look != null) PlayerQuestion.Part(k + 1, asked.questions.size, asked.read.looks[look].start) else null
            PlayerQuestion.body(picture, rally, part)
        }
        return Stack(gap = 18).apply {
            name = "detect-identify"
            add(body)
            add(PlayerQuestion.bigAnswers(host.players, ::answer))
        }
    }

    /** The answer [near] (the player of the project at the near end) of the open question. */
    private fun answer(near: Int) {
        val asked = asking ?: return
        if (asked.answers.size >= asked.count) return
        asked.answers += if (asked.plain) {
            null to org.litvin.autodetect.DetectImportLab.plainSwapped(near)
        } else {
            val (look, rally) = asked.questions[asked.answers.size]
            look to org.litvin.autodetect.DetectImportLab.isSwapped(rally, near)
        }
        keepPending(asked)
        if (asked.answers.size < asked.count) show(Step.RESULT) else addResult(asked.file, asked.answers.toList())
    }

    /**
     * S5 (2026-12-16): the points of the finished run [file] could not go into the project. On the progress step (and
     * on the failed step, after "Try again") the wizard shows the failed page with [message], so that it never stays on
     * the progress with no next step. [retry]: "Try again" adds the points again (the import can work the next time).
     * On the other steps the message shows above the buttons.
     */
    private fun importFailed(file: File, message: String, retry: Boolean) {
        if (step != Step.PROGRESS && step != Step.FAILED) {
            say(message, Palette.RED)
            return
        }
        importError = message
        importFailure = Any()
        importAgain = file.takeIf { retry }
        failureStopped = false
        failure = workFolder()?.let { work -> host.projectDir?.let { EarlierRun.read(it, work) } }
        show(Step.FAILED)
    }

    /** "Try again" after a failed import: the points of the run once more. */
    private fun retryImport(file: File) {
        importError = null
        importAgain = null
        addResult(file)
    }

    private fun showFailure(state: DetectState.Failed) {
        importError = null
        importAgain = null
        failureStopped = state.message == null
        failure = state.logFile?.parentFile?.let { work -> host.projectDir?.let { EarlierRun.read(it, work) } }
        show(Step.FAILED)
    }

    /** True when [result] is of an Advanced run (it has `rowsFrom`) and a point of it has a winner. */
    private fun advancedWinners(result: DetectResult): Boolean = result.rowsFrom != null && result.rallies.any { it.winner != null }

    private fun mine(state: DetectState): Boolean = when (state) {
        is DetectState.Running -> state.projectDir == host.projectDir
        is DetectState.Finished -> state.projectDir == host.projectDir
        is DetectState.Failed -> state.projectDir == host.projectDir
        DetectState.Idle -> true
    }

    /** Shows the state of the run. At the end of a run of the progress step, adds the points or shows the failure. */
    private fun render() {
        val state = engine.state
        val running = state is DetectState.Running
        val left = (state as? DetectState.Running)?.let { leftTime.of(it) }
        status.text = when {
            state is DetectState.Running && !mine(state) -> WizardTexts.otherProject(state.projectDir.name)
            state is DetectState.Running -> DetectTexts.running(state, left)
            state is DetectState.Failed && mine(state) && state.message != null -> WizardTexts.failed(DetectTexts.error(state.message))
            state is DetectState.Failed && mine(state) -> WizardTexts.STOPPED
            else -> host.projectDir?.let { dir -> DetectImport.latestResult(dir)?.let { dir to it } }
                ?.let { (dir, file) -> runCatching { DetectTexts.result(DetectResult.read(file), dir) }.getOrNull() }
                ?: WizardTexts.NO_RESULT
        }
        if (state is DetectState.Running && mine(state)) {
            progress.showRun(state, left)
        } else if (step == Step.PROGRESS) {
            progress.showState(status.text)
        }
        if (step == Step.PROGRESS && state is DetectState.Finished && mine(state) && !adding) {
            addResult(state.resultFile)
            return
        }
        if (step == Step.PROGRESS && state is DetectState.Failed && mine(state)) {
            showFailure(state)
            return
        }
        if (step == Step.PROGRESS && !running && view.componentCount > 0 && !disposed) setButtons()
        if (running) ticker.start() else ticker.stop()
    }

    private fun say(text: String, color: Color = Palette.FG_2) {
        foot.say(text, color)
    }

    private companion object {
        /** The shortest match range of the runner: the range step and the start use the limit of the runner. */
        const val MIN_RANGE_SECONDS = OnnxRoughRunner.MIN_RANGE_SECONDS
        const val MIN_RANGE_MS = MIN_RANGE_SECONDS * 1000L

        /** The width of the frames of the clips picture: 2x the 124 px of a clip, for a scaled screen. */
        const val CLIP_FRAME_WIDTH = 320
    }
}
