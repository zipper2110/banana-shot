package org.litvin.autodetect.rough

import kotlin.math.abs

/**
 * The 2 minimizers of the lab court fit (court_auto.refine): scipy.optimize.minimize with "Powell" and with
 * "Nelder-Mead" (scipy 1.18, no bounds), step by step as the scipy code, so that the same cost gives the same steps.
 */
object CourtMinimize {

    class Result(val x: DoubleArray, val value: Double)

    /** scipy _minimize_powell: the start directions are the unit vectors; the line search is Brent (tol = 100 xtol). */
    fun powell(f: (DoubleArray) -> Double, x0: DoubleArray, xtol: Double, ftol: Double, maxiter: Int): Result {
        val n = x0.size
        val direc = Array(n) { i -> DoubleArray(n).also { it[i] = 1.0 } }
        var x = x0.copyOf()
        var fval = f(x)
        var x1 = x.copyOf()
        var iter = 0
        while (true) {
            val fx = fval
            var bigind = 0
            var delta = 0.0
            for (i in 0 until n) {
                val fx2 = fval
                val r = lineSearch(f, x, direc[i], xtol * 100, fval)
                fval = r.first; x = r.second
                if (fx2 - fval > delta) {
                    delta = fx2 - fval
                    bigind = i
                }
            }
            iter++
            val bnd = ftol * (abs(fx) + abs(fval)) + 1e-20
            if (2.0 * (fx - fval) <= bnd) break
            if (iter >= maxiter) break
            if (fx.isNaN() && fval.isNaN()) break
            val direc1 = DoubleArray(n) { x[it] - x1[it] }
            x1 = x.copyOf()
            val x2 = DoubleArray(n) { x[it] + direc1[it] }
            val fx2 = f(x2)
            if (fx > fx2) {
                var t = 2.0 * (fx + fx2 - 2.0 * fval)
                var temp = fx - fval - delta
                t *= temp * temp
                temp = fx - fx2
                t -= delta * temp * temp
                if (t < 0.0) {
                    val r = lineSearch(f, x, direc1, xtol * 100, fval)
                    fval = r.first; x = r.second
                    val d = r.third
                    if (d.any { it != 0.0 }) {
                        direc[bigind] = direc[n - 1]
                        direc[n - 1] = d
                    }
                }
            }
        }
        return Result(x, fval)
    }

    /** scipy _linesearch_powell with no bounds: (f, p + alpha xi, alpha xi). */
    private fun lineSearch(f: (DoubleArray) -> Double, p: DoubleArray, xi: DoubleArray, tol: Double, fval: Double): Triple<Double, DoubleArray, DoubleArray> {
        if (xi.all { it == 0.0 }) return Triple(fval, p, xi)
        val g = { a: Double -> f(DoubleArray(p.size) { p[it] + a * xi[it] }) }
        val (alpha, fret) = brent(g, tol)
        val step = DoubleArray(xi.size) { alpha * xi[it] }
        return Triple(fret, DoubleArray(p.size) { p[it] + step[it] }, step)
    }

    private class BracketError(val xs: DoubleArray, val fs: DoubleArray) : RuntimeException()

