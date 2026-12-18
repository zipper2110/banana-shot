package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The court in one picture with no user input and no OpenCV: a port of the lab court_auto.py (the white-line mask,
 * Hough lines in 2 groups, the line-pair hypotheses, the coarse score, the chamfer refinement, the polish and the ok
 * rule). A model H (3 x 3, row-major) maps picture px to court m: the origin at the net centre, x to the right, y > 0
 * on the far half. The picture is [w] x [h] px, BGR.
 */
class CourtDetect(val w: Int = 1920, val h: Int = 1080) {

    /** A line: a point, a unit direction, the support (px) and the 2 ends. */
    class Line(val c: DoubleArray, val d: DoubleArray, var len: Double, val ends: Array<DoubleArray>)

    class Result(val model: DoubleArray?, val cost: Double, val ok: Boolean, val margin: Double = CAP, val clutter: Double = 0.0,
                 val low: Boolean = false, val why: String? = null, val texThr: Double = 16.0)

    private class Prep(val mask: BooleanArray, val dt: FloatArray, val hor: List<Line>, val side: List<Line>, val horAll: List<Line>,
                       val hs: Array<DoubleArray>?, val okh: BooleanArray?, val his: Array<DoubleArray?>?) {
        var th: IntArray? = null
        var scoreOff: DoubleArray? = null
    }

    /** A debug log of the half-width drops (the lab checks); null in the app. */
    var log: ((String) -> Unit)? = null

    /** court_auto.detect: the threshold 16 and, for a textured picture, also tex_thr; the better result wins. */
    fun detect(bgr: ByteArray, nH: Int = 10, nS: Int = 14, nRefine: Int = 8, prior: DoubleArray? = null): Result {
        val r = detect1(bgr, nH, nS, nRefine, prior, 16.0)
        val t = texThr(bgr)
        if (t <= 16.0) return r
        val r2 = detect1(bgr, nH, nS, nRefine, prior, t)
        val key = compareBy<Result>({ it.model == null }, { !it.ok }, { it.cost })
        return if (key.compare(r2, r) < 0) Result(r2.model, r2.cost, r2.ok, r2.margin, r2.clutter, r2.low, r2.why, t) else r
    }

    /** court_auto.tex_thr. */
    fun texThr(bgr: ByteArray): Double {
        val th = CourtImage.tophat(CourtImage.minChannel(bgr, w, h), w, h)
        val hist = IntArray(256)
        for (v in th) hist[v]++
        val n = th.size
        fun kth(k: Int): Int { var c = 0; for (i in 0 until 256) { c += hist[i]; if (c > k) return i }; return 255 }
        val med = if (n % 2 == 1) kth(n / 2).toDouble() else (kth(n / 2 - 1) + kth(n / 2)) / 2.0
        val t = TEX_K * med
        return if (t >= TEX_MIN) t else 16.0
    }

    private fun detect1(bgr: ByteArray, nH: Int, nS: Int, nRefine: Int, prior: DoubleArray?, thr: Double): Result {
        val prep = prepare(bgr, nH, nS, thr)
        val r = detectPass(bgr, nRefine, prior, prep, lowRule = true)
        if (r.model != null && r.ok && hidden(r.model, SAMPLES, true).any { it }) return Result(r.model, r.cost, r.ok, r.margin, r.clutter, true)
        return detectPass(bgr, nRefine, prior, prep, lowRule = false)
    }

    private fun prepare(bgr: ByteArray, nH: Int, nS: Int, thr: Double): Prep {
        val mask = CourtImage.lineMask(bgr, w, h, thr)
        val dt = CourtImage.distance(mask, w, h)
        val (hor, side, horAll) = linesHs(findLines(mask), nH, nS)
        if (hor.size < 2 || side.size < 2) return Prep(mask, dt, hor, side, horAll, null, null, null)
        val (src, dst) = hypotheses(hor, side)
        val hs = Array(src.size) { DoubleArray(9) }
        val okh = BooleanArray(src.size)
        val his = arrayOfNulls<DoubleArray>(src.size)
        for (i in src.indices) {
            val m = homography4(src[i], dst[i])
            if (m != null) { hs[i] = m; okh[i] = true; his[i] = inv(m) }
        }
        return Prep(mask, dt, hor, side, horAll, hs, okh, his)
    }

