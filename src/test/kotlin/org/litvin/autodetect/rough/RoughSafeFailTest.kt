package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectProblem
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Safe fail of the Rough run: each fault that a Kotlin exception can show ends as a failed state with an error code
 * ([DetectErrors]) and the log file, never as a run that does not end. The fake ffprobe programs are Windows batch files.
 */
class RoughSafeFailTest {
    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    private fun models(dir: File): File = File(dir, "models").apply {
        mkdirs()
        File(this, RoughPipeline.DINO_FILE).writeText("")
        File(this, RoughPipeline.RALLY_FILE).writeText("")
    }

    /** A fake program: a batch file with [lines]. */
    private fun fake(dir: File, name: String, vararg lines: String): String =
        File(dir, "$name.cmd").apply { writeText((listOf("@echo off") + lines).joinToString("\r\n") + "\r\n") }.absolutePath

    /** Starts a run of [runner] on a file that is not a video, and waits until it ends (at most [seconds]). */
    private fun runToEnd(runner: OnnxRoughRunner, dir: File, seconds: Int = 30, during: () -> Unit = {}): DetectState {
        val project = File(dir, "project").apply { mkdirs() }
        val video = File(dir, "v.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        assertTrue(runner.start(project, "run1", video, DetectSettings(ballPass = false), null, null))
        during()
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (runner.state is DetectState.Running && System.nanoTime() < end) Thread.sleep(50)
        return runner.state
    }

    private fun failed(state: DetectState): DetectState.Failed {
        assertTrue(state is DetectState.Failed, "the run did not fail: $state")
        return state as DetectState.Failed
    }

    @Test
    fun `no model files - a failed state with the no-models code and the log file`(@TempDir dir: File) {
        val runner = OnnxRoughRunner(File(dir, "none"), File(dir, "work"), "ffmpeg", "ffprobe")
        val f = failed(runToEnd(runner, dir))
        assertEquals(DetectErrors.noModels(File(dir, "none")), f.message)
        assertNotNull(f.logFile)
        assertTrue(f.logFile!!.readText().contains("@error ${DetectErrors.NO_MODELS} "))
        assertTrue(File(f.logFile!!.parentFile, "error.log").isFile)
    }

    @Test
    fun `no write access to the work folder - a failed state with the work-folder code`(@TempDir dir: File) {
        // the work root is a file: the work folder cannot be made
        val root = File(dir, "work").apply { writeText("") }
        val runner = OnnxRoughRunner(models(dir), root, "ffmpeg", "ffprobe")
        val f = failed(runToEnd(runner, dir))
        assertEquals(DetectErrors.workFolder(File(root, "run1")), f.message)
        assertNull(f.logFile)
    }

    @Test
    fun `ffprobe is not there - a failed state with the tool-start code, not a crash`(@TempDir dir: File) {
        val runner = OnnxRoughRunner(models(dir), File(dir, "work"), "ffmpeg", File(dir, "no-ffprobe").absolutePath)
        val f = failed(runToEnd(runner, dir))
        // the error number 2 (no such file) on Windows, Linux and macOS
        assertEquals("${DetectErrors.TOOL_START} no-ffprobe 2", f.message)
    }

    @Test
    fun `ffprobe ends with an error - a failed state with the bad-video code`(@TempDir dir: File) {
        assumeTrue(windows)
        val runner = OnnxRoughRunner(models(dir), File(dir, "work"), "ffmpeg", fake(dir, "ffprobe", "exit /b 1"))
        assertEquals(DetectErrors.badVideo(File("v.mp4")), failed(runToEnd(runner, dir)).message)
    }

    @Test
    fun `a video with no video packets - a failed state with the no-pictures code`(@TempDir dir: File) {
        assumeTrue(windows)
        val runner = OnnxRoughRunner(models(dir), File(dir, "work"), "ffmpeg", fake(dir, "ffprobe", "exit /b 0"))
        assertEquals(DetectErrors.noPictures(File("v.mp4")), failed(runToEnd(runner, dir)).message)
    }

    @Test
    fun `a stop while ffprobe waits ends the run at once as stopped`(@TempDir dir: File) {
        assumeTrue(windows)
        val runner = OnnxRoughRunner(models(dir), File(dir, "work"), "ffmpeg", fake(dir, "ffprobe", "ping -n 60 127.0.0.1 >nul"))
        val t0 = System.nanoTime()
        val state = runToEnd(runner, dir, seconds = 20) {
            Thread.sleep(1500)
            runner.stop()
        }
        val f = failed(state)
        assertNull(f.message, "a stop is not an error")
        assertTrue((System.nanoTime() - t0) / 1e9 < 15, "the stop took too long")
    }

    /**
     * A fake ffmpeg with the GPU method d3d11va, and a fake ffprobe with 8-bit frames. Each read adds one line ("gpu" or
     * "cpu") to the file [reads]; then it runs the line [gpu] or [cpu]. The displayed frame of [small] is 1920 x 2.
     */
    private class FakeReads(val media: RoughMedia, val ffmpeg: String, val reads: File, val video: File) {
        val small = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 2, doubleArrayOf(0.0, 1.0), 1920, 2)
        val stopped = AtomicBoolean(false)

        fun lines(): List<String> = if (reads.isFile) reads.readLines().map { it.trim() } else emptyList()

        fun read(keyOnly: Boolean = false): List<ByteArray?> =
            media.framesAt(video, small, doubleArrayOf(1.0), keyOnly, 0.0) { stopped.get() }

        fun readAndStop(keyOnly: Boolean): Result<List<ByteArray?>> = stopDuring(reads, stopped) { read(keyOnly) }
    }

