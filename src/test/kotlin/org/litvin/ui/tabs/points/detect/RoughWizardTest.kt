package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.adjustments.TrimRange
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectMode
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.ImportRow
import org.litvin.autodetect.VideoIdentity
import org.litvin.autodetect.rough.OnnxRoughRunner
import org.litvin.i18n.tr
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.ui.commons.WrapText
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import org.litvin.ui.commons.UiButton
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A197 (way B): the release wizard (Basic Rough only) on a [DetectEngine]. The engine here is a fake: the wizard needs
 * no lab runner. No window shows on the screen. With -Ddetect.snapshot=<folder> the test writes a picture of each step.
 */
class RoughWizardTest {
    /** A runner of the test: it keeps the start, and the test sets its state. */
    private class FakeEngine(
        private val estimate: Double? = null,
        override val supportsSeveralFiles: Boolean = false,
        /** B-83: the runner has the deep search stage; a run without it takes half the time. */
        private val deep: Boolean = false,
        /** B-85: the GPU answers, one for each question; empty: the runner does not tell. */
        val gpuAnswers: ArrayDeque<org.litvin.autodetect.rough.OrtSelector.Preview> = ArrayDeque(),
        /** Step 4 (auto-detect): the Advanced level of the runner, or null (the release). */
        override val advancedLevel: org.litvin.autodetect.AdvancedLevel? = null,
    ) : DetectEngine {
        var gpuQuestions = 0
        /** B-85: an answer that is not there yet: the next question gets it before [gpuAnswers]. */
        var pending: java.util.concurrent.CompletableFuture<org.litvin.autodetect.rough.OrtSelector.Preview>? = null
        /** B-85: the factor of the device of the next run on the estimate (1 = the CPU). */
        @Volatile var factor = 1.0

        override fun gpuPreview() = pending?.also { pending = null; gpuQuestions++ } ?: gpuAnswers.removeFirstOrNull()?.let {
            gpuQuestions++
            java.util.concurrent.CompletableFuture.completedFuture(it)
        }

        override val stageWeights: Map<org.litvin.autodetect.DetectStage, Double>?
            get() = if (deep) mapOf(org.litvin.autodetect.DetectStage.DEEP to 0.4) else null

        override fun estimateSeconds(video: org.litvin.autodetect.DetectVideo, rangeMs: LongRange?, deepSearch: Boolean): Double? =
            estimate?.let { (if (deepSearch || !deep) it else it / 2) * factor }

        override var state: DetectState = DetectState.Idle
        /** A197 item 29: the videos of the starts of several files. */
        val videos = mutableListOf<org.litvin.autodetect.DetectVideo>()
        private val listeners = mutableListOf<(DetectState) -> Unit>()
        val starts = mutableListOf<Triple<String, DetectSettings, LongRange?>>()
        var resets = 0
        var stops = 0

        override fun listen(listener: (DetectState) -> Unit): () -> Unit {
            listeners += listener
            return { listeners -= listener }
        }

        override fun start(
            projectDir: File,
            workName: String,
            video: File,
            settings: DetectSettings,
            videoSeconds: Double?,
            rangeMs: LongRange?,
        ): Boolean {
            if (isRunning) return false
            starts += Triple(workName, settings, rangeMs)
            state = DetectState.Running(projectDir, videoSeconds = videoSeconds, ballPass = settings.effectiveBallPass)
            return true
        }

        override fun start(
            projectDir: File,
            workName: String,
            video: org.litvin.autodetect.DetectVideo,
            settings: DetectSettings,
            videoSeconds: Double?,
            rangeMs: LongRange?,
        ): Boolean {
            if (!video.isJoined) return start(projectDir, workName, video.single!!, settings, videoSeconds, rangeMs)
            if (isRunning) return false
            videos += video
            starts += Triple(workName, settings, rangeMs)
            state = DetectState.Running(projectDir, videoSeconds = videoSeconds, ballPass = false)
            return true
        }

        override fun estimateSeconds(video: org.litvin.autodetect.DetectVideo, rangeMs: LongRange?): Double? = estimate

        override fun stop() {
            stops++
        }

        override fun reset() {
            resets++
            state = DetectState.Idle
        }

        override fun estimateSeconds(video: File, rangeMs: LongRange?): Double? = estimate

        fun publish(next: DetectState) {
            state = next
            listeners.toList().forEach { it(next) }
        }
    }

