package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * The first right singular vector of an M x 2 matrix as numpy.linalg.svd gives it (LAPACK dgesdd), with its sign:
 * the Householder QR of the 2 columns (dlarfg), then the 2 x 2 SVD of R (dlasv2) and the sign rule of dbdsqr. Tested
 * against numpy on 50000 random matrices (ws/s5/a_court/svdsign.py).
 */
internal object Lapack {

    private const val EPS = 1.1102230246251565e-16

    /** Fortran SIGN(a, b). */
    private fun fsign(a: Double, b: Double): Double = if (b > 0 || (b == 0.0 && 1.0 / b > 0)) abs(a) else -abs(a)

    fun firstRightVector(col0: DoubleArray, col1: DoubleArray): DoubleArray {
        var a1 = col1
        val (beta, v, tau) = larfg(col0)
        if (v != null) {
            var w = 0.0
            for (i in v.indices) w += v[i] * a1[i]
            a1 = DoubleArray(a1.size) { a1[it] - tau * w * v[it] }
        }
        val r00 = beta
        val r01 = a1[0]
        val r11 = larfg(a1.copyOfRange(1, a1.size)).first
        val s = dlasv2(r00, r01, r11)
        val row = doubleArrayOf(s[3], s[2])
        return if (s[1] < 0) doubleArrayOf(-row[0], -row[1]) else row
    }

    /** dlarfg: (beta, v, tau); v = null when there is no reflection. */
    private fun larfg(x: DoubleArray): Triple<Double, DoubleArray?, Double> {
        if (x.isEmpty()) return Triple(0.0, null, 0.0)
        val alpha = x[0]
        var ss = 0.0
        for (i in 1 until x.size) ss += x[i] * x[i]
        val xnorm = sqrt(ss)
        if (xnorm == 0.0) return Triple(alpha, null, 0.0)
        val beta = -fsign(hypot(alpha, xnorm), alpha)
        val tau = (beta - alpha) / beta
        val v = DoubleArray(x.size) { if (it == 0) 1.0 else x[it] / (alpha - beta) }
        return Triple(beta, v, tau)
    }

    /** dlasv2(F, G, H): (ssmin, ssmax, snr, csr, snl, csl). */
    private fun dlasv2(f: Double, g: Double, h: Double): DoubleArray {
        var ft = f; var fa = abs(f); var ht = h; var ha = abs(h)
        var pmax = 1
        val swap = ha > fa
        if (swap) {
            pmax = 3
            var t = ft; ft = ht; ht = t
            t = fa; fa = ha; ha = t
        }
        val gt = g; val ga = abs(g)
        var ssmin: Double; var ssmax: Double
        var clt = 0.0; var crt = 0.0; var slt = 0.0; var srt = 0.0
        if (ga == 0.0) {
            ssmin = ha; ssmax = fa; clt = 1.0; crt = 1.0; slt = 0.0; srt = 0.0
        } else {
            var gasmal = true
            ssmin = 0.0; ssmax = 0.0
            if (ga > fa) {
                pmax = 2
                if (fa / ga < EPS) {
                    gasmal = false
                    ssmax = ga
                    ssmin = if (ha > 1) fa / (ga / ha) else (fa / ga) * ha
                    clt = 1.0; slt = ht / gt; srt = 1.0; crt = ft / gt
                }
            }
            if (gasmal) {
                val d = fa - ha
                var l = if (d == fa) 1.0 else d / fa
                val m = gt / ft
                var t = 2 - l
                val mm = m * m
                val tt = t * t
                val s = sqrt(tt + mm)
                val r = if (l == 0.0) abs(m) else sqrt(l * l + mm)
                val a = 0.5 * (s + r)
                ssmin = ha / a
                ssmax = fa * a
                t = if (mm == 0.0) {
                    if (l == 0.0) fsign(2.0, ft) * fsign(1.0, gt) else gt / fsign(d, ft) + m / t
                } else (m / (s + t) + m / (r + l)) * (1 + a)
                l = sqrt(t * t + 4)
                crt = 2 / l
                srt = t / l
                clt = (crt + srt * m) / a
                slt = (ht / ft) * srt / a
            }
        }
        val csl: Double; val snl: Double; val csr: Double; val snr: Double
        if (swap) { csl = srt; snl = crt; csr = slt; snr = clt } else { csl = clt; snl = slt; csr = crt; snr = srt }
        val tsign = when (pmax) {
            1 -> fsign(1.0, csr) * fsign(1.0, csl) * fsign(1.0, f)
            2 -> fsign(1.0, snr) * fsign(1.0, csl) * fsign(1.0, g)
            else -> fsign(1.0, snr) * fsign(1.0, snl) * fsign(1.0, h)
        }
        ssmax = fsign(ssmax, tsign)
        ssmin = fsign(ssmin, tsign * fsign(1.0, f) * fsign(1.0, h))
        return doubleArrayOf(ssmin, ssmax, snr, csr, snl, csl)
    }
}
