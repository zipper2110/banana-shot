package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.litvin.analytics.AnalyticsEvent
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.points.EdlIO
import org.litvin.scoring.ScoreIO
import java.io.File

/**
 * A run whose serve step failed keeps its rows with no server and no side ([DetectErrors.SERVE_FAILED]). The import
 * adds all rows as points and writes no server mark; the result has no sure serve, so the review counts no serve read
 * (the serve check of the review uses only rows with serveSure), and the accuracy event has no serve percent.
 */
class ServeFailedImportTest {
    @Test
    fun `rows with no server and no side are imported as points, with no server mark and no serve read`(@TempDir dir: File) {
        val video = File(dir, "v.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 120, doubleArrayOf(0.0, 1.0))
        val rows = listOf(RoughRows.Row(10.0, 25.0, 0.8), RoughRows.Row(40.0, 52.0, 0.6), RoughRows.Row(70.0, 85.0, 0.7))
        val r = RoughPipeline.Result(rows, FloatArray(120), 120, probe, emptyArray(), emptyArray(), emptyArray(), emptyArray(), emptyMap())
        val project = File(dir, "project").apply { mkdirs() }
        val file = File(File(project, DetectImport.FOLDER).apply { mkdirs() }, "result-1.json")
        DetectJson.mapper.writeValue(file, runner.resultJson(video, dir, DetectSettings(ballPass = false), r, null, 1.0, serveFailed = true))

        val result = DetectResult.read(file)
        assertEquals(listOf(DetectErrors.SERVE_FAILED), result.warnings)
        assertNotNull(DetectErrors.text(result.warnings.single()))
        assertTrue(result.rallies.all { it.serverNear == null && it.serveSide == null && it.serveSure == null })
        // the serve check of the review reads only the sure serves: none here
        assertEquals(0, result.rallies.count { it.serveSure == true })

        val plan = DetectImport.apply(project, file, DetectSettings())
        assertEquals(3, plan.points.size)
        assertEquals(3, EdlIO.readForProjectDir(project.absolutePath).points.size)
        assertEquals(emptyMap<String, Any>(), ScoreIO.readForProjectDir(project.absolutePath).serverMarks)

        // the accuracy event of the review: no serve read gives no serve percent (not 0 %)
        val event = AnalyticsEvent.DetectReviewDone.fromCounts(AnalyticsEvent.Sport.TENNIS, false, detected = 3, kept = 3, serveReads = 0,
            serveMatched = 0, final = 3, back = 0, added = 0, moved = 0)
        assertNull(event.servePercent)
    }
}
