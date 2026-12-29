package org.litvin.autodetect.rough

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The GPU decode of the slow picture path ([RoughMedia.HwDecode]); no ffmpeg and no video are needed. */
class HwDecodeTest {
    private val windows = listOf("cuda", "vaapi", "dxva2", "qsv", "d3d11va", "opencl", "vulkan", "d3d12va", "amf")

    @Test
    fun `the method comes from the system and the ffmpeg list, and the property can set it`() {
        val choose = RoughMedia.HwDecode::choose
        assertEquals("d3d11va", choose("Windows 11", windows, null))
        assertEquals("dxva2", choose("Windows 10", listOf("dxva2", "cuda"), null))
        assertNull(choose("Windows 11", listOf("cuda"), null), "cuda is NVIDIA only: not a default")
        assertNull(choose("Mac OS X", listOf("videotoolbox"), null), "macOS: the CPU by default (VideoToolbox was slower on the M1)")
        assertEquals("videotoolbox", choose("Mac OS X", listOf("videotoolbox"), "videotoolbox"), "the property still sets the GPU")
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

    private val hw = RoughMedia.HwDecode
    private val d3d = listOf("-hwaccel", "d3d11va", "-hwaccel_output_format", "d3d11")

    @Test
    fun `the frames stay in the GPU memory, and the download format comes from the bits of the video`() {
        val src8 = RoughMedia.HwDecode.Source("yuv420p", 0)
        assertEquals(RoughMedia.HwDecode.Chain(d3d, "hwdownload,format=nv12,"), hw.chain("d3d11va", src8))
        // 10 bits: p010le from the GPU, then the CPU decoder format with no loss (p010le to nv12 directly is not equal)
        assertEquals(RoughMedia.HwDecode.Chain(d3d, "hwdownload,format=p010le,format=yuv420p10le,"),
            hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p10le", 0)))
        assertEquals(listOf("-hwaccel", "videotoolbox", "-hwaccel_output_format", "videotoolbox_vld"), hw.chain("videotoolbox", src8)?.input)
        assertEquals("dxva2_vld", hw.chain("dxva2", src8)?.input?.last())
        assertNull(hw.chain("vulkan", src8), "a method with no known GPU format: the CPU")
        for (fmt in listOf("yuvj420p", "yuv422p10le", "yuv420p12le", "")) {
            assertNull(hw.chain("d3d11va", RoughMedia.HwDecode.Source(fmt, 0)), "not checked format $fmt: the CPU")
        }
    }

    @Test
    fun `a 180 degree tag turns the GPU frames, with the 10-bit conversion between the flips as on the CPU, and other rotations stay on the CPU`() {
        assertEquals("hwdownload,format=nv12,hflip,vflip,", hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p", 180))?.filters)
        assertEquals("hwdownload,format=nv12,hflip,vflip,", hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p", -180))?.filters)
        // the CPU command converts the 10 bits (a dither) between hflip and vflip: the GPU chain does the same
        assertEquals("hwdownload,format=p010le,format=yuv420p10le,hflip,format=nv12,vflip,",
            hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p10le", -180))?.filters)
        assertEquals("hwdownload,format=p010le,format=yuv420p10le,hflip,format=nv12,vflip,",
            hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p10le", 180))?.filters)
        assertNull(hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p10le", 90)))
        assertEquals("hwdownload,format=nv12,", hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p", 360))?.filters)
        assertNull(hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p", 90)))
        assertNull(hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p", -90)))
    }

    @Test
    fun `the GPU filter chain is fixed for each frame format and each rotation tag`() {
        val d8 = "hwdownload,format=nv12,"
        val d10 = "hwdownload,format=p010le,format=yuv420p10le,"
        // null: the CPU reads the video (90 and 270 degrees are not checked; S2, 2026-12-24)
        val expected = mapOf(
            ("yuv420p" to 0) to d8, ("yuv420p" to 360) to d8,
            ("yuv420p" to 180) to d8 + "hflip,vflip,", ("yuv420p" to -180) to d8 + "hflip,vflip,",
            ("yuv420p" to 90) to null, ("yuv420p" to -90) to null, ("yuv420p" to 270) to null,
            ("yuv420p10le" to 0) to d10, ("yuv420p10le" to 360) to d10,
            ("yuv420p10le" to 180) to d10 + "hflip,format=nv12,vflip,", ("yuv420p10le" to -180) to d10 + "hflip,format=nv12,vflip,",
            ("yuv420p10le" to 90) to null, ("yuv420p10le" to -90) to null, ("yuv420p10le" to 270) to null,
        )
        for ((key, filters) in expected) {
            val (fmt, rotation) = key
            assertEquals(filters, hw.chain("d3d11va", RoughMedia.HwDecode.Source(fmt, rotation))?.filters, "$fmt, $rotation degrees")
        }
    }

    @Test
    fun `the GPU command has the GPU options before the input and the download after the fps filter`() {
        val video = File("a.mp4")
        val cpu = RoughMedia.fps1Command("ffmpeg", video, 30, 100, "format=nv12,scale=1920:1080", null)
        val chain = hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p10le", 0))
        val gpu = RoughMedia.fps1Command("ffmpeg", video, 30, 100, "format=nv12,scale=1920:1080", chain)
        assertEquals(listOf("ffmpeg", "-v", "error", "-ss", "30", "-i", video.absolutePath, "-an", "-vf",
            "fps=1:round=down,format=nv12,scale=1920:1080", "-frames:v", "100", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"), cpu)
        assertEquals(listOf("ffmpeg", "-v", "error") + d3d + listOf("-ss", "30", "-i", video.absolutePath, "-an", "-vf",
            "fps=1:round=down,hwdownload,format=p010le,format=yuv420p10le,format=nv12,scale=1920:1080", "-frames:v", "100",
            "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"), gpu)
        assertEquals(listOf("ffmpeg", "-v", "error", "-i"), RoughMedia.fps1Command("ffmpeg", video, 0, 5, "s", null).take(4), "no seek at 0")
    }

    @Test
    fun `the serve window command keeps the seek and the select by time, with the download after the select`() {
        val video = File("a.mp4")
        val times = doubleArrayOf(593.005767, 593.105756)
        val cpu = RoughMedia.framesAtCommand("ffmpeg", video, times, false, 0.0, 1920, 1080, null)
        val chain = hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p", 0))
        val gpu = RoughMedia.framesAtCommand("ffmpeg", video, times, false, 0.0, 1920, 1080, chain)
        assertEquals(listOf("ffmpeg", "-v", "error", "-copyts", "-noaccurate_seek", "-ss", "593.006267", "-i", video.absolutePath,
            "-an", "-vf", "select=between(t\\,593.005267\\,593.006267)+between(t\\,593.105256\\,593.106256),format=nv12,scale=1920:1080",
            "-fps_mode", "passthrough", "-frames:v", "2", "-f", "rawvideo", "-pix_fmt", "bgr24", "pipe:1"), cpu)
        val sel = cpu[cpu.indexOf("-vf") + 1]
        assertEquals(cpu.take(3) + d3d + cpu.drop(3).map { if (it == sel) sel.replace(",format=nv12,", ",hwdownload,format=nv12,format=nv12,") else it }, gpu)
        val key = RoughMedia.framesAtCommand("ffmpeg", video, times, true, 500.0, 1920, 1080, chain)
        assertEquals(d3d + listOf("-skip_frame", "nokey", "-copyts"), key.subList(3, 10))
        // the times are on the axis of the player; -copyts keeps the file time (axis + the file start 500 s) in the select
        assertEquals("593.006267", key[key.indexOf("-ss") + 1], "the seek counts from the file start, as the axis")
        assertTrue(key[key.indexOf("-vf") + 1].startsWith("select=between(t\\,1093.005267\\,1093.006267)+"), key[key.indexOf("-vf") + 1])
    }

    @Test
    fun `the keyframe command of the pictures is that of today on the CPU, and has the GPU options and the download before the CPU scale`() {
        val video = File("a.mp4")
        val scale = "format=nv12,scale=1920:1080"
        // the CPU commands of today (before 2026-12-24), from the start and with the seek of a range or a resume
        assertEquals(listOf("ffmpeg", "-v", "error", "-skip_frame", "nokey", "-i", video.absolutePath, "-an", "-vf", scale,
            "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"),
            RoughMedia.keysCommand("ffmpeg", video, null, 0.0, null, scale, null))
        assertEquals(listOf("ffmpeg", "-v", "error", "-skip_frame", "nokey", "-copyts", "-noaccurate_seek", "-ss", "120.017167",
            "-i", video.absolutePath, "-an", "-vf", "select=gte(t\\,620.016167),$scale", "-fps_mode", "passthrough",
            "-frames:v", "40", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"),
            RoughMedia.keysCommand("ffmpeg", video, 120.016667, 500.0, 40, scale, null))
        val chain = hw.chain("d3d11va", RoughMedia.HwDecode.Source("yuv420p", 0))
        assertEquals(listOf("ffmpeg", "-v", "error") + d3d + listOf("-skip_frame", "nokey", "-i", video.absolutePath, "-an", "-vf",
            "hwdownload,format=nv12,$scale", "-fps_mode", "passthrough", "-frames:v", "7", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"),
            RoughMedia.keysCommand("ffmpeg", video, null, 0.0, 7, scale, chain))
        val seek = RoughMedia.keysCommand("ffmpeg", video, 120.016667, 0.0, null, scale, chain)
        assertEquals("select=gte(t\\,120.016167),hwdownload,format=nv12,$scale", seek[seek.indexOf("-vf") + 1])
        assertEquals(d3d + listOf("-skip_frame", "nokey", "-copyts"), seek.subList(3, 10))
    }

    @Test
    fun `the keyframe reads of the serve step use the GPU by default, but not for a few keyframes`() {
        assertTrue(RoughMedia.HwDecode.keyframesOnGpu)
        assertTrue(RoughMedia.HwDecode.keysOnGpu(RoughMedia.HwDecode.MIN_GPU_KEYS))
        assertTrue(RoughMedia.HwDecode.keysOnGpu(30))
        assertFalse(RoughMedia.HwDecode.keysOnGpu(3), "3 keyframes of a row: the GPU start costs more than it saves")
        assertFalse(RoughMedia.HwDecode.keysOnGpu(RoughMedia.HwDecode.MIN_GPU_KEYS - 1))
    }

    @Test
    fun `a picture read asks for at most 64 KB in each read call, and the bytes are complete`() {
        val data = ByteArray(3 * 1_000_000 + 17) { (it * 31 + 7).toByte() }
        val asked = ArrayList<Int>()
        val input = object : java.io.InputStream() {
            var pos = 0
            override fun read(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                asked += len
                if (pos >= data.size) return -1
                // a pipe gives less than asked
                val n = minOf(len, 40_000, data.size - pos)
                System.arraycopy(data, pos, b, off, n)
                pos += n
                return n
            }
        }
        val first = ByteArray(1_000_000)
        val rest = ByteArray(2_000_017)
        assertTrue(RoughMedia.readFully(input, first))
        assertTrue(RoughMedia.readFully(input, rest))
        assertTrue(asked.all { it in 1..RoughMedia.READ_LIMIT }, "largest asked length ${asked.max()}")
        assertEquals(data.toList(), (first + rest).toList())
        assertFalse(RoughMedia.readFully(input, ByteArray(10)), "the end of the stream")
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
