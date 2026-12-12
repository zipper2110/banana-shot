package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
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
}