    private companion object {
        /**
         * Runs [body] and stops it as [OnnxRoughRunner.stop] does (the flag [stopped], then the processes) while its
         * process waits. The process writes the file [started].
         */
        fun <T> stopDuring(started: File, stopped: AtomicBoolean = AtomicBoolean(false), body: () -> T): Result<T> {
            val result = CompletableFuture.supplyAsync { runCatching(body) }
            val end = System.nanoTime() + 20_000_000_000L
            while (!started.isFile && System.nanoTime() < end) Thread.sleep(20)
            Thread.sleep(500)
            stopped.set(true)
            RoughMedia.stopAll()
            return result.get(40, TimeUnit.SECONDS)
        }
    }

    /** A fake program that waits on its first call (it writes the file [started]) and runs [lines] on the next calls. */
    private fun fakeFirstWaits(dir: File, name: String, started: File, vararg lines: String): String =
        fake(dir, name, "if exist \"${started.absolutePath}\" goto next", "echo started>\"${started.absolutePath}\"",
            "ping -n 20 127.0.0.1 >nul", "exit /b 1", ":next", *lines)

    private fun fakeReads(dir: File, gpu: String, cpu: String, pixFmt: String = "yuv420p"): FakeReads {
        val reads = File(dir, "reads.txt")
        val ffmpeg = fake(dir, "ffmpeg",
            "if \"%~2\"==\"-hwaccels\" echo Hardware acceleration methods:",
            "if \"%~2\"==\"-hwaccels\" echo d3d11va",
            "if \"%~2\"==\"-hwaccels\" exit /b 0",
            "if not \"%~3\"==\"-hwaccel\" goto cpu",
            "echo gpu>>\"${reads.absolutePath}\"",
            gpu,
            "exit /b 1",
            ":cpu",
            "echo cpu>>\"${reads.absolutePath}\"",
            cpu,
            "exit /b 0")
        val ffprobe = fake(dir, "ffprobe", "echo {\"streams\":[{\"pix_fmt\":\"$pixFmt\"}]}")
        return FakeReads(RoughMedia(ffmpeg, ffprobe), ffmpeg, reads, File(dir, "v.mp4").apply { writeText("v") })
    }

    @Test
    fun `a stop during a GPU read does not mark the method as failed and starts no CPU read`(@TempDir dir: File) {
        assumeTrue(windows)
        val fake = fakeReads(dir, gpu = "ping -n 20 127.0.0.1 >nul", cpu = "rem no picture")
        val result = fake.readAndStop(keyOnly = false)
        assertEquals("d3d11va", RoughMedia.HwDecode.method(fake.ffmpeg), "the next run of this app session reads on the GPU")
        assertEquals(listOf("gpu"), fake.lines(), "no CPU read after the stop")
        assertTrue(result.exceptionOrNull() is InterruptedException, "a stopped read gives no pictures: $result")
        // the next part of the same reader starts no program
        assertThrows<InterruptedException> { fake.read() }
        assertEquals(listOf("gpu"), fake.lines())
    }

    @Test
    fun `a stop during a CPU read gives no empty pictures`(@TempDir dir: File) {
        assumeTrue(windows)
        val fake = fakeReads(dir, gpu = "rem not used", cpu = "ping -n 20 127.0.0.1 >nul")
        // one keyframe: too few for the GPU
        val result = fake.readAndStop(keyOnly = true)
        assertEquals(listOf("cpu"), fake.lines())
        assertTrue(result.exceptionOrNull() is InterruptedException, "a stopped read gives no pictures: $result")
    }

    @Test
    fun `a GPU read that fails with no stop marks the method as failed and the CPU gives the pictures`(@TempDir dir: File) {
        assumeTrue(windows)
        val frame = File(dir, "frame.txt").apply { writeText("A".repeat(1920 * 2 * 3)) }
        val fake = fakeReads(dir, gpu = "rem the GPU decode fails", cpu = "type \"${frame.absolutePath}\"")
        assertEquals(frame.readText(), fake.read().single()?.toString(Charsets.US_ASCII))
        assertEquals(listOf("gpu", "cpu"), fake.lines())
        assertNull(RoughMedia.HwDecode.method(fake.ffmpeg), "the next reads use the CPU")
        fake.read()
        assertEquals(listOf("gpu", "cpu", "cpu"), fake.lines())
    }

