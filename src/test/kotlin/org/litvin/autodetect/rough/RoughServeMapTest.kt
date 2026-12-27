package org.litvin.autodetect.rough

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoughServeMapTest {

    /** The service-line corners of a real picture (Yana's match, 9:28; 1920 x 1080). */
    private val court = doubleArrayOf(471.0, 555.3, 1415.4, 563.7, 679.2, 375.8, 1189.4, 381.1)
    private val h = 1080

    private fun map(m: DoubleArray, x: Double, y: Double): DoubleArray {
        val w = m[6] * x + m[7] * y + 1
        return doubleArrayOf((m[0] * x + m[1] * y + m[2]) / w, (m[3] * x + m[4] * y + m[5]) / w)
    }

    /** The picture point of the court point ([x], [y]) in m on the true court. */
    private fun pixel(x: Double, y: Double): DoubleArray = map(RoughServe.homography(RoughServe.SERVICE_CORNERS,
        listOf(doubleArrayOf(court[0], court[1]), doubleArrayOf(court[2], court[3]), doubleArrayOf(court[6], court[7]), doubleArrayOf(court[4], court[5]))), x, y)

    /** A wrong court: a player on the near (far) baseline looks [near] ([far]) m inside the court. */
    private fun wrong(near: Double = 0.0, far: Double = 0.0): DoubleArray {
        val l = RoughServe.DOUBLES_HALF_L
        fun lines(n: Double, f: Double) = listOf(doubleArrayOf(-4.0, -n), doubleArrayOf(4.0, -n), doubleArrayOf(4.0, f), doubleArrayOf(-4.0, f))
        val toTrue = RoughServe.homography(lines(l - near, l - far), lines(l, l))
        return (0 until 4).flatMap { i -> map(toTrue, CourtDetect.COURT4[2 * i], CourtDetect.COURT4[2 * i + 1]).let { pixel(it[0], it[1]) }.toList() }.toDoubleArray()
    }

    /** A player of 1.8 m at the court point ([x], [y]), moved [dy] px down in the picture. */
    private fun person(x: Double, y: Double, dy: Double = 0.0, up: Boolean = false): RoughPose.Person {
        val at = pixel(x, y)
        val tall = 1.8 * (pixel(x + 1, y)[0] - at[0])
        val feet = at[1] + dy
        val kp = FloatArray(51)
        fun set(i: Int, px: Double, py: Double) { kp[3 * i] = px.toFloat(); kp[3 * i + 1] = py.toFloat(); kp[3 * i + 2] = 0.9f }
        val sh = feet - 0.8 * tall
        val hip = feet - 0.5 * tall
        for (i in listOf(5, 6)) set(i, at[0], sh)
        for (i in listOf(11, 12)) set(i, at[0], hip)
        for (i in listOf(9, 10)) set(i, at[0], if (up) sh - (hip - sh) else hip)
        for (i in listOf(15, 16)) set(i, at[0], feet)
        return RoughPose.Person((at[0] - tall / 6).toFloat(), (feet - tall).toFloat(), (at[0] + tall / 6).toFloat(), feet.toFloat(), 0.8f, kp)
    }

    /** The servers of clips at [times] at one end: 1.5 m behind the far line or 0.1 m behind the near one, on the 2 sides. */
    private fun servers(near: Boolean, times: List<Double>, dy: Double = 0.0) = times.mapIndexed { i, t ->
        val p = person(if (i % 2 == 0) 1.2 else -1.2, (if (near) -12.0 else 13.4) + 0.1 * (i % 3), dy)
        val f = RoughServePlace.feet(p, h)!!
        RoughServeMap.Server(t, near, f[0], f[1], p.y2.toDouble(), p.height.toDouble())
    }

    private val before = listOf(100.0, 130.0, 160.0, 190.0, 220.0)
    private val after = listOf(340.0, 370.0, 400.0, 430.0, 460.0)
    private val toss = 280.0

    private fun pics(near: Boolean, x: Double, y: Double, dy: Double = 0.0) = (0..8).map {
        val p = person(x, y, dy)
        RoughServeDense.Pic(toss - 2 + it / 4.0, p.takeIf { near }, p.takeIf { !near })
    }

    private fun byCourt(near: Boolean, x: Double, y: Double, courts: List<DoubleArray>, dy: Double = 0.0) =
        RoughServePlace.outside(pics(near, x, y, dy), near, toss, h, courts)

    /** The place rule of the deep search for a player at ([x], [y]): the [servers] and the court rule on [courts]. */
    private fun outside(servers: List<RoughServeMap.Server>, near: Boolean, x: Double, y: Double, courts: List<DoubleArray> = listOf(court), dy: Double = 0.0) =
        RoughServeMap.outside(servers, toss, near, RoughServePlace.feetBefore(pics(near, x, y, dy), near, toss, h)) { byCourt(near, x, y, courts, dy) }

    /** The court [c] in a picture that moved [dy] px down. */
    private fun moved(c: DoubleArray, dy: Double) = DoubleArray(8) { c[it] + if (it % 2 == 1) dy else 0.0 }

    @Test
    fun `a player inside the court is outside the serve place, a server is not`() {
        for (near in listOf(true, false)) {
            val s = servers(near, before + after)
            assertTrue(outside(s, near, 1.0, if (near) -6.0 else 5.0))
            assertFalse(outside(s, near, 1.0, if (near) -12.0 else 13.4))
            // behind the line there is no limit
            assertFalse(outside(s, near, 1.0, if (near) -13.5 else 17.0))
        }
        // the servers of the other end do not count
        assertFalse(outside(servers(true, before + after), false, 1.0, 5.0))
    }

    @Test
    fun `the court, the servers before and the servers after must all agree`() {
        val s = servers(false, before + after)
        assertTrue(outside(s, false, 1.0, 5.0))
        // the court says that the place is right
        assertFalse(outside(s, false, 1.0, 5.0, courts = listOf(wrong(far = -9.0))))
        assertFalse(outside(s, false, 1.0, 5.0, courts = emptyList()))
        // the servers of one side stand at the place of the toss
        val move = pixel(1.0, 5.0)[1] - pixel(1.0, 13.4)[1]
        assertFalse(outside(servers(false, before, move) + servers(false, after), false, 1.0, 5.0))
        assertFalse(outside(servers(false, before) + servers(false, after, move), false, 1.0, 5.0))
    }

    @Test
    fun `the court is not asked when the servers keep the toss`() {
        val feet = RoughServePlace.feetBefore(pics(false, 1.0, 13.4), false, toss, h)
        assertFalse(RoughServeMap.outside(servers(false, before + after), toss, false, feet) { error("no scan is necessary") })
    }

    @Test
    fun `too few servers remove nothing`() {
        fun out(b: Int, a: Int) = outside(servers(false, before.takeLast(b)) + servers(false, after.take(a)), false, 1.0, 5.0)
        assertFalse(out(0, 0))
        assertFalse(out(2, 2))
        // one side only needs 5
        assertFalse(out(4, 2))
        assertFalse(out(0, 4))
        assertTrue(out(5, 2))
        assertTrue(out(0, 5))
        // two sides need 3 each
        assertTrue(out(3, 3))
        // a clip within 15 s of the toss can be the same serve
        assertFalse(outside(servers(false, listOf(266.0, 270.0, 274.0, 286.0, 290.0, 294.0)), false, 1.0, 5.0))
        // fewer than 2 pictures with feet
        assertFalse(RoughServeMap.outside(servers(false, before + after), toss, false, listOf(pixel(1.0, 5.0))) { true })
    }

    @Test
    fun `a wrong far line of 6 m or a wrong near line of 2 m drops no server`() {
        for ((near, c) in listOf(false to wrong(far = 6.0), true to wrong(near = 2.0))) {
            val y = if (near) -11.9 else 13.4
            assertTrue(byCourt(near, 1.0, y, listOf(c)), "the court alone drops the server")
            val s = servers(near, before + after)
            assertFalse(outside(s, near, 1.0, y, courts = listOf(c)))
            // a player in the middle of the court still goes
            assertTrue(outside(s, near, 1.0, if (near) -6.0 else 5.0, courts = listOf(c)))
        }
    }

    @Test
    fun `a court that is wrong in 20 percent of the clips drops no server`() {
        val bad = wrong(near = 2.0)
        val clips = (before + after).mapIndexed { i, t -> RoughServePlace.CourtAt(t, if (i % 5 == 4) bad else court) }
        // the clip before the toss has the wrong court, and the scan of the picture repeats it
        val courts = RoughServePlace.withScan(clips, toss, true, 1920, CourtTrack.Scan(bad, true))
        assertTrue(byCourt(true, 1.0, -11.9, courts), "the court alone drops the server")
        assertFalse(outside(servers(true, before + after), true, 1.0, -11.9, courts))
    }

    @Test
    fun `a camera move between two groups of servers drops no server on each side of the move`() {
        val c = wrong(far = 6.0)
        // the picture moves 50 px up or down between the clips before and the clips after the toss
        for (move in listOf(50.0, -50.0)) {
            val s = servers(false, before) + servers(false, after, move)
            for (dy in listOf(0.0, move)) {
                // the wrong court moves with the picture (a scan)
                val now = listOf(moved(c, dy))
                assertTrue(byCourt(false, 1.0, 13.4, now, dy), "the court alone drops the server")
                assertFalse(outside(s, false, 1.0, 13.4, now, dy))
            }
            // the servers of one side alone are not sufficient: a server 50 px lower looks inside the court for them
            if (move > 0) assertTrue(outside(servers(false, before), false, 1.0, 13.4, listOf(moved(c, move)), move))
        }
    }

    @Test
    fun `servers that form no line judge nothing`() {
        val s = servers(false, before + after).mapIndexed { i, it -> it.copy(y = it.y + (i % 3 - 1) * 40.0) }
        assertFalse(outside(s, false, 1.0, 5.0))
    }

    @Test
    fun `the far player is the person nearest to the far servers, else the person in the middle`() {
        val near = person(-1.0, -9.0)
        val server = person(1.8, 13.4)
        val spectator = person(0.1, 19.0)
        val atNet = person(0.6, 3.0)
        val people = listOf(spectator, atNet, server, near)
        fun far(s: List<RoughServeMap.Server>) = RoughServe.nearFar(people, 1920, h, RoughServeMap.farDistance(s, toss)).second
        assertEquals(server, far(servers(false, before + after)))
        // fewer than 5 far servers: the rule of the middle
        val few = servers(false, before.take(4)) + servers(true, before + after)
        assertNull(RoughServeMap.farDistance(few, toss))
        assertEquals(RoughServe.nearFar(people, 1920, h).second, far(few))
        assertTrue(far(few) !== server)
    }

    @Test
    fun `the server of a sure clip has the feet from 1 s before the highest arm to it`() {
        // the far server raises the arm at the clip start and steps into the court after it
        fun frames(last: Double) = listOf(13.4, 13.4, last).mapIndexed { i, y ->
            RoughServe.Frame(i - 1, listOf(person(1.0, -9.0), person(-1.0, y, up = i == 1)))
        }
        val serve = RoughServe.singles(frames(10.0), 1920, h)
        assertEquals(RoughServe.Serve(false, "deuce"), serve)
        val s = assertNotNull(RoughServeMap.server(50.0, serve, frames(10.0), 1920, h))
        val p = person(-1.0, 13.4)
        assertEquals(RoughServeMap.Server(50.0, false, p.kp[45].toDouble(), p.kp[46].toDouble(), p.y2.toDouble(), p.height.toDouble()), s)
        assertNull(RoughServeMap.server(50.0, RoughServe.Serve(false, null), frames(10.0), 1920, h), "the read is not sure")
        // a near server whose box touches the bottom of the picture: the feet are not visible
        val cut = RoughServe.WINDOW.map { RoughServe.Frame(it, listOf(person(1.0, -9.0, up = true), person(-1.0, 13.4))) }
        val near = RoughServe.singles(cut, 1920, h)
        assertEquals(true, near.near)
        assertNotNull(RoughServeMap.server(50.0, near, cut, 1920, h))
        assertNull(RoughServeMap.server(50.0, near, cut, 1920, pixel(1.0, -9.0)[1].toInt() + 5))
    }
}
