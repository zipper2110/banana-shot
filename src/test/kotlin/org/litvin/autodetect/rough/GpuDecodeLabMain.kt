package org.litvin.autodetect.rough

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Lab tool (the user, 2026-12-21, "GPU decoding of the slow picture path"): the parity and the speed of the GPU decode
 * of [RoughMedia.pictures] against the CPU command. Reads the video only; writes the lab pictures to the out folder.
 *
 * Usage: GpuDecodeLabMain <mode> <video> <out folder> <natives folder> [method] [N]
 * - pictures: the CPU read (all pictures to cpu.raw) and the GPU read of [method] (default d3d11va), timed; the pixel
 *   differences of each picture. The keyframe video gets the slow path (one frame each second) with -Dlab.slow=true.
 * - fallback: the GPU read stops after N pictures; the CPU reads the rest after its -ss seek. The pictures after N must be
 *   equal to cpu.raw (the fps=1 grid of the seek on real frames). Needs cpu.raw of a pictures run.
 * - keyframes: the keyframe path (-skip_frame nokey) with and without -hwaccel: the time and the frames (CRC of the
 *   1920 px frames).
 * - pipeline: the Rough run with -Dbananashot.hwaccel=none and with [method]: the rows, the rally curve and the DINO
 *   rows (cosine).
 * -Dlab.count=N (pictures, fallback): only the first N pictures (a long 4K video); the time for each hour counts N s.
 * - serve: [RoughMedia.framesAt] on serve windows: the trace times of the first N rows of a serve file (S5's
 *   serve-m1220-c2.json: 10 times each second from -2 to +5 s of the row start), in parts of 30 times as the second
 *   serve read. CPU against [method]: the time for each row and the frame differences; a forced fallback in the middle of
 *   each window (it must give the CPU frames); and the keyframe read at the row start (keyOnly) on the CPU and the GPU.
 *   Usage: serve <video> <out> <natives> <method> <N> <serve file>
 * The natives folder has ffmpeg\bin, models and onnxruntime.
 */
