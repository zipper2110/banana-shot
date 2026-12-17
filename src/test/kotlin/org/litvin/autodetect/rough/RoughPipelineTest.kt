package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Item 29: the rows of a match with several video files ([RoughPipeline.rowsOf]); no video is needed. */
class RoughPipelineTest {
    private fun info(index: Int, start: Double, length: Double, seconds: Int, used: Boolean = true) =
        RoughPipeline.PartInfo(index, File("part$index.mp4"), start, length, seconds, hasAudio = true, used = used,
            probe = RoughMedia.Probe(DoubleArray(0), false, seconds, DoubleArray(0)))

    private fun prob(seconds: Int, high: IntRange) = FloatArray(seconds) { if (it in high) 0.9f else 0.01f }

    @Test
    fun `one file gives the rows of RoughRows with the same range`() {
        val cases = mutableListOf<Triple<FloatArray, Double, Double?>>()
        val p = FloatArray(300) { s -> if ((s / 20) % 2 == 1) 0.8f else if (s % 7 == 0) 0.3f else 0.01f }
        cases += Triple(p, 0.0, null)
        cases += Triple(p, 25.0, 170.0)
        cases += Triple(p, 41.0, 300.0)
        // the lab cases of the A191 reference, when the lab folder is there
        val ref = File(System.getProperty("bananashot.roughRef", "D:/bananashot-lab/ws/s5/a191/ref"), "rows_r2.json")
        if (ref.isFile) for (case in ObjectMapper().readTree(ref)) {
            cases += Triple(case["prob"].map { it.asDouble().toFloat() }.toFloatArray(), case["t0"].asDouble(),
                case["t1"].takeUnless { it.isNull }?.asDouble())
        }
        for ((pr, t0, t1) in cases) {
            val one = listOf(info(0, 0.0, pr.size.toDouble(), pr.size))
            val range = if (t0 == 0.0 && t1 == null) null else t0..(t1 ?: pr.size.toDouble())
            assertEquals(RoughRows.rows(pr, t0, t1), RoughPipeline.rowsOf(pr, one, one, range), "range $t0 to $t1")
        }
    }

    @Test
    fun `a still row with a low probability goes, a still row with a high probability and a moving row stay (BC01)`() {
        // 4 rallies with a normal picture change (0.01) and a changeover row (20-26 s) with sound but a still picture
        // (0.001), at a low probability (0.45); a still row at a high probability (0.9) stays, as a far rally can be still
        val p = FloatArray(120) { 0.01f }
        val change = FloatArray(120) { 0.002f }
        for (r in listOf(5..12, 35..44, 55..64, 75..84, 95..104)) for (s in r) { p[s] = 0.9f; change[s] = 0.01f }
        for (s in 20..26) { p[s] = 0.45f; change[s] = 0.001f }
        for (s in 95..104) change[s] = 0.001f
        val one = listOf(info(0, 0.0, 120.0, 120))
        val all = RoughPipeline.rowsOf(p, one, one, null)
        assertEquals(6, all.size, "no change: all rows")
        val rows = RoughPipeline.rowsOf(p, one, one, null, change)
        assertEquals(listOf(5.0, 35.0, 55.0, 75.0, 95.0), rows.map { it.start }, "the still changeover row goes")
        // the rule needs both: a moving row at a low probability stays
        for (s in 20..26) change[s] = 0.01f
        assertEquals(6, RoughPipeline.rowsOf(p, one, one, null, change).size)
    }

    @Test
    fun `the still-row rule uses the median of the rows and keeps all rows with no reference`() {
        val row = { prob: Double -> RoughRows.Row(0.0, 5.0, prob) }
        assertEquals(0.3, RoughRows.STILL)
        assertEquals(0.5, RoughRows.STILL_PROB)
        // median 1.0: 0.29 goes (prob 0.4), 0.31 stays, 0.1 at prob 0.5 stays
        val rows = listOf(row(0.4), row(0.4), row(0.5)) + List(4) { row(0.9) }
        val kept = RoughRows.withoutStill(rows, listOf(0.29, 0.31, 0.1, 1.0, 1.0, 1.0, 1.0))
        assertEquals(rows.drop(1), kept)
        assertEquals(rows.take(2), RoughRows.withoutStill(rows.take(2), listOf(0.0, 1.0)), "fewer than 3 rows: no reference")
        assertEquals(rows, RoughRows.withoutStill(rows, List(7) { 0.0 }), "a median of 0: no reference")
        assertEquals(1.5, RoughRows.meanChange(floatArrayOf(1f, Float.NaN, 2f), 0, 2), "a missing value does not count")
    }

    @Test
    fun `a row never spans two files and the rows are on the timeline`() {
        // file 0: 20 rows, true length 19.6 s, a rally to its end; file 1 starts at 19.6 s with a rally at its start
        val a = info(0, 0.0, 19.6, 20)
        val b = info(1, 19.6, 20.0, 20)
        val p = prob(20, 15..19) + prob(20, 0..5)
        val rows = RoughPipeline.rowsOf(p, listOf(a, b), listOf(a, b), null)
        assertEquals(listOf(15.0 to 19.6, 19.6 to 25.6), rows.map { it.start to it.end })
        // in one joined row list the two rallies (gap 0 s) would join into one row
        assertEquals(1, RoughRows.rows(p).size)
    }