    private fun detectPass(bgr: ByteArray, nRefine: Int, prior: DoubleArray?, prep: Prep, lowRule: Boolean): Result {
        if (prep.hs == null) return Result(null, CAP, false, why = "too few lines")
        val hs = prep.hs; val okh = prep.okh!!; val his = prep.his!!
        val score = if (!lowRule && prep.scoreOff != null) prep.scoreOff!! else {
            val co = COARSE
            val np = co.size / 2
            val s = DoubleArray(hs.size) { Double.POSITIVE_INFINITY }
            val off = if (lowRule) DoubleArray(hs.size) { Double.POSITIVE_INFINITY } else null
            val xs = DoubleArray(np); val ys = DoubleArray(np); val vis = BooleanArray(np); val d0 = FloatArray(np)
            for (k in hs.indices) {
                if (!okh[k]) continue
                val hi = his[k]!!
                var pos = 0; var neg = 0; var nv = 0
                for (p in 0 until np) {
                    val X = co[2 * p]; val Y = co[2 * p + 1]
                    val z = hi[6] * X + hi[7] * Y + hi[8]
                    if (z > 0) pos++ else if (z < 0) neg++
                    val x = (hi[0] * X + hi[1] * Y + hi[2]) / z
                    val y = (hi[3] * X + hi[4] * Y + hi[5]) / z
                    xs[p] = x; ys[p] = y
                    val v = x >= 0 && x < w - 1 && y >= 0 && y < h - 1 && x.isFinite()
                    vis[p] = v
                    if (v) nv++
                    val cy = if (y.isNaN()) 0.0 else y.coerceIn(0.0, h - 1.0)
                    val cx = if (x.isNaN()) 0.0 else x.coerceIn(0.0, w - 1.0)
                    d0[p] = prep.dt[cy.toInt() * w + cx.toInt()]
                }
                val front = pos == np || neg == np
                if (nv < 0.4 * np || !front) continue
                for (rule in if (lowRule) listOf(true, false) else listOf(false)) {
                    val hid = if (rule) hidden(hs[k], co, true) else null
                    var sum = 0.0
                    for (p in 0 until np) if (vis[p]) sum += min(d0[p].toDouble(), if (hid != null && hid[p]) HID_CAP else CAP)
                    val sc = sum / max(nv, 1) + OUT_W * (1 - nv.toDouble() / np)
                    if (rule || !lowRule) s[k] = sc else off!![k] = sc
                }
            }
            if (off != null) prep.scoreOff = off
            s
        }
        val order = score.indices.sortedBy { score[it] }
        val cands = ArrayList<Pair<Double, DoubleArray>>()
        for (k in order.take(TOP)) {
            if (!score[k].isFinite()) break
            if (!validH(hs[k])) continue
            if (cands.any { modelDist(hs[k], it.second) < 15 }) continue
            cands.add(Pair(score[k] + CLUTTER_W * clutter(hs[k], prep.mask) + UNEXPL_W * unexplained(hs[k], prep.horAll), hs[k]))
            if (cands.size >= 4 * nRefine) break
        }
        if (cands.isEmpty()) return Result(null, CAP, false, why = "no valid hypothesis")
        cands.sortBy { it.first }
        if (prep.th == null) prep.th = CourtImage.tophat(CourtImage.gray(bgr, w, h), w, h)
        class R(val total: Double, val v: Double, val cl: Double, val m: DoubleArray)
        val res = ArrayList<R>()
        for ((_, hc) in cands.take(nRefine)) {
            val c0 = toImg(hc, COURT4)
            val (c, _) = refine(makeCost(prep.dt, c0, lowRule), c0, 1500)
            val (hr, v) = polish(prep.th!!, perspective(c), lowRule)
            val cl = clutter(hr, prep.mask)
            val un = unexplained(hr, prep.horAll)
            var total = v + CLUTTER_W * cl + UNEXPL_W * un + OUT_W * (1 - visible(hr, SAMPLES).toDouble() / (SAMPLES.size / 2))
            if (prior != null && modelDist(prior, hr) < 40) total -= 0.3
            res.add(R(total, v, cl, hr))
        }
        res.sortBy { it.total }
        // S5 (the user's Set 3): drop the half-width fits before the best and the margin are chosen
        val sup = res.map { sideSupport(it.m, prep.side) }
        val drop = res.indices.filter { i -> res.indices.any { j -> j != i && partOf(res[i].m, res[j].m, sup[i], sup[j]) } }.toSet()
        val keep = res.filterIndexed { i, _ -> i !in drop }.ifEmpty { res }
        val best = keep[0]
        val others = keep.drop(1).filter { modelDist(best.m, it.m) > 15 }.map { it.total }
        val margin = if (others.isNotEmpty()) others[0] - best.total else CAP
        val ok = validH(best.m) && best.cl < OK_CLUTTER && OK_RULES.any { (c, m) -> best.v < c && margin > m }
        if (drop.isNotEmpty()) log?.invoke("half-width drop ${drop.size} of ${res.size}, best changed ${best !== res[0]}, cost ${best.v} margin $margin ok $ok")
        return Result(best.m, best.v, ok, margin, best.cl)
    }

    // ------------------------------------------------------------ lines

