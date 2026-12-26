package org.litvin.autodetect.rough

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoughServePlaceTest {

    /** The service-line corners of a real picture (Yana's match, 9:28; 1920 x 1080). */
    private val court = doubleArrayOf(471.0, 555.3, 1415.4, 563.7, 679.2, 375.8, 1189.4, 381.1)

    private fun scan(c: DoubleArray, clear: Boolean = true) = CourtTrack.Scan(c, clear)

    private fun shifted(dy: Double) = DoubleArray(8) { court[it] + if (it % 2 == 1) dy else 0.0 }

    /** The picture point of the court point ([x], [y]) in m on [c]. */
    private fun pixel(x: Double, y: Double, c: DoubleArray = court): DoubleArray {
        val m = RoughServe.homography(RoughServe.SERVICE_CORNERS,
            listOf(doubleArrayOf(c[0], c[1]), doubleArrayOf(c[2], c[3]), doubleArrayOf(c[6], c[7]), doubleArrayOf(c[4], c[5])))
        val w = m[6] * x + m[7] * y + 1
        return doubleArrayOf((m[0] * x + m[1] * y + m[2]) / w, (m[3] * x + m[4] * y + m[5]) / w)
    }

    /** A player with both ankles at the picture point [at]; [bottom]: the bottom of the box. */
    private fun person(at: DoubleArray, conf: Float = 0.9f, bottom: Double = at[1]): RoughPose.Person {
        val kp = FloatArray(51)
        for (i in listOf(15, 16)) { kp[3 * i] = at[0].toFloat(); kp[3 * i + 1] = at[1].toFloat(); kp[3 * i + 2] = conf }
        return RoughPose.Person(at[0].toFloat() - 40, at[1].toFloat() - 200, at[0].toFloat() + 40, bottom.toFloat(), 0.8f, kp)
    }

    /** 4 pictures each second from 8 s to 12 s of a player at ([x], [y]) before the toss at 10 s, and at [after] from then on. */
    private fun pics(near: Boolean, x: Double, y: Double, conf: Float = 0.9f, after: Pair<Double, Double> = x to y) = (0..16).map {
        val t = 8 + it / 4.0
        val p = person(if (t <= 10.0) pixel(x, y) else pixel(after.first, after.second), conf)
        RoughServeDense.Pic(t, p.takeIf { near }, p.takeIf { !near })
    }

    private fun outside(near: Boolean, x: Double, y: Double, courts: List<DoubleArray> = listOf(court, court), conf: Float = 0.9f, h: Int = 1080,
                        after: Pair<Double, Double> = x to y) = RoughServePlace.outside(pics(near, x, y, conf, after), near, 10.0, h, courts)

    @Test
    fun `a server behind the baseline or a little inside it stays, at each end`() {
        assertFalse(outside(true, 1.0, -12.2, h = 2000))
        assertFalse(outside(true, -3.1, -10.6, h = 2000))
        assertFalse(outside(false, 1.0, 13.5))
        assertFalse(outside(false, -3.1, 10.1))
        // a far court from a low camera puts a server on the baseline up to 2.0 m inside it
        assertFalse(outside(false, 1.0, 9.3))
    }

    @Test
    fun `a player inside the court, at the net or at the side is outside`() {
        assertTrue(outside(true, 1.0, -10.0, h = 2000))
        assertTrue(outside(true, 1.0, -2.0))
        assertTrue(outside(true, 6.8, -4.0))
        assertTrue(outside(true, 5.4, -12.2, h = 2000))
        assertTrue(outside(false, 1.0, 8.5))
        assertTrue(outside(false, 1.0, 1.0))
        assertTrue(outside(false, 6.0, 12.5))
    }

    @Test
    fun `the step into the court after the toss does not count`() {
        assertFalse(outside(true, 1.0, -12.2, h = 2000, after = 1.0 to -9.0))
    }

    @Test
    fun `not sure keeps the toss, no court, no visible feet, feet at the bottom of the picture`() {
        assertFalse(outside(true, 1.0, -2.0, courts = emptyList()))
        assertFalse(outside(true, 1.0, -2.0, conf = 0.2f))
        assertFalse(outside(true, 1.0, -2.0, h = pixel(1.0, -2.0)[1].toInt() + 5))
        // one picture with feet only
        assertFalse(RoughServePlace.outside(pics(true, 1.0, -2.0).filter { it.t == 10.0 }, true, 10.0, 1080, listOf(court)))
        // the player of the other end does not count
        assertFalse(RoughServePlace.outside(pics(false, 1.0, 1.0), true, 10.0, 1080, listOf(court)))
    }

    @Test
    fun `a near player who is cut off at the bottom of the picture is not outside`() {
        // the pose model puts the ankles of a cut-off player too high: they look 4 m inside the baseline
        val p = person(pixel(1.0, -8.0), bottom = 1079.0)
        val pics = (0..8).map { RoughServeDense.Pic(8 + it / 4.0, p, null) }
        assertFalse(RoughServePlace.outside(pics, true, 10.0, 1080, listOf(court)))
        assertTrue(RoughServePlace.outside(pics.map { RoughServeDense.Pic(it.t, person(pixel(1.0, -8.0)), null) }, true, 10.0, 1080, listOf(court)))
    }

    @Test
    fun `a large far server in the near slot is judged at the far baseline`() {
        assertFalse(RoughServePlace.outside(true, 1.0, 12.5))
        assertTrue(RoughServePlace.outside(true, 1.0, 3.0))
    }

    @Test
    fun `the courts are doubtful when 6 or more tosses and more than half are outside`() {
        assertTrue(RoughServePlace.doubtful(List(6) { true } + List(5) { false }))
        assertFalse(RoughServePlace.doubtful(List(6) { true } + List(6) { false }))
        assertFalse(RoughServePlace.doubtful(List(5) { true }))
    }

    @Test
    fun `the toss stays when one of the 2 courts has the player in the serve place`() {
        val at = 1.0 to 8.5
        assertTrue(outside(false, at.first, at.second))
        // the court of the next clip is lower in the picture: the same feet are nearer to its baseline
        assertFalse(outside(false, at.first, at.second, courts = listOf(court, shifted(15.0))))
    }

    @Test
    fun `a far player near or over the horizon of the court plane is not outside`() {
        assertFalse(RoughServePlace.outside(false, 9.0, 60.0))
        assertFalse(RoughServePlace.outside(false, 9.0, -300.0))
    }

    @Test
    fun `the court nearest in time is that of the clip, not the first one`() {
        val c = listOf(RoughServePlace.CourtAt(10.0, court), RoughServePlace.CourtAt(100.0, shifted(20.0)))
        assertContentEquals(court, RoughServePlace.nearest(c, 40.0))
        assertContentEquals(shifted(20.0), RoughServePlace.nearest(c, 70.0))
        assertNull(RoughServePlace.nearest(emptyList(), 70.0))
    }

    @Test
    fun `the courts around a toss are those of the clip before and the clip after`() {
        val c = listOf(RoughServePlace.CourtAt(10.0, shifted(-9.0)), RoughServePlace.CourtAt(50.0, court), RoughServePlace.CourtAt(100.0, shifted(20.0)))
        assertEquals(listOf(court.toList(), shifted(20.0).toList()), RoughServePlace.around(c, 70.0, true, 1920).map { it.toList() })
        // the camera moved between the 2 clips
        assertTrue(RoughServePlace.around(listOf(c[1], RoughServePlace.CourtAt(100.0, shifted(31.0))), 70.0, true, 1920).isEmpty())
        // the limit is for a picture 1920 px wide
        assertTrue(RoughServePlace.around(c, 70.0, true, 960).isEmpty())
        // a clip on one side only: up to 120 s, and not for the far player
        assertTrue(RoughServePlace.around(c, 220.0, false, 1920).isEmpty())
        assertEquals(2, RoughServePlace.around(c, 70.0, false, 1920).size)
        assertEquals(1, RoughServePlace.around(c, 220.0, true, 1920).size)
        assertTrue(RoughServePlace.around(c, 221.0, true, 1920).isEmpty())
        assertTrue(RoughServePlace.around(emptyList(), 70.0, true, 1920).isEmpty())
    }

    @Test
    fun `the court of the toss picture decides when it is near the court of a clip`() {
        fun lists(l: List<DoubleArray>) = l.map { it.toList() }
        val c = listOf(RoughServePlace.CourtAt(50.0, court), RoughServePlace.CourtAt(100.0, shifted(20.0)))
        assertEquals(listOf(shifted(8.0).toList()), lists(RoughServePlace.withScan(c, 70.0, false, 1920, scan(shifted(8.0)))))
        // no scan: the courts of the 2 clips
        assertEquals(lists(RoughServePlace.around(c, 70.0, false, 1920)), lists(RoughServePlace.withScan(c, 70.0, false, 1920, null)))
        // the camera moved between the 2 clips, or a clip on one side only: the scan decides, also for the far player
        val moved = listOf(c[0], RoughServePlace.CourtAt(100.0, shifted(60.0)))
        assertEquals(listOf(shifted(55.0).toList()), lists(RoughServePlace.withScan(moved, 70.0, false, 1920, scan(shifted(55.0)))))
        assertEquals(listOf(shifted(25.0).toList()), lists(RoughServePlace.withScan(c, 400.0, false, 1920, scan(shifted(25.0)))))
    }

    @Test
    fun `a scan far from the courts of both clips does not drop a toss alone`() {
        val c = listOf(RoughServePlace.CourtAt(50.0, court), RoughServePlace.CourtAt(100.0, court))
        val wrong = shifted(-40.0)
        assertEquals(3, RoughServePlace.withScan(c, 70.0, false, 1920, scan(wrong)).size)
        // a far server behind the baseline: inside the court on the wrong scan only
        assertTrue(outside(false, 1.0, 12.2, courts = listOf(wrong)))
        assertFalse(outside(false, 1.0, 12.2, courts = RoughServePlace.withScan(c, 70.0, false, 1920, scan(wrong))))
        // the 2 clips do not agree, so nothing judges
        val moved = listOf(c[0], RoughServePlace.CourtAt(100.0, shifted(60.0)))
        assertTrue(RoughServePlace.withScan(moved, 70.0, false, 1920, scan(wrong)).isEmpty())
    }

    @Test
    fun `a scan with no clear lines does not drop a toss alone, also near the court of a clip`() {
        val c = listOf(RoughServePlace.CourtAt(50.0, court), RoughServePlace.CourtAt(100.0, court))
        // 28 px at the far baseline are more than 3 m: this wrong court alone drops a real far server
        val wrong = shifted(-28.0)
        assertTrue(outside(false, 1.0, 12.2, courts = RoughServePlace.withScan(c, 70.0, false, 1920, scan(wrong))))
        assertFalse(outside(false, 1.0, 12.2, courts = RoughServePlace.withScan(c, 70.0, false, 1920, scan(wrong, clear = false))))
        // a far player with a clip on one side only: no clear scan, nothing judges
        assertTrue(RoughServePlace.withScan(c, 400.0, false, 1920, scan(wrong, clear = false)).isEmpty())
    }
}
