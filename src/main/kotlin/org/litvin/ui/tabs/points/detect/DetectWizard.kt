package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectRunner
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.DetectedRally
import org.litvin.i18n.DisplayFormats
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Html
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.SwitchBox
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import org.litvin.ui.commons.SIDE_PANEL_WIDTH
import java.awt.EventQueue
import java.awt.Graphics
import java.awt.Insets
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.SwingConstants
import javax.swing.Timer

/** The English texts of the detection wizard (A136). Casual and simple words, as in the site copy. */
internal object WizardTexts {
    const val TITLE = "Detect points"
    const val SUB = "lab feature · singles, one video file"

    /** The labels of the step row: the five steps of the wizard, then the review window. */
    val STEPS = listOf("Before you start", "Match range", "Settings", "Detection", "Players", "Review")

    const val NEXT = "Next"
    const val BACK = "Back"
    const val CANCEL = "Cancel"
    const val CLOSE = "Close"
    const val STOP = "Stop"

    // Step 1: the notice (A135, A136).
    const val NOTICE_TITLE = "The detection needs a lot of your computer's power"
    const val NOTICE_APPS = "If you can, close the apps you don't need, and don't open new ones until the detection " +
        "ends. Your computer can be slow during the run."
    const val NOTICE_TIME = "It takes a while: about 1 to 3 hours for each hour of video."
    const val NOTICE_CLOSE = "You can close this window during the run. The detection keeps going, and \"Detect " +
        "points\" brings you back here."

    // Step 2: the match range (A81).
    const val FULL_VIDEO = "Use the full video"
    const val FULL_VIDEO_TIP = "Detects the points of the full video. The trim of the video does not change."
    const val RANGE_NEXT_TIP = "Detects the points from the match start to the match end. The trim of the video " +
        "becomes this range."
    const val NO_VIDEO = "Another window uses the video now, for example the review window. Close it to set the " +
        "match range, or use the full video."

    // Step 3: the settings. Step 1 has the only time estimate (A136): the scope hints have no numbers.
    const val RALLIES_ONLY = "Rallies only"
    const val RALLIES_WINNERS = "Rallies and winners"
    const val FASTER = "faster"
    const val SLOWER = "slower"
    const val START = "Start detection"
    const val ADD = "Add points"
    const val ADD_TIP = "Adds the points of the last result again, for example with other settings"
    const val NO_RESULT = "No result for this project yet."
    const val BAD_SECONDS = "Type the seconds as a number, for example 1.5"
    const val NEEDS_VIDEO = "The detection needs a project with one video file."
    const val ALREADY_RUNNING = "A detection is already running."
    const val STOPPED = "The detection was stopped. A new start continues after the last complete step."
    fun failed(message: String) = "The detection failed: $message"
    fun otherProject(name: String) = "A detection runs for the project \"$name\"."
    fun noVideoFile(message: String?) = "The video file does not open: $message"

    // Step 4: the progress.
    const val TOTAL = "Total"
    const val RUN_CLOSE = "You can close this window. The detection keeps going."
    const val STOP_TIP = "Stops the detection. A new start continues after the last complete step."
    const val CLOSE_RUN_TIP = "Closes this window. The detection keeps going."
    fun runTime(time: String) = "Run time $time."

    // Step 5: the players.
    const val LATER = "Later"
    const val LATER_TIP = "Closes this window. \"Detect points\" asks again."
    fun noResultFile(message: String?) = "The result file does not open: $message"
}

/**
 * The detection wizard (A136, the user 2026-12-09): one window with a step row. 1 the notice on the load and the
 * time, 2 the match range (A81), 3 the settings, 4 the progress, 5 the player question (A115, one for each look).
 * Then the review window opens: it stays a window of its own, and it is the end of the step row.
 *
 * A closed wizard does not stop a run. The "Detect points" button opens the wizard again at step 4 during a run of
 * the project, and at step 5 when the run has a result; else at step 1.
 *
 * Component IDs: detect-wizard, detect-wizard-steps, detect-notice (step 1), before-detect (step 2),
 * detect-settings (step 3), detect-run (step 4), detect-player-question (step 5), detect-next, detect-back,
 * detect-cancel, detect-full, detect-start, detect-add, detect-stop, detect-close, detect-later, detect-detail.
 */
internal class DetectWizard(parent: Component, private val runner: DetectRunner, private val host: DetectHost) {
    /** The steps of the wizard, in order. */
    enum class Step { NOTICE, RANGE, SETTINGS, PROGRESS, PLAYERS }

