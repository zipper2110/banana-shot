package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.litvin.ui.tabs.points.detect.ReviewFaultCheck.Point

/** The fault check of the review (the user, 2026-12-22): the limits 10 s, 15 s and 30 s, and what breaks a pair. */
class ReviewFaultCheckTest {
    private fun p(id: String, start: Double, end: Double, near: Boolean? = true, side: String? = "deuce", spot: Double? = null) =
        Point(id, start, end, near, side, spot)

    private fun marks(vararg points: Point?, shown: List<ClosedFloatingPointRange<Double>> = emptyList(), doubles: Boolean = false) =
        ReviewFaultCheck.marks(points.toList(), shown, doubles)

    @Test
    fun `a pair of the same server and side 15 to 30 s apart gets a mark on the first point`() {
        assertEquals(mapOf("a" to "b"), marks(p("a", 0.0, 8.0), p("b", 23.1, 30.0)))           // 15.1 s
        assertEquals(mapOf("a" to "b"), marks(p("a", 0.0, 8.0), p("b", 38.0, 45.0)))           // 30 s: the limit
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 8.0), p("b", 38.1, 45.0)))  // 30.1 s
        // 15 s and less: the fault rule of the run removed a short row; no mark
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 10.0), p("b", 25.0, 30.0)))
    }

    @Test
    fun `a long row that the fault rule keeps gets the same mark`() {
        assertEquals(mapOf("a" to "b"), marks(p("a", 0.0, 10.5), p("b", 20.0, 30.0)))           // 10.5 s, gap 9.5 s
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 10.0), p("b", 20.0, 30.0))) // 10 s: the rule removes it
    }

    @Test
    fun `no mark for another end or side, a read that is not sure, or another server spot in doubles`() {
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 8.0), p("b", 30.0, 40.0, side = "ad")))
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 8.0), p("b", 30.0, 40.0, near = false)))
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 8.0, side = null), p("b", 30.0, 40.0)))
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 8.0, spot = 1.0), p("b", 30.0, 40.0, spot = 2.5), doubles = true))
        assertEquals(mapOf("a" to "b"), marks(p("a", 0.0, 8.0, spot = 1.0), p("b", 30.0, 40.0, spot = 1.8), doubles = true))
        // a result of before has no spot: the end and the side only
        assertEquals(mapOf("a" to "b"), marks(p("a", 0.0, 8.0), p("b", 30.0, 40.0, spot = 2.5), doubles = true))
    }

    @Test
    fun `a possible point in the gap, or a point between with no run read, breaks the pair`() {
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 8.0), p("b", 30.0, 40.0), shown = listOf(14.0..20.0)))
        assertEquals(mapOf("a" to "b"), marks(p("a", 0.0, 8.0), p("b", 30.0, 40.0), shown = listOf(40.0..45.0)))  // after b
        assertEquals(emptyMap<String, String>(), marks(p("a", 0.0, 8.0), null, p("b", 30.0, 40.0)))
    }
}
