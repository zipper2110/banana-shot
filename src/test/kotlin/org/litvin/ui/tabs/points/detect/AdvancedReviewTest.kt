package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.PointDetection
import org.litvin.scoring.Ending
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Step 5 of the advanced plan: the gate and the limits of the advanced review tools ([AdvancedReview]). */
class AdvancedReviewTest {
    private val rally = DetectedRally(start = 1.0, end = 5.0, winner = "P1", confidence = 0.75, confidentLevel = 2)

    @Test
    fun `only the paid app and an Advanced result give the rally to the advanced tools`() {
        val advanced = PointDetection(rally, swapped = false, level = DetectLevel.ADVANCED)
        assertEquals(rally, AdvancedReview.rallyOf(advanced, paid = true))
        assertNull(AdvancedReview.rallyOf(advanced, paid = false))
        assertNull(AdvancedReview.rallyOf(advanced.copy(level = DetectLevel.BASIC), paid = true))
        assertNull(AdvancedReview.rallyOf(advanced.copy(level = DetectLevel.MEDIUM), paid = true))
        assertNull(AdvancedReview.rallyOf(null, paid = true))
    }

    @Test
    fun `the sure bars come from the confidence level, else from the winner confidence`() {
        assertEquals(AdvancedReview.Sure(2, false), AdvancedReview.sureOf(rally))
        assertEquals(AdvancedReview.Sure(1, true), AdvancedReview.sureOf(rally.copy(confidentLevel = 1)))
        assertEquals(AdvancedReview.Sure(4, false), AdvancedReview.sureOf(rally.copy(confidentLevel = 9)))
        assertEquals(AdvancedReview.Sure(2, false), AdvancedReview.sureOf(rally.copy(confidentLevel = null)))
        assertEquals(AdvancedReview.Sure(0, true), AdvancedReview.sureOf(rally.copy(confidentLevel = null, confidence = 0.55)))
        assertNull(AdvancedReview.sureOf(rally.copy(confidentLevel = null, confidence = null)))
    }

    @Test
    fun `the list shows an ending only on a checked point, and the serve fault always`() {
        assertNull(AdvancedReview.listEnding(Ending.WINNER, checked = false))
        assertEquals(Ending.WINNER, AdvancedReview.listEnding(Ending.WINNER, checked = true))
        assertEquals(Ending.SERVE_FAULT, AdvancedReview.listEnding(Ending.SERVE_FAULT, checked = false))
        assertNull(AdvancedReview.listEnding(null, checked = true))
    }
}