    /** scipy _minimize_scalar_brent with the bracket of scipy bracket(xa = 0, xb = 1); _recover_from_bracket_error. */
    internal fun brent(f: (Double) -> Double, tol: Double, maxiter: Int = 500): Pair<Double, Double> {
        val br = try {
            bracket(f)
        } catch (e: BracketError) {
            if (e.xs.any { it.isNaN() } || e.fs.any { it.isNaN() }) return Pair(Double.NaN, Double.NaN)
            var im = 0
            for (i in 1 until 3) if (e.fs[i] < e.fs[im]) im = i
            return Pair(e.xs[im], e.fs[im])
        }
        val (xa, xb, xc) = Triple(br[0], br[1], br[2])
        val fb = br[4]
        val mintol = 1.0e-11
        val cg = 0.3819660
        var x = xb; var w = xb; var v = xb
        var fw = fb; var fv = fb; var fx = fb
        var a: Double; var b: Double
        if (xa < xc) { a = xa; b = xc } else { a = xc; b = xa }
        var deltax = 0.0
        var rat = 0.0
        var iter = 0
        while (iter < maxiter) {
            val tol1 = tol * abs(x) + mintol
            val tol2 = 2.0 * tol1
            val xmid = 0.5 * (a + b)
            if (abs(x - xmid) < (tol2 - 0.5 * (b - a))) break
            if (abs(deltax) <= tol1) {
                deltax = if (x >= xmid) a - x else b - x
                rat = cg * deltax
            } else {
                val tmp1 = (x - w) * (fx - fv)
                var tmp2 = (x - v) * (fx - fw)
                var p = (x - v) * tmp2 - (x - w) * tmp1
                tmp2 = 2.0 * (tmp2 - tmp1)
                if (tmp2 > 0.0) p = -p
                tmp2 = abs(tmp2)
                val dxTemp = deltax
                deltax = rat
                if (p > tmp2 * (a - x) && p < tmp2 * (b - x) && abs(p) < abs(0.5 * tmp2 * dxTemp)) {
                    rat = p * 1.0 / tmp2
                    val u = x + rat
                    if ((u - a) < tol2 || (b - u) < tol2) rat = if (xmid - x >= 0) tol1 else -tol1
                } else {
                    deltax = if (x >= xmid) a - x else b - x
                    rat = cg * deltax
                }
            }
            val u = if (abs(rat) < tol1) (if (rat >= 0) x + tol1 else x - tol1) else x + rat
            val fu = f(u)
            if (fu > fx) {
                if (u < x) a = u else b = u
                if (fu <= fw || w == x) {
                    v = w; w = u; fv = fw; fw = fu
                } else if (fu <= fv || v == x || v == w) {
                    v = u; fv = fu
                }
            } else {
                if (u >= x) a = x else b = x
                v = w; w = x; x = u
                fv = fw; fw = fx; fx = fu
            }
            iter++
        }
        return Pair(x, fx)
    }

    /** scipy bracket(func, xa = 0, xb = 1): (xa, xb, xc, fa, fb, fc). */
    private fun bracket(f: (Double) -> Double, growLimit: Double = 110.0, maxiter: Int = 1000): DoubleArray {
        val gold = 1.618034
        val verySmall = 1e-21
        var xa = 0.0; var xb = 1.0
        var fa = f(xa); var fb = f(xb)
        if (fa < fb) {
            val t = xa; xa = xb; xb = t
            val u = fa; fa = fb; fb = u
        }
        var xc = xb + gold * (xb - xa)
        var fc = f(xc)
        var iter = 0
        while (fc < fb) {
            val tmp1 = (xb - xa) * (fb - fc)
            val tmp2 = (xb - xc) * (fb - fa)
            val v = tmp2 - tmp1
            val denom = if (abs(v) < verySmall) 2.0 * verySmall else 2.0 * v
            var w = xb - ((xb - xc) * tmp2 - (xb - xa) * tmp1) / denom
            val wlim = xb + growLimit * (xc - xb)
            if (iter > maxiter) throw IllegalStateException("no valid bracket")
            iter++
            var fw: Double
            if ((w - xc) * (xb - w) > 0.0) {
                fw = f(w)
                if (fw < fc) {
                    xa = xb; xb = w; fa = fb; fb = fw
                    break
                } else if (fw > fb) {
                    xc = w; fc = fw
                    break
                }
                w = xc + gold * (xc - xb)
                fw = f(w)
            } else if ((w - wlim) * (wlim - xc) >= 0.0) {
                w = wlim
                fw = f(w)
            } else if ((w - wlim) * (xc - w) > 0.0) {
                fw = f(w)
                if (fw < fc) {
                    xb = xc; xc = w
                    w = xc + gold * (xc - xb)
                    fb = fc; fc = fw
                    fw = f(w)
                }
            } else {
                w = xc + gold * (xc - xb)
                fw = f(w)
            }
            xa = xb; xb = xc; xc = w
            fa = fb; fb = fc; fc = fw
        }
        val cond1 = (fb < fc && fb <= fa) || (fb < fa && fb <= fc)
        val cond2 = (xa < xb && xb < xc) || (xc < xb && xb < xa)
        val cond3 = xa.isFinite() && xb.isFinite() && xc.isFinite()
        if (!(cond1 && cond2 && cond3)) throw BracketError(doubleArrayOf(xa, xb, xc), doubleArrayOf(fa, fb, fc))
        return doubleArrayOf(xa, xb, xc, fa, fb, fc)
    }

