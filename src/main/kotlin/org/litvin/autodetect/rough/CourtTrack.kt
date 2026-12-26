package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The court model over time with no OpenCV: a port of the lab court_track.py for a video with no marks (no
 * court.json, as in the app). The start comes from [CourtDetect] at the middle of the video (else at 0.4, 0.6, ...).
 * Each 60 s window starts from the model of its neighbour window: a small refinement when the model still fits, a
 * wide search when the camera moved, and a new detection when the check fails. Not in this port: the best3 and the
 * drift rules of court_track.py (A78, A146, A171).
 *
 * [picture] gives the BGR picture of a video second (w x h), or null. [n] = the count of seconds of the video.
 */
class CourtTrack(private val det: CourtDetect, private val n: Int, private val picture: (Int) -> ByteArray?) {

    class Window(val t0: Int, val t1: Int, val corners: DoubleArray, val model: DoubleArray, val cost: Double, val ok: Boolean, val how: String)

    private val w = det.w
    private val h = det.h

    /** The seconds of each window kind (the CPU time of the stage). */
    val stepSeconds = LinkedHashMap<String, Double>()

    /** court_track.run for a video with no court.json: the windows, or null when no picture gives a court. */
    fun run(): List<Window>? {
        var one = false
        var found: CourtDetect.Result? = null
        var tMid = n / 2
        loop@ for ((o, frames) in listOf(Pair(false, 9), Pair(true, 1))) {
            one = o
            for (frac in doubleArrayOf(0.5, 0.4, 0.6, 0.3, 0.7, 0.2, 0.8)) {
                tMid = (n * frac).toInt()
                val img = frameAt(tMid, frames) ?: continue
                val r = det.detect(img)
                if (r.model != null && r.ok) { found = r; break@loop }
            }
        }
        if (found == null) return null
        val c0 = det.toImg(found.model!!, CourtDetect.COURT4)
        val midW = tMid / STEP
        val nwin = (n + STEP - 1) / STEP
        val res = arrayOfNulls<Window>(nwin)
        for (order in listOf((midW until nwin).toList(), (midW - 1 downTo 0).toList())) {
            var c = c0.copyOf(); var ref = 2.0; var prev: String? = null
            for (wi in order) {
                val t = System.nanoTime()
                var f = fitWindow(wi * STEP, c, ref, one)
                if (f.ok && !hasCamera(f.corners)) f = Fit(f.corners, f.v, f.chk, false, "no camera")
                prev = f.how
                stepSeconds.merge(f.how, (System.nanoTime() - t) / 1e9, Double::plus)
                if (f.ok) { c = f.corners; ref = min(max(f.v, 1.0), 5.0) }
                res[wi] = Window(wi * STEP, min(n, (wi + 1) * STEP), f.corners, toH(f.corners), f.chk, f.ok, f.how)
            }
        }
        return res.map { it!! }
    }

    /**
     * Plan (b) of the app: the court only at the Rough rows. A detection on the median of 9 pictures at the first row
     * (else at the next rows), then for each row the fit of the model before it on ONE picture at the row start (the
     * same steps as a window of [run]: refinement, wide search, check, new detection). The windows go from each row
     * start to the next one.
     */
    fun runAt(times: List<Int>): List<Window>? {
        if (!startAt(times)) return null
        return times.mapIndexed { i, t -> rowAt(t, if (i + 1 < times.size) times[i + 1] else n, picture(t)) }
    }

    /** The court of plan (b) before the next row: corners and the reference fit cost; null before [startAt]. */
    private var rowCorners: DoubleArray? = null
    private var rowRef = 2.0

