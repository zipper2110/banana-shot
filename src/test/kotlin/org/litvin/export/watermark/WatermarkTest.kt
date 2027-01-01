package org.litvin.export.watermark

import org.junit.jupiter.api.io.TempDir
import org.litvin.ExportPreset
import org.litvin.RenderJob
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.export.ExportPassPlanner
import org.litvin.export.ExportPlanner
import org.litvin.export.ExportRenderPlanRequest
import org.litvin.export.ExportResolution
import org.litvin.export.preview.ExportPreviewOverlay
import org.litvin.export.preview.ExportPreviewTimeline
import org.litvin.export.preview.PreviewOverlay
import org.litvin.export.scoreboard.ScoreboardFonts
import org.litvin.points.AutoMarkV1
import org.litvin.points.CommentPosition
import org.litvin.points.CommentV1
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.points.ReplayEffect
import org.litvin.points.ReplayV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.stats.StatsCardVideo
import org.litvin.shared.util.BundledFonts
import java.awt.geom.Rectangle2D
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B-101: the watermark on videos with detected points. */
class WatermarkTest {
    private fun hand(id: String, startMs: Int, endMs: Int, favorite: Boolean = false) =
        PointV1(id = id, startMs = startMs, endMs = endMs, favorite = favorite)

    private fun found(id: String, startMs: Int, endMs: Int, replays: List<ReplayV1> = emptyList()) =
        PointV1(id = id, startMs = startMs, endMs = endMs, auto = AutoMarkV1(), replays = replays)

    private fun job(
        points: List<PointV1>,
        onlyPoints: Boolean = true,
        favoriteOnly: Boolean = false,
        separate: Boolean = false,
        scoreboard: Boolean = true,
        settings: ScoreboardSettingsV1 = ScoreboardSettingsV1(),
        adjustments: AdjustmentsV1 = AdjustmentsV1(),
        comments: List<CommentV1> = emptyList(),
        resolution: ExportResolution = ExportResolution("1080p", 1920, 1080),
    ): RenderJob = ExportPlanner.buildRenderPlan(
        ExportRenderPlanRequest(
            manifest = null,
            sourcePath = "input.mp4",
            edl = EdlV1(points = points, comments = comments),
            score = ScoreV1(
                outcomes = points.associate { it.id to Outcome.P1 }, player1Name = "A", player2Name = "B", scoreboard = settings,
            ),
            preset = ExportPreset(id = "balanced", label = "Balanced"),
            resolution = resolution,
            encoderLabel = "H.264 (libx264)",
            idleTrim = onlyPoints,
            favoriteOnly = favoriteOnly,
            includeScoreboard = scoreboard,
            includeComments = comments.isNotEmpty(),
            outputPath = "out.mp4",
            sourceDurationMs = 600_000,
            adjustments = adjustments,
            separateVideos = separate,
        ),
    ).job

    // ----- Which exports have it -----

    @Test
    fun `only an export with a detected point has the watermark`() {
        val handMade = listOf(hand("a", 0, 5_000), hand("b", 10_000, 15_000))
        val mixed = listOf(hand("a", 0, 5_000, favorite = true), found("b", 10_000, 15_000))

        assertNull(job(handMade).watermarkCorner)
        assertNull(job(handMade, onlyPoints = false).watermarkCorner)
        assertNotNull(job(mixed).watermarkCorner)
        assertNotNull(job(mixed, onlyPoints = false).watermarkCorner)
        assertNull(job(mixed, favoriteOnly = true).watermarkCorner, "The only favorite is a point of the user")
        assertNotNull(job(mixed, scoreboard = false).watermarkCorner, "The watermark does not need the scoreboard")
    }

    @Test
    fun `a full video uses only the points inside its trim`() {
        val points = listOf(hand("a", 20_000, 25_000), found("b", 100_000, 105_000))

        assertNull(job(points, onlyPoints = false, adjustments = AdjustmentsV1(trimStartMs = 0, trimEndMs = 60_000)).watermarkCorner)
        assertNotNull(job(points, onlyPoints = false, adjustments = AdjustmentsV1(trimStartMs = 50_000, trimEndMs = 200_000)).watermarkCorner)
    }

