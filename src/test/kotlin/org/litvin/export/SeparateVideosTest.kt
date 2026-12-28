package org.litvin.export

import org.junit.jupiter.api.io.TempDir
import org.litvin.CommentOverlaySpan
import org.litvin.ExportPresetsIO
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.points.CommentV1
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.points.ReplayEffect
import org.litvin.points.ReplayV1
import org.litvin.scoring.ScoreV1
import org.litvin.stats.SetSummaryCard
import org.litvin.stats.StatsCardVideo
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** B-91: each point in its own video file. */
class SeparateVideosTest {
    // Each point is 5 s long.
    private val points = (1..12).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000) }

    private fun card() = StatsCardVideo(listOf(ScoreboardScene(1920.0, 1080.0, emptyList())))

    @Test
    fun `the files have the point numbers of the list and one timeline`() {
        val keeps = listOf(points[2], points[10])
        val outputs = SeparateVideos.of("Who won?", "mp4", points, keeps).outputs(keeps, emptyList(), null, emptyList())

        assertEquals(listOf("Who won_-point-03.mp4", "Who won_-point-11.mp4"), outputs.map { it.fileName })
        val videos = outputs.map { it.passes.single() as ExportPassPlanner.Video }
        assertEquals(listOf(0L, 5_000L), videos.map { it.chunk.outputOffsetMs })
        assertEquals(keeps, videos.map { it.chunk.keeps.single() })
    }

    @Test
    fun `a long project name is cut in the file names but not in the folder`(@TempDir dir: File) {
        val name = "Club championship 2026 quarter final Anna Berg vs Maria Lund"
        val keeps = points.take(2)
        val outputs = SeparateVideos.of(name, "mp4", points, keeps).outputs(keeps, emptyList(), null, emptyList())

        assertEquals("Club championship 2026 quarter final-point-01.mp4", outputs.first().fileName)
        assertEquals("$name-points", SeparateVideos.folder(dir, name, "points").name)
    }

    @Test
    fun `a replay is in the file of its point and each card is a file`() {
        val keeps = points.take(3)
        val replay = ExportReplay("p1", keeps[0].endMs, ReplayV1(startMs = 11_000, endMs = 12_000, speed = 1.0, effect = ReplayEffect.FADE))
        val sets = listOf(SetSummaryCard(1, setOf("p1", "p2"), card()))

        val outputs = SeparateVideos.of("M", "mp4", points, keeps).outputs(keeps, sets, card(), listOf(replay))

        assertEquals(
            listOf("M-point-01.mp4" to 2, "M-point-02.mp4" to 1, "M-set-1.mp4" to 1, "M-point-03.mp4" to 1, "M-statistics.mp4" to 1),
            outputs.map { it.fileName to it.passes.size },
        )
        // The dip after the replay belongs to a joined video. The file of point 2 starts with no dip.
        assertNotNull((outputs[0].passes[0] as ExportPassPlanner.Video).fadeOut)
        assertNull((outputs[1].passes.single() as ExportPassPlanner.Video).fadeIn)
    }

    @Test
    fun `a comment ends at the end of its point`() {
        fun span(id: Int, start: Long, end: Long) = CommentOverlaySpan(id, start, end, "text", "#FFFFFF")

        val spans = SeparateVideos.commentsInsidePoints(listOf(span(1, 1_000, 2_000), span(2, 4_000, 9_000), span(3, 5_000, 12_000)), points.take(3))

        assertEquals(listOf(1_000L to 2_000L, 4_000L to 5_000L, 5_000L to 10_000L), spans.map { it.startMs to it.endMs })
    }

    @Test
    fun `a new export gets a folder that does not exist`(@TempDir dir: File) {
        assertEquals("v1.2-points", SeparateVideos.folder(dir, "v1.2", "points").name)
        File(dir, "v1.2-points").mkdirs()
        File(dir, "v1.2-points_1").mkdirs()
        assertEquals("v1.2-points_2", SeparateVideos.folder(dir, "v1.2", "points").name)
    }

    @Test
    fun `only an export of points has separate videos`() {
        val edl = EdlV1(
            points = points.take(2),
            comments = listOf(CommentV1(id = 1, startMs = 14_000, durationMs = 4_000, text = "Ace", colorHex = "#FFFFFF")),
        )
        fun job(idleTrim: Boolean, separate: Boolean) = ExportPlanner.buildRenderPlan(
            ExportRenderPlanRequest(
                manifest = null,
                sourcePath = "match.mp4",
                edl = edl,
                score = ScoreV1(),
                preset = ExportPresetsIO.load().first(),
                resolution = ExportResolution("1080p", 1920, 1080),
                encoderLabel = "H.264 (libx264)",
                idleTrim = idleTrim,
                favoriteOnly = false,
                includeScoreboard = false,
                includeComments = true,
                outputPath = "out",
                separateVideos = separate,
            ),
        ).job

        val separate = job(idleTrim = true, separate = true)
        assertEquals(SeparateVideos("match", "mp4", mapOf("p1" to 1, "p2" to 2), 2), separate.separateVideos)
        assertEquals(5_000L, separate.commentOverlayTimeline.single().endMs)
        assertNull(job(idleTrim = false, separate = true).separateVideos)
        val joined = job(idleTrim = true, separate = false)
        assertNull(joined.separateVideos)
        assertEquals(8_000L, joined.commentOverlayTimeline.single().endMs)
    }
}
