package org.litvin.export

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.litvin.ApplicationLayout
import org.litvin.CompletedRender
import org.litvin.ExportPresetsIO
import org.litvin.RenderJob
import org.litvin.RenderQueueManager
import org.litvin.RenderStatus
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.ColorKeyV1
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.media.FfprobeSourceFileProbe
import org.litvin.media.SourceFormats
import org.litvin.media.SourceVideo
import org.litvin.points.PointV1
import org.litvin.points.ReplayFreeze
import org.litvin.points.ReplayV1
import org.litvin.points.ReplayZoom
import org.litvin.stats.StatsCardVideo
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * B-100: the export of four files with a different frame rate and sound, with the real ffmpeg. Each file shows a white
 * flash of 0.1 s and plays a beep at each full second, so the test can measure the picture and the sound of the result.
 * It skips when ffmpeg is not on this computer.
 */
class MixedFilesExportTest {
    @TempDir
    lateinit var dir: File

    private val layout = ApplicationLayout.current()

    /** The files: 29.97 fps stereo, 50 fps mono with 44.1 kHz, 50 fps with no sound, and 29.97 fps stereo. */
    private val source by lazy {
        val files = listOf(
            clip("a.mp4", "30000/1001", "48000", 2),
            clip("b.mp4", "50", "44100", 1),
            clip("c.mp4", "50", null, 0),
            clip("d.mp4", "30000/1001", "48000", 2),
        )
        val infos = files.map { checkNotNull(FfprobeSourceFileProbe { layout.ffprobeExecutable }.probe(it.path)) }
        assertEquals(emptyList(), SourceFormats.differences(infos))
        val edl = File(dir, SourceVideo.EDL_FILE_NAME)
        SourceVideo.write(edl, infos.map { it.file })
        SourceVideo.of(edl.absolutePath)
    }

    private val silentPart by lazy { source.parts[2] }

    /** The points: in one file, across each file boundary, and in the file with no sound. */
    private val points = listOf(
        PointV1(id = "1", startMs = 500, endMs = 2_500),
        PointV1(id = "2", startMs = 3_500, endMs = 5_500),
        PointV1(id = "3", startMs = 7_500, endMs = 8_500),
        PointV1(id = "4", startMs = 9_300, endMs = 10_700),
        PointV1(id = "5", startMs = 11_500, endMs = 13_500),
    )

    /** One range of the source in the result. The result stops at [freezeAtMs] for [freezeMs]. */
    private data class Range(val startMs: Long, val endMs: Long, val speed: Double = 1.0, val freezeAtMs: Long? = null, val freezeMs: Long = 0) {
        val lengthMs: Long get() = Math.round((endMs - startMs) / speed) + freezeMs
        fun at(timeMs: Long): Long =
            Math.round((timeMs - startMs) / speed) + if (freezeAtMs != null && timeMs >= freezeAtMs) freezeMs else 0L
    }

    private fun range(point: PointV1) = Range(point.startMs.toLong(), point.endMs.toLong())

    @Test
    fun `points and replays keep the picture and the sound together at the file boundaries`() {
        assumeFfmpeg()
        val across = ReplayV1(3_500, 5_500, ReplayZoom(0.1, 0.1, 0.8), speed = 0.5, freeze = ReplayFreeze(4_700, 500))
        val slowFile = ReplayV1(12_300, 13_500, speed = 0.5)
        val job = job(points).copy(
            replays = listOf(ExportReplay("2", 5_500, across), ExportReplay("5", 13_500, slowFile)),
            statsCard = StatsCardVideo(listOf(ScoreboardScene(640.0, 360.0, emptyList())), pageDurationMs = 1_000),
        )
        run(job)

        val ranges = points.flatMap { point ->
            when (point.id) {
                "2" -> listOf(range(point), Range(3_500, 5_500, 0.5, 4_700, 500))
                "5" -> listOf(range(point), Range(12_300, 13_500, 0.5))
                else -> listOf(range(point))
            }
        }
        check(File(job.outputPath), ranges, extraMs = job.statsCard!!.durationMs, passes = 6)
    }

    @Test
    fun `each separate video has the same format`() {
        assumeFfmpeg()
        val job = job(points).copy(
            outputPath = dir.resolve("separate").path,
            separateVideos = SeparateVideos.of("M", "mp4", points, points),
        )
        run(job)

        val files = File(job.outputPath).listFiles()!!.sortedBy { it.name }
        assertEquals(points.size, files.size)
        files.zip(points).forEach { (file, point) -> check(file, listOf(range(point))) }
    }

    @Test
    fun `the full video with a color change at a file boundary has all files`() {
        assumeFfmpeg()
        val boundary = source.parts[1].offsetMs
        val job = job(emptyList()).copy(
            idleTrim = false,
            adjustments = AdjustmentsV1(colorKeys = listOf(ColorKeyV1(atMs = boundary + 200, saturation = 0.5f))),
        )
        run(job)

        check(File(job.outputPath), listOf(Range(0, source.durationMs!!)))
    }

