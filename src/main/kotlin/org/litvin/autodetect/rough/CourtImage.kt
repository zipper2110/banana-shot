package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The OpenCV parts of the lab court detection (court_auto.py, court_track.py), with no OpenCV: the same operations
 * on a 8-bit picture. An image is a row-major array of [w] x [h] values.
 */
object CourtImage {

    /** The smallest of the 3 colour channels (numpy img.min(2)). [bgr]: 3 bytes for each pixel. */
    fun minChannel(bgr: ByteArray, w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        min(bgr[3 * i].toInt() and 255, min(bgr[3 * i + 1].toInt() and 255, bgr[3 * i + 2].toInt() and 255))
    }

    /** cv2.cvtColor(BGR2GRAY) for 8 bits: the fixed-point weights of OpenCV. */
    fun gray(bgr: ByteArray, w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        ((bgr[3 * i].toInt() and 255) * 1868 + (bgr[3 * i + 1].toInt() and 255) * 9617 + (bgr[3 * i + 2].toInt() and 255) * 4899 + (1 shl 13)) shr 14
    }

    /**
     * cv2.morphologyEx(MORPH_TOPHAT) with a k x k rectangle: the image minus its opening (erode, then dilate). The
     * pixels outside the image do not count (the default border value of OpenCV morphology).
     */
    fun tophat(src: IntArray, w: Int, h: Int, k: Int = 17): IntArray {
        val er = filter2(src, w, h, k, true)
        val op = filter2(er, w, h, k, false)
        return IntArray(w * h) { src[it] - op[it] }
    }

    /** The min (or max) over a k x k window, rows then columns; pixels outside the image do not count. */
    private fun filter2(src: IntArray, w: Int, h: Int, k: Int, isMin: Boolean): IntArray {
        val r = k / 2
        val tmp = IntArray(w * h)
        for (y in 0 until h) {
            val o = y * w
            for (x in 0 until w) {
                var v = src[o + x]
                for (d in max(0, x - r)..min(w - 1, x + r)) v = if (isMin) min(v, src[o + d]) else max(v, src[o + d])
                tmp[o + x] = v
            }
        }
        val out = IntArray(w * h)
        for (x in 0 until w) for (y in 0 until h) {
            var v = tmp[y * w + x]
            for (d in max(0, y - r)..min(h - 1, y + r)) v = if (isMin) min(v, tmp[d * w + x]) else max(v, tmp[d * w + x])
            out[y * w + x] = v
        }
        return out
    }

    /** OpenCV BORDER_REFLECT_101 index. */
    private fun reflect(i: Int, n: Int): Int = when {
        n == 1 -> 0
        i < 0 -> min(-i, n - 1)
        i >= n -> max(0, 2 * n - 2 - i)
        else -> i
    }

    /**
     * court_auto.line_mask: top-hat of the smallest colour channel over [thr], and a coherent gradient direction
     * (structure tensor of the Sobel gradients over 25 x 25 px: coherence over 0.5).
     */
    fun lineMask(bgr: ByteArray, w: Int, h: Int, thr: Double = 16.0, th: IntArray = tophat(minChannel(bgr, w, h), w, h)): BooleanArray {
        val gx = FloatArray(w * h)
        val gy = FloatArray(w * h)
        for (y in 0 until h) {
            val ym = reflect(y - 1, h) * w; val y0 = y * w; val yp = reflect(y + 1, h) * w
            for (x in 0 until w) {
                val xm = reflect(x - 1, w); val xp = reflect(x + 1, w)
                gx[y0 + x] = ((th[ym + xp] - th[ym + xm]) + 2 * (th[y0 + xp] - th[y0 + xm]) + (th[yp + xp] - th[yp + xm])).toFloat()
                gy[y0 + x] = ((th[yp + xm] - th[ym + xm]) + 2 * (th[yp + x] - th[ym + x]) + (th[yp + xp] - th[ym + xp])).toFloat()
            }
        }
        val jxx = box(FloatArray(w * h) { gx[it] * gx[it] }, w, h, 25)
        val jyy = box(FloatArray(w * h) { gy[it] * gy[it] }, w, h, 25)
        val jxy = box(FloatArray(w * h) { gx[it] * gy[it] }, w, h, 25)
        return BooleanArray(w * h) { i ->
            if (th[i] <= thr) false else {
                val a = jxx[i] - jyy[i]
                val coh = sqrt(a * a + 4 * jxy[i] * jxy[i]) / (jxx[i] + jyy[i] + 1e-6f)
                coh > 0.5f
            }
        }
    }

