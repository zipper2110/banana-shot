package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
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
import org.litvin.autodetect.VideoIdentity
import org.litvin.i18n.tr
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
import java.awt.Component
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.FlowLayout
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
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.WindowConstants
import kotlin.concurrent.thread

/**
 * A197 (way B, the manager, 2026-12-13): the detection wizard of the first release, Basic Rough only (A194). It runs
 * the detection with a [DetectEngine]: the in-app runner of the release (S5, A191), or the lab runner with the lab
 * switch off. The lab wizard with all its steps is [DetectWizard].
 *
 * The steps: (0 the earlier run), 1 the notice and the computer check, 2 the match range, 3 "Check and start" (the
 * filming tips, the run time and the clip times, and the start), 4 the detection. Then the review window opens. The
 * points get no winners, so there is no player question. A failed or stopped run ends at the end step "Failed" (or
 * "Stopped"); an import that adds no point ends at a page that tells why.
 *
 * The window, the step row, the pages and the buttons are those of [DetectWizard] ([WizardPages]), so both wizards
 * look the same. The component IDs are the same too.
 *
 * - [workRoot]: the folder of the work files of the runs (the free disk of the computer check), or null.
 * - [workDir]: the work folder of the run of a project video, or null (then step 0 shows no earlier run).
 * - [loadSettings], [saveSettings]: the saved clip times.
 */