    /**
     * Checks the format, the length, the flashes and the beeps of [file]. An export with replays or a card joins
     * [passes] parts. Each part can be some ms longer than its range, also for one file.
     */
    private fun check(file: File, ranges: List<Range>, extraMs: Long = 0, passes: Int = 0) {
        val info = checkNotNull(FfprobeSourceFileProbe { layout.ffprobeExecutable }.probe(file.path)) { file.name }
        assertEquals("50/1", info.picture!!.frameRate, file.name)
        assertEquals(48_000 to 2, info.sound!!.sampleRate to info.sound!!.channels, file.name)
        val expectedMs = ranges.sumOf { it.lengthMs } + extraMs
        assertTrue(abs(info.file.durationMs - expectedMs) <= 200, "${file.name} is ${info.file.durationMs} ms long, expected $expectedMs ms")

        val flashes = mutableListOf<Long>()
        val beeps = mutableListOf<Long>()
        var base = 0L
        ranges.forEach { range ->
            source.parts.forEach { part ->
                for (second in 0L..part.durationMs step 1_000) {
                    val time = part.offsetMs + second
                    if (second >= part.durationMs - 100 || time < range.startMs || time >= range.endMs) continue
                    flashes += base + range.at(time)
                    if (part != silentPart) beeps += base + range.at(time)
                }
            }
            base += range.lengthMs
        }
        val seen = flashes(file)
        val heard = beeps(file)
        assertOnsets("${file.name} flashes", flashes, seen, -50L..passes * 20L + 50)
        // The sound must stay with the picture that the result has.
        val withFlash = flashes.zip(seen).filter { it.first in beeps }.map { it.second }
        assertOnsets("${file.name} beeps", withFlash, heard, -45L..70L)
    }

    private fun assertOnsets(name: String, expected: List<Long>, actual: List<Long>, late: LongRange) {
        val good = expected.size == actual.size && expected.zip(actual).all { (e, a) -> a - e in late }
        assertTrue(good, "$name: expected $expected, actual $actual")
    }

    /** The start times of the flashes: the center of the picture changes from dark to white. */
    private fun flashes(file: File): List<Long> {
        val bytes = decode(file, "-map", "0:v:0", "-vf", "fps=100:start_time=0,crop=iw/4:ih/4,scale=1:1,format=gray", "-f", "rawvideo")
        return onsets(bytes.map { it.toInt() and 0xFF > 128 }, holdOff = 5) { it * 10L }
    }

    /** The start times of the beeps, from the loudest sample of each 5 ms. */
    private fun beeps(file: File): List<Long> {
        val bytes = decode(file, "-map", "0:a:0", "-af", "aresample=8000:async=1:first_pts=0", "-ac", "1", "-f", "s8")
        return onsets(bytes.toList().chunked(40) { part -> part.any { abs(it.toInt()) > 12 } }, holdOff = 40) { it * 5L }
    }

    /** The times at which [on] changes to true after it was false for more than [holdOff] steps. */
    private fun onsets(on: List<Boolean>, holdOff: Int, timeMs: (Int) -> Long): List<Long> {
        val result = mutableListOf<Long>()
        var off = holdOff + 1
        on.forEachIndexed { index, value ->
            if (value && off > holdOff) result += timeMs(index)
            off = if (value) 0 else off + 1
        }
        return result
    }

    private fun decode(file: File, vararg args: String): ByteArray {
        val process = ProcessBuilder(listOf(layout.ffmpegExecutable, "-v", "error", "-i", file.path) + args + "pipe:1")
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val bytes = process.inputStream.use { it.readBytes() }
        assertEquals(0, process.waitFor(), "ffmpeg reads ${file.name}")
        return bytes
    }

    private fun clip(name: String, rate: String, sampleRate: String?, channels: Int): File {
        val file = dir.resolve(name)
        val picture = "testsrc2=s=640x360:r=$rate:d=4,drawbox=y=60:h=300:c=black:t=fill," +
            "drawbox=y=60:h=300:c=white:t=fill:enable='lt(mod(t,1),0.1)',format=yuv420p"
        val sound = if (sampleRate == null) emptyList() else {
            listOf("-f", "lavfi", "-i", "aevalsrc='0.8*sin(2*PI*1000*t)*lt(mod(t,1),0.1)':d=4:s=$sampleRate", "-c:a", "aac", "-ac", "$channels")
        }
        val command = listOf(layout.ffmpegExecutable, "-y", "-v", "error", "-f", "lavfi", "-i", picture) + sound +
            listOf("-c:v", "libx264", "-preset", "ultrafast", "-g", "25", file.path)
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(0, process.waitFor(), output)
        return file
    }

    private fun job(points: List<PointV1>): RenderJob {
        val presets = ExportPresetsIO.load()
        return RenderJob(
            sourcePath = source.path,
            edlSnapshot = points,
            presetId = presets[ExportPresetsIO.defaultBalancedIndex(presets)].id,
            outWidth = 640,
            outHeight = 360,
            outputFrameRate = ExportSourceProbe.probe(source.path, layout.ffprobeExecutable).frameRate!!.ffmpegArgument,
            encoderLabel = "H.264 (libx264)",
            idleTrim = true,
            outputPath = dir.resolve("out.mp4").path,
        )
    }

    private fun run(job: RenderJob) {
        val ended = CountDownLatch(1)
        RenderQueueManager.enqueue(RenderQueueRequest(OWNER, job, Completed) { ended.countDown() })
        assertTrue(ended.await(120, TimeUnit.SECONDS), "the job ends")
        assertEquals(RenderStatus.COMPLETED, job.status, "${job.failureReason}\n${job.stderrTail}")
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

    private object Completed : CompletedRendersRepository {
        override fun loadAll(): List<CompletedRender> = emptyList()
        override fun append(job: RenderJob) = Unit
        override fun clear() = Unit
    }

    private companion object {
        const val OWNER = "mixed-files-test"
    }
}