object GpuDecodeLabMain {
    private const val SIZE = RoughMedia.WIDTH * RoughMedia.HEIGHT * 3

    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 4) { "Usage: GpuDecodeLabMain <pictures|fallback|keyframes|pipeline> <video> <out> <natives> [method] [N]" }
        val (mode, videoPath, outPath, nativesPath) = args
        val method = args.getOrNull(4) ?: "d3d11va"
        val video = File(videoPath)
        val out = File(outPath).apply { mkdirs() }
        val natives = File(nativesPath)
        val exe = if (System.getProperty("os.name").lowercase(Locale.ROOT).startsWith("windows")) ".exe" else ""
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg$exe").absolutePath
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe$exe").absolutePath
        val media = RoughMedia(ffmpeg, ffprobe)
        val base = media.probe(video)
        val probe = if (mode != "keyframes" && System.getProperty("lab.slow") == "true" && !base.fps1) {
            base.copy(fps1 = true, pictureTimes = DoubleArray(base.frameTimes.last().toInt()) { RoughMedia.fps1Time(base.frameTimes, it) })
        } else base
        val limit = System.getProperty("lab.count")?.toInt()?.takeIf { mode == "pictures" || mode == "fallback" }
        // pipeline: -Dlab.range=S runs the rows of 0 to S s (a range-only read); -Dlab.slow=true forces the slow path
        val range = System.getProperty("lab.range")?.toDouble()?.takeIf { mode == "pipeline" }
        val hours = (limit?.toDouble() ?: range ?: base.frameTimes.last()) / 3600.0
        println("Video ${video.name}: ${"%.1f".format(Locale.ROOT, hours * 60)} min, slow path ${probe.fps1}, ${probe.pictureTimes.size} pictures, methods ${RoughMedia.HwDecode.hwaccels(ffmpeg)}")
        fun perHour(seconds: Double) = "%.1f s (%.1f min for each hour of video)".format(Locale.ROOT, seconds, seconds / hours / 60)
        when (mode) {
            "pictures" -> {
                require(probe.fps1) { "not the slow path: use -Dlab.slow=true" }
                val raw = File(out, "cpu.raw")
                System.setProperty(RoughMedia.HwDecode.PROPERTY, "none")
                var t = System.nanoTime()
                val cpu = BufferedOutputStream(raw.outputStream(), 1 shl 22).use { o -> media.pictures(video, probe, count = limit) { _, b -> o.write(b) } }
                println("CPU: $cpu pictures in ${perHour((System.nanoTime() - t) / 1e9)}")
                System.setProperty(RoughMedia.HwDecode.PROPERTY, method)
                val diff = Diff()
                t = System.nanoTime()
                val gpu = BufferedInputStream(raw.inputStream(), 1 shl 22).use { input ->
                    media.pictures(video, probe, count = limit) { _, b -> diff.add(input.readNBytes(SIZE), b) }
                }
                println("GPU $method: $gpu pictures in ${perHour((System.nanoTime() - t) / 1e9)}")
                println("Pixels: $diff")
            }
            "fallback" -> {
                val n = args.getOrNull(5)?.toInt() ?: 300
                val raw = File(out, "cpu.raw").also { require(it.isFile) { "no cpu.raw: run the pictures mode first" } }
                System.setProperty(RoughMedia.HwDecode.PROPERTY, method)
                RoughMedia.HwDecode.resetForTest()
                RoughMedia.HwDecode.failAfterForTest = n
                val before = Diff()
                val after = Diff()
                val indices = ArrayList<Int>()
                val total = BufferedInputStream(raw.inputStream(), 1 shl 22).use { input ->
                    media.pictures(video, probe, count = limit) { i, b -> indices += i; (if (i < n) before else after).add(input.readNBytes(SIZE), b) }
                }
                RoughMedia.HwDecode.failAfterForTest = null
                println("Fallback after $n: $total pictures (expected ${limit ?: probe.pictureTimes.size}), indices in order without gaps ${indices == indices.indices.toList()}")
                println("GPU part: $before")
                println("CPU part after the seek (must be equal): $after")
            }
            "keyframes" -> {
                require(!base.fps1) { "not a keyframe video" }
                val (fw, fh) = RoughMedia.frameSize(base)
                fun cmd(hw: String?) = listOf(ffmpeg, "-v", "error") + (hw?.let { listOf("-hwaccel", it) } ?: emptyList()) +
                    listOf("-skip_frame", "nokey", "-i", video.absolutePath, "-an", "-vf", "format=nv12,scale=$fw:$fh",
                        "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1")
                fun crcs(hw: String?): Pair<List<Long>, Double> {
                    val t = System.nanoTime()
                    val p = ProcessBuilder(cmd(hw)).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    val list = ArrayList<Long>()
                    BufferedInputStream(p.inputStream, 1 shl 22).use { input ->
                        while (true) {
                            val b = input.readNBytes(fw * fh * 3)
                            if (b.size < fw * fh * 3) break
                            list += CRC32().apply { update(b) }.value
                        }
                    }
                    p.waitFor()
                    return list to (System.nanoTime() - t) / 1e9
                }
                val (c, tc) = crcs(null)
                val (g, tg) = crcs(method)
                println("Keyframes CPU: ${c.size} frames in ${perHour(tc)}")
                println("Keyframes GPU $method: ${g.size} frames in ${perHour(tg)}")
                println("Equal frames: ${c.zip(g).count { it.first == it.second }} of ${c.size}")
            }
            "pipeline" -> {
                val models = File(natives, "models")
                File(natives, "onnxruntime").takeIf { it.isDirectory && System.getProperty("onnxruntime.native.path") == null }
                    ?.let { System.setProperty("onnxruntime.native.path", it.absolutePath) }
                fun run(m: String): Pair<RoughPipeline.Result, Double> {
                    System.setProperty(RoughMedia.HwDecode.PROPERTY, m)
                    RoughMedia.HwDecode.resetForTest()
                    val t = System.nanoTime()
                    RoughMedia.fps1ForTest = System.getProperty("lab.slow") == "true"
                    val r = RoughPipeline(ffmpeg, ffprobe, models).run(video, rangeOf = { range?.let { 0.0..it } })
                    return r to (System.nanoTime() - t) / 1e9
                }
                val (c, tc) = run("none")
                val (g, tg) = run(method)
                println("CPU run: ${perHour(tc)}, stages ${c.stageSeconds}")
                println("GPU run $method: ${perHour(tg)}, stages ${g.stageSeconds}")
                println("Rows: CPU ${c.rows.size}, GPU ${g.rows.size}, equal ${c.rows == g.rows}")
                val dp = c.prob.indices.maxOfOrNull { abs(c.prob[it] - g.prob[it]) } ?: 0f
                println("Rally curve: ${c.prob.size} seconds, max abs difference ${"%.5f".format(Locale.ROOT, dp)}")
                val cos = c.dino.indices.map { cosine(c.dino[it], g.dino[it]) }.sorted()
                if (cos.isNotEmpty()) println("DINO cosine: ${cos.size} rows, min ${"%.5f".format(Locale.ROOT, cos.first())}, " +
                    "p01 ${"%.5f".format(Locale.ROOT, cos[cos.size / 100])}, median ${"%.5f".format(Locale.ROOT, cos[cos.size / 2])}")
            }
            "serve" -> {
                val n = args.getOrNull(5)?.toInt() ?: 20
                val rows = com.fasterxml.jackson.databind.ObjectMapper().readTree(File(args[6]))["rows"].take(n)
                val windows = rows.map { r -> r["trace"]["times"].map { it.asDouble() }.toDoubleArray() }
                val start = media.startTime(video)
                fun read(m: String, keyOnly: Boolean, times: DoubleArray): Pair<List<ByteArray?>, Double> {
                    System.setProperty(RoughMedia.HwDecode.PROPERTY, m)
                    val t = System.nanoTime()
                    val f = times.toList().chunked(30).flatMap { media.framesAt(video, base, it.toDoubleArray(), keyOnly, start) }
                    return f to (System.nanoTime() - t) / 1e9
                }
                val diff = Diff(); val forced = Diff(); val key = Diff()
                var tc = 0.0; var tg = 0.0; var tkc = 0.0; var tkg = 0.0; var nulls = 0; var frames = 0
                RoughMedia.HwDecode.resetForTest()
                for ((i, w) in windows.withIndex()) {
                    val (c, a) = read("none", false, w)
                    val (g, b) = read(method, false, w)
                    tc += a; tg += b; frames += w.size
                    nulls += c.count { it == null } + g.count { it == null }
                    c.indices.forEach { j -> if (c[j] != null && g[j] != null) diff.addRaw(c[j]!!, g[j]!!) }
                    // the forced fallback: the GPU stops after 12 frames, then the CPU reads the part again (and the next
                    // parts of the window: a failed method is not used again)
                    RoughMedia.HwDecode.failAfterForTest = 12
                    val (fb, _) = read(method, false, w)
                    RoughMedia.HwDecode.failAfterForTest = null
                    RoughMedia.HwDecode.resetForTest()
                    c.indices.forEach { j -> if (c[j] != null && fb[j] != null) forced.addRaw(c[j]!!, fb[j]!!) }
                    if (!base.fps1) {
                        // the first serve read: the keyframes of the row (row start to +5 s)
                        val a0 = rows[i]["rowStart"].asDouble()
                        val kt = base.pictureTimes.filter { it >= a0 - 1e-6 && it <= a0 + 5 }.toDoubleArray()
                        if (kt.isNotEmpty()) {
                            val (kc, x) = read("none", true, kt)
                            RoughMedia.HwDecode.keyframesOnGpu = true
                            val (kg, y) = read(method, true, kt)
                            RoughMedia.HwDecode.keyframesOnGpu = false
                            tkc += x; tkg += y
                            kc.indices.forEach { j -> if (kc[j] != null && kg[j] != null) key.addRaw(kc[j]!!, kg[j]!!) }
                        }
                    }
                }
                val k = windows.size.toDouble()
                println("Serve windows: ${windows.size} rows, $frames frames, null frames $nulls")
                println("CPU: %.2f s for each row; GPU %s: %.2f s for each row".format(Locale.ROOT, tc / k, method, tg / k))
                println("Frames GPU against CPU: $diff")
                println("Forced fallback (stop after 12 frames) against CPU (must be equal): $forced")
                if (!base.fps1) println("Keyframe read: CPU %.2f s, GPU %.2f s for each row; frames: %s".format(Locale.ROOT, tkc / k, tkg / k, key))
            }
            else -> error("unknown mode $mode")
        }
    }

    private fun cosine(a: FloatArray, b: FloatArray): Double {
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { ab += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i] }
        return if (aa == 0.0 || bb == 0.0) 1.0 else ab / sqrt(aa * bb)
    }

    /** The pixel differences of pictures: the equal pictures, the largest and the mean absolute difference. */
    private class Diff {
        var count = 0; var equal = 0; var max = 0; var sum = 0.0
        /** A frame of any size (the 1920 px BGR frames of the serve windows). */
        fun addRaw(a: ByteArray, b: ByteArray) = if (a.size == b.size) add(a, b) else { count++; max = 255 }

        fun add(a: ByteArray, b: ByteArray) {
            count++
            var m = 0; var s = 0L
            for (i in b.indices) { val d = abs((a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)); s += d; if (d > m) m = d }
            if (m == 0) equal++
            max = maxOf(max, m); sum += s.toDouble() / b.size
        }
        override fun toString() = "$count pictures, $equal equal, max abs ${max}, mean abs ${"%.4f".format(Locale.ROOT, if (count == 0) 0.0 else sum / count)}"
    }
}