    /** scipy _minimize_neldermead (not adaptive, no bounds). The sort of the simplex is stable, as numpy argsort for 9 values. */
    fun nelderMead(f: (DoubleArray) -> Double, x0: DoubleArray, xatol: Double, fatol: Double, maxiter: Int): Result {
        val n = x0.size
        val rho = 1.0; val chi = 2.0; val psi = 0.5; val sigma = 0.5
        var sim = Array(n + 1) { x0.copyOf() }
        for (k in 0 until n) sim[k + 1][k] = if (x0[k] != 0.0) (1 + 0.05) * x0[k] else 0.00025
        var fsim = DoubleArray(n + 1) { f(sim[it]) }
        fun sort() {
            val ind = (0..n).sortedBy { fsim[it] }
            sim = Array(n + 1) { sim[ind[it]] }
            fsim = DoubleArray(n + 1) { fsim[ind[it]] }
        }
        sort()
        var iterations = 1
        while (iterations < maxiter) {
            var mx = 0.0
            for (j in 1..n) for (k in 0 until n) mx = maxOf(mx, abs(sim[j][k] - sim[0][k]))
            var mf = 0.0
            for (j in 1..n) mf = maxOf(mf, abs(fsim[0] - fsim[j]))
            if (mx <= xatol && mf <= fatol) break
            val xbar = DoubleArray(n) { k -> var s = 0.0; for (j in 0 until n) s += sim[j][k]; s / n }
            val last = sim[n]
            val xr = DoubleArray(n) { (1 + rho) * xbar[it] - rho * last[it] }
            val fxr = f(xr)
            var doshrink = false
            if (fxr < fsim[0]) {
                val xe = DoubleArray(n) { (1 + rho * chi) * xbar[it] - rho * chi * last[it] }
                val fxe = f(xe)
                if (fxe < fxr) { sim[n] = xe; fsim[n] = fxe } else { sim[n] = xr; fsim[n] = fxr }
            } else {
                if (fxr < fsim[n - 1]) {
                    sim[n] = xr; fsim[n] = fxr
                } else {
                    if (fxr < fsim[n]) {
                        val xc = DoubleArray(n) { (1 + psi * rho) * xbar[it] - psi * rho * last[it] }
                        val fxc = f(xc)
                        if (fxc <= fxr) { sim[n] = xc; fsim[n] = fxc } else doshrink = true
                    } else {
                        val xcc = DoubleArray(n) { (1 - psi) * xbar[it] + psi * last[it] }
                        val fxcc = f(xcc)
                        if (fxcc < fsim[n]) { sim[n] = xcc; fsim[n] = fxcc } else doshrink = true
                    }
                    if (doshrink) {
                        for (j in 1..n) {
                            sim[j] = DoubleArray(n) { sim[0][it] + sigma * (sim[j][it] - sim[0][it]) }
                            fsim[j] = f(sim[j])
                        }
                    }
                }
            }
            iterations++
            sort()
        }
        return Result(sim[0], fsim.min())
    }
}