    @Test
    fun `the switch turns the watermark off and keeps the line with the app name`() {
        val points = listOf(found("a", 0, 5_000))

        val off = job(points, settings = ScoreboardSettingsV1(showWatermark = false))
        val on = job(points)

        assertNull(off.watermarkCorner)
        assertNotNull(on.watermarkCorner)
        assertTrue(on.scoreboardSettings.showAppCredit, "The switch of the line keeps its value")
    }

    @Test
    fun `a separate video has it only for a detected point and starts at zero`(@TempDir dir: File) {
        val job = job(listOf(hand("a", 0, 5_000), found("b", 10_000, 90_000), found("c", 100_000, 102_000)), separate = true)
        val outputs = job.separateVideos!!.outputs(job.edlSnapshot, emptyList(), null, emptyList())
        val marks = outputs.map { WatermarkPasses.of(job, it.passes, 95_000) }

        assertNull(marks[0])
        // The second video starts at 5 s of the joined timeline. Its words roll out 0.5 s after its own start.
        val lines = watermarkLines(marks[1]!!.writeVideo(outputs[1].passes.single() as ExportPassPlanner.Video, dir.resolve("b.ass")))
        assertEquals("0:00:05.50", lines.first { "\\t(" in it }.split(",")[1])
        val short = watermarkLines(marks[2]!!.writeVideo(outputs[2].passes.single() as ExportPassPlanner.Video, dir.resolve("c.ass")))
        assertTrue(short.none { "\\t(" in it })
        assertTrue(short.any { WatermarkAss.NAME in it }, "A very short video starts open")
    }

    // ----- The clock -----

    @Test
    fun `the words roll out from the ball at the start, and then it stays open`() {
        val length = 300_000L
        assertEquals(0.0, WatermarkClock.openness(0, length), 1e-9)
        assertEquals(0.0, WatermarkClock.openness(500, length), 1e-9)
        assertEquals(0.5, WatermarkClock.openness(900, length), 1e-9)
        assertEquals(1.0, WatermarkClock.openness(1_300, length), 1e-9)
        assertEquals(1.0, WatermarkClock.openness(60_400, length), 1e-9)
        assertEquals(1.0, WatermarkClock.openness(300_000, length), 1e-9)
    }

    @Test
    fun `a very short video starts open`() {
        assertEquals(1.0, WatermarkClock.openness(0, 2_299))
        assertEquals(0.0, WatermarkClock.openness(0, 2_300), 1e-9)
        assertEquals(1.0, WatermarkClock.openness(0, null), "A video with no known length starts open")
    }

    @Test
    fun `two passes give the same pieces as one`() {
        val whole = WatermarkClock.pieces(0, 200_000, 200_000)
        val parts = WatermarkClock.pieces(0, 710, 200_000) + WatermarkClock.pieces(710, 200_000, 200_000)

        assertEquals(0L, parts.first().startMs)
        assertEquals(200_000L, parts.last().endMs)
        parts.zipWithNext { a, b ->
            assertEquals(a.endMs, b.startMs)
            assertEquals(a.to, b.from, 1e-9)
        }
        for (piece in whole) assertEquals(piece.from, WatermarkClock.openness(piece.startMs, 200_000), 1e-9)
    }

    @Test
    fun `only the first part of an export has the animation`(@TempDir dir: File) {
        // The replay plays 20 s at half speed: 40 s after the point of 30 s. The next point starts at 70 s of the video.
        val replay = ReplayV1(startMs = 5_000, endMs = 25_000, speed = 0.5, effect = ReplayEffect.CUT)
        val job = job(listOf(found("a", 0, 30_000, listOf(replay)), found("b", 40_000, 100_000)))
        val passes = ExportPassPlanner.plan(keeps = job.edlSnapshot, replays = job.replays)
        assertEquals(listOf(0L, 30_000L, 70_000L), passes.map { it.progressBaseMs })
        val watermark = WatermarkPasses.of(job, passes, 90_000)!!

        val first = watermarkLines(watermark.writeVideo(passes[0] as ExportPassPlanner.Video, dir.resolve("first.ass")))
        assertFalse(first.first().let { WatermarkAss.NAME in it }, "It starts with only the ball")
        assertEquals("0:00:00.50", first.first { "\\t(" in it }.split(",")[1])
        assertEquals("0:00:01.30", first.last { "\\t(" in it }.split(",")[2])
        val replayFile = dir.resolve("replay.ass").also { watermark.writeReplay(passes[1] as ExportPassPlanner.Replay, it) }
        val second = watermarkLines(watermark.writeVideo(passes[2] as ExportPassPlanner.Video, dir.resolve("second.ass")))
        for (lines in listOf(watermarkLines(replayFile), second)) {
            assertTrue(lines.none { "\\t(" in it })
            assertTrue(lines.any { WatermarkAss.LINE in it }, "It stays open")
        }
    }

