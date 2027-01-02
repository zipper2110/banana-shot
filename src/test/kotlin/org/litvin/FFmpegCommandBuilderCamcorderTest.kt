package org.litvin

import org.junit.jupiter.api.Test
import org.litvin.export.SourceInterlaceProbe
import org.litvin.media.SeekLead
import org.litvin.points.PointV1
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The export of camcorder videos: files with no index (MTS) and interlaced pictures. */
class FFmpegCommandBuilderCamcorderTest {
    private val points = listOf(PointV1(startMs = 500, endMs = 1_500), PointV1(startMs = 60_000, endMs = 65_000))

    private fun args(source: String, interlaced: Boolean = false, keeps: List<PointV1> = points): List<String> =
        FFmpegCommandBuilder.build(
            FFmpegCommandBuilder.BuildParams(
                sourcePath = source, outputPath = "out.mp4", preset = ExportPresetsIO.load().first(), outWidth = 1920, outHeight = 1080,
                keeps = keeps, idleTrim = keeps.isNotEmpty(), interlaced = interlaced,
            )
        ).args

    private fun List<String>.graph() = this[indexOf("-filter_complex") + 1]

    @Test
    fun `a cut of an MTS file starts two seconds earlier and the filters remove them`() {
        val args = args("match.MTS")
        // The first cut has only half a second before it.
        assertEquals(listOf("-ss", "0.000", "-t", "1.500", "-i", "match.MTS"), args.subList(args.indexOf("-ss"), args.indexOf("-ss") + 6))
        assertEquals(listOf("-ss", "58.000", "-t", "7.000", "-i", "match.MTS"), args.subList(args.lastIndexOf("-ss"), args.lastIndexOf("-ss") + 6))
        val graph = args.graph()
        assertTrue("[0:v]trim=start=0.500:end=1.500,setpts=PTS-0.500/TB,setpts=PTS-STARTPTS[v0]" in graph, graph)
        assertTrue("[1:v]trim=start=2.000:end=7.000,setpts=PTS-2.000/TB,setpts=PTS-STARTPTS[v1]" in graph, graph)
        assertTrue("[1:a]atrim=start=2.000:end=7.000,asetpts=PTS-2.000/TB,asetpts=PTS-STARTPTS[a1]" in graph, graph)
    }

    @Test
    fun `other file types start at the cut`() {
        for (source in listOf("match.mp4", "match.mov", "match.webm", "match.3gp", "mts.mkv")) {
            val args = args(source)
            assertEquals("60.000", args[args.lastIndexOf("-ss") + 1], source)
            assertFalse("trim=start" in args.graph(), source)
        }
    }

    @Test
    fun `interlaced video gets full pictures before all other filters`() {
        val graph = args("match.mts", interlaced = true).graph()
        assertTrue("[1:v]bwdif=mode=send_field:deint=interlaced,trim=start=2.000:end=7.000," in graph, graph)
        val whole = args("match.mts", interlaced = true, keeps = emptyList())
        assertTrue(whole[whole.indexOf("-vf") + 1].startsWith("bwdif=mode=send_field:deint=interlaced,"))
        assertFalse(args("match.mp4").any { "bwdif" in it })
    }

    @Test
    fun `a thumbnail of an MTS file shows the picture of its time`() {
        val args = FFmpegCommandBuilder.stillFrameArgs("match.m2ts", atMs = 10_040, outputPath = "out.png", width = 1280, interlaced = true)
        assertEquals("8.000", args[args.indexOf("-ss") + 1])
        assertTrue(args[args.indexOf("-vf") + 1].startsWith("trim=start=2.000,setpts=PTS-2.000/TB,bwdif=mode=send_frame:deint=interlaced,scale="))
    }

    @Test
    fun `only transport streams need an earlier start`() {
        assertEquals(2000, SeekLead.msFor("D:\\a.b\\00001.MTS"))
        assertEquals(0, SeekLead.msFor("D:\\video.mts\\match.mp4"))
    }

    @Test
    fun `the field order tells if the video is interlaced`() {
        assertTrue(SourceInterlaceProbe.parse("tt,\n\ntt\n"))
        assertTrue(SourceInterlaceProbe.parse("bb"))
        assertFalse(SourceInterlaceProbe.parse("progressive\n"))
        assertFalse(SourceInterlaceProbe.parse("unknown,"))
        assertFalse(SourceInterlaceProbe.parse(""))
    }
}
