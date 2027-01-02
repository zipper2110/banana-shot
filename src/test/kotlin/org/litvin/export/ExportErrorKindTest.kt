package org.litvin.export

import org.litvin.RenderJob
import org.litvin.points.PointV1
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExportErrorKindTest {
    /** The end of the output of ffmpeg 9 with `-progress pipe:2`. */
    private val progress = "frame=0\nfps=0.00\nstream_0_0_q=0.0\nbitrate=N/A\ntotal_size=0\nspeed=N/A\nprogress=end\nConversion failed!"

    private fun exit(output: String, code: Int = 1, os: String = "Mac OS X") = ExportErrorKind.ofExit(code, output, os)

    @Test
    fun `the output of ffmpeg gives the kind`() {
        assertEquals(ExportErrorKind.DISK, exit("[out#0/mpegts @ 0x1] Task finished with error code: -28 (No space left on device)\n$progress"))
        assertEquals(ExportErrorKind.PERMISSION, exit("[in#0 @ 0x1] Error opening input: Operation not permitted"))
        assertEquals(ExportErrorKind.MEMORY, exit("[vf#0:0 @ 0x1] Task finished with error code: -12 (Cannot allocate memory)\n$progress"))
        assertEquals(ExportErrorKind.BAD_VIDEO, exit("[mov @ 0x1] moov atom not found\nError opening input files: Invalid data found when processing input"))
        assertEquals(ExportErrorKind.ENCODER, exit("[h264_videotoolbox @ 0x1] Error: cannot create compression session: -12903\n$progress"))
        assertEquals(ExportErrorKind.ACCESS_LOST, exit("[in#0 @ 0x1] Error during demuxing: Input/output error\n$progress"))
        assertEquals(ExportErrorKind.STOPPED, exit("Exiting normally, received signal 15.", 255))
        assertEquals(ExportErrorKind.STOPPED, exit("frame=12", 137))
        assertEquals(ExportErrorKind.BLOCKED, exit("", 137))
    }

    @Test
    fun `an unknown output and a crash of ffmpeg are other`() {
        assertEquals(ExportErrorKind.OTHER, exit("[AVFilterGraph @ 0x1] Error initializing filters\n$progress"))
        assertEquals(ExportErrorKind.OTHER, exit("frame=12", 139))
        assertEquals(ExportErrorKind.OTHER, exit("", 1, "Windows 11"))
    }

    @Test
    fun `a part of the video with no picture is a damaged video`() {
        val output = "[Parsed_concat_6 @ 0x1] Input link in0:v0 parameters (size 160x240, SAR 1:2) do not match the corresponding " +
            "output link in0:v0 parameters (240x160, SAR 2:1)\n[Parsed_concat_6 @ 0x1] Failed to configure output pad\n$progress"
        assertEquals(ExportErrorKind.BAD_VIDEO, exit(output))
    }

    @Test
    fun `a full disk wins over the encoder error that it causes`() {
        assertEquals(ExportErrorKind.DISK, exit("Error while opening encoder\nError writing trailer: No space left on device"))
    }

    @Test
    fun `a start failure is blocked or other`() {
        assertEquals(ExportErrorKind.BLOCKED, ExportErrorKind.ofStart(IOException("CreateProcess error=4551, blocked"), "Windows 11"))
        assertEquals(ExportErrorKind.BLOCKED, ExportErrorKind.ofStart(IOException("missing code signature"), "Mac OS X"))
        assertEquals(ExportErrorKind.OTHER, ExportErrorKind.ofStart(IOException("Exec failed, error: 2"), "Mac OS X"))
    }

    @Test
    fun `the error line is the cause and not the last line`() {
        val output = "Error in an older part\nprogress=continue\n[libx264 @ 0x1] width not divisible by 2 (321x241)\n" +
            "[vost#0:0 @ 0x1] Error while opening encoder\n$progress"
        assertEquals("[libx264 @ 0x1] width not divisible by 2 (321x241)", FfmpegOutput.errorLine(output))
        assertEquals("Press [q] to stop", FfmpegOutput.errorLine("Press [q] to stop\nframe=1\nprogress=end"))
        assertNull(FfmpegOutput.errorLine("frame=1\nprogress=end"))
    }

    @Test
    fun `an error of a full NVIDIA encoder is an encoder error and not missing memory`() {
        assertEquals(ExportErrorKind.ENCODER, exit("[h264_nvenc @ 0x1] OpenEncodeSessionEx failed: out of memory (10): (no details)\n$progress"))
    }

    @Test
    fun `a fault of the app gets the kind of its cause`() {
        assertEquals(ExportErrorKind.DISK, ExportErrorKind.ofFault(IOException("write", IOException("No space left on device"))))
        assertEquals(ExportErrorKind.PERMISSION, ExportErrorKind.ofFault(java.nio.file.AccessDeniedException("x")))
        assertEquals(ExportErrorKind.MEMORY, ExportErrorKind.ofFault(OutOfMemoryError()))
        assertEquals(ExportErrorKind.OTHER, ExportErrorKind.ofFault(IllegalStateException("x")))
    }

    @Test
    fun `only an unknown error and an encoder error are unexpected`() {
        ExportErrorKind.entries.forEach { kind ->
            val unexpected = ExportFailureAdvice.isUnexpected(job().apply { failureKind = kind })
            assertEquals(kind == ExportErrorKind.OTHER || kind == ExportErrorKind.ENCODER, unexpected, kind.name)
        }
        assertFalse(ExportFailureAdvice.isUnexpected(job()))
    }

    @Test
    fun `an export that joins parts needs the double space`() {
        val many = List(ExportChunkPlanner.maxSegmentsPerChunk() + 1) { PointV1(id = "$it", startMs = it * 1_000, endMs = it * 1_000 + 500) }
        val one = job(bytes = 100)
        val parts = job(bytes = 100, points = many)

        assertNull(ExportDiskSpace.shortage(one) { 100 })
        assertEquals(ExportDiskSpace.Shortage(100, 99, 100), ExportDiskSpace.shortage(one) { 99 })
        assertEquals(ExportDiskSpace.Shortage(200, 199, 100), ExportDiskSpace.shortage(parts) { 199 })
        assertNull(ExportDiskSpace.shortage(parts) { 200 })
        assertNull(ExportDiskSpace.shortage(parts) { null })
        assertNull(ExportDiskSpace.shortage(job(bytes = null)) { 1 })
        assertEquals(200, ExportDiskSpace.needBytes(parts))
    }

    @Test
    fun `the free space comes from the nearest folder that exists`() {
        assertTrue(checkNotNull(ExportDiskSpace.freeBytes(File("target/missing/folder/out.mp4"))) > 0)
    }

    private fun job(encoder: String = ExportEncoder.SOFTWARE.jobLabel, bytes: Long? = null, points: List<PointV1> = emptyList()) = RenderJob(
        sourcePath = "match.mp4", presetId = "balanced", outWidth = 1920, outHeight = 1080, encoderLabel = encoder,
        idleTrim = points.isNotEmpty(), edlSnapshot = points, expectedBytes = bytes, outputPath = "out.mp4",
    )
}