    /**
     * The start of plan (b): the detection on the median of 9 pictures (8 s apart) at the first of [times] (then the
     * next ones, up to 5), then on single pictures. Else the [given] court (4 corners as [CourtDetect.COURT4], in
     * pixels) when there is one. False: no court; [rowAt] then gives "lost" windows.
     */
    fun startAt(times: List<Int>, given: DoubleArray? = null): Boolean {
        rowCorners = null
        rowRef = 2.0
        // S5, the user's Set 3: the clear fits that are not ok (row, corners, cost), for the agreed start below
        val clear = ArrayList<Triple<Int, DoubleArray, Double>>()
        loop@ for (frames in intArrayOf(9, 1)) for (i in times.indices.take(5)) {
            val img = frameAt(times[i], frames) ?: continue
            val r = det.detect(img)
            val c = r.model?.let { det.toImg(it, CourtDetect.COURT4) } ?: continue
            // the rows drop a court with no camera ("no camera"), so it is no start either (Set 3: an ok court of the
            // low-threshold pass at 189 s, then 0 rows with a court)
            if (!valid(c) || !hasCamera(c)) { log?.invoke("start row $i at ${times[i]}: no camera (ok ${r.ok})"); continue }
            if (r.ok) {
                rowCorners = c
                log?.invoke("start row $i at ${times[i]}: cost ${r.cost} margin ${r.margin}")
                if (i > 0) stepSeconds["start at row"] = i.toDouble()
                break@loop
            }
            if (r.cost < AGREE_COST && r.clutter < CourtDetect.OK_CLUTTER) clear.add(Triple(i, c, r.cost))
        }
        if (rowCorners == null) agreed(clear)?.let { (i, c) ->
            rowCorners = c
            log?.invoke("start row $i at ${times[i]}: agreed by ${clear.map { it.first }}")
            stepSeconds["start agreed"] = i.toDouble()
        }
        if (rowCorners == null && given != null && valid(given)) rowCorners = given.copyOf()
        return rowCorners != null
    }

    /**
     * One row of plan (b): the fit of the court before it on [img], the picture of second [t] (null: "lost"). The
     * window goes to [t1]. A trusted fit becomes the court for the next row.
     */
    fun rowAt(t: Int, t1: Int, img: ByteArray?): Window {
        val c = rowCorners ?: return Window(t, t1, DoubleArray(8), DoubleArray(9), CAP, false, "lost")
        val tm = System.nanoTime()
        var f = if (img == null) Fit(c, CAP, CAP, false, "lost") else fitPicture(img, c, rowRef, keepStart = true)
        if (f.ok && !hasCamera(f.corners)) f = Fit(f.corners, f.v, f.chk, false, "no camera")
        stepSeconds.merge(f.how, (System.nanoTime() - tm) / 1e9, Double::plus)
        log?.invoke("row $t: ${f.how} chk ${f.chk} corners ${f.corners.joinToString { "%.1f".format(java.util.Locale.ROOT, it) }}")
        if (f.ok) { rowCorners = f.corners; rowRef = min(max(f.v, 1.0), 5.0) }
        return Window(t, t1, f.corners, toH(f.corners), f.chk, f.ok, f.how)
    }

    /**
     * The court of one picture [img] (the place rule of the deep search; the user, 2026-12-27): the steps of [rowAt] from
     * the court [start] of another moment of the video, with the reference cost of a first row. The state of the rows does
     * not change. Null: not trusted.
     */
    fun scan(img: ByteArray, start: DoubleArray): Scan? = fitPicture(img, start, 2.0, keepStart = true)
        .takeIf { it.ok && valid(it.corners) && hasCamera(it.corners) }?.let { Scan(it.corners, it.how == "track") }

    /** A trusted court of [scan]. [clear]: its lines fit with a check cost under [TRUST]; false: a weak fit or a new detection. */
    class Scan(val corners: DoubleArray, val clear: Boolean)

    /**
     * S5, the user's Set 3 (a low camera on a textured court): the right court is the best fit at each row, with a line
     * cost of 0.02 to 0.08, but other courts stay within the ok margin, so no row is ok. When the clear fits of at least
     * [AGREE_ROWS] rows agree (corners within [AGREE_PX]), the one with the lowest cost is the start. Null: no agreement.
     */
    internal fun agreed(clear: List<Triple<Int, DoubleArray, Double>>): Pair<Int, DoubleArray>? =
        clear.map { a -> a to clear.filter { b -> det.modelDist(toH(a.second), toH(b.second)) < AGREE_PX }.map { it.first }.distinct().size }
            .filter { it.second >= AGREE_ROWS }.minByOrNull { it.first.third }?.first?.let { it.first to it.second }

    internal class Fit(val corners: DoubleArray, val v: Double, val chk: Double, val ok: Boolean, val how: String)

    /** court_track.fit_window. */
    private fun fitWindow(t0: Int, start: DoubleArray, refCost: Double, one: Boolean): Fit {
        val img = windowFrame(t0, one) ?: return Fit(start, CAP, CAP, false, "lost")
        return fitPicture(img, start, refCost)
    }

    /** A debug log of the fit steps (the lab checks); null in the app. */
    var log: ((String) -> Unit)? = null

