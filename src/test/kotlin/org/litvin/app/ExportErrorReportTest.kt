package org.litvin.app

import org.litvin.RenderJob
import org.litvin.export.ExportErrorKind
import org.litvin.feedback.FeedbackTopic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExportErrorReportTest {
    private val folder = File(System.getProperty("user.home"), "Padel with Anna")
    private val job = RenderJob(
        sourcePath = File(folder, "final.mp4").path,
        presetId = "balanced",
        outWidth = 3840,
        outHeight = 2160,
        encoderLabel = "H.264 (VideoToolbox)",
        idleTrim = true,
        outputPath = File(folder, "final export.mp4").path,
    ).apply {
        failureKind = ExportErrorKind.OTHER
        failureReason = "ffmpeg exited with code 1"
        stderrTail = "Input #0, from '${File(folder, "final.mp4").path}':\nframe=1\nprogress=end\nSome new error\nConversion failed!"
    }

    @Test
    fun `the report has all the values that the form needs to send it`() {
        val request = ExportErrorReport.request(job, freeBytes = 5)

        assertEquals(FeedbackTopic.PROBLEM, request.topic)
        assertTrue(request.message.orEmpty().isNotBlank())
        assertTrue(request.attachLog)
        assertFalse(request.alone, "the draft of the user stays in the form")
    }

    @Test
    fun `the error has the facts and the output, and no name or folder of the user`() {
        val text = ExportErrorReport.errorText(job, freeBytes = 5)

        listOf("ffmpeg exited with code 1", "size=3840x2160", "free_bytes=5", "Some new error").forEach { assertTrue(it in text, "$it\n$text") }
        listOf("Anna", "final", System.getProperty("user.home"), "progress=end").forEach { assertFalse(it in text, "$it\n$text") }
    }
}
