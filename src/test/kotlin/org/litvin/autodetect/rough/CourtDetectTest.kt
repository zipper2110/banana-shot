package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The court detection with no OpenCV (E472): the parts with small fixtures, and the detection and the plan (b) track on a
 * synthetic court picture (the court lines of a lab camera position, m1001, drawn on a noisy green ground).
 */
class CourtDetectTest {

    private val w = 1920
    private val h = 1080

    /** The 4 service-line corners (COURT4 order: near-left, near-right, far-left, far-right) of m1001, in pixels. */
    private val m1001 = doubleArrayOf(589.27, 428.04, 1835.99, 401.75, 888.22, 171.67, 1498.17, 147.04)

    /** A BGR picture with the court lines of the corners [c] (5 px wide), or only the ground when [c] is null. */
    private fun picture(c: DoubleArray?, seed: Int = 7): ByteArray {
        val rnd = Random(seed)
        val out = ByteArray(w * h * 3)
        for (i in 0 until w * h) {
            val n = rnd.nextInt(-6, 7)
            out[3 * i] = (70 + n).toByte(); out[3 * i + 1] = (110 + n).toByte(); out[3 * i + 2] = (60 + n).toByte()
        }
        if (c == null) return out
        val m = CourtDetect.homography4(CourtDetect.COURT4, c)!!
        for (s in CourtDetect.SEGS) {
            val a = CourtDetect.project(m, s[0], s[1])
            val b = CourtDetect.project(m, s[2], s[3])
            val seg = doubleArrayOf(a[0], a[1], b[0], b[1])
            val x0 = maxOf(0, (minOf(a[0], b[0]) - 4).toInt()); val x1 = minOf(w - 1, (maxOf(a[0], b[0]) + 4).toInt())
            val y0 = maxOf(0, (minOf(a[1], b[1]) - 4).toInt()); val y1 = minOf(h - 1, (maxOf(a[1], b[1]) + 4).toInt())
            for (y in y0..y1) for (x in x0..x1) if (CourtDetect.segDist(x.toDouble(), y.toDouble(), seg) <= 2.5) {
                val i = 3 * (y * w + x)
                out[i] = 225.toByte(); out[i + 1] = 228.toByte(); out[i + 2] = 230.toByte()
            }
        }
        return out
    }

    /** The largest corner error (px). The limit of the checks is 3 px: a corner moves more along its line than across it. */
    private fun maxErr(a: DoubleArray, b: DoubleArray) = a.indices.maxOf { abs(a[it] - b[it]) }

    @Test
    fun `the detection finds the court of a synthetic picture`() {
        val det = CourtDetect(w, h)
        val r = det.detect(picture(m1001))
        assertTrue(r.ok, "ok (cost ${r.cost}, margin ${r.margin}, why ${r.why})")
        val c = det.toImg(assertNotNull(r.model), CourtDetect.COURT4)
        assertTrue(maxErr(c, m1001) < 3.0, "corner error ${maxErr(c, m1001)} px")
    }

    @Test
    fun `the detection finds no court in a picture with no lines`() {
        val r = CourtDetect(w, h).detect(picture(null))
        assertFalse(r.ok)
    }

