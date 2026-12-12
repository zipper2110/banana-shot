package org.litvin.autodetect.rough

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * A port of the Pillow resize for 8-bit RGB pictures (A191), so that the app makes the same 448 x 252 pictures as
 * the lab (feat_dino.py: a 1920 px picture at half size, then `resize((448, 252), Image.BILINEAR)`):
 * - [reduce2]: `Image.reduce(2)` (Reduce.c, ImagingReduce2x2: the mean of 2 x 2 pixels, rounded).
 * - [bilinear]: `Image.resize(size, Image.BILINEAR)` (Resample.c: a triangle filter with the support scaled for a
 *   smaller picture, coefficients in fixed point with 22 bits, a horizontal pass, then a vertical pass).
 * The pictures are RGB bytes, rows from the top, 3 bytes for each pixel.
 */
object PilResize {
    private const val PRECISION_BITS = 32 - 8 - 2

    /** `Image.reduce(2)`: the output has ceil(w / 2) x ceil(h / 2) pixels; edge cells use the pixels that exist. */
    fun reduce2(src: ByteArray, w: Int, h: Int): ByteArray {
        val ow = (w + 1) / 2
        val oh = (h + 1) / 2
        val out = ByteArray(ow * oh * 3)
        for (y in 0 until oh) {
            val y0 = 2 * y
            val y1 = min(2 * y + 1, h - 1)
            val ny = if (2 * y + 1 < h) 2 else 1
            for (x in 0 until ow) {
                val x0 = 2 * x
                val x1 = min(2 * x + 1, w - 1)
                val nx = if (2 * x + 1 < w) 2 else 1
                val n = nx * ny
                for (c in 0 until 3) {
                    var s = (src[(y0 * w + x0) * 3 + c].toInt() and 0xFF)
                    if (nx == 2) s += src[(y0 * w + x1) * 3 + c].toInt() and 0xFF
                    if (ny == 2) {
                        s += src[(y1 * w + x0) * 3 + c].toInt() and 0xFF
                        if (nx == 2) s += src[(y1 * w + x1) * 3 + c].toInt() and 0xFF
                    }
                    out[(y * ow + x) * 3 + c] = ((s + n / 2) / n).toByte()
                }
            }
        }
        return out
    }

    /** `Image.resize((ow, oh), Image.BILINEAR)` of an RGB picture of w x h pixels. */
    fun bilinear(src: ByteArray, w: Int, h: Int, ow: Int, oh: Int): ByteArray {
        val hz = coeffs(w, ow)
        val vt = coeffs(h, oh)
        // The horizontal pass makes only the rows that the vertical pass reads (Resample.c: ybox_first, ybox_last).
        val first = vt.bounds[0]
        val last = vt.bounds[2 * (oh - 1)] + vt.bounds[2 * (oh - 1) + 1]
        val rows = last - first
        val tmp = ByteArray(ow * rows * 3)
        for (y in 0 until rows) {
            val inRow = (y + first) * w * 3
            for (x in 0 until ow) {
                val xmin = hz.bounds[2 * x]
                val xn = hz.bounds[2 * x + 1]
                val k = x * hz.size
                for (c in 0 until 3) {
                    var ss = 1 shl (PRECISION_BITS - 1)
                    for (i in 0 until xn) ss += (src[inRow + (xmin + i) * 3 + c].toInt() and 0xFF) * hz.k[k + i]
                    tmp[(y * ow + x) * 3 + c] = clip8(ss)
                }
            }
        }
        val out = ByteArray(ow * oh * 3)
        for (y in 0 until oh) {
            val ymin = vt.bounds[2 * y] - first
            val yn = vt.bounds[2 * y + 1]
            val k = y * vt.size
            for (x in 0 until ow) for (c in 0 until 3) {
                var ss = 1 shl (PRECISION_BITS - 1)
                for (i in 0 until yn) ss += (tmp[((ymin + i) * ow + x) * 3 + c].toInt() and 0xFF) * vt.k[k + i]
                out[(y * ow + x) * 3 + c] = clip8(ss)
            }
        }
        return out
    }

    private class Coeffs(val size: Int, val bounds: IntArray, val k: IntArray)

    /** Resample.c precompute_coeffs with the bilinear filter (support 1), then normalize_coeffs_8bpc. */
    private fun coeffs(inSize: Int, outSize: Int): Coeffs {
        val scale = inSize.toDouble() / outSize
        val filterScale = max(scale, 1.0)
        val support = 1.0 * filterScale
        val ksize = ceil(support).toInt() * 2 + 1
        val bounds = IntArray(outSize * 2)
        val k = IntArray(outSize * ksize)
        val ss = 1.0 / filterScale
        val kk = DoubleArray(ksize)
        for (xx in 0 until outSize) {
            val center = (xx + 0.5) * scale
            var ww = 0.0
            val xmin = max((center - support + 0.5).toInt(), 0)
            val xmax = min((center + support + 0.5).toInt(), inSize) - xmin
            for (x in 0 until xmax) {
                var t = (x + xmin - center + 0.5) * ss
                if (t < 0) t = -t
                val w = if (t < 1.0) 1.0 - t else 0.0
                kk[x] = w
                ww += w
            }
            for (x in 0 until xmax) if (ww != 0.0) kk[x] /= ww
            for (x in xmax until ksize) kk[x] = 0.0
            for (x in 0 until ksize) {
                val v = kk[x] * (1 shl PRECISION_BITS)
                k[xx * ksize + x] = if (kk[x] < 0) (-0.5 + v).toInt() else (0.5 + v).toInt()
            }
            bounds[2 * xx] = xmin
            bounds[2 * xx + 1] = xmax
        }
        return Coeffs(ksize, bounds, k)
    }

    private fun clip8(v: Int): Byte {
        val s = v shr PRECISION_BITS
        return (if (s < 0) 0 else if (s > 255) 255 else s).toByte()
    }
}
