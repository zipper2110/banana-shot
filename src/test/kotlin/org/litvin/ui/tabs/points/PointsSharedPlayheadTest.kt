package org.litvin.ui.tabs.points

import org.litvin.adjustments.AdjustmentsIO
import org.litvin.adjustments.AdjustmentsStore
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.media.MediaScreen
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.projects.ManifestIO
import org.litvin.projects.ProjectManifestV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.ui.commons.SharedPlayhead
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.flow.fakes.ScriptedDialogService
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

/**
 * The user, 2026-12-16: the Points tab shows the last position of the Colors & Transform tab when it opens (in the trim,
 * paused), and writes its own position when the user leaves it.
 */
class PointsSharedPlayheadTest {
    private lateinit var project: File
    private var panel: SwingPointsPanel? = null
    private val playhead = SharedPlayhead()

    @BeforeTest
    fun setUp() {
        System.setProperty("java.awt.headless", "true")
        project = createProject()
    }

    @AfterTest
    fun tearDown() {
        panel?.let { target -> SwingUtilities.invokeAndWait { target.close() } }
        // The adjustments store is shared. Remove the trim for the next tests.
        AdjustmentsStore.legacySession().set(AdjustmentsV1())
        project.deleteRecursively()
    }

    @Test
    fun theTabWritesItsPositionWhenTheUserLeavesIt() {
        val (player, target) = openPanel()
        loadVideo(player)
        player.seek(6_500L)
        SwingUtilities.invokeAndWait { target.onDeactivated() }
        assertEquals(6_500L, playhead.position)
    }

    @Test
    fun theTabShowsTheLastPositionOfTheOtherTabPausedAndInTheTrim() {
        val (player, target) = openPanel()
        loadVideo(player)
        SwingUtilities.invokeAndWait { target.onDeactivated() }
        playhead.leave(5_250L)                                   // the user moved the video on the Transform sub-tab
        activate(target)
        assertEquals(5_250L, player.currentTimeMs())
        assertFalse(player.status() == org.litvin.media.PlayerStatus.PLAYING)                          // no auto-play
        SwingUtilities.invokeAndWait { target.onDeactivated() }
        playhead.leave(1_000L)                                   // before the trim: the trim start
        activate(target)
        assertEquals(TRIM_START_MS, player.currentTimeMs())
        SwingUtilities.invokeAndWait { target.onDeactivated() }
        playhead.leave(9_500L)                                   // after the trim: the trim end
        activate(target)
        assertEquals(TRIM_END_MS, player.currentTimeMs())
    }

    @Test
    fun withNoPositionTheTabKeepsItsOwnPlayhead() {
        val (player, target) = openPanel()
        loadVideo(player)
        player.seek(4_000L)
        playhead.reset()                                         // a new project
        activate(target)
        assertEquals(4_000L, player.currentTimeMs())
    }

    private fun activate(target: SwingPointsPanel) {
        SwingUtilities.invokeAndWait { target.onActivated() }
        drainEventQueue()
    }

    /** The tests run headless, so the panel does not load the video. This sends the event of a loaded video. */
    private fun loadVideo(player: FakeMediaPlayer) {
        SwingUtilities.invokeAndWait { player.onReady?.invoke() }
        drainEventQueue()
    }

    private fun openPanel(): Pair<FakeMediaPlayer, SwingPointsPanel> {
        val player = FakeMediaPlayer(MediaScreen.POINTS)
        SwingUtilities.invokeAndWait {
            panel = SwingPointsPanel(
                player,
                AdjustmentsStore.legacySession(),
                Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "test-autosave") },
                ScriptedDialogService(),
                sharedPlayhead = playhead,
            ).also { it.setProjectManifest(ManifestIO.manifestFilePath(project.absolutePath)) }
        }
        drainEventQueue()
        return player to panel!!
    }

    private fun createProject(): File {
        val dir = Files.createTempDirectory("points-shared-playhead").toFile()
        val video = File(dir, "source.mp4").apply { writeText("not a real video") }
        ManifestIO.write(
            ManifestIO.manifestFilePath(dir.absolutePath),
            ProjectManifestV1(
                id = "points-shared-playhead",
                name = "points-shared-playhead",
                createdAt = ManifestIO.nowIsoUtc(),
                lastOpenedAt = ManifestIO.nowIsoUtc(),
                sourceVideo = video.absolutePath,
            ),
        )
        EdlIO.writeForProjectDir(dir.absolutePath, EdlV1())
        // The Scoring settings dialog cannot open in a headless test.
        ScoreIO.writeForProjectDir(dir.absolutePath, ScoreV1(scoreSettingsReviewed = true))
        AdjustmentsIO.writeForProjectDir(dir.absolutePath, AdjustmentsV1(trimStartMs = TRIM_START_MS, trimEndMs = TRIM_END_MS))
        return dir
    }

    private fun drainEventQueue() {
        EventQueue.invokeAndWait { }
        Thread.sleep(50)
        EventQueue.invokeAndWait { }
    }

    private companion object {
        const val TRIM_START_MS = 3_000L
        const val TRIM_END_MS = 8_000L
    }
}
