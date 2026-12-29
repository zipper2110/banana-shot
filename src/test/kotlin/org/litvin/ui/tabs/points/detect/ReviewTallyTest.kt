package org.litvin.ui.tabs.points.detect

import org.litvin.points.PointV1
import kotlin.test.Test
import kotlin.test.assertEquals

class ReviewTallyTest {
    private fun point(id: String, startMs: Int, endMs: Int) = PointV1(id = id, startMs = startMs, endMs = endMs)

    @Test
    fun `the tally counts kept, brought back, hand-added and moved points from the list at the finish`() {
        val first = mapOf(
            "a" to listOf(10_000, 20_000), "b" to listOf(30_000, 40_000), "c" to listOf(50_000, 60_000),
            "d" to listOf(70_000, 80_000), "e" to listOf(90_000, 100_000),
        )
        val points = listOf(
            point("x", 0, 5_000),               // in the project before the import: no count
            point("a", 11_500, 20_000),         // kept, start moved by 1.5 s
            point("b", 30_000, 40_000),         // kept
            point("c", 50_000, 61_000),         // kept, end moved by 1 s exactly: not moved
            point("f", 72_000, 80_000),         // added by hand on top of the deleted d: d kept, moved by 2 s
            point("g", 110_000, 120_000),       // brought back from a removed row
            point("h", 130_000, 140_000),       // added by hand
        )                                       // e: deleted
        val tally = ReviewTally.of(listOf("a", "b", "c", "d", "e"), setOf("x"), setOf("g"), first, points, serveReads = 5, serveMatched = 4)
        assertEquals(ReviewTally(detected = 5, kept = 4, back = 1, added = 1, moved = 2, serveReads = 5, serveMatched = 4), tally)
        assertEquals(6, tally.final)
    }

    @Test
    fun `a point added by hand counts once, also when it overlaps two deleted points or less than half of one`() {
        val first = mapOf("a" to listOf(10_000, 20_000), "b" to listOf(20_000, 30_000))
        // n overlaps a by 6 s of its 10 s (more than half of the shorter one): it is a, kept
        val one = ReviewTally.of(listOf("a", "b"), emptySet(), emptySet(), first, listOf(point("n", 14_000, 24_000)), 0, 0)
        assertEquals(ReviewTally(2, kept = 1, back = 0, added = 0, moved = 1, serveReads = 0, serveMatched = 0), one)
        // m overlaps b by 3 s of 10 s (less than half): it is a new point, as k; a and b are deleted
        val other = ReviewTally.of(listOf("a", "b"), emptySet(), emptySet(), first, listOf(point("m", 27_000, 37_000), point("k", 40_000, 45_000)), 0, 0)
        assertEquals(ReviewTally(2, kept = 0, back = 0, added = 2, moved = 0, serveReads = 0, serveMatched = 0), other)
    }

    @Test
    fun `a point with no first bounds does not count as moved, and a deleted point with no bounds is not found again`() {
        val tally = ReviewTally.of(listOf("a", "b"), emptySet(), emptySet(), emptyMap(), listOf(point("a", 0, 9_000), point("n", 20_000, 30_000)), 0, 0)
        assertEquals(ReviewTally(2, kept = 1, back = 0, added = 1, moved = 0, serveReads = 0, serveMatched = 0), tally)
    }
}