    @Test
    fun `the packet read that starts after a stop ends at once`(@TempDir dir: File) {
        assumeTrue(windows)
        val media = RoughMedia("ffmpeg", fake(dir, "ffprobe", "ping -n 20 127.0.0.1 >nul"))
        val t0 = System.nanoTime()
        assertThrows<InterruptedException> { media.probe(File(dir, "v.mp4")) { true } }
        assertTrue((System.nanoTime() - t0) / 1e9 < 10, "the read waited for ffprobe")
    }

    @Test
    fun `a stop during the read of the GPU methods keeps no empty list`(@TempDir dir: File) {
        assumeTrue(windows)
        val started = File(dir, "started.txt")
        val ffmpeg = fakeFirstWaits(dir, "ffmpeg", started, "echo Hardware acceleration methods:", "echo d3d11va")
        val result = stopDuring(started) { RoughMedia.HwDecode.method(ffmpeg) }
        assertEquals("d3d11va", RoughMedia.HwDecode.method(ffmpeg), "the next read of the app session")
        assertTrue(result.exceptionOrNull() is InterruptedException, "$result")
    }

    @Test
    fun `a stop during the read of the frame format keeps no unknown format`(@TempDir dir: File) {
        assumeTrue(windows)
        val started = File(dir, "started.txt")
        val ffmpeg = fake(dir, "ffmpeg", "echo Hardware acceleration methods:", "echo d3d11va")
        val media = RoughMedia(ffmpeg, fakeFirstWaits(dir, "ffprobe", started, "echo {\"streams\":[{\"pix_fmt\":\"yuv420p\"}]}"))
        val video = File(dir, "v.mp4").apply { writeText("v") }
        assertFalse(stopDuring(started) { media.gpuDecode(video) }.getOrThrow())
        assertTrue(media.gpuDecode(video), "the next read of the app session")
    }

    @Test
    fun `a stop during the read of the sound start keeps no lead of 0`(@TempDir dir: File) {
        assumeTrue(windows)
        val started = File(dir, "started.txt")
        // the file starts at 0 s (the read of the format), the sound at 0.5 s (the read of the stream a:0)
        val media = RoughMedia("ffmpeg", fakeFirstWaits(dir, "ffprobe", started,
            "if \"%~3\"==\"-show_entries\" (echo 0.0) else (echo 0.5)"))
        val video = File(dir, "v.mp4").apply { writeText("v") }
        val result = stopDuring(started) { media.soundLead(video) }
        assertEquals(RoughAudio.SAMPLE_RATE / 2, media.soundLead(video), "the next read of the app session")
        assertTrue(result.exceptionOrNull() is InterruptedException, "$result")
    }

    @Test
    fun `a stop during the read of the start time or the length gives no value`(@TempDir dir: File) {
        assumeTrue(windows)
        val video = File(dir, "v.mp4").apply { writeText("v") }
        val reads = mapOf<String, (RoughMedia) -> Any?>("start" to { it.startTime(video) }, "length" to { it.duration(video) })
        for ((name, read) in reads) {
            val started = File(dir, "$name.txt")
            val media = RoughMedia("ffmpeg", fakeFirstWaits(dir, "ffprobe-$name", started, "echo 12.5"))
            val result = stopDuring(started) { read(media) }
            assertTrue(result.exceptionOrNull() is InterruptedException, "$name: $result")
            assertEquals(12.5, read(media), name)
        }
    }

    @Test
    fun `a stop during the pictures, the picture pairs or the sound gives no part that a run can save`(@TempDir dir: File) {
        assumeTrue(windows)
        val reads = mapOf<String, (FakeReads) -> Any?>(
            "pictures" to { f -> f.media.pictures(f.video, f.small, { f.stopped.get() }) { _, _ -> } },
            "pairs" to { f -> f.media.picturesAt(f.video, f.small, listOf(intArrayOf(0, 1)), 0.0, { f.stopped.get() }) { _, _ -> } },
            "sound" to { f -> f.media.audio(f.video, { f.stopped.get() }) { _, _ -> } },
        )
        val results = reads.map { (name, read) ->
            // a format that the GPU chain does not read: the CPU command
            val fake = fakeReads(File(dir, name).apply { mkdirs() }, gpu = "rem not used", cpu = "ping -n 20 127.0.0.1 >nul", pixFmt = "yuv444p")
            name to stopDuring(fake.reads, fake.stopped) { read(fake) }
        }
        val wrong = results.filter { it.second.exceptionOrNull() !is InterruptedException }
        assertTrue(wrong.isEmpty(), "stopped reads that ended as complete reads: $wrong")
    }