    @Test
    fun `the animation starts after a card at the start of the video`(@TempDir dir: File) {
        val job = job(listOf(found("a", 0, 30_000)))
        val video = ExportPassPlanner.plan(keeps = job.edlSnapshot).single() as ExportPassPlanner.Video
        val card = ExportPassPlanner.Card(StatsCardVideo(emptyList(), 5_000), freezeAtMs = 0L, progressBaseMs = 0L)
        val passes = listOf(card, video.copy(progressBaseMs = 5_000))

        val lines = watermarkLines(WatermarkPasses.of(job, passes, 30_000)!!.writeVideo(passes[1] as ExportPassPlanner.Video, dir.resolve("a.ass")))

        assertEquals("0:00:00.50", lines.first { "\\t(" in it }.split(",")[1])
    }

    @Test
    fun `the watermark does not hide the line with the app name in the scoreboard`(@TempDir dir: File) {
        val job = job(listOf(found("a", 0, 30_000)))
        val passes = ExportPassPlanner.plan(keeps = job.edlSnapshot)
        val text = WatermarkPasses.of(job, passes, 30_000)!!.writeVideo(passes.single() as ExportPassPlanner.Video, dir.resolve("a.ass")).readText()

        assertTrue(ScoreboardSettingsV1.APP_CREDIT in text)
        assertTrue(",Board," in text)
        assertTrue(WatermarkAss.LINE in text)
    }

    // ----- The corner -----

    @Test
    fun `the corner is not the corner of the scoreboard`() {
        val points = listOf(found("a", 0, 5_000))
        fun corner(position: ScoreboardPosition, scoreboard: Boolean = true) =
            job(points, settings = ScoreboardSettingsV1(position = position), scoreboard = scoreboard).watermarkCorner

        assertEquals(ScoreboardPosition.BOTTOM_RIGHT, corner(ScoreboardPosition.TOP_LEFT))
        assertEquals(ScoreboardPosition.BOTTOM_RIGHT, corner(ScoreboardPosition.BOTTOM_LEFT))
        assertEquals(ScoreboardPosition.BOTTOM_LEFT, corner(ScoreboardPosition.BOTTOM_RIGHT))
        assertEquals(ScoreboardPosition.BOTTOM_RIGHT, corner(ScoreboardPosition.BOTTOM_RIGHT, scoreboard = false))
    }

    @Test
    fun `a wide scoreboard at the bottom of a vertical video moves the watermark up`() {
        val job = job(
            listOf(found("a", 0, 5_000)),
            settings = ScoreboardSettingsV1(position = ScoreboardPosition.BOTTOM_LEFT, sizePercent = 200),
            resolution = ExportResolution("vertical", 1080, 1920),
        )

        assertEquals(ScoreboardPosition.TOP_RIGHT, job.watermarkCorner)
    }

    @Test
    fun `only a comment that stays in the corner moves the watermark`() {
        fun corner(durationMs: Int) = job(
            listOf(found("a", 0, 60_000)),
            comments = listOf(CommentV1(id = 1, startMs = 0, durationMs = durationMs, text = "Our club", position = CommentPosition(0.9, 0.96))),
        ).watermarkCorner

        assertEquals(ScoreboardPosition.BOTTOM_LEFT, corner(60_000))
        assertEquals(ScoreboardPosition.BOTTOM_RIGHT, corner(3_000))
    }

    // ----- The drawing -----

    @Test
    fun `the ball has holes with the opposite direction`() {
        val areas = WatermarkAss.ballPath(420.0).split("m ").filter { it.isNotBlank() }.map { contour ->
            val numbers = contour.replace("l", " ").trim().split(Regex("\\s+")).map(String::toDouble)
            val points = numbers.chunked(2)
            points.indices.sumOf { i ->
                val (x0, y0) = points[i]
                val (x1, y1) = points[(i + 1) % points.size]
                x0 * y1 - x1 * y0
            } / 2
        }

        // The middle part and the two parts behind the seams, and the play triangle as a hole.
        assertEquals(4, areas.size)
        assertEquals(1, areas.count { it > 0 }.coerceAtMost(areas.count { it < 0 }), "One hole")
    }

