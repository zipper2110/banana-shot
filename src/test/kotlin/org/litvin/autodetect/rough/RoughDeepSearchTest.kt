package org.litvin.autodetect.rough

import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoughDeepSearchTest {

    /** A standing person as in RoughServeDenseTest: the wrist [wristUp] torso lengths above the shoulders. */
    private fun person(x1: Float, y1: Float, x2: Float, y2: Float, wristUp: Double = -1.0, conf: Float = 0.9f): RoughPose.Person {
        val kp = FloatArray(51) { 0f }
        val cx = (x1 + x2) / 2
        val h = y2 - y1
        fun set(i: Int, x: Float, y: Float) { kp[3 * i] = x; kp[3 * i + 1] = y; kp[3 * i + 2] = conf }
        val sh = y1 + 0.3f * h
        val hip = y1 + 0.55f * h
        set(5, cx - 5, sh); set(6, cx + 5, sh); set(11, cx - 4, hip); set(12, cx + 4, hip)
        set(9, cx - 8, (sh - wristUp * (hip - sh)).toFloat()); set(10, cx + 8, sh + 0.1f * h)
        return RoughPose.Person(x1, y1, x2, y2, 0.8f, kp)
    }

    private fun file(startS: Double, seconds: Int, fps: Double = 30.0): RoughServeStage.FileRef {
        val frames = DoubleArray((seconds * fps).toInt()) { it / fps }
        val pictures = DoubleArray(seconds) { it + 0.5 }
        return RoughServeStage.FileRef(File("v$startS.mp4"), startS, seconds, RoughMedia.Probe(pictures, false, seconds, frames, 3840, 2160))
    }

    private fun row(start: Double, end: Double) = RoughRows.Row(start, end + RoughRows.END_SHIFT_S, 0.5)

    private fun input(rows: List<RoughRows.Row> = emptyList(), r1: List<ClosedFloatingPointRange<Double>> = emptyList(),
                      files: List<RoughServeStage.FileRef> = listOf(file(0.0, 200)), range: ClosedFloatingPointRange<Double>? = null,
                      serves: List<RoughServe.Serve>? = null, courts: List<DoubleArray?> = emptyList(), doubles: Boolean = false) =
        RoughDeepSearch.Input(files, rows, serves?.let { RoughServeStage.Output(it, emptySet(), 0, courts) }, r1, doubles, range)

    @Test
    fun `the gaps are the stretches of 4 s or more with no row in the range, with the R1 rows in them`() {
        val g = RoughDeepSearch.gaps(input(listOf(row(20.0, 30.0), row(33.0, 50.0), row(60.0, 70.0)), listOf(80.0..90.0), range = 10.0..100.0))
        // 10-20, (30-33 is short), 50-60, 70-100 (the R1 row 80-90 is read)
        assertEquals(listOf(10.0 to 20.0, 50.0 to 60.0, 70.0 to 100.0), g.map { it.t0 to it.t1 })
        assertTrue(g.all { it.file == 0 })
    }

    @Test
    fun `a gap over two files is cut at the file end and has the seconds of each file`() {
        val g = RoughDeepSearch.gaps(input(listOf(row(5.0, 90.0), row(130.0, 150.0)), files = listOf(file(0.0, 100), file(100.0, 100))))
        assertEquals(listOf(RoughDeepSearch.Gap(0, 0.0, 5.0), RoughDeepSearch.Gap(0, 90.0, 100.0), RoughDeepSearch.Gap(1, 0.0, 30.0),
            RoughDeepSearch.Gap(1, 50.0, 100.0)), g)
    }

    @Test
    fun `the gap edges use the whole-second row end`() {
        val g = RoughDeepSearch.gaps(input(listOf(row(20.0, 30.0)), range = 0.0..40.0))
        assertEquals(30.0, g[1].t0, 1e-9)
    }

    @Test
    fun `the dense plan reads 4 pictures each second from the first trigger - 1 s to the last + 2 s`() {
        val frames = DoubleArray(30 * 200) { it / 30.0 }
        val p = RoughDeepSearch.densePlan(frames, 100.0, 101.0)
        val times = p.sub.map { p.ten[it] }
        assertEquals(17, times.size)
        times.forEachIndexed { k, t -> assertTrue(abs(t - (99.0 + k * 0.25)) <= 0.05 + 1e-9, "picture $k at $t") }
        // the 10/s grid: the first trigger - 3 s to the last + 4 s
        assertEquals(97.0, p.ten.first(), 1e-9)
        assertEquals(105.0, p.ten.last(), 1e-9)
        // one anchor each whole second, and the anchors around the read pictures are read first
        assertEquals((97..105).map { it.toDouble() }, p.anchors.map { p.ten[it] })
        assertTrue(p.read.containsAll(p.sub))
        assertEquals((99..103).map { it.toDouble() }, p.read.map { p.ten[it] }.filter { abs(it - Math.round(it)) < 1e-9 })
    }

    @Test
    fun `a dense plan with no frames is empty`() {
        val p = RoughDeepSearch.densePlan(DoubleArray(0), 10.0, 12.0)
        assertTrue(p.sub.isEmpty() && p.read.isEmpty() && p.ten.isEmpty())
    }

    @Test
    fun `a trigger is a near wrist of 0_3 or more, or a far wrist of a far player of 60 px or more`() {
        assertTrue(RoughDeepSearch.isTrigger(person(1000f, 600f, 1150f, 1060f, 0.4), null))
        assertFalse(RoughDeepSearch.isTrigger(person(1000f, 600f, 1150f, 1060f, 0.2), null))
        assertFalse(RoughDeepSearch.isTrigger(null, person(900f, 300f, 940f, 350f, 1.0)))
        assertTrue(RoughDeepSearch.isTrigger(null, person(900f, 300f, 940f, 370f, 1.0)))
        assertFalse(RoughDeepSearch.isTrigger(null, null))
    }

    @Test
    fun `the keypoint center needs 4 keypoints with a score of 0_3 or more`() {
        val c = assertNotNull(RoughDeepSearch.kpCenter(person(100f, 100f, 200f, 300f)))
        assertEquals(150f, c[0], 1f)
        assertNull(RoughDeepSearch.kpCenter(person(100f, 100f, 200f, 300f, conf = 0.2f)))
    }

    private fun toss(t: Double, near: Boolean = true, side: String? = "deuce") = RoughDeepSearch.Toss(t, near, side, t - 0.5, t)
    private fun read(start: Double, end: Double, near: Boolean? = null, side: String? = null) =
        RoughDeepSearch.RowRead(start, end, if (near == null) null else RoughServe.Serve(near, side))

    @Test
    fun `a toss inside a row or less than 5 s before a row start is not a find`() {
        val (f, d) = RoughDeepSearch.decide(listOf(toss(12.0), toss(26.0), toss(40.0)), listOf(read(10.0, 15.0), read(30.0, 35.0)), emptyList())
        assertEquals(listOf(40.0), f.map { it.toss })
        assertEquals(listOf(12.0, 26.0), d.map { it.toss })
        assertTrue(d.all { it.why == RoughDeepSearch.Drop.EDGE })
    }

    @Test
    fun `a toss is a fault when the next row read has the same end and side 5 to 30 s later`() {
        val rows = listOf(read(60.0, 70.0, true, "deuce"))
        assertEquals(RoughDeepSearch.Drop.FAULT, RoughDeepSearch.decide(listOf(toss(50.0)), rows, emptyList()).second.single().why)
        // another side: a point
        assertEquals(1, RoughDeepSearch.decide(listOf(toss(50.0, side = "ad")), rows, emptyList()).first.size)
        // 31 s before: a point
        assertEquals(1, RoughDeepSearch.decide(listOf(toss(29.0)), rows, emptyList()).first.size)
    }

    @Test
    fun `a toss pair 12 to 30 s apart before the next row keeps the second toss`() {
        val (f, d) = RoughDeepSearch.decide(listOf(toss(100.0), toss(115.0)), listOf(read(200.0, 210.0)), emptyList())
        assertEquals(listOf(115.0), f.map { it.toss })
        assertEquals(RoughDeepSearch.Drop.FAULT, d.single().why)
    }

    @Test
    fun `a toss 5 to 12 s after a row start or a toss of the same end and side is a second serve`() {
        val (f, d) = RoughDeepSearch.decide(listOf(toss(108.0)), listOf(read(100.0, 104.0, true, "deuce")), emptyList())
        assertTrue(f.isEmpty())
        assertEquals(RoughDeepSearch.Drop.SECOND_SERVE, d.single().why)
        val (f2, d2) = RoughDeepSearch.decide(listOf(toss(100.0), toss(108.0)), emptyList(), emptyList())
        assertEquals(listOf(100.0), f2.map { it.toss })
        assertEquals(listOf(108.0), d2.map { it.toss })
    }

    @Test
    fun `a toss with no side stays as not sure and the R1 row after it is named`() {
        val (f, _) = RoughDeepSearch.decide(listOf(toss(50.0, side = null), toss(80.0)), emptyList(), listOf(20.0..30.0, 83.0..95.0))
        assertEquals(listOf(false, true), f.map { it.sure })
        assertEquals(listOf(null, 1), f.map { it.r1 })
    }

    @Test
    fun `a toss in an R1 row names that R1 row, also a toss after its start`() {
        val r1 = listOf(40.0..48.0, 80.0..86.0)
        val (f, _) = RoughDeepSearch.decide(listOf(toss(39.5), toss(60.0, side = "ad"), toss(82.0, near = false)), emptyList(), r1)
        assertEquals(listOf(0, null, 1), f.map { it.r1 })
    }

    @Test
    fun `a fault toss in an R1 row is no find and the R1 row is not dropped`() {
        // the next row read: same end and side 10 s later
        val (f, d) = RoughDeepSearch.decide(listOf(toss(41.0)), listOf(read(51.0, 60.0, true, "deuce")), listOf(40.0..48.0))
        assertTrue(f.isEmpty())
        assertEquals(RoughDeepSearch.Drop.FAULT, d.single().why)
    }

    @Test
    fun `two tosses in one R1 row give one serve and no second row`() {
        // a second serve of the same end and side 8 s later goes; another side stays and names the same R1 row
        val (f, d) = RoughDeepSearch.decide(listOf(toss(41.0), toss(49.0)), emptyList(), listOf(40.0..52.0))
        assertEquals(listOf(41.0), f.map { it.toss })
        assertEquals(RoughDeepSearch.Drop.SECOND_SERVE, d.single().why)
        val (f2, _) = RoughDeepSearch.decide(listOf(toss(41.0), toss(49.0, side = "ad")), emptyList(), listOf(40.0..52.0))
        assertEquals(listOf(0, 0), f2.map { it.r1 })
        val finds = RoughDeepStage.finds(RoughDeepSearch.Output(f2, emptyList(), 1, 10.0, 2, 0, 0, 0.0, 0.0, 0.0),
            emptyList(), listOf(40.0..52.0), 100.0)
        // the review: the first find gives its serve to the R1 row; the second is joined too, so it makes no row
        assertEquals(41.0, org.litvin.autodetect.DeepFinds.joined(finds, 40_000L, 52_000L)?.toss)
        assertNotNull(org.litvin.autodetect.DeepFinds.joined(listOf(finds[1]), 40_000L, 52_000L))
    }

    /** The finds and the drops of one toss at 100 s with one row [before] s later and its read. */
    private fun nearRow(near: Boolean, side: String?, before: Double, rowNear: Boolean? = null, rowSide: String? = null) =
        RoughDeepSearch.decide(listOf(toss(100.0, near, side)), listOf(read(100.0 + before, 100.0 + before + 8, rowNear, rowSide)), emptyList())

    @Test
    fun `a toss 5 to 12 s before a row with no side or a read of the other end is the first serve of the row`() {
        val cases = listOf(
            nearRow(false, null, 9.4, false, null),       // m1016 2378.6: no side
            nearRow(false, "ad", 6.9, true, "deuce"),     // m1016 1233.1: far, the row read near
            nearRow(true, "deuce", 10.8, false, "deuce"), // m1016 5115.2: near, the row read far
            nearRow(false, "deuce", 9.7, true, "deuce"),  // m1220 5775.3: far, the row read near
            nearRow(false, null, 5.0),                    // the window start
            nearRow(false, null, 12.0))                   // the window end
        for ((f, d) in cases) {
            assertTrue(f.isEmpty())
            assertEquals(RoughDeepSearch.Drop.NEAR_ROW, d.single().why)
        }
    }

    @Test
    fun `a toss before a row with no read or the same end and the other side stays a find`() {
        val cases = listOf(
            nearRow(false, "deuce", 8.1),                 // m1001 #25: the row has no read
            nearRow(false, "ad", 9.1),                    // m1015 #3: the row has no read
            nearRow(false, "ad", 10.0, false, "deuce"),   // m1016 #46: same end, other side
            nearRow(true, "ad", 11.4, true, "deuce"),     // m1220 #12: same end, other side
            nearRow(false, "deuce", 9.13, false, "ad"),   // m1220 #100: same end, other side
            nearRow(true, "deuce", 9.0, true, null),      // the row read is not sure
            nearRow(false, null, 12.5, true, "deuce"))    // after the window: no side, not sure
        for ((f, d) in cases) {
            assertEquals(listOf(100.0), f.map { it.toss })
            assertTrue(d.isEmpty())
        }
        assertEquals(RoughDeepSearch.Drop.EDGE, nearRow(false, null, 4.0).second.single().why)
    }

    @Test
    fun `each file has the trusted courts of its rows in time order`() {
        val a = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0)
        val b = doubleArrayOf(9.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0)
        val rows = listOf(row(10.0, 20.0), row(30.0, 40.0), row(50.0, 60.0), row(120.0, 130.0))
        for (doubles in listOf(false, true)) {
            val c = RoughDeepSearch.courtsOf(input(rows, files = listOf(file(0.0, 100), file(100.0, 100)), serves = List(4) { RoughServe.Serve(null, null) },
                courts = listOf(a, null, b, null), doubles = doubles))
            assertEquals(listOf(10.0, 50.0), c[0].map { it.t })
            assertContentEquals(a, c[0][0].corners)
            assertContentEquals(b, c[0][1].corners)
            assertTrue(c[1].isEmpty())
        }
        // no serve step: no court (the rule of the middle)
        assertTrue(RoughDeepSearch.courtsOf(input(rows)).all { it.isEmpty() })
    }

    @Test
    fun `each file has the servers of its rows, and doubles have none`() {
        fun server(t: Double) = RoughServeMap.Server(t, false, 900.0, 300.0, 302.0, 100.0)
        val times = listOf(10.0, 30.0, 50.0, 60.0, 70.0, 80.0, 120.0)
        fun of(doubles: Boolean, servers: List<RoughServeMap.Server?> = listOf<RoughServeMap.Server?>(null) + times.map { server(it) }) = RoughDeepSearch.Input(
            listOf(file(0.0, 100), file(100.0, 100)), emptyList(),
            RoughServeStage.Output(emptyList(), emptySet(), 0, doubles = doubles, servers = servers), emptyList(), doubles)
        assertEquals(listOf(times.dropLast(1), listOf(120.0)), RoughDeepSearch.serversOf(of(false)).map { l -> l.map { it.t } })
        assertNotNull(RoughServeMap.farDistance(RoughDeepSearch.serversOf(of(false))[0], 95.0))
        // doubles as before: the rule of the middle for the far player, and no toss is outside, also if servers were there
        val none = RoughDeepSearch.serversOf(of(true))
        assertTrue(none.size == 2 && none.all { it.isEmpty() })
        assertNull(RoughServeMap.farDistance(none[0], 95.0))
        assertFalse(RoughServeMap.outside(none[0], 95.0, false, List(3) { doubleArrayOf(900.0, 600.0) }) { true })
        // other servers: the saved parts of the search are not used again
        fun key(i: RoughDeepSearch.Input) = RoughDeepSearch.storeKey("run", i, emptyList())
        assertNotEquals(key(of(false)), key(of(false, listOf(server(10.0)))))
        assertEquals(key(of(true)), key(of(true, emptyList())))
        // no serve step: no servers
        assertTrue(RoughDeepSearch.serversOf(input()).all { it.isEmpty() })
    }

    @Test
    fun `a toss of a player outside the serve place is no find and takes no part in the fault rules`() {
        val out = toss(115.0).copy(outside = true)
        val (f, d) = RoughDeepSearch.decide(listOf(toss(100.0), out), listOf(read(200.0, 210.0)), emptyList())
        // without the place rule, the toss at 115 s makes the toss at 100 s a first-serve fault
        assertEquals(listOf(100.0), f.map { it.toss })
        assertEquals(listOf(115.0 to RoughDeepSearch.Drop.PLACE), d.map { it.toss to it.why })
    }

    @Test
    fun `an event with two arms only does not drop a toss of one arm`() {
        val rows = listOf(read(200.0, 210.0))
        val event = toss(100.0).copy(armsOnly = true)
        // the serve 10 s later stays; a toss of one arm at 100 s makes it a second serve
        assertEquals(listOf(100.0, 110.0), RoughDeepSearch.decide(listOf(event, toss(110.0)), rows, emptyList()).first.map { it.toss })
        assertEquals(listOf(100.0), RoughDeepSearch.decide(listOf(toss(100.0), toss(110.0)), rows, emptyList()).first.map { it.toss })
        // the serve before it stays too
        assertEquals(listOf(100.0, 120.0), RoughDeepSearch.decide(listOf(toss(100.0), toss(120.0).copy(armsOnly = true)), rows, emptyList()).first.map { it.toss })
        // a toss of one arm drops the event, and one event drops another one
        assertEquals(listOf(100.0), RoughDeepSearch.decide(listOf(toss(100.0), toss(110.0).copy(armsOnly = true)), rows, emptyList()).first.map { it.toss })
        assertEquals(listOf(100.0), RoughDeepSearch.decide(listOf(event, toss(110.0).copy(armsOnly = true)), rows, emptyList()).first.map { it.toss })
    }

    @Test
    fun `a group whose first toss is outside the serve place gives its next toss`() {
        // the near wrist is up at 10-11 s and at 14-15 s (4 pictures each second)
        val pics = (0..40).map { val t = 8 + it / 4.0; RoughServeDense.Pic(t, person(1000f, 600f, 1150f, 1060f, if (t in 10.0..11.0 || t in 14.0..15.0) 1.0 else -1.0), null) }
        val rule = { _: List<RoughServeDense.Pic>, t: RoughServeDense.Toss -> RoughServe.Serve(t.near, "ad") }
        fun first(outside: (Double) -> Boolean) = assertNotNull(RoughDeepSearch.firstServe(pics, rule) { _, t -> outside(t) })
        assertTrue(first { false }.let { it.t in 10.0..11.0 && !it.outside })
        assertTrue(first { it < 12 }.let { it.t in 14.0..15.0 && !it.outside && it.side == "ad" })
        // no toss in the serve place: the first one, outside
        assertTrue(first { true }.let { it.t in 10.0..11.0 && it.outside })
        assertNull(RoughDeepSearch.firstServe(pics.filter { it.t < 9.5 }, rule) { _, _ -> false })
    }

    @Test
    fun `a far serve during a long arm raise of a near player at the net is not lost`() {
        // near: up from 10 to 14 s, highest at 13.5 s (outside); far: up from 11 to 12 s, so its peak is before the near one
        val pics = (0..40).map {
            val t = 8 + it / 4.0
            RoughServeDense.Pic(t, person(1000f, 600f, 1150f, 1060f, if (t in 10.0..14.0) (if (t == 13.5) 1.4 else 1.0) else -1.0),
                person(900f, 300f, 940f, 400f, if (t in 11.0..12.0) 1.0 else -1.0))
        }
        val rule = { _: List<RoughServeDense.Pic>, t: RoughServeDense.Toss -> RoughServe.Serve(t.near, null) }
        val s = assertNotNull(RoughDeepSearch.firstServe(pics, rule) { near, _ -> near })
        assertTrue(!s.near && !s.outside && s.t in 11.0..12.0)
    }

    /** [p] with its right wrist [up] torso lengths above the shoulders (the left one: [person]). */
    private fun rightArm(p: RoughPose.Person, up: Double): RoughPose.Person {
        val kp = p.kp.copyOf()
        kp[3 * 10 + 1] = (kp[3 * 6 + 1] - up * (kp[3 * 12 + 1] - kp[3 * 6 + 1])).toFloat()
        return RoughPose.Person(p.x1, p.y1, p.x2, p.y2, p.score, kp)
    }

    @Test
    fun `a two-arm event comes before a toss of one arm`() {
        val rule = { _: List<RoughServeDense.Pic>, t: RoughServeDense.Toss -> RoughServe.Serve(t.near, if (t.near) "ad" else "deuce") }
        // the far player: the left arm 0.6 at 10 s, the right arm 0.5 at 10.5 s (no wrist of 0.7); [near]: the near wrist at 13 to 14 s
        fun pics(near: Double) = (0..40).map {
            val t = 8 + it / 4.0
            RoughServeDense.Pic(t, person(1000f, 600f, 1150f, 1060f, if (t in 13.0..14.0) near else -1.0),
                rightArm(person(900f, 300f, 940f, 400f, if (t == 10.0) 0.6 else -1.0), if (t == 10.5) 0.5 else -1.0))
        }
        val s = assertNotNull(RoughDeepSearch.firstServe(pics(-1.0), rule) { _, _ -> false })
        assertEquals(listOf(10.0, false, "deuce", false, true), listOf(s.t, s.near, s.side, s.outside, s.armsOnly))
        // doubles: only the tosses of one arm
        assertNull(RoughDeepSearch.firstServe(pics(-1.0), rule, arms = false) { _, _ -> false })
        assertTrue(assertNotNull(RoughDeepSearch.firstServe(pics(1.0), rule, arms = false) { _, _ -> false }).let { it.near && !it.armsOnly })
        // with a toss of one arm in the group, the event still counts
        assertTrue(!assertNotNull(RoughDeepSearch.firstServe(pics(1.0), rule) { _, _ -> false }).near)
        // the event is outside the serve place: the toss
        assertTrue(assertNotNull(RoughDeepSearch.firstServe(pics(1.0), rule) { near, _ -> !near }).let { it.near && !it.outside && it.side == "ad" })
        // both are outside, or there is only an event and it is outside
        assertTrue(assertNotNull(RoughDeepSearch.firstServe(pics(1.0), rule) { _, _ -> true }).let { it.near && it.outside })
        assertTrue(assertNotNull(RoughDeepSearch.firstServe(pics(-1.0), rule) { _, _ -> true }).let { !it.near && it.outside && it.armsOnly })
    }

    @Test
    fun `the court scan uses the decoded picture nearest to the toss, and none that is far from it`() {
        val times = mapOf(3 to 10.0, 5 to 10.25, 8 to 10.5)
        assertEquals(5, RoughDeepSearch.scanPicture(times, 10.3))
        assertEquals(8, RoughDeepSearch.scanPicture(times, 10.75))
        assertNull(RoughDeepSearch.scanPicture(times, 10.9))
        assertNull(RoughDeepSearch.scanPicture(emptyMap(), 10.0))
    }

    @Test
    fun `the method names the serve map, so older saved parts are not used`() {
        assertTrue(RoughDeepSearch.METHOD.startsWith("deep-v7:key+q4-"))
        assertTrue("-lostnow-" in RoughDeepSearch.METHOD)
        assertTrue(RoughDeepSearch.METHOD.endsWith("_farmap-gap_place1.5-3-1_map2x5_armsfirst0.3-0.5-1-2.5-1.5_scan0.3"))
        assertTrue("_close4q_" in RoughDeepSearch.METHOD)
    }

    /** A picture as text: the time and each value of the 2 players (to compare pictures). */
    private fun sig(p: RoughServeDense.Pic): String {
        fun s(x: RoughPose.Person?) = x?.let { listOf(it.x1, it.y1, it.x2, it.y2, it.score).joinToString(",") + "|" + it.kp.joinToString(",") } ?: "-"
        return "${p.t}:${s(p.near)}:${s(p.far)}"
    }

    @Test
    fun `a continued run has the same close-look pictures as a run with no stop`() {
        // one file, 3 gaps with short rows between; quick-look pictures at 4/s; a player with a wrist that changes in time
        val gaps = listOf(RoughDeepSearch.Gap(0, 0.0, 30.0), RoughDeepSearch.Gap(0, 30.5, 60.0), RoughDeepSearch.Gap(0, 61.0, 90.0))
        fun picsOf(g: RoughDeepSearch.Gap) = (0..((g.t1 - g.t0) * 4).toInt()).map { i ->
            val t = g.t0 + i * 0.25
            RoughServeDense.Pic(t, person(400f + i, 600f, 500f + i, 1000f, wristUp = (t % 7) / 7.0), if (i % 3 == 0) null else person(1100f, 300f, 1140f, 400f))
        }
        val all = gaps.map { picsOf(it) }
        // triggers (seconds of the file = timeline, start 0): gap 0 at its end (its group window goes into gap 1, which
        // has no trigger there), gap 1 at 45 and 59 (the window of 59 goes into gap 2, which has no trigger)
        val trig = listOf(listOf(29.5), listOf(45.0, 59.0), emptyList())
        val groups = RoughDeepSearch.groupsOf(trig.flatMapIndexed { k, ts -> ts.map { it to gaps[k].file } })
        assertEquals(3, groups.size)
        // the 4/s grid of the close look, shifted against the quick look
        fun grid(a: Double, b: Double) = generateSequence(a - 1.0 + 0.1) { it + 0.25 }.takeWhile { it <= b + 2.0 }
            .map { RoughServeDense.Pic(it, person(450f, 600f, 550f, 1000f), null) }.toList()
        fun close(quick: List<RoughServeDense.Pic>) = groups.map { g -> RoughDeepSearch.closeQ(grid(g.start, g.end), quick, g.start, g.end).map { sig(it) } }
        // the run with no stop: the kept pictures of each gap
        val kept = gaps.indices.flatMap { k -> RoughDeepSearch.keptQuick(all[k], trig[k], gaps[k].t0, gaps[k].t1) }
        assertEquals(close(all.flatten()), close(kept), "the kept pictures hold all pictures of each group window")
        assertTrue(kept.size < all.sumOf { it.size } / 3, "only a part is kept")
        assertTrue(close(kept).all { c -> c.size > grid(0.0, 0.0).size }, "each group gets quick-look pictures")
        // the continued run: gaps 0 and 1 saved before the stop, gap 2 read again
        val dir = Files.createTempDirectory("deep").toFile()
        try {
            val s = RoughDeepStore(dir, "k")
            for (k in 0..1) s.saveTriggers(k, RoughDeepStore.Triggers(trig[k].toDoubleArray(), 0, 0, 0,
                RoughDeepSearch.keptQuick(all[k], trig[k], gaps[k].t0, gaps[k].t1)))
            val again = RoughDeepStore(dir, "k")
            val continued = (0..1).flatMap { assertNotNull(again.triggers(it)).quick } +
                RoughDeepSearch.keptQuick(all[2], trig[2], gaps[2].t0, gaps[2].t1)
            assertEquals(close(kept), close(continued))
            assertEquals(close(all.flatten()), close(continued))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the saved parts come back with the same key and go with another key`() {
        val dir = Files.createTempDirectory("deep").toFile()
        try {
            val s = RoughDeepStore(dir, "k1")
            val near = person(10f, 20f, 30f, 40f, wristUp = 0.8)
            s.saveTriggers(3, RoughDeepStore.Triggers(doubleArrayOf(10.5, 20.5), 7, 2, 1,
                listOf(RoughServeDense.Pic(9.75, near, null), RoughServeDense.Pic(10.0, null, null))))
            s.saveDense(1, RoughDeepStore.Dense(RoughDeepStore.Toss(10.25, false, null, outside = true, armsOnly = true), 12, 3))
            s.saveDense(2, RoughDeepStore.Dense(null, 0, 1))
            val t = assertNotNull(RoughDeepStore(dir, "k1").triggers(3))
            assertContentEquals(doubleArrayOf(10.5, 20.5), t.times)
            assertEquals(7 to 2, t.pictures to t.detectorCalls)
            assertEquals(1, t.lostCalls)
            assertEquals(listOf(sig(RoughServeDense.Pic(9.75, near, null)), sig(RoughServeDense.Pic(10.0, null, null))), t.quick.map { sig(it) })
            assertEquals(RoughDeepStore.Toss(10.25, false, null, outside = true, armsOnly = true), RoughDeepStore(dir, "k1").dense(1)?.toss)
            assertNull(RoughDeepStore(dir, "k1").dense(2)?.toss)
            assertNull(RoughDeepStore(dir, "k1").dense(5))
            assertNull(RoughDeepStore(dir, "k2").triggers(3))
            assertFalse(File(dir, "trig-3.bin").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the key of the saved parts changes with the rows and the run key`() {
        val i1 = input(listOf(row(20.0, 30.0)))
        val i2 = input(listOf(row(20.0, 31.0)))
        val k = RoughDeepSearch.storeKey("run", i1, RoughDeepSearch.gaps(i1))
        assertEquals(k, RoughDeepSearch.storeKey("run", i1, RoughDeepSearch.gaps(i1)))
        assertNotEquals(k, RoughDeepSearch.storeKey("run", i2, RoughDeepSearch.gaps(i2)))
        assertNotEquals(k, RoughDeepSearch.storeKey("other", i1, RoughDeepSearch.gaps(i1)))
    }

    @Test
    fun `the summary line gives the times and the counts of the run`() {
        val o = RoughDeepSearch.Output(
            finds = listOf(RoughDeepSearch.Find(100.0, true, "deuce", true, null, 99.0, 100.0),
                RoughDeepSearch.Find(200.0, false, null, false, 0, 199.0, 201.0)),
            dropped = listOf(RoughDeepSearch.Dropped(150.0, null, null, RoughDeepSearch.Drop.EDGE)),
            gaps = 3, gapSeconds = 61.4, groups = 4, pictures = 120, detectorCalls = 30, seconds = 42.25,
            triggerSeconds = 20.04, denseSeconds = 22.21, lostCalls = 5)
        assertEquals("Deep search: 3 gaps (61 s), keyframe pass 20.0 s, dense read 22.2 s, all 42.3 s, 4 groups, 120 pictures, " +
            "30 detector calls (5 after a lost player), 2 finds (1 sure), 1 dropped", RoughDeepSearch.summary(o))
    }

    /**
     * A false pose reader for the [RoughDeepSearch.Tracker]: [detect] gives the players of the detector at time t, [score]
     * the crop pose score at time t on a box whose middle x is cx. The pose box is the box that the tracker gives.
     */
    private class FakeReader(val detect: (Double) -> Pair<RoughPose.Person?, RoughPose.Person?>, val score: (Double, Float) -> Float) : RoughDeepSearch.PoseReader {
        var t = 0.0
        val detectTimes = ArrayList<Double>()
        /** The far rule of each detector call (null: the rule of the middle). */
        val detectRules = ArrayList<((Double, Double) -> Double)?>()
        override fun players(img: ByteArray, w: Int, h: Int, farDistance: ((Double, Double) -> Double)?): Pair<RoughPose.Person?, RoughPose.Person?> {
            detectTimes.add(t); detectRules.add(farDistance); return detect(t)
        }
        override fun poseBox(img: ByteArray, w: Int, h: Int, box: FloatArray, next: RoughPose.Next?): RoughPose.Person {
            val cx = (box[0] + box[2]) / 2
            val kp = FloatArray(51)
            for (k in 0 until 17) { kp[3 * k] = cx; kp[3 * k + 1] = (box[1] + box[3]) / 2; kp[3 * k + 2] = 0.9f }
            return RoughPose.Person(box[0], box[1], box[2], box[3], score(t, cx), kp)
        }
    }

    private fun track(r: FakeReader, times: List<Double>, farDistance: ((Double, Double) -> Double)? = null):
        Pair<RoughDeepSearch.Tracker, List<Pair<RoughPose.Person?, RoughPose.Person?>>> {
        val tr = RoughDeepSearch.Tracker(r, 1920, 1080, farDistance)
        val out = times.map { r.t = it; tr.picture(it, ByteArray(1)) }
        return tr to out
    }

    /** The far player, at x 1100 to 1140 (the near player is left of x 1000). */
    private val far = person(1100f, 300f, 1140f, 400f)

    @Test
    fun `a lost player gets the detector again on the same picture and the pose of the new box`() {
        // the near player is at x 500 until 2.0 s, then at x 1400; the crop pose on the old place is empty (0.1)
        val r = FakeReader(
            detect = { t -> (if (t < 2.0) person(450f, 600f, 550f, 1000f) else person(1350f, 600f, 1450f, 1000f)) to far },
            score = { t, cx -> if (cx < 1000f && t >= 2.0) 0.1f else 0.9f })
        val (tr, out) = track(r, (0..30).map { it / 10.0 })
        assertEquals(listOf(0.0, 2.0), r.detectTimes)
        assertEquals(1, tr.lostCalls)
        assertEquals(2, tr.calls)
        val at2 = out[20].first!!
        assertTrue(at2.score >= RoughDeepSearch.LOST && (at2.x1 + at2.x2) / 2 > 1300f, "the picture at 2.0 s reads the new box")
        assertTrue(out.drop(20).all { it.first!!.score >= RoughDeepSearch.LOST })
    }

    @Test
    fun `the detector call at once after a lost player also uses the far rule`() {
        // as above: the near player moves at 2.0 s, so the tracker calls the detector at 0.0 s and again at 2.0 s
        val rule: (Double, Double) -> Double = { x, y -> x + y }
        val r = FakeReader(
            detect = { t -> (if (t < 2.0) person(450f, 600f, 550f, 1000f) else person(1350f, 600f, 1450f, 1000f)) to far },
            score = { t, cx -> if (cx < 1000f && t >= 2.0) 0.1f else 0.9f })
        val (tr, _) = track(r, (0..30).map { it / 10.0 }, rule)
        assertEquals(1, tr.lostCalls)
        assertEquals(listOf(0.0, 2.0), r.detectTimes)
        assertTrue(r.detectRules.all { it === rule }, "each detector call gets the rule")
        // no serve map: each call gets none (the rule of the middle)
        val r0 = FakeReader(detect = r.detect, score = r.score)
        track(r0, (0..30).map { it / 10.0 })
        assertEquals(2, r0.detectRules.size)
        assertTrue(r0.detectRules.all { it == null }, "no serve map: each detector call gets none")
    }

    @Test
    fun `a player that stays lost gets the next detector after the retry distance`() {
        // the near player leaves the picture at 2.0 s and comes back at 7.0 s
        val near = person(450f, 600f, 550f, 1000f)
        val r = FakeReader(
            detect = { t -> (if (t < 2.0 || t >= 7.0) near else null) to far },
            score = { t, cx -> if (cx < 1000f && t >= 2.0 && t < 7.0) 0.1f else 0.9f })
        val (tr, out) = track(r, (0..80).map { it / 10.0 })
        // 0: start; 2.0: lost -> at once (not found); 5.0: retry after 3 s (not found); 7.0: the next retry is at 8.0
        assertEquals(listOf(0.0, 2.0, 5.0, 8.0), r.detectTimes)
        assertEquals(1, tr.lostCalls)
        assertNull(out[30].first)
        assertTrue(out[80].first!!.score >= RoughDeepSearch.LOST)
    }

    @Test
    fun `with no player lost the detector calls are those of the old rule`() {
        val r = FakeReader(detect = { person(450f, 600f, 550f, 1000f) to far }, score = { _, _ -> 0.9f })
        val (tr, _) = track(r, (0..130).map { it / 10.0 })
        assertEquals(listOf(0.0, 6.0, 12.0), r.detectTimes)
        assertEquals(0, tr.lostCalls)
    }

    @Test
    fun `a player under the limit since the last detector gets no extra detector call`() {
        // the far player is never found well (0.2): the old retry rule only, no call at each picture
        val r = FakeReader(detect = { person(450f, 600f, 550f, 1000f) to far }, score = { _, cx -> if (cx > 1000f) 0.2f else 0.9f })
        val (tr, _) = track(r, (0..70).map { it / 10.0 })
        assertEquals(listOf(0.0, 3.0, 6.0), r.detectTimes)
        assertEquals(0, tr.lostCalls)
    }

    // the quick look at 4/s and the close look at 10/s (lab switches, 2026-12-26)

    @Test
    fun `the quick look at 4 each second adds the frames nearest the quarters between the keyframes`() {
        val key = listOf(0.0, 1.0, 2.0)
        val frames = (0..40).map { it * 0.05 }
        val four = RoughDeepSearch.moreTimes(key, frames, 4)
        assertEquals(listOf(0.25, 0.5, 0.75, 1.25, 1.5, 1.75), four.map { Math.round(it * 100) / 100.0 })
        assertEquals(0, RoughDeepSearch.moreTimes(key, frames, 1).size)
        // no frame between the keyframes: nothing to add
        assertEquals(0, RoughDeepSearch.moreTimes(key, key, 4).size)
    }

    @Test
    fun `the close look at 10 each second holds all pictures of the close look at 4 each second`() {
        val frames = DoubleArray(30 * 60) { it / 30.0 }
        for ((a, b) in listOf(10.0 to 10.0, 12.3 to 15.9, 30.07 to 31.0)) {
            val p4 = RoughDeepSearch.densePlan(frames, a, b)
            val p10 = RoughDeepSearch.densePlan(frames, a, b, RoughDeepSearch.TEN_RATE)
            assertContentEquals(p4.ten, p10.ten)
            assertEquals(p4.anchors, p10.anchors)
            assertTrue(p10.sub.containsAll(p4.sub), "$a-$b")
            assertTrue(p10.sub.size > 2 * p4.sub.size)
        }
    }

    @Test
    fun `the quick switches name their variants and the default is the method of today`() {
        // the app default (the user, 2026-12-26): 4 pictures each second, the first toss, the close look at 4/s
        assertEquals(RoughDeepSearch.Quick(4, false, RoughDeepSearch.Quick.CLOSE_4Q, false), RoughDeepSearch.Quick())
        assertEquals("close10 all", RoughDeepSearch.Quick.name(RoughDeepSearch.Quick.CLOSE_10, true))
        assertEquals("close4 first", RoughDeepSearch.Quick.name(RoughDeepSearch.Quick.CLOSE_4, false))
        assertTrue(runCatching { RoughDeepSearch.Quick(close = "close8") }.isFailure)
        assertTrue(runCatching { RoughDeepSearch.Quick(rate = 0) }.isFailure)
    }
}
