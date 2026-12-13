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

    private fun prob(seconds: Int, high: IntRange) = FloatArray(seconds) { if (it in high) 0.9f else 0.05f }

    @Test
    fun `one file gives the rows of RoughRows with the same range`() {
        val cases = mutableListOf<Triple<FloatArray, Double, Double?>>()
        val p = FloatArray(300) { s -> if ((s / 20) % 2 == 1) 0.8f else if (s % 7 == 0) 0.3f else 0.1f }
        cases += Triple(p, 0.0, null)
        cases += Triple(p, 25.0, 170.0)
        cases += Triple(p, 41.0, 300.0)
        // the lab cases of the A191 reference, when the lab folder is there
        val ref = File(System.getProperty("bananashot.roughRef", "D:/bananashot-lab/ws/s5/a191/ref"), "rows.json")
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
    fun `a rally that gets its high seconds after a cut keeps its piece before the cut`() {
        // S2's check (3 files of m1015): the one-file row 197 to 213 s; the cut at 200.98 s; the seconds before the cut
        // are between LO and HI, so only the start rule over the whole match finds them
        val a = info(0, 0.0, 19.6, 20)
        val b = info(1, 19.6, 20.0, 20)
        val p = FloatArray(20) { if (it >= 16) 0.3f else 0.05f } + prob(20, 0..5)
        val rows = RoughPipeline.rowsOf(p, listOf(a, b), listOf(a, b), null)
        assertEquals(listOf(16.0 to 19.6, 19.6 to 25.6), rows.map { it.start to it.end })
        // a piece before the cut of less than MIN_LEN goes
        val short = FloatArray(20) { if (it >= 18) 0.3f else 0.05f } + prob(20, 0..5)
        assertEquals(listOf(19.6 to 25.6), RoughPipeline.rowsOf(short, listOf(a, b), listOf(a, b), null).map { it.start to it.end })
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
    fun `the timeline end is the end of the last file in whole seconds`() {
        assertEquals(120, RoughPipeline.timelineEnd(listOf(0.0 to 120.0)))
        assertEquals(61, RoughPipeline.timelineEnd(listOf(0.0 to 30.02, 30.02 to 30.5)))
        assertTrue(RoughPipeline.timelineEnd(listOf(0.0 to 60.0, 60.0 to 60.0)) == 120)
    }
}
