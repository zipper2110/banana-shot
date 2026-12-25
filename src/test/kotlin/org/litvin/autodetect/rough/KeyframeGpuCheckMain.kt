package org.litvin.autodetect.rough

import java.io.File
import java.util.Locale
import java.util.zip.CRC32
import kotlin.system.exitProcess

/**
 * Lab check (the manager, 2026-12-24): the keyframe path of [RoughMedia.pictures] and the keyOnly reads of
 * [RoughMedia.framesAt] on the GPU must give the pictures of the CPU command, byte for byte. Reads the videos only.
 *
 * For each video, on the first [seconds] s (a short part), with -Dbananashot.hwaccel=none (the CPU read of today)
 * against the method:
 * - full: the pictures from the start;
 * - range: a range read from the middle of the part ([pictures] first > 0, a count);
 * - tail: a resume to the end of the part (first > 0; count to the end of the part);
 * - fallback: the GPU process stops in the middle; the CPU reads the rest after its seek; no picture lost or doubled;
 * - stop: a stop by the user in the middle: the read ends with InterruptedException and gives no picture after it;
 * - serve: [RoughMedia.framesAt] keyOnly on the keyframe times of the part (in parts of 30, as the serve step).
 * - dense: [RoughMedia.framesAt] on all frames of 2 s in the middle of the part, in parts of [RoughServeStage.DENSE_CHUNK]
 *   (the dense read of E501).
 * - slow: with -Dcheck.slow=true, the full read again on the slow path (one frame each second), also for a keyframe video.
 * A video on the slow path (one frame each second) is checked as well; it is the path of E501.
 * Prints one line for each check and "ALL EQUAL" or the count of problems.
 *
 * Usage: KeyframeGpuCheckMain <natives folder> <method> <seconds> <video>...
 */
object KeyframeGpuCheckMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val natives = File(args[0])
        val method = args[1]
        val seconds = args[2].toDouble()
        val exe = if (System.getProperty("os.name").lowercase(Locale.ROOT).startsWith("windows")) ".exe" else ""
        val media = RoughMedia(File(natives, "ffmpeg/bin/ffmpeg$exe").absolutePath, File(natives, "ffmpeg/bin/ffprobe$exe").absolutePath)
        var problems = 0
        for (path in args.drop(3)) {
            val video = File(path)
            val probe = media.probe(video)
            val start = media.startTime(video)
            val inPart = probe.pictureTimes.count { it < seconds }
            println("== ${video.name}: slow path ${probe.fps1}, ${probe.pictureTimes.size} pictures, $inPart in the first ${seconds.toInt()} s, start $start")
            fun use(m: String) {
                System.setProperty(RoughMedia.HwDecode.PROPERTY, m)
                RoughMedia.HwDecode.resetForTest()
            }
            fun read(m: String, first: Int, count: Int?, cancelAfter: Int? = null, p: RoughMedia.Probe = probe): Pair<List<Pair<Int, Long>>, String> {
                use(m)
                val got = ArrayList<Pair<Int, Long>>()
                val t = System.nanoTime()
                val end = try {
                    val n = media.pictures(video, p, cancel = { cancelAfter != null && got.size >= cancelAfter }, first = first, count = count, start = start) { i, b ->
                        got += i to CRC32().apply { update(b) }.value
                    }
                    "returned $n"
                } catch (e: InterruptedException) {
                    "stopped"
                }
                return got to "%s in %.2f s".format(Locale.ROOT, end, (System.nanoTime() - t) / 1e9)
            }
            fun check(name: String, cpu: List<Pair<Int, Long>>, gpu: List<Pair<Int, Long>>, note: String) {
                val ok = cpu == gpu
                if (!ok) problems++
                val firstDiff = cpu.indices.firstOrNull { it >= gpu.size || cpu[it] != gpu[it] }
                println("$name: CPU ${cpu.size}, GPU ${gpu.size}, ${if (ok) "EQUAL" else "DIFFERENT (first at $firstDiff)"}; $note")
            }
            val denseOnly = System.getProperty("check.denseOnly") == "true"
            if (!denseOnly) {
            // full: the part from the start
            val (cpuFull, tc) = read("none", 0, inPart)
            val (gpuFull, tg) = read(method, 0, inPart)
            check("full", cpuFull, gpuFull, "CPU $tc, GPU $tg")
            // range: from the middle of the part, a third of it
            val mid = inPart / 2
            val (cpuRange, _) = read("none", mid, maxOf(1, inPart / 3))
            val (gpuRange, tr) = read(method, mid, maxOf(1, inPart / 3))
            check("range", cpuRange, gpuRange, "first $mid; GPU $tr")
            // tail: a resume at 3/4 of the part to the end of the part
            val q = inPart * 3 / 4
            val (cpuTail, _) = read("none", q, inPart - q)
            val (gpuTail, tt) = read(method, q, inPart - q)
            check("tail", cpuTail, gpuTail, "first $q; GPU $tt")
            // fallback: the GPU stops after a third; the CPU reads the rest
            RoughMedia.HwDecode.failAfterForTest = maxOf(1, inPart / 3)
            val (fb, tf) = read(method, 0, inPart)
            RoughMedia.HwDecode.failAfterForTest = null
            val order = fb.map { it.first } == (0 until fb.size).toList()
            if (!order) problems++
            check("fallback", cpuFull, fb, "GPU stops after ${inPart / 3}; indices in order with no gap or double: $order; $tf")
            // stop: the user stops after a third
            val (st, ts) = read(method, 0, inPart, cancelAfter = maxOf(1, inPart / 3))
            val stopOk = ts.startsWith("stopped") && st == cpuFull.take(st.size) && st.size <= inPart / 3 + 2 * 8
            if (!stopOk) problems++
            println("stop: ${st.size} pictures before the stop, ${if (stopOk) "OK" else "PROBLEM"} ($ts)")
            // serve: the keyOnly reads of the keyframe times of the part
            if (!probe.fps1) {
                val times = probe.pictureTimes.filter { it < seconds }.toDoubleArray()
                fun serve(m: String, part: Int = 30): Pair<List<Long?>, Double> {
                    use(m)
                    val t = System.nanoTime()
                    val f = times.toList().chunked(part).flatMap { media.framesAt(video, probe, it.toDoubleArray(), true, start) }
                    return f.map { b -> b?.let { CRC32().apply { update(it) }.value } } to (System.nanoTime() - t) / 1e9
                }
                val (c, a) = serve("none")
                val (g, b) = serve(method)
                val ok = c == g
                if (!ok) problems++
                println("serve keyOnly: ${times.size} times, CPU nulls ${c.count { it == null }}, GPU nulls ${g.count { it == null }}, " +
                    "${if (ok) "EQUAL" else "DIFFERENT"}; CPU %.2f s, GPU %.2f s".format(Locale.ROOT, a, b))
                // small reads (S5): 3 keyframes for each read, as the serve first pass of a row: the GPU start must not cost more
                val (c3, a3) = serve("none", 3)
                val (g3, b3) = serve(method, 3)
                if (c3 != g3) problems++
                println("serve keyOnly, 3 for each read: ${(times.size + 2) / 3} reads, ${if (c3 == g3) "EQUAL" else "DIFFERENT"}; " +
                    "CPU %.1f ms, GPU %.1f ms for each read".format(Locale.ROOT, a3 * 1000 / ((times.size + 2) / 3), b3 * 1000 / ((times.size + 2) / 3)))
            }
            }
            // dense: all frames of 2 s in the middle of the part
            val d0 = seconds / 2
            val dense = probe.frameTimes.filter { it >= d0 && it < d0 + 2 }.toDoubleArray()
            fun denseRead(m: String): Pair<List<Long?>, Double> {
                use(m)
                val t = System.nanoTime()
                val f = dense.toList().chunked(RoughServeStage.DENSE_CHUNK).flatMap { media.framesAt(video, probe, it.toDoubleArray(), false, start) }
                return f.map { b -> b?.let { CRC32().apply { update(it) }.value } } to (System.nanoTime() - t) / 1e9
            }
            val (dc, da) = denseRead("none")
            val (dg, db) = denseRead(method)
            if (dc != dg || dc.any { it == null }) problems++
            println("dense: ${dense.size} frames, CPU nulls ${dc.count { it == null }}, GPU nulls ${dg.count { it == null }}, " +
                "${if (dc == dg) "EQUAL" else "DIFFERENT"}; CPU %.2f s, GPU %.2f s".format(Locale.ROOT, da, db))
            // slow: the slow path on the same video (a probe of one picture each second)
            if (System.getProperty("check.slow") == "true" && !probe.fps1) {
                val n = minOf(probe.seconds, seconds.toInt())
                val slow = probe.copy(pictureTimes = DoubleArray(probe.seconds) { it.toDouble() }, fps1 = true)
                val (sc, sa) = read("none", 0, n, p = slow)
                val (sg, sb) = read(method, 0, n, p = slow)
                check("slow path", sc, sg, "CPU $sa, GPU $sb")
            }
        }
        println(if (problems == 0) "ALL EQUAL" else "$problems PROBLEMS")
        exitProcess(if (problems == 0) 0 else 1)
    }
}