    @Test
    fun `the match range is on the timeline and a file outside it is not read`() {
        val a = info(0, 0.0, 30.0, 30)
        val b = info(1, 30.0, 30.0, 30)
        val p = prob(30, 3..8) + prob(30, 10..14) + prob(30, 20..24)
        val both = RoughPipeline.rowsOf(p.copyOfRange(0, 60), listOf(a, b), listOf(a, b), 0.0..45.0)
        assertEquals(listOf(3.0 to 9.0, 40.0 to 45.0), both.map { it.start to it.end })
        // only file 1 was read (the range starts after file 0)
        val bOnly = info(1, 30.0, 30.0, 30)
        val rows = RoughPipeline.rowsOf(prob(30, 10..14), listOf(bOnly), listOf(info(0, 0.0, 30.0, 30, used = false), bOnly), 35.0..60.0)
        assertEquals(listOf(40.0 to 45.0), rows.map { it.start to it.end })
    }

    @Test
    fun `a range-only read has the range and the margins, inside the file`() {
        val m = RoughPipeline.MARGIN_S
        assertEquals(0 to 300, RoughPipeline.window(null, 0.0, 300))
        assertEquals(147 - m to 1998 + m, RoughPipeline.window(147.0..1998.0, 0.0, 8891))
        assertEquals(0 to 100 + m, RoughPipeline.window(20.5..99.2, 0.0, 8891))
        // the second file of a match starts at 600 s on the timeline
        assertEquals(0 to 200 + m, RoughPipeline.window(650.0..800.0, 600.0, 300))
        assertEquals(440 to 600, RoughPipeline.window(500.0..700.0, 0.0, 600))
    }

    @Test
    fun `the rows of a range-only read are the rows of the full read inside the range`() {
        val p = FloatArray(1000) { s -> if ((s / 20) % 3 == 1) 0.8f else if (s % 7 == 0) 0.3f else 0.01f }
        val full = listOf(info(0, 0.0, 1000.0, 1000))
        val range = 205.0..610.0
        val (from, to) = RoughPipeline.window(range, 0.0, 1000)
        val part = RoughPipeline.PartInfo(0, File("part0.mp4"), 0.0, 1000.0, 1000, hasAudio = true, used = true,
            probe = RoughMedia.Probe(DoubleArray(0), false, 1000, DoubleArray(0)), from = from, to = to)
        val rows = RoughPipeline.rowsOf(p.copyOfRange(from, to), listOf(part), listOf(part), range)
        assertTrue(rows.isNotEmpty())
        assertEquals(RoughPipeline.rowsOf(p, full, full, range), rows)
    }

    @Test
    fun `the pictures of a range-only read start one picture before the first second`() {
        // a keyframe at each second + 0.2 s: the picture of second s is s
        val times = DoubleArray(300) { it + 0.2 }
        val probe = RoughMedia.Probe(times, false, 300, times)
        fun part(from: Int, to: Int) = RoughPipeline.PartInfo(0, File("a.mp4"), 0.0, 300.0, 300, hasAudio = true,
            used = true, probe = probe, from = from, to = to)
        assertEquals(0 to 300, RoughPipeline.pictureSpan(part(0, 300)))
        assertEquals(99 to 101, RoughPipeline.pictureSpan(part(100, 200)))
        assertEquals(0 to 50, RoughPipeline.pictureSpan(part(0, 50)))
    }

    @Test
    fun `option B samples one picture pair each 10 s outside the read seconds`() {
        val times = DoubleArray(300) { it + 0.2 }
        val probe = RoughMedia.Probe(times, false, 300, times)
        fun part(from: Int, to: Int) = RoughPipeline.PartInfo(0, File("a.mp4"), 0.0, 300.0, 300, hasAudio = true,
            used = true, probe = probe, from = from, to = to)
        assertTrue(RoughPipeline.samplePairs(part(0, 300)).isEmpty())
        val pairs = RoughPipeline.samplePairs(part(100, 200)).map { it.toList() }
        // second 0: picture 0 alone (no picture before it); then the pairs before and after the read pictures 99 to 199
        assertEquals(listOf(listOf(0)) + (10..90 step 10).map { listOf(it - 1, it) } + (200..290 step 10).map { listOf(it - 1, it) }, pairs)
    }

    @Test
    fun `the standardization with its own numbers is the standardization`() {
        val f = arrayOf(floatArrayOf(1f, Float.NaN), floatArrayOf(2f, 5f), floatArrayOf(4f, 7f))
        val a = RallyNet.standardize(f)
        val b = RallyNet.standardize(f, RallyNet.stats(f))
        for (i in f.indices) assertTrue(a[i].contentEquals(b[i]))
    }

    @Test
    fun `the timeline end is the end of the last file in whole seconds`() {
        assertEquals(120, RoughPipeline.timelineEnd(listOf(0.0 to 120.0)))
        assertEquals(61, RoughPipeline.timelineEnd(listOf(0.0 to 30.02, 30.02 to 30.5)))
        assertTrue(RoughPipeline.timelineEnd(listOf(0.0 to 60.0, 60.0 to 60.0)) == 120)
    }
}
