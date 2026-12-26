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
    fun `doubles take the most common trusted row court of the file`() {
        val a = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0)
        val b = doubleArrayOf(9.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0)
        val rows = listOf(row(10.0, 20.0), row(30.0, 40.0), row(50.0, 60.0), row(120.0, 130.0))
        val c = RoughDeepSearch.courtsOf(input(rows, files = listOf(file(0.0, 100), file(100.0, 100)), serves = List(4) { RoughServe.Serve(null, null) },
            courts = listOf(a, b, b, null), doubles = true))
        assertContentEquals(b, c[0])
        assertNull(c[1])
    }

    @Test
    fun `the saved parts come back with the same key and go with another key`() {
        val dir = Files.createTempDirectory("deep").toFile()
        try {
            val s = RoughDeepStore(dir, "k1")
            s.saveTriggers(3, RoughDeepStore.Triggers(doubleArrayOf(10.5, 20.5), 7, 2))
            s.saveDense(1, RoughDeepStore.Dense(RoughDeepStore.Toss(10.25, false, null), 12, 3))
            s.saveDense(2, RoughDeepStore.Dense(null, 0, 1))
            val t = assertNotNull(RoughDeepStore(dir, "k1").triggers(3))
            assertContentEquals(doubleArrayOf(10.5, 20.5), t.times)
            assertEquals(7 to 2, t.pictures to t.detectorCalls)
            assertEquals(RoughDeepStore.Toss(10.25, false, null), RoughDeepStore(dir, "k1").dense(1)?.toss)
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
            triggerSeconds = 20.04, denseSeconds = 22.21)
        assertEquals("Deep search: 3 gaps (61 s), keyframe pass 20.0 s, dense read 22.2 s, all 42.3 s, 4 groups, 120 pictures, " +
            "30 detector calls, 2 finds (1 sure), 1 dropped", RoughDeepSearch.summary(o))
    }

    /**
     * A false pose reader for the [RoughDeepSearch.Tracker]: [detect] gives the players of the detector at time t, [score]
     * the crop pose score at time t on a box whose middle x is cx. The pose box is the box that the tracker gives.
     */
    private class FakeReader(val detect: (Double) -> Pair<RoughPose.Person?, RoughPose.Person?>, val score: (Double, Float) -> Float) : RoughDeepSearch.PoseReader {
        var t = 0.0
        val detectTimes = ArrayList<Double>()
        override fun players(img: ByteArray, w: Int, h: Int): Pair<RoughPose.Person?, RoughPose.Person?> { detectTimes.add(t); return detect(t) }
        override fun poseBox(img: ByteArray, w: Int, h: Int, box: FloatArray, next: RoughPose.Next?): RoughPose.Person {
            val cx = (box[0] + box[2]) / 2
            val kp = FloatArray(51)
            for (k in 0 until 17) { kp[3 * k] = cx; kp[3 * k + 1] = (box[1] + box[3]) / 2; kp[3 * k + 2] = 0.9f }
            return RoughPose.Person(box[0], box[1], box[2], box[3], score(t, cx), kp)
        }
    }

    private fun track(r: FakeReader, times: List<Double>): Pair<RoughDeepSearch.Tracker, List<Pair<RoughPose.Person?, RoughPose.Person?>>> {
        val tr = RoughDeepSearch.Tracker(r, 1920, 1080)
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

    // the stepped quick look (part 2 of the quick-look work, 2026-12-26)

    @Test
    fun `a later step reads the frame nearest each new place between the pictures of step 1`() {
        val key = listOf(0.0, 1.0, 2.0)
        val frames = (0..40).map { it * 0.05 }
        val two = RoughDeepSearch.newTimes(key, frames, 2, emptyList())
        assertEquals(listOf(0.5, 1.5), two.map { Math.round(it * 100) / 100.0 })
        // 4/s after 2/s: only the quarter places 1/4 and 3/4, not the half place again
        val four = RoughDeepSearch.newTimes(key, frames, 4, listOf(2))
        assertEquals(listOf(0.25, 0.75, 1.25, 1.75), four.map { Math.round(it * 100) / 100.0 })
        // 4/s as the first later step: all 3 places
        assertEquals(6, RoughDeepSearch.newTimes(key, frames, 4, emptyList()).size)
        // no frame between the keyframes: no new picture
        assertEquals(0, RoughDeepSearch.newTimes(key, key, 2, emptyList()).size)
    }

    @Test
    fun `a gap is complete when the found rows around it show the same end and the other side`() {
        val rows = listOf(row(10.0, 20.0), row(30.0, 40.0), row(50.0, 60.0), row(70.0, 80.0), row(90.0, 100.0))
        fun gapsOpen(serves: List<RoughServe.Serve>, removed: Set<Int> = emptySet()): List<Boolean> {
            val inp = RoughDeepSearch.Input(listOf(file(0.0, 200)), rows, RoughServeStage.Output(serves, removed, 0), emptyList(), false, 0.0..120.0)
            return RoughDeepSearch.gaps(inp).map { RoughDeepSearch.open(inp, it) }
        }
        val d = RoughServe.Serve(true, "deuce")
        val a = RoughServe.Serve(true, "ad")
        val fd = RoughServe.Serve(false, "deuce")
        // gaps: 0-10 (no row before: open), 20-30, 40-50, 60-70, 80-90, 100-120 (no row after: open)
        assertEquals(listOf(true, false, true, true, true, true), gapsOpen(listOf(d, a, a, fd, RoughServe.Serve(false, null))))
        // 20-30 complete; 40-50 the same side two times; 60-70 the server end changes; 80-90 a read that is not sure
        // a removed row (a fault): the found rows around it decide. Row 2 is removed, so the gaps 40-50 and 60-70 are both
        // between row 1 (ad) and row 3 (deuce): complete. With row 2 as a found row, 40-50 shows the same side two times.
        assertEquals(listOf(true, false, false, false, false, true), gapsOpen(listOf(d, a, a, d, a), removed = setOf(2)))
        assertEquals(listOf(true, false, true, false, false, true), gapsOpen(listOf(d, a, a, d, a)))
        // no serve step: all gaps open
        val inp = input(rows, range = 0.0..120.0)
        assertTrue(RoughDeepSearch.gaps(inp).all { RoughDeepSearch.open(inp, it) })
    }

    private fun look(rate: Int, gap: Int, t: Double?, near: Boolean = true, skip: String? = null) =
        RoughDeepSearch.GroupLook(rate, gap, 0, (t ?: 0.0) - 1, (t ?: 0.0) + 1, skip, t?.let { RoughDeepSearch.Toss(it, near, "deuce", it - 1, it + 1) },
            null, 0, 0.0)

    @Test
    fun `a variant takes the later steps only where the steps before gave no toss and the gap is open`() {
        val looks = listOf(
            look(1, 0, 10.0), look(2, 0, 30.0), // gap 0: step 1 has a toss
            look(1, 1, null), look(2, 1, 60.0), look(4, 1, 70.0), // gap 1: the first toss in step 2
            look(2, 2, null), look(4, 2, 90.0), // gap 2: the first toss in step 4
            look(2, 3, 110.0), // gap 3: complete
            look(4, 4, 130.0, skip = "done"), // not read
            look(2, 5, 150.5), look(1, 5, 150.0), // the same toss in steps 1 and 2
        )
        val open = listOf(true, true, true, false, true, true)
        fun times(rates: List<Int>, stop: Boolean, openOnly: Boolean) = RoughDeepSearch.chosen(looks, open, rates, stop, openOnly).map { it.t }
        assertEquals(listOf(10.0, 150.0), times(listOf(1), false, false))
        assertEquals(listOf(10.0, 60.0, 90.0, 150.0), times(listOf(1, 2, 4), true, true))
        assertEquals(listOf(10.0, 60.0, 90.0, 110.0, 150.0), times(listOf(1, 2, 4), true, false))
        assertEquals(listOf(10.0, 30.0, 60.0, 70.0, 90.0, 150.0), times(listOf(1, 2, 4), false, true))
        assertEquals(listOf(10.0, 60.0, 150.0), times(listOf(1, 2), true, true))
        // a toss of the other end is not the same toss
        val other = listOf(look(1, 0, 10.0), look(2, 0, 10.5, near = false))
        assertEquals(listOf(10.0, 10.5), RoughDeepSearch.chosen(other, listOf(true), listOf(1, 2), false, false).map { it.t })
    }

    @Test
    fun `the steps start with the keyframes and go up`() {
        assertEquals(listOf(1, 2, 4), RoughDeepSearch.Steps.parse("1-2-4", true, false).rates)
        assertEquals(listOf(1), RoughDeepSearch.Steps().rates)
        assertTrue(runCatching { RoughDeepSearch.Steps.parse("2-4", true, false) }.isFailure)
        assertTrue(runCatching { RoughDeepSearch.Steps.parse("1-4-2", true, false) }.isFailure)
    }
}