    /**
     * S5, the user's Set 3: a half-width fit (its side line on the centre line) is a part of the full court and the
     * detection drops it. A singles-sideline fit of the same court (0.75 of the width) is never a part (guard of the
     * manager): the 2 fits explain the same lines in another way, and the line cost decides between them.
     */
    @Test
    fun `a half-width fit is a part of the court and a singles-sideline fit is not`() {
        val det = CourtDetect(w, h)
        val full = CourtDetect.homography4(m1001, CourtDetect.COURT4)!!
        // a fit whose court x is c + s x of the real court: model = T x full with T(x, y) = ((x - c) / s, y)
        fun scaled(s: Double, c: Double): DoubleArray {
            val t = doubleArrayOf(1 / s, 0.0, -c / s, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
            return DoubleArray(9) { i -> (0 until 3).sumOf { k -> t[i / 3 * 3 + k] * full[k * 3 + i % 3] } }
        }
        val half = scaled(0.5, -CourtDetect.DW / 2)          // the left half: the right doubles line on the centre line
        val singles = scaled(CourtDetect.SW / CourtDetect.DW, 0.0)
        // the 5 side lines of the real court, as the line finder gives them
        val hi = CourtDetect.inv(full)!!
        val lines = CourtDetect.COLS.map { x ->
            val a = CourtDetect.project(hi, x, -CourtDetect.SL); val b = CourtDetect.project(hi, x, CourtDetect.SL)
            val len = hypot(b[0] - a[0], b[1] - a[1])
            CourtDetect.Line(doubleArrayOf((a[0] + b[0]) / 2, (a[1] + b[1]) / 2), doubleArrayOf((b[0] - a[0]) / len, (b[1] - a[1]) / len), len, arrayOf(a, b))
        }
        val sFull = det.sideSupport(full, lines)
        val sHalf = det.sideSupport(half, lines)
        val sSingles = det.sideSupport(singles, lines)
        assertEquals(lines.sumOf { it.len }, sFull, 1e-6)
        assertTrue(sHalf < sFull / 2, "half $sHalf of $sFull")
        assertTrue(det.sameRows(half, full) && det.sameRows(singles, full))
        assertEquals(0.5 * 2 * CourtDetect.DW, det.widthIn(half, full), 0.01)
        assertEquals(2 * CourtDetect.SW, det.widthIn(singles, full), 0.01)
        assertTrue(det.partOf(half, full, sHalf, sFull))
        assertFalse(det.partOf(full, half, sFull, sHalf))
        // even with no side-line support for the singles fit, it is not a part
        assertFalse(det.partOf(singles, full, 0.0, sFull))
        // a court of another place (not the same rows) is not a part
        val shifted = CourtDetect.homography4(DoubleArray(8) { m1001[it] + if (it % 2 == 1) 40.0 else 0.0 }, CourtDetect.COURT4)!!
        assertFalse(det.sameRows(half, shifted))
        assertFalse(det.partOf(half, shifted, sHalf, sFull))
    }

    @Test
    fun `plan b follows a camera move and gives lost rows when there is no court`() {
        val moved = DoubleArray(8) { m1001[it] + if (it % 2 == 0) 14.0 else 6.0 }
        val pics = mapOf(100 to picture(m1001), 130 to picture(moved, seed = 8))
        val track = CourtTrack(CourtDetect(w, h), 200) { s -> pics[if (s < 115) 100 else 130] }
        assertTrue(track.startAt(listOf(100, 130)))
        val a = track.rowAt(100, 130, pics[100])
        assertTrue(a.ok)
        assertTrue(maxErr(a.corners, m1001) < 3.0, "row 100: ${maxErr(a.corners, m1001)} px")
        val b = track.rowAt(130, 200, pics[130])
        assertTrue(b.ok, "row 130: ${b.how}")
        assertTrue(maxErr(b.corners, moved) < 3.0, "row 130: ${maxErr(b.corners, moved)} px")
        assertFalse(track.rowAt(150, 200, null).ok)

        val none = CourtTrack(CourtDetect(w, h), 200) { picture(null) }
        assertFalse(none.startAt(listOf(100)))
        assertEquals("lost", none.rowAt(100, 200, picture(null)).how)
    }

    @Test
    fun `a scan of one picture follows a camera move and is not trusted with no court`() {
        val moved = DoubleArray(8) { m1001[it] + if (it % 2 == 0) 14.0 else 6.0 }
        val track = CourtTrack(CourtDetect(w, h), 0) { null }
        val s = assertNotNull(track.scan(picture(moved, seed = 8), m1001))
        assertTrue(s.clear && maxErr(s.corners, moved) < 3.0)
        assertEquals(null, track.scan(picture(null), m1001))
    }

    /** S5, the user's Set 3: with no ok row, the clear fits of 3 rows that agree give the start; 2 rows do not. */
    @Test
    fun `the clear fits of 3 rows that agree give the start`() {
        val track = CourtTrack(CourtDetect(w, h), 200) { null }
        val near = DoubleArray(8) { m1001[it] + 2.0 }
        val other = DoubleArray(8) { m1001[it] + if (it % 2 == 0) 60.0 else 0.0 }
        val (row, c) = assertNotNull(track.agreed(listOf(Triple(0, m1001, 0.05), Triple(1, other, 0.01), Triple(2, near, 0.04), Triple(3, m1001, 0.06))))
        assertEquals(2, row)
        assertTrue(maxErr(c, near) < 1e-9)
        // the same row twice (its 9-picture and 1-picture fits) counts once
        assertEquals(null, track.agreed(listOf(Triple(0, m1001, 0.05), Triple(0, near, 0.04), Triple(2, other, 0.01), Triple(3, m1001, 0.06))))
    }

    @Test
    fun `the given court is the start when the detection finds none`() {
        val track = CourtTrack(CourtDetect(w, h), 200) { null }
        assertTrue(track.startAt(listOf(100), given = m1001))
        assertFalse(track.rowAt(100, 200, null).ok)
    }

    @Test
    fun `a project court in service corners becomes the COURT4 corners`() {
        val px = listOf(doubleArrayOf(m1001[0], m1001[1]), doubleArrayOf(m1001[2], m1001[3]), doubleArrayOf(m1001[6], m1001[7]),
            doubleArrayOf(m1001[4], m1001[5]))
        val c = assertNotNull(RoughServeStage.startCorners(RoughCourt(px, RoughServe.SERVICE_CORNERS)))
        assertTrue(maxErr(c, m1001) < 1e-6)
        val doublesPx = RoughServe.DOUBLES_CORNERS.map { p ->
            CourtDetect.project(CourtDetect.homography4(CourtDetect.COURT4, m1001)!!, p[0], p[1])
        }
        val c2 = assertNotNull(RoughServeStage.startCorners(RoughCourt(doublesPx, RoughServe.DOUBLES_CORNERS)))
        assertTrue(maxErr(c2, m1001) < 1e-3, "${maxErr(c2, m1001)}")
    }

    @Test
    fun `the distance is the OpenCV 3 x 3 chamfer`() {
        val n = 9
        val mask = BooleanArray(n * n)
        mask[4 * n + 4] = true
        val d = CourtImage.distance(mask, n, n)
        assertEquals(0f, d[4 * n + 4])
        assertEquals(0.955f, d[4 * n + 5], 1e-3f)
        assertEquals(1.3693f, d[5 * n + 5], 1e-3f)
        assertEquals(0.955f + 1.3693f, d[5 * n + 6], 1e-3f)
    }

    @Test
    fun `hough finds one segment on a straight line`() {
        val n = 200
        val mask = BooleanArray(n * n)
        for (x in 20 until 180) mask[100 * n + x] = true
        val segs = CourtImage.houghP(mask, n, n, (Math.PI / 180).toFloat(), 30, 50, 10)
        assertTrue(segs.isNotEmpty())
        val s = segs.maxBy { hypot((it[2] - it[0]).toDouble(), (it[3] - it[1]).toDouble()) }
        assertTrue(s[1] == 100 && s[3] == 100 && minOf(s[0], s[2]) <= 25 && maxOf(s[0], s[2]) >= 174, s.toList().toString())
    }

    @Test
    fun `powell and nelder-mead find the minimum of a bowl`() {
        val f = { x: DoubleArray -> (x[0] - 3) * (x[0] - 3) + 2 * (x[1] + 1) * (x[1] + 1) + 0.5 * x[0] * x[1] }
        // the minimum of this bowl: 2 (x0 - 3) + 0.5 x1 = 0, 4 (x1 + 1) + 0.5 x0 = 0, so x0 = 3 - 0.25 x1, 3.875 x1 = -5.5
        val x1 = -5.5 / 3.875
        val x0 = 3 - 0.25 * x1
        val p = CourtMinimize.powell(f, doubleArrayOf(0.0, 0.0), 1e-6, 1e-10, 2000)
        assertEquals(x0, p.x[0], 1e-3); assertEquals(x1, p.x[1], 1e-3)
        val m = CourtMinimize.nelderMead(f, doubleArrayOf(0.0, 0.0), 1e-6, 1e-10, 2000)
        assertEquals(x0, m.x[0], 1e-3); assertEquals(x1, m.x[1], 1e-3)
    }

    @Test
    fun `the first right vector has the sign of the numpy SVD`() {
        fun check(c0: String, c1: String, v0: Double, v1: Double) {
            val a = c0.split(",").map { it.toDouble() }.toDoubleArray()
            val b = c1.split(",").map { it.toDouble() }.toDoubleArray()
            val v = Lapack.firstRightVector(a, b)
            assertEquals(v0, v[0], 1e-3); assertEquals(v1, v[1], 1e-3)
        }
        check("2.0368,1.9913,3.7161,-0.6109,2.0937,1.0853,-1.2094", "0.4510,-1.7101,1.4192,-1.9076,-0.0309,-0.5851,-3.1304",
            -0.8927702197628247, -0.45051230250087265)
        check("1.5672,-0.2392,6.3991,0.0237,1.8436,3.9327,0.0135", "-1.2690,-4.6328,4.2635,-1.2072,-1.0789,0.8356,-2.7813",
            -0.7676038964394236, -0.6409245339125461)
    }
}
