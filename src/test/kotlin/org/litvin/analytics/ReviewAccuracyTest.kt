package org.litvin.analytics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewAccuracyTest {
    @Test
    fun `a percent bucket holds its lower limit, and 100 holds only the exact value`() {
        val cases = mapOf(
            0.0 to "lt50", 0.5 to "lt50", 1.0 to "lt50", 49.9 to "lt50", 50.0 to "50_55", 79.9 to "75_80", 80.0 to "80_82",
            81.99 to "80_82", 82.0 to "82_84", 97.99 to "96_98", 98.0 to "98_100", 99.9 to "98_100", 100.0 to "100",
        )
        cases.forEach { (percent, key) -> assertEquals(key, ReviewAccuracy.percentBucket(percent), "$percent") }
    }

    @Test
    fun `a share bucket holds its lower limit, and 0 holds only the exact value`() {
        val cases = mapOf(
            0.0 to "0", 0.5 to "0_1", 1.0 to "1_2", 2.99 to "2_3", 3.0 to "3_5", 7.0 to "7_10", 9.99 to "7_10",
            29.9 to "20_30", 30.0 to "30p", 49.9 to "30p", 50.0 to "30p", 79.9 to "30p", 80.0 to "30p", 99.9 to "30p", 100.0 to "30p",
        )
        cases.forEach { (percent, key) -> assertEquals(key, ReviewAccuracy.shareBucket(percent), "$percent") }
    }

    @Test
    fun `the percent comes from the exact counts, and a whole of 0 gives no value`() {
        assertEquals(100.0, ReviewAccuracy.percent(37, 37))
        assertEquals("100", ReviewAccuracy.percentBucket(ReviewAccuracy.percent(37, 37)!!))
        assertEquals("98_100", ReviewAccuracy.percentBucket(ReviewAccuracy.percent(999, 1000)!!))
        assertEquals("80_82", ReviewAccuracy.percentBucket(ReviewAccuracy.percent(4, 5)!!))       // exactly 80
        assertEquals("0", ReviewAccuracy.shareBucket(ReviewAccuracy.percent(0, 12)!!))
        assertEquals("0_1", ReviewAccuracy.shareBucket(ReviewAccuracy.percent(1, 200)!!))
        assertNull(ReviewAccuracy.percent(0, 0))
    }

    @Test
    fun `the review keys are on the essential level and in the detection keys`() {
        val keys = AnalyticsSchema.DETECT_REVIEW_KEYS
        assertEquals(8 + 2 * 18 + 3 * 11, keys.size)
        assertTrue("detect_rev_done_table_tennis_doubles" in keys)
        assertTrue("detect_rev_kept_lt50" in keys && "detect_rev_serve_100" in keys && "detect_rev_bounds_30p" in keys)
        assertTrue(AnalyticsSchema.DETECT_KEYS.containsAll(keys))
        assertTrue(AnalyticsSchema.ESSENTIAL_KEYS.containsAll(keys))
        assertTrue(AnalyticsLevel.ESSENTIAL.counterKeys.containsAll(keys))
    }

    @Test
    fun `the review event takes the counts, and each percent has its own whole`() {
        val event = AnalyticsEvent.DetectReviewDone.fromCounts(
            AnalyticsEvent.Sport.TENNIS, doubles = false,
            detected = 40, kept = 38, serveReads = 0, serveMatched = 0, final = 42, back = 1, added = 3, moved = 19,
        )
        assertEquals(95.0, event.keptPercent)                                    // 38 of the 40 detected points
        assertNull(event.servePercent)                                           // no sure serve read
        assertEquals(100.0 / 42, event.backPercent)                              // of the final points
        assertEquals(300.0 / 42, event.addedPercent)
        assertEquals(50.0, event.boundsPercent)                                  // 19 of the 38 kept points
    }
}