    private val dialog = DialogKit.modal(parent, WizardTexts.TITLE)
    private val saved = runner.loadSettings()

    /** The step that the wizard shows. */
    var step = Step.NOTICE
        private set

    internal val steps = StepRow(WizardTexts.STEPS).apply { name = "detect-wizard-steps" }
    private val page = Stack().apply { name = "detect-wizard-page" }
    private val detail = DialogKit.errorLine("detect-detail")
    private val foot = JPanel(BorderLayout()).apply { isOpaque = false }

    // Step 3: the settings.
    private val scope = SegmentedChoice(
        "detect-scope",
        listOf(
            SegmentedChoice.Option(false, WizardTexts.RALLIES_ONLY, WizardTexts.FASTER),
            SegmentedChoice.Option(true, WizardTexts.RALLIES_WINNERS, WizardTexts.SLOWER),
        ),
    ).apply { selected = saved.ballPass }
    private val advanced = host.advancedScoring
    private val addFaults = SwitchBox(DetectTexts.faults(advanced)).apply {
        name = "detect-faults"
        toolTipText = DetectTexts.FAULTS_TIP
        isSelected = saved.faults(advanced)
    }
    private val shortPoints = SwitchBox("Short points: ace, double fault").apply { isSelected = saved.shortPoints }
    private val threshold = SegmentedChoice(
        "detect-threshold",
        listOf(
            SegmentedChoice.Option(0.6, "Fewer", "only clear rallies"),
            SegmentedChoice.Option(0.5, "Normal"),
            SegmentedChoice.Option(0.4, "More", "also doubtful ones"),
        ),
    ).apply { selected = listOf(0.6, 0.5, 0.4).minBy { kotlin.math.abs(it - saved.threshold) } }
    private val padBefore = JTextField(seconds(saved.padBeforeMs)).apply { name = "detect-pad-before" }
    private val padAfter = JTextField(seconds(saved.padAfterMs)).apply { name = "detect-pad-after" }
    private val minWinner = SegmentedChoice(
        "detect-min-winner",
        listOf(50, 60, 70, 80).map { SegmentedChoice.Option(it, if (it == 50) "All" else "$it %+") },
    ).apply { selected = listOf(50, 60, 70, 80).minBy { kotlin.math.abs(it - saved.minWinnerPercent) } }
    private val status = JLabel(" ").apply {
        name = "detect-status"
        font = UiKit.font(12.5f)
        foreground = Palette.FG
    }

    // Step 4: the progress.
    private val stepText = progressLabel("detect-step")
    private val stepPercent = progressLabel("detect-step-percent")
    private val stepBar = ProgressLine("detect-step-bar")
    private val totalText = progressLabel("detect-total")
    private val totalPercent = progressLabel("detect-total-percent")
    private val totalBar = ProgressLine("detect-total-bar")
    private val runNote = JLabel(" ").apply {
        name = "detect-run-note"
        font = UiKit.font(12f)
        foreground = Palette.FG_3
    }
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

    // Step 5: the result, its questions (one for each look of the players), and the answers so far.
    private var resultFile: File? = null
    private var result: DetectResult? = null
    private var questions: List<Pair<Int?, DetectedRally>> = emptyList()
    private val answers = ArrayList<Pair<Int?, Boolean>>()

    /** True while the wizard adds the points of a result, so that a second state event does not add them again. */
    private var adding = false

    private val ticker = Timer(1000) { render() }
    private var unlisten: (() -> Unit)? = null

    /** Opens the wizard (modal) at the step of the state of the runner. */
    fun open() {
        build()
        dialog.setLocationRelativeTo(dialog.owner)
        DialogKit.showModal(dialog)
    }