    /** cv2.boxFilter (normalized, k x k, BORDER_REFLECT_101), sums in double. */
    internal fun box(src: FloatArray, w: Int, h: Int, k: Int): FloatArray {
        val r = k / 2
        val tmp = DoubleArray(w * h)
        for (y in 0 until h) {
            val o = y * w
            var s = 0.0
            for (d in -r..r) s += src[o + reflect(d, w)]
            for (x in 0 until w) {
                tmp[o + x] = s
                s += src[o + reflect(x + r + 1, w)] - src[o + reflect(x - r, w)]
            }
        }
        val out = FloatArray(w * h)
        val scale = 1.0 / (k * k)
        for (x in 0 until w) {
            var s = 0.0
            for (d in -r..r) s += tmp[reflect(d, h) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = (s * scale).toFloat()
                s += tmp[reflect(y + r + 1, h) * w + x] - tmp[reflect(y - r, h) * w + x]
            }
        }
        return out
    }

    /** court_track.track_mask: gray top-hat over max(8, its 95.5th percentile). */
    fun trackMask(bgr: ByteArray, w: Int, h: Int): BooleanArray {
        val th = tophat(gray(bgr, w, h), w, h)
        val t = max(8.0, percentile(th, 95.5))
        return BooleanArray(w * h) { th[it] > t }
    }

    /** numpy.percentile (linear) of values 0..255. */
    fun percentile(v: IntArray, q: Double): Double {
        val hist = LongArray(256)
        for (x in v) hist[x]++
        val pos = q / 100.0 * (v.size - 1)
        val lo = kth(hist, pos.toLong())
        val hi = kth(hist, minOf(v.size - 1L, pos.toLong() + 1))
        return lo + (hi - lo) * (pos - pos.toLong())
    }

    private fun kth(hist: LongArray, k: Long): Int {
        var c = 0L
        for (i in 0 until 256) { c += hist[i]; if (c > k) return i }
        return 255
    }

    /**
     * cv2.distanceTransform(DIST_L2, 3) of the pixels that are not in [mask]: the distance (px) to the nearest pixel of
     * [mask], with the 3 x 3 chamfer of OpenCV (0.955, 1.3693) in its fixed-point form.
     */
    fun distance(mask: BooleanArray, w: Int, h: Int): FloatArray {
        val shift = 16
        val hv = Math.rint(0.955 * (1 shl shift)).toInt()
        val dg = Math.rint(1.3693 * (1 shl shift)).toInt()
        val init = Int.MAX_VALUE shr 2
        val bw = w + 2
        val t = IntArray(bw * (h + 2)) { init }
        for (y in 0 until h) {
            val o = (y + 1) * bw + 1
            for (x in 0 until w) {
                val i = o + x
                if (mask[y * w + x]) t[i] = 0 else {
                    var v = t[i - 1] + hv
                    v = min(v, t[i - bw - 1] + dg)
                    v = min(v, t[i - bw] + hv)
                    v = min(v, t[i - bw + 1] + dg)
                    t[i] = v
                }
            }
        }
        val out = FloatArray(w * h)
        val scale = 1.0f / (1 shl shift)
        for (y in h - 1 downTo 0) {
            val o = (y + 1) * bw + 1
            for (x in w - 1 downTo 0) {
                val i = o + x
                var v = t[i]
                if (v > hv) {
                    v = min(v, t[i + 1] + hv)
                    v = min(v, t[i + bw + 1] + dg)
                    v = min(v, t[i + bw] + hv)
                    v = min(v, t[i + bw - 1] + dg)
                    t[i] = v
                }
                out[y * w + x] = v * scale
            }
        }
        return out
    }

    /** cv2.remap INTER_LINEAR of one point (x, y in [0, w - 1) x [0, h - 1)). */
    fun bilinear(img: FloatArray, w: Int, x: Float, y: Float): Float {
        val x0 = x.toInt(); val y0 = y.toInt()
        val fx = x - x0; val fy = y - y0
        val i = y0 * w + x0
        return (img[i] * (1 - fx) + img[i + 1] * fx) * (1 - fy) + (img[i + w] * (1 - fx) + img[i + w + 1] * fx) * fy
    }

    /** cv::RNG (multiply with carry), as HoughLinesP uses it: the state starts at 2^64 - 1. */
    private class Rng(var state: Long = -1L) {
        fun next(): Int {
            state = (state and 0xffffffffL) * 4164903690L + (state ushr 32)
            return state.toInt()
        }

        fun uniform(a: Int, b: Int): Int = if (a == b) a else (Integer.remainderUnsigned(next(), b - a) + a)
    }