    /** The steps of court_track.fit_window on the picture [img]. */
    internal fun fitPicture(img: ByteArray, start: DoubleArray, refCost: Double, keepStart: Boolean = false): Fit {
        val low = det.hidden(toH(start), CourtDetect.SAMPLES, true).any { it }
        val mask = if (low) CourtImage.lineMask(img, w, h) else CourtImage.trackMask(img, w, h)
        val dt = CourtImage.distance(mask, w, h)
        val fine = trackCost(dt, start)
        var best: Pair<DoubleArray, Double>? = null
        var wideRan = false
        log?.invoke("low $low mask ${mask.count { it }} fine(start) ${fine(start)}")
        if (fine(start) < refCost * 1.15 + 0.2) {
            val (c, v) = det.refine(fine, start)
            if (valid(c)) best = Pair(c, v)
        }
        if (best == null) {
            wideRan = true
            val wide = trackCost(dt, start, cap = 45.0)
            for ((dx, dy) in listOf(Pair(0, 0), Pair(-30, 0), Pair(30, 0), Pair(0, -30), Pair(0, 30))) {
                val s0 = DoubleArray(8) { start[it] + (if (it % 2 == 0) dx else dy) }
                val (c1, _) = det.refine(wide, s0)
                val (c2, v2) = det.refine(trackCost(dt, c1, limit = 25.0), c1)
                log?.invoke("wide $dx $dy: c1 ${c1.joinToString { "%.1f".format(java.util.Locale.ROOT, it) }} c2 ${c2.joinToString { "%.1f".format(java.util.Locale.ROOT, it) }} v2 $v2 valid ${valid(c2)}")
                if (valid(c2) && (best == null || v2 < best.second)) best = Pair(c2, v2)
                if (best != null && best.second < refCost * 1.3 + 0.5) break
            }
        }
        var c = start
        var chk = CAP
        if (best != null) {
            val th = CourtImage.tophat(CourtImage.gray(img, w, h), w, h)
            val r = check(th, best.first)
            c = r.first; chk = r.second
            log?.invoke("check ${c.joinToString { "%.1f".format(java.util.Locale.ROOT, it) }} chk $chk")
            if (keepStart && wideRan) {
                // Plan (b), E-row of S5: on ONE picture the players cover the lines, so the wide search can end on a
                // wrong court with a check cost under TRUST (iPhone row 1221: 111 px off, check 0.93). The check of
                // the start court decides: keep the court with the lower check cost.
                val rs = check(th, start)
                log?.invoke("start check ${rs.second}")
                if (rs.second < chk) {
                    c = rs.first; chk = rs.second
                    if (chk < TRUST) return Fit(c, fine(c), chk, true, "track")
                }
            }
            if (chk < TRUST) return Fit(c, best.second, chk, true, "track")
        }
        val r = det.detect(img, prior = toH(start))
        if (r.model != null && r.ok) {
            val cd = det.toImg(r.model, CourtDetect.COURT4)
            return Fit(cd, fine(cd), r.cost, true, "detect")
        }
        if (best != null && chk < LOOSE && (r.model == null || r.cost > chk - 0.3 || det.modelDist(toH(c), r.model) < 10))
            return Fit(c, best.second, chk, true, "weak")
        if (r.model != null && det.validH(r.model) && (best == null || r.cost < chk)) {
            val cd = det.toImg(r.model, CourtDetect.COURT4)
            return Fit(cd, fine(cd), r.cost, false, "lost")
        }
        return Fit(if (best != null) c else start, best?.second ?: CAP, if (best != null) chk else CAP, false, "lost")
    }

    /** court_track.check: the polish of the model; (corners, check cost px). */
    fun check(th: IntArray, c: DoubleArray): Pair<DoubleArray, Double> {
        val (m, v) = det.polish(th, toH(c), true)
        val c2 = det.toImg(m, CourtDetect.COURT4)
        return if (valid(c2)) Pair(c2, v) else Pair(c, v)
    }

    /** court_track.make_cost (the low-camera rule on, as court_track uses it). */
    private fun trackCost(dt: FloatArray, anchor: DoubleArray, cap: Double = CAP, limit: Double = 120.0): (DoubleArray) -> Double {
        val ha = toH(anchor)
        val hid = det.hidden(ha, CourtDetect.SAMPLES, true)
        val np = CourtDetect.SAMPLES.size / 2
        val lim = DoubleArray(np) { if (hid[it]) min(CourtDetect.HID_CAP, cap) else cap }
        val aVis = det.visible(ha, CourtDetect.SAMPLES)
        return cost@{ c ->
            for (i in 0 until 8) if (abs(c[i] - anchor[i]) > limit) return@cost cap
            if (!valid(c)) return@cost cap
            det.chamfer(dt, toH(c), CourtDetect.SAMPLES, lim, 0.8 * aVis) ?: cap
        }
    }

