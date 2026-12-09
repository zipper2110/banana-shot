package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.adjustments.TrimRange
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectRunner
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.points.PointV1
import org.litvin.ui.commons.UiButton
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A154 (the user, 2026-12-09): during a run of the project the "Detect points" button shows the progress, also with the
 * wizard closed. No window is shown: the bar is painted off screen.
 */
class DetectBarTest {
    private class Host(override val projectDir: File?) : DetectHost {
        override val video: File? = null
        override val videoSeconds: Double? = 600.0
        override val trimRangeMs: LongRange? = null
        override val advancedScoring = false
        override val players = ScorePlayers("Anna", "Bea")
        override fun openRangeVideo(): RangeVideo? = null
        override fun applyMatchRange(range: TrimRange, durationMs: Long) {}
        override fun autoPoints() = emptyList<PointV1>()
        override fun openReview() {}
        override fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>?): ImportPlan? = null
    }

    private fun withBar(block: (DetectBar, DetectRunner, File) -> Unit) {
        val root = Files.createTempDirectory("detect-bar").toFile()
        try {
            val project = File(root, "project").apply { mkdirs() }
            val runner = DetectRunner(DetectLab("python", "detect.py", File(root, "work").path), File(root, "appdata").apply { mkdirs() })
            SwingUtilities.invokeAndWait { block(DetectBar(runner, Host(project)) { NOW }, runner, project) }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `the run text has the percent`() {
        assertEquals("Detecting points · 0 %", DetectTexts.runButton(0.0))
        assertEquals("Detecting points · 37 %", DetectTexts.runButton(0.379))
        assertEquals("Detecting points · 100 %", DetectTexts.runButton(1.2))
    }

    @Test
    fun `a run of the project shows the total part of the wizard on the button`() = withBar { bar, runner, project ->
        val button = bar.find("points-detect") as UiButton
        bar.refresh()
        assertEquals("Detect points", button.text)
        assertNull(button.progress)

        val state = DetectState.Running(project, DetectStage.BALL, progress = 0.4, startedAtMs = NOW - 600_000, stageStartedAtMs = NOW - 60_000, videoSeconds = 600.0)
        runner.setRunning(state)
        bar.refresh()
        val part = DetectProgress.of(state, NOW).totalPart                 // the number of the Total bar of the wizard
        assertTrue(part > 0.0 && part < 1.0)
        assertEquals(part, button.progress)
        assertEquals(DetectTexts.runButton(part), button.text)
        assertEquals("The detection runs. Click to see its progress.", button.toolTipText)
        // The width is the width of "100 %": a new percent does not move the layout.
        val width = button.preferredSize.width
        bar.showRun(0.05)
        assertEquals(width, button.preferredSize.width)

        // A run of another project: the normal button (the status line tells about the run).
        runner.setRunning(state.copy(projectDir = File(project.parentFile, "other")))
        bar.refresh()
        assertEquals("Detect points", button.text)
        assertNull(button.progress)
    }

    @Test
    fun `the button at 0 and 37 percent and after the run`() = withBar { bar, _, _ ->
        val button = bar.find("points-detect") as UiButton
        val frame = JFrame().apply { contentPane.add(bar); setSize(520, 120) }
        frame.addNotify()                                                  // a peer for the fonts, not shown
        try {
            for ((name, part) in listOf("detect-bar-run-0" to 0.0, "detect-bar-run-37" to 0.37, "detect-bar-run-end" to null)) {
                bar.showRun(part)
                bar.setSize(520, bar.preferredSize.height)
                lay(bar)
                assertEquals(part, button.progress)
                snapshot(bar, name)
            }
            assertEquals("Detect points", button.text)
        } finally {
            frame.dispose()
        }
    }

    private fun lay(c: Container) {
        c.doLayout()
        c.components.filterIsInstance<Container>().forEach(::lay)
    }

    private fun Container.find(name: String): Component? {
        if (this.name == name) return this
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }

    /** Writes a picture of [component] when the property `detect.snapshot` names a folder. For a check by eye. */
    private fun snapshot(component: Container, name: String) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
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

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