    private class Host(override val projectDir: File?, override val video: File? = null) : DetectHost {
        /** A197 item 29: a video of several files, or null for [video]. */
        var joined: org.litvin.autodetect.DetectVideo? = null
        override val detectVideo get() = joined ?: video?.let { org.litvin.autodetect.DetectVideo.of(it) }
        override var sport = org.litvin.scoring.Sport.TENNIS
        val imports = mutableListOf<Triple<File, DetectSettings, Boolean>>()
        val lookSwaps = mutableListOf<List<Boolean>?>()
        var points = listOf<PointV1>()
        var reviews = 0
        var plan: ImportPlan? = ImportPlan(listOf(auto("a", 10_000)), emptyMap(), emptyMap(), listOf(ImportRow(0, pointId = "a")))
        override val videoSeconds: Double? = 600.0
        override var trimRangeMs: LongRange? = null
        override val advancedScoring = false
        override var players = ScorePlayers("Anna", "Bea")
        val saved = mutableListOf<PlayersScore>()
        override fun savePlayersScore(value: PlayersScore) {
            saved += value
        }
        override fun autoPoints() = points
        override fun openReview() {
            reviews++
        }
        var range: () -> RangeVideo? = { RangeVideo(FakeMediaPlayer(600_000L), video ?: File("video.mp4"), 600_000L, null) }
        override fun openRangeVideo(): RangeVideo? = range()
        override fun applyMatchRange(range: TrimRange, durationMs: Long) {}
        override fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>?): ImportPlan? {
            imports += Triple(resultFile, settings, swapped)
            this.lookSwaps += lookSwaps
            return plan
        }
    }

    private class Root(val root: File) {
        val project = File(root, "project").apply { mkdirs() }
        val workRoot = File(root, "work").apply { mkdirs() }
        val video = File(root, "match.mp4").apply { writeBytes(ByteArray(4096) { (it % 251).toByte() }) }
        val work get() = File(workRoot, VideoIdentity.workName(project, video))
        var saved = DetectSettings()

        fun result(json: String): File =
            File(project, DetectImport.FOLDER).apply { mkdirs() }.resolve("result-20261213-010203.json").apply { writeText(json) }
    }

    private fun withRoot(block: (Root) -> Unit) {
        val root = Files.createTempDirectory("rough-wizard").toFile()
        try {
            block(Root(root))
        } finally {
            root.deleteRecursively()
        }
    }

    /** Builds the wizard on the EDT; the [block] runs on the test thread, so that it can wait for the estimate. */
    private fun wizard(root: Root, engine: FakeEngine, host: Host = Host(root.project, root.video), block: (RoughWizard, JFrame) -> Unit) {
        lateinit var wizard: RoughWizard
        lateinit var frame: JFrame
        SwingUtilities.invokeAndWait {
            wizard = RoughWizard(
                engine, host, root.workRoot,
                workDir = { dir, video -> File(root.workRoot, VideoIdentity.workName(dir, video)) },
                loadSettings = { root.saved },
                saveSettings = { root.saved = it },
                computerCheckPart = null,
                confirmErase = { true },
            )
            frame = wizard.window()
        }
        try {
            block(wizard, frame)
        } finally {
            SwingUtilities.invokeAndWait { frame.dispose() }
        }
    }

    private fun edt(action: () -> Unit) = SwingUtilities.invokeAndWait(action)

    @Test
    fun `the release wizard has the Rough steps, the players step has the clip times and the run time at Start, and the Detection step has the tips`() = withRoot { root ->
        val engine = FakeEngine(estimate = 300.0)
        wizard(root, engine) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
                assertEquals(listOf("Before you start", "Match range", "Players and settings", "Detection", "Result", "Review"), wizard.steps.labels)
                // The user (2026-12-15): no title row and no Preview mark; the caption names the step
                assertTrue(labels(frame).none { it == "Detect points" || it.startsWith("Preview") }, "${labels(frame)}")
                assertEquals("Detect points — Before you start", frame.title)
                assertEquals(                                                     // A197 item 27
                    "The detection works best for singles. In doubles, it can miss more points, mostly short ones.",
                    text(frame, "detect-notice-doubles"),
                )
                // The card that says that the detection runs on this computer (the user, 2026-12-14)
                assertTrue(assertNotNull(frame.find("detect-notice-local")).isVisible)
                assertEquals("Your video stays on your computer", text(frame, "detect-notice-local-title"))
                assertEquals(
                    "The detection will use the power of this computer. Nothing from your video is sent anywhere.",
                    text(frame, "detect-notice-local-text"),
                )
                frame.setSize(1200, 800)
                snapshot(frame, "rough-1-notice")
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)                 // A197 item 21
                assertEquals("Detect points — Players and settings", frame.title)
                // The user (2026-12-14): Start waits for the singles or doubles choice; no choice from the names
                assertNull((frame.find("detect-format") as FormatChoice).selected)
                assertFalse(frame.button("detect-start").isEnabled)
                assertEquals("Pick singles or doubles to proceed", frame.button("detect-start").toolTipText)
                assertNull(wizard.currentSettings().format)
                // No pick yet: the player texts
                assertTrue("PLAYER 1" in labels(frame) && "TEAM 1" !in labels(frame))   // option B: upper case side labels
                assertEquals("The detection works differently for singles and doubles, so pick the correct one.", text(frame, "detect-players-guide"))
                assertNull((frame.find("detect-player-1-name") as JTextField).getClientProperty("JTextField.placeholderText"))
                frame.setSize(1200, 800)
                snapshot(frame, "rough-2-players")
                frame.button("detect-format-1").doClick()                           // Doubles
                assertTrue(frame.button("detect-start").isEnabled)
                // Doubles: 2 teams (the manager, 2026-12-15)
                assertTrue("TEAM 1" in labels(frame) && "TEAM 2" in labels(frame) && "PLAYER 1" !in labels(frame))
                // Option B: the same sentence for both formats; the labels and the hints change
                assertEquals("The detection works differently for singles and doubles, so pick the correct one.", text(frame, "detect-players-guide"))
                listOf("detect-player-1-name", "detect-player-2-name").forEach {
                    assertEquals("Name / Name", (frame.find(it) as JTextField).getClientProperty("JTextField.placeholderText"))
                }
                snapshot(frame, "rough-2-players-doubles")
                frame.button("detect-format-0").doClick()                           // Singles: the player texts again
                assertTrue("PLAYER 2" in labels(frame) && "TEAM 2" !in labels(frame))
                assertNull((frame.find("detect-player-2-name") as JTextField).getClientProperty("JTextField.placeholderText"))
                frame.button("detect-format-1").doClick()                           // Doubles
                // The user (2026-12-15): the players and the settings are one step
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
                assertEquals("doubles", wizard.currentSettings().format)
                // The choice reaches the serve step of the Rough runner
                assertTrue(org.litvin.autodetect.rough.OnnxRoughRunner.serveInputOf(wizard.currentSettings()).doubles)
                assertEquals(2, wizard.steps.current)
                assertNull(frame.find("detect-scope"))                          // no level and no mode
                assertNull(frame.find("detect-mode"))
                assertNull(frame.find("detect-vcheck"))                         // no video check in the release (A197 Q1)
                assertNull(frame.find("detect-vcheck-tips"))                    // the filming tips are on the Detection step
                // A197 (the user, 2026-12-13): no close note and no run time box; the run time is on the Start row
                assertNull(frame.find("detect-notice-close"))
                assertNull(frame.find("detect-time"))
                // Option B: the run time is in the Start button
                assertTrue(frame.find("detect-start") is StartButton)
                assertNotNull(frame.find("detect-pad-before"))
                assertNotNull(frame.find("detect-pad-after"))
                assertTrue(frame.button("detect-start").isEnabled)
                assertEquals(DetectLevel.BASIC, wizard.currentSettings().level)
                assertEquals(DetectMode.ROUGH, wizard.currentSettings().mode)
                assertFalse(wizard.currentSettings().ballPass)
            }
            // The estimate of the runner comes from a thread of its own
            val until = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < until) {
                var done = false
                edt { done = wizard.runSeconds != null }
                if (done) break
                Thread.sleep(20)
            }
            edt {
                assertEquals(300.0, wizard.runSeconds)
                assertEquals("about 5 min", (frame.find("detect-start") as StartButton).estimate)
                snapshot(frame, "rough-2-players-and-settings")
                frame.button("detect-start").doClick()
                assertEquals(RoughWizard.Step.PROGRESS, wizard.step)
                assertEquals("doubles", org.litvin.autodetect.MatchFormatChoice.read(root.project))
                assertEquals("Detect points — Detection", frame.title)
                assertNotNull(frame.find("detect-vcheck-tips"))                 // the user reads the tips while the run works
                snapshot(frame, "rough-3-detection")
            }
        }
    }

    @Test
    fun `B-85 - Use the GPU - asked at the open, saved at once, and asked again when the user turns it on`() = withRoot { root ->
        root.saved = DetectSettings(padBeforeMs = 500, detectGpu = false)
        val off = org.litvin.autodetect.rough.OrtSelector.Preview(null, false, org.litvin.autodetect.rough.OrtSelector.Off.SETTING, "off")
        val rtx = org.litvin.autodetect.rough.OrtSelector.Preview("NVIDIA GeForce RTX 3060", true, null, "ok")
        val engine = FakeEngine(600.0, gpuAnswers = ArrayDeque(listOf(off, rtx)))
        wizard(root, engine) { wizard, frame ->
            assertEquals(1, engine.gpuQuestions)                                    // at the open of the wizard
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                frame.button("detect-options-head").doClick()
            }
            edt {
                val box = frame.find("detect-gpu") as javax.swing.AbstractButton
                assertTrue(assertNotNull(frame.find("detect-gpu-row")).isVisible)
                assertFalse(box.isSelected)
                assertFalse(wizard.currentSettings().detectGpu)
                box.doClick()
                assertTrue(root.saved.detectGpu)                                    // saved at once, for the selector
                assertEquals(2, engine.gpuQuestions)
            }
            edt {
                val runsOn = frame.find("detect-runs-on") as RunsOnLine
                assertTrue(runsOn.isVisible)
                assertTrue("NVIDIA GeForce RTX 3060" in runsOn.lineText, runsOn.lineText)
            }
        }
        // A runner that does not tell: no GPU row and no Runs on line
        wizard(root, FakeEngine(600.0)) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                frame.button("detect-options-head").doClick()
                assertFalse(frame.find("detect-gpu-row")?.isVisible ?: false)
                assertFalse(frame.find("detect-runs-on")?.isVisible ?: false)
            }
        }
    }

    @Test
    fun `B-85 - the time on the Start button is read again after the GPU answer and after a change of Use the GPU`() = withRoot { root ->
        root.saved = DetectSettings(padBeforeMs = 500, detectGpu = true)
        val rtx = org.litvin.autodetect.rough.OrtSelector.Preview("NVIDIA GeForce RTX 3060", true, null, "ok")
        val off = org.litvin.autodetect.rough.OrtSelector.Preview(null, false, org.litvin.autodetect.rough.OrtSelector.Off.SETTING, "off")
        val answer = java.util.concurrent.CompletableFuture<org.litvin.autodetect.rough.OrtSelector.Preview>()
        val engine = FakeEngine(600.0).apply { pending = answer }
        fun waitFor(seconds: Double, wizard: RoughWizard) {
            val until = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < until) {
                var done = false
                edt { done = wizard.runSeconds == seconds }
                if (done) return
                Thread.sleep(20)
            }
        }
        wizard(root, engine) { wizard, frame ->
            assertEquals(1, engine.gpuQuestions)                                    // at the open; no answer yet
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
            }
            // Before the answer: the CPU time, and the button does not wait for the GPU
            waitFor(600.0, wizard)
            edt { assertEquals("about 10 min", (frame.find("detect-start") as StartButton).estimate) }
            // The answer comes: the estimate is read again, with the GPU
            engine.factor = 0.5
            answer.complete(rtx)
            waitFor(300.0, wizard)
            edt {
                assertEquals(300.0, wizard.runSeconds)
                assertEquals("about 5 min", (frame.find("detect-start") as StartButton).estimate)
            }
            // The user turns the GPU off: the runner is asked again, and the time is the CPU time again
            engine.gpuAnswers.add(off)
            engine.factor = 1.0
            edt {
                frame.button("detect-options-head").doClick()
                (frame.find("detect-gpu") as javax.swing.AbstractButton).doClick()
                assertFalse(root.saved.detectGpu)
                assertEquals(2, engine.gpuQuestions)
            }
            waitFor(600.0, wizard)
            edt {
                assertEquals(600.0, wizard.runSeconds)
                assertEquals("about 10 min", (frame.find("detect-start") as StartButton).estimate)
            }
        }
    }

    @Test
    fun `More options - the card has the same density closed and open, also before and after the GPU answer`() = withRoot { root ->
        root.saved = DetectSettings(padBeforeMs = 500)
        val rtx = org.litvin.autodetect.rough.OrtSelector.Preview("NVIDIA GeForce RTX 3060", true, null, "ok")
        val answer = java.util.concurrent.CompletableFuture<org.litvin.autodetect.rough.OrtSelector.Preview>()
        val engine = FakeEngine(600.0, deep = true).apply { pending = answer }
        // The page inside windows of 1280x700, 1280x820 and 1536x912 on Windows, and the heights between them: a height
        // near the border of two densities is then in the list with each font
        val sizes = listOf(1268 to 665, 1268 to 785, 1524 to 877) + (600..900 step 5).map { 1268 to it }
        wizard(root, engine) { wizard, frame ->
            fun densityAt(w: Int, h: Int): Density {
                // Not the size of the frame: on macOS the JDK writes the size of the native window into the frame later,
                // on another thread (LWWindowPeer.notifyReshape). An older size (1536x912) can then come between the change
                // to 1280x700 and the layout: probably the CI fault of 2026-12-27 (SMALL in place of TIGHT).
                frame.contentPane.setSize(w, h)
                // validate() does not lay out a window that is not on the screen: each part lays out from the top
                fun lay(c: Container) {
                    c.doLayout()
                    c.components.forEach { if (it is Container) lay(it) }
                }
                lay(frame.contentPane)
                return shownCard(frame).density
            }
            edt {
                // A page with no "More options" block (the first step): the highest height is the height
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
                for ((w, h) in sizes) {
                    densityAt(w, h)
                    val card = shownCard(frame)
                    assertEquals(card.heightForWidth(card.width), card.fitHeightForWidth(card.width), "${w}x$h")
                }
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                frame.button("detect-format-0").doClick()
            }
            edt {
                val options = frame.find("detect-options") as OptionsGroup
                for ((w, h) in sizes) {
                    // No GPU answer yet: no GPU row
                    assertFalse(frame.find("detect-gpu-row")?.isVisible ?: false)
                    val closed = densityAt(w, h)
                    options.open = true
                    assertEquals(closed, densityAt(w, h), "open at ${w}x$h")
                    options.open = false
                    assertEquals(closed, densityAt(w, h), "closed again at ${w}x$h")
                }
            }
            val before = mutableMapOf<Pair<Int, Int>, Density>()
            edt { sizes.forEach { (w, h) -> before[w to h] = densityAt(w, h) } }
            answer.complete(rtx)
            edt {
                val options = frame.find("detect-options") as OptionsGroup
                for ((w, h) in sizes) {
                    // The GPU row comes: the density does not change, closed or open
                    assertEquals(before[w to h], densityAt(w, h), "closed with the GPU row at ${w}x$h")
                    options.open = true
                    assertTrue(assertNotNull(frame.find("detect-gpu-row")).isVisible)
                    assertEquals(before[w to h], densityAt(w, h), "open with the GPU row at ${w}x$h")
                    options.open = false
                }
                // The sizes give more than one density, so the test checks a change of the picture
                assertTrue(before.values.toSet().size > 1, "$before")
            }
        }
    }

    @Test
    fun `B-83 - Look for missed points is saved, changes the run time at once, and a continued run keeps its own choice`() = withRoot { root ->
        root.saved = DetectSettings(padBeforeMs = 500, deepSearch = true)
        val engine = FakeEngine(600.0, deep = true)
        wizard(root, engine) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                frame.button("detect-format-0").doClick()
            }
            val until = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < until) {
                var done = false
                edt { done = wizard.runSeconds != null }
                if (done) break
                Thread.sleep(20)
            }
            edt {
                val box = frame.find("detect-deep-search") as javax.swing.AbstractButton
                assertTrue(box.isSelected)
                assertTrue(wizard.currentSettings().deepSearch)
                assertEquals("about ${DetectTexts.duration(600)}", (frame.find("detect-start") as StartButton).estimate)
                box.doClick()                                                       // off: the time of a run without it
                assertFalse(wizard.currentSettings().deepSearch)
                assertEquals("about ${DetectTexts.duration(300)}", (frame.find("detect-start") as StartButton).estimate)
                frame.button("detect-start").doClick()
                assertFalse(engine.starts.last().second.deepSearch)
                assertFalse(root.saved.deepSearch)                                  // saved like the clip times
            }
        }
        // A runner with no deep search: no switch, and the saved choice stays
        wizard(root, FakeEngine(600.0)) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                assertNull(frame.find("detect-deep-search-row"))
                assertFalse(wizard.currentSettings().deepSearch)
            }
        }
    }

    /** Step 4: an Advanced level of a test. Doubles put it off; [ready] answers the check of a ready Basic result. */
    private class FakeLevel : org.litvin.autodetect.AdvancedLevel {
        @Volatile var ready = false
        /** The settings of each ready check. */
        val checks = java.util.concurrent.CopyOnWriteArrayList<DetectSettings>()
        override fun off(video: org.litvin.autodetect.DetectVideo, format: String?) =
            if (format == DetectSettings.FORMAT_DOUBLES) org.litvin.autodetect.AdvancedOff(org.litvin.autodetect.AdvancedOff.Kind.DOUBLES) else null
        override fun addedSeconds(videoSeconds: Double, rangeSeconds: Double) = rangeSeconds * 10
        override fun basicReady(projectDir: File, video: File, settings: DetectSettings, rangeMs: LongRange?): Boolean {
            checks += settings
            return ready
        }
    }

    private fun waitFor(what: String, test: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < until) {
            var done = false
            edt { done = test() }
            if (done) return
            Thread.sleep(20)
        }
        throw AssertionError("no $what in 5 s")
    }

    @Test
    fun `step 4 - Basic is the first level, then the level of the last start, the choice comes back after doubles, and a change checks Basic is ready again`() = withRoot { root ->
        val paid = System.getProperty(org.litvin.shared.util.Edition.PROPERTY)
        System.setProperty(org.litvin.shared.util.Edition.PROPERTY, "true")
        try {
            root.saved = DetectSettings(deepSearch = true)                       // a file without the level
            val level = FakeLevel()
            val engine = FakeEngine(600.0, deep = true, advancedLevel = level)
            wizard(root, engine) { wizard, frame ->
                edt {
                    wizard.show(RoughWizard.Step.RANGE)
                    frame.button("detect-next").doClick()
                    frame.button("detect-format-0").doClick()                    // singles
                }
                waitFor("estimate") { wizard.runSeconds != null }
                val ready = { (frame.find("detect-level-basic-time") as JLabel).text == tr("detect.levels.ready") }
                edt {
                    val cards = assertNotNull(wizard.levelCards)
                    // 1. Basic first: one click on Start never begins a long run that the user did not choose
                    assertFalse(cards.advancedSelected)
                    assertEquals(DetectLevel.BASIC, wizard.currentSettings().level)
                    assertFalse(ready())
                    // Tab and Space: each card has a radio button
                    val radio = frame.find("detect-level-advanced-radio") as javax.swing.JRadioButton
                    assertTrue(radio.isFocusable)
                    radio.doClick()
                    assertTrue(cards.advancedSelected)
                    // 2. Doubles put Advanced off; singles again: the choice of the user comes back
                    frame.button("detect-format-1").doClick()
                    assertFalse(cards.advancedSelected)
                    assertFalse(radio.isEnabled)
                    frame.button("detect-format-0").doClick()
                    assertTrue(cards.advancedSelected)
                    assertTrue(radio.isEnabled)
                }
                // 3. A change of "Look for missed points" checks again, outside the event thread
                val before = level.checks.size
                level.ready = true
                edt { (frame.find("detect-deep-search") as javax.swing.AbstractButton).doClick() }
                waitFor("ready check") { level.checks.size > before && ready() }
                assertFalse(level.checks.last().deepSearch)
                level.ready = false
                edt { (frame.find("detect-deep-search") as javax.swing.AbstractButton).doClick() }
                waitFor("not ready") { level.checks.last().deepSearch && !ready() }
                // and a change of singles or doubles
                val count = level.checks.size
                level.ready = true
                edt { frame.button("detect-format-1").doClick() }
                waitFor("check after doubles") { level.checks.size > count }
                edt {
                    frame.button("detect-format-0").doClick()
                    frame.button("detect-start").doClick()
                }
                assertEquals(DetectLevel.ADVANCED, engine.starts.last().second.level)
            }
            // The next wizard selects the level of the last start (the close of the window saves on the event thread)
            edt {}
            assertEquals(DetectLevel.ADVANCED, root.saved.level)
            wizard(root, FakeEngine(600.0, advancedLevel = FakeLevel())) { wizard, frame ->
                edt {
                    wizard.show(RoughWizard.Step.RANGE)
                    frame.button("detect-next").doClick()
                    frame.button("detect-format-0").doClick()
                    assertTrue(assertNotNull(wizard.levelCards).advancedSelected)
                }
            }
            // A choice with no start does not change the saved level
            edt {}
            root.saved = root.saved.copy(level = DetectLevel.BASIC)
            wizard(root, FakeEngine(600.0, advancedLevel = FakeLevel())) { wizard, frame ->
                edt {
                    wizard.show(RoughWizard.Step.RANGE)
                    frame.button("detect-next").doClick()
                    frame.button("detect-format-0").doClick()
                    (frame.find("detect-level-advanced-radio") as javax.swing.JRadioButton).doClick()
                    assertTrue(assertNotNull(wizard.levelCards).advancedSelected)
                }
            }
            edt {}
            assertEquals(DetectLevel.BASIC, root.saved.level)
        } finally {
            if (paid == null) System.clearProperty(org.litvin.shared.util.Edition.PROPERTY) else System.setProperty(org.litvin.shared.util.Edition.PROPERTY, paid)
        }
    }

    @Test
    fun `step 4 - an Advanced result asks who is at the near end for each look before the import, also after a close`() = withRoot { root ->
        val paid = System.getProperty(org.litvin.shared.util.Edition.PROPERTY)
        System.setProperty(org.litvin.shared.util.Edition.PROPERTY, "true")
        try {
            // Two looks of the players (a change of clothes at 300 s); player 1 of the detection is at the near end in both
            val file = root.result(
                """{"videoSeconds": 600, "settings": {"level": "advanced"},""" +
                    """ "looks": [{"start": 0.0, "end": 300.0}, {"start": 300.0, "end": 600.0}],""" +
                    """ "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true, "winner": "P1", "look": 0},""" +
                    """ {"start": 310.0, "end": 320.0, "p1Near": true, "winner": "P2", "look": 1}]}""",
            )
            val host = Host(root.project, root.video)
            val engine = FakeEngine(advancedLevel = FakeLevel())
            wizard(root, engine, host) { wizard, frame ->
                edt {
                    engine.publish(DetectState.Finished(root.project, file))
                    wizard.restart()
                }
                edt {
                    // The question is on the Result step; nothing is in the project yet, and Next is off
                    assertEquals(RoughWizard.Step.RESULT, wizard.step)
                    assertNotNull(frame.find("detect-identify"))
                    assertEquals(PlayerQuestion.title(PlayerQuestion.Part(1, 2, 0.0)), text(frame, "detect-player-question-title"))
                    assertTrue(host.imports.isEmpty())
                    assertFalse(frame.button("detect-result-next").isEnabled)
                    frame.button("detect-near-player-1").doClick()                    // Anna at the near end: no swap
                    assertTrue(host.imports.isEmpty())
                    assertEquals(PlayerQuestion.title(PlayerQuestion.Part(2, 2, 300.0)), text(frame, "detect-player-question-title"))
                }
                // The project keeps the answer so far
                assertEquals(listOf(PendingPlayers.PendingAnswer(0, false)), PendingPlayers.read(root.project)?.answers)
            }
            // The app closes before the second answer: the next open asks the second question again
            val again = FakeEngine(advancedLevel = FakeLevel())
            wizard(root, again, host) { wizard, frame ->
                edt {
                    assertEquals(RoughWizard.Step.RESULT, wizard.step)
                    assertEquals(PlayerQuestion.title(PlayerQuestion.Part(2, 2, 300.0)), text(frame, "detect-player-question-title"))
                    assertTrue(host.imports.isEmpty())
                    frame.button("detect-near-player-2").doClick()                    // after the change: Bea at the near end
                }
                edt {
                    // All answers: the import, with the answer of each look
                    assertEquals(1, host.imports.size)
                    assertFalse(host.imports.single().third)
                    assertEquals(listOf<List<Boolean>?>(listOf(false, true)), host.lookSwaps)
                    assertNull(PendingPlayers.read(root.project))
                    assertNull(frame.find("detect-identify"))
                    assertTrue(frame.button("detect-result-next").isEnabled)
                }
            }
            // The free app reads the Advanced result as Basic: no question, the import at once
            System.setProperty(org.litvin.shared.util.Edition.PROPERTY, "false")
            val free = Host(root.project, root.video)
            val basic = FakeEngine()
            wizard(root, basic, free) { wizard, _ ->
                edt {
                    basic.publish(DetectState.Finished(root.project, file))
                    wizard.restart()
                }
                edt { assertEquals(listOf(false), free.imports.map { it.third }) }
            }
        } finally {
            if (paid == null) System.clearProperty(org.litvin.shared.util.Edition.PROPERTY) else System.setProperty(org.litvin.shared.util.Edition.PROPERTY, paid)
        }
    }

    @Test
    fun `the players step after the match range writes the names and the colors into the project (A197 item 21)`() = withRoot { root ->
        val host = Host(root.project, root.video)
        wizard(root, FakeEngine(), host) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
                assertEquals("Players and settings", wizard.steps.labels[wizard.steps.current])
                val p1 = frame.find("detect-player-1-name") as javax.swing.JTextField
                val p2 = frame.find("detect-player-2-name") as javax.swing.JTextField
                assertEquals("Anna", p1.text)
                assertEquals("Bea", p2.text)
                assertNotNull(frame.find("detect-player-1-color"))
                assertNotNull(frame.find("detect-player-2-color"))
                assertNull(frame.find("detect-colors-status"))                      // no shirt check in the release
                assertNull(frame.find("detect-score-row-1-p1"))                     // no final score field
                p1.text = "  Kim "
                frame.button("detect-back").doClick()                               // Back keeps the typed name
                assertEquals(RoughWizard.Step.RANGE, wizard.step)
                frame.button("detect-next").doClick()
                assertEquals("  Kim ", (frame.find("detect-player-1-name") as javax.swing.JTextField).text)
                p2.text = " "                                                       // a blank name keeps the project name
                assertTrue(host.saved.isEmpty())
                frame.button("detect-format-0").doClick()
                frame.button("detect-start").doClick()
                assertEquals(RoughWizard.Step.PROGRESS, wizard.step)
                val value = host.saved.single()
                assertEquals("Kim", value.p1Name)
                assertEquals("Bea", value.p2Name)
                assertEquals(host.players.p1Color, value.p1Color)
                assertEquals(host.players.p2Color, value.p2Color)
                assertNull(value.finalScore)
            }
        }
    }

    @Test
    fun `team names do not choose doubles, and a saved choice of the project shows selected (the user, 2026-12-14)`() = withRoot { root ->
        val host = Host(root.project, root.video).apply { players = ScorePlayers("Dima / Yana", "Ann / Bea") }
        root.saved = DetectSettings(format = "doubles")                                  // an old app settings file with a format
        wizard(root, FakeEngine(), host) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                assertNull((frame.find("detect-format") as FormatChoice).selected)   // team names: still no choice
                assertFalse(frame.button("detect-start").isEnabled)
                assertNull(wizard.currentSettings().format)                         // the old loaded format does not reach the run
            }
        }
        org.litvin.autodetect.MatchFormatChoice.write(root.project, "doubles")
        wizard(root, FakeEngine(), host) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                assertEquals("doubles", (frame.find("detect-format") as FormatChoice).selected)
                assertTrue(frame.button("detect-start").isEnabled)
                assertEquals("doubles", wizard.currentSettings().format)
                frame.button("detect-format-0").doClick()                           // the user changes it
                frame.button("detect-start").doClick()
                assertEquals("singles", org.litvin.autodetect.MatchFormatChoice.read(root.project))
            }
        }
    }

    @Test
    fun `the Result step shows the format that the run found, and warns only when it is not the chosen format`() {
        val doubles = org.litvin.autodetect.ResultFormat(chosen = "doubles", seen = "doubles", share = 0.9, rows = 20)
        assertEquals("Doubles: confirmed by the detection", WizardPages.resultFormatLine(doubles))
        assertNull(WizardPages.resultMismatchText(doubles))                          // a match: no warning
        assertEquals("The detection found singles", WizardPages.resultFormatLine(doubles.copy(seen = "singles")))
        assertEquals(
            "You chose doubles, but the video looks like singles. The serve sides and the score checks may be wrong. " +
                "Run the detection again as singles to improve the precision.",
            WizardPages.resultMismatchText(doubles.copy(seen = "singles")),
        )
        assertNull(WizardPages.resultFormatLine(doubles.copy(seen = null)))          // not known: nothing
        assertNull(WizardPages.resultMismatchText(doubles.copy(seen = null)))
        assertNull(WizardPages.resultFormatLine(null))
    }

    @Test
    fun `a project of several files runs on all files with their timeline places, and a missing file blocks Start (A197 item 29)`() = withRoot { root ->
        val engine = FakeEngine(estimate = 120.0, supportsSeveralFiles = true)
        val host = Host(root.project, video = null)
        val second = File(root.root, "match-2.mp4").apply { writeBytes(ByteArray(2048) { (it % 13).toByte() }) }
        host.joined = org.litvin.autodetect.DetectVideo.ofFiles(listOf(root.video to 300_000L, second to 200_000L))
        wizard(root, engine, host) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                frame.button("detect-format-0").doClick()
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
            }
            val until = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < until) {
                var done = false
                edt { done = wizard.runSeconds != null }
                if (done) break
                Thread.sleep(20)
            }
            edt {
                assertEquals(120.0, wizard.runSeconds)                              // the estimate of all files
                // A missing file: Start says which file, and no run starts
                second.renameTo(File(root.root, "away.mp4"))
                frame.button("detect-start").doClick()
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
                assertTrue(engine.starts.isEmpty())
                assertTrue(labels(frame).any { it == "A video file of the project is missing: match-2.mp4." }, "${labels(frame)}")
                File(root.root, "away.mp4").renameTo(second)
                frame.button("detect-start").doClick()
                assertEquals(RoughWizard.Step.PROGRESS, wizard.step)
                val video = engine.videos.single()
                assertEquals(listOf(0L, 300_000L), video.parts.map { it.offsetMs })
                assertEquals(listOf(root.video, second), video.files)
                // The work folder comes from the ordered list of files
                assertEquals(VideoIdentity.workName(root.project, video), engine.starts.single().first)
                assertNotEquals(VideoIdentity.workName(root.project, root.video), engine.starts.single().first)
                // The progress says which file the run reads
                engine.publish(DetectState.Running(root.project, DetectStage.IMAGE, 0.2, videoSeconds = 500.0, ballPass = false, fileNumber = 2, fileCount = 2))
            }
            edt { assertTrue(text(frame, "detect-step").endsWith(" · file 2 of 2"), text(frame, "detect-step")) }
        }
    }

    @Test
    fun `the start runs Basic Rough on the engine, and the result adds the points with no player question`() = withRoot { root ->
        val engine = FakeEngine()
        val host = Host(root.project, root.video)
        wizard(root, engine, host) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                frame.button("detect-format-0").doClick()                           // Singles
                frame.button("detect-start").doClick()
                assertEquals(RoughWizard.Step.PROGRESS, wizard.step)
                assertEquals(1, engine.starts.size)
                val (workName, settings, range) = engine.starts.single()
                assertEquals(VideoIdentity.workName(root.project, root.video), workName)
                assertEquals(DetectMode.ROUGH, settings.effectiveMode)
                assertEquals("singles", settings.format)                            // only the choice of the user
                assertFalse(org.litvin.autodetect.rough.OnnxRoughRunner.serveInputOf(settings).doubles)
                assertNull(range)
                assertEquals(setOf("detect-stop", "detect-tips-previous", "detect-tips-next"), buttons(frame))   // and the buttons of the filming tips
                // S6, the Detect tab: no "Close and continue". The load note says that the other tabs are locked until the run ends (the user, 2026-12-17)
                assertEquals(tr("detect.tab.runNote"), text(frame, "detect-callout-second"))
            }
            // The same result asks the player question in the lab wizard (a rally with the near end). The run saw doubles.
            val file = root.result(
                """{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true}],""" +
                    """ "format": {"chosen": "singles", "seen": "doubles", "share": 0.8, "rows": 12}}""",
            )
            edt { engine.publish(DetectState.Finished(root.project, file)) }
            edt { }
            assertEquals(1, host.imports.size)
            assertFalse(host.imports.single().third)
            assertEquals(listOf<List<Boolean>?>(null), host.lookSwaps)
            assertEquals(1, engine.resets)
            edt { }
            // A197 item 13: the Result step first; the review opens only with Next
            assertEquals(0, host.reviews)
            edt {
                assertEquals(RoughWizard.Step.RESULT, wizard.step)
                assertEquals(4, wizard.steps.current)
                assertEquals("Result", wizard.steps.labels[4])
                assertEquals("The detection is finished. It found 1 point.", text(frame, "detect-result-title"))
                assertNotNull(frame.find("detect-result-step3"))
                assertNotNull(frame.find("detect-result-limits"))                   // A197 item 16
                assertEquals(
                    "The detection can miss some points, and it can add some false points. If you care " +
                        "about consistent rallies and a correct score, make sure to double-check the detected points.",
                    WizardPages.resultLimitsText(),
                )
                // The user (2026-12-14): the format that the run found, and a warning, because the user chose singles
                assertEquals("The detection found doubles", text(frame, "detect-result-format"))
                assertNotNull(frame.find("detect-result-mismatch"))
                assertEquals("singles", host.imports.single().second.format)        // the run does not change the choice
                assertEquals("singles", org.litvin.autodetect.MatchFormatChoice.read(root.project))
                // Option B (the user, 2026-12-16): the format warning has "Change settings and start over"
                assertEquals(setOf("detect-reset", "detect-start-over", "detect-result-next"), buttons(frame))
                frame.setSize(1200, 800)
                snapshot(frame, "a197-rough-5-result")
                frame.button("detect-result-next").doClick()
            }
            edt { }
            assertEquals(1, host.reviews)
            // S6: the review shows in the Detect tab, so the wizard stays (the tab shows it again after the review)
            assertEquals(RoughWizard.Step.RESULT, wizard.step)
        }
    }

    @Test
    fun `B-87 - an added run with an almost empty result asks for the window with the found points, and a good run whose points the import skips does not`() = withRoot { root ->
        val before = PoorDetectionAsk.open
        val asked = ArrayList<PoorDetection.Facts>()
        try {
            PoorDetectionAsk.open = { asked += it; true }
            fun run(rallies: Int, plan: ImportPlan, stamp: String) {
                val engine = FakeEngine()
                val host = Host(root.project, root.video).apply { this.plan = plan }
                wizard(root, engine, host) { wizard, frame ->
                    edt {
                        wizard.show(RoughWizard.Step.RANGE)
                        frame.button("detect-next").doClick()
                        frame.button("detect-format-0").doClick()
                        frame.button("detect-start").doClick()
                    }
                    // The import of the host: the record of the run (the real import writes it)
                    org.litvin.autodetect.DetectJson.mapper.writeValue(
                        File(File(root.project, DetectImport.FOLDER).apply { mkdirs() }, "import-$stamp.json"),
                        org.litvin.autodetect.ImportRecord(stamp, "result-$stamp.json", DetectSettings(), plan.rows),
                    )
                    // One rally each 60 s in 1 h of video
                    val list = (0 until rallies).joinToString(",") { "{\"start\": ${it * 60 + 5}.0, \"end\": ${it * 60 + 15}.0}" }
                    val file = root.result("{\"videoSeconds\": 3600, \"rallies\": [$list]}")
                    edt { engine.publish(DetectState.Finished(root.project, file)) }
                    edt { }
                    assertEquals(1, host.imports.size)
                }
            }
            // 5 points in 1 h: poor; the window gets the found points and the length of the video
            run(5, ImportPlan(listOf(auto("a", 10_000)), emptyMap(), emptyMap(), listOf(ImportRow(0, pointId = "a"))), "20261223-100000")
            assertEquals(listOf(PoorDetection.Facts(PoorDetection.Moment.DETECTED, 5, 3600)), asked)
            assertTrue(PoorDetectionAsk.asked(root.project, "import-20261223-100000.json"))
            // A second run of 60 points: the project has a point at each rally, so the import adds none: no window
            run(60, ImportPlan(emptyList(), emptyMap(), emptyMap(), emptyList()), "20261223-110000")
            assertEquals(1, asked.size)
            assertEquals("import-20261223-110000.json", PoorDetectionRecord.read(root.project)?.importFile)
            assertFalse(PoorDetectionAsk.asked(root.project, "import-20261223-110000.json"))
        } finally {
            PoorDetectionAsk.open = before
        }
    }

    @Test
    fun `Detect points comes back to the Result step while no point of the added run is reviewed (A197)`() = withRoot { root ->
        val engine = FakeEngine()
        val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0}, {"start": 30.0, "end": 40.0}]}""")
        File(root.project, DetectImport.FOLDER).resolve("import-20261213-010203.json")
            .writeText("""{"created": "2026-12-13", "resultFile": "${file.name}", "settings": {}, "rows": []}""")
        val host = Host(root.project, root.video).apply { points = listOf(auto("a", 10_000), auto("b", 30_000)) }
        wizard(root, engine, host) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.RESULT, wizard.step)
                assertEquals("The detection is finished. It found 2 points.", text(frame, "detect-result-title"))
                assertNull(frame.find("detect-result-format"))                      // a result of before: no format line
                assertNull(frame.find("detect-result-mismatch"))
                // S6, the Detect tab: no Close. The user goes to another tab, and the tab comes back to this page.
                assertNull(frame.find("detect-close"))
            }
            assertEquals(0, host.reviews)
            assertTrue(host.imports.isEmpty())                                      // the points are already there
        }
        // A197 item 18: "Erase and start over" on the Result page removes the run and goes back to the first step
        wizard(root, engine, host) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.RESULT, wizard.step)
                frame.button("detect-reset").doClick()
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
                assertFalse(File(root.project, DetectImport.FOLDER).exists())
            }
        }
        root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0}, {"start": 30.0, "end": 40.0}]}""")
        // After the first reviewed point: step 0 with "Continue review" and "Erase and start over", as before
        host.points = listOf(auto("a", 10_000).let { it.copy(auto = it.auto!!.copy(checked = true)) }, auto("b", 30_000))
        wizard(root, engine, host) { wizard, _ -> edt { assertEquals(RoughWizard.Step.EARLIER, wizard.step) } }
    }

    @Test
    fun `a project of another sport shows only the way to its review, and no run can start (the author, 2026-12-27)`() = withRoot { root ->
        val engine = FakeEngine()
        val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0}, {"start": 30.0, "end": 40.0}]}""")
        val record = File(root.project, DetectImport.FOLDER).resolve("import-20261213-010203.json")
        record.writeText("""{"created": "2026-12-13", "resultFile": "${file.name}", "settings": {}, "rows": []}""")
        fun checked(p: PointV1) = p.copy(auto = p.auto!!.copy(checked = true))
        val a = auto("a", 10_000)
        val b = auto("b", 30_000)
        val host = Host(root.project, root.video).apply { sport = org.litvin.scoring.Sport.PADEL }

        fun step0(points: List<PointV1>, expected: Set<String>, block: (RoughWizard, JFrame) -> Unit = { _, _ -> }) {
            host.points = points
            wizard(root, engine, host) { wizard, frame ->
                edt {
                    assertEquals(RoughWizard.Step.EARLIER, wizard.step)
                    // No erase, no start over, no "Continue the run"
                    assertEquals(expected, buttons(frame))
                    assertEquals(tr("detect.wiz.onlyTennis"), text(frame, "detect-foot-note"))
                    block(wizard, frame)
                }
            }
        }
        val review = setOf("detect-earlier-review-open")
        // No point reviewed yet: not the Result page, because it offers a new run
        var opened = 0
        step0(listOf(a, b), review) { wizard, frame ->
            wizard.onReview = { opened++ }
            frame.setSize(1200, 800)
            snapshot(frame, "tennis-only-0-review")
            frame.button("detect-earlier-review-open").doClick()
        }
        assertEquals(1, opened)
        step0(listOf(checked(a), b), review)
        step0(listOf(checked(a), checked(b)), review)
        // The last run stopped: the page still goes to the review, with no "Continue the run"
        File(root.work.apply { mkdirs() }, "run.log").writeText("@stage media skip\n@stage image start\n")
        step0(listOf(checked(a), b), review)
        root.work.deleteRecursively()
        // The files of the run are gone: the points are still there
        File(root.project, DetectImport.FOLDER).deleteRecursively()
        step0(listOf(checked(a), b), review) { wizard, frame ->
            // The last check: also a start that comes past the pages does not run
            wizard.show(RoughWizard.Step.PLAYERS)
            frame.button("detect-format-0").doClick()
            frame.button("detect-start").doClick()
            assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
            assertTrue(tr("detect.wiz.onlyTennis") in labels(frame), "${labels(frame)}")
        }
        assertTrue(engine.starts.isEmpty())
        // A finished result that is not in the project: the user can still add it, and step 0 shows after it
        root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0}]}""")
        step0(emptyList(), setOf("detect-use-result")) { wizard, frame ->
            host.points = listOf(a)
            record.writeText("""{"created": "2026-12-13", "resultFile": "${file.name}", "settings": {}, "rows": []}""")
            frame.button("detect-use-result").doClick()
            assertEquals(1, host.imports.size)
            assertEquals(RoughWizard.Step.EARLIER, wizard.step)
            assertEquals(review, buttons(frame))
        }
        // The same project as tennis has the Result page with the new run
        host.sport = org.litvin.scoring.Sport.TENNIS
        wizard(root, engine, host) { wizard, _ -> edt { assertEquals(RoughWizard.Step.RESULT, wizard.step) } }
    }

    @Test
    fun `the release wizard shows the detection, a failed run and an earlier run`() = withRoot { root ->
        val engine = FakeEngine()
        engine.state = DetectState.Running(root.project, DetectStage.IMAGE, 0.4, System.currentTimeMillis() - 60_000, videoSeconds = 600.0, ballPass = false)
        wizard(root, engine) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.PROGRESS, wizard.step)
                assertEquals(3, wizard.steps.current)
                assertNotNull(frame.find("detect-load"))                            // A197 item 24: the load strip
                frame.setSize(1200, 800)
                snapshot(frame, "rough-4-detection")
                engine.publish(DetectState.Failed(root.project, "Out of memory", null))
            }
            edt {
                assertEquals(RoughWizard.Step.FAILED, wizard.step)
                assertEquals(3, wizard.steps.crossed)
                // The user (2026-12-16): a way back to change the settings, next to "Try again"
                assertEquals(setOf("detect-send-report", "detect-start-over", "detect-try-again"), buttons(frame))
                frame.button("detect-start-over").doClick()
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
                assertEquals(1, engine.resets)
                assertTrue(engine.starts.isEmpty())
            }
        }
        engine.state = DetectState.Idle
        File(root.work.apply { mkdirs() }, "run.log").writeText("@stage media skip\n@stage audio skip\n@stage image start\n@progress image 0.5\n")
        wizard(root, engine) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.EARLIER, wizard.step)
                assertEquals(0, wizard.steps.firstNumber)
                frame.setSize(1200, 800)
                snapshot(frame, "rough-0-earlier")
                frame.button("detect-reset").doClick()                          // erase and start over
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
                assertFalse(root.work.exists())
            }
        }
    }

    @Test
    fun `a failed import ends on the failed page, and Try again adds the points again (S5)`() = withRoot { root ->
        val engine = FakeEngine()
        val host = Host(root.project, root.video).apply { plan = null }       // the host showed the error
        wizard(root, engine, host) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                frame.button("detect-format-0").doClick()
                frame.button("detect-start").doClick()
                assertEquals(RoughWizard.Step.PROGRESS, wizard.step)
            }
            val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0}]}""")
            edt { engine.publish(DetectState.Finished(root.project, file)) }
            edt {
                assertEquals(1, host.imports.size)
                assertEquals(RoughWizard.Step.FAILED, wizard.step)                 // not the progress with no next step
                assertEquals(tr("detect.wiz.importFailed"), text(frame, "detect-failed-error"))
                assertEquals(tr("detect.wiz.failed.importNote"), text(frame, "detect-failed-note"))
                assertEquals(setOf("detect-send-report", "detect-start-over", "detect-try-again"), buttons(frame) - "detect-close")
                host.plan = ImportPlan(listOf(auto("a", 10_000)), emptyMap(), emptyMap(), listOf(ImportRow(0, pointId = "a")))
                frame.button("detect-try-again").doClick()                         // the import works now
                assertEquals(2, host.imports.size)
                assertEquals(RoughWizard.Step.RESULT, wizard.step)
                assertEquals(1, engine.starts.size)                                 // no new run
            }
        }
    }

    @Test
    fun `a result of another video ends on the failed page with only start over (S5)`() = withRoot { root ->
        val engine = FakeEngine()
        val host = Host(root.project, root.video)
        wizard(root, engine, host) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                frame.button("detect-next").doClick()
                frame.button("detect-format-0").doClick()
                frame.button("detect-start").doClick()
            }
            val file = root.result("""{"videoSeconds": 600, "video": "other.mp4", "rallies": []}""")
            edt { engine.publish(DetectState.Finished(root.project, file)) }
            edt {
                assertTrue(host.imports.isEmpty())
                assertEquals(RoughWizard.Step.FAILED, wizard.step)
                assertEquals(tr("detect.wiz.failed.importNoteOver"), text(frame, "detect-failed-note"))
                assertEquals(setOf("detect-send-report", "detect-start-over"), buttons(frame) - "detect-close")
                frame.button("detect-start-over").doClick()
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
            }
        }
    }

    @Test
    fun `a run on a range shorter than the minimum has no Try again or Continue, only start over (the user, 2026-12-16)`() = withRoot { root ->
        val engine = FakeEngine()
        val work = root.work.apply { mkdirs() }
        File(work, "run.log").writeText("@stage media skip\n@error The match range 12.433 s to 20.542 s is shorter than 10 s (the video has 806 s).\n")
        File(work, "settings.json").writeText("{\n  \"range\" : [ 12.433, 20.542 ]\n}")
        engine.state = DetectState.Running(root.project, DetectStage.MEDIA, 0.0, System.currentTimeMillis(), videoSeconds = 8.0, ballPass = false)
        wizard(root, engine) { wizard, frame ->
            edt { engine.publish(DetectState.Failed(root.project, "The match range is shorter than 10 s", File(work, "run.log"))) }
            edt {
                assertEquals(RoughWizard.Step.FAILED, wizard.step)
                assertEquals(setOf("detect-send-report", "detect-start-over"), buttons(frame))
                assertEquals(tr("detect.wiz.failed.rangeNote", "seconds" to 10), text(frame, "detect-failed-note"))
                frame.button("detect-start-over").doClick()
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
            }
        }
        engine.state = DetectState.Idle
        wizard(root, engine) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.EARLIER, wizard.step)
                assertNull(frame.find("detect-continue"))
                frame.button("detect-start-over").doClick()
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
                assertTrue(engine.starts.isEmpty())
                assertTrue(work.exists())                                       // start over erases nothing
            }
        }
    }

    /**
     * The user (2026-12-23): Space on the match range step opened the Projects tab, because the removed Next button gave
     * the focus to the sidebar; after the return to the tab, Space did nothing. The test needs a window with the focus.
     */
    @Test
    fun `Space plays the video of the match range step after Next and after a return to the tab`() = withRoot { root ->
        val host = Host(root.project, root.video)
        val players = mutableListOf<FakeMediaPlayer>()
        host.range = { RangeVideo(FakeMediaPlayer(600_000L).also { players += it }, root.video, 600_000L, null) }
        wizard(root, FakeEngine(), host) { wizard, _ ->
            var sidebarClicks = 0
            val sidebar = JButton("Projects").apply { addActionListener { sidebarClicks++ } }
            lateinit var window: JFrame
            fun owner(): Component? = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
            fun until(what: () -> Boolean): Boolean {
                val end = System.nanoTime() + 3_000_000_000L
                while (System.nanoTime() < end) {
                    var ok = false
                    edt { ok = what() }
                    if (ok) return true
                    Thread.sleep(20)
                }
                return false
            }
            fun space() = edt {
                val target = assertNotNull(owner(), "a focus owner")
                for (id in listOf(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.KEY_RELEASED)) {
                    target.dispatchEvent(java.awt.event.KeyEvent(target, id, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_SPACE, ' '))
                }
            }
            try {
                edt {
                    wizard.show(RoughWizard.Step.NOTICE)
                    window = JFrame().apply {
                        layout = java.awt.BorderLayout()
                        add(sidebar, java.awt.BorderLayout.WEST)
                        add(wizard.view, java.awt.BorderLayout.CENTER)
                        setSize(1200, 800)
                        isVisible = true
                    }
                }
                org.junit.jupiter.api.Assumptions.assumeTrue(until { window.isFocused }, "the test window has the focus")
                edt { window.button("detect-next").requestFocusInWindow() }
                assertTrue(until { owner() === window.button("detect-next") })

                edt { window.button("detect-next").doClick() }
                assertEquals(RoughWizard.Step.RANGE, wizard.step)
                assertTrue(until { owner() === wizard.view }, "the focus owner after Next: ${owner()?.name}")
                space()
                assertEquals(org.litvin.media.PlayerStatus.PLAYING, players.last().status())
                assertEquals(0, sidebarClicks)

                edt { sidebar.requestFocusInWindow() }
                assertTrue(until { owner() === sidebar })
                edt { wizard.hidden(); wizard.shown() }
                assertTrue(until { owner() === wizard.view }, "the focus owner after the return: ${owner()?.name}")
                space()
                assertEquals(org.litvin.media.PlayerStatus.PLAYING, players.last().status())
                assertEquals(0, sidebarClicks)
            } finally {
                edt { window.dispose() }
            }
        }
    }

    @Test
    fun `the match range step has no Next while the range is shorter than the minimum of the runner`() = withRoot { root ->
        val engine = FakeEngine()
        val host = Host(root.project, root.video)
        host.range = { RangeVideo(FakeMediaPlayer(806_000L), root.video, 806_000L, TrimRange(12_433, 20_542)) }
        wizard(root, engine, host) { wizard, frame ->
            edt {
                wizard.show(RoughWizard.Step.RANGE)
                val next = frame.button("detect-next")
                assertFalse(next.isEnabled)
                assertEquals(tr("detect.range.tooShort", "seconds" to OnnxRoughRunner.MIN_RANGE_SECONDS), next.toolTipText)
                assertTrue(frame.find("detect-range-short")!!.isVisible)
                next.doClick()
                assertEquals(RoughWizard.Step.RANGE, wizard.step)
                // A longer range: Next works again
                wizard.rangeStep!!.setEnd(org.litvin.ui.commons.TrimEnd.END, 30_000)
                assertTrue(next.isEnabled)
                assertFalse(frame.find("detect-range-short")!!.isVisible)
                next.doClick()
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
                assertEquals(MatchRangeChoice.Range(TrimRange(12_433, 30_000)), wizard.choice)
            }
        }
    }

    @Test
    fun `Continue of a stopped run asks singles or doubles first when the project has no choice, and the run gets that choice`() = withRoot { root ->
        val engine = FakeEngine()
        File(root.work.apply { mkdirs() }, "run.log").writeText("@stage media skip\n@stage audio skip\n@stage image start\n")
        wizard(root, engine) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.EARLIER, wizard.step)
                frame.button("detect-continue").doClick()                       // a stopped run of before: no saved choice
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
                assertTrue(engine.starts.isEmpty())
                assertFalse(frame.button("detect-start").isEnabled)
                frame.button("detect-format-1").doClick()                       // Doubles
                frame.button("detect-start").doClick()                          // the run continues
                assertEquals("doubles", engine.starts.single().second.format)
                assertTrue(org.litvin.autodetect.rough.OnnxRoughRunner.serveInputOf(engine.starts.single().second).doubles)
            }
        }
        engine.state = DetectState.Idle
        org.litvin.autodetect.MatchFormatChoice.write(root.project, "singles")
        wizard(root, engine) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.EARLIER, wizard.step)
                frame.button("detect-continue").doClick()                       // the saved choice: no question
                assertEquals("singles", engine.starts.last().second.format)
                assertEquals(2, engine.starts.size)
            }
        }
    }

    @Test
    fun `no run starts while an export runs or waits, and the start buttons come back on the same page (the user, 2026-12-17)`() = withRoot { root ->
        val engine = FakeEngine()
        val work = root.work.apply { mkdirs() }
        File(work, "run.log").writeText("@stage media skip\n@stage audio skip\n@stage image start\n")
        org.litvin.autodetect.MatchFormatChoice.write(root.project, "singles")
        var exportOpens = 0
        // Step 0: "Continue the run" of a stopped run
        wizard(root, engine) { wizard, frame ->
            edt {
                wizard.onOpenExport = { exportOpens++ }
                assertEquals(RoughWizard.Step.EARLIER, wizard.step)
                wizard.exportsBusy = true
                assertFalse(frame.button("detect-continue").isEnabled)
                assertEquals(tr("detect.exportsBusy.note"), text(frame, "detect-foot-note"))
                frame.button("detect-continue").doClick()
                assertTrue(engine.starts.isEmpty())
                wizard.exportsBusy = false
                assertTrue(frame.button("detect-continue").isEnabled)
                assertNull(frame.find("detect-open-export"))
            }
        }
        // Step 3: "Start detection", with the note and "Open Export"
        wizard(root, engine) { wizard, frame ->
            edt {
                wizard.onOpenExport = { exportOpens++ }
                wizard.show(RoughWizard.Step.PLAYERS)
                assertTrue(frame.button("detect-start").isEnabled)
                wizard.exportsBusy = true
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
                assertFalse(frame.button("detect-start").isEnabled)
                assertEquals(tr("detect.exportsBusy.note"), text(frame, "detect-foot-note"))
                frame.button("detect-open-export").doClick()
            }
            edt { assertEquals(1, exportOpens) }
            edt {
                wizard.exportsBusy = false                                       // the queue is empty: no page change
                assertEquals(RoughWizard.Step.PLAYERS, wizard.step)
                assertTrue(frame.button("detect-start").isEnabled)
                assertNull(frame.find("detect-open-export"))
                assertTrue(engine.starts.isEmpty())
            }
        }
        // A failed run: "Try again"
        engine.state = DetectState.Running(root.project, DetectStage.IMAGE, 0.2, System.currentTimeMillis(), videoSeconds = 600.0, ballPass = false)
        wizard(root, engine) { wizard, frame ->
            edt {
                engine.publish(DetectState.Failed(root.project, "The disk is full", File(work, "run.log")))
            }
            edt {
                assertEquals(RoughWizard.Step.FAILED, wizard.step)
                wizard.exportsBusy = true
                assertFalse(frame.button("detect-try-again").isEnabled)
                assertEquals(tr("detect.exportsBusy.note"), text(frame, "detect-foot-note"))
                frame.button("detect-try-again").doClick()
                assertTrue(engine.starts.isEmpty())
                wizard.exportsBusy = false
                assertTrue(frame.button("detect-try-again").isEnabled)
                frame.button("detect-try-again").doClick()
                assertEquals(1, engine.starts.size)
            }
        }
    }

    @Test
    fun `Send a report shows on the page of an error and gives the masked failure, and not after a stop (B-87)`() = withRoot { root ->
        val before = PoorDetectionAsk.report
        val reports = ArrayList<PoorDetection.Failure>()
        PoorDetectionAsk.report = { reports += it }
        try {
            val log = File(root.work.apply { mkdirs() }, "run.log")
            log.writeText("@stage media start\n@error bad-video ${root.video.name}\n")
            for (message in listOf("bad-video ${root.video.name}", null)) {
                val engine = FakeEngine()
                engine.state = DetectState.Running(root.project, DetectStage.MEDIA, 0.2, System.currentTimeMillis(), videoSeconds = 600.0, ballPass = false)
                wizard(root, engine) { wizard, frame ->
                    edt { engine.publish(DetectState.Failed(root.project, message, log, listOf(root.video))) }
                    edt {
                        assertEquals(RoughWizard.Step.FAILED, wizard.step)
                        // One filled lime button on the page: with the card, "Try again" has only the lime border
                        val again = frame.button("detect-try-again") as UiButton
                        if (message == null) {
                            assertNull(frame.find("detect-report"))
                            assertNull(frame.find("detect-send-report"))
                            assertEquals(UiButton.Kind.LIME, again.kind)
                        } else {
                            assertEquals(UiButton.Kind.LIME, (frame.button("detect-send-report") as UiButton).kind)
                            assertEquals(UiButton.Kind.LIME_OUTLINE, again.kind)
                            assertEquals(tr("detect.wiz.report.title"), text(frame, "detect-report-title"))
                            assertNotNull(frame.find("author-portrait"))
                            // The card is above "What happened"
                            assertEquals(listOf("detect-failed-stages", "detect-report-card", "detect-failed-facts"),
                                (frame.find("detect-failed") as Container).components.map { it.name })
                            frame.button("detect-send-report").doClick()
                        }
                    }
                }
            }
            val failure = reports.single()
            val masked = "<video>.${root.video.extension}"
            assertTrue(root.video.name in failure.shown)
            assertEquals("bad-video $masked\n\nOn the screen: " + tr("detect.error.badVideo", "file" to masked), failure.error)
            assertEquals("run.log:\n@stage media start\n@error bad-video $masked\n", failure.log)
        } finally {
            PoorDetectionAsk.report = before
        }
    }

    @Test
    fun `the card says thank you only for the failure whose report is on the server, and a new failure asks again (B-87)`() = withRoot { root ->
        val before = PoorDetectionAsk.report
        val reports = ArrayList<PoorDetection.Failure>()
        PoorDetectionAsk.report = { reports += it }                                 // the window: open, and closed with no Send
        val engine = FakeEngine()
        val host = Host(root.project, root.video).apply { plan = null }
        fun running() = DetectState.Running(root.project, DetectStage.MEDIA, 0.2, System.currentTimeMillis(), videoSeconds = 600.0, ballPass = false)
        fun failed() = DetectState.Failed(root.project, "memory", null, listOf(root.video))
        engine.state = running()
        try {
            wizard(root, engine, host) { wizard, frame ->
                fun asks() = assertEquals(tr("detect.wiz.report.title"), text(frame, "detect-report-title"))
                edt { engine.publish(failed()) }
                edt {
                    frame.button("detect-send-report").doClick()
                    asks()
                    PoorDetectionAsk.sent(null)                                     // the report of a window with no failure
                    PoorDetectionAsk.sent(failed())                                 // an equal failure, but another one
                    asks()
                    PoorDetectionAsk.sent(reports.single().copy(count = 2).source)
                    assertEquals(tr("detect.wiz.report.thanks"), text(frame, "detect-report-title"))
                    assertNull(frame.find("detect-send-report"))
                    assertNull(frame.find("detect-report-text"))
                    wizard.show(RoughWizard.Step.FAILED)                            // the page again: the same failure
                    assertEquals(tr("detect.wiz.report.thanks"), text(frame, "detect-report-title"))
                    engine.publish(running())
                    wizard.show(RoughWizard.Step.PROGRESS)
                }
                edt { engine.publish(failed()) }
                edt {
                    asks()
                    // A failed import, and the same import that fails again: two failures
                    engine.publish(running())
                    wizard.show(RoughWizard.Step.PROGRESS)
                }
                val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0}]}""")
                edt { engine.publish(DetectState.Finished(root.project, file)) }
                edt {
                    assertEquals(tr("detect.wiz.importFailed"), text(frame, "detect-failed-error"))
                    asks()
                    frame.button("detect-send-report").doClick()
                    PoorDetectionAsk.sent(reports.last().source)
                    assertEquals(tr("detect.wiz.report.thanks"), text(frame, "detect-report-title"))
                    frame.button("detect-try-again").doClick()
                    asks()
                }
            }
        } finally {
            PoorDetectionAsk.report = before
        }
    }

    @Test
    fun `an import with no new point ends at the page that tells why`() = withRoot { root ->
        val engine = FakeEngine()
        val host = Host(root.project, root.video).apply { plan = ImportPlan(emptyList(), emptyMap(), emptyMap(), emptyList()) }
        val file = root.result("""{"videoSeconds": 600, "rallies": []}""")
        engine.state = DetectState.Finished(root.project, file)
        wizard(root, engine, host) { wizard, frame ->
            edt {
                assertEquals(RoughWizard.Step.NO_POINTS, wizard.step)
                assertNotNull(frame.find("detect-no-points"))
                assertEquals(wizard.steps.labels.size - 2, wizard.steps.current)   // at the Result item (A197)
            }
        }
    }

    /** The texts of all labels of the window. */
    private fun labels(c: Container): List<String> =
        c.components.flatMap { child -> listOfNotNull((child as? JLabel)?.text) + ((child as? Container)?.let(::labels) ?: emptyList()) }

    private fun text(frame: JFrame, name: String): String = when (val c = frame.find(name)) {
        is WrapText -> c.text
        is JLabel -> c.text
        else -> error("no text $name")
    }

    private fun snapshot(frame: JFrame, name: String) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        val component = frame.contentPane
        frame.validate()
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

    /** The card of the step that the wizard shows. */
    private fun shownCard(frame: JFrame): FocusCard {
        fun shown(c: Component): Boolean = generateSequence(c) { it.parent }.takeWhile { it !is javax.swing.JRootPane }.all { it.isVisible }
        fun walk(c: Container): FocusCard? {
            for (child in c.components) {
                if (child is FocusCard && shown(child) && child.width > 0) return child
                if (child is Container) walk(child)?.let { return it }
            }
            return null
        }
        return assertNotNull(walk(frame.contentPane))
    }

    private fun buttons(frame: JFrame): Set<String> {
        val out = HashSet<String>()
        fun walk(c: Container): Unit = c.components.forEach { child ->
            if (child is JButton && child.isVisible && child.name?.startsWith("detect-") == true) out += child.name
            if (child is Container) walk(child)
        }
        walk(frame.contentPane)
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
        fun auto(id: String, startMs: Int) = PointV1(id = id, startMs = startMs, endMs = startMs + 5_000, auto = AutoMarkV1(AutoKind.RALLY, null, false))
    }
}
