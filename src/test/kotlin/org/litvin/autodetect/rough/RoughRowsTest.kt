package org.litvin.autodetect.rough

import kotlin.test.Test
import kotlin.test.assertEquals

/** The Rough row rules (A191): the port of lab.segment with the Rough limits of E482 (HI 0.15, LO 0.05, JOIN 3.5 s, MIN_LEN 3 s). */
class RoughRowsTest {
    private fun curve(vararg v: Double) = FloatArray(v.size) { v[it].toFloat() }

    @Test
    fun `a row starts at the high limit and goes back while the curve stays over the low limit`() {
        val p = curve(0.02, 0.1, 0.1, 0.2, 0.3, 0.2, 0.1, 0.04, 0.02)
        assertEquals(listOf(1.0 to 7.0), RoughRows.segment(p))
    }

    @Test
    fun `rows with a short gap join and short rows go`() {
        // rows 0..3 and 6..9 (gap 3 s < 3.5 s) join; the row at 14..15 is 1 s long and goes
        val p = curve(0.2, 0.2, 0.2, 0.02, 0.02, 0.02, 0.2, 0.2, 0.2, 0.02, 0.02, 0.02, 0.02, 0.02, 0.2, 0.02)
        assertEquals(listOf(0.0 to 9.0), RoughRows.segment(p))
    }

    @Test
    fun `a row of 3 s stays and a row of 2 s goes`() {
        val p = curve(0.2, 0.2, 0.2, 0.0, 0.0, 0.0, 0.0, 0.2, 0.2, 0.0)
        assertEquals(listOf(0.0 to 3.0), RoughRows.segment(p))
    }

    @Test
    fun `the start does not go back into the row before`() {
        val p = curve(0.2, 0.2, 0.2, 0.04, 0.1, 0.1, 0.1, 0.1, 0.2, 0.2, 0.2)
        // first row 0..3; the second starts at 8 and goes back to 4, the first second after the end of the row before
        assertEquals(listOf(0.0 to 11.0), RoughRows.segment(p))
        val wide = curve(0.2, 0.2, 0.2, 0.04, 0.04, 0.04, 0.04, 0.1, 0.1, 0.2, 0.2, 0.2)
        assertEquals(listOf(0.0 to 3.0, 7.0 to 12.0), RoughRows.segment(wide))
    }

    @Test
    fun `the prob of a row includes one value after its end`() {
        val p = curve(0.02, 0.6, 0.6, 0.6, 0.04, 0.02)
        val row = RoughRows.rows(p).single()
        assertEquals(1.0, row.start)
        assertEquals(4.0, row.end)
        assertEquals(((0.6f + 0.6f + 0.6f + 0.04f) / 4).toDouble(), row.prob)
    }

    @Test
    fun `the range keeps only the rows inside it`() {
        val p = curve(0.6, 0.6, 0.6, 0.02, 0.02, 0.02, 0.02, 0.6, 0.6, 0.6, 0.02)
        assertEquals(listOf(7.0), RoughRows.rows(p, t0 = 2.0).map { it.start })
        assertEquals(listOf(0.0), RoughRows.rows(p, t1 = 9.0).map { it.start })
    }
}
