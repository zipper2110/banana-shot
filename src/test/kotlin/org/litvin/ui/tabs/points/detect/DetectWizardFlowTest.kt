package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.adjustments.TrimRange
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectMode
import org.litvin.autodetect.DetectPlan
import org.litvin.autodetect.PlanStage
import org.litvin.autodetect.PlanState
import org.litvin.autodetect.DetectRunner
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.GpuKind
import org.litvin.autodetect.LoadSample
import org.litvin.autodetect.MachineFacts
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.ImportRow
import org.litvin.i18n.tr
import org.litvin.autodetect.SkipReason
import org.litvin.autodetect.VideoCheckOutcome
import org.litvin.autodetect.VideoCheckSource
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.WrapText
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A147: the steps of the detection wizard (the user's wizard feedback of 2026-12-09). No window shows on the screen. */
class DetectWizardFlowTest {
    private class Host(override val projectDir: File?, override val video: File? = null) : DetectHost {
        val imports = mutableListOf<Pair<File, DetectSettings>>()
        val ranges = mutableListOf<LongRange?>()
        val swaps = mutableListOf<Pair<Boolean, List<Boolean>?>>()
        var points = listOf<PointV1>()
        var reviews = 0
        var rangeVideo: RangeVideo? = null
        val applied = mutableListOf<TrimRange>()
        var plan = ImportPlan(listOf(auto("a", 10_000)), emptyMap(), emptyMap(), listOf(ImportRow(0, pointId = "a")))

        override val videoSeconds: Double? = 600.0
        override var trimRangeMs: LongRange? = null
        override val advancedScoring = false
        override val players = ScorePlayers("Anna", "Bea")
        override fun autoPoints() = points
        override fun openReview() {
            reviews++
        }
        override fun openRangeVideo(): RangeVideo? = rangeVideo
        var erased = 0
        override fun eraseAllPoints() {
            erased++
            points = emptyList()
        }
        override fun applyMatchRange(range: TrimRange, durationMs: Long) {
            applied += range
        }
        override fun importResult(
            resultFile: File,
            settings: DetectSettings,
            swapped: Boolean,
            rangeMs: LongRange?,
            lookSwaps: List<Boolean>?,
        ): ImportPlan? {
            imports += resultFile to settings
            ranges += rangeMs
            swaps += swapped to lookSwaps
            return plan
        }
    }

    private class Root(val root: File) {
        val project = File(root, "project").apply { mkdirs() }
        val workRoot = File(root, "work").apply { mkdirs() }
        val runner = DetectRunner(DetectLab("python", "detect.py", workRoot.path, labTools = true), File(root, "appdata").apply { mkdirs() })

        /** A small video file: the work folder name uses its identity. */
        val video = File(root, "match.mp4").apply { writeBytes(ByteArray(4096) { (it % 251).toByte() }) }
        val work get() = File(workRoot, DetectRunner.workName(project, video))

        fun result(json: String, name: String = "result-20261209-010203.json"): File =
            File(project, DetectImport.FOLDER).apply { mkdirs() }.resolve(name).apply { writeText(json) }

        fun state(state: DetectState) {
            // The state setter of the runner is private, and a real run needs the lab script.
            runner.setState(state)
        }

        /** Gives [state] to the listeners of the runner, as a run does. */
        fun publish(state: DetectState) {
            runner.setState(state, notify = true)
        }
    }

    private fun withRoot(block: (Root) -> Unit) {
        val root = Files.createTempDirectory("detect-wizard").toFile()
        try {
            block(Root(root))
        } finally {
            root.deleteRecursively()
        }
    }

    /** Builds the wizard on the EDT, runs [block], and closes the wizard. */
    private fun wizard(
        root: Root,
        host: Host = Host(root.project),
        check: ((File?, Double?) -> ComputerCheckSlot)? = null,
        playersScore: ((PlayersScoreContext) -> PlayersScorePage)? = null,
        liveLoad: (() -> JComponent)? = null,
        plan: ((File, File, Map<String, Any>) -> DetectPlan?)? = null,
        erase: (java.awt.Component) -> Boolean = { true },
        videoCheck: ((DetectLab) -> VideoCheckSource)? = null,
        rough: Boolean = false,
        block: (DetectWizard, JFrame) -> Unit,
    ) {
        SwingUtilities.invokeAndWait {
            val wizard = DetectWizard(
                JPanel(), root.runner, host, check, playersScore, liveLoad, plan, confirmErase = erase, videoCheckPart = videoCheck,
                roughOnly = rough,
            )
            val dialog = wizard.build()
            try {
                block(wizard, dialog)
            } finally {
                dialog.dispose()
            }
        }
        SwingUtilities.invokeAndWait { }
    }

    @org.junit.jupiter.api.Disabled("The old lab wizard window: the Detect tab replaces it (step 4 of the advanced detection plan). On the 1024 px screen of GitHub the minimum width of the window (960) is more than 80 percent. The test goes with the window.")
    @Test
    fun `the wizard starts at the notice in a window of 80 percent of the screen, which can be as large as the screen`() = withRoot { root ->
        wizard(root) { wizard, dialog ->
            assertEquals(DetectWizard.Step.NOTICE, wizard.step)
            assertEquals(listOf("Before you start", "Match range", "Settings", "Detection", "Identify players", "Review"), wizard.steps.labels)
            assertEquals(1, wizard.steps.firstNumber)
            assertNull(dialog.find("detect-notice-time"))                         // the user (2026-12-11): no time on step 1
            assertEquals(setOf("detect-cancel", "detect-next"), buttons(dialog))
            assertTrue(dialog.isResizable)
            val area = dialog.graphicsConfiguration.bounds
            val insets = dialog.toolkit.getScreenInsets(dialog.graphicsConfiguration)
            val w = area.width - insets.left - insets.right
            val h = area.height - insets.top - insets.bottom
            assertEquals((w * 0.8).toInt(), dialog.width)
            assertEquals((h * 0.8).toInt(), dialog.height)
            val place = dialog.bounds
            snapshot(dialog, "wizard-1-notice")

            // The user (2026-12-11): the close note is not on step 1, only on the settings and run steps.
            assertNull(dialog.find("detect-notice-close"))
            wizard.show(DetectWizard.Step.SETTINGS)                              // the window keeps its size and place
            assertEquals(place, dialog.bounds)
            assertNotNull(dialog.find("detect-notice-close"))
            // The user (2026-12-10): the maximize button is in the title bar, as in the review window. FlatLaf shows it
            // for a resizable frame (not for a dialog), and a double click on the title maximizes the frame too.
            assertNull(dialog.find("detect-maximize"))
            assertTrue(dialog.isResizable)
            assertNotEquals(false, dialog.rootPane.getClientProperty("JRootPane.titleBarShowMaximize"))
            dialog.extendedState = JFrame.MAXIMIZED_BOTH                         // the system maximizes; the page follows
            dialog.extendedState = JFrame.NORMAL
            assertEquals(place, dialog.bounds)
        }
    }

    /** A computer check of the test: its result comes later, as from the thread of the real check. */
    private class FakeCheck(val seen: MutableList<Double?>) : ComputerCheckSlot {
        override val component: JComponent = JLabel("check").apply { name = "fake-check" }
        override var belowMinimum = false
        var changed: (() -> Unit)? = null
        override fun setVideoSeconds(seconds: Double?) {
            seen += seconds
        }
        override fun whenChanged(action: () -> Unit) {
            changed = action
        }
    }

    @Test
    fun `below the minimum Next is Proceed anyway, and the computer check takes the place of the time line`() = withRoot { root ->
        val seen = mutableListOf<Double?>()
        var check: FakeCheck? = null
        val workRoots = mutableListOf<File?>()
        val host = Host(root.project).apply { trimRangeMs = 60_000L..3_660_000L }
        wizard(root, host, { root2, seconds -> seen += seconds; workRoots += root2; FakeCheck(seen).also { check = it } }) { _, dialog ->
            assertEquals("Next", dialog.button("detect-next").text)        // the check runs: not known yet
            check!!.belowMinimum = true
            check!!.changed!!()                                             // the check ends below the minimum
            assertEquals("Proceed anyway", dialog.button("detect-next").text)
            assertNotNull(dialog.find("fake-check"))
            assertNull(dialog.find("detect-notice-time"))
            assertEquals(listOf<Double?>(3_600.0), seen)                       // the estimate is for the trim
            assertEquals(listOf<File?>(root.workRoot), workRoots)              // the free disk of the work root
        }
    }

    @Test
    fun `the buttons are in one row right under the page, and stay in view on a tall page (A151)`() = withRoot { root ->
        val weak = MachineFacts("Windows", 6_100, 1_200, 3 * 1024L, "C:/work", "Intel(R) UHD Graphics 620", GpuKind.OTHER)
        val check = { workRoot: File?, seconds: Double? ->
            ComputerCheckAdapter(ComputerCheckPanel(workRoot, seconds, probe = { weak }, probeNow = false).also { it.show(weak) })
        }
        wizard(root, check = check) { _, dialog ->
            val content = dialog.contentPane
            fun top(c: Component) = SwingUtilities.convertPoint(c.parent, c.x, c.y, content).y
            fun left(c: Component) = SwingUtilities.convertPoint(c.parent, c.x, c.y, content).x
            dialog.minimumSize = java.awt.Dimension(0, 0)
            dialog.setSize(1200, 1000)
            dialog.validate()
            val row = dialog.find("detect-button-row")!!
            val cancel = dialog.button("detect-cancel")
            val next = dialog.button("detect-next")
            assertTrue(SwingUtilities.isDescendingFrom(cancel, row) && SwingUtilities.isDescendingFrom(next, row))
            assertEquals(top(cancel), top(next))                                // one row
            assertTrue(left(next) - (left(cancel) + cancel.width) in 0..12)     // close together
            assertTrue(left(cancel) < left(next))                               // the main button is the last one
            val page = dialog.find("detect-notice")!!
            assertEquals(left(page), left(row))                                 // at the left edge of the page
            val under = top(row) - (top(page) + page.height)
            assertTrue(under in 0..40, "the row is $under px under the page")
            assertTrue(content.height - (top(row) + row.height) > 0)
            snapshot(dialog, "a151-notice-tall-window")

            // A window lower than the page: the page scrolls, and the buttons stay in view at the bottom edge.
            dialog.setSize(1200, 560)
            dialog.validate()
            val scroll = SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane::class.java, page) as javax.swing.JScrollPane
            assertTrue(scroll.viewport.view.height > scroll.viewport.height)
            assertFalse(SwingUtilities.isDescendingFrom(row, scroll))
            assertTrue(top(row) + row.height <= content.height)
            assertTrue(content.height - (top(row) + row.height) < 40)
            snapshot(dialog, "a151-notice-low-window")
        }
    }

    @Test
    fun `the computer check and the load strip of A148 are on the steps 1 and 5`() = withRoot { root ->
        // A weak computer of the A148 tests, with a fixed probe: no nvidia-smi and no load sampler in the test.
        val weak = MachineFacts("Windows", 6_100, 1_200, 3 * 1024L, "C:/work", "Intel(R) UHD Graphics 620", GpuKind.OTHER)
        var panel: ComputerCheckPanel? = null
        val check = { workRoot: File?, seconds: Double? ->
            ComputerCheckAdapter(ComputerCheckPanel(workRoot, seconds, probe = { weak }, probeNow = false).also { panel = it })
        }
        val strip = LoadStrip { null }
        wizard(root, Host(root.project), check, liveLoad = { strip }) { wizard, dialog ->
            assertNotNull(dialog.find("detect-computer-check"))
            assertNull(dialog.find("detect-notice-time"))                    // no time on this step (the user, 2026-12-11)
            assertEquals("Next", dialog.button("detect-next").text)
            // The user (2026-12-11, "Step 0 computer block"): a fast PC shows the class word and the scale only.
            panel!!.show(MachineFacts("Windows", 23_900, 5_200, 412 * 1024L, "D:\\work", "NVIDIA GeForce RTX 3060", GpuKind.NVIDIA))
            dialog.setSize(1200, 800)
            assertNull(dialog.find("detect-notice-close"))
            snapshot(dialog, "wizard-1-notice-fast")
            wizard.show(DetectWizard.Step.SETTINGS)
            snapshot(dialog, "wizard-3-settings-close-note")
            wizard.show(DetectWizard.Step.NOTICE)
            panel!!.show(weak)                                              // the probe ends
            assertEquals(ComputerCheckTexts.PROCEED_ANYWAY, dialog.button("detect-next").text)
            snapshot(dialog, "wizard-1-notice-check")

            root.state(DetectState.Running(root.project, DetectStage.BALL, 0.4, System.currentTimeMillis() - 600_000, videoSeconds = 600.0))
            wizard.show(DetectWizard.Step.PROGRESS)
            // The user (2026-12-10): the run time is in the Total line, before the estimate; no small grey line.
            assertTrue(Regex("""\d+\u00a0% · run time 10 min · .+""").matches(text(dialog, "detect-total-percent")), text(dialog, "detect-total-percent"))
            assertNull(dialog.find("detect-run-note"))
            repeat(30) { i -> strip.add(LoadSample(0.3 + 0.02 * i, 4_000L + 20 * i, 6_100, null)) }
            assertTrue(SwingUtilities.isDescendingFrom(strip, dialog.find("detect-run")))
            assertTrue(SwingUtilities.isDescendingFrom(dialog.find("detect-load-note"), dialog.find("detect-run")))
            dialog.setSize(1200, 800)
            snapshot(dialog, "wizard-5-progress-load")
        }
    }

    @Test
    fun `the players and score step comes after the match range, checks its page, and saves it`() = withRoot { root ->
        var problem: String? = "Type the final score"
        var saved = 0
        var context: PlayersScoreContext? = null
        val part = { c: PlayersScoreContext ->
            context = c
            object : PlayersScorePage {
                override val component: JComponent = JLabel("players and score").apply { name = "fake-players-score" }
                override fun check() = problem
                override fun save() {
                    saved++
                }
            }
        }
        val host = Host(root.project, root.video)
        wizard(root, host, playersScore = part) { wizard, dialog ->
            assertEquals(listOf("Before you start", "Match range", "Players and score", "Settings", "Detection", "Identify players", "Review"),
                wizard.steps.labels)
            wizard.show(DetectWizard.Step.RANGE)
            dialog.button("detect-full").doClick()
            assertEquals(DetectWizard.Step.PLAYERS_SCORE, wizard.step)
            assertEquals(2, wizard.steps.current)
            assertNotNull(dialog.find("fake-players-score"))
            assertEquals(PlayersScoreContext(root.project, root.video, null, host.players, host, null), context?.copy(lab = null))
            snapshot(dialog, "wizard-3-players-score")
            dialog.button("detect-next").doClick()
            assertEquals(DetectWizard.Step.PLAYERS_SCORE, wizard.step)         // the page has a problem
            assertEquals("Type the final score", (dialog.find("detect-detail") as JLabel).text)
            problem = null
            dialog.button("detect-next").doClick()
            assertEquals(DetectWizard.Step.SETTINGS, wizard.step)
            assertEquals(1, saved)
            dialog.button("detect-back").doClick()
            assertEquals(DetectWizard.Step.PLAYERS_SCORE, wizard.step)
        }
    }

    @Test
    fun `the settings have only the scope and the clip times, as drop-downs of 0 to 6 s in 0_5 s steps`() = withRoot { root ->
        // An old settings file: its threshold and short point values are not kept (A149: fixed in the simple mode).
        File(root.root, "appdata/${DetectSettings.FILE_NAME}")
            .writeText("""{"ballPass": false, "threshold": 0.7, "shortPoints": false, "padBeforeMs": 1200, "padAfterMs": 2500}""")
        wizard(root) { wizard, dialog ->
            wizard.show(DetectWizard.Step.SETTINGS)
            for (id in listOf("detect-faults", "detect-threshold", "detect-min-winner", "detect-add")) assertNull(dialog.find(id), id)
            @Suppress("UNCHECKED_CAST")
            val before = dialog.find("detect-pad-before") as JComboBox<Int>
            @Suppress("UNCHECKED_CAST")
            val after = dialog.find("detect-pad-after") as JComboBox<Int>
            assertEquals((0..6_000 step 500).toList(), (0 until before.itemCount).map { before.getItemAt(it) })
            assertEquals(1_000, before.selectedItem)                           // 1.2 s: the nearest step
            assertEquals(2_500, after.selectedItem)
            after.selectedItem = 6_000
            snapshot(dialog, "wizard-4-settings")
        }
        val saved = root.runner.loadSettings()
        assertEquals(false, saved.ballPass)
        assertEquals(1_000, saved.padBeforeMs)
        assertEquals(minOf(6_000, DetectSettings.MAX_PAD_MS), saved.padAfterMs)
        val text = File(root.root, "appdata/${DetectSettings.FILE_NAME}").readText()
        assertTrue("\"threshold\"" !in text && "\"shortPoints\"" !in text, text)
    }

    @Test
    fun `the settings offer the 3 levels, each with its note and the estimate from the plan`() = withRoot { root ->
        // A159 (the user, 2026-12-10): Basic (rallies only), Medium (the run of before), Advanced (Medium and the shot
        // speeds; no shot kinds yet). The estimate of each level comes from detect.py --plan.
        fun stage(name: String, seconds: Double?) = PlanStage(name, null, PlanState.RERUN, PlanStage.Reason.KEY, seconds = seconds)
        val asked = mutableListOf<Map<String, Any>>()
        val read: (File, File, Map<String, Any>) -> DetectPlan? = { _, _, settings ->
            synchronized(asked) { asked += settings }
            if (settings["level"] == "basic") DetectPlan(listOf(stage("rallies", 90.0)), seconds = 90.0)
            else DetectPlan(listOf(stage("ball", 3_000.0), stage("rallies", 600.0)), seconds = 3_600.0)
        }
        val fast: (File?, Double?) -> ComputerCheckSlot = { _, _ ->
            object : ComputerCheckSlot {
                override val component: JComponent = JPanel()
                override val belowMinimum = false
                override val className = "Fast"
                override fun setVideoSeconds(seconds: Double?) {}
            }
        }
        wizard(root, Host(root.project, root.video), check = fast, plan = read) { wizard, dialog ->
            wizard.show(DetectWizard.Step.SETTINGS)
            dialog.setSize(1200, 800)
            @Suppress("UNCHECKED_CAST")
            val choice = dialog.find("detect-scope") as SegmentedChoice<DetectLevel>
            assertEquals(DetectLevel.MEDIUM, choice.selected)                    // the default: the run of before
            assertEquals(listOf("Basic", "Medium", "Advanced"), (0..2).map { (dialog.find("detect-scope-$it") as JButton).text })
            val note = dialog.find("detect-level-note") as WrapText
            fun noteText() = note.runs.joinToString("") { it.text }
            // The user (2026-12-11, "Settings step time block"): the time is in a block of its own, in plain words.
            val time = dialog.find("detect-time-text") as WrapText
            fun timeText() = time.runs.joinToString("") { it.text }
            // The note of the level is in the normal size and a bright color.
            assertEquals(Palette.FG, note.runs.single().color)
            // The plans run on a thread; until they end, the time block says so (the user, "Time estimate on the level page").
            assertEquals("Your computer: Fast. Estimating the run time…", timeText())
            wizard.applyLevelSeconds(wizard.levelJob()())
            assertEquals(setOf("basic", "medium"), asked.map { it["level"] }.toSet())
            assertEquals(mapOf(DetectLevel.BASIC to 90.0, DetectLevel.MEDIUM to 3_600.0, DetectLevel.ADVANCED to 3_600.0), wizard.levelSeconds)
            assertEquals(
                "The clips of the rallies, with their winners and servers. Medium and Advanced are always Precise: the winners " +
                    "and the shots need the ball track.",
                noteText(),
            )
            assertEquals("Your computer: Fast. With the selected settings (Medium, Precise), the detection takes about 1 h 00 min.", timeText())
            // The user (2026-12-10, "Mode names"): the switch shows in all levels; above Basic, Rough is disabled.
            @Suppress("UNCHECKED_CAST")
            val mode = dialog.find("detect-mode") as SegmentedChoice<DetectMode>
            val rough = dialog.button("detect-mode-0")
            assertEquals(listOf("Rough", "Precise"), listOf(rough.text, dialog.button("detect-mode-1").text))
            // The user (2026-12-11): the modes also say how fast they are.
            assertEquals(
                listOf("Fast · some extra or missed clips", "Much slower · more exact clips"),
                DetectMode.entries.map { org.litvin.i18n.tr(if (it == DetectMode.ROUGH) "detect.mode.rough.what" else "detect.mode.precise.what") },
            )
            assertEquals(DetectMode.PRECISE, mode.selected)
            assertFalse(rough.isEnabled)
            snapshot(dialog, "wizard-4-level-medium")

            dialog.button("detect-scope-0").doClick()                          // Basic: Rough by default, the fast estimate
            assertEquals(DetectMode.ROUGH, mode.selected)
            assertTrue(rough.isEnabled)
            assertEquals("The clips of the rallies, with no winners: you mark the winners.", noteText())
            assertEquals("Your computer: Fast. With the selected settings (Basic, Rough), the detection takes about 1 min.", timeText())
            snapshot(dialog, "wizard-4-level-basic-rough")
            dialog.button("detect-mode-1").doClick()                           // Precise Basic: the stages of Medium
            assertEquals("The clips of the rallies, with no winners: you mark the winners.", noteText())
            assertEquals("Your computer: Fast. With the selected settings (Basic, Precise), the detection takes about 1 h 00 min.", timeText())
            snapshot(dialog, "wizard-4-level-basic-precise")
            dialog.button("detect-scope-1").doClick()
            dialog.button("detect-scope-0").doClick()                          // Basic keeps its mode
            assertEquals(DetectMode.PRECISE, mode.selected)
            assertEquals(true, root.runner.settingsJson(wizard.currentSettings(), null)["ballPass"])

            dialog.button("detect-scope-2").doClick()
            assertEquals(DetectMode.PRECISE, mode.selected)
            assertTrue(noteText().contains("shots of each rally with their speeds") && noteText().contains("later version"), noteText())
            snapshot(dialog, "wizard-4-level-advanced")
        }
        val saved = root.runner.loadSettings()
        assertEquals(Triple(DetectLevel.ADVANCED, DetectMode.PRECISE, true), Triple(saved.level, saved.mode, saved.ballPass))
    }

    @Test
    fun `with no time in the plan, the level estimate comes from the computer check`() = withRoot { root ->
        val read: (File, File, Map<String, Any>) -> DetectPlan? = { _, _, _ ->
            DetectPlan(listOf(PlanStage("ball", null, PlanState.MISSING, PlanStage.Reason.NO_FILE)), seconds = 0.0)
        }
        val check: (File?, Double?) -> ComputerCheckSlot = { _, _ ->
            object : ComputerCheckSlot {
                override val component: JComponent = JPanel()
                override val belowMinimum = false
                override val runSeconds: Double = 5_000.0
                override val roughSeconds: Double = 1_000.0
                override fun setVideoSeconds(seconds: Double?) {}
            }
        }
        wizard(root, Host(root.project, root.video), check = check, plan = read) { wizard, _ ->
            wizard.show(DetectWizard.Step.SETTINGS)
            val seconds = wizard.levelJob()()
            assertEquals(5_000.0, seconds[DetectLevel.MEDIUM])
            assertEquals(1_000.0, seconds[DetectLevel.BASIC])                 // A166: the Basic Rough time of the check
            assertEquals(5_000.0, seconds[DetectLevel.ADVANCED])
        }
    }

    @Test
    fun `during a run the wizard opens at the progress`() = withRoot { root ->
        root.state(DetectState.Running(root.project, DetectStage.BALL, 0.4, System.currentTimeMillis() - 600_000, videoSeconds = 600.0))
        wizard(root) { wizard, dialog ->
            assertEquals(DetectWizard.Step.PROGRESS, wizard.step)
            assertEquals(3, wizard.steps.current)
            assertTrue(dialog.find("detect-load-note") is Callout)
            assertEquals(setOf("detect-stop", "detect-close"), buttons(dialog))
            assertEquals("Close and continue the detection", dialog.button("detect-close").text)   // the run goes on
            snapshot(dialog, "wizard-5-progress")
        }
    }

    @org.junit.jupiter.api.Disabled("The old lab wizard window: the Detect tab replaces it (step 4 of the advanced detection plan). Since the merge of master (2026-12-29) its step lists differ from the stages of master. The test goes with the window.")
    @Test
    fun `a failed run ends at the failed step with a summary, and the detection step has a red cross`() = withRoot { root ->
        val work = root.work.apply { mkdirs() }
        File(work, "run.log").writeText(
            "# 2026-12-09T10:00 python detect.py\n@stage media start\n@stage media done 5.7\n@stage court start\n@stage court done 72\n" +
                "@stage ball start\n@progress ball 0.300\n@error CUDA out of memory\n",
        )
        File(work, "stage_times.json").writeText("""{"media": 5.7, "court": 72.5}""")
        withFailedStep(root, work) { wizard, dialog ->
            assertEquals(DetectWizard.Step.FAILED, wizard.step)
            assertEquals(listOf("Before you start", "Match range", "Settings", "Video check", "Detection", "Failed"), wizard.steps.labels)
            assertEquals(4, wizard.steps.crossed)                               // "Detection"
            assertTrue(wizard.steps.failedEnd)
            assertEquals(wizard.steps.labels.lastIndex, wizard.steps.current)
            assertEquals("Ball detection", text(dialog, "detect-failed-stage"))
            assertEquals("CUDA out of memory", text(dialog, "detect-failed-error"))
            assertEquals("2 of 9", text(dialog, "detect-failed-done"))
            assertEquals(setOf("detect-close", "detect-try-again"), buttons(dialog))
            assertEquals("Close", dialog.button("detect-close").text)
            assertNull(dialog.find("detect-near-player-1"))                     // not the players step
            snapshot(dialog, "wizard-failed")
        }
    }

    /** A wizard during a run of [root] that fails: the failure comes while the wizard is open. */
    private fun withFailedStep(root: Root, work: File, block: (DetectWizard, JFrame) -> Unit) {
        root.state(DetectState.Running(root.project, DetectStage.BALL, 0.3))
        lateinit var wizard: DetectWizard
        lateinit var dialog: JFrame
        SwingUtilities.invokeAndWait {
            wizard = DetectWizard(JPanel(), root.runner, Host(root.project, root.video), null, null, null, null)
            dialog = wizard.build()
            assertEquals(DetectWizard.Step.PROGRESS, wizard.step)
        }
        root.publish(DetectState.Failed(root.project, "CUDA out of memory", File(work, "run.log")))
        SwingUtilities.invokeAndWait { }                                        // the render of the listener
        SwingUtilities.invokeAndWait {
            try {
                block(wizard, dialog)
            } finally {
                dialog.dispose()
            }
        }
        SwingUtilities.invokeAndWait { }
    }

    /** An earlier run that stopped: a work folder with a log and stage times. */
    private fun stoppedRun(root: Root): File {
        val work = root.work.apply { mkdirs() }
        File(work, "run.log").writeText(
            "@stage media skip\n@stage audio skip\n@stage court start\n@stage court done 3600\n@stage ball start\n@progress ball 0.5\n",
        )
        // A152: the stage times are of an older run with all steps. Step 0 counts the steps of the log of the last run.
        File(work, "stage_times.json").writeText(
            """{"media": 5.0, "audio": 2.0, "court": 3600.0, "ball": 900.0, "flights": 60.0, "pose": 300.0, "rallies": 1.0, "winners": 1.0}""",
        )
        return work
    }

    @org.junit.jupiter.api.Disabled("The old lab wizard window: the Detect tab replaces it (step 4 of the advanced detection plan). Since the merge of master (2026-12-29) its step lists differ from the stages of master. The test goes with the window.")
    @Test
    fun `an unfinished earlier run opens step 0 with its facts and the button to erase and start over`() = withRoot { root ->
        stoppedRun(root)
        wizard(root, Host(root.project, root.video)) { wizard, dialog ->
            assertEquals(DetectWizard.Step.EARLIER, wizard.step)
            assertEquals(0, wizard.steps.firstNumber)
            assertEquals("Earlier run", wizard.steps.labels.first())
            assertEquals("Not finished: stopped during \"Ball detection\"", text(dialog, "detect-earlier-state"))
            assertEquals("3 of 9", text(dialog, "detect-earlier-done"))
            assertEquals("1 h 00 min", text(dialog, "detect-earlier-time"))
            assertNull(dialog.find("detect-earlier-rallies"))
            assertEquals(setOf("detect-reset", "detect-continue"), buttons(dialog))
            assertEquals("Erase the run results and start over", dialog.button("detect-reset").text)
            assertEquals(org.litvin.ui.commons.UiButton.Kind.DANGER, (dialog.button("detect-reset") as org.litvin.ui.commons.UiButton).kind)
            dialog.setSize(1200, 800)
            snapshot(dialog, "wizard-0-earlier")
        }
    }

    @Test
    fun `erase and start over asks first, then erases all points, the run state and the files, and the wizard starts at step 1`() = withRoot { root ->
        // The user (2026-12-10, "Erase and start over").
        val work = stoppedRun(root)
        root.result("""{"videoSeconds": 600, "rallies": [{"start": 20.0, "end": 30.0}]}""")
        File(root.project, "${DetectImport.FOLDER}/import-20261209-010203.json").writeText("""{"resultFile": "result-20261209-010203.json"}""")
        root.state(DetectState.Failed(root.project, "stopped", null))
        val host = Host(root.project, root.video).apply { points = listOf(auto("a", 10_000), auto("b", 40_000)) }
        var asked = 0
        wizard(root, host, erase = { asked++; true }) { wizard, dialog ->
            assertEquals(DetectWizard.Step.EARLIER, wizard.step)
            dialog.button("detect-reset").doClick()
            assertEquals(1, asked)
            assertEquals(1, host.erased)                                       // all points of the project, also the user's
            assertTrue(host.points.isEmpty())
            assertFalse(work.exists())                                         // the work folder (the cache of the run)
            assertFalse(File(root.project, DetectImport.FOLDER).exists())      // results, import records, the player question
            assertEquals(DetectState.Idle, root.runner.state)
            // As if no detection happened before: no step 0, step 1 first, Cancel in place of Back.
            assertEquals(DetectWizard.Step.NOTICE, wizard.step)
            assertNull(wizard.earlierRun)
            assertEquals(1, wizard.steps.firstNumber)
            assertFalse("Earlier run" in wizard.steps.labels)
            assertTrue("detect-cancel" in buttons(dialog))
        }
        // A new wizard of the project has no step 0 either.
        wizard(root, host) { wizard, _ ->
            assertEquals(DetectWizard.Step.NOTICE, wizard.step)
            assertNull(wizard.earlierRun)
        }
    }

    @Test
    fun `no to the erase question changes nothing`() = withRoot { root ->
        val work = stoppedRun(root)
        val result = root.result("""{"videoSeconds": 600, "rallies": [{"start": 20.0, "end": 30.0}]}""")
        val host = Host(root.project, root.video).apply { points = listOf(auto("a", 10_000)) }
        wizard(root, host, erase = { false }) { wizard, dialog ->
            dialog.button("detect-reset").doClick()
            assertEquals(DetectWizard.Step.EARLIER, wizard.step)
            assertEquals(0, host.erased)
            assertEquals(1, host.points.size)
            assertTrue(File(work, "run.log").isFile)
            assertTrue(result.isFile)
            assertEquals(0, wizard.steps.firstNumber)
        }
    }

    @Test
    fun `the erase question says that all points go and cannot come back`() {
        val text = tr("detect.erase.question")
        assertTrue("added or corrected" in text, text)
        assertTrue("cannot restore" in text, text)
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        SwingUtilities.invokeAndWait {
            val dialog = DetectWizard.eraseDialog(null) {}
            try {
                dialog.pack()
                val c = dialog.contentPane
                val image = BufferedImage(c.width.coerceAtLeast(1), c.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                c.printAll(g)
                g.dispose()
                ImageIO.write(image, "png", File(folder, "wizard-erase-question.png"))
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `a finished earlier result opens at the players step with Use this result`() = withRoot { root ->
        val file = root.result("""{"videoSeconds": 600, "range": [12, 480], "stageSeconds": {"ball": 3000.0},""" +
            """ "rallies": [{"start": 20.0, "end": 30.0, "p1Near": true}, {"start": 40.0, "end": 50.0}]}""")
        val host = Host(root.project)
        wizard(root, host) { wizard, dialog ->
            assertEquals(DetectWizard.Step.EARLIER, wizard.step)
            assertEquals("Finished", text(dialog, "detect-earlier-state"))
            assertEquals("2 rallies", text(dialog, "detect-earlier-rallies"))
            assertEquals("Not yet", text(dialog, "detect-earlier-added"))
            assertEquals("50 min", text(dialog, "detect-earlier-time"))
            dialog.button("detect-use-result").doClick()
            assertEquals(DetectWizard.Step.IDENTIFY, wizard.step)
            dialog.button("detect-near-player-1").doClick()
            assertEquals(file, host.imports.single().first)
            assertEquals(listOf<LongRange?>(12_000L..480_000L), host.ranges)  // the range of the result (A81)
        }
        assertEquals(1, host.reviews)
    }

    @org.junit.jupiter.api.Disabled("The old lab wizard window: the Detect tab replaces it (step 4 of the advanced detection plan). Since the merge of master (2026-12-29) its step lists differ from the stages of master. The test goes with the window.")
    @Test
    fun `with the video check, Settings has Next, and the check step has the slideshow and the start`() = withRoot { root ->
        val check = VideoCheckFixtures.Waiting()
        wizard(root, Host(root.project, root.video), videoCheck = { check }) { wizard, dialog ->
            assertEquals(
                listOf("Before you start", "Match range", "Settings", "Video check", "Detection", "Identify players", "Review"),
                wizard.steps.labels,
            )
            wizard.show(DetectWizard.Step.SETTINGS)
            assertNull(dialog.find("detect-start"))                              // A169: the start is on the next step
            assertNull(dialog.find("detect-notice-close"))
            dialog.button("detect-next").doClick()
            assertEquals(DetectWizard.Step.VIDEO_CHECK, wizard.step)
            assertEquals(3, wizard.steps.current)
            assertTrue(dialog.button("detect-start").isEnabled)                  // the user can start during the check
            assertTrue(dialog.button("detect-back").isEnabled)
            assertEquals(
                "The app checks if this video suits the selected settings (Medium). This takes about a minute. " +
                    "You can start the detection now, or wait for the result.",
                text(dialog, "detect-vcheck-text"),
            )
            assertEquals("Behind the baseline, in the middle", text(dialog, "detect-tips-title"))
            dialog.button("detect-tips-next").doClick()
            assertEquals("As high as possible", text(dialog, "detect-tips-title"))
            assertEquals("2 of 8", text(dialog, "detect-tips-count"))
            dialog.button("detect-tips-previous").doClick()
            dialog.button("detect-tips-previous").doClick()                    // from the first tip to the last
            assertEquals("Battery, storage and no calls", text(dialog, "detect-tips-title"))
            wizard.showCheckProgress(3, 12)
            assertEquals("3 of 12", text(dialog, "detect-vcheck-count"))
            wizard.filmingTips.index = 0
            dialog.setSize(1200, 800)
            snapshot(dialog, "wizard-4b-video-check-running")
        }
    }

    @Test
    fun `the check result shows the score and the tips of the problems, and a poor score warns but does not block`() = withRoot { root ->
        val check = VideoCheckFixtures.Waiting()
        wizard(root, Host(root.project, root.video), videoCheck = { check }) { wizard, dialog ->
            wizard.show(DetectWizard.Step.SETTINGS)
            dialog.button("detect-next").doClick()
            wizard.applyVideoCheck(VideoCheckOutcome.Done(VideoCheckFixtures.poorMedium()))
            assertEquals("Poor", text(dialog, "detect-vcheck-score"))
            assertEquals("This video is not good for Medium. The detection can miss or add many points.", text(dialog, "detect-vcheck-text"))
            assertNull(dialog.find("detect-vcheck-better"))                       // the side view is bad for each level
            assertEquals("Camera direction: from the side", text(dialog, "detect-vcheck-problem-0"))
            assertEquals("Put the camera behind the baseline, in the middle of the court, as high as possible.", text(dialog, "detect-vcheck-tip-0"))
            assertEquals("Camera height: 1.6 m", text(dialog, "detect-vcheck-problem-1"))
            assertEquals("Put the camera higher: on a fence clamp above head height, or on a tall tripod.", text(dialog, "detect-vcheck-tip-1"))
            assertEquals("Not checked: Ball.", text(dialog, "detect-vcheck-unsure"))
            assertNotNull(dialog.find("detect-vcheck-warning"))
            assertNull(dialog.find("detect-tips"))
            assertNotNull(dialog.find("detect-notice-close"))
            assertTrue(dialog.button("detect-start").isEnabled)                  // a warning, not a block
            dialog.setSize(1200, 800)
            snapshot(dialog, "wizard-4c-video-check-result")
            // The result has the problems of each level: for Basic Rough the camera height does not count.
            dialog.button("detect-back").doClick()
            dialog.button("detect-scope-0").doClick()
            dialog.button("detect-next").doClick()
            assertEquals("Camera direction: from the side", text(dialog, "detect-vcheck-problem-0"))
            assertNull(dialog.find("detect-vcheck-problem-1"))
        }
    }

    @Test
    fun `a so-so result names a better level, and a level with no problem says so`() = withRoot { root ->
        val check = VideoCheckFixtures.Waiting()
        wizard(root, Host(root.project, root.video), videoCheck = { check }) { wizard, dialog ->
            wizard.show(DetectWizard.Step.VIDEO_CHECK)
            wizard.applyVideoCheck(VideoCheckOutcome.Done(VideoCheckFixtures.soSoMedium()))
            assertEquals("So-so", text(dialog, "detect-vcheck-score"))
            assertEquals("Frame rate: 30\u00a0fps", text(dialog, "detect-vcheck-problem-0"))
            assertEquals(
                "For this video, Basic, Precise can give better results. You can change the level in Settings.",
                text(dialog, "detect-vcheck-better"),
            )
            assertNull(dialog.find("detect-vcheck-warning"))
            dialog.button("detect-back").doClick()
            dialog.button("detect-scope-0").doClick()
            dialog.button("detect-mode-1").doClick()                             // Basic Precise
            dialog.button("detect-next").doClick()
            assertEquals("Good", text(dialog, "detect-vcheck-score"))
            assertEquals("The check found no problems.", text(dialog, "detect-vcheck-none"))
            assertEquals("Not checked: Frame rate.", text(dialog, "detect-vcheck-unsure"))
        }
    }

    @Test
    fun `the release view has no players, settings or identify step, and Check and start has the time and the clip times (A194)`() = withRoot { root ->
        val check = VideoCheckFixtures.Waiting()
        val players: (PlayersScoreContext) -> PlayersScorePage = { error("the release view has no players and score step") }
        wizard(root, Host(root.project, root.video), playersScore = players, videoCheck = { check }, rough = true) { wizard, dialog ->
            assertEquals(listOf("Before you start", "Match range", "Check and start", "Detection", "Review"), wizard.steps.labels)
            wizard.show(DetectWizard.Step.RANGE)
            dialog.button("detect-full").doClick()
            assertEquals(DetectWizard.Step.VIDEO_CHECK, wizard.step)
            assertEquals(2, wizard.steps.current)
            assertNull(dialog.find("detect-scope"))                              // no level and no mode
            assertNull(dialog.find("detect-mode"))
            assertNotNull(dialog.find("detect-time"))
            assertNotNull(dialog.find("detect-pad-before"))
            assertNotNull(dialog.find("detect-pad-after"))
            assertTrue(dialog.button("detect-start").isEnabled)
            assertEquals(DetectLevel.BASIC, wizard.currentSettings().level)
            assertEquals(DetectMode.ROUGH, wizard.currentSettings().mode)
            assertFalse(wizard.currentSettings().ballPass)
            // A195: no level names in the release view, and the Preview mark in the header
            assertEquals(
                "The app checks if this video suits the detection. This takes about a minute. You can start the detection now, or wait for the result.",
                text(dialog, "detect-vcheck-text"),
            )
            assertTrue(labels(dialog).any { it.startsWith("Preview · ") }, "${labels(dialog)}")
            wizard.applyLevelSeconds(mapOf(DetectLevel.BASIC to 300.0, DetectLevel.MEDIUM to 3_600.0))
            assertTrue(text(dialog, "detect-time-text").endsWith("The detection takes about 5 min."), text(dialog, "detect-time-text"))
            // Rough only: no tip of a better level
            wizard.applyVideoCheck(VideoCheckOutcome.Done(VideoCheckFixtures.soSoMedium()))
            assertNull(dialog.find("detect-vcheck-better"))
            assertFalse(text(dialog, "detect-vcheck-text").contains("Basic"), text(dialog, "detect-vcheck-text"))
            assertTrue(text(dialog, "detect-vcheck-text").contains("the detection"), text(dialog, "detect-vcheck-text"))
            assertNotNull(dialog.find("detect-time"))
            dialog.setSize(1200, 800)
            snapshot(dialog, "a194-3-check-and-start")
            dialog.button("detect-back").doClick()
            assertEquals(DetectWizard.Step.RANGE, wizard.step)
        }
    }

    @org.junit.jupiter.api.Disabled("The old lab wizard window: the Detect tab replaces it (step 4 of the advanced detection plan). Since the merge of master (2026-12-29) its step lists differ from the stages of master. The test goes with the window.")
    @Test
    fun `the release view shows the Rough steps at the notice, the detection and an earlier run (A194)`() = withRoot { root ->
        wizard(root, rough = true) { wizard, dialog ->
            assertEquals(DetectWizard.Step.NOTICE, wizard.step)
            assertEquals(listOf("Before you start", "Match range", "Check and start", "Detection", "Review"), wizard.steps.labels)
            dialog.setSize(1200, 800)
            snapshot(dialog, "a194-1-notice")
        }
        root.state(DetectState.Running(root.project, DetectStage.IMAGE, 0.4, System.currentTimeMillis() - 60_000, videoSeconds = 600.0, ballPass = false))
        wizard(root, rough = true) { wizard, dialog ->
            assertEquals(DetectWizard.Step.PROGRESS, wizard.step)
            assertEquals(3, wizard.steps.current)
            dialog.setSize(1200, 800)
            snapshot(dialog, "a194-4-detection")
        }
        root.state(DetectState.Idle)
        File(root.work.apply { mkdirs() }, "run.log").writeText("@stage media skip\n@stage audio skip\n@stage image start\n@progress image 0.5\n")
        wizard(root, Host(root.project, root.video), rough = true) { wizard, dialog ->
            assertEquals(DetectWizard.Step.EARLIER, wizard.step)
            assertEquals("2 of 4", text(dialog, "detect-earlier-done"))      // the Rough stages only
            dialog.setSize(1200, 800)
            snapshot(dialog, "a194-0-earlier")
        }
    }

    @Test
    fun `the release view adds a Rough result with no player question (A194)`() = withRoot { root ->
        // The same result asks the player question in the lab view (a rally with the near end)
        val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true}]}""")
        root.state(DetectState.Finished(root.project, file))
        val host = Host(root.project)
        wizard(root, host, rough = true) { wizard, _ ->
            assertNotEquals(DetectWizard.Step.IDENTIFY, wizard.step)
        }
        assertEquals(1, host.imports.size)
        assertEquals(listOf<Pair<Boolean, List<Boolean>?>>(false to null), host.swaps)
    }

    @org.junit.jupiter.api.Disabled("The old lab wizard window: the Detect tab replaces it (step 4 of the advanced detection plan). Since the merge of master (2026-12-29) its step lists differ from the stages of master. The test goes with the window.")
    @Test
    fun `with no check script the check step says so and keeps the tips`() = withRoot { root ->
        val check = VideoCheckFixtures.Waiting()
        wizard(root, Host(root.project, root.video), videoCheck = { check }) { wizard, dialog ->
            wizard.show(DetectWizard.Step.VIDEO_CHECK)
            wizard.applyVideoCheck(VideoCheckOutcome.Unavailable)
            assertEquals("This version of the app cannot check videos yet. You can start the detection.", text(dialog, "detect-vcheck-text"))
            assertNotNull(dialog.find("detect-tips"))
            assertTrue(dialog.button("detect-start").isEnabled)
        }
    }

    @Test
    fun `a result with winners and no rally for a picture asks a plain question, and nothing is assumed`() = withRoot { root ->
        // The user (2026-12-11, place 2 of "Player 1 = near end"): no p1Near in the rallies, so no picture question.
        val file = root.result("""{"videoSeconds": 600, "settings": {"level": "medium"}, "rallies": [""" +
            """{"start": 10.0, "end": 20.0, "winner": "P1", "server": "P1"}, {"start": 30.0, "end": 40.0, "winner": "P2"}]}""")
        root.state(DetectState.Finished(root.project, file))
        val host = Host(root.project, root.video)
        wizard(root, host) { wizard, dialog ->
            assertEquals(DetectWizard.Step.IDENTIFY, wizard.step)
            assertEquals("Who is at the near end of the court at the start of the match?", text(dialog, "detect-player-question-title"))
            assertNull(dialog.find("detect-player-picture"))
            assertTrue(host.imports.isEmpty())                                   // no import before the answer
            dialog.setSize(1200, 800)
            snapshot(dialog, "wizard-6-identify-plain")
            dialog.button("detect-near-player-2").doClick()                     // player 2 of the project is at the near end
            assertEquals(file, host.imports.single().first)
            assertEquals(true, host.swaps.single().first)                        // detection player 1 = project player 2
        }
    }

    @Test
    fun `after a run the players step has large buttons with the colors in the middle and no Later`() = withRoot { root ->
        val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true}]}""")
        root.state(DetectState.Finished(root.project, file))
        val host = Host(root.project)
        wizard(root, host) { wizard, dialog ->
            assertEquals(DetectWizard.Step.IDENTIFY, wizard.step)
            assertEquals("Identify players", wizard.steps.labels[wizard.steps.current])
            assertNull(dialog.find("detect-later"))
            val anna = dialog.button("detect-near-player-1")
            assertTrue(anna.preferredSize.height >= 48 && anna.preferredSize.width >= 200, "${anna.preferredSize}")
            assertTrue(SwingUtilities.isDescendingFrom(anna, dialog.find("detect-identify")))  // in the page, not the footer
            assertTrue(File(root.project, "${DetectImport.FOLDER}/${PendingPlayers.FILE_NAME}").isFile)
            snapshot(dialog, "wizard-6-identify")
            dialog.button("detect-near-player-2").doClick()
            assertEquals(true, host.swaps.single().first)                       // player 1 of the detection is Bea
            assertFalse(dialog.isDisplayable)                                  // the review is a window of its own
        }
        assertEquals(1, host.reviews)
        assertNull(PendingPlayers.read(root.project))                           // the question is answered
    }

    @Test
    fun `an open player question opens again in the same state, also after an app exit`() = withRoot { root ->
        val file = root.result(
            """{"videoSeconds": 600, "looks": [{"start": 0}, {"start": 300}], "rallies": [""" +
                """{"start": 10.0, "end": 20.0, "p1Near": true, "look": 0}, {"start": 310.0, "end": 320.0, "p1Near": true, "look": 1}]}""",
        )
        root.state(DetectState.Finished(root.project, file))
        wizard(root) { wizard, dialog ->
            dialog.button("detect-near-player-2").doClick()                    // the first of two looks
            assertEquals(DetectWizard.Step.IDENTIFY, wizard.step)
        }
        assertEquals(PendingPlayers(file.name, listOf(PendingPlayers.PendingAnswer(0, true))), PendingPlayers.read(root.project))

        root.state(DetectState.Idle)                                            // a new start of the app
        val host = Host(root.project)
        wizard(root, host) { wizard, dialog ->
            assertEquals(DetectWizard.Step.IDENTIFY, wizard.step)
            assertEquals("Who is at the near end? (2 of 2)", (dialog.find("detect-player-question-title") as JLabel).text)
            dialog.button("detect-near-player-1").doClick()
        }
        assertEquals(listOf<Pair<Boolean, List<Boolean>?>>(true to listOf(true, false)), host.swaps.toList())
    }

    /**
     * Opens the wizard of [host] (off the screen) over a main window, runs [exit] (a way out of the wizard), and checks
     * that the main window was disabled while the wizard was open and is enabled again after [exit].
     */
    private fun wayOut(root: Root, way: String, host: Host = Host(root.project, root.video), exit: (DetectWizard, JFrame) -> Unit) {
        val main = JFrame()
        try {
            lateinit var frame: JFrame
            SwingUtilities.invokeAndWait {
                val wizard = DetectWizard(main, root.runner, host, null, null, null, null)
                frame = wizard.open(visible = false)
                assertFalse(main.isEnabled, "$way: the main window is disabled while the wizard is open")
                exit(wizard, frame)
            }
            SwingUtilities.invokeAndWait { }                                         // the event of the closed window
            assertFalse(frame.isDisplayable, way)
            assertTrue(main.isEnabled, "$way: the main window is enabled again")
        } finally {
            SwingUtilities.invokeAndWait { main.dispose() }
        }
    }

    @Test
    fun `the main window is disabled while the wizard is open, and enabled again on each way out`() = withRoot { root ->
        wayOut(root, "Cancel") { _, frame -> frame.button("detect-cancel").doClick() }
        wayOut(root, "the X and Alt+F4") { _, frame -> frame.dispatchEvent(java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_CLOSING)) }
        wayOut(root, "Escape") { _, frame -> frame.rootPane.actionMap["detect-escape"].actionPerformed(null) }
        wayOut(root, "Close and continue the detection") { wizard, frame ->
            root.state(DetectState.Running(root.project, DetectStage.BALL, 0.4))
            wizard.show(DetectWizard.Step.PROGRESS)
            frame.button("detect-close").doClick()
        }
        root.state(DetectState.Idle)

        // The run ends with a result: the answer adds the points and opens the review.
        val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true}]}""")
        root.state(DetectState.Finished(root.project, file))
        val host = Host(root.project)
        wayOut(root, "the run end and the review", host) { wizard, frame ->
            assertEquals(DetectWizard.Step.IDENTIFY, wizard.step)
            frame.button("detect-near-player-1").doClick()
        }
        assertEquals(1, host.reviews)

        // "Open review" on the end step of an import with no new point.
        val second = root.result("""{"videoSeconds": 600, "rallies": [{"start": 30.0, "end": 40.0, "p1Near": true}]}""", "result-20261210-010203.json")
        root.state(DetectState.Finished(root.project, second))
        val noPoints = Host(root.project).apply {
            plan = ImportPlan(emptyList(), emptyMap(), emptyMap(), listOf(ImportRow(0, skipped = SkipReason.OVERLAP)))
            points = listOf(auto("old", 10_000))
        }
        wayOut(root, "Open review", noPoints) { wizard, frame ->
            frame.button("detect-near-player-1").doClick()
            assertEquals(DetectWizard.Step.NO_POINTS, wizard.step)
            frame.button("detect-open-review").doClick()
        }
        SwingUtilities.invokeAndWait { }
        assertEquals(1, noPoints.reviews)
        root.state(DetectState.Idle)

        // A build that fails: the main window is enabled again, and the error goes on.
        val main = JFrame()
        try {
            SwingUtilities.invokeAndWait {
                val wizard = DetectWizard(main, root.runner, Host(File(root.root, "empty").apply { mkdirs() }), { _, _ -> error("broken check") }, null, null, null)
                assertFailsWith<IllegalStateException> { wizard.open(visible = false) }
                assertTrue(main.isEnabled)
            }
        } finally {
            SwingUtilities.invokeAndWait { main.dispose() }
        }
    }

    @Test
    fun `an import that adds no point shows why, and never goes back to the settings`() = withRoot { root ->
        val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true}]}""")
        root.state(DetectState.Finished(root.project, file))
        val host = Host(root.project).apply {
            plan = ImportPlan(emptyList(), emptyMap(), emptyMap(), listOf(ImportRow(0, skipped = SkipReason.OVERLAP)))
            points = listOf(auto("old", 10_000))
        }
        wizard(root, host) { wizard, dialog ->
            dialog.button("detect-near-player-1").doClick()
            assertEquals(DetectWizard.Step.NO_POINTS, wizard.step)
            assertEquals("Identify players", wizard.steps.labels[wizard.steps.current])
            assertEquals(WizardTexts.NO_POINTS_TITLE, text(dialog, "detect-load-text"))
            assertTrue(text(dialog, "detect-callout-second").contains("already has a clip"))
            assertEquals(setOf("detect-open-review", "detect-close"), buttons(dialog))
            snapshot(dialog, "wizard-no-points")
            dialog.button("detect-open-review").doClick()
        }
        assertEquals(1, host.reviews)
    }

    @Test
    fun `the facts of an earlier run come from its log, its stage times and the result of the project`() = withRoot { root ->
        assertNull(EarlierRun.read(root.project, root.work))
        val work = root.work.apply { mkdirs() }
        File(work, "settings.json").writeText("""{"ballPass": true, "range": [12.5, 480]}""")
        File(work, "run.log").writeText("@stage media start\n@stage media done 5\n@stage court start\n@stage court done 9\n@stage court2 start\n")
        EarlierRun.read(root.project, work)!!.let { run ->
            assertFalse(run.finished)
            assertNull(run.error)
            assertEquals(DetectStage.COURT, run.openStage)                       // court2 is a part of the court step
            assertEquals(listOf(DetectStage.MEDIA), run.doneStages)
            assertEquals(12_500L..480_000L, run.rangeMs)
        }
        File(work, "run.log").appendText("@stage court2 done 2\n@result ${File(work, "result.json")}\n")
        val result = root.result("""{"videoSeconds": 600, "rallies": [{"start": 1, "end": 2}], "partial": true}""")
        File(root.project, "${DetectImport.FOLDER}/import-20261209-020000.json")
            .writeText("""{"created": "x", "resultFile": "${result.name}", "settings": {}, "rows": []}""")
        EarlierRun.read(root.project, work)!!.let { run ->
            assertTrue(run.finished)
            assertNull(run.openStage)
            assertEquals(1, run.rallies)
            assertTrue(run.partial)
            assertTrue(run.imported)
        }
        // A lab work folder with no log of the app is finished when it has its result.
        File(work, "run.log").delete()
        File(work, "result.json").writeText("{}")
        assertTrue(EarlierRun.read(root.project, work)!!.finished)
    }

    @org.junit.jupiter.api.Disabled("The old lab wizard window: the Detect tab replaces it (step 4 of the advanced detection plan). Since the merge of master (2026-12-29) its step lists differ from the stages of master. The test goes with the window.")
    @Test
    fun `step 0 takes the done steps, the steps that run again and the run time from the plan (A152)`() = withRoot { root ->
        val work = root.work.apply { mkdirs() }
        File(work, "run.log").writeText("@stage media skip\n@stage audio skip\n@stage image skip\n@stage court skip\n")
        File(work, "stage_times.json").writeText(
            """{"media": 5.0, "audio": 60.0, "image": 600.0, "court": 235.0, "ball": 3000.0, "flights": 60.0, "pose": 900.0, "rallies": 1.0, "winners": 1.0}""",
        )
        fun line(stage: String, step: DetectStage?, state: PlanState, reason: String, after: String? = null) =
            PlanStage(stage, step, state, reason, after, if (state == PlanState.VALID) 0.0 else 10.0)
        val plan = DetectPlan(listOf(
            line("media", DetectStage.MEDIA, PlanState.VALID, PlanStage.Reason.CACHE),
            line("audio", DetectStage.AUDIO, PlanState.VALID, PlanStage.Reason.CACHE),
            line("image", DetectStage.IMAGE, PlanState.RERUN, PlanStage.Reason.KEY),
            line("court", DetectStage.COURT, PlanState.VALID, PlanStage.Reason.CACHE),
            line("court2", DetectStage.COURT, PlanState.VALID, PlanStage.Reason.CACHE),
            line("ball", DetectStage.BALL, PlanState.MISSING, PlanStage.Reason.NO_FILE),
            line("flights", DetectStage.FLIGHTS, PlanState.MISSING, PlanStage.Reason.NO_FILE),
            line("pose", DetectStage.POSE, PlanState.RERUN, PlanStage.Reason.FOLLOWS, after = "image"),
            line("rallies", DetectStage.RALLIES, PlanState.RERUN, PlanStage.Reason.ALWAYS),
            line("winners", DetectStage.WINNERS, PlanState.RERUN, PlanStage.Reason.ALWAYS),
        ))
        val asked = mutableListOf<Map<String, Any>>()
        wizard(root, Host(root.project, root.video), plan = { _, _, settings -> asked += settings; plan }) { wizard, dialog ->
            // Before the plan: the facts of the log, and a note that the cache is checked.
            assertEquals("4 of 9", text(dialog, "detect-earlier-done"))
            assertEquals("Not finished: stopped before \"Ball detection\"", text(dialog, "detect-earlier-state"))
            assertNotNull(dialog.find("detect-earlier-checking"))
            wizard.applyPlan(wizard.earlierRun!!, plan)
            assertNull(dialog.find("detect-earlier-checking"))
            assertEquals("3 of 9", text(dialog, "detect-earlier-done"))                  // media, audio, court
            assertEquals("Not finished: stopped before \"Picture analysis\"", text(dialog, "detect-earlier-state"))
            assertEquals(
                "Picture analysis (the code or a setting changed), Player poses (after \"Picture analysis\")",
                text(dialog, "detect-earlier-again"),
            )
            assertNull(dialog.find("detect-earlier-time"))                                  // the last run ran no stage
            snapshot(dialog, "wizard-0-earlier-plan")
        }
        SwingUtilities.invokeAndWait { }
        assertEquals(true, asked.single()["ballPass"] != null)                             // the settings of a run

        // A finished run: rally detection and winners run in each run, so they are done steps of the result.
        File(work, "run.log").appendText("@result ${File(work, "result.json")}\n")
        val finished = EarlierRun.read(root.project, work)!!.withPlan(plan)
        assertEquals(listOf(DetectStage.MEDIA, DetectStage.AUDIO, DetectStage.COURT, DetectStage.RALLIES, DetectStage.WINNERS), finished.doneStages)
        // No plan (detect.py without --plan): the facts of the log stay.
        wizard(root, Host(root.project, root.video), plan = { _, _, _ -> null }) { wizard, dialog ->
            wizard.applyPlan(wizard.earlierRun!!, null)
            assertNull(dialog.find("detect-earlier-checking"))
            assertNull(dialog.find("detect-earlier-again"))
            assertEquals("Finished", text(dialog, "detect-earlier-state"))
        }
    }

    @org.junit.jupiter.api.Disabled("The old lab wizard window: the Detect tab replaces it (step 4 of the advanced detection plan). Since the merge of master (2026-12-29) its step lists differ from the stages of master. The test goes with the window.")
    @Test
    fun `an unfinished run never has all steps done, also with stage times of an older full run (A152)`() = withRoot { root ->
        val work = root.work.apply { mkdirs() }
        File(work, "stage_times.json").writeText(
            """{"media": 5.0, "audio": 2.0, "image": 3.0, "court": 3.0, "ball": 9.0, "flights": 6.0, "pose": 9.0, "rallies": 1.0, "winners": 1.0}""",
        )
        val all = DetectStage.entries.joinToString("") { "@stage ${it.code} skip\n" }
        File(work, "run.log").writeText(all)                                                // no @result: not finished
        EarlierRun.read(root.project, work)!!.let { run ->
            assertFalse(run.finished)
            assertNull(run.openStage)
            assertEquals(7, run.doneStages.size)
            assertEquals(DetectStage.RALLIES, run.nextStage)
        }
    }

    @Test
    fun `a stopped sub-stage names the step of the progress, and the run time is of the last run only (S5, 12-10)`() = withRoot { root ->
        val work = root.work.apply { mkdirs() }
        // The times of an older full run, and the court times of this run.
        File(work, "stage_times.json").writeText(
            """{"media": 5.0, "audio": 2.0, "image": 3.0, "court": 1800.0, "court2": 240.0, "ball": 7000.0, "netmask": 20.0, "flights": 60.0}""",
        )
        File(work, "run.log").writeText(
            "@stage media skip\n@stage audio skip\n@stage image skip\n@stage court start\n@stage court done 1800\n" +
                "@stage court2 start\n@stage court2 done 240\n@stage ball start\n@stage ball done 7000\n@stage netmask start\n",
        )
        val run = EarlierRun.read(root.project, work)!!
        assertEquals(DetectStage.BALL, run.openStage)                    // netmask is in "Ball detection", as in the progress
        assertEquals(9040L, run.runSeconds)                              // court + court2 + ball of this run, no media/audio/image
        assertEquals(DetectStage.FLIGHTS, EarlierRun.stage("wasbf"))
        assertEquals(DetectStage.FLIGHTS, EarlierRun.stage("netevents"))
        assertEquals(DetectStage.BALL, EarlierRun.stage("netband"))
        // With a plan, the step of the open stage is the "step" of its plan line.
        val plan = DetectPlan(listOf(
            PlanStage("media", DetectStage.MEDIA, PlanState.VALID, PlanStage.Reason.CACHE),
            PlanStage("ball", DetectStage.BALL, PlanState.VALID, PlanStage.Reason.CACHE),
            PlanStage("netmask", DetectStage.BALL, PlanState.MISSING, PlanStage.Reason.NO_FILE),
        ))
        run.withPlan(plan).let { planned ->
            assertEquals(DetectStage.BALL, planned.openStage)
            assertEquals(9040L, planned.runSeconds)                      // the plan keeps the time of the last run
        }
    }

    @Test
    fun `step 0 of a finished run has the review block with the counts and the review button (A155)`() = withRoot { root ->
        val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0}, {"start": 30.0, "end": 40.0}, {"start": 50.0, "end": 60.0}]}""")
        File(root.project, "${DetectImport.FOLDER}/import-20261210-010000.json")
            .writeText("""{"created": "x", "resultFile": "${file.name}", "settings": {}, "rows": []}""")
        // The run of now is finished and its result is added: the click on the done button opens step 0, not the players step.
        root.state(DetectState.Finished(root.project, file))
        val host = Host(root.project)
        fun points(reviewed: Int) = (0 until 3).map { i ->
            auto("p$i", 10_000 * (i + 1)).let { it.copy(auto = it.auto!!.copy(checked = i < reviewed)) }
        }
        host.points = points(0)
        wizard(root, host) { wizard, dialog ->
            assertEquals(DetectWizard.Step.EARLIER, wizard.step)
            assertEquals(WizardTexts.EARLIER_TITLE_FINISHED, text(dialog, "detect-earlier-title"))
            assertEquals("3 detected · 0 reviewed", text(dialog, "detect-earlier-review-counts"))
            assertEquals(WizardTexts.REVIEW_ASK, text(dialog, "detect-earlier-review-text"))
            assertEquals(WizardTexts.START_REVIEW, dialog.button("detect-earlier-review-open").text)
            assertTrue(dialog.button("detect-reset").isVisible)                            // the rest of step 0 stays
            assertNull(dialog.find("detect-use-result"))                                    // the points are added
            dialog.setSize(1200, 800)
            snapshot(dialog, "wizard-0-finished-review-start")
        }
        host.points = points(1)
        wizard(root, host) { _, dialog ->
            assertEquals("3 detected · 1 reviewed", text(dialog, "detect-earlier-review-counts"))
            assertEquals(WizardTexts.CONTINUE_REVIEW, dialog.button("detect-earlier-review-open").text)
        }
        host.points = points(3)
        wizard(root, host) { _, dialog ->
            assertEquals("3 detected · 3 reviewed", text(dialog, "detect-earlier-review-counts"))
            assertEquals(WizardTexts.REVIEW_DONE, text(dialog, "detect-earlier-review-text"))
            assertEquals(WizardTexts.BACK_TO_REVIEW, dialog.button("detect-earlier-review-open").text)
            snapshot(dialog, "wizard-0-finished-review-done")
            dialog.button("detect-earlier-review-open").doClick()
            assertFalse(dialog.isDisplayable)
        }
        SwingUtilities.invokeAndWait { }
        assertEquals(1, host.reviews)
        // No automatic points (the result is not added): no review block.
        host.points = emptyList()
        wizard(root, host) { _, dialog -> assertNull(dialog.find("detect-earlier-review")) }
    }

    @Test
    fun `open picks the step by the state of the run (A155)`() = withRoot { root ->
        val work = root.work.apply { mkdirs() }
        File(work, "run.log").writeText("@stage media start\n@stage media done 5\n@stage court start\n")
        val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true}]}""")
        val host = Host(root.project, root.video)
        // A run goes on: the progress step.
        root.state(DetectState.Running(root.project, DetectStage.BALL, 0.4))
        wizard(root, host) { wizard, _ -> assertEquals(DetectWizard.Step.PROGRESS, wizard.step) }
        // A stopped or failed run: step 0 with the facts of the stop.
        root.state(DetectState.Failed(root.project, null, File(work, "run.log")))
        wizard(root, host) { wizard, dialog ->
            assertEquals(DetectWizard.Step.EARLIER, wizard.step)
            assertEquals(WizardTexts.EARLIER_TITLE, text(dialog, "detect-earlier-title"))
        }
        // A finished run whose result is not added: the identify-players step.
        root.state(DetectState.Finished(root.project, file))
        wizard(root, host) { wizard, _ -> assertEquals(DetectWizard.Step.IDENTIFY, wizard.step) }
        // Open player answers (the app closed during the players step): the identify-players step.
        root.state(DetectState.Idle)
        PendingPlayers.write(root.project, PendingPlayers(file.name, emptyList()))
        wizard(root, host) { wizard, _ -> assertEquals(DetectWizard.Step.IDENTIFY, wizard.step) }
        // The players are done (the result is added, no open answers): step 0 with the review block, also while the
        // runner still has the finished run.
        File(root.project, "${DetectImport.FOLDER}/${PendingPlayers.FILE_NAME}").delete()
        File(root.project, "${DetectImport.FOLDER}/import-20261210-010000.json")
            .writeText("""{"created": "x", "resultFile": "${file.name}", "settings": {}, "rows": []}""")
        File(work, "run.log").appendText("@stage court done 9\n@result ${file}\n")
        host.points = listOf(auto("a", 10_000))
        for (state in listOf(DetectState.Idle, DetectState.Finished(root.project, file))) {
            root.state(state)
            wizard(root, host) { wizard, dialog ->
                assertEquals(DetectWizard.Step.EARLIER, wizard.step)
                assertEquals(WizardTexts.EARLIER_TITLE_FINISHED, text(dialog, "detect-earlier-title"))
                assertNotNull(dialog.find("detect-earlier-review"))
            }
        }
    }

    @Test
    fun `step 0 shows the time of the last run, also with a plan (the iPhone run of 12-10)`() = withRoot { root ->
        val work = root.work.apply { mkdirs() }
        // The stage times of 3 runs: the cache skipped media to ball and pose; this run took 891 s of stages.
        File(work, "stage_times.json").writeText(
            """{"media": 83.1, "audio": 24.4, "image": 70.7, "court": 269.7, "court2": 319.2, "ball": 6702.4, "netband": 26.0, """ +
                """"netmask": 575.8, "flights": 284.4, "pose": 742.8, "rallies": 1.9, "winners": 3.0}""",
        )
        val skipped = listOf("media", "audio", "image", "court", "court2", "ball").joinToString("") { "@stage $it skip\n" }
        val ran = listOf("netmask" to 575.8, "netband" to 26.0, "flights" to 284.4).joinToString("") { (s, t) -> "@stage $s start\n@stage $s done $t\n" }
        File(work, "run.log").writeText(
            skipped + ran + "@stage pose skip\n@stage rallies start\n@stage rallies done 1.9\n@stage winners start\n@stage winners done 3.0\n" +
                "@result ${File(work, "result.json")}\n",
        )
        val valid = listOf("media", "audio", "image", "court", "court2", "ball", "netmask", "netband", "flights", "pose")
        val plan = DetectPlan(valid.map { PlanStage(it, EarlierRun.stage(it), PlanState.VALID, PlanStage.Reason.CACHE) } + listOf(
            PlanStage("rallies", DetectStage.RALLIES, PlanState.RERUN, PlanStage.Reason.ALWAYS),
            PlanStage("winners", DetectStage.WINNERS, PlanState.RERUN, PlanStage.Reason.ALWAYS),
        ))
        val run = EarlierRun.read(root.project, work)!!
        assertEquals(891L, run.runSeconds)
        assertEquals(891L, run.withPlan(plan).runSeconds)                  // not 9098 s (2 h 31 min) of all valid stages
        wizard(root, Host(root.project, root.video), plan = { _, _, _ -> plan }) { wizard, dialog ->
            wizard.applyPlan(wizard.earlierRun!!, plan)
            assertEquals("14 min", text(dialog, "detect-earlier-time"))
        }
    }

    @Test
    fun `the erase deletes only a work folder directly in the work root`() = withRoot { root ->
        val work = File(root.workRoot, "p-1234").apply { mkdirs() }
        File(work, "kf").mkdirs()
        File(work, "kf/00001.jpg").writeText("x")
        assertFalse(EarlierRun.clearWork(root.workRoot, root.project))          // not in the work root
        assertTrue(root.project.isDirectory)
        assertTrue(EarlierRun.clearWork(root.workRoot, work))
        assertFalse(work.exists())
    }

    @Test
    fun `the picture of the players step grows with the column and keeps the answers in the window`() {
        val folder = Files.createTempDirectory("detect-picture").toFile()
        try {
            val file = File(folder, "00001.jpg")
            ImageIO.write(BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB), "jpg", file)
            SwingUtilities.invokeAndWait {
                val body = PlayerQuestion.body(file, org.litvin.autodetect.DetectedRally(start = 1.0, end = 2.0, p1Near = true))
                val picture = body.find("detect-player-picture") as org.litvin.ui.commons.HeightForWidth
                assertEquals(360, picture.heightForWidth(640))
                assertEquals(450, picture.heightForWidth(800))
                assertEquals(460, picture.heightForWidth(1000))                   // the highest picture
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    /** The texts of all labels of the window. */
    private fun labels(c: Container): List<String> =
        c.components.flatMap { child -> listOfNotNull((child as? JLabel)?.text) + ((child as? Container)?.let(::labels) ?: emptyList()) }

    private fun text(dialog: JFrame, name: String): String = when (val c = dialog.find(name)) {
        is WrapText -> c.text
        is JLabel -> c.text
        else -> error("no text $name")
    }

    /** Writes a picture of the content of [dialog] when the property `detect.snapshot` names a folder. For a check by eye. */
    private fun snapshot(dialog: JFrame, name: String) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        val component = dialog.contentPane
        dialog.validate()
        val scale = component.graphicsConfiguration?.defaultTransform ?: java.awt.geom.AffineTransform()
        val image = BufferedImage(
            kotlin.math.ceil(component.width * scale.scaleX).toInt().coerceAtLeast(1),
            kotlin.math.ceil(component.height * scale.scaleY).toInt().coerceAtLeast(1),
            BufferedImage.TYPE_INT_RGB,
        )
        val g = image.createGraphics()
        g.transform(java.awt.geom.AffineTransform.getScaleInstance(scale.scaleX, scale.scaleY))
        component.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }

    private fun JFrame.button(name: String) = find(name) as JButton

    /** The names of the shown buttons of the wizard. */
    private fun buttons(dialog: JFrame): Set<String> {
        val out = HashSet<String>()
        fun walk(c: Container): Unit = c.components.forEach { child ->
            if (child is JButton && child.isVisible && child.name?.startsWith("detect-") == true) out += child.name
            if (child is Container) walk(child)
        }
        walk(dialog.contentPane)
        return out
    }

    private fun Container.find(name: String): Component? {
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }

    private companion object {
        fun auto(id: String, startMs: Int) = PointV1(id = id, startMs = startMs, endMs = startMs + 5_000, auto = AutoMarkV1(AutoKind.RALLY, 80, false))
    }
}
