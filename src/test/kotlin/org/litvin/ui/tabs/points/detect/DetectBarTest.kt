package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.adjustments.TrimRange
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectFeed
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectPrefs
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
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
import javax.swing.JLabel
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A154 (the user, 2026-12-09): during a run of the project the "Detect points" button shows the progress, also with the
 * wizard closed. A155 (the user, 2026-12-10): one button only, with 3 looks (no run, a run, done). No window is shown:
 * the bar is painted off screen.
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
        var points = emptyList<PointV1>()
        override fun autoPoints() = points
        override fun openReview() {}
        override fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>?): ImportPlan? = null
    }

    /** A runner with no run: the test sets its state (A197: the release setup, no lab runner). */
    private class Engine : DetectEngine {
        val feed = DetectFeed()
        override val state: DetectState get() = feed.state
        override fun listen(listener: (DetectState) -> Unit) = feed.listen(listener)
        override fun start(projectDir: File, workName: String, video: File, settings: DetectSettings, videoSeconds: Double?, rangeMs: LongRange?) = false
        override fun stop() {}
        override fun reset() {}
        fun setRunning(running: DetectState.Running) = feed.begin(running)
    }

    private fun withBar(block: (DetectBar, Engine, File) -> Unit) = withBarHost { bar, runner, host -> block(bar, runner, host.projectDir!!) }

    private fun withBarHost(block: (DetectBar, Engine, Host) -> Unit) {
        val root = Files.createTempDirectory("detect-bar").toFile()
        try {
            val host = Host(File(root, "project").apply { mkdirs() })
            val runner = Engine()
            val setup = RoughSetup(runner, File(root, "work"), DetectPrefs(File(root, "appdata").apply { mkdirs() }))
            SwingUtilities.invokeAndWait { block(DetectBar(setup, host) { NOW }, runner, host) }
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
        bar.show(DetectBar.Look.RUNNING, 0.05)
        assertEquals(width, button.preferredSize.width)

        // A run of another project: the normal button.
        runner.setRunning(state.copy(projectDir = File(project.parentFile, "other")))
        bar.refresh()
        assertEquals("Detect points", button.text)
        assertNull(button.progress)
    }

    @Test
    fun `the look follows the run and the facts of the project`() {
        val dir = File("project")
        val other = File("other")
        val run = DetectState.Running(dir, DetectStage.BALL)
        assertEquals(DetectBar.Look.IDLE, DetectBar.lookOf(DetectState.Idle, dir, detected = false))
        assertEquals(DetectBar.Look.DONE, DetectBar.lookOf(DetectState.Idle, dir, detected = true))
        assertEquals(DetectBar.Look.RUNNING, DetectBar.lookOf(run, dir, detected = true))
        assertEquals(DetectBar.Look.DONE, DetectBar.lookOf(DetectState.Finished(dir, File("result.json")), dir, detected = false))
        // A stopped or failed run shows the no-run look, also when an earlier run left automatic points.
        assertEquals(DetectBar.Look.IDLE, DetectBar.lookOf(DetectState.Failed(dir, null, null), dir, detected = true))
        assertEquals(DetectBar.Look.IDLE, DetectBar.lookOf(DetectState.Failed(dir, "error", null), dir, detected = false))
        // A run of another project does not change the look of this project.
        assertEquals(DetectBar.Look.DONE, DetectBar.lookOf(run.copy(projectDir = other), dir, detected = true))
        assertEquals(DetectBar.Look.IDLE, DetectBar.lookOf(DetectState.Finished(other, File("result.json")), dir, detected = false))
        assertEquals(DetectBar.Look.IDLE, DetectBar.lookOf(DetectState.Idle, null, detected = true))
    }

    @Test
    fun `automatic points or a player question show the done button, and the bar has one button only`() = withBarHost { bar, _, host ->
        val button = bar.find("points-detect") as UiButton
        bar.refresh()
        assertEquals(DetectBar.Look.IDLE, bar.look)

        host.points = listOf(PointV1(id = "a", startMs = 1_000, endMs = 6_000, auto = AutoMarkV1(AutoKind.RALLY, 80, false)))
        bar.refresh()
        assertEquals(DetectBar.Look.DONE, bar.look)
        assertEquals("Points detected", button.text)
        assertEquals(UiButton.Kind.LIME_OUTLINE, button.kind)
        assertEquals("The detection is finished. Click to see the result.", button.toolTipText)
        assertNull(button.progress)

        host.points = emptyList()
        PendingPlayers.write(host.projectDir!!, PendingPlayers("result.json"))
        bar.refresh()
        assertEquals(DetectBar.Look.DONE, bar.look)

        // No review button and no status line (A155).
        assertNull(bar.find("points-detect-review"))
        assertEquals(listOf(button), all(bar).filter { it is javax.swing.AbstractButton })
        assertFalse(all(bar).any { it is JLabel })
    }

    @Test
    fun `the button with no run, at 0 and 37 percent, and done`() = withBar { bar, _, _ ->
        val button = bar.find("points-detect") as UiButton
        val frame = JFrame().apply { contentPane.add(bar); setSize(520, 120) }
        frame.addNotify()                                                  // a peer for the fonts, not shown
        try {
            val looks = listOf(
                Triple("detect-bar-idle", DetectBar.Look.IDLE, null),
                Triple("detect-bar-run-0", DetectBar.Look.RUNNING, 0.0),
                Triple("detect-bar-run-37", DetectBar.Look.RUNNING, 0.37),
                Triple("detect-bar-done", DetectBar.Look.DONE, null),
            )
            for ((name, look, part) in looks) {
                bar.show(look, part)
                bar.setSize(520, bar.preferredSize.height)
                lay(bar)
                assertEquals(part, button.progress)
                snapshot(bar, name)
            }
            assertEquals("Points detected", button.text)
            bar.show(DetectBar.Look.IDLE)
            assertEquals("Detect points", button.text)
            assertEquals(UiButton.Kind.SECONDARY, button.kind)
        } finally {
            frame.dispose()
        }
    }

    private fun all(c: Container): List<Component> = c.components.flatMap { listOf(it) + if (it is Container) all(it) else emptyList() }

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
