package org.litvin.autodetect.rough

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The Rough row rules (A191): the port of lab.segment with the Rough limits of [RoughRows]. The curves use values
 * relative to the limits (high: over [RoughRows.HI]; mid: between [RoughRows.LO] and [RoughRows.HI]; low: under
 * [RoughRows.LO]), so they hold for other limits; the gaps and lengths need JOIN over 2 s and MIN_LEN of 3 s or less.
 */
class RoughRowsTest {
    private val hi = (RoughRows.HI + 0.1).toFloat()
    private val mid = ((RoughRows.HI + RoughRows.LO) / 2).toFloat()
    private val low = (RoughRows.LO / 3).toFloat()

    /** h = high, m = mid, l = low; one character for each second. */
    private fun curve(s: String) = FloatArray(s.length) { when (s[it]) { 'h' -> hi; 'm' -> mid; else -> low } }

    @Test
    fun `the limits are the values of basedelta-r2`() {
        assertEquals(listOf(0.35, 0.15, 3.0, 3.0), listOf(RoughRows.HI, RoughRows.LO, RoughRows.JOIN, RoughRows.MIN_LEN))
    }

    @Test
    fun `a row starts at the high limit and goes back while the curve stays over the low limit`() {
        assertEquals(listOf(1.0 to 7.0), RoughRows.segment(curve("lmmhhhmll")))
    }

    @Test
    fun `rows with a short gap join and short rows go`() {
        // rows 0..3 and 5..8 (gap 2 s < JOIN) join; the row at 13..14 is 1 s long and goes
        assertEquals(listOf(0.0 to 8.0), RoughRows.segment(curve("hhhllhhhllllllhl")))
    }

    @Test
    fun `a row of 3 s stays and a row of 2 s goes`() {
        assertEquals(listOf(0.0 to 3.0), RoughRows.segment(curve("hhhllllhhl")))
    }

    @Test
    fun `the start does not go back into the row before`() {
        // first row 0..3; the second starts at 8 and goes back to 4, the first second after the end of the row before
        assertEquals(listOf(0.0 to 11.0), RoughRows.segment(curve("hhhlmmmmhhh")))
        assertEquals(listOf(0.0 to 3.0, 7.0 to 12.0), RoughRows.segment(curve("hhhllllmmhhh")))
    }

    @Test
    fun `the prob of a row includes one value after its end`() {
        val p = curve("lhhhll")
        val row = RoughRows.rows(p).single()
        assertEquals(1.0, row.start)
        assertEquals(4.0, row.end)
        assertEquals(((hi + hi + hi + low) / 4).toDouble(), row.prob)
    }

    @Test
    fun `the range keeps only the rows inside it`() {
        val p = curve("hhhllllhhhl")
        assertEquals(listOf(7.0), RoughRows.rows(p, t0 = 2.0).map { it.start })
        assertEquals(listOf(0.0), RoughRows.rows(p, t1 = 9.0).map { it.start })
    }
}
