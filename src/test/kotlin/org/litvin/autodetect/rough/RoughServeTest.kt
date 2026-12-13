package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoughServeTest {

    /**
     * A standing person: the box x1..x2, y1..y2; the shoulders at 30 % of the height, the hips at 55 %; the wrists at
     * [wristUp] torso lengths above the shoulders (0: at the shoulders).
     */
    private fun person(x1: Float, y1: Float, x2: Float, y2: Float, wristUp: Double = -1.0, score: Float = 0.8f): RoughPose.Person {
        val kp = FloatArray(51) { 0f }
        val cx = (x1 + x2) / 2
        val h = y2 - y1
        fun set(i: Int, x: Float, y: Float) { kp[3 * i] = x; kp[3 * i + 1] = y; kp[3 * i + 2] = 0.9f }
        val sh = y1 + 0.3f * h
        val hip = y1 + 0.55f * h
        set(5, cx - 5, sh); set(6, cx + 5, sh); set(11, cx - 4, hip); set(12, cx + 4, hip)
        val wy = (sh - wristUp * (hip - sh)).toFloat()
        set(9, cx - 8, wy); set(10, cx + 8, sh + 0.1f * h)
        return RoughPose.Person(x1, y1, x2, y2, score, kp)
    }

    @Test
    fun `wrist up is in torso lengths above the shoulders`() {
        assertEquals(1.0, RoughServe.wristUp(person(0f, 0f, 100f, 400f, wristUp = 1.0)), 0.02)
        val hidden = person(0f, 0f, 100f, 400f).let { p -> RoughPose.Person(p.x1, p.y1, p.x2, p.y2, p.score, p.kp.copyOf().also { it[3 * 11 + 2] = 0.1f }) }
        assertTrue(RoughServe.wristUp(hidden).isNaN())
    }

    @Test
    fun `near and far player of a singles picture`() {
        val near = person(1100f, 600f, 1250f, 1060f)
        val far = person(900f, 300f, 940f, 400f)
        val side = person(1800f, 300f, 1840f, 400f)
        val (n, f) = RoughServe.nearFar(listOf(side, far, near), 1920, 1080)
        assertEquals(near, n)
        assertEquals(far, f)
        assertEquals(null to null, RoughServe.nearFar(listOf(person(100f, 900f, 150f, 1000f)), 1920, 1080))
    }

    @Test
    fun `singles end from the raised wrist and side from the diagonal`() {
        fun frames(nearUp: Double, farUp: Double, nearX: Float) = RoughServe.WINDOW.map { ds ->
            RoughServe.Frame(ds, listOf(person(nearX, 600f, nearX + 150f, 1060f, if (ds == 1) nearUp else -1.0),
                person(900f, 300f, 940f, 400f, if (ds == 1) farUp else -1.0)))
        }
        assertEquals(RoughServe.Serve(true, "deuce"), RoughServe.singles(frames(1.0, -1.0, 1100f), 1920, 1080))
        assertEquals(RoughServe.Serve(true, "ad"), RoughServe.singles(frames(1.0, -1.0, 600f), 1920, 1080))
        // a far server: the near player (the receiver) stands left of the far player, so the serve is from the ad side
        assertEquals(RoughServe.Serve(false, "ad"), RoughServe.singles(frames(-1.0, 1.2, 600f), 1920, 1080))
        // no raised wrist: nothing known; the near and far player at the same x: no side
        assertEquals(RoughServe.Serve(null, null), RoughServe.singles(frames(0.2, 0.1, 1100f), 1920, 1080))
        assertNull(RoughServe.singles(frames(1.0, -1.0, 850f), 1920, 1080).side)
    }

    @Test
    fun `doubles server x from the court`() {
        // a picture that is the court itself: the feet at (1000 + 100 x, 1500 + 100 y) px for the court point (x, y) m
        val toCourt = { px: Double, py: Double -> doubleArrayOf((px - 1000) / 100, (py - 1500) / 100) }
        fun at(x: Double, y: Double, up: Double = -1.0): RoughPose.Person {
            val fx = (1000 + 100 * x).toFloat()
            val fy = (1500 + 100 * y).toFloat()
            return person(fx - 20, fy - 180, fx + 20, fy, up)
        }
        // the near server at x 1 m (deuce), a static person behind the near baseline, the receiver and a net player
        val frames = RoughServe.WINDOW.map { ds ->
            RoughServe.Frame(ds, listOf(at(1.0, -12.0, if (ds == 0) 1.0 else -1.0), at(-4.8, -13.0), at(-2.0, 11.8), at(2.0, 5.0)))
        }
        val s = RoughServe.doubles(frames, toCourt)
        assertEquals(true, s.near)
        assertEquals("deuce", s.side)
        assertEquals(1.0, s.spotX!!, 0.05)
        // the far server at x 1 m stands on the ad side (deuce is x < 0 for the far end)
        val far = RoughServe.WINDOW.map { ds -> RoughServe.Frame(ds, listOf(at(1.0, 11.9, if (ds == 1) 1.0 else -1.0), at(-2.0, -12.0))) }
        assertEquals(RoughServe.Serve(false, "ad", 1.0), RoughServe.doubles(far, toCourt))
        // no person 9 m or more from the net raises a wrist: nothing known
        val none = RoughServe.WINDOW.map { ds -> RoughServe.Frame(ds, listOf(at(1.0, 5.0, 1.0), at(-2.0, -12.0))) }
        assertEquals(RoughServe.Serve(null, null), RoughServe.doubles(none, toCourt))
    }

    @Test
    fun `fault rule removes the earlier row of a same-side pair`() {
        val a = RoughServe.Serve(true, "deuce", 1.0)
        val b = RoughServe.Serve(true, "ad", -1.0)
        val starts = doubleArrayOf(0.0, 20.0, 40.0, 100.0)
        val ends = doubleArrayOf(8.0, 30.0, 50.0, 110.0)
        assertEquals(setOf(0), RoughServe.faultRows(starts, ends, listOf(a, a, b, b), sameSpot = false))
        // the next row starts more than 15 s after: no removal
        assertEquals(emptySet(), RoughServe.faultRows(doubleArrayOf(0.0, 24.0), doubleArrayOf(8.0, 30.0), listOf(a, a), false))
        // doubles: the two servers 2 m apart are not the same server
        assertEquals(emptySet(), RoughServe.faultRows(starts, ends, listOf(a, a.copy(spotX = 3.0), b, b), sameSpot = true))
        assertEquals(setOf(0), RoughServe.faultRows(starts, ends, listOf(a, a.copy(spotX = 1.6), b, b), sameSpot = true))
        // a row that is not sure does not count
        assertEquals(emptySet(), RoughServe.faultRows(starts, ends, listOf(a, a.copy(side = null), b, b.copy(near = null)), false))
    }

    @Test
    fun `court map of the 4 corners`() {
        val corners = listOf(doubleArrayOf(300.0, 1000.0), doubleArrayOf(1620.0, 1000.0), doubleArrayOf(1300.0, 300.0), doubleArrayOf(620.0, 300.0))
        val m = RoughServe.courtMap(corners, RoughServe.DOUBLES_CORNERS)
        val nl = m(300.0, 1000.0)
        assertEquals(-5.485, nl[0], 1e-6)
        assertEquals(-11.885, nl[1], 1e-6)
        val fr = m(1300.0, 300.0)
        assertEquals(5.485, fr[0], 1e-6)
        assertEquals(11.885, fr[1], 1e-6)
        val mid = m(960.0, 650.0)
        assertTrue(abs(mid[0]) < 0.01)
        // the service corners: the same map from the 4 points that the doubles map gives for them
        val inv = RoughServe.SERVICE_CORNERS.map { c -> findPixel(m, c) }
        val m2 = RoughServe.courtMap(inv)
        val p = m2(700.0, 800.0)
        val q = m(700.0, 800.0)
        assertEquals(q[0], p[0], 1e-6)
        assertEquals(q[1], p[1], 1e-6)
    }

    /** The pixel that [m] maps to the court point [c] (Newton steps on the 2 x 2 system). */
    private fun findPixel(m: (Double, Double) -> DoubleArray, c: DoubleArray): DoubleArray {
        var x = 960.0
        var y = 600.0
        repeat(50) {
            val f = m(x, y)
            val fx = m(x + 1e-3, y)
            val fy = m(x, y + 1e-3)
            val a = (fx[0] - f[0]) / 1e-3; val b = (fy[0] - f[0]) / 1e-3
            val cc = (fx[1] - f[1]) / 1e-3; val d = (fy[1] - f[1]) / 1e-3
            val e0 = c[0] - f[0]; val e1 = c[1] - f[1]
            val det = a * d - b * cc
            x += (d * e0 - b * e1) / det
            y += (a * e1 - cc * e0) / det
        }
        return doubleArrayOf(x, y)
    }

    @Test
    fun `median as numpy`() {
        assertEquals(2.0, RoughServe.median(listOf(3.0, 1.0, 2.0)))
        assertEquals(2.5, RoughServe.median(listOf(4.0, 1.0, 2.0, 3.0)))
    }
}