    /** court_auto.find_lines. */
    fun findLines(mask: BooleanArray): List<Line> {
        val segs = CourtImage.houghP(mask, w, h, (Math.PI / 720).toFloat(), 60, 60, 10)
            .sortedByDescending { hypot((it[2] - it[0]).toDouble(), (it[3] - it[1]).toDouble()) }
        class Cl(val p: DoubleArray, val e: DoubleArray, val ends: ArrayList<DoubleArray>, var len: Double)
        val clusters = ArrayList<Cl>()
        val cos2 = cos(Math.toRadians(2.0))
        for (s in segs) {
            val a = doubleArrayOf(s[0].toDouble(), s[1].toDouble()); val b = doubleArrayOf(s[2].toDouble(), s[3].toDouble())
            val l = hypot(b[0] - a[0], b[1] - a[1])
            val d = doubleArrayOf((b[0] - a[0]) / l, (b[1] - a[1]) / l)
            val c = clusters.firstOrNull { c ->
                val n0 = -c.e[1]; val n1 = c.e[0]
                abs(d[0] * c.e[0] + d[1] * c.e[1]) > cos2 && abs((a[0] - c.p[0]) * n0 + (a[1] - c.p[1]) * n1) < 6 &&
                    abs((b[0] - c.p[0]) * n0 + (b[1] - c.p[1]) * n1) < 6
            }
            if (c != null) { c.ends.add(a); c.ends.add(b); c.len += l } else
                clusters.add(Cl(doubleArrayOf((a[0] + b[0]) / 2, (a[1] + b[1]) / 2), d, arrayListOf(a, b), l))
        }
        val pix = ArrayList<Int>()
        for (i in mask.indices) if (mask[i]) pix.add(i)
        val fitted = ArrayList<Line>()
        for (cl in clusters) {
            if (cl.len < 120) continue
            val e = cl.ends
            var (c, d) = principal(e)
            var lo = Double.POSITIVE_INFINITY; var hi = Double.NEGATIVE_INFINITY
            for (q in e) { val t = (q[0] - c[0]) * d[0] + (q[1] - c[1]) * d[1]; lo = min(lo, t); hi = max(hi, t) }
            val sel = ArrayList<DoubleArray>()
            for (i in pix) {
                val rx = (i % w) - c[0]; val ry = (i / w) - c[1]
                val t = rx * d[0] + ry * d[1]
                if (abs(rx * -d[1] + ry * d[0]) < 3 && t > lo - 5 && t < hi + 5) sel.add(doubleArrayOf((i % w).toDouble(), (i / w).toDouble()))
            }
            if (sel.size > 50) {
                val (c2, d2) = principal(sel)
                c = c2
                d = d2
            }
            val n = doubleArrayOf(-d[1], d[0])
            var on = 0; var sideCount = 0
            for (o in intArrayOf(-1, 0, 1)) on += countOn(mask, c, d, n, lo, hi, o.toDouble())
            for (o in intArrayOf(-10, -7, 7, 10)) sideCount += countOn(mask, c, d, n, lo, hi, o.toDouble())
            if (sideCount / 4.0 > 0.35 * max(on / 3.0, 1.0)) continue
            fitted.add(Line(c, d, cl.len, e.toTypedArray()))
        }
        val sorted = fitted.sortedByDescending { it.len }
        class M(val c: DoubleArray, val d: DoubleArray, var len: Double, val ends: ArrayList<DoubleArray>)
        val out = ArrayList<M>()
        val cos15 = cos(Math.toRadians(1.5))
        for (l in sorted) {
            val m = out.firstOrNull { o ->
                abs(l.d[0] * o.d[0] + l.d[1] * o.d[1]) > cos15 && abs((l.c[0] - o.c[0]) * -o.d[1] + (l.c[1] - o.c[1]) * o.d[0]) < 5
            }
            if (m != null) { m.len += l.len; m.ends.addAll(l.ends) } else out.add(M(l.c, l.d, l.len, ArrayList(l.ends.toList())))
        }
        return out.map { m ->
            var tmin = Double.POSITIVE_INFINITY; var tmax = Double.NEGATIVE_INFINITY
            for (q in m.ends) { val t = (q[0] - m.c[0]) * m.d[0] + (q[1] - m.c[1]) * m.d[1]; tmin = min(tmin, t); tmax = max(tmax, t) }
            Line(m.c, m.d, m.len, arrayOf(doubleArrayOf(m.c[0] + tmin * m.d[0], m.c[1] + tmin * m.d[1]), doubleArrayOf(m.c[0] + tmax * m.d[0], m.c[1] + tmax * m.d[1])))
        }
    }

    private fun countOn(mask: BooleanArray, c: DoubleArray, d: DoubleArray, n: DoubleArray, lo: Double, hi: Double, o: Double): Int {
        var s = 0
        for (k in 0 until 60) {
            val t = lo + (hi - lo) * k / 59.0
            val x = Math.rint(c[0] + t * d[0] + o * n[0]).toInt()
            val y = Math.rint(c[1] + t * d[1] + o * n[1]).toInt()
            if (x in 0 until w && y in 0 until h && mask[y * w + x]) s++
        }
        return s
    }

    /**
     * The mean and the main direction of points: the first right singular vector of numpy.linalg.svd of the centred
     * points, WITH the sign of LAPACK dgesdd (Householder QR, then dlasv2 on the 2 x 2 R). The lab find_lines samples the
     * thin-line test along this direction over a range of the first fit, so the sign changes which lines pass.
     */
    private fun principal(p: List<DoubleArray>): Pair<DoubleArray, DoubleArray> {
        var mx = 0.0; var my = 0.0
        for (q in p) { mx += q[0]; my += q[1] }
        mx /= p.size; my /= p.size
        val a0 = DoubleArray(p.size) { p[it][0] - mx }
        val a1 = DoubleArray(p.size) { p[it][1] - my }
        return Pair(doubleArrayOf(mx, my), Lapack.firstRightVector(a0, a1))
    }

    /** court_auto.lines_hs: (hor, side, hor_all). */
    fun linesHs(lines: List<Line>, nH: Int, nS: Int): Triple<List<Line>, List<Line>, List<Line>> {
        fun ang(l: Line) = (abs(Math.toDegrees(atan2(l.d[1], l.d[0])))) % 180
        val horAll = lines.filter { val a = ang(it); a < 20 || a > 160 }
        var side = lines.filter { val a = ang(it); a in 20.0..160.0 }
        val hor = ArrayList(horAll.sortedByDescending { it.len }.take(nH))
        if (hor.isNotEmpty()) {
            val d0 = hor[0].d
            for (l in lines) {
                val a = ang(l)
                if (a in 55.0..125.0) {
                    val e = if (l.ends[1][1] > l.ends[0][1]) l.ends[1] else l.ends[0]
                    if (20 < e[0] && e[0] < w - 20 && 20 < e[1] && e[1] < h - 20 &&
                        hor.all { hl -> abs((e[0] - hl.c[0]) * -hl.d[1] + (e[1] - hl.c[1]) * hl.d[0]) > 15 }) {
                        hor.add(Line(e, d0, 0.0, arrayOf(e, e)))
                    }
                }
            }
        }
        side = side.sortedByDescending { it.len }.take(nS)
        val horS = hor.sortedBy { it.c[1] + (w / 2.0 - it.c[0]) * it.d[1] / it.d[0] }
        val yref = if (horS.isNotEmpty()) RoughServe.median(horS.map { it.c[1] }) else h / 2.0
        val sideS = side.sortedBy { it.c[0] + (yref - it.c[1]) * it.d[0] / it.d[1] }
        return Triple(horS, sideS, horAll)
    }

