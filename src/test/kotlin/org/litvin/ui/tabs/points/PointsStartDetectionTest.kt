package org.litvin.ui.tabs.points

import org.litvin.adjustments.AdjustmentsStore
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectPrefs
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.media.MediaScreen
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.projects.ManifestIO
import org.litvin.projects.ProjectManifestV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.flow.fakes.ScriptedDialogService
import org.litvin.ui.tabs.points.detect.DetectHost
import org.litvin.ui.tabs.points.detect.DetectSetup
import java.awt.Component
import java.awt.EventQueue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A197 item 22: "Create and detect points" in the New project window opens the detection wizard on the Points tab. The
 * scoring rules popup does not open, also in the release view: the release wizard has the players step (item 21).
 */
class PointsStartDetectionTest {
    private lateinit var project: File
    private var panel: SwingPointsPanel? = null

    @BeforeTest
    fun setUp() {
        project = Files.createTempDirectory("points-start-detection").toFile()
        val video = File(project, "source.mp4").apply { writeText("not a real video") }
        ManifestIO.write(
            manifest(),
            ProjectManifestV1(
                id = "start-detection",
                name = "start-detection",
                createdAt = ManifestIO.nowIsoUtc(),
                lastOpenedAt = ManifestIO.nowIsoUtc(),
                sourceVideo = video.absolutePath,
            ),
        )
        EdlIO.writeForProjectDir(project.absolutePath, EdlV1(points = listOf(PointV1(id = "a", startMs = 0, endMs = 1_000))))
        // A new project: the scoring rules were not reviewed yet, so the popup would open
        ScoreIO.writeForProjectDir(project.absolutePath, ScoreV1(scoreSettingsReviewed = false))
    }

    @AfterTest
    fun tearDown() {
        panel?.let { target -> SwingUtilities.invokeAndWait { target.close() } }
        project.deleteRecursively()
    }

    @Test
    fun `create and detect in the release view opens the wizard and not the scoring rules popup`() {
        val setup = Setup(roughOnly = true, appData = File(project, "appdata"))
        SwingUtilities.invokeAndWait {
            panel = SwingPointsPanel(
                FakeMediaPlayer(MediaScreen.POINTS),
                AdjustmentsStore.legacySession(),
                Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "test-autosave") },
                ScriptedDialogService(),
                detect = setup,
            ).also { it.setProjectManifest(manifest()) }
        }
        val target = panel!!
        assertFalse(ScoreIO.readForProjectDir(project.absolutePath).scoreSettingsReviewed)
        SwingUtilities.invokeAndWait { target.startDetection() }
        drainEventQueue()
        assertEquals(1, setup.wizards)                                          // the wizard opens
        SwingUtilities.invokeAndWait { target.saveNow() }
        // The flag is set, so the Points tab does not open the scoring rules popup for this project
        assertTrue(ScoreIO.readForProjectDir(project.absolutePath).scoreSettingsReviewed)
    }

    /** The release view of the detection; [openWizard] only counts (no window). */
    private class Setup(override val roughOnly: Boolean, appData: File) : DetectSetup {
        var wizards = 0
        override val engine: DetectEngine = object : DetectEngine {
            override val state: DetectState = DetectState.Idle
            override fun listen(listener: (DetectState) -> Unit): () -> Unit = {}
            override fun start(projectDir: File, workName: String, video: File, settings: DetectSettings, videoSeconds: Double?, rangeMs: LongRange?) = false
            override fun stop() {}
            override fun reset() {}
        }
        override val prefs = DetectPrefs(appData)
        override fun openWizard(owner: Component, host: DetectHost) {
            wizards++
        }
    }

    private fun manifest() = ManifestIO.manifestFilePath(project.absolutePath)

    private fun drainEventQueue() {
        EventQueue.invokeAndWait { }
        Thread.sleep(50)
        EventQueue.invokeAndWait { }
    }
}