internal class RoughWizard(
    parent: Component,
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
    private val confirmErase: (Component) -> Boolean = WizardPages::askErase,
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
     * times; the Start button and the run time are under them.
     */
    private fun playersPage(): JComponent {
        val players = playersStep ?: PlayersStep(
            host.playersScore, host::savePlayersScore, initialFormat(),
            onFormat = ::formatPicked,
            settings = WizardPages.clips(padBefore, padAfter),
        ).also { playersStep = it }
        estimate()
        return players.component
    }

    /** The user picked singles or doubles: Start of the players step is on now. */
    private fun formatPicked() {
        if (step == Step.PLAYERS) setButtons()
    }

    /**
     * The user (2026-12-14, "Singles or doubles, no names (user)"): the singles or doubles choice that the project saved
     * ([MatchFormatChoice]), or null: the user picks one. The names of the players do not set it.
     */
    private fun initialFormat(): String? = host.projectDir?.let(MatchFormatChoice::read)

    private val owner: Window? = parent as? Window ?: SwingUtilities.getWindowAncestor(parent)

    private val frame = JFrame(WizardTexts.TITLE).apply {
        defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
        owner?.iconImages?.takeIf { it.isNotEmpty() }?.let { iconImages = it }
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "detect-escape")
        rootPane.actionMap.put("detect-escape", object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent?) = dispose()
        })
    }
    private val block = OwnerBlock(owner, frame)
    private val saved = loadSettings()

    /** The step that the wizard shows. */
    var step = Step.NOTICE
        private set

    internal val steps = StepRow(emptyList()).apply { name = "detect-wizard-steps" }
    private val page = Stack().apply { name = "detect-wizard-page" }
    private val detail = DialogKit.errorLine("detect-detail")
    private val actions = JPanel(BorderLayout()).apply {
        isOpaque = false
        name = "detect-actions"
        border = BorderFactory.createEmptyBorder(WizardLayout.ACTIONS_TOP, DialogKit.PAD_X, WizardLayout.ACTIONS_BOTTOM, DialogKit.PAD_X)
    }

    // Step 0: the earlier run.
    private var earlier: EarlierRun? = null
    private var showsEarlier = false

    /** The number of points that the run added: the Result step shows it. */
    internal var resultCount = 0

    /** The match format of the run of the Result step (the user, 2026-12-14), or null. */
    internal var resultFormat: org.litvin.autodetect.ResultFormat? = null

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
    /** A197 (the user, 2026-12-13): the run time, in a muted text on the row of the Start button. */
    private val timeText = JLabel().apply {
        name = "detect-time-text"
        font = UiKit.font(13f)
        foreground = Palette.FG_2
    }
    private val padBefore = WizardPages.padChoice("detect-pad-before", saved.padBeforeMs)
    private val padAfter = WizardPages.padChoice("detect-pad-after", saved.padAfterMs)

    /** The estimated run time in seconds for [estimatedFor] (the match range in ms, or null for all), or null. */
    internal var runSeconds: Double? = null
        private set
    private var estimatedFor: LongRange? = null
    private var estimating = false

    // Step 4: the progress.
    private val progress = ProgressView()
    private val status = JLabel(" ").apply { name = "detect-status" }

    // The end steps.
    private var failure: EarlierRun? = null

    /** The text of a failed import (S5), or null when the failed page shows a failed run. */
    private var importError: String? = null

    /** The result file that "Try again" adds again after a failed import, or null. */
    private var importAgain: File? = null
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

    /** Disables the main window, builds the wizard and shows it when [visible] (the tests build it off the screen). */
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
        // The user (2026-12-15): no title row. The window caption names the step (see [syncRow]), and step 1 says that
        // the detection is a preview. The step row is the top of the window.
        val head = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(16, DialogKit.PAD_X, 10, DialogKit.PAD_X)
            add(steps, BorderLayout.CENTER)
        }
        val body = Stack(pad = Insets(8, DialogKit.PAD_X, 0, DialogKit.PAD_X), gap = 0).apply { add(page) }
        val scroll = DialogKit.scrollBody(body)
        val center = PageAndActions(scroll, actions)
        scroll.viewport.view.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(event: ComponentEvent?) = center.revalidate()
        })
        frame.contentPane = JPanel(BorderLayout()).apply {
            background = Palette.OVERLAY
            add(head, BorderLayout.NORTH)
            add(center, BorderLayout.CENTER)
        }
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(event: WindowEvent?) {
                try {
                    unlisten?.invoke()
                    ticker.stop()
                    releaseVideo()
                    saveSettings(settings())
                } finally {
                    block.release()
                }
            }
        })
        unlisten = engine.listen { EventQueue.invokeLater(::render) }
        startStep()
        frame.pack()
        placeOnScreen()
        return frame
    }

    /** The first step: the state of the runner, an earlier run, or the notice. */
    private fun startStep() {
        val state = engine.state
        val dir = host.projectDir
        earlier = dir?.let { EarlierRun.read(it, workFolder()) }
        // A155: a finished run of now whose result is not added yet: the wizard adds it.
        val finishedNow = state is DetectState.Finished && state.projectDir == dir && !EarlierRun.imported(dir!!, state.resultFile)
        showsEarlier = earlier != null && !(state is DetectState.Running && state.projectDir == dir) && !finishedNow
        when {
            state is DetectState.Running && state.projectDir == dir -> show(Step.PROGRESS)
            finishedNow && state is DetectState.Finished -> {
                show(Step.NOTICE)
                addResult(state.resultFile)
            }
            earlier?.let(::resultAgain) == true -> {
                showsEarlier = false
                resultCount = host.autoPoints().size
                resultFormat = dir?.let { org.litvin.autodetect.DetectImport.newestRun(it)?.second?.format }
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
        return run.finished && run.imported && auto.isNotEmpty() && auto.none { it.auto?.checked == true }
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

    private fun placeOnScreen() {
        val area = screenArea()
        frame.minimumSize = Dimension(minOf(WizardLayout.MIN_WIDTH, area.width), minOf(WizardLayout.MIN_HEIGHT, area.height))
        frame.bounds = WizardLayout.window(area)
        frame.validate()
    }

    private fun screenArea(): Rectangle = runCatching {
        val config = owner?.graphicsConfiguration
            ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val bounds = config.bounds
        val insets = frame.toolkit.getScreenInsets(config)
        Rectangle(bounds.x + insets.left, bounds.y + insets.top, bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom)
    }.getOrElse { Rectangle(0, 0, 1280, 800) }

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
        // The window caption: "Detect points — Players", with the name of the step under its circle.
        frame.title = tr("detect.wiz.windowTitle", "title" to WizardTexts.TITLE, "step" to steps.labels[steps.current])
    }

    /** Goes to [next]: the step row, the page and the buttons of that step. The window keeps its size and place. */
    internal fun show(next: Step) {
        if (step == Step.RANGE && next != Step.RANGE) rangeView?.pause()
        step = next
        syncRow()
        say(" ")
        page.removeAll()
        page.add(
            when (next) {
                Step.EARLIER -> earlierPage()
                Step.NOTICE -> WizardPages.notice(computerCheck?.component, host::openFeedback)
                Step.RANGE -> rangePage()
                Step.PLAYERS -> playersPage()
                Step.PROGRESS -> progress.page(liveLoad, filmingTipsGroup(filmingTips))
                Step.RESULT -> WizardPages.result(resultCount, resultFormat)
                Step.FAILED -> WizardPages.failed(failure, failureStopped, engine.state as? DetectState.Failed, rough = true, serve = hasServe(),
                    note = when {
                        importError != null && importAgain != null -> WizardTexts.IMPORT_NOTE
                        importError != null -> WizardTexts.IMPORT_NOTE_OVER
                        tooShort(failure?.rangeMs) -> WizardTexts.rangeTooShortNote(MIN_RANGE_SECONDS)
                        else -> WizardTexts.SAVED_NOTE
                    },
                    errorText = importError,
                )
                Step.NO_POINTS -> Column(emptyPlan?.let(WizardPages::noPoints) ?: JPanel())
            },
        )
        render()
        setButtons()
        page.revalidate()
        frame.validate()
        frame.repaint()
    }

    private fun setButtons() {
        val left = ArrayList<JComponent>()
        val right = ArrayList<JComponent>()
        fun back(to: Step) = WizardPages.button(WizardTexts.BACK, "detect-back") { show(to) }
        when (step) {
            Step.EARLIER -> {
                val run = earlier
                left += WizardPages.button(tr("detect.erase"), "detect-reset", UiButton.Kind.DANGER, tr("detect.erase.tip")) { eraseAndStartOver() }
                if (run != null && run.finished && run.result != null) {
                    if (!run.imported) {
                        right += WizardPages.button(WizardTexts.USE_RESULT, "detect-use-result", UiButton.Kind.LIME, WizardTexts.USE_RESULT_TIP) {
                            addResult(run.result)
                        }
                    }
                } else if (tooShort(run?.rangeMs)) {
                    // The user (2026-12-16): the run cannot continue on a range that is too short
                    right += WizardPages.button(WizardTexts.START_OVER, "detect-start-over", UiButton.Kind.LIME, WizardTexts.START_OVER_TIP) {
                        startOver()
                    }.apply { isEnabled = !engine.isRunning }
                } else {
                    right += WizardPages.button(WizardTexts.CONTINUE, "detect-continue", UiButton.Kind.LIME, WizardTexts.CONTINUE_TIP) {
                        continueRun()
                    }.apply { isEnabled = !engine.isRunning }
                }
            }
            Step.NOTICE -> {
                if (showsEarlier) left += back(Step.EARLIER) else left += WizardPages.button(WizardTexts.CANCEL, "detect-cancel") { frame.dispose() }
                val below = computerCheck?.belowMinimum == true
                right += WizardPages.button(if (below) ComputerCheckTexts.PROCEED_ANYWAY else WizardTexts.NEXT, "detect-next", UiButton.Kind.LIME) {
                    show(Step.RANGE)
                }
            }
            Step.RANGE -> {
                left += back(Step.NOTICE)
                left += WizardPages.button(WizardTexts.FULL_VIDEO, "detect-full", tip = WizardTexts.FULL_VIDEO_TIP) {
                    rangeChoice = MatchRangeChoice.FullVideo
                    afterRange()
                }
                right += WizardPages.button(WizardTexts.NEXT, "detect-next", UiButton.Kind.LIME, WizardTexts.RANGE_NEXT_TIP) {
                    // The user (2026-12-16): the runner does not take a range shorter than its minimum
                    val view = rangeView ?: return@button
                    if (view.tooShort) return@button
                    rangeChoice = MatchRangeChoice.Range(view.range)
                    afterRange()
                }.apply { isEnabled = rangeView != null }.also { rangeNext = it }
                syncRangeNext()
            }
            Step.PLAYERS -> {
                right += back(Step.RANGE)
                // The user (2026-12-14): Start needs the singles or doubles choice
                val chosen = playersStep?.format != null
                right += startButton().apply {
                    isEnabled = chosen && !engine.isRunning
                    toolTipText = tr("detect.players.formatTip").takeUnless { chosen }
                }
                right += timeText
            }
            Step.PROGRESS -> {
                val running = engine.state is DetectState.Running && mine(engine.state)
                if (running) {
                    left += WizardPages.button(WizardTexts.STOP, "detect-stop", UiButton.Kind.DANGER, WizardTexts.STOP_TIP) { engine.stop() }
                } else {
                    right += back(Step.PLAYERS)
                }
                val close = if (running) tr("detect.wizard.closeContinue") else WizardTexts.CLOSE
                right += WizardPages.button(close, "detect-close", tip = WizardTexts.CLOSE_RUN_TIP) { frame.dispose() }
            }
            Step.FAILED -> {
                left += WizardPages.button(WizardTexts.CLOSE, "detect-close") { frame.dispose() }
                // The user (2026-12-16): "Try again" continues the same run, so it helps only when the cause can go away
                // (the disk, a stop). A range that is too short fails again each time: then only "start over" shows.
                val again = importAgain
                val retry = if (importError != null) again != null else !tooShort(failure?.rangeMs)
                val over = WizardPages.button(WizardTexts.START_OVER, "detect-start-over", if (retry) null else UiButton.Kind.LIME,
                    WizardTexts.START_OVER_TIP) { startOver() }.apply { isEnabled = !engine.isRunning }
                if (retry) {
                    left += over
                    right += WizardPages.button(WizardTexts.TRY_AGAIN, "detect-try-again", UiButton.Kind.LIME,
                        if (again != null) null else WizardTexts.TRY_AGAIN_TIP) {
                        if (again != null) retryImport(again) else startRun()
                    }.apply { isEnabled = !engine.isRunning }
                } else {
                    right += over
                }
            }
            Step.RESULT -> {
                // A197 item 18: "Erase and start over" of step 0 (the same text, question and effect), not the main button
                left += WizardPages.button(tr("detect.erase"), "detect-reset", UiButton.Kind.SECONDARY, tr("detect.erase.tip")) {
                    eraseAndStartOver()
                }
                // The points are already in the project: Close keeps them, and "Detect points" comes back to this page.
                left += WizardPages.button(WizardTexts.CLOSE, "detect-close") { frame.dispose() }
                right += WizardPages.button(WizardTexts.NEXT, "detect-result-next", UiButton.Kind.LIME) {
                    frame.dispose()
                    EventQueue.invokeLater { host.openReview() }
                }
            }
            Step.NO_POINTS -> {
                if (host.autoPoints().isNotEmpty()) {
                    left += WizardPages.button(WizardTexts.OPEN_REVIEW, "detect-open-review") {
                        frame.dispose()
                        EventQueue.invokeLater { host.openReview() }
                    }
                }
                right += WizardPages.button(WizardTexts.CLOSE, "detect-close", UiButton.Kind.LIME) { frame.dispose() }
            }
        }
        val row = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            isOpaque = false
            name = "detect-button-row"
            (left + right).forEachIndexed { i, b ->
                if (i > 0) add(Box.createHorizontalStrut(WizardLayout.BUTTON_GAP))
                add(b)
            }
            isVisible = componentCount > 0
        }
        val inner = JPanel(BorderLayout(0, WizardLayout.DETAIL_GAP)).apply {
            isOpaque = false
            add(detail, BorderLayout.NORTH)
            add(row, BorderLayout.CENTER)
        }
        actions.removeAll()
        actions.add(
            when {
                step == Step.RANGE && rangeView != null -> inner
                // a page with one part has its buttons under the full width; the other pages under the work column
                step == Step.NO_POINTS || step == Step.RANGE -> WorkColumn(inner, full = true)
                else -> WorkColumn(inner)
            },
            BorderLayout.CENTER,
        )
        actions.revalidate()
        actions.repaint()
    }

    private fun startButton() = UiButton(WizardTexts.START, Material2MZ.PLAY_ARROW, UiButton.Kind.LIME).apply {
        name = "detect-start"
        isEnabled = !engine.isRunning
        addActionListener { startFromPlayers() }
    }

    /** Start of the players step: saves the names, the colors and the format, then starts or continues the run. */
    private fun startFromPlayers() {
        playersStep?.save()
        val format = playersStep?.format
        host.projectDir?.let { dir -> if (format != null) runCatching { MatchFormatChoice.write(dir, format) } }
        if (continueAfterPlayers) continueRun() else startRun()
    }

    // ---- Step 0: the earlier run.

    private fun earlierPage(): JComponent {
        val run = earlier ?: return Column(JPanel())
        val review = if (run.finished) {
            WizardPages.reviewGroup(host.autoPoints()) {
                frame.dispose()
                EventQueue.invokeLater { host.openReview() }
            }
        } else {
            null
        }
        return WizardPages.earlier(run, WizardPages.doneSteps(run, rough = true, serve = hasServe()), review, checking = false)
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
        launch(settings(), run.rangeMs)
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
    private fun syncRangeNext() {
        val view = rangeView ?: return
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
        if (!confirmErase(frame)) return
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
        show(Step.NOTICE)
    }

    // ---- Step 2: the match range.

    private fun rangePage(): JComponent {
        if (rangeView == null) {
            rangeVideo = host.openRangeVideo()
            rangeView = rangeVideo?.let { BeforeDetection(it, MIN_RANGE_MS) }?.also { it.onChange = ::syncRangeNext }
        }
        return rangeView?.component ?: Column(
            WrapText(WizardTexts.NO_VIDEO, UiKit.font(14f), Palette.FG_2, 1.45f, WizardLayout.BODY_WIDTH).apply { name = "detect-range-none" },
        )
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
     * estimate of the computer check (A166). Once for each range.
     */
    private fun estimate() {
        val video = runVideo()
        val range = rangeMs()
        if (video == null || estimating || (estimatedFor == range && runSeconds != null)) return showTime()
        estimating = true
        showTime()
        thread(name = "autodetect-rough-estimate", isDaemon = true) {
            val seconds = runCatching { engine.estimateSeconds(video, range) }.getOrNull()
            EventQueue.invokeLater {
                estimating = false
                estimatedFor = range
                runSeconds = seconds
                showTime()
            }
        }
    }

    /**
     * The run time next to the Start button: "about 38 min", or no text when it is not known. A197: no class of the
     * computer (no rating of the speed in the release view).
     */
    private fun showTime() {
        val seconds = runSeconds ?: computerCheck?.roughSeconds
        timeText.text = when {
            estimating -> tr("detect.level.estimating")
            seconds != null -> tr("detect.time.about", "time" to DetectTexts.duration(seconds.toLong()))
            else -> ""
        }
    }

    /** A197 item 32: the runner has the serve step (its pose models are there). */
    private fun hasServe(): Boolean = engine.stageWeights?.containsKey(org.litvin.autodetect.DetectStage.SERVE) == true

    /**
     * The settings of a run: Basic Rough (no ball stages), with the clip times of step 3. A197 item 32: the match format
     * of the project (the names of the players step, which writes them into the project before this step).
     */
    private fun settings(): DetectSettings = DetectSettings(
        level = DetectLevel.BASIC,
        mode = DetectMode.ROUGH,
        padBeforeMs = padBefore.selectedItem as? Int ?: 0,
        padAfterMs = padAfter.selectedItem as? Int ?: 0,
        // The user (2026-12-14): only the singles or doubles choice of the players step (also the saved one) sets the format
        format = playersStep?.format ?: host.projectDir?.let(MatchFormatChoice::read),
    ).normalized()

    /** The settings of the controls now. For the tests. */
    internal fun currentSettings(): DetectSettings = settings()

    private fun rangeMs(): LongRange? = (rangeChoice as? MatchRangeChoice.Range)?.range?.let { it.startMs..it.endMs }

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
        saveSettings(settings)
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

    /** Reads the result [file] and adds its points: Rough gives no winners, so there is no player question (A194). */
    private fun addResult(file: File) {
        if (adding) return
        val dir = host.projectDir ?: return importFailed(file, tr("detect.wiz.needsVideoAny"), retry = false)
        val read = runCatching { DetectResult.read(file) }.getOrElse {
            return importFailed(file, WizardTexts.noResultFile(it.message), retry = false)
        }
        DetectImport.checkVideo(read, runVideo())?.let { problem ->
            return importFailed(file, DetectTexts.importProblem(problem), retry = false)
        }
        adding = true
        try {
            // The user (2026-12-14): the format of the run is the choice of the user; the run keeps it in its result
            val settings = settings().let { s -> if (s.format == null) s.copy(format = read.format?.chosen) else s }
            saveSettings(settings)
            // S5 (2026-12-16): a failed import (the host showed the error) ends on the failed page, not on the progress
            val plan = runCatching { host.importResult(file, settings, swapped = false, rangeMs = read.rangeMs()) }
                .getOrElse { null }
                ?: return importFailed(file, WizardTexts.IMPORT_FAILED, retry = true)
            PendingPlayers.clear(dir)
            engine.reset()
            if (plan.points.isNotEmpty()) {
                // A197 item 13: the Result step first; the review window (the last item of the row) opens with Next.
                resultCount = plan.points.size
                resultFormat = read.format
                show(Step.RESULT)
            } else {
                emptyPlan = plan
                show(Step.NO_POINTS)
            }
        } finally {
            adding = false
        }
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
            progress.showRun(state)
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
        if (step == Step.PROGRESS && !running && actions.componentCount > 0 && frame.isDisplayable) setButtons()
        if (running) ticker.start() else ticker.stop()
    }

    private fun say(text: String, color: Color = Palette.FG_2) {
        detail.foreground = color
        detail.text = if (color == Palette.RED || text.isBlank()) text else Html.wrappedTooltip(text, WizardLayout.BODY_WIDTH * 3 / 4)
        detail.isVisible = text.isNotBlank()
        actions.revalidate()
    }

    private companion object {
        /** The shortest match range of the runner: the range step and the start use the limit of the runner. */
        const val MIN_RANGE_SECONDS = OnnxRoughRunner.MIN_RANGE_SECONDS
        const val MIN_RANGE_MS = MIN_RANGE_SECONDS * 1000L
    }
}
