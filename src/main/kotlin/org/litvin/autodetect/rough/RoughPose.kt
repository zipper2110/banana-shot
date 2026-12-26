package org.litvin.autodetect.rough

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * The people of one picture: the port of the lab pose step (tools/auto-analysis/pose_extract.py tiles and merge) with
 * the COCO pose pair of E473 (the user's choice: models trained on COCO, the HRNet backbone on ImageNet-1k) and ONNX
 * Runtime on the device that [OrtSelector] chooses. The lab reference is ws/s5/a_coco/coco_pose.py (rtmlib 0.0.16 YOLOX decode and crop).
 * - Person boxes: YOLOX-m of the YOLOX authors (COCO, 640 x 640, raw output with no NMS in the file: [decodeYolox]) on
 *   the full frame and on 2 overlapping tiles of the upper part of the frame (the far players are small); the person
 *   class only, a box with a score of 0.3 or less goes, a box cut by an inner tile edge goes, and duplicate boxes of the
 *   tiles merge ([merge]).
 * - Body poses: HRNet-w32 (MMPose COCO, 17 COCO keypoints, input 192 x 256, heatmaps of 48 x 64: [heatmapKeypoints])
 *   for each box.
 * The picture is BGR bytes of the lab frame (1920 px wide). The pixel steps follow OpenCV (resize and warpAffine with
 * INTER_LINEAR) in floating point; OpenCV uses fixed point, so a pixel can differ by 1 level.
 *
 * Memory (S5, the M1 run: peak RSS 2 GB in the serve step): the model inputs are 2 direct buffers that all runs use
 * again (ONNX Runtime reads them with no copy), the YOLOX output is read as one float buffer (not 8400 Java arrays),
 * and the full-frame tile is the picture itself (no copy). The people are byte-equal to the code before. The ONNX
 * Runtime memory arena stays on: with it off the step took 6 to 11 % longer for 160 to 170 MB less memory (S5 P3).
 *
 * [cancel] = true ends the wait for the first load on a GPU ([OrtSelector.open], InterruptedException).
 *
 * Speed-up 1 (S5, 2026-12-25): when a model runs on a GPU, [AHEAD_THREADS] helper threads make the next model inputs
 * while the GPU runs: the 2 tile inputs of the detector during the run of the full frame, and the warp of the next
 * known box ([Next]) during a pose run. The order of the runs and the input values stay the same. On the CPU nothing
 * runs ahead (the model threads take the cores). The extra buffers (2 detector inputs, 9.8 MB, and 1 pose input,
 * 0.6 MB) come at the first use. One thread uses a [RoughPose] at a time.
 */
class RoughPose(
    detector: File, pose: File, threads: Int = Runtime.getRuntime().availableProcessors(), devices: OrtSelector = OrtSelector.app(),
    cancel: () -> Boolean = { false },
) : AutoCloseable {

    /** One person: the box in pixels, [score] = the mean keypoint score, [kp] = 17 x (x, y, score). */
    class Person(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val score: Float, val kp: FloatArray) {
        val height: Float get() = y2 - y1
        val cx: Float get() = (x1 + x2) / 2
    }

    // the guard before the first ONNX Runtime load: an old C++ runtime stops the JVM there ([CppRuntime])
    init {
        CppRuntime.check()
    }

    private val det: OrtNet = devices.open(detectorModel(detector, threads), cancel)
    private val pos: OrtNet = try {
        devices.open(poseModel(pose, threads), cancel)
    } catch (e: Throwable) {
        det.close()
        throw e
    }
    private val detInput: FloatBuffer = direct(3 * DET_SIZE * DET_SIZE)
    private val poseInput: FloatBuffer = direct(3 * POSE_W * POSE_H)

    /** A box of a picture whose pose the caller asks for next (the warp of its input can start early). */
    internal class Next(val bgr: ByteArray, val box: FloatArray)

    /** A pose input made ahead: the picture, its size, the box, the buffer and the job. */
    private class Made(val bgr: ByteArray, val w: Int, val h: Int, val box: FloatArray, val input: FloatBuffer, val job: Future<*>)

    private var ahead: ExecutorService? = null
    private var tileInputs: Array<FloatBuffer>? = null
    private var poseInput2: FloatBuffer? = null
    private var made: Made? = null

    private fun ahead(): ExecutorService = ahead
        ?: Executors.newFixedThreadPool(AHEAD_THREADS) { r -> Thread(r, "rough-pose-inputs").apply { isDaemon = true } }.also { ahead = it }

    /** The people of a BGR picture of [w] x [h] pixels. */
    fun persons(bgr: ByteArray, w: Int, h: Int): List<Person> {
        val boxes = detect(bgr, w, h)
        return boxes.map { b -> pose(bgr, w, h, b) }
    }

    /**
     * The near and the far player of a picture ([RoughServe.nearFar]) with only the poses that the rule needs (the deep
     * search; S5, 2026-12-25). The same players as nearFar of [persons]. [toCourt]: the court rule of the far player
     * (singles with a trusted court, [RoughServe.nearFar]); null: the rule of the middle.
     */
    fun players(bgr: ByteArray, w: Int, h: Int, toCourt: ((Double, Double) -> DoubleArray)? = null): Pair<Person?, Person?> {
        val boxes = detect(bgr, w, h)
        return RoughServe.nearFar(boxes, w, h, toCourt) { i, next -> pose(bgr, w, h, boxes[i], if (next >= 0) Next(bgr, boxes[next]) else null) }
    }

    /** pose_extract.detect: the boxes (x1, y1, x2, y2) of the full frame and the tiles, merged. */
    internal fun detect(bgr: ByteArray, w: Int, h: Int): List<FloatArray> {
        val tiles = tiles(w, h)
        fun fill(k: Int, input: FloatBuffer): Double {
            val (x0, y0, x1, y1) = tiles[k]
            val tile = if (x0 == 0 && y0 == 0 && x1 == w && y1 == h) bgr else crop(bgr, w, x0, y0, x1, y1)
            return yoloxInput(input, tile, x1 - x0, y1 - y0)
        }
        // with a GPU the inputs of the tiles after the first are made during the first runs (speed-up 1)
        val early = if (det.onGpu) {
            val bufs = tileInputs ?: Array(tiles.size - 1) { direct(3 * DET_SIZE * DET_SIZE) }.also { tileInputs = it }
            (1 until tiles.size).map { k -> bufs[k - 1] to ahead().submit<Double> { fill(k, bufs[k - 1]) } }
        } else null
        val out = ArrayList<FloatArray>()
        try {
            for ((k, t) in tiles.withIndex()) {
                val (x0, y0, x1, _) = t
                val (input, ratio) = if (early == null || k == 0) detInput to fill(k, detInput) else early[k - 1].let { (buf, job) -> buf to get(job) }
                for (b in yolox(input, ratio)) {
                    if ((x0 > 0 && b[0] < 3) || (x1 < w && b[2] > (x1 - x0) - 3)) continue
                    out.add(floatArrayOf(b[0] + x0, b[1] + y0, b[2] + x0, b[3] + y0))
                }
            }
        } finally {
            // no job may write a buffer after this call
            early?.forEach { (_, job) -> runCatching { job.get() } }
        }
        return merge(out)
    }

    /** The YOLOX input of [img] (the rtmlib resize and the 114 border) in [input]; out: the resize ratio. */
    private fun yoloxInput(input: FloatBuffer, img: ByteArray, w: Int, h: Int): Double {
        val ratio = minOf(DET_SIZE.toDouble() / h, DET_SIZE.toDouble() / w)
        val rw = (w * ratio).toInt()
        val rh = (h * ratio).toInt()
        val small = resizeBilinear(img, w, h, rw, rh)
        val plane = DET_SIZE * DET_SIZE
        for (i in 0 until 3 * plane) input.put(i, 114f)
        for (y in 0 until rh) for (x in 0 until rw) {
            val s = (y * rw + x) * 3
            val d = y * DET_SIZE + x
            for (c in 0 until 3) input.put(c * plane + d, (small[s + c].toInt() and 0xFF).toFloat())
        }
        return ratio
    }

    /** rtmlib YOLOX (no NMS in the model): the person boxes with a score above 0.3 in the pixels of the tile of [input]. */
    private fun yolox(input: FloatBuffer, ratio: Double): List<FloatArray> {
        input.rewind()
        val out = det.run(input, 1)[0]
        return decodeYolox(out, out.remaining() / DET_ROWS, ratio)
    }

    /**
     * The pose of one box (x1, y1, x2, y2) with no detector (the second serve pass, [RoughServeDense]; the deep search).
     * [next]: the box whose pose the caller asks for next, if known (speed-up 1).
     */
    internal fun poseBox(bgr: ByteArray, w: Int, h: Int, box: FloatArray, next: Next? = null): Person = pose(bgr, w, h, box, next)

    /** The rtmlib crop of a box: the center (cx, cy) and the size (sw, sh) with the padding and the 3:4 shape. */
    private fun cropOf(b: FloatArray): DoubleArray {
        val cx = (b[0] + b[2]) * 0.5
        val cy = (b[1] + b[3]) * 0.5
        var sw = (b[2] - b[0]) * PADDING.toDouble()
        var sh = (b[3] - b[1]) * PADDING.toDouble()
        val aspect = POSE_W.toDouble() / POSE_H
        if (sw > sh * aspect) sh = sw / aspect else sw = sh * aspect
        return doubleArrayOf(cx, cy, sw, sh)
    }

    /**
     * The top-down pose of one box: the rtmlib crop (padding 1.25), the MMPose normalization, the heatmap decode. With
     * a GPU, the input of [next] is made during the run.
     */
    private fun pose(bgr: ByteArray, w: Int, h: Int, b: FloatArray, next: Next? = null): Person {
        val (cx, cy, sw, sh) = cropOf(b)
        val m = made
        made = null
        val input = if (m != null && m.bgr === bgr && m.box === b && m.w == w && m.h == h) {
            get(m.job)
            m.input
        } else {
            m?.let { runCatching { it.job.get() } }
            warp(bgr, w, h, cx, cy, sw)
        }
        if (next != null && pos.onGpu) {
            val other = if (input === poseInput) poseInput2 ?: direct(3 * POSE_W * POSE_H).also { poseInput2 = it } else poseInput
            val (ncx, ncy, nsw) = cropOf(next.box)
            made = Made(next.bgr, w, h, next.box, other, ahead().submit { warpInto(other, next.bgr, w, h, ncx, ncy, nsw) })
        }
        val out = pos.run(input, 1)[0]
        val kp = heatmapKeypoints(Array(KEYPOINTS) { Array(MAP_H) { FloatArray(MAP_W).also { row -> out.get(row) } } }, cx, cy, sw, sh)
        var sum = 0.0
        for (k in 0 until KEYPOINTS) sum += kp[3 * k + 2]
        return Person(b[0], b[1], b[2], b[3], (sum / KEYPOINTS).toFloat(), kp)
    }

    /**
     * top_down_affine with rotation 0: the scale s = [POSE_W] / [sw] maps the center (cx, cy) to the center of the
     * input; warpAffine samples the picture at the inverse map of each integer output pixel (border 0); then the RGB
     * order and (value / 255 - mean) / std with the ImageNet mean and std (the MMPose 0.x training config).
     */
    private fun warp(bgr: ByteArray, w: Int, h: Int, cx: Double, cy: Double, sw: Double): FloatBuffer {
        warpInto(poseInput, bgr, w, h, cx, cy, sw)
        return poseInput
    }

    override fun close() {
        made?.let { runCatching { it.job.get() } }
        ahead?.shutdownNow()
        det.close()
        pos.close()
    }

    companion object {
        /** [warp] into [out] (3 x [POSE_H] x [POSE_W] values, written by their index). */
        private fun warpInto(out: FloatBuffer, bgr: ByteArray, w: Int, h: Int, cx: Double, cy: Double, sw: Double) {
            val s = POSE_W / sw
            val plane = POSE_W * POSE_H
            for (y in 0 until POSE_H) {
                val fy = (y - POSE_H * 0.5) / s + cy
                for (x in 0 until POSE_W) {
                    val fx = (x - POSE_W * 0.5) / s + cx
                    val x0 = floor(fx).toInt()
                    val y0 = floor(fy).toInt()
                    val ax = fx - x0
                    val ay = fy - y0
                    for (c in 0 until 3) {
                        fun px(xx: Int, yy: Int): Double =
                            if (xx < 0 || yy < 0 || xx >= w || yy >= h) 0.0 else (bgr[(yy * w + xx) * 3 + c].toInt() and 0xFF).toDouble()
                        val v = (1 - ay) * ((1 - ax) * px(x0, y0) + ax * px(x0 + 1, y0)) + ay * ((1 - ax) * px(x0, y0 + 1) + ax * px(x0 + 1, y0 + 1))
                        val rgb = 2 - c
                        out.put(rgb * plane + y * POSE_W + x, ((v.roundToInt().coerceIn(0, 255) / 255.0 - MEAN[rgb]) / STD[rgb]).toFloat())
                    }
                }
            }
        }

        /** The helper threads of speed-up 1 (GPU only). */
        private const val AHEAD_THREADS = 2

        /** The result of a helper job; its fault is thrown as it is. */
        private fun <T> get(job: Future<T>): T = try {
            job.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }

        /** yolox_m.onnx of the YOLOX release 0.1.1rc0 (Megvii, Apache-2.0, COCO), renamed. */
        const val DETECTOR_FILE = "yolox_m_coco.onnx"

        /** HRNet-w32 COCO 256 x 192 of the MMPose zoo (Apache-2.0), exported to ONNX (ws/s5/a_coco/export.py, E473). */
        const val POSE_FILE = "hrnet_w32_coco_256x192.onnx"
        const val KEYPOINTS = 17
        private const val DET_SIZE = 640
        private const val DET_SCORE = 0.3
        private const val NMS_IOU = 0.45
        private const val POSE_W = 192
        private const val POSE_H = 256
        private const val MAP_W = 48
        private const val MAP_H = 64

        /** The rows of the YOLOX output: the cells of the strides 8, 16 and 32. */
        private const val DET_ROWS = 8400

        /** The largest difference of an output value on a GPU. CoreML on the M1: 0.0001 (values up to 4) and 0.000002 (0 to 1). */
        private const val DET_LIMIT = 0.01f
        private const val POSE_LIMIT = 0.005f

        /** The detector for [OrtSelector]. */
        internal fun detectorModel(file: File, threads: Int) = OrtModel(
            name = "yolox", file = file, input = "images", rowShape = longArrayOf(3, DET_SIZE.toLong(), DET_SIZE.toLong()),
            batch = 1, freeDimension = null, outputs = listOf("output"), limit = DET_LIMIT, threads = threads, interOp = 1,
            testInput = {
                val picture = OrtTestInput.picture(DET_SIZE, DET_SIZE, 300, 500, 330)
                val plane = DET_SIZE * DET_SIZE
                val out = direct(3 * plane)
                for (i in 0 until plane) for (c in 0 until 3) out.put((2 - c) * plane + i, (picture[3 * i + c].toInt() and 0xFF).toFloat())
                out
            },
        )

        /** The pose model for [OrtSelector]. */
        internal fun poseModel(file: File, threads: Int) = OrtModel(
            name = "hrnet", file = file, input = "input", rowShape = longArrayOf(3, POSE_H.toLong(), POSE_W.toLong()),
            batch = 1, freeDimension = "n", outputs = listOf("heatmaps"), limit = POSE_LIMIT, threads = threads, interOp = 1,
            testInput = {
                val picture = OrtTestInput.picture(POSE_W, POSE_H, 90, 235, 185)
                // R G B to the B G R of the video pictures
                for (i in picture.indices step 3) { val r = picture[i]; picture[i] = picture[i + 2]; picture[i + 2] = r }
                direct(3 * POSE_W * POSE_H).also { warpInto(it, picture, POSE_W, POSE_H, POSE_W * 0.5, POSE_H * 0.5, POSE_W.toDouble()) }
            },
        )
        private const val PADDING = 1.25f
        private val MEAN = doubleArrayOf(0.485, 0.456, 0.406)
        private val STD = doubleArrayOf(0.229, 0.224, 0.225)

        /**
         * The rtmlib YOLOX postprocess of an ONNX file with no NMS, for the person class: row i of [raw] (strides 8, 16
         * and 32 on the [size] input, each grid row by row) is (dx, dy, log w, log h, objectness, 80 class scores); the
         * box center = (d + grid) x stride, the size = exp(log size) x stride; the score = objectness x the score of class
         * 0 (person). The boxes with a score above [DET_SCORE] are divided by [ratio] and go through [nms] with
         * [NMS_IOU]. Each box: x1, y1, x2, y2, score.
         */
        internal fun decodeYolox(raw: Array<FloatArray>, ratio: Double, size: Int = DET_SIZE): List<FloatArray> {
            val cols = raw.firstOrNull()?.size ?: 0
            val flat = FloatBuffer.allocate(raw.size * cols)
            for (r in raw) flat.put(r)
            return decodeYolox(flat.rewind() as FloatBuffer, cols, ratio, size)
        }

        /** [decodeYolox] on the output as one buffer: row i is the [cols] floats from i x [cols]. */
        internal fun decodeYolox(raw: FloatBuffer, cols: Int, ratio: Double, size: Int = DET_SIZE): List<FloatArray> {
            val boxes = ArrayList<FloatArray>()
            var row = 0
            for (stride in intArrayOf(8, 16, 32)) {
                val n = size / stride
                for (gy in 0 until n) for (gx in 0 until n) {
                    val o = row++ * cols
                    val score = raw.get(o + 4) * raw.get(o + 5)
                    if (score.toDouble() <= DET_SCORE) continue
                    val cx = (raw.get(o) + gx).toDouble() * stride
                    val cy = (raw.get(o + 1) + gy).toDouble() * stride
                    val bw = exp(raw.get(o + 2).toDouble()) * stride
                    val bh = exp(raw.get(o + 3).toDouble()) * stride
                    boxes.add(floatArrayOf(((cx - bw / 2) / ratio).toFloat(), ((cy - bh / 2) / ratio).toFloat(),
                        ((cx + bw / 2) / ratio).toFloat(), ((cy + bh / 2) / ratio).toFloat(), score))
                }
            }
            return nms(boxes, NMS_IOU)
        }

        /**
         * rtmlib nms: the boxes (x1, y1, x2, y2, score) by score, highest first; a box goes when its overlap with a kept
         * box (intersection over union, the sizes + 1 pixel as rtmlib) is above [iou].
         */
        internal fun nms(boxes: List<FloatArray>, iou: Double): List<FloatArray> {
            val order = boxes.sortedByDescending { it[4] }
            val gone = BooleanArray(order.size)
            val keep = ArrayList<FloatArray>()
            for (i in order.indices) {
                if (gone[i]) continue
                val a = order[i]
                keep.add(a)
                val areaA = (a[2] - a[0] + 1) * (a[3] - a[1] + 1)
                for (j in i + 1 until order.size) {
                    if (gone[j]) continue
                    val b = order[j]
                    val iw = maxOf(0f, minOf(a[2], b[2]) - maxOf(a[0], b[0]) + 1)
                    val ih = maxOf(0f, minOf(a[3], b[3]) - maxOf(a[1], b[1]) + 1)
                    val inter = iw * ih
                    if (inter / (areaA + (b[2] - b[0] + 1) * (b[3] - b[1] + 1) - inter) > iou) gone[j] = true
                }
            }
            return keep
        }

        /**
         * The MMPose 0.x heatmap decode with no flip, for a crop of [sw] x [sh] pixels around ([cx], [cy]): for each
         * keypoint the first maximum of its heatmap, a shift of 0.25 heatmap pixel to the higher neighbour in x and in y
         * (not at the edge), then the heatmap pixel back to the picture. The score = the heatmap maximum. Out: 17 x
         * (x, y, score).
         */
        internal fun heatmapKeypoints(hm: Array<Array<FloatArray>>, cx: Double, cy: Double, sw: Double, sh: Double): FloatArray {
            val kp = FloatArray(hm.size * 3)
            for (k in hm.indices) {
                val m = hm[k]
                val hh = m.size
                val ww = m[0].size
                var bx = 0
                var by = 0
                for (y in 0 until hh) for (x in 0 until ww) if (m[y][x] > m[by][bx]) { bx = x; by = y }
                var px = bx.toDouble()
                var py = by.toDouble()
                if (bx in 1 until ww - 1) px += 0.25 * sign((m[by][bx + 1] - m[by][bx - 1]).toDouble())
                if (by in 1 until hh - 1) py += 0.25 * sign((m[by + 1][bx] - m[by - 1][bx]).toDouble())
                kp[3 * k] = (px * sw / ww + cx - sw / 2).toFloat()
                kp[3 * k + 1] = (py * sh / hh + cy - sh / 2).toFloat()
                kp[3 * k + 2] = m[by][bx]
            }
            return kp
        }

        /** pose_extract.tiles: the full frame, then 2 overlapping tiles of the upper part (y from 5 % to 65 %). */
        private fun direct(floats: Int): FloatBuffer =
            ByteBuffer.allocateDirect(4 * floats).order(ByteOrder.nativeOrder()).asFloatBuffer()

        internal fun tiles(w: Int, h: Int): List<IntArray> {
            val y0 = (0.05 * h).toInt()
            val y1 = (0.65 * h).toInt()
            val tw = (0.55 * w).toInt()
            return listOf(intArrayOf(0, 0, w, h)) + listOf(0, w - tw).map { x -> intArrayOf(x, y0, x + tw, y1) }
        }

        /**
         * pose_extract.merge: the boxes by area, largest first; a box goes when the intersection with a kept box covers
         * 60 % of it.
         */
        internal fun merge(boxes: List<FloatArray>): List<FloatArray> {
            val keep = ArrayList<FloatArray>()
            for (x in boxes.sortedByDescending { (it[2] - it[0]) * (it[3] - it[1]) }) {
                val dup = keep.any { k ->
                    val iw = minOf(x[2], k[2]) - maxOf(x[0], k[0])
                    val ih = minOf(x[3], k[3]) - maxOf(x[1], k[1])
                    iw > 0 && ih > 0 && iw * ih >= 0.6f * (x[2] - x[0]) * (x[3] - x[1])
                }
                if (!dup) keep.add(x)
            }
            return keep
        }

        /** The pixels x0..x1, y0..y1 (end exclusive) of a BGR picture of width [w]. */
        internal fun crop(bgr: ByteArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int): ByteArray {
            val cw = x1 - x0
            val out = ByteArray(cw * (y1 - y0) * 3)
            for (y in y0 until y1) System.arraycopy(bgr, (y * w + x0) * 3, out, (y - y0) * cw * 3, cw * 3)
            return out
        }

        /** cv2.resize INTER_LINEAR (half-pixel centers, edge clamp, no antialiasing) of 3-channel bytes. */
        internal fun resizeBilinear(src: ByteArray, w: Int, h: Int, dw: Int, dh: Int): ByteArray {
            val out = ByteArray(dw * dh * 3)
            val sx = w.toDouble() / dw
            val sy = h.toDouble() / dh
            val x0 = IntArray(dw)
            val ax = DoubleArray(dw)
            for (x in 0 until dw) {
                var f = (x + 0.5) * sx - 0.5
                if (f < 0) f = 0.0
                var i = floor(f).toInt()
                var a = f - i
                if (i >= w - 1) { i = w - 1; a = 0.0 }
                x0[x] = i; ax[x] = a
            }
            for (y in 0 until dh) {
                var f = (y + 0.5) * sy - 0.5
                if (f < 0) f = 0.0
                var j = floor(f).toInt()
                var b = f - j
                if (j >= h - 1) { j = h - 1; b = 0.0 }
                val j1 = minOf(j + 1, h - 1)
                for (x in 0 until dw) {
                    val i = x0[x]
                    val i1 = minOf(i + 1, w - 1)
                    val a = ax[x]
                    for (c in 0 until 3) {
                        fun p(xx: Int, yy: Int) = (src[(yy * w + xx) * 3 + c].toInt() and 0xFF).toDouble()
                        val v = (1 - b) * ((1 - a) * p(i, j) + a * p(i1, j)) + b * ((1 - a) * p(i, j1) + a * p(i1, j1))
                        out[(y * dw + x) * 3 + c] = v.roundToInt().coerceIn(0, 255).toByte()
                    }
                }
            }
            return out
        }
    }
}
