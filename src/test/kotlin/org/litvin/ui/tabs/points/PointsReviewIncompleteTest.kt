package org.litvin.ui.tabs.points

import org.litvin.adjustments.AdjustmentsStore
import org.litvin.media.MediaScreen
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.projects.ManifestIO
import org.litvin.projects.ProjectManifestV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.ui.commons.ReviewIncompleteAsk
import org.litvin.ui.commons.ReviewIncompleteChoice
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
import kotlin.test.assertTrue

/**
 * The dialog of the Points tab for a detection review that is not complete (the author, 2026-12-18): it shows when the
 * tab opens, once for each open of the project. After "Dismiss", a line at the top of the points list shows the count.
 * "Accept N points" marks the points that are not reviewed as reviewed.
 */
class PointsReviewIncompleteTest {
    private lateinit var project: File
    private var panel: SwingPointsPanel? = null
    private val asked = mutableListOf<Pair<Int, Int>>()
    private var answer = ReviewIncompleteChoice.DISMISS

    @BeforeTest
    fun setUp() {
        System.setProperty("java.awt.headless", "true")
        project = Files.createTempDirectory("points-review-incomplete").toFile()
        val video = File(project, "source.mp4").apply { writeText("not a real video") }
        ManifestIO.write(
            manifest(),
            ProjectManifestV1(
                id = "p", name = "p", createdAt = ManifestIO.nowIsoUtc(), lastOpenedAt = ManifestIO.nowIsoUtc(),
                sourceVideo = video.absolutePath,
            ),
        )
        EdlIO.writeForProjectDir(
            project.absolutePath,
            EdlV1(
                points = listOf(
                    PointV1(id = "p1", startMs = 0, endMs = 1_000, auto = AutoMarkV1(AutoKind.RALLY, checked = true)),
                    PointV1(id = "p2", startMs = 2_000, endMs = 3_000, auto = AutoMarkV1(AutoKind.RALLY, checked = false)),
                    PointV1(id = "p3", startMs = 4_000, endMs = 5_000, auto = AutoMarkV1(AutoKind.RALLY, checked = false)),
                ),
            ),
        )
        // The Scoring settings dialog cannot open in a headless test.
        ScoreIO.writeForProjectDir(project.absolutePath, ScoreV1(scoreSettingsReviewed = true))
    }

    @AfterTest
    fun tearDown() {
        panel?.let { target -> SwingUtilities.invokeAndWait { target.close() } }
        project.deleteRecursively()
    }

    private fun open(): SwingPointsPanel {
        SwingUtilities.invokeAndWait {
            panel = SwingPointsPanel(
                FakeMediaPlayer(MediaScreen.POINTS),
                AdjustmentsStore.legacySession(),
                Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "test-autosave") },
                ScriptedDialogService(),
            ).also { target ->
                target.reviewIncompleteAsk = ReviewIncompleteAsk { _, open, total ->
                    asked += open to total
                    answer
                }
                target.setProjectManifest(manifest())
            }
        }
        drain()
        return panel!!
    }

    private fun activate(target: SwingPointsPanel) {
        SwingUtilities.invokeAndWait { target.onActivated() }
        drain()
    }

    private fun deactivate(target: SwingPointsPanel) {
        SwingUtilities.invokeAndWait { target.onDeactivated() }
        drain()
    }

    @Test
    fun `the dialog shows once for each project open, and after Dismiss the line shows the count`() {
        val target = open()
        assertFalse(target.reviewIncompleteLineForTest.isVisible)
        // With no Detect tab (no detection in this test), the project opens on this tab, as before
        assertFalse(target.opensOnDetect)
        // The dialog shows when the tab opens, not when the project opens
        assertEquals(emptyList(), asked)
        activate(target)
        assertEquals(listOf(2 to 3), asked)
        val line = target.reviewIncompleteLineForTest
        assertTrue(line.isVisible)
        assertEquals("2 points are not reviewed", line.textForTest)
        // A second open of the tab does not show the dialog again
        deactivate(target)
        activate(target)
        assertEquals(1, asked.size)
        assertTrue(line.isVisible)
        // The next open of the project shows it again
        deactivate(target)
        SwingUtilities.invokeAndWait { target.setProjectManifest(manifest()) }
        activate(target)
        assertEquals(2, asked.size)
    }

    @Test
    fun `Accept marks the points that are not reviewed as reviewed, and the line does not show`() {
        answer = ReviewIncompleteChoice.ACCEPT
        val target = open()
        activate(target)
        assertEquals(listOf(2 to 3), asked)
        assertFalse(target.reviewIncompleteLineForTest.isVisible)
        deactivate(target)
        val saved = EdlIO.readForProjectDir(project.absolutePath)!!.points
        assertTrue(saved.all { it.auto?.checked == true }, saved.toString())
        // A complete review shows no dialog at the next project open
        SwingUtilities.invokeAndWait { target.setProjectManifest(manifest()) }
        activate(target)
        assertEquals(1, asked.size)
    }

    @Test
    fun `possible points that are not checked do not make the review incomplete`() {
        // The user (2026-12-27): "Finish review" leaves them. Only the points count
        EdlIO.writeForProjectDir(
            project.absolutePath,
            EdlV1(points = listOf(PointV1(id = "p1", startMs = 0, endMs = 1_000, auto = AutoMarkV1(AutoKind.RALLY, checked = true)))),
        )
        org.litvin.autodetect.DetectDeclined.addAll(project, listOf(openRow()))
        val target = open()
        activate(target)
        assertEquals(emptyList(), asked)
        assertFalse(target.reviewIncompleteLineForTest.isVisible)
        assertFalse(target.opensOnDetect)
        assertTrue(org.litvin.autodetect.DetectDeclined.read(project).single().openRemoved)
    }

    /** An open row of the review: a place that can be a point. */
    private fun openRow() = org.litvin.autodetect.DeclinedPoint(
        pointId = "r1", pointStartMs = 2_000, pointEndMs = 3_000, kind = "RALLY", rallyStart = 2.0, rallyEnd = 3.0,
        reason = "fault", removedBy = org.litvin.autodetect.DeclinedPoint.REMOVED_BY_RULE,
    )

    private fun manifest() = ManifestIO.manifestFilePath(project.absolutePath)

    private fun drain() {
        EventQueue.invokeAndWait { }
        Thread.sleep(50)
        EventQueue.invokeAndWait { }
    }
}