    /** Builds the packed wizard at the step of the state of the runner, without showing it. */
    internal fun build(): JDialog {
        dialog.name = "detect-wizard"
        val head = Stack(gap = 0).apply {
            add(DialogKit.head(WizardTexts.TITLE, WizardTexts.SUB))
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                border = BorderFactory.createEmptyBorder(6, DialogKit.PAD_X, 10, DialogKit.PAD_X)
                add(steps, BorderLayout.CENTER)
            })
        }
        val body = Stack(pad = Insets(8, DialogKit.PAD_X, 14, DialogKit.PAD_X), gap = 10).apply {
            add(page)
            add(detail)
        }
        dialog.contentPane = DialogKit.content(WIDTH, head, DialogKit.scrollBody(body), foot)
        dialog.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(event: WindowEvent?) {
                unlisten?.invoke()
                ticker.stop()
                releaseVideo()
                runner.saveSettings(settings(quiet = true) ?: saved)
            }
        })
        unlisten = runner.listen { EventQueue.invokeLater(::render) }
        val state = runner.state
        when {
            state is DetectState.Running && state.projectDir == host.projectDir -> show(Step.PROGRESS)
            state is DetectState.Finished && state.projectDir == host.projectDir -> {
                show(Step.NOTICE)
                askPlayers(state.resultFile)
            }
            else -> show(Step.NOTICE)
        }
        return dialog
    }

    /** Goes to [next]: the step row, the page and the buttons of that step. */
    internal fun show(next: Step) {
        if (step == Step.RANGE && next != Step.RANGE) rangeView?.pause()
        step = next
        steps.current = next.ordinal
        say(" ")
        page.removeAll()
        // Step 2 is the trim editor and uses the full width. The other steps are a column in the middle (A138).
        page.add(
            when (next) {
                Step.NOTICE -> Column(noticePage)
                Step.RANGE -> rangePage()
                Step.SETTINGS -> Column(settingsPage)
                Step.PROGRESS -> Column(runPage)
                Step.PLAYERS -> Column(questionPage())
            },
        )
        render()
        setFooter()
        fit()
    }

    /** Packs the window. A step never makes the window lower: the buttons stay where they are. */
    private fun fit() {
        val before = dialog.height
        DialogKit.packToScreen(dialog)
        if (dialog.height < before) dialog.setSize(dialog.width, before)
        dialog.revalidate()
        dialog.repaint()
    }

    private fun setFooter() {
        val left = ArrayList<JComponent>()
        val right = ArrayList<JComponent>()
        fun back(to: Step) = button(WizardTexts.BACK, "detect-back") { show(to) }
        when (step) {
            Step.NOTICE -> {
                left += button(WizardTexts.CANCEL, "detect-cancel") { dialog.dispose() }
                right += button(WizardTexts.NEXT, "detect-next", UiButton.Kind.LIME) { show(Step.RANGE) }
            }
            Step.RANGE -> {
                left += button(WizardTexts.FULL_VIDEO, "detect-full", tip = WizardTexts.FULL_VIDEO_TIP) {
                    rangeChoice = MatchRangeChoice.FullVideo
                    show(Step.SETTINGS)
                }
                right += back(Step.NOTICE)
                right += button(WizardTexts.NEXT, "detect-next", UiButton.Kind.LIME, WizardTexts.RANGE_NEXT_TIP) {
                    rangeView?.let { rangeChoice = MatchRangeChoice.Range(it.range) }
                    show(Step.SETTINGS)
                }.apply { isEnabled = rangeView != null }
            }
            Step.SETTINGS -> {
                val last = host.projectDir?.let(DetectImport::latestResult)
                if (last != null && !runner.isRunning) {
                    left += button(WizardTexts.ADD, "detect-add", tip = WizardTexts.ADD_TIP) { askPlayers(last) }
                }
                right += back(Step.RANGE)
                right += UiButton(WizardTexts.START, Material2MZ.PLAY_ARROW, UiButton.Kind.LIME).apply {
                    name = "detect-start"
                    isEnabled = !runner.isRunning
                    addActionListener { startRun() }
                }
            }
            Step.PROGRESS -> {
                if (runner.state is DetectState.Running && mine(runner.state)) {
                    left += button(WizardTexts.STOP, "detect-stop", UiButton.Kind.DANGER, WizardTexts.STOP_TIP) { runner.stop() }
                } else {
                    right += back(Step.SETTINGS)
                }
                right += button(WizardTexts.CLOSE, "detect-close", tip = WizardTexts.CLOSE_RUN_TIP) { dialog.dispose() }
            }
            Step.PLAYERS -> {
                left += button(WizardTexts.LATER, "detect-later", tip = WizardTexts.LATER_TIP) { dialog.dispose() }
                if (answers.isNotEmpty()) {
                    right += button(WizardTexts.BACK, "detect-back") {
                        answers.removeAt(answers.lastIndex)
                        show(Step.PLAYERS)
                    }
                }
                right += PlayerQuestion.answers(host.players, ::answer)
            }
        }
        foot.removeAll()
        foot.add(DialogKit.footer(left = left, right = right), BorderLayout.CENTER)
        foot.revalidate()
        foot.repaint()
    }

    private fun button(text: String, id: String, kind: UiButton.Kind? = null, tip: String? = null, action: () -> Unit) =
        (if (kind == null) UiButton(text) else UiButton(text, kind = kind)).apply {
            name = id
            toolTipText = tip
            addActionListener { action() }
        }

    // ---- Step 1: the notice.

    private fun noticePage(): JComponent = Stack(pad = Insets(18, 24, 8, 24), gap = 18).apply {
        name = "detect-notice"
        add(JLabel(UiKit.icon(Material2MZ.SPEED, 56, Palette.YELLOW)).apply {
            name = "detect-notice-icon"
            horizontalAlignment = SwingConstants.LEFT
        })
        add(WrapText(WizardTexts.NOTICE_TITLE, UiKit.font(22f, UiKit.Weight.BOLD), Palette.FG_STRONG, 1.3f, NOTICE_WIDTH)
            .apply { name = "detect-notice-title" })
        add(noticeLine(Material2AL.APPS, WizardTexts.NOTICE_APPS, "detect-notice-apps"))
        add(noticeLine(Material2AL.HOURGLASS_TOP, WizardTexts.NOTICE_TIME, "detect-notice-time"))
        add(noticeLine(Material2AL.INFO, WizardTexts.NOTICE_CLOSE, "detect-notice-close", Palette.FG_2, 13.5f))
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

    /** Closes the video of step 2, so that the Points tab has it again. */
    private fun releaseVideo() {
        rangeVideo?.close()
        rangeVideo = null
        rangeView = null
    }

    // ---- Step 3: the settings.

    private fun settingsPage(): JComponent {
        val detect = DialogGroup("What to detect", Material2AL.INSIGHTS).apply {
            wide(scope)
            wide(addFaults)
            wide(shortPoints)
            row("Rallies", threshold)
        }
        val clips = DialogGroup("Clips", Material2AL.ADD).apply {
            row("Seconds before", DialogKit.inputBox(padBefore))
            row("Seconds after", DialogKit.inputBox(padAfter))
            row("Set winners", minWinner)
        }
        scope.onChange { syncScope() }
        syncScope()
        return Stack(gap = 12).apply {
            name = "detect-settings"
            add(detect)
            add(clips)
            add(status)
        }
    }

    /** The winner settings work only with the ball analysis. */
    private fun syncScope() {
        val winners = scope.selected == true
        addFaults.isEnabled = winners
        shortPoints.isEnabled = winners
        minWinner.isEnabled = winners
    }

    private fun seconds(ms: Int): String = DisplayFormats.decimal(ms / 1000.0, 1)

    /** The settings of the controls, or null when a time does not parse (then the wizard shows the error). */
    private fun settings(quiet: Boolean = false): DetectSettings? {
        val before = DisplayFormats.parseDecimal(padBefore.text)
        val after = DisplayFormats.parseDecimal(padAfter.text)
        if (before == null || after == null) {
            if (!quiet) say(WizardTexts.BAD_SECONDS, Palette.RED)
            return null
        }
        return DetectSettings(
            ballPass = scope.selected == true,
            threshold = threshold.selected ?: 0.5,
            shortPoints = shortPoints.isSelected,
            padBeforeMs = (before * 1000).toInt(),
            padAfterMs = (after * 1000).toInt(),
            addWinners = true,
            minWinnerPercent = minWinner.selected ?: 50,
            basicFaults = saved.basicFaults,
            advancedFaults = saved.advancedFaults,
        ).withFaults(advanced, addFaults.isSelected).normalized()
    }

    private fun startRun() {
        val settings = settings() ?: return
        val dir = host.projectDir
        val video = host.video
        if (dir == null || video == null) {
            say(WizardTexts.NEEDS_VIDEO, Palette.RED)
            return
        }
        runner.saveSettings(settings)
        val workName = runCatching { DetectRunner.workName(dir, video) }.getOrElse {
            say(WizardTexts.noVideoFile(it.message), Palette.RED)
            return
        }
        if (runner.isRunning) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return
        }
        // A81: the run detects only in the match range, and the project trim becomes that range.
        val choice = rangeChoice ?: MatchRangeChoice.FullVideo
        val duration = rangeVideo?.durationMs
        releaseVideo()
        if (choice is MatchRangeChoice.Range && duration != null) host.applyMatchRange(choice.range, duration)
        val rangeMs = (choice as? MatchRangeChoice.Range)?.range?.let { it.startMs..it.endMs }
        if (!runner.start(dir, workName, video, settings, host.videoSeconds, rangeMs)) {
            say(WizardTexts.ALREADY_RUNNING, Palette.RED)
            return
        }
        show(Step.PROGRESS)
    }

    // ---- Step 4: the progress.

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
            add(Callout(Material2MZ.SPEED, DetectTexts.RUN_LOAD, WizardTexts.RUN_CLOSE).apply { name = "detect-load-note" })
            add(runNote)
        }
    }

    // ---- Step 5: the players.

    /** Reads the result [file] and asks the player questions of its looks (A115), or adds the points at once. */
    private fun askPlayers(file: File) {
        if (adding) return
        if (host.projectDir == null || settings() == null) return
        val read = runCatching { DetectResult.read(file) }.getOrElse {
            say(WizardTexts.noResultFile(it.message), Palette.RED)
            return
        }
        DetectImport.check(read, host.video)?.let { problem ->
            say(problem, Palette.RED)
            return
        }
        resultFile = file
        result = read
        questions = DetectImport.questionRallies(read, read.rangeMs())
        answers.clear()
        if (questions.isEmpty()) addPoints() else show(Step.PLAYERS)
    }

    private fun questionPage(): JComponent {
        val read = result ?: return JPanel()
        val dir = host.projectDir ?: return JPanel()
        val k = answers.size.coerceAtMost(questions.lastIndex)
        val (look, rally) = questions[k]
        val picture = runner.frameFile(read, dir, rally.view?.pictureIndex() ?: (rally.start.toInt() + 1))
        val part = if (look != null) PlayerQuestion.Part(k + 1, questions.size, read.looks[look].start) else null
        return PlayerQuestion.body(picture, rally, part)
    }

    private fun answer(near: Int) {
        val k = answers.size
        if (k >= questions.size) return
        val (look, rally) = questions[k]
        answers += look to DetectImport.isSwapped(rally, near)
        if (answers.size < questions.size) show(Step.PLAYERS) else addPoints()
    }

    /** Adds the points of the result with the answers, and opens the review window when it added points. */
    private fun addPoints() {
        val file = resultFile ?: return
        val read = result ?: return
        val settings = settings() ?: return
        if (adding) return
        adding = true
        try {
            runner.saveSettings(settings)
            val swapped = answers.firstOrNull()?.second ?: false
            val lookSwaps = DetectImport.lookSwaps(read.looks.size, answers)
            val plan = host.importResult(file, settings, swapped, read.rangeMs(), lookSwaps) ?: return
            runner.reset()
            if (plan.points.isNotEmpty()) {
                // The review of the new points is the last item of the step row: a window of its own.
                dialog.dispose()
                EventQueue.invokeLater { host.openReview() }
            } else {
                show(Step.SETTINGS)
                say(DetectTexts.imported(plan))
            }
        } finally {
            adding = false
        }
    }

    // ---- The state of the runner.

    private fun mine(state: DetectState): Boolean = when (state) {
        is DetectState.Running -> state.projectDir == host.projectDir
        is DetectState.Finished -> state.projectDir == host.projectDir
        is DetectState.Failed -> state.projectDir == host.projectDir
        DetectState.Idle -> true
    }

    /** Shows the state of the run on the steps 3 and 4. At the end of a run of step 4, goes to the player question. */
    private fun render() {
        val state = runner.state
        val running = state is DetectState.Running
        status.text = when {
            state is DetectState.Running && !mine(state) -> WizardTexts.otherProject(state.projectDir.name)
            state is DetectState.Running -> DetectTexts.running(state)
            state is DetectState.Failed && mine(state) && state.message != null -> WizardTexts.failed(state.message)
            state is DetectState.Failed && mine(state) -> WizardTexts.STOPPED
            else -> host.projectDir?.let(DetectImport::latestResult)
                ?.let { file -> runCatching { DetectTexts.result(DetectResult.read(file)) }.getOrNull() }
                ?: WizardTexts.NO_RESULT
        }
        if (state is DetectState.Failed && mine(state) && state.logFile != null) status.toolTipText = state.logFile.absolutePath
        if (state is DetectState.Running && mine(state)) {
            val progress = DetectProgress.of(state)
            runState.isVisible = false
            stepText.text = DetectTexts.step(state, progress)
            stepPercent.text = DetectTexts.percent(progress.stepPart)
            stepBar.part = progress.stepPart
            totalText.text = WizardTexts.TOTAL
            totalPercent.text = "${DetectTexts.percent(progress.totalPart)} · ${DetectTexts.left(progress.leftSeconds)}"
            totalBar.part = progress.totalPart
            runNote.text = WizardTexts.runTime(DetectTexts.duration((System.currentTimeMillis() - state.startedAtMs) / 1000))
        } else if (step == Step.PROGRESS) {
            runState.isVisible = true
            runState.text = status.text
        }
        if (step == Step.PROGRESS && state is DetectState.Finished && mine(state) && !adding) {
            askPlayers(state.resultFile)
            return
        }
        if (step == Step.PROGRESS && !running && foot.componentCount > 0 && dialog.isDisplayable) setFooter()
        if (running) ticker.start() else ticker.stop()
    }

    private fun say(text: String, color: Color = Palette.FG_2) {
        detail.foreground = color
        detail.text = if (color == Palette.RED || text.isBlank()) text else Html.wrappedTooltip(text, BODY_WIDTH * 3 / 4)
    }

    /** A page in a column of [BODY_WIDTH] in the middle of the window. */
    private class Column(private val child: JComponent) : JPanel(null) {
        init {
            isOpaque = false
            add(child)
        }

        override fun getPreferredSize() = Dimension(BODY_WIDTH, child.preferredSize.height)

        override fun doLayout() {
            val w = minOf(BODY_WIDTH, width)
            child.setBounds((width - w) / 2, 0, w, height)
        }
    }

    internal companion object {
        /** The width of the steps other than step 2: the picture of step 5 is 640 px wide. */
        const val BODY_WIDTH = 640

        /** The width of the window: step 2 is the trim editor, the video and the side panel of the Trim sub-tab. */
        const val WIDTH = BeforeDetection.VIDEO_WIDTH + SIDE_PANEL_WIDTH + 2 * DialogKit.PAD_X
        const val NOTICE_WIDTH = BODY_WIDTH - 48
    }
}

