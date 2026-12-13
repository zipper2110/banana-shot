package org.litvin.autodetect.rough

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The people of one picture: the port of the lab pose step (tools/auto-analysis/pose_extract.py through rtmlib 0.0.16)
 * with ONNX Runtime on the CPU.
 * - Person boxes: the YOLOX-m detector (Human-Art, 640 x 640, the NMS is inside the ONNX file) on the full frame and on
 *   2 overlapping tiles of the upper part of the frame (the far players are small); a box with a score of 0.3 or less
 *   goes, a box cut by an inner tile edge goes, and duplicate boxes of the tiles merge ([merge]).
 * - Body poses: RTMPose-m (body7, 17 COCO keypoints, input 192 x 256, SimCC) for each box.
 * The picture is BGR bytes of the lab frame (1920 px wide). The pixel steps follow OpenCV (resize and warpAffine with
 * INTER_LINEAR) in floating point; OpenCV uses fixed point, so a pixel can differ by 1 level.
 */
class RoughPose(detector: File, pose: File, private val threads: Int = Runtime.getRuntime().availableProcessors()) : AutoCloseable {

    /** One person: the box in pixels, [score] = the mean keypoint score, [kp] = 17 x (x, y, score). */
    class Person(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val score: Float, val kp: FloatArray) {
        val height: Float get() = y2 - y1
        val cx: Float get() = (x1 + x2) / 2
    }

    private val env = OrtEnvironment.getEnvironment()
    private fun options() = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }
    private val det: OrtSession = env.createSession(detector.absolutePath, options())
    private val pos: OrtSession = env.createSession(pose.absolutePath, options())

    /** The people of a BGR picture of [w] x [h] pixels. */
    fun persons(bgr: ByteArray, w: Int, h: Int): List<Person> {
        val boxes = detect(bgr, w, h)
        return boxes.map { b -> pose(bgr, w, h, b) }
    }

    /** pose_extract.detect: the boxes (x1, y1, x2, y2) of the full frame and the tiles, merged. */
    internal fun detect(bgr: ByteArray, w: Int, h: Int): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        for ((x0, y0, x1, y1) in tiles(w, h)) {
            val tile = crop(bgr, w, x0, y0, x1, y1)
            for (b in yolox(tile, x1 - x0, y1 - y0)) {
                if ((x0 > 0 && b[0] < 3) || (x1 < w && b[2] > (x1 - x0) - 3)) continue
                out.add(floatArrayOf(b[0] + x0, b[1] + y0, b[2] + x0, b[3] + y0))
            }
        }
        return merge(out)
    }

    /** rtmlib YOLOX (human mode, NMS in the model): the boxes with a score above 0.3 in the pixels of [img]. */
    private fun yolox(img: ByteArray, w: Int, h: Int): List<FloatArray> {
        val ratio = minOf(DET_SIZE.toDouble() / h, DET_SIZE.toDouble() / w)
        val rw = (w * ratio).toInt()
        val rh = (h * ratio).toInt()
        val small = resizeBilinear(img, w, h, rw, rh)
        val plane = DET_SIZE * DET_SIZE
        val input = FloatArray(3 * plane) { 114f }
        for (y in 0 until rh) for (x in 0 until rw) {
            val s = (y * rw + x) * 3
            val d = y * DET_SIZE + x
            for (c in 0 until 3) input[c * plane + d] = (small[s + c].toInt() and 0xFF).toFloat()
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, DET_SIZE.toLong(), DET_SIZE.toLong())).use { t ->
            det.run(mapOf(det.inputNames.first() to t)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val dets = (out.get(0).value as Array<Array<FloatArray>>)[0]
                return dets.filter { it[4] > DET_SCORE }.map { d ->
                    floatArrayOf((d[0] / ratio).toFloat(), (d[1] / ratio).toFloat(), (d[2] / ratio).toFloat(), (d[3] / ratio).toFloat())
                }
            }
        }
    }

    /** rtmlib RTMPose for one box: the top-down affine crop (padding 1.25), the normalization, SimCC decoding. */
    private fun pose(bgr: ByteArray, w: Int, h: Int, b: FloatArray): Person {
        val cx = (b[0] + b[2]) * 0.5
        val cy = (b[1] + b[3]) * 0.5
        var sw = (b[2] - b[0]) * PADDING.toDouble()
        var sh = (b[3] - b[1]) * PADDING.toDouble()
        val aspect = POSE_W.toDouble() / POSE_H
        if (sw > sh * aspect) sh = sw / aspect else sw = sh * aspect
        val input = warp(bgr, w, h, cx, cy, sw)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, POSE_H.toLong(), POSE_W.toLong())).use { t ->
            pos.run(mapOf(pos.inputNames.first() to t)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val sx = (out.get(0).value as Array<Array<FloatArray>>)[0]
                @Suppress("UNCHECKED_CAST")
                val sy = (out.get(1).value as Array<Array<FloatArray>>)[0]
                val kp = FloatArray(KEYPOINTS * 3)
                var sum = 0.0
                for (k in 0 until KEYPOINTS) {
                    val ix = argmax(sx[k])
                    val iy = argmax(sy[k])
                    val v = 0.5f * (sx[k][ix] + sy[k][iy])
                    val lx = if (v <= 0f) -1.0 else ix.toDouble()
                    val ly = if (v <= 0f) -1.0 else iy.toDouble()
                    kp[3 * k] = (lx / SIMCC_SPLIT / POSE_W * sw + cx - sw / 2).toFloat()
                    kp[3 * k + 1] = (ly / SIMCC_SPLIT / POSE_H * sh + cy - sh / 2).toFloat()
                    kp[3 * k + 2] = v
                    sum += v
                }
                return Person(b[0], b[1], b[2], b[3], (sum / KEYPOINTS).toFloat(), kp)
            }
        }
    }

    /**
     * top_down_affine with rotation 0: the scale s = [POSE_W] / [sw] maps the center (cx, cy) to the center of the
     * input; warpAffine samples the picture at the inverse map of each integer output pixel (border 0); then
     * (value - mean) / std for each channel of the BGR picture (rtmlib uses the mean of the RGB order on BGR).
     */
    private fun warp(bgr: ByteArray, w: Int, h: Int, cx: Double, cy: Double, sw: Double): FloatArray {
        val s = POSE_W / sw
        val plane = POSE_W * POSE_H
        val out = FloatArray(3 * plane)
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
                    out[c * plane + y * POSE_W + x] = ((v.roundToInt().coerceIn(0, 255) - MEAN[c]) / STD[c]).toFloat()
                }
            }
        }
        return out
    }

    override fun close() {
        det.close()
        pos.close()
    }

    companion object {
        const val DETECTOR_FILE = "yolox_m_8xb8-300e_humanart-c2c7a14a.onnx"
        const val POSE_FILE = "rtmpose-m_simcc-body7_pt-body7_420e-256x192-e48f03d0_20230504.onnx"
        const val KEYPOINTS = 17
        private const val DET_SIZE = 640
        private const val DET_SCORE = 0.3f
        private const val POSE_W = 192
        private const val POSE_H = 256
        private const val PADDING = 1.25f
        private const val SIMCC_SPLIT = 2.0
        private val MEAN = doubleArrayOf(123.675, 116.28, 103.53)
        private val STD = doubleArrayOf(58.395, 57.12, 57.375)

        /** pose_extract.tiles: the full frame, then 2 overlapping tiles of the upper part (y from 5 % to 65 %). */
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

        private fun argmax(v: FloatArray): Int {
            var best = 0
            for (i in 1 until v.size) if (v[i] > v[best]) best = i
            return best
        }
    }
}