    /**
     * cv2.HoughLinesP(mask, rho = 1, theta = [theta], threshold, minLineLength, maxLineGap): the OpenCV algorithm with
     * its random order of points (the same seed), so the same mask gives the same segments [x1, y1, x2, y2].
     */
    fun houghP(mask: BooleanArray, width: Int, height: Int, theta: Float, threshold: Int, lineLength: Int, lineGap: Int): List<IntArray> {
        val irho = 1.0f
        val rng = Rng()
        var numangle = Math.floor(Math.PI / theta).toInt() + 1
        if (numangle > 1 && abs(Math.PI - (numangle - 1) * theta.toDouble()) < theta / 2.0) numangle--
        val numrho = Math.rint(((width + height) * 2 + 1) / 1.0).toInt()
        val accum = IntArray(numangle * numrho)
        val ttab = FloatArray(numangle * 2)
        for (n in 0 until numangle) {
            ttab[2 * n] = (cos(n.toDouble() * theta) * irho).toFloat()
            ttab[2 * n + 1] = (sin(n.toDouble() * theta) * irho).toFloat()
        }
        val m = ByteArray(width * height)
        var nz = IntArray(1024)
        var count = 0
        for (y in 0 until height) for (x in 0 until width) {
            if (mask[y * width + x]) {
                m[y * width + x] = 1
                if (count == nz.size) nz = nz.copyOf(count * 2)
                nz[count++] = y * width + x
            }
        }
        val lines = ArrayList<IntArray>()
        val shift = 16
        val half = (numrho - 1) / 2
        while (count > 0) {
            val idx = rng.uniform(0, count)
            var maxVal = threshold - 1
            var maxN = 0
            val p = nz[idx]
            val i = p / width
            val j = p % width
            nz[idx] = nz[count - 1]
            count--
            if (m[i * width + j].toInt() == 0) continue
            for (n in 0 until numangle) {
                val r = Math.rint((j.toFloat() * ttab[2 * n] + i.toFloat() * ttab[2 * n + 1]).toDouble()).toInt() + half
                val v = ++accum[n * numrho + r]
                if (maxVal < v) { maxVal = v; maxN = n }
            }
            if (maxVal < threshold) continue
            val a = -ttab[maxN * 2 + 1]
            val b = ttab[maxN * 2]
            var x0 = j; var y0 = i
            val xflag: Boolean
            val dx0: Int; val dy0: Int
            if (abs(a) > abs(b)) {
                xflag = true
                dx0 = if (a > 0) 1 else -1
                dy0 = Math.rint(b * (1 shl shift).toDouble() / abs(a).toDouble()).toInt()
                y0 = (y0 shl shift) + (1 shl (shift - 1))
            } else {
                xflag = false
                dy0 = if (b > 0) 1 else -1
                dx0 = Math.rint(a * (1 shl shift).toDouble() / abs(b).toDouble()).toInt()
                x0 = (x0 shl shift) + (1 shl (shift - 1))
            }
            val ex = IntArray(2); val ey = IntArray(2)
            for (k in 0 until 2) {
                var gap = 0
                var x = x0; var y = y0
                val dx = if (k > 0) -dx0 else dx0
                val dy = if (k > 0) -dy0 else dy0
                while (true) {
                    val j1: Int; val i1: Int
                    if (xflag) { j1 = x; i1 = y shr shift } else { j1 = x shr shift; i1 = y }
                    if (j1 < 0 || j1 >= width || i1 < 0 || i1 >= height) break
                    if (m[i1 * width + j1].toInt() != 0) {
                        gap = 0; ey[k] = i1; ex[k] = j1
                    } else if (++gap > lineGap) break
                    x += dx; y += dy
                }
            }
            val good = abs(ex[1] - ex[0]) >= lineLength || abs(ey[1] - ey[0]) >= lineLength
            for (k in 0 until 2) {
                var x = x0; var y = y0
                val dx = if (k > 0) -dx0 else dx0
                val dy = if (k > 0) -dy0 else dy0
                while (true) {
                    val j1: Int; val i1: Int
                    if (xflag) { j1 = x; i1 = y shr shift } else { j1 = x shr shift; i1 = y }
                    val mi = i1 * width + j1
                    if (m[mi].toInt() != 0) {
                        if (good) {
                            for (n in 0 until numangle) {
                                val r = Math.rint((j1.toFloat() * ttab[2 * n] + i1.toFloat() * ttab[2 * n + 1]).toDouble()).toInt() + half
                                accum[n * numrho + r]--
                            }
                        }
                        m[mi] = 0
                    }
                    if (i1 == ey[k] && j1 == ex[k]) break
                    x += dx; y += dy
                }
            }
            if (good) lines.add(intArrayOf(ex[0], ey[0], ex[1], ey[1]))
        }
        return lines
    }
}