    /** court_auto.hypotheses: the picture points and the court points of each hypothesis, 4 x 2 each. */
    private fun hypotheses(hor: List<Line>, side: List<Line>): Pair<List<DoubleArray>, List<DoubleArray>> {
        val nh = hor.size; val ns = side.size
        val x = Array(nh) { arrayOfNulls<DoubleArray>(ns) }
        for (r in 0 until nh) for (c in 0 until ns) {
            val q = intersect(hor[r], side[c])
            if (q != null && !(abs(q[0]) > 6 * w || abs(q[1]) > 6 * h)) x[r][c] = q
        }
        val src = ArrayList<DoubleArray>(); val dst = ArrayList<DoubleArray>()
        for (i in 0 until nh) for (j in i + 1 until nh) for (a in 0 until ns) for (b in a + 1 until ns) {
            val p1 = x[i][a] ?: continue; val p2 = x[i][b] ?: continue; val p3 = x[j][a] ?: continue; val p4 = x[j][b] ?: continue
            val s = doubleArrayOf(p1[0], p1[1], p2[0], p2[1], p3[0], p3[1], p4[0], p4[1])
            for (d in D60) { src.add(s); dst.add(d) }
        }
        return Pair(src, dst)
    }

    private fun intersect(l1: Line, l2: Line): DoubleArray? {
        val det = l1.d[0] * -l2.d[1] - (-l2.d[0]) * l1.d[1]
        if (abs(det) < 1e-6) return null
        val qx = l2.c[0] - l1.c[0]; val qy = l2.c[1] - l1.c[1]
        val t = (qx * -l2.d[1] - (-l2.d[0]) * qy) / det
        return doubleArrayOf(l1.c[0] + t * l1.d[0], l1.c[1] + t * l1.d[1])
    }

    // ------------------------------------------------------------ models

