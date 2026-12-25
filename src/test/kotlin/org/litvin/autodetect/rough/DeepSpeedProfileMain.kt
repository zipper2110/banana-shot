package org.litvin.autodetect.rough

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * S5 lab profile (gap program, 2026-12-25, the 2 speed-ups of the deep search): where the time of [RoughPose] goes on
 * real pictures, before any change. For each picture: [RoughPose.detect] (all), its CPU part (the tile crop, the resize
 * and the input fill: a copy of the steps of RoughPose.yolox), each [RoughPose.poseBox] (all) and its CPU part (a copy of
 * the warp), and the poses that the player rule needs ([RoughServe.nearFar] in its own order).
 * Arguments: <natives> <video> <t0> <t1> <rate (pictures each second, 0 = the keyframes)>.
 */
object DeepSpeedProfileMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val natives = File(args[0])
        val video = File(args[1])
        val t0 = args[2].toDouble()
        val t1 = args[3].toDouble()
        val rate = args[4].toDouble()
        val media = RoughMedia(File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath, File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath)
        val probe = media.probe(video)
        val start = media.startTime(video)
        val (w, h) = RoughMedia.frameSize(probe)
        val keyOnly = rate <= 0.0
        val frames = probe.frameTimes.filter { it in t0..t1 }
        val times = if (keyOnly) probe.pictureTimes.filter { it in t0..t1 } else
            generateSequence(t0) { it + 1.0 / rate }.takeWhile { it <= t1 }.map { x -> frames.minBy { kotlin.math.abs(it - x) } }.distinct().toList()
        var a = System.nanoTime()
        val imgs = media.framesAt(video, probe, times.toDoubleArray(), keyOnly && !probe.fps1, start)
        val readN = System.nanoTime() - a
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        RoughPose(File(natives, "models/" + RoughPose.DETECTOR_FILE), File(natives, "models/" + RoughPose.POSE_FILE), threads).use { pose ->
            // warm-up: the first runs are slow
            imgs.filterNotNull().take(2).forEach { pose.persons(it, w, h) }
            var detAll = 0L; var detCpu = 0L; var poseAll = 0L; var poseCpu = 0L; var boxes = 0; var need = 0; var pics = 0
            val buf = ByteBuffer.allocateDirect(4 * 3 * 640 * 640).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val pbuf = ByteBuffer.allocateDirect(4 * 3 * 192 * 256).order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (img in imgs) {
                if (img == null) continue
                pics++
                a = System.nanoTime()
                val bs = pose.detect(img, w, h)
                detAll += System.nanoTime() - a
                a = System.nanoTime()
                for ((x0, y0, x1, y1) in RoughPose.tiles(w, h)) {
                    val tile = if (x0 == 0 && y0 == 0 && x1 == w && y1 == h) img else RoughPose.crop(img, w, x0, y0, x1, y1)
                    fill(buf, tile, x1 - x0, y1 - y0)
                }
                detCpu += System.nanoTime() - a
                val people = ArrayList<RoughPose.Person>()
                for (b in bs) {
                    a = System.nanoTime()
                    people.add(pose.poseBox(img, w, h, b))
                    poseAll += System.nanoTime() - a
                    a = System.nanoTime()
                    warp(pbuf, img, w, h, b)
                    poseCpu += System.nanoTime() - a
                }
                boxes += bs.size
                need += needed(people, w, h)
            }
            fun ms(n: Long) = "%.1f ms".format(java.util.Locale.ROOT, n / 1e6 / pics)
            println("pictures $pics (read ${ms(readN)} each), boxes for each picture %.2f, poses that the player rule needs %.2f"
                .format(java.util.Locale.ROOT, boxes.toDouble() / pics, need.toDouble() / pics))
            println("detect: all ${ms(detAll)}, CPU part ${ms(detCpu)}; poses: all ${ms(poseAll)} (%.1f ms each), CPU part (warp) ${ms(poseCpu)}"
                .format(java.util.Locale.ROOT, poseAll / 1e6 / maxOf(1, boxes)))
            println("persons = detect + poses: ${ms(detAll + poseAll)}")
        }
    }

    /** The poses that nearFar needs in its own order: near = the lower 55 % tallest first to a score above 0.5 (150 px or
     *  more); far = the far candidates nearest to the middle first to a score above 0.4. A pose counts once. */
    private fun needed(people: List<RoughPose.Person>, w: Int, h: Int): Int {
        val read = HashSet<Int>()
        val near = people.indices.filter { people[it].y2 > 0.45 * h && people[it].height >= 150 }.sortedByDescending { people[it].height }
        var r: RoughPose.Person? = null
        for (i in near) { read.add(i); if (people[i].score > 0.5) { r = people[i]; break } }
        if (r == null) return read.size
        val mid = w / 2.0
        val far = people.indices.filter { val p = people[it]; p.y2 < r.y1 + 0.5 * r.height && p.height > 40 && p.height < 0.7 * r.height && kotlin.math.abs(p.cx - mid) < 620 }
            .sortedBy { kotlin.math.abs(people[it].cx - mid) }
        for (i in far) { read.add(i); if (people[i].score > 0.4) break }
        return read.size
    }

    /** A copy of the CPU steps of RoughPose.yolox: the resize and the input fill. */
    private fun fill(input: java.nio.FloatBuffer, img: ByteArray, w: Int, h: Int) {
        val ratio = minOf(640.0 / h, 640.0 / w)
        val rw = (w * ratio).toInt()
        val rh = (h * ratio).toInt()
        val small = RoughPose.resizeBilinear(img, w, h, rw, rh)
        val plane = 640 * 640
        for (i in 0 until 3 * plane) input.put(i, 114f)
        for (y in 0 until rh) for (x in 0 until rw) {
            val s = (y * rw + x) * 3
            val d = y * 640 + x
            for (c in 0 until 3) input.put(c * plane + d, (small[s + c].toInt() and 0xFF).toFloat())
        }
    }

    /** A copy of the warp of RoughPose.pose. */
    private fun warp(out: java.nio.FloatBuffer, bgr: ByteArray, w: Int, h: Int, b: FloatArray) {
        val cx = (b[0] + b[2]) * 0.5
        val cy = (b[1] + b[3]) * 0.5
        var sw = (b[2] - b[0]) * 1.25
        val sh = (b[3] - b[1]) * 1.25
        if (sw <= sh * 0.75) sw = sh * 0.75
        val s = 192 / sw
        val plane = 192 * 256
        val mean = doubleArrayOf(0.485, 0.456, 0.406)
        val std = doubleArrayOf(0.229, 0.224, 0.225)
        for (y in 0 until 256) {
            val fy = (y - 128.0) / s + cy
            for (x in 0 until 192) {
                val fx = (x - 96.0) / s + cx
                val x0 = floor(fx).toInt()
                val y0 = floor(fy).toInt()
                val ax = fx - x0
                val ay = fy - y0
                for (c in 0 until 3) {
                    fun px(xx: Int, yy: Int): Double = if (xx < 0 || yy < 0 || xx >= w || yy >= h) 0.0 else (bgr[(yy * w + xx) * 3 + c].toInt() and 0xFF).toDouble()
                    val v = (1 - ay) * ((1 - ax) * px(x0, y0) + ax * px(x0 + 1, y0)) + ay * ((1 - ax) * px(x0, y0 + 1) + ax * px(x0 + 1, y0 + 1))
                    val rgb = 2 - c
                    out.put(rgb * plane + y * 192 + x, ((v.roundToInt().coerceIn(0, 255) / 255.0 - mean[rgb]) / std[rgb]).toFloat())
                }
            }
        }
    }
}
