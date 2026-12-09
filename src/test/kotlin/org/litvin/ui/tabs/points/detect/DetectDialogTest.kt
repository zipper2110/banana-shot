package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.adjustments.CropRect
import org.litvin.adjustments.GeometryPlan
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectOverlayData
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.RallyView
import org.litvin.ui.commons.Palette
import org.litvin.media.OverlayShape
import org.litvin.points.PointV1
import org.litvin.ui.commons.SwitchBox
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.geom.Rectangle2D
import javax.swing.JLabel
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectRunner
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DetectDialogTest {
    private class Host(override val projectDir: File?, override val video: File? = null) : DetectHost {
        val imports = mutableListOf<Pair<File, DetectSettings>>()
        val ranges = mutableListOf<LongRange?>()
        var points = listOf<PointV1>()
        var reviews = 0

        override val videoSeconds: Double? = 600.0
        override var trimRangeMs: LongRange? = null
        override var advancedScoring = false
        override val players = ScorePlayers("Anna", "Bea")
        override fun autoPoints() = points

        override fun openReview() {
            reviews++
        }

        /** A81: the answer of the "Before the detection" window, and the number of times it opened. */
        var matchChoice: MatchRangeChoice? = null
        var rangeAsked = 0

        override fun chooseMatchRange(owner: Component): MatchRangeChoice? {
            rangeAsked++
            return matchChoice
        }

        /** A115: the answers of the player questions that the import got. */
        val swaps = mutableListOf<Pair<Boolean, List<Boolean>?>>()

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
            return ImportPlan(emptyList(), emptyMap(), emptyMap(), emptyList())
        }
    }

    private fun auto(id: String, startMs: Int, checked: Boolean = false) =
        PointV1(id = id, startMs = startMs, endMs = startMs + 5_000, auto = AutoMarkV1(AutoKind.RALLY, 80, checked))

    private fun withProject(block: (File, DetectRunner) -> Unit) {
        val root = Files.createTempDirectory("detect-dialog").toFile()
        try {
            val project = File(root, "project").apply { mkdirs() }
            block(project, DetectRunner(DetectLab("python", "detect.py", File(root, "work").path), File(root, "appdata").apply { mkdirs() }))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun result(project: File): File = File(project, DetectImport.FOLDER).apply { mkdirs() }.resolve("result-20261123-010203.json").apply {
        writeText("""{"videoSeconds": 600, "stageSeconds": {"ball": 3000.0}, "rallies": [{"start": 10.0, "end": 20.0}]}""")
    }

    @Test
    fun `Add points does not show for a project with no result`() = withProject { project, runner ->
        SwingUtilities.invokeAndWait {
            val dialog = DetectDialog(JPanel(), runner, Host(project)).build()
            try {
                assertFalse((dialog.find("detect-add") as JButton).isVisible)
                assertTrue((dialog.find("detect-start") as JButton).isEnabled)
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `the player question highlights the player when the result has a picture with the two players`() {
        val folder = Files.createTempDirectory("detect-question").toFile()
        try {
            val picture = File(folder, "00046.jpg")
            val light = BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB)
            light.createGraphics().apply { color = Palette.FG; fillRect(0, 0, 1920, 1080); dispose() }
            ImageIO.write(light, "jpg", picture)
            val view = RallyView(45, near = listOf(800.0, 500.0, 1000.0, 1000.0), far = listOf(900.0, 300.0, 950.0, 400.0))
            SwingUtilities.invokeAndWait {
                val marked = PlayerQuestion.build(JPanel(), picture, DetectedRally(start = 40.0, end = 50.0, p1Near = true, view = view), ScorePlayers("Anna", "Bea")) {}
                val plain = PlayerQuestion.build(JPanel(), picture, DetectedRally(start = 40.0, end = 50.0, p1Near = true), ScorePlayers("Anna", "Bea")) {}
                try {
                    assertEquals("Who is at the near end?", marked.title)
                    assertTrue((marked.contentPane.find("detect-player-question-text") as JLabel).text.contains("highlighted"))
                    // The picture is bright at the player (x 800 to 1000, y 500 to 1000 of 1920 × 1080) and darker around.
                    val shown = marked.contentPane.find("detect-player-picture")!!
                    val painted = BufferedImage(shown.preferredSize.width, shown.preferredSize.height, BufferedImage.TYPE_INT_RGB)
                    painted.createGraphics().apply { shown.size = shown.preferredSize; shown.paint(this); dispose() }
                    val atPlayer = painted.getRGB(300, 250) and 0xFF
                    val around = painted.getRGB(40, 40) and 0xFF
                    assertTrue(atPlayer > 200, "at the player: $atPlayer")
                    assertTrue(around < atPlayer / 2, "around the player: $around")
                    assertTrue((marked.contentPane.find("detect-player-question-text") as JLabel).text.contains("00:00:45.0"))
                    assertEquals("Who is at the near end?", plain.title)
                    snapshot(marked.contentPane, "player-question")
                } finally {
                    marked.dispose()
                    plain.dispose()
                }
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun `the view of a run says that the computer can be slow until the detection ends`() = withProject { project, runner ->
        // A135: the state setter of the runner is private, and a real run needs the lab script.
        DetectRunner::class.java.getDeclaredField("state").apply { isAccessible = true }
            .set(runner, DetectState.Running(project, DetectStage.BALL, 0.4, System.currentTimeMillis() - 600_000, videoSeconds = 600.0))
        SwingUtilities.invokeAndWait {
            val dialog = DetectDialog(JPanel(), runner, Host(project)).build()
            try {
                assertTrue(dialog.find("detect-run")?.isVisible == true)
                val note = dialog.find("detect-load-note") as JLabel
                assertTrue(note.isVisible)
                assertEquals(DetectTexts.RUN_LOAD, note.text)
                snapshot(dialog.contentPane, "detect-run")
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `Add points gives the newest result and the settings of the dialog to the tab`() = withProject { project, runner ->
        val file = result(project)
        val host = Host(project)
        SwingUtilities.invokeAndWait {
            val dialog = DetectDialog(JPanel(), runner, host).build()
            try {
                (dialog.find("detect-pad-after") as JTextField).text = "1.5"
                (dialog.find("detect-add") as JButton).doClick()

                assertEquals(file, host.imports.single().first)
                assertEquals(1_500, host.imports.single().second.padAfterMs)
                snapshot(dialog.contentPane, "detect-dialog")
            } finally {
                dialog.dispose()
            }
        }
        assertEquals(1_500, runner.loadSettings().padAfterMs)
    }

    @Test
    fun `the serve fault switch has a default for each scoring mode, keeps a choice for each mode, and ignores the key of before`() =
        withProject { project, runner ->
            // A settings file of before A84: one key for the two modes (the app-demo file of the user has true).
            File(project.parentFile, "appdata/${DetectSettings.FILE_NAME}").writeText("""{"ballPass": true, "addFaults": true}""")
            fun open(advanced: Boolean, change: (SwitchBox) -> Unit) {
                SwingUtilities.invokeAndWait {
                    val dialog = DetectDialog(JPanel(), runner, Host(project).apply { advancedScoring = advanced }).build()
                    try {
                        change(dialog.find("detect-faults") as SwitchBox)
                    } finally {
                        dialog.dispose()
                    }
                }
                SwingUtilities.invokeAndWait { }                              // the window-closed event saves
            }
            open(advanced = false) { switch ->
                assertFalse(switch.isSelected)                                // basic mode: off by default
                assertTrue(switch.text.contains("no winner"), switch.text)
                switch.isSelected = true
            }
            open(advanced = true) { switch ->
                assertTrue(switch.isSelected)                                 // advanced mode: on by default
                assertTrue(switch.text.contains("serve fault clip"), switch.text)
                switch.isSelected = false
            }
            open(advanced = false) { switch -> assertTrue(switch.isSelected) } // the saved choice of basic mode
            val saved = runner.loadSettings()
            assertEquals(true to false, saved.basicFaults to saved.advancedFaults)
        }

    @Test
    fun `the import gets the match range of the result, and no range for a run on the full video`() = withProject { project, runner ->
        val file = result(project)
        // The trim of the video is not the filter: the range of the run is (A81).
        val host = Host(project).apply { trimRangeMs = 5_000L..90_000L }
        SwingUtilities.invokeAndWait {
            val dialog = DetectDialog(JPanel(), runner, host).build()
            try {
                assertEquals(null, dialog.find("detect-trim-only"))
                (dialog.find("detect-add") as JButton).doClick()
                file.writeText("""{"videoSeconds": 600, "range": [12, 480], "rallies": [{"start": 20.0, "end": 30.0}]}""")
                (dialog.find("detect-add") as JButton).doClick()

                assertEquals(listOf<LongRange?>(null, 12_000L..480_000L), host.ranges)
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `Detect points asks the match range first, and Cancel starts no run`() = withProject { project, runner ->
        val host = Host(project, video = File(project, "match.mp4").apply { writeText("x") })
        SwingUtilities.invokeAndWait {
            val dialog = DetectDialog(JPanel(), runner, host).build()
            try {
                (dialog.find("detect-start") as JButton).doClick()

                assertEquals(1, host.rangeAsked)
                assertFalse(runner.isRunning)
                assertEquals("No detection started.", (dialog.find("detect-detail") as JLabel).text)
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `the settings file of a run has the match range in seconds, and no range for the full video`() {
        val runner = DetectRunner(DetectLab("python", "detect.py", "work"), Files.createTempDirectory("detect-runner").toFile())
        val settings = DetectSettings(ballPass = true, threshold = 0.5, shortPoints = true)
        assertEquals(
            mapOf<String, Any>("ballPass" to true, "threshold" to 0.5, "shortPoints" to true, "range" to listOf(1_200.0, 5_546.0)),
            runner.settingsJson(settings, 1_200_000L..5_546_000L),
        )
        assertEquals(setOf("ballPass", "threshold", "shortPoints"), runner.settingsJson(settings, null).keys)
    }

    @Test
    fun `after a clothes change the question tells which look it is about`() {
        SwingUtilities.invokeAndWait {
            val rally = DetectedRally(start = 75.0, end = 82.0, p1Near = true, look = 1)
            val first = PlayerQuestion.build(JPanel(), null, rally, ScorePlayers("Anna", "Bea"), PlayerQuestion.Part(1, 2, 0.0)) {}
            val second = PlayerQuestion.build(JPanel(), null, rally, ScorePlayers("Anna", "Bea"), PlayerQuestion.Part(2, 2, 3_725.0)) {}
            try {
                assertEquals("Who is at the near end? (1 of 2)", first.title)
                assertTrue((first.contentPane.find("detect-player-question-text") as JLabel).text.contains("first look"))
                assertEquals("Who is at the near end? (2 of 2)", second.title)
                assertTrue((second.contentPane.find("detect-player-question-text") as JLabel).text.contains("From 01:02:05.0"))
            } finally {
                first.dispose()
                second.dispose()
            }
        }
    }

    @Test
    fun `the player question gives the clicked player`() {
        SwingUtilities.invokeAndWait {
            var answer: Int? = null
            val rally = DetectedRally(start = 75.0, end = 82.0, p1Near = true)
            val dialog = PlayerQuestion.build(JPanel(), null, rally, ScorePlayers("Anna", "Bea")) { answer = it }
            try {
                val second = dialog.find("detect-near-player-2") as JButton
                assertEquals("Bea", second.text)
                second.doClick()

                assertEquals(2, answer)
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `the bar opens the review window while the project has automatic clips`() = withProject { project, runner ->
        val host = Host(project).apply { points = listOf(auto("a", 1_000), auto("b", 20_000, checked = true), auto("c", 40_000)) }
        SwingUtilities.invokeAndWait {
            val bar = DetectBar(runner, host)
            bar.refresh()
            val review = bar.find("points-detect-review") as JButton
            assertTrue(review.isVisible)
            assertEquals("Continue review (2)", review.text)
            // "Detect points" and the review button are in one row (the user, 2026-12-08).
            assertTrue(bar.find("points-detect")!!.parent === review.parent)
            bar.setSize(380, bar.preferredSize.height)
            fun lay(c: Container) { c.doLayout(); c.components.filterIsInstance<Container>().forEach(::lay) }
            lay(bar)
            assertEquals(bar.find("points-detect")!!.y, review.y)
            snapshot(bar, "detect-bar")

            review.doClick()
            assertEquals(1, host.reviews)

            host.points = host.points.map { it.copy(auto = it.auto?.copy(checked = true)) }
            bar.refresh()
            // After the review, the user can open the window again.
            assertTrue(review.isVisible)
            assertEquals("Open review", review.text)
            review.doClick()
            assertEquals(2, host.reviews)

            host.points = emptyList()
            bar.refresh()
            assertFalse(review.isVisible)
        }
    }

    @Test
    fun `the overlay puts the ball at its place in a cropped video`() {
        val data = DetectOverlayData(ball = listOf(listOf(1.0, 960.0, 540.0)))
        val plan = GeometryPlan(0.0, CropRect(0.25, 0.25, 0.5, 0.5))
        // The court diagram is always there: these tests are for the other layers.
        fun overlay() = DetectOverlay(data) { plan }.apply { layers = layers - OverlayLayer.DIAGRAM }
        val shapes = overlay().shapes(1.02, Rectangle2D.Double(100.0, 50.0, 1280.0, 720.0))

        val ring = shapes.filterIsInstance<OverlayShape.Circle>().last()
        assertEquals(100.0 + 640.0, ring.centerX, 0.01)
        assertEquals(50.0 + 360.0, ring.centerY, 0.01)
        assertTrue(overlay().shapes(5.0, Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)).isEmpty())
    }

    @Test
    fun `the overlay keeps a skeleton from the time of its picture, and the Players switch hides it`() {
        // The left arm: shoulder (5), elbow (7), wrist (9). The other body points are not seen.
        val row = MutableList(35) { -1.0 }
        row[0] = 10.0
        listOf(5 to (900.0 to 500.0), 7 to (920.0 to 540.0), 9 to (940.0 to 580.0)).forEach { (point, at) ->
            row[1 + 2 * point] = at.first
            row[2 + 2 * point] = at.second
        }
        val overlay = DetectOverlay(DetectOverlayData(poses = listOf(row))) { null }.apply { layers = layers - OverlayLayer.DIAGRAM }
        val area = Rectangle2D.Double(0.0, 0.0, 1920.0, 1080.0)

        val shapes = overlay.shapes(10.1, area)
        assertEquals(2, shapes.filterIsInstance<OverlayShape.Line>().size)
        assertEquals(3, shapes.filterIsInstance<OverlayShape.Circle>().size)
        assertEquals(5, overlay.shapes(14.0, area).size)
        assertTrue(overlay.shapes(9.5, area).isEmpty())
        overlay.layers = OverlayLayer.entries.toSet() - OverlayLayer.POSES - OverlayLayer.DIAGRAM
        assertTrue(overlay.shapes(10.1, area).isEmpty())
    }

    @Test
    fun `a time that is not a number keeps the import off`() = withProject { project, runner ->
        result(project)
        val host = Host(project)
        SwingUtilities.invokeAndWait {
            val dialog = DetectDialog(JPanel(), runner, host).build()
            try {
                (dialog.find("detect-pad-before") as JTextField).text = "abc"
                (dialog.find("detect-add") as JButton).doClick()

                assertTrue(host.imports.isEmpty())
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `a short point and a low winner confidence are clips to check first`() {
        assertTrue(AutoMarkV1(AutoKind.SHORT, 90).isWeak())
        assertTrue(AutoMarkV1(AutoKind.RALLY, null).isWeak())
        assertTrue(AutoMarkV1(AutoKind.RALLY, 62).isWeak())
        assertFalse(AutoMarkV1(AutoKind.RALLY, 85).isWeak())
        assertFalse(AutoMarkV1(AutoKind.FAULT).isWeak())
    }

    /** Writes a picture of [component] when the property `detect.snapshot` names a folder. For a check by eye. */
    private fun snapshot(component: Container, name: String) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        val image = BufferedImage(component.width.coerceAtLeast(1), component.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        component.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }

    private fun Container.find(name: String): Component? {
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }
}
