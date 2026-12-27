package org.litvin.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** B-49: the times and the format of each file of a match of several files. */
class SourceFileProbeTest {
    private val output = """
        streams.stream.0.codec_name="hevc"
        streams.stream.0.codec_type="video"
        streams.stream.0.width=3840
        streams.stream.0.height=2160
        streams.stream.0.pix_fmt="yuv420p10le"
        streams.stream.0.r_frame_rate="60/1"
        streams.stream.1.codec_name="aac"
        streams.stream.1.codec_type="audio"
        streams.stream.1.sample_rate="48000"
        streams.stream.1.channels=2
        streams.stream.1.r_frame_rate="0/0"
        streams.stream.2.codec_type="data"
        streams.stream.2.r_frame_rate="0/0"
        format.start_time="0.045000"
        format.duration="21.021016"
    """.trimIndent()

    @Test
    fun `the probe reads the start time, the length and the video and audio format`() {
        val info = FfprobeSourceFileProbe.parse("C:\\v\\DJI_0001.MP4", output)!!

        assertEquals(SourceFile("C:\\v\\DJI_0001.MP4", 45, 21_021), info.file)
        assertEquals("video hevc 3840x2160 60/1 yuv420p10le", info.picture.toString())
        assertEquals("audio aac 48000 Hz 2 ch", info.sound.toString())
    }

    @Test
    fun `a cover picture is not the picture of the file, and a file can have no sound`() {
        val info = FfprobeSourceFileProbe.parse(
            "a.mp4",
            """
            streams.stream.0.codec_name="mjpeg"
            streams.stream.0.codec_type="video"
            streams.stream.0.width=320
            streams.stream.0.height=180
            streams.stream.0.r_frame_rate="90000/1"
            streams.stream.0.disposition.attached_pic=1
            streams.stream.1.codec_name="h264"
            streams.stream.1.codec_type="video"
            streams.stream.1.width=1920
            streams.stream.1.height=1080
            streams.stream.1.sample_aspect_ratio="N/A"
            streams.stream.1.pix_fmt="yuv420p"
            streams.stream.1.r_frame_rate="90000/1"
            streams.stream.1.avg_frame_rate="25/1"
            streams.stream.1.disposition.attached_pic=0
            streams.stream.1.side_data_list.side_data.0.rotation=-90
            format.duration="8.000000"
            """.trimIndent(),
        )!!

        assertEquals(SourcePicture("h264", 1920, 1080, "90000/1", "yuv420p", "1:1", 270, "25/1"), info.picture)
        assertEquals(25.0, info.picture!!.framesPerSecond)
        assertNull(info.sound)
    }

    @Test
    fun `a file without a duration cannot join`() {
        assertNull(FfprobeSourceFileProbe.parse("x.mp4", "format.start_time=\"0.000000\""))
    }

    @Test
    fun `a different frame rate, a different sound and no sound are not a difference`() {
        val picture = SourcePicture("hevc", 3840, 2160, "30000/1001", "yuv420p10le")
        val files = listOf(
            SourceFileInfo(SourceFile("a.mp4"), picture, SourceSound("aac", 48_000, 2)),
            SourceFileInfo(SourceFile("b.mp4"), picture.copy(frameRate = "50/1"), SourceSound("aac", 44_100, 1)),
            SourceFileInfo(SourceFile("c.mp4"), picture, null),
        )

        assertEquals(emptyList(), SourceFormats.differences(files))
    }

    @Test
    fun `a different picture names the files and tells what is different`() {
        fun file(name: String, picture: SourcePicture) = SourceFileInfo(SourceFile(name), picture, null)
        val picture = SourcePicture("hevc", 3840, 2160, "50/1", "yuv420p")
        val small = file("a.mp4", picture.copy(width = 1920, height = 1080))

        assertEquals(
            listOf(
                SourceFormats.Difference(
                    SourceFormats.Property.SIZE,
                    listOf(
                        SourceFormats.Value("1920×1080", listOf("a.mp4")),
                        SourceFormats.Value("3840×2160", listOf("b.mp4", "c.mp4"), most = true),
                    ),
                ),
            ),
            SourceFormats.differences(listOf(small, file("b.mp4", picture), file("c.mp4", picture))),
        )
        val two = SourceFormats.differences(listOf(small, file("b.mp4", picture.copy(codec = "h264", rotation = 90, sampleAspect = "4:3", pixelFormat = "yuv420p10le"))))
        assertEquals(SourceFormats.Property.entries.toList(), two.map { it.property })
        assertEquals(emptyList(), two.flatMap { it.values }.filter { it.most })
        assertEquals("a.mp4: video hevc 1920x1080 50/1 yuv420p; no audio", SourceFormats.report(listOf(small)))
    }
}
