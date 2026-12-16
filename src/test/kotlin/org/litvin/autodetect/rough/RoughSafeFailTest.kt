package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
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
