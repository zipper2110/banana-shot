package org.litvin.autodetect

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class GapItemsTest {
    private fun rows(vararg seconds: Pair<Int, Int>) = seconds.map { (a, b) -> a * 1000L..b * 1000L }

    @Test
    fun `a gap is an item when it is longer than 2,5 x the median and longer than 20 s, and the edges are not in the median`() {
        // Inner gaps 10, 10, 26 and 24 s: the median is 17 s, 2,5 x = 42,5 s; no inner gap is an item.
        // The long edges (0-100 s and 210-400 s) would make the median long if they were in it; they are items.
        val rows = rows(100 to 110, 120 to 130, 140 to 150, 176 to 180, 204 to 210)
        assertEquals(listOf(0L..100_000L, 210_000L..400_000L), GapItems.items(rows, listOf(0L..400_000L)))
        // A gap of 2,5 x the median or less is not an item, also when it is longer than 20 s
        val short = rows(0 to 10, 30 to 40, 60 to 70, 120 to 130)                    // gaps 20, 20, 50: median 20, 2,5 x = 50
        assertEquals(emptyList(), GapItems.items(short, listOf(0L..130_000L)))
    }

    @Test
    fun `with fewer than two rows a gap needs only 20 s, and a span with no row is one item`() {
        assertEquals(listOf(30_000L..100_000L), GapItems.items(rows(15 to 30), listOf(0L..100_000L)))
        assertEquals(listOf(0L..100_000L), GapItems.items(emptyList(), listOf(0L..100_000L)))
        assertEquals(emptyList(), GapItems.items(emptyList(), listOf(0L..20_000L)))
    }

    @Test
    fun `a row over the start of a span counts in the span`() {
        // The row 5-15 s starts before the range start at 10 s; the gap from the range start is not an item
        assertEquals(listOf(40_000L..100_000L), GapItems.items(rows(5 to 15, 25 to 30, 35 to 40), listOf(10_000L..100_000L)))
    }
}