/**
 * The step row of the wizard (A136): a numbered circle and a label for each item, joined by a line. The items before
 * [current] are done (a check), the [current] one is filled, and the last item (the review window) has an icon.
 */
internal class StepRow(val labels: List<String>) : JComponent() {
    var current = 0
        set(value) {
            field = value
            repaint()
        }

    override fun getPreferredSize() = Dimension(400, ROW_HEIGHT)

    override fun paintComponent(g: Graphics) {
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
                val review = i == labels.lastIndex
                val done = i < current
                val now = i == current
                g2.stroke = BasicStroke(1.5f)
                when {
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
                    done -> UiKit.icon(Material2AL.CHECK, 14, Palette.LIME)
                    review -> UiKit.icon(Material2MZ.OPEN_IN_NEW, 13, if (now) Palette.ON_LIME else Palette.FG_3)
                    else -> null
                }
                if (mark != null) {
                    mark.paintIcon(this, g2, cx - mark.iconWidth / 2, cy - mark.iconHeight / 2)
                } else {
                    g2.font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
                    g2.color = if (now) Palette.ON_LIME else Palette.FG_3
                    val number = "${i + 1}"
                    val fm = g2.fontMetrics
                    g2.drawString(number, cx - fm.stringWidth(number) / 2, cy + (fm.ascent - fm.descent) / 2)
                }
                g2.font = UiKit.font(11.5f, if (now) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR)
                g2.color = when {
                    now -> Palette.FG_STRONG
                    done -> Palette.FG_2
                    else -> Palette.FG_3
                }
                val fm = g2.fontMetrics
                g2.drawString(labels[i], cx - fm.stringWidth(labels[i]) / 2, cy + RADIUS + 8 + fm.ascent)
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val RADIUS = 12
        /** The circles, the labels under them, and the space for the letters under the line (g, p, y). */
        const val ROW_HEIGHT = 54
    }
}

/** A box with a tinted background, an icon, a main line and a second line: a note that the user must see. */
internal class Callout(icon: Ikon, text: String, second: String? = null) : JPanel(BorderLayout(12, 0)) {
    init {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(12, 14, 12, 14)
        add(JLabel(UiKit.icon(icon, 26, Palette.YELLOW)).apply { verticalAlignment = SwingConstants.TOP }, BorderLayout.WEST)
        add(Stack(gap = 4).apply {
            add(WrapText(text, UiKit.font(14.5f, UiKit.Weight.SEMIBOLD), Palette.YELLOW_TEXT, 1.4f, TEXT_WIDTH).apply {
                name = "detect-load-text"
            })
            if (second != null) add(WrapText(second, UiKit.font(13f), Palette.FG_2, 1.4f, TEXT_WIDTH))
        }, BorderLayout.CENTER)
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
    }
}
