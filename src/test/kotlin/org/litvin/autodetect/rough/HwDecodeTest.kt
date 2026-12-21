package org.litvin.autodetect.rough

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The GPU decode of the slow picture path ([RoughMedia.HwDecode]); no ffmpeg and no video are needed. */
class HwDecodeTest {
    private val windows = listOf("cuda", "vaapi", "dxva2", "qsv", "d3d11va", "opencl", "vulkan", "d3d12va", "amf")

    @Test
    fun `the method comes from the system and the ffmpeg list, and the property can set it`() {
        val choose = RoughMedia.HwDecode::choose
        assertEquals("d3d11va", choose("Windows 11", windows, null))
        assertEquals("dxva2", choose("Windows 10", listOf("dxva2", "cuda"), null))
        assertNull(choose("Windows 11", listOf("cuda"), null), "cuda is NVIDIA only: not a default")
        assertEquals("videotoolbox", choose("Mac OS X", listOf("videotoolbox"), null))
        assertNull(choose("Linux", listOf("vaapi", "cuda"), null))
        assertNull(choose("Windows 11", emptyList(), null), "an ffmpeg with no methods: the CPU")
        assertEquals("cuda", choose("Windows 11", windows, "cuda"))
        assertNull(choose("Windows 11", windows, "none"))
        assertNull(choose("Windows 11", windows, "videotoolbox"), "a set method that the ffmpeg does not have: the CPU")
    }

    @Test
    fun `the list of ffmpeg -hwaccels is the lines after the title`() {
        val text = "Hardware acceleration methods:\r\ncuda\r\nd3d11va\r\n\r\n"
        assertEquals(listOf("cuda", "d3d11va"), RoughMedia.HwDecode.parseHwaccels(text))
        assertEquals(emptyList(), RoughMedia.HwDecode.parseHwaccels(""))
    }

    @Test
    fun `the GPU command is the CPU command with -hwaccel before the input`() {
        val video = File("a.mp4")
        val cpu = RoughMedia.fps1Command("ffmpeg", video, 30, 100, "format=nv12,scale=1920:1080", null)
        val gpu = RoughMedia.fps1Command("ffmpeg", video, 30, 100, "format=nv12,scale=1920:1080", "d3d11va")
        assertEquals(listOf("ffmpeg", "-v", "error", "-ss", "30", "-i", video.absolutePath, "-an", "-vf",
            "fps=1:round=down,format=nv12,scale=1920:1080", "-frames:v", "100", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"), cpu)
        assertEquals(cpu.take(3) + listOf("-hwaccel", "d3d11va") + cpu.drop(3), gpu)
        assertEquals(listOf("ffmpeg", "-v", "error", "-i"), RoughMedia.fps1Command("ffmpeg", video, 0, 5, "s", null).take(4), "no seek at 0")
    }

    @Test
    fun `the serve window command keeps the seek and the select by time, with -hwaccel before the input`() {
        val video = File("a.mp4")
        val times = doubleArrayOf(593.005767, 593.105756)
        val cpu = RoughMedia.framesAtCommand("ffmpeg", video, times, false, 0.0, 1920, 1080, null)
        val gpu = RoughMedia.framesAtCommand("ffmpeg", video, times, false, 0.0, 1920, 1080, "d3d11va")
        assertEquals(listOf("ffmpeg", "-v", "error", "-copyts", "-noaccurate_seek", "-ss", "593.006267", "-i", video.absolutePath,
            "-an", "-vf", "select=between(t\\,593.005267\\,593.006267)+between(t\\,593.105256\\,593.106256),format=nv12,scale=1920:1080",
            "-fps_mode", "passthrough", "-frames:v", "2", "-f", "rawvideo", "-pix_fmt", "bgr24", "pipe:1"), cpu)
        assertEquals(cpu.take(3) + listOf("-hwaccel", "d3d11va") + cpu.drop(3), gpu)
        val key = RoughMedia.framesAtCommand("ffmpeg", video, times, true, 500.0, 1920, 1080, "d3d11va")
        assertEquals(listOf("-hwaccel", "d3d11va", "-skip_frame", "nokey", "-copyts"), key.subList(3, 8))
        assertEquals("93.006267", key[key.indexOf("-ss") + 1], "the seek is in the time of the file")
    }

    /** The pictures of one read: (GPU result, the offsets of the CPU reads, the total, the log). */
    private fun read(method: String?, expected: Int, gpuDone: Int, gpuOk: Boolean): Triple<Int, List<Int>, String> {
        val cpuFrom = ArrayList<Int>()
        val lines = ArrayList<String>()
        val total = RoughMedia.HwDecode.withFallback(method, expected, gpu = { gpuDone to gpuOk },
            cpu = { offset -> cpuFrom += offset; expected - offset }, log = { lines += it })
        return Triple(total, cpuFrom, lines.single())
    }

    @Test
    fun `one GPU try, then the CPU from the first picture that the GPU did not give`() {
        // all pictures: no CPU read
        assertEquals(Triple(100, emptyList(), "GPU decode (d3d11va), 100 pictures"), read("d3d11va", 100, 100, true))
        // all pictures and a bad end after them: the pictures count
        assertEquals(listOf<Int>(), read("d3d11va", 100, 100, false).second)
        // an ffmpeg error after 40 pictures: the CPU reads from 40, so no picture is lost or read twice
        val (total, from, log) = read("d3d11va", 100, 40, false)
        assertEquals(100, total)
        assertEquals(listOf(40), from)
        assertEquals("GPU decode (d3d11va) failed after 40 of 100 pictures (ended well: false); CPU decode for the rest", log)
        // no start or zero pictures, and too few pictures with a good end
        assertEquals(listOf(0), read("d3d11va", 100, 0, false).second)
        assertEquals(listOf(0), read("d3d11va", 100, 0, true).second)
        assertEquals(listOf(97), read("d3d11va", 100, 97, true).second)
        // no method: the CPU reads all
        assertEquals(Triple(100, listOf(0), "CPU decode, 100 pictures"), read(null, 100, 0, false))
    }
}
