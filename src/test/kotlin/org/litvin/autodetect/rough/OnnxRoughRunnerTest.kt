package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectVideo
import java.io.File

/** A191: the match range of the Rough runner (as detect.match_range) and its result.json (read by DetectResult). */
class OnnxRoughRunnerTest {
    @Test
    fun `the match range has whole seconds and is null for the full video`() {
        assertEquals(12 to 3600, OnnxRoughRunner.matchRange(12_500L..3_599_200L, 3921))
        assertNull(OnnxRoughRunner.matchRange(0L..3_921_000L, 3921))
        assertNull(OnnxRoughRunner.matchRange(null, 3921))
        assertEquals(100 to 3921, OnnxRoughRunner.matchRange(100_000L..5_000_000L, 3921))
        assertThrows<IllegalArgumentException> { OnnxRoughRunner.matchRange(10_000L..19_000L, 3921) }
    }

    @Test
    fun `the result file is read by DetectResult`(@TempDir dir: File) {
        val video = File(dir, "v.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 120, doubleArrayOf(0.0, 1.0))
        val r = RoughPipeline.Result(
            listOf(RoughRows.Row(10.0, 25.0, 0.8), RoughRows.Row(40.0, 52.0, 0.6)), FloatArray(120), 120, probe,
            emptyArray(), emptyArray(), emptyArray(), emptyArray(), mapOf("media" to 1.0, "image" to 9.04),
        )
        val file = File(dir, "result.json")
        DetectJson.mapper.writeValue(file, runner.resultJson(video, dir, DetectSettings(ballPass = false), r, 5 to 100, 12.0))
        val res = DetectResult.read(file)
        assertEquals(2, res.version)
        assertEquals(120, res.videoSeconds)
        assertEquals(listOf(5.0, 100.0), res.range)
        assertEquals(2, res.rallies.size)
        assertEquals(10.0, res.rallies[0].start, 1e-9)
        assertEquals(52.0, res.rallies[1].end, 1e-9)
        assertEquals("basedelta", res.rallyModel)
        assertEquals(9.0, res.stageSeconds["image"]!!, 1e-9)
    }

    @Test
    fun `the result of two files has the parts, the timeline length and the no-sound warning`(@TempDir dir: File) {
        val a = File(dir, "a.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val b = File(dir, "b.mp4").apply { writeBytes(ByteArray(1000) { (it * 3).toByte() }) }
        val video = DetectVideo.ofFiles(listOf(a to 60_040L, b to 59_500L))
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 61, doubleArrayOf(0.0, 1.0))
        val parts = listOf(
            RoughPipeline.PartInfo(0, a, 0.0, 60.04, 61, hasAudio = true, used = true, probe = probe),
            RoughPipeline.PartInfo(1, b, 60.04, 59.5, 60, hasAudio = false, used = true, probe = probe),
        )
        val r = RoughPipeline.Result(
            listOf(RoughRows.Row(70.04, 80.04, 0.8)), FloatArray(121), 121, probe,
            emptyArray(), emptyArray(), emptyArray(), emptyArray(), mapOf("media" to 1.0), parts, 119.54,
        )
        val file = File(dir, "result.json")
        DetectJson.mapper.writeValue(file, runner.resultJson(a, dir, DetectSettings(ballPass = false), r, null, 12.0, video.identity()))
        val res = DetectResult.read(file)
        assertEquals(120, res.videoSeconds)
        assertEquals(70.04, res.rallies[0].start, 1e-9)
        assertEquals(listOf("${OnnxRoughRunner.NO_SOUND_WARNING} b.mp4"), res.warnings)
        val json = DetectJson.mapper.readTree(file)
        assertEquals(video.identity(), json["videoId"].asText())
        assertEquals(listOf(0L, 60_040L), json["parts"].map { it["offsetMs"].asLong() })
        assertEquals(listOf(60_040L, 59_500L), json["parts"].map { it["durationMs"].asLong() })
        assertEquals(b.absolutePath, json["parts"][1]["path"].asText())
    }

    @Test
    fun `the estimate of several files counts only the files that the range touches`(@TempDir dir: File) {
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", threads = 16)
        val video = DetectVideo.ofFiles(listOf(File(dir, "a.mp4") to 600_000L, File(dir, "b.mp4") to 300_000L))
        assertEquals(900 * OnnxRoughRunner.SECONDS_PER_VIDEO_SECOND, runner.estimateSeconds(video, null)!!, 1e-9)
        assertEquals(300 * OnnxRoughRunner.SECONDS_PER_VIDEO_SECOND, runner.estimateSeconds(video, 650_000L..800_000L)!!, 1e-9)
        assertEquals(true, runner.supportsSeveralFiles)
    }
}