    /** court_track.valid: the 4 corners in their order (near below far, left of right) and a valid full court. */
    fun valid(c: DoubleArray): Boolean {
        val nlx = c[0]; val nly = c[1]; val nrx = c[2]; val nry = c[3]; val flx = c[4]; val fly = c[5]; val frx = c[6]; val fry = c[7]
        if (!(nlx < nrx && flx < frx && nly > fly + 10 && nry > fry + 10 && (nrx - nlx) > (frx - flx))) return false
        return det.validH(toH(c))
    }

    fun toH(c: DoubleArray): DoubleArray = det.perspective(c)

    /** court_track.has_camera: the model gives a real focal length (the copy of ball_3d.camera). */
    fun hasCamera(c: DoubleArray): Boolean {
        val g = CourtDetect.inv(toH(c)) ?: return false
        // A = inv(T) G with T = [[1, 0, w/2], [0, 1, h/2], [0, 0, 1]]
        val a = DoubleArray(9) { i -> val r = i / 3; val k = i % 3
            when (r) { 0 -> g[k] - w / 2.0 * g[6 + k]; 1 -> g[3 + k] - h / 2.0 * g[6 + k]; else -> g[6 + k] } }
        val h1 = doubleArrayOf(a[0], a[3], a[6]); val h2 = doubleArrayOf(a[1], a[4], a[7])
        val av = doubleArrayOf(h1[0] * h2[0] + h1[1] * h2[1], h1[0] * h1[0] + h1[1] * h1[1] - h2[0] * h2[0] - h2[1] * h2[1])
        val bv = doubleArrayOf(-h1[2] * h2[2], h2[2] * h2[2] - h1[2] * h1[2])
        val u = (av[0] * bv[0] + av[1] * bv[1]) / (av[0] * av[0] + av[1] * av[1])
        return u > 0 && (1.0 / Math.sqrt(u)).isFinite()
    }

    /** court_track.window_frame: the median of 7 pictures of the window (one = only the middle one). */
    fun windowFrame(t0: Int, one: Boolean): ByteArray? =
        if (one) picture(min(n - 1, t0 + 4 + 3 * 8)) else median((0 until 7).map { min(n - 1, t0 + 4 + it * 8) })

    /** court_auto.frame_at: the median of [frames] pictures 8 s apart around second [t]. */
    fun frameAt(t: Int, frames: Int, spread: Int = 8): ByteArray? =
        median((-(frames / 2)..frames / 2).map { (t + it * spread).coerceIn(0, n - 1) })

    /** numpy median of pictures, then astype(uint8). */
    private fun median(seconds: List<Int>): ByteArray? {
        val ims = seconds.mapNotNull { picture(it) }
        if (ims.isEmpty()) return null
        if (ims.size == 1) return ims[0]
        val k = ims.size
        val out = ByteArray(ims[0].size)
        val v = IntArray(k)
        for (i in out.indices) {
            for (j in 0 until k) v[j] = ims[j][i].toInt() and 255
            v.sort()
            out[i] = (if (k % 2 == 1) v[k / 2] else (v[k / 2 - 1] + v[k / 2]) / 2).toByte()
        }
        return out
    }

    companion object {
        const val STEP = 60
        const val CAP = 14.0
        const val TRUST = 1.0
        const val LOOSE = 3.0
        /** [agreed]: the distinct rows whose clear fits must agree. */
        const val AGREE_ROWS = 3
        /** [agreed]: the most model distance (px) of 2 fits that agree. */
        const val AGREE_PX = 10.0
        /** [agreed]: the most line cost of a clear fit (the ok rule allows 1.0 with a margin). */
        const val AGREE_COST = 0.5

        /** The camera moves of a track: (t0, model px move) where the model of 2 ok windows moves more than 8 px. */
        fun jumps(det: CourtDetect, track: List<Window>): List<Pair<Int, Double>> =
            (0 until track.size - 1).filter { track[it].ok && track[it + 1].ok }
                .map { Pair(track[it + 1].t0, det.modelDist(track[it].model, track[it + 1].model)) }
                .filter { it.second > 8 }
    }
}
