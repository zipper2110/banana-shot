package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.points.PointV1
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The gap rows of the review list (A92): long gaps and same-side gaps, and the range of "Add a point here". */
class ReviewGapRowsTest {
    /** Points of 8 s with the gaps [gapsMs] between them. The first point starts at 10 s. */
    private fun points(gapsMs: List<Long>): List<PointV1> {
        var start = 10_000L
        val result = mutableListOf(PointV1(id = "p0", startMs = start.toInt(), endMs = (start + 8_000).toInt()))
        gapsMs.forEachIndexed { index, gap ->
            start += 8_000 + gap
            result += PointV1(id = "p${index + 1}", startMs = start.toInt(), endMs = (start + 8_000).toInt())
        }
        return result
    }

    /** The server alternates by game of 4 points; the side alternates by point: no same-side pair. */
    private val normalServer: (String) -> Int? = { id -> 1 + (id.drop(1).toInt() / 4) % 2 }
    private val normalSide: (String) -> String? = { id -> if (id.drop(1).toInt() % 2 == 0) "deuce" else "ad" }

    @Test
    fun `a long gap is its own row with the text of the user`() {
        val gaps = List(12) { 20_000L }.toMutableList().apply { this[6] = 47_000 }
        val rows = ReviewGaps.gapRows(points(gaps), emptySet(), normalServer, normalSide)
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("p6", row.beforeId)
        assertEquals("p7", row.afterId)
        assertEquals(7, row.afterIndex)
        assertTrue(row.long)
        assertEquals(false, row.sameSide)
        assertEquals(listOf("Unusually long gap (47 s): it can contain missed points"), row.reasons)
    }

    @Test
    fun `the same server and side in two points in a row with a gap of 7 s or more gives a row`() {
        val list = points(List(6) { 20_000L })
        val side: (String) -> String? = { id -> if (id == "p3") "deuce" else normalSide(id) }       // p2 and p3: deuce
        val rows = ReviewGaps.gapRows(list, emptySet(), normalServer, side)
        assertEquals(listOf("p2|p3"), rows.map { it.key })
        assertEquals(listOf(ReviewGaps.SAME_SIDE_TEXT), rows.single().reasons)
    }

    @Test
    fun `a same-side gap under 7 s gets no row`() {
        val list = points(listOf(20_000, 20_000, 6_900, 20_000))
        val side: (String) -> String? = { id -> if (id == "p3") "deuce" else normalSide(id) }
        assertEquals(emptyList(), ReviewGaps.gapRows(list, emptySet(), normalServer, side))
        val at7 = points(listOf(20_000, 20_000, ReviewGaps.SAME_SIDE_MIN_MS, 20_000))
        assertEquals(listOf("p2|p3"), ReviewGaps.gapRows(at7, emptySet(), normalServer, side).map { it.key })
    }

    @Test
    fun `a not known server or side or another server gives no same-side row`() {
        val list = points(List(4) { 20_000L })
        val allDeuce: (String) -> String? = { "deuce" }
        assertEquals(emptyList(), ReviewGaps.gapRows(list, emptySet(), { null }, allDeuce))
        assertEquals(emptyList(), ReviewGaps.gapRows(list, emptySet(), normalServer, { null }))
        val otherServer: (String) -> Int? = { id -> if (id == "p1") 2 else 1 }
        // p0-p1 and p1-p2: other servers; p2-p3 and p3-p4: the same server and side
        assertEquals(listOf("p2|p3", "p3|p4"), ReviewGaps.gapRows(list, emptySet(), otherServer, allDeuce).map { it.key })
    }

    @Test
    fun `a long gap with the same server and side is one row with both reasons`() {
        val gaps = List(12) { 20_000L }.toMutableList().apply { this[6] = 47_000 }
        val side: (String) -> String? = { id -> if (id == "p7") normalSide("p6") else normalSide(id) }
        val server: (String) -> Int? = { id -> if (id == "p7") normalServer("p6") else normalServer(id) }
        val row = ReviewGaps.gapRows(points(gaps), emptySet(), server, side).single { it.afterId == "p7" }
        assertTrue(row.long && row.sameSide)
        assertEquals(listOf("Unusually long gap (47 s): it can contain missed points", ReviewGaps.SAME_SIDE_TEXT), row.reasons)
    }

    @Test
    fun `a closed row does not show`() {
        val gaps = List(12) { 20_000L }.toMutableList().apply { this[6] = 47_000 }
        assertEquals(emptyList(), ReviewGaps.gapRows(points(gaps), emptySet(), normalServer, normalSide, closed = setOf("p6|p7")))
    }

    @Test
    fun `add a point here takes the gap with 5 s cut at each end, or the full gap of 13 s or less`() {
        assertEquals(25_000L..55_000L, ReviewGaps.addRange(20_000, 60_000))
        assertEquals(20_000L..33_000L, ReviewGaps.addRange(20_000, 33_000))
        assertEquals(20_000L..33_001L - 1, ReviewGaps.addRange(20_000, 33_000))
        assertEquals(25_000L..(34_001L - 5_000), ReviewGaps.addRange(20_000, 34_001))
        assertEquals(25_000L..40_000L, ReviewGaps.addRange(20_000, null))
        assertEquals(25_000L..30_000L, ReviewGaps.addRange(20_000, null, videoEndMs = 30_000))
        assertNull(ReviewGaps.addRange(20_000, 20_000))
        assertNull(ReviewGaps.addRange(20_000, null, videoEndMs = 24_000))
    }
}