    @Test
    fun `the closed watermark is only the ball, and it stays at the same edge`() {
        for (corner in ScoreboardPosition.entries) {
            val open = WatermarkAss.events(corner, 1.0, 1.0, 0.0, 0.0, 1920.0, 1080.0)
            val closed = WatermarkAss.events(corner, 0.0, 0.0, 0.0, 0.0, 1920.0, 1080.0)
            assertEquals(6, open.size)
            assertEquals(2, closed.size)
            val x = Regex("""\\pos\(([0-9.]+),""").find(closed.last())!!.groupValues[1].toDouble()
            val left = corner == ScoreboardPosition.TOP_LEFT || corner == ScoreboardPosition.BOTTOM_LEFT
            // The margin is 1.4 % of the width (6 % at the bottom right), and the ball is 1.9 em of 1.755 % of the width.
            val expected = if (left) 58.9 else if (corner == ScoreboardPosition.BOTTOM_RIGHT) 1920 - 147.2 else 1920 - 58.9
            assertEquals(expected, x, 0.1)
        }
    }

    @Test
    fun `the text at the bottom right ends before the channel icon of YouTube`() {
        val line = WatermarkAss.events(ScoreboardPosition.BOTTOM_RIGHT, 1.0, 1.0, 0.0, 0.0, 1920.0, 1080.0).last { WatermarkAss.LINE in it }
        fun value(tag: String) = Regex("""\\$tag\(?([0-9.]+)""").find(line)!!.groupValues[1].toDouble()
        val width = ScoreboardFonts.textWidth(WatermarkAss.LINE, BundledFonts.INTER, true, value("fs"), value("fsp"))

        assertEquals(1920 - 0.06 * 1920, value("pos") + width, 2.0)
    }

    // ----- The preview -----

    @Test
    fun `the preview shows the watermark as the export does`() {
        val replay = ReplayV1(startMs = 5_000, endMs = 25_000, speed = 0.5, effect = ReplayEffect.CUT)
        val job = job(listOf(found("a", 0, 30_000, listOf(replay)), found("b", 40_000, 100_000)))
        val timeline = ExportPreviewTimeline.of(job, 600_000)
        val area = Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)

        assertEquals(0.0, timeline.watermarkAt(job, 0, 0)!!, 1e-9)
        assertEquals(0.5, timeline.watermarkAt(job, 0, 900)!!, 1e-9)
        assertEquals(1.0, timeline.watermarkAt(job, 0, 10_000)!!, 1e-9)
        assertEquals(1.0, timeline.watermarkAt(job, 1, 60_400)!!, 1e-9)
        assertTrue(ExportPreviewOverlay.events(job, PreviewOverlay.Video(10_000), area, 1.0).any { WatermarkAss.LINE in it })
        assertTrue(ExportPreviewOverlay.events(job, PreviewOverlay.Video(10_000), area, 1.0).any { ScoreboardSettingsV1.APP_CREDIT in it })
        assertTrue(ExportPreviewOverlay.events(job, PreviewOverlay.Video(10_000), area).none { WatermarkAss.LINE in it })
    }

    @Test
    fun `the preview of the source has the corner of the export and follows the switch`() {
        var content: WatermarkPreview.Content? = WatermarkPreview.Content(
            boards = emptyList(), settings = ScoreboardSettingsV1(), videoMs = 600_000, hasReplayBadge = false,
        )
        val preview = WatermarkPreview { content }
        val area = Rectangle2D.Double(100.0, 50.0, 1280.0, 720.0)

        assertTrue(preview.isShown)
        assertEquals(ScoreboardPosition.BOTTOM_RIGHT, preview.corner(1280, 720))
        assertEquals(6, preview.events(area).size)
        val box = preview.box(area)!!
        assertEquals(1380 - 0.06 * 1280, box.maxX, 0.1)

        content = null
        assertFalse(preview.isShown)
        assertNull(preview.box(area))
        assertTrue(preview.events(area).isEmpty())
    }

    private fun watermarkLines(file: File): List<String> =
        file.readLines().filter { line -> line.startsWith("Dialogue: 90") && line.substringAfter(' ').substringBefore(',').toInt() in 900..905 }
}
