package org.litvin.export

import org.junit.jupiter.api.Test
import org.litvin.RenderJob
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExportFailureAdviceTest {
    private val hardware = ExportEncoder.entries.first { it.hardware }

    private fun failed(encoder: ExportEncoder, stderr: String, encoding: Boolean = true, os: String = "Windows 11", code: Int = 1) =
        job(encoder.jobLabel).apply { ExportFailureAdvice.describeExit(this, code, stderr, encoding, os, freeBytes = 5_000_000) }

    @Test
    fun eachExitOfFfmpegHasACauseAndStepsInPlainWords() {
        val outputs = mapOf(
            ExportErrorKind.DISK to "Error writing trailer: No space left on device",
            ExportErrorKind.PERMISSION to "Error opening input: Permission denied",
            ExportErrorKind.MEMORY to "Cannot allocate memory",
            ExportErrorKind.BAD_VIDEO to "moov atom not found",
            ExportErrorKind.ACCESS_LOST to "Error during demuxing: Input/output error",
            ExportErrorKind.ENCODER to "Error while opening encoder",
            ExportErrorKind.OTHER to "Error initializing filters",
        )
        outputs.forEach { (kind, line) ->
            val job = failed(ExportEncoder.SOFTWARE, line)

            assertEquals(kind, job.failureKind)
            assertFalse("ffmpeg" in job.failureReason.orEmpty().lowercase(), job.failureReason)
            assertTrue(job.failureSteps.orEmpty().startsWith("1. "), "$kind ${job.failureSteps}")
            assertTrue(line in job.failureDetail.orEmpty() && "1" in job.failureDetail.orEmpty(), job.failureDetail)
            assertFalse(job.encoderFailure, "the software encoder has no other encoder to try")
        }
    }

    @Test
    fun aFullDiskTellsHowMuchSpaceTheExportNeeds() {
        val job = job(ExportEncoder.SOFTWARE.jobLabel).copy(expectedBytes = 3_000_000_000)
        ExportFailureAdvice.describeExit(job, 1, "No space left on device", freeBytes = 5_000_000)

        assertTrue(RenderFormatting.formatSize(3_000_000_000) in job.failureReason.orEmpty(), job.failureReason)
        assertTrue(RenderFormatting.formatSize(5_000_000) in job.failureReason.orEmpty(), job.failureReason)
    }

    @Test
    fun aMissingPermissionNamesTheSettingsOfTheSystem() {
        assertTrue("System Settings" in failed(hardware, "Operation not permitted", os = "Mac OS X").failureSteps.orEmpty())
        assertTrue("Windows Security" in failed(hardware, "Permission denied").failureSteps.orEmpty())
    }

    @Test
    fun onlyAnErrorThatTheSoftwareEncoderCanHelpChangesTheEncoder() {
        assertTrue(failed(hardware, "Error while opening encoder").encoderFailure)
        assertTrue(failed(hardware, "Something new").encoderFailure)
        listOf("No space left on device", "Permission denied", "moov atom not found", "Cannot allocate memory", "Input/output error").forEach {
            assertFalse(failed(hardware, it).encoderFailure, it)
        }
        assertFalse(failed(hardware, "Something new", encoding = false).encoderFailure, "the join of the parts uses no encoder")
        val fault = job(hardware.jobLabel).apply { ExportFailureAdvice.describeWorkerFault(this, IllegalStateException("x")) }
        assertFalse(fault.encoderFailure)
        assertEquals("IllegalStateException: x", fault.failureDetail)
    }

    @Test
    fun aNewTryHasNoOldErrorAndUsesTheSoftwareEncoderOnlyAfterAnEncoderError() {
        val encoder = ExportFailureAdvice.retryCopy(failed(hardware, "Error while opening encoder"))
        assertEquals(ExportEncoder.SOFTWARE.jobLabel, encoder.encoderLabel)
        assertNull(encoder.failureReason)
        assertNull(encoder.failureSteps)
        assertNull(encoder.failureDetail)
        assertFalse(encoder.encoderFailure)

        val disk = failed(hardware, "No space left on device")
        val again = ExportFailureAdvice.retryCopy(disk)
        assertEquals(hardware.jobLabel, again.encoderLabel)
        assertNotEquals(disk.id, again.id)
    }

    @Test
    fun aBlockedFfmpegNamesWindowsSecurity() {
        // The text after the code is in the language of Windows.
        val cause = IOException(
            "Cannot run program \"C:\\BananaShot\\ffmpeg.exe\": CreateProcess error=4551, " +
                "An Application Control policy has blocked this file",
        )

        val reason = ExportFailureAdvice.startFailure(cause)

        assertTrue(reason.startsWith(ExportFailureAdvice.FFMPEG_BLOCKED), reason)
        assertTrue("Smart App Control" in reason, reason)
        assertTrue(reason.endsWith("Windows error 4551."), reason)
    }

    @Test
    fun aBlockedFfmpegGetsNoSecondSteps() {
        assertNull(ExportFailureAdvice.startSteps(IOException("CreateProcess error=4551, blocked"), "Windows 11"))
        assertFalse(ExportFailureAdvice.canRetry(job(hardware.jobLabel).apply { failureKind = ExportErrorKind.BLOCKED }))
    }

    @Test
    fun otherStartFailuresHaveACauseAndSteps() {
        val cause = IOException("Cannot run program \"ffmpeg\": CreateProcess error=2, not found")

        assertTrue(ExportFailureAdvice.startFailure(cause, "Windows 11").endsWith("did not start."))
        assertTrue(ExportFailureAdvice.startSteps(cause, "Windows 11").orEmpty().startsWith("1. "))
        assertTrue("error=2" in ExportFailureAdvice.technical(cause))
    }

    @Test
    fun anFfmpegThatMacosStopsAtOnceNamesMacosSecurity() {
        // macOS stops a program with a code signature that is not valid with SIGKILL, before it writes text.
        val reason = ExportFailureAdvice.exitFailure(137, "", osName = "Mac OS X")

        assertNotNull(reason)
        assertTrue(reason.startsWith(ExportFailureAdvice.FFMPEG_BLOCKED_MAC), reason)
        assertTrue("code signature" in reason, reason)
    }

    @Test
    fun otherFfmpegExitsHaveNoSpecialText() {
        // The text shows that ffmpeg ran, for example when the system stopped it later for lack of memory.
        assertNull(ExportFailureAdvice.exitFailure(137, "frame=120 fps=30", osName = "Mac OS X"))
        assertNull(ExportFailureAdvice.exitFailure(1, "", osName = "Mac OS X"))
        assertNull(ExportFailureAdvice.exitFailure(137, "", osName = "Windows 11"))
    }

    @Test
    fun anFfmpegThatMacosRefusesToLoadNamesMacosSecurity() {
        val cause = IOException("Cannot run program \"ffmpeg\": missing code signature in '/Applications/BananaShot.app'")

        val reason = ExportFailureAdvice.startFailure(cause, osName = "Mac OS X")

        assertTrue(reason.startsWith(ExportFailureAdvice.FFMPEG_BLOCKED_MAC), reason)
    }

    private fun job(encoderLabel: String) = RenderJob(
        sourcePath = "match.mp4",
        presetId = "1080p",
        outWidth = 1920,
        outHeight = 1080,
        encoderLabel = encoderLabel,
        idleTrim = false,
        outputPath = "out.mp4",
    )
}
