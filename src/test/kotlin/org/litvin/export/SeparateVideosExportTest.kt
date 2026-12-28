package org.litvin.export

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.litvin.ActiveQueueSnapshot
import org.litvin.ApplicationLayout
import org.litvin.CommentOverlaySpan
import org.litvin.CompletedRender
import org.litvin.ExportPresetsIO
import org.litvin.RenderJob
import org.litvin.RenderQueueManager
import org.litvin.RenderStatus
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.points.PointV1
import org.litvin.points.ReplayV1
import org.litvin.stats.StatsCardVideo
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * B-91: the export queue writes each point to its own file. The test runs the real ffmpeg on the test video of 4.48 s.
 * It skips when ffmpeg is not on this computer.
 */
class SeparateVideosExportTest {
    @TempDir
    lateinit var dir: File

    private val layout = ApplicationLayout.current()
    private val completed = mutableListOf<RenderJob>()

    @Test
    fun `each point, with its replay, and the card are playable files of the correct length`() {
        assumeFfmpeg()
        val points = listOf(point("a", 0, 1_000), point("b", 1_500, 3_000), point("c", 3_000, 4_000))
        val job = job(points).copy(
            includeComments = true,
            commentOverlayTimeline = listOf(CommentOverlaySpan(1, 1_100L, 2_000L, "Ace", "#FFFFFF")),
            replays = listOf(ExportReplay("b", 3_000, ReplayV1(startMs = 2_000, endMs = 2_500, speed = 0.5))),
            statsCard = StatsCardVideo(listOf(ScoreboardScene(1600.0, 1080.0, emptyList())), pageDurationMs = 1_000),
        )

        run(job)

        assertEquals(RenderStatus.COMPLETED, job.status, "${job.failureReason}\n${job.stderrTail}")
        val folder = File(job.outputPath)
        val expected = mapOf(
            "M-point-01.mp4" to 1_000L,
            "M-point-02.mp4" to 1_500L + 1_000L,
            "M-point-03.mp4" to 1_000L,
            "M-statistics.mp4" to job.statsCard!!.durationMs,
        )
        assertEquals(expected.keys.toList(), folder.list()!!.sorted())
        expected.forEach { (name, ms) ->
            val actual = checkNotNull(ExportSourceProbe.probe(File(folder, name).path, layout.ffprobeExecutable).durationMs) { name }
            assertTrue(abs(actual - ms) <= 150, "$name is $actual ms long, expected $ms ms")
        }
        assertEquals(folder.listFiles()!!.sumOf { it.length() }, job.bytesWritten)
        assertEquals(1.0, job.progress)
        assertEquals(listOf(job), completed)
        assertEquals(listOf(folder.name), dir.list()!!.toList(), "no partial file stays")
    }

    @Test
    fun `a new export does not write to a folder that exists, and a continued export keeps its complete files`() {
        assumeFfmpeg()
        val points = listOf(point("a", 0, 500), point("b", 1_000, 1_500))
        val existing = dir.resolve("M-points").apply { mkdirs() }
        existing.resolve("M-point-01.mp4").writeText("complete")

        val new = job(points)
        run(new)
        assertEquals(dir.resolve("M-points_1").path, new.outputPath)
        assertTrue(File(new.outputPath, "M-point-01.mp4").length() > 1_000)
        assertEquals(listOf("M-point-01.mp4"), existing.list()!!.toList())

        val continued = job(points).copy(separateFolderMade = true)
        run(continued)
        assertEquals(RenderStatus.COMPLETED, continued.status, continued.failureReason)
        assertEquals(existing.path, continued.outputPath)
        assertEquals("complete", existing.resolve("M-point-01.mp4").readText())
        assertTrue(existing.resolve("M-point-02.mp4").length() > 1_000)
    }

    @Test
    fun `a cancel keeps the complete files and deletes the partial file`() {
        assumeFfmpeg()
        val points = (0 until 40).map { point("p$it", it * 100, it * 100 + 400) }
        val job = job(points)
        val folder = File(job.outputPath)
        val cancelAfterTheFirstFile: (ActiveQueueSnapshot) -> Unit = {
            if (folder.list().orEmpty().isNotEmpty()) RenderQueueManager.cancelCurrent(OWNER)
        }
        RenderQueueManager.addObserver(OWNER, cancelAfterTheFirstFile)
        try {
            run(job)
        } finally {
            RenderQueueManager.removeObserver(OWNER, cancelAfterTheFirstFile)
        }

        assertEquals(RenderStatus.CANCELED, job.status)
        val files = folder.listFiles()!!
        assertTrue(files.size in 1 until points.size, "${files.size} files")
        files.forEach { assertTrue(ExportSourceProbe.probe(it.path, layout.ffprobeExecutable).durationMs != null, it.name) }
        assertEquals(listOf(folder.name), dir.list()!!.toList(), "no partial file stays")
        assertTrue(completed.isEmpty())
    }

    private fun point(id: String, startMs: Int, endMs: Int) = PointV1(id = id, startMs = startMs, endMs = endMs)

    private fun job(points: List<PointV1>): RenderJob {
        val presets = ExportPresetsIO.load()
        return RenderJob(
            sourcePath = File(javaClass.getResource("/media/ui-smoke.mp4")!!.toURI()).absolutePath,
            edlSnapshot = points,
            presetId = presets[ExportPresetsIO.defaultBalancedIndex(presets)].id,
            outWidth = 720,
            outHeight = 486,
            encoderLabel = "H.264 (libx264)",
            idleTrim = true,
            outputPath = dir.resolve("M-points").path,
            separateVideos = SeparateVideos.of("M", "mp4", points, points),
        )
    }

    private fun run(job: RenderJob) {
        val ended = CountDownLatch(1)
        RenderQueueManager.enqueue(RenderQueueRequest(OWNER, job, Completed()) { ended.countDown() })
        assertTrue(ended.await(60, TimeUnit.SECONDS), "the job ends")
    }

    private fun assumeFfmpeg() = assumeTrue(
        listOf(layout.ffmpegExecutable, layout.ffprobeExecutable).all { runs(listOf(it, "-hide_banner", "-version")) },
        "ffmpeg is not available",
    )

    private fun runs(command: List<String>): Boolean = try {
        val process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0
    } catch (_: Exception) {
        false
    }

    private inner class Completed : CompletedRendersRepository {
        override fun loadAll(): List<CompletedRender> = emptyList()
        override fun append(job: RenderJob) { completed += job }
        override fun clear() = Unit
    }

    private companion object {
        const val OWNER = "separate-videos-test"
    }
}
