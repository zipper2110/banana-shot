package org.litvin.autodetect

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.io.IOException

/** The error codes of the Rough runner: the code of each fault, and a catalog text for each code. */
class DetectErrorsTest {
    private val work = File("work")

    @Test
    fun `the code of a fault - a problem, no memory, a full disk, else the message`() {
        assertEquals("no-models C", DetectErrors.of(DetectProblem("no-models C"), work, "image"))
        assertEquals(DetectErrors.MEMORY, DetectErrors.of(OutOfMemoryError("Java heap space"), work, "image"))
        assertEquals("disk - - image", DetectErrors.of(IOException("There is not enough space on the disk"), work, "image") { 10L * 1024 * 1024 })
        assertEquals("disk - - -", DetectErrors.of(IOException("x"), work, "") { 0L })
        // a write fault with free space is not a full disk
        assertEquals("Access is denied", DetectErrors.of(IOException("Access is denied"), work, "image") { 100L shl 30 })
        assertEquals("boom", DetectErrors.of(IllegalStateException("boom"), work, "image"))
        assertEquals("NullPointerException", DetectErrors.of(NullPointerException(), work, "image"))
    }

    @Test
    fun `each code has a text with its values, other texts have none`() {
        val texts = listOf(
            DetectErrors.cppRuntime("14.36.32532.0", File("C:/jdk/bin/msvcp140.dll")) to "14.36.32532.0",
            "${DetectErrors.TOOL_START} ffmpeg 2" to "ffmpeg",
            "${DetectErrors.TOOL_START} ffprobe 4551" to "ffprobe",
            DetectErrors.badVideo(File("D:/a b/match 1.mp4")) to "match 1.mp4",
            DetectErrors.noPictures(File("short.mp4")) to "short.mp4",
            DetectErrors.noSound(File("quiet.mp4")) to "quiet.mp4",
            DetectErrors.noSound(null) to "",
            DetectErrors.noModels(File("C:/app/models")) to File("C:/app/models").absolutePath,
            DetectErrors.workFolder(File("C:/my work/detect-work/run1")) to File("C:/my work/detect-work/run1").absolutePath,
            DetectErrors.ortLoad("MSVCP140_1.dll") to "MSVCP140_1.dll",
            DetectErrors.MEMORY to "",
            DetectErrors.SERVE_FAILED to "",
        )
        for ((code, value) in texts) {
            val text = DetectErrors.text(code)
            assertNotNull(text, code)
            assertTrue(text!!.contains(value), "$code -> $text")
            assertTrue(!text.contains("detect.error") && !text.contains("detect.wiz") && !text.contains("{"), "$code -> $text")
        }
        assertTrue(DetectErrors.text("${DetectErrors.TOOL_START} ffprobe 4551")!!.contains("App Control"))
        assertNull(DetectErrors.text("The match range is outside the video files."))
        assertNull(DetectErrors.text("disk 1.0 2.0 image"))
        assertNull(DetectErrors.text(""))
    }
}