    @Test
    fun `a picture pair that is not complete goes with no error when no stop ended it`(@TempDir dir: File) {
        assumeTrue(windows)
        val frame = File(dir, "frame.txt").apply { writeText("A".repeat(1920 * 2 * 3)) }
        val fake = fakeReads(dir, gpu = "rem not used", cpu = "type \"${frame.absolutePath}\"")
        val got = ArrayList<Int>()
        fake.media.picturesAt(fake.video, fake.small, listOf(intArrayOf(0, 1)), 0.0) { i, _ -> got += i }
        assertEquals(emptyList<Int>(), got)
        fake.media.picturesAt(fake.video, fake.small, listOf(intArrayOf(1)), 0.0) { i, _ -> got += i }
        assertEquals(listOf(1), got)
    }

    @Test
    fun `a video with one keyframe gets one picture each second, and a video shorter than 1 s has no pictures`(@TempDir dir: File) {
        assumeTrue(windows)
        // the packets of 5 s at 10 frames each second, only the first is a keyframe
        val packets = (0 until 50).map { i -> "echo %.6f,%s".format(java.util.Locale.ROOT, i / 10.0, if (i == 0) "K__" else "___") }
        val probe = RoughMedia("ffmpeg", fake(dir, "ffprobe", *packets.toTypedArray())).probe(File(dir, "v.mp4"))
        assertTrue(probe.fps1)
        assertEquals(4, probe.pictureTimes.size)
        assertEquals(5, probe.seconds)
        assertEquals(5, probe.pictureOfSecond().size)

        val short = (0 until 5).map { i -> "echo %.6f,%s".format(java.util.Locale.ROOT, i / 10.0, if (i == 0) "K__" else "___") }
        val e = assertThrows<DetectProblem> { RoughMedia("ffmpeg", fake(dir, "ffprobe2", *short.toTypedArray())).probe(File(dir, "v.mp4")) }
        assertEquals(DetectErrors.noPictures(File("v.mp4")), e.message)
    }

    @Test
    fun `a program that cannot start gives the tool-start code with the Windows error number`() {
        val e = assertThrows<DetectProblem> { RoughMedia.launch(listOf(File("C:/no/such/ffmpeg.exe").path, "-v")) }
        assertTrue(e.message!!.startsWith("${DetectErrors.TOOL_START} ffmpeg "), e.message)
        val blocked = java.io.IOException("Cannot run program \"C:\\app\\ffmpeg.exe\": CreateProcess error=4551, An Application Control policy has blocked this file")
        assertEquals("${DetectErrors.TOOL_START} ffmpeg 4551", DetectErrors.toolStart("ffmpeg", blocked))
        val mac = java.io.IOException("Cannot run program \"/app/ffprobe\": Exec failed, error: 2 (No such file or directory)")
        assertEquals("${DetectErrors.TOOL_START} ffprobe 2", DetectErrors.toolStart("ffprobe", mac))
        assertEquals("${DetectErrors.TOOL_START} ffprobe -", DetectErrors.toolStart("ffprobe", java.io.IOException("no number")))
    }

    @Test
    fun `a fault of the serve step keeps the rows and gives the serve-failed warning`(@TempDir dir: File) {
        val video = File(dir, "v.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 120, doubleArrayOf(0.0, 1.0))
        val r = RoughPipeline.Result(listOf(RoughRows.Row(10.0, 25.0, 0.8)), FloatArray(120), 120, probe,
            emptyArray(), emptyArray(), emptyArray(), emptyArray(), emptyMap())
        val file = File(dir, "result.json")
        DetectJson.mapper.writeValue(file, runner.resultJson(video, dir, DetectSettings(ballPass = false), r, null, 1.0,
            serveFailed = true))
        val res = DetectResult.read(file)
        assertEquals(1, res.rallies.size)
        assertEquals(listOf(DetectErrors.SERVE_FAILED), res.warnings)
    }

    @Test
    fun `zero rows - the result has no rallies and no error`(@TempDir dir: File) {
        val video = File(dir, "v.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 120, doubleArrayOf(0.0, 1.0))
        val r = RoughPipeline.Result(emptyList(), FloatArray(120), 120, probe, emptyArray(), emptyArray(), emptyArray(),
            emptyArray(), emptyMap())
        val file = File(dir, "result.json")
        DetectJson.mapper.writeValue(file, runner.resultJson(video, dir, DetectSettings(ballPass = false), r, null, 1.0))
        val res = DetectResult.read(file)
        assertEquals(0, res.rallies.size)
        assertEquals(emptyList<String>(), res.warnings)
    }
}