    /** court_auto.valid_H. */
    fun validH(m: DoubleArray): Boolean {
        val hi = inv(m) ?: return false
        val p = Array(4) { DoubleArray(2) }
        var pos = 0; var neg = 0
        for (i in 0 until 4) {
            val X = QUAD[2 * i]; val Y = QUAD[2 * i + 1]
            val z = hi[6] * X + hi[7] * Y + hi[8]
            if (z > 1e-9) pos++ else if (z < -1e-9) neg++
            p[i][0] = (hi[0] * X + hi[1] * Y + hi[2]) / z; p[i][1] = (hi[3] * X + hi[4] * Y + hi[5]) / z
        }
        if (!(pos == 4 || neg == 4)) return false
        val (nl, nr, fr, fl) = p
        if (!(nl[0] < nr[0] && fl[0] < fr[0] && nl[1] > fl[1] + 20 && nr[1] > fr[1] + 20)) return false
        if (!((nr[0] - nl[0]) > (fr[0] - fl[0]))) return false
        var zp = 0; var zn = 0
        for (i in 0 until 4) {
            val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]
            val e0 = doubleArrayOf(b[0] - a[0], b[1] - a[1]); val e1 = doubleArrayOf(c[0] - b[0], c[1] - b[1])
            val z = e0[0] * e1[1] - e0[1] * e1[0]
            if (z > 0) zp++ else if (z < 0) zn++
        }
        if (!(zp == 4 || zn == 4)) return false
        val fw = fr[0] - fl[0]
        val depth = (nl[1] + nr[1]) / 2 - (fl[1] + fr[1]) / 2
        var area2 = 0.0
        for (i in 0 until 4) { val a = p[i]; val b = p[(i + 1) % 4]; area2 += a[0] * b[1] - a[1] * b[0] }
        val area = 0.5 * abs(area2)
        val farIn = -0.15 * w < fl[0] && fr[0] < 1.15 * w
        if (!(area > 0.12 * w * h && 0.08 * w < fw && fw < 1.2 * w && depth > 0.2 * h && farIn &&
                -0.1 * h < min(fl[1], fr[1]) && min(fl[1], fr[1]) < 0.8 * h && max(nl[1], nr[1]) > 0.35 * h)) return false
        val s = Array(4) { i -> project(hi, COURT4[2 * i], COURT4[2 * i + 1]) }
        if (!s.all { it[0] >= 0 && it[0] < w && it[1] >= 0 && it[1] < h }) return false
        if ((s[0][1] + s[1][1]) / 2 - (s[2][1] + s[3][1]) / 2 < 0.08 * h || !(-3.0 * w < nl[0] && nr[0] < 4.0 * w)) return false
        return visibleInv(hi, SAMPLES) >= 0.6 * (SAMPLES.size / 2)
    }

    /** The count of model points in the frame (court_auto.visible). */
    fun visible(m: DoubleArray, pts: DoubleArray): Int = inv(m)?.let { visibleInv(it, pts) } ?: 0

    private fun visibleInv(hi: DoubleArray, pts: DoubleArray): Int {
        var n = 0
        for (i in 0 until pts.size / 2) {
            val q = projectF(hi, pts[2 * i], pts[2 * i + 1])
            if (q[0] >= 0 && q[0] < w - 1 && q[1] >= 0 && q[1] < h - 1) n++
        }
        return n
    }

    /**
     * court_auto.hidden: for each model point, true when a low camera sees it through the net (only with the low-camera
     * rule on).
     */
    fun hidden(m: DoubleArray, pts: DoubleArray, lowRule: Boolean): BooleanArray {
        val n = pts.size / 2
        if (!lowRule) return BooleanArray(n)
        val cam = camera(m) ?: return BooleanArray(n)
        val cy = cam[1]; val hc = abs(cam[2])
        val low = cy < 0 && hc * BL / (BL - cy) < NET_H
        return BooleanArray(n) { i ->
            val y = pts[2 * i + 1]
            val z = hc * y / (y - cy)
            y > 0.05 && low && z < NET_H
        }
    }

    /** court_auto.camera: the camera centre (court m; the third value is the height with a sign), or null. */
    private fun camera(m: DoubleArray): DoubleArray? {
        val g0 = inv(m) ?: return null
        val g = doubleArrayOf(
            g0[0] - w / 2.0 * g0[6], g0[1] - w / 2.0 * g0[7], g0[2] - w / 2.0 * g0[8],
            g0[3] - h / 2.0 * g0[6], g0[4] - h / 2.0 * g0[7], g0[5] - h / 2.0 * g0[8],
            g0[6], g0[7], g0[8])
        val g1 = doubleArrayOf(g[0], g[3], g[6]); val g2 = doubleArrayOf(g[1], g[4], g[7]); val g3 = doubleArrayOf(g[2], g[5], g[8])
        val a1 = g1[0] * g2[0] + g1[1] * g2[1]; val b1 = g1[2] * g2[2]
        val a2 = g1[0] * g1[0] + g1[1] * g1[1] - g2[0] * g2[0] - g2[1] * g2[1]; val b2 = g1[2] * g1[2] - g2[2] * g2[2]
        val wv = -(a1 * b1 + a2 * b2) / (a1 * a1 + a2 * a2 + 1e-12)
        val f = (if (wv > 0) 1 / sqrt(max(wv, 1e-12)) else 1.2 * w).coerceIn(0.4 * w, 4.0 * w)
        val k = doubleArrayOf(1 / f, 1 / f, 1.0)
        var r1 = DoubleArray(3) { g1[it] * k[it] }; var r2 = DoubleArray(3) { g2[it] * k[it] }; var t = DoubleArray(3) { g3[it] * k[it] }
        val lam = (norm(r1) + norm(r2)) / 2 * (if (t[2] < 0) -1.0 else 1.0) + 1e-12
        r1 = DoubleArray(3) { r1[it] / lam }; r2 = DoubleArray(3) { r2[it] / lam }; t = DoubleArray(3) { t[it] / lam }
        val r3 = doubleArrayOf(r1[1] * r2[2] - r1[2] * r2[1], r1[2] * r2[0] - r1[0] * r2[2], r1[0] * r2[1] - r1[1] * r2[0])
        return doubleArrayOf(-dot(r1, t), -dot(r2, t), -dot(r3, t))
    }

    /**
     * court_auto.make_cost: the chamfer cost of the model of the 4 service-line corners [c] (8 values): the mean distance
     * (px, capped) of the model points in the frame to the mask pixels.
     */
    fun makeCost(dt: FloatArray, anchor: DoubleArray, lowRule: Boolean, cap: Double = CAP, limit: Double = 60.0, samples: DoubleArray = SAMPLES): (DoubleArray) -> Double {
        val ha = perspective(anchor)
        val aVis = visible(ha, samples)
        val hid = hidden(ha, samples, lowRule)
        val n = samples.size / 2
        val lim = DoubleArray(n) { if (hid[it]) min(HID_CAP, cap) else cap }
        return cost@{ c ->
            for (i in 0 until 8) if (abs(c[i] - anchor[i]) > limit) return@cost cap
            val hm = perspective(c)
            if (!validH(hm)) return@cost cap
            chamfer(dt, hm, samples, lim, max(0.4 * n, 0.8 * aVis)) ?: cap
        }
    }

    /** The mean capped distance of the model points in the frame, or null when fewer than [minIn] are in the frame. */
    internal fun chamfer(dt: FloatArray, m: DoubleArray, samples: DoubleArray, lim: DoubleArray, minIn: Double): Double? {
        val hi = inv(m) ?: return null
        var s = 0.0; var k = 0
        for (i in 0 until samples.size / 2) {
            val q = projectF(hi, samples[2 * i], samples[2 * i + 1])
            if (q[0] >= 0 && q[0] < w - 1 && q[1] >= 0 && q[1] < h - 1) {
                s += min(CourtImage.bilinear(dt, w, q[0].toFloat(), q[1].toFloat()).toDouble(), lim[i])
                k++
            }
        }
        if (k < minIn) return null
        return s / k
    }

    /** court_auto.refine: Powell, then Nelder-Mead. */
    fun refine(cost: (DoubleArray) -> Double, start: DoubleArray, iters: Int = 3000): Pair<DoubleArray, Double> {
        val r = CourtMinimize.powell(cost, start, 0.05, 1e-4, iters)
        val r2 = CourtMinimize.nelderMead(cost, r.x, 0.05, 1e-4, iters)
        return Pair(r2.x, r2.value)
    }

    /** court_auto.clutter. */
    fun clutter(m: DoubleArray, mask: BooleanArray): Double {
        val s = 4
        val sw = w / s; val sh = h / s
        val hi = inv(m) ?: return 10.0
        var pos = 0; var neg = 0
        for (i in 0 until 4) { val z = hi[6] * QUAD[2 * i] + hi[7] * QUAD[2 * i + 1] + hi[8]; if (z > 0) pos++ else if (z < 0) neg++ }
        if (!(pos == 4 || neg == 4)) return 10.0
        val q = Array(4) { i -> projectF(hi, QUAD[2 * i], QUAD[2 * i + 1]).let { doubleArrayOf(it[0] / s, it[1] / s) } }
        if (q.any { abs(it[0]) > 1e5 || abs(it[1]) > 1e5 }) return 10.0
        val qi = Array(4) { i -> doubleArrayOf(Math.rint(q[i][0]), Math.rint(q[i][1])) }
        val segs = (SEGS + listOf(doubleArrayOf(-DW, 0.0, DW, 0.0))).map { sg ->
            val a = projectF(hi, sg[0], sg[1]); val b = projectF(hi, sg[2], sg[3])
            doubleArrayOf(Math.rint(a[0] / s), Math.rint(a[1] / s), Math.rint(b[0] / s), Math.rint(b[1] / s))
        }
        var on = 0; var off = 0
        for (y in 0 until sh) for (x in 0 until sw) {
            if (!blockAny(mask, x, y, s)) continue
            val onLine = segs.any { inThickLine(x.toDouble(), y.toDouble(), it, 2.5, 2.75) }
            if (onLine) on++ else if (inQuad(qi, x.toDouble(), y.toDouble())) off++
        }
        return off.toDouble() / max(on, 1)
    }

    /** cv2.resize(INTER_AREA) of the 0/1 mask to 1/s, then > 0: the block mean rounds to 1 (more than half of the pixels set). */
    private fun blockAny(mask: BooleanArray, bx: Int, by: Int, s: Int): Boolean {
        var k = 0
        for (dy in 0 until s) for (dx in 0 until s) if (mask[(by * s + dy) * w + bx * s + dx]) k++
        return 2 * k > s * s
    }

    /** court_auto.unexplained. */
    fun unexplained(m: DoubleArray, hor: List<Line>): Double {
        val hi = inv(m) ?: return 0.0
        fun imgLine(x1: Double, y1: Double, x2: Double, y2: Double): DoubleArray {
            val p = doubleArrayOf(hi[0] * x1 + hi[1] * y1 + hi[2], hi[3] * x1 + hi[4] * y1 + hi[5], hi[6] * x1 + hi[7] * y1 + hi[8])
            val q = doubleArrayOf(hi[0] * x2 + hi[1] * y2 + hi[2], hi[3] * x2 + hi[4] * y2 + hi[5], hi[6] * x2 + hi[7] * y2 + hi[8])
            return doubleArrayOf(p[1] * q[2] - p[2] * q[1], p[2] * q[0] - p[0] * q[2], p[0] * q[1] - p[1] * q[0])
        }
        val rows = listOf(imgLine(-DW, -SL, DW, -SL), imgLine(-DW, -BL, DW, -BL))
        val net = imgLine(-DW, 0.0, DW, 0.0)
        var tot = 0.0; var bad = 0.0
        for (l in hor) {
            val v = net[0] * l.c[0] + net[1] * l.c[1] + net[2]
            val vf = net[0] * l.c[0] + net[1] * 1e5 + net[2]
            if (sign(v) != sign(vf)) continue
            tot += l.len
            val dist = rows.minOf { r -> abs(r[0] * l.c[0] + r[1] * l.c[1] + r[2]) / hypot(r[0], r[1]) }
            if (dist > 8) bad += l.len
        }
        return if (tot > 0) bad / tot else 0.0
    }

    /**
     * court_auto.polish: the fit to the bright thin pixels (gray top-hat [th] over 14) in a band of [band] px around the
     * model lines. Returns (model, cost px).
     */
    fun polish(th: IntArray, m: DoubleArray, lowRule: Boolean, band: Int = 14): Pair<DoubleArray, Double> {
        val mask = BooleanArray(w * h)
        val hi = inv(m)
        if (hi != null) for (sg in SEGS) {
            val a = projectF(hi, sg[0], sg[1]); val b = projectF(hi, sg[2], sg[3])
            val p = doubleArrayOf(Math.rint(a[0]), Math.rint(a[1]), Math.rint(b[0]), Math.rint(b[1]))
            if (p.any { abs(it) >= 1e5 }) continue
            val x0 = max(0, (min(p[0], p[2]) - band - 1).toInt()); val x1 = min(w - 1, (max(p[0], p[2]) + band + 1).toInt())
            val y0 = max(0, (min(p[1], p[3]) - band - 1).toInt()); val y1 = min(h - 1, (max(p[1], p[3]) + band + 1).toInt())
            for (y in y0..y1) for (x in x0..x1) {
                val i = y * w + x
                if (!mask[i] && th[i] > 14 && inThickLine(x.toDouble(), y.toDouble(), p, band + 0.5, band - 0.25)) mask[i] = true
            }
        }
        val dt = CourtImage.distance(mask, w, h)
        val c0 = toImg(m, COURT4)
        val (c, v) = refine(makeCost(dt, c0, lowRule, band.toDouble(), band.toDouble()), c0, 1500)
        return Pair(perspective(c), v)
    }

    /** court_auto.model_dist: the mean px distance of the model points (in the frame for [a]). */
    /**
     * S5, the user's Set 3 (2026-12-18): a half-width fit. The camera of Set 3 is low and close to the near baseline, so
     * the near-right corner of the court is out of the picture. A court that puts its side line on the centre line is
     * fully in the picture and so has no out-of-picture penalty ([OUT_W]); on the textured ground its line cost is low
     * too. It won against the right court with a margin under 0.15, and no row of the track got a court.
     * [a] is a part of [b] when the 2 models have the same horizontal lines (the baselines, the service lines and the
     * net, [HALF_ROW_M]), [a] is at most [HALF_NARROW] of the doubles width in the metres of [b], and [b] explains
     * [HALF_RATIO] times more support of the long side lines ([supA], [supB]: [sideSupport]). A singles-sideline fit
     * of the same court (0.75 of the width) is never a part.
     */
    fun partOf(a: DoubleArray, b: DoubleArray, supA: Double, supB: Double): Boolean =
        supB > HALF_RATIO * max(supA, 1.0) && widthIn(a, b) < HALF_NARROW * 2 * DW && sameRows(a, b) && modelDist(a, b) > 15

    /** The support (px) of the side lines [side] whose 2 ends are within [HALF_LINE_PX] of a side line of [m]. */
    fun sideSupport(m: DoubleArray, side: List<Line>): Double {
        val hi = inv(m) ?: return 0.0
        val segs = COLS.map { x -> project(hi, x, -BL) to project(hi, x, BL) }
        var s = 0.0
        for (l in side) {
            val on = segs.any { (p, q) ->
                val ux = q[0] - p[0]; val uy = q[1] - p[1]; val n = hypot(ux, uy)
                n > 0 && l.ends.all { e -> abs((e[0] - p[0]) * -uy + (e[1] - p[1]) * ux) / n < HALF_LINE_PX }
            }
            if (on) s += l.len
        }
        return s
    }

    /** The doubles width (m) of the model [a] at the near service line, in the metres of [b]. */
    fun widthIn(a: DoubleArray, b: DoubleArray): Double {
        val ha = inv(a) ?: return 1e9
        val pl = project(ha, -DW, -SL)
        val l = project(b, pl[0], pl[1])
        val pr = project(ha, DW, -SL)
        val r = project(b, pr[0], pr[1])
        return abs(r[0] - l[0])
    }

    /** True when the horizontal court lines of [a] (rows and net, at x -SW, 0, SW) lie on the same rows of [b]. */
    fun sameRows(a: DoubleArray, b: DoubleArray): Boolean {
        val ha = inv(a) ?: return false
        for (y in doubleArrayOf(BL, SL, 0.0, -SL, -BL)) for (x in doubleArrayOf(-SW, 0.0, SW)) {
            val p = project(ha, x, y)
            if (!p[0].isFinite() || abs(project(b, p[0], p[1])[1] - y) > HALF_ROW_M) return false
        }
        return true
    }

    fun modelDist(a: DoubleArray, b: DoubleArray): Double {
        val ia = inv(a) ?: return 1e9; val ib = inv(b) ?: return 1e9
        var s = 0.0; var k = 0
        for (i in 0 until SAMPLES.size / 2) {
            val p = projectF(ia, SAMPLES[2 * i], SAMPLES[2 * i + 1])
            if (p[0] >= 0 && p[0] < w && p[1] >= 0 && p[1] < h) {
                val q = projectF(ib, SAMPLES[2 * i], SAMPLES[2 * i + 1])
                s += hypot(p[0] - q[0], p[1] - q[1]); k++
            }
        }
        return if (k == 0) 1e9 else s / k
    }

    /** Court m -> picture px (court_auto.to_img), as 2 x n values. */
    fun toImg(m: DoubleArray, pts: DoubleArray): DoubleArray {
        val hi = inv(m)!!
        val out = DoubleArray(pts.size)
        for (i in 0 until pts.size / 2) { val q = projectF(hi, pts[2 * i], pts[2 * i + 1]); out[2 * i] = q[0]; out[2 * i + 1] = q[1] }
        return out
    }

    /** The model of the 4 service-line corners [c] (nl, nr, fl, fr; 8 values): cv2.getPerspectiveTransform(float32). */
    fun perspective(c: DoubleArray): DoubleArray =
        homography4(DoubleArray(8) { c[it].toFloat().toDouble() }, COURT4) ?: DoubleArray(9)

    companion object {
        const val SW = 4.115; const val DW = 5.485; const val BL = 11.885; const val SL = 6.40
        const val CAP = 14.0
        const val CLUTTER_W = 3.0
        const val UNEXPL_W = 4.0
        const val OUT_W = 0.25 * CAP
        const val HID_CAP = 1.0
        const val NET_H = 0.95
        const val TEX_K = 4.0
        const val TEX_MIN = 32.0
        const val OK_CLUTTER = 1.0
        /** [partOf]: the most width of a part (share of the doubles width of the wider model). */
        const val HALF_NARROW = 0.6
        /** [partOf]: the wider model must explain this many times more side-line support. */
        const val HALF_RATIO = 1.5
        /** [partOf]: the most distance (m) between the rows of the 2 models. */
        const val HALF_ROW_M = 0.3
        /** [sideSupport]: the most distance (px) of a line end from a model side line. */
        const val HALF_LINE_PX = 6.0
        const val TOP = 30000
        val OK_RULES = listOf(Pair(1.0, 0.5), Pair(2.0, 1.0))
        val ROWS = doubleArrayOf(BL, SL, -SL, -BL)
        val COLS = doubleArrayOf(-DW, -SW, 0.0, SW, DW)
        /** The 4 service-line corners: near-left, near-right, far-left, far-right (court_auto.COURT4). */
        val COURT4 = doubleArrayOf(-SW, -SL, SW, -SL, -SW, SL, SW, SL)
        val QUAD = doubleArrayOf(-DW, -BL, DW, -BL, DW, BL, -DW, BL)
        val SEGS: List<DoubleArray> = listOf(
            doubleArrayOf(-DW, -BL, DW, -BL), doubleArrayOf(-DW, BL, DW, BL), doubleArrayOf(-DW, -BL, -DW, BL), doubleArrayOf(DW, -BL, DW, BL),
            doubleArrayOf(-SW, -BL, -SW, BL), doubleArrayOf(SW, -BL, SW, BL), doubleArrayOf(-SW, -SL, SW, -SL), doubleArrayOf(-SW, SL, SW, SL),
            doubleArrayOf(0.0, -SL, 0.0, SL))
        val SAMPLES = linspace(80)
        val COARSE = linspace(24)
        val D60: List<DoubleArray> = buildList {
            for (ri in 0 until 4) for (rj in ri + 1 until 4) for (ci in 0 until 5) for (cj in ci + 1 until 5)
                add(doubleArrayOf(COLS[ci], ROWS[ri], COLS[cj], ROWS[ri], COLS[ci], ROWS[rj], COLS[cj], ROWS[rj]))
        }

        /** numpy linspace(a, b, n) on each model line, as float32 values. */
        private fun linspace(n: Int): DoubleArray {
            val out = DoubleArray(SEGS.size * n * 2)
            var k = 0
            for (s in SEGS) for (i in 0 until n) {
                val t = i.toDouble() / (n - 1)
                val x = if (i == n - 1) s[2] else s[0] + (s[2] - s[0]) * t
                val y = if (i == n - 1) s[3] else s[1] + (s[3] - s[1]) * t
                out[k++] = x.toFloat().toDouble(); out[k++] = y.toFloat().toDouble()
            }
            return out
        }

        /** The homography (row-major 3 x 3, h22 = 1) of 4 point pairs src -> dst (8 values each), or null. */
        fun homography4(src: DoubleArray, dst: DoubleArray): DoubleArray? {
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val x = src[2 * i]; val y = src[2 * i + 1]; val u = dst[2 * i]; val v = dst[2 * i + 1]
                a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -x * u, -y * u, u)
                a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -x * v, -y * v, v)
            }
            for (col in 0 until 8) {
                var piv = col
                for (r in col + 1 until 8) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
                val t = a[col]; a[col] = a[piv]; a[piv] = t
                if (abs(a[col][col]) < 1e-12) return null
                for (r in col + 1 until 8) {
                    val f = a[r][col] / a[col][col]
                    if (f != 0.0) for (k in col until 9) a[r][k] -= f * a[col][k]
                }
            }
            val x = DoubleArray(8)
            for (r in 7 downTo 0) {
                var s = a[r][8]
                for (k in r + 1 until 8) s -= a[r][k] * x[k]
                x[r] = s / a[r][r]
            }
            if (x.any { !it.isFinite() }) return null
            return doubleArrayOf(x[0], x[1], x[2], x[3], x[4], x[5], x[6], x[7], 1.0)
        }

        fun inv(m: DoubleArray): DoubleArray? {
            val c00 = m[4] * m[8] - m[5] * m[7]; val c01 = m[5] * m[6] - m[3] * m[8]; val c02 = m[3] * m[7] - m[4] * m[6]
            val det = m[0] * c00 + m[1] * c01 + m[2] * c02
            if (det == 0.0 || !det.isFinite()) return null
            val d = 1.0 / det
            return doubleArrayOf(
                c00 * d, (m[2] * m[7] - m[1] * m[8]) * d, (m[1] * m[5] - m[2] * m[4]) * d,
                c01 * d, (m[0] * m[8] - m[2] * m[6]) * d, (m[2] * m[3] - m[0] * m[5]) * d,
                c02 * d, (m[1] * m[6] - m[0] * m[7]) * d, (m[0] * m[4] - m[1] * m[3]) * d)
        }

        fun project(m: DoubleArray, x: Double, y: Double): DoubleArray {
            val z = m[6] * x + m[7] * y + m[8]
            return doubleArrayOf((m[0] * x + m[1] * y + m[2]) / z, (m[3] * x + m[4] * y + m[5]) / z)
        }

        /** cv2.perspectiveTransform of a float32 point: the result as float32 values (0 when |z| is tiny). */
        fun projectF(m: DoubleArray, x: Double, y: Double): DoubleArray {
            val z = m[6] * x + m[7] * y + m[8]
            if (abs(z) <= 1.1920929e-7) return doubleArrayOf(0.0, 0.0)
            return doubleArrayOf(((m[0] * x + m[1] * y + m[2]) / z).toFloat().toDouble(), ((m[3] * x + m[4] * y + m[5]) / z).toFloat().toDouble())
        }

        /** The distance of point (x, y) to the segment [s] (x1, y1, x2, y2). */
        fun segDist(x: Double, y: Double, s: DoubleArray): Double {
            val dx = s[2] - s[0]; val dy = s[3] - s[1]
            val l2 = dx * dx + dy * dy
            val t = if (l2 == 0.0) 0.0 else (((x - s[0]) * dx + (y - s[1]) * dy) / l2).coerceIn(0.0, 1.0)
            return hypot(x - s[0] - t * dx, y - s[1] - t * dy)
        }

        /**
         * True when pixel (x, y) is on the cv2.line of segment [s] with thickness 2 [side] - 1: within [side] px of the
         * segment beside it, or within [end] px of an end. The rule fits the OpenCV raster (ws/s5/a_court/dbg_clutter.py:
         * thickness 4 = 2.5 and 2.75; thickness 28 = 14.5 and 13.75).
         */
        fun inThickLine(x: Double, y: Double, s: DoubleArray, side: Double, end: Double): Boolean {
            val dx = s[2] - s[0]; val dy = s[3] - s[1]
            val l = hypot(dx, dy)
            if (hypot(x - s[0], y - s[1]) <= end || hypot(x - s[2], y - s[3]) <= end) return true
            if (l < 1e-9) return false
            val t = ((x - s[0]) * dx + (y - s[1]) * dy) / l
            return t >= 0 && t <= l && abs(-(x - s[0]) * dy + (y - s[1]) * dx) / l <= side
        }

        /** True when (x, y) is in the convex quad [q] or on its edge (cv2.fillPoly). */
        fun inQuad(q: Array<DoubleArray>, x: Double, y: Double): Boolean {
            var pos = 0; var neg = 0
            for (i in 0 until 4) {
                val a = q[i]; val b = q[(i + 1) % 4]
                val z = (b[0] - a[0]) * (y - a[1]) - (b[1] - a[1]) * (x - a[0])
                if (z > 1e-9) pos++ else if (z < -1e-9) neg++
            }
            return pos == 0 || neg == 0
        }

        private fun norm(v: DoubleArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    }
}
