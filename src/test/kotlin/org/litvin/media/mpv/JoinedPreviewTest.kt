package org.litvin.media.mpv

import org.junit.jupiter.api.io.TempDir
import org.litvin.media.SourceFile
import org.litvin.media.SourceFileInfo
import org.litvin.media.SourcePicture
import org.litvin.media.SourceSound
import org.litvin.media.SourceVideo
import java.io.File
import javax.sound.sampled.AudioSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** B-100: the preview of files with a different frame rate or sound. */
class JoinedPreviewTest {
    @TempDir
    lateinit var dir: File

    private val stereo = SourceSound("aac", 48_000, 2)

    private fun preview(vararg files: Pair<String, SourceSound?>): JoinedPreview {
        val list = files.indices.map { SourceFile("$it.mp4", 0, 70_000) }
        val edl = File(dir, SourceVideo.EDL_FILE_NAME)
        SourceVideo.write(edl, list)
        val infos = files.mapIndexed { index, (rate, sound) ->
            SourceFileInfo(list[index], SourcePicture("h264", 1920, 1080, rate, "yuv420p"), sound)
        }
        return JoinedPreview(SourceVideo.of(edl.absolutePath), infos)
    }

    @Test
    fun `a frame step uses the frame rate of the file at that time`() {
        val preview = preview("25/1" to stereo, "50/1" to stereo)

        assertEquals(40.0, preview.longestFrameMs)
        assertEquals(40.0, preview.frameMsAt(69_960.0))
        assertEquals(20.0, preview.frameMsAt(70_000.0))
        assertEquals(20.0, preview.frameMsAt(69_999.5))
        assertEquals(70_000.0, preview.previousFrameMs(70_020.0))
        assertEquals(69_960.0, preview.previousFrameMs(70_000.0))
        assertEquals(69_920.0, preview.previousFrameMs(69_960.0))
    }

    @Test
    fun `equal files play the EDL file of the project`() {
        val preview = preview("50/1" to stereo, "50/1" to stereo)

        assertEquals("", preview.audioFilter)
        assertEquals(File(dir, SourceVideo.EDL_FILE_NAME).absolutePath, preview.mpvPath { error("no silence is necessary") })
    }

    @Test
    fun `a file with no sound gets the silence file one time after the other`() {
        val preview = preview("50/1" to stereo, "50/1" to null)
        val silence = File(dir, "s.wav")
        val name = silence.absolutePath.let { "%${it.toByteArray().size}%$it" }
        val nested = "edl://!new_stream;%5%1.mp4,start=0.000,length=70.000;" +
            "!new_stream;$name,start=0.000,length=60.000;$name,start=0.000,length=10.000"

        assertEquals("format=srate=48000:channels=stereo", preview.audioFilter)
        assertEquals(
            "edl://%5%0.mp4,start=0.000,length=70.000;%${nested.toByteArray().size}%$nested,start=0.000,length=70.000",
            preview.mpvPath { silence },
        )
    }

    @Test
    fun `the silence file is a WAV file of one minute`() {
        val file = assertNotNull(SilenceFile.path(dir))

        AudioSystem.getAudioInputStream(file).use { stream ->
            assertEquals(SilenceFile.LENGTH_MS, stream.frameLength * 1000 / stream.format.frameRate.toLong())
            assertEquals(setOf(128.toByte()), stream.readAllBytes().toSet())
        }
    }
}
