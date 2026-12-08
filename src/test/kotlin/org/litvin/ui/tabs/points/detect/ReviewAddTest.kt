package org.litvin.ui.tabs.points.detect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Tests of the range of a new point after a point (A93). */
class ReviewAddTest {
    @Test
    fun `a long gap gives the gap minus 5 s at each end`() {
        assertEquals(25_000L..55_000L, ReviewAdd.rangeAfter(20_000, 60_000, 600_000))
        assertEquals(25_000L..28_001L, ReviewAdd.rangeAfter(20_000, 33_001, 600_000))     // just over 13 s
    }

    @Test
    fun `a gap of 13 s or less gives the full gap`() {
        assertEquals(20_000L..33_000L, ReviewAdd.rangeAfter(20_000, 33_000, 600_000))
        assertEquals(20_000L..22_000L, ReviewAdd.rangeAfter(20_000, 22_000, 600_000))
    }

    @Test
    fun `no next point gives 15 s, not past the video end`() {
        assertEquals(25_000L..40_000L, ReviewAdd.rangeAfter(20_000, null, 600_000))
        assertEquals(25_000L..32_000L, ReviewAdd.rangeAfter(20_000, null, 32_000))
        assertEquals(25_000L..40_000L, ReviewAdd.rangeAfter(20_000, null, 0))            // the video end is not known
    }

    @Test
    fun `no room gives no range`() {
        assertNull(ReviewAdd.rangeAfter(20_000, 20_200, 600_000))                         // the points almost touch
        assertNull(ReviewAdd.rangeAfter(20_000, 19_000, 600_000))                         // they overlap
        assertNull(ReviewAdd.rangeAfter(20_000, null, 25_200))                            // at the video end
    }
}
