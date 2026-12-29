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
    fun `a winner probability under 0_85 is not sure, else the confidence level decides`() {
        assertEquals(AdvancedReview.Sure(2, true), AdvancedReview.sureOf(rally))                         // 0.75
        assertEquals(AdvancedReview.Sure(3, false), AdvancedReview.sureOf(rally.copy(confidence = 0.85)))
        assertEquals(AdvancedReview.Sure(2, true), AdvancedReview.sureOf(rally.copy(confidence = 0.849)))
        assertEquals(AdvancedReview.Sure(4, false), AdvancedReview.sureOf(rally.copy(confidence = 0.97)))
        assertEquals(AdvancedReview.Sure(0, true), AdvancedReview.sureOf(rally.copy(confidence = 0.55)))
        // no probability: the confidence level (0 to 4)
        assertEquals(AdvancedReview.Sure(1, true), AdvancedReview.sureOf(rally.copy(confidence = null, confidentLevel = 1)))
        assertEquals(AdvancedReview.Sure(4, false), AdvancedReview.sureOf(rally.copy(confidence = null, confidentLevel = 9)))
        assertNull(AdvancedReview.sureOf(rally.copy(confidentLevel = null, confidence = null)))
    }

    @Test
    fun `the detected winner follows the players of the import and a later swap of the near end`() {
        val point = org.litvin.points.PointV1(id = "a", startMs = 0, endMs = 1000, auto = org.litvin.points.AutoMarkV1(org.litvin.points.AutoKind.RALLY, null, false))
        val detection = PointDetection(rally.copy(p1Near = true), swapped = false, level = DetectLevel.ADVANCED)
        assertEquals(1, AdvancedReview.nearPlayer(point, detection))
        assertEquals(1, AdvancedReview.detectedWinner(point, detection))
        assertEquals(2, AdvancedReview.detectedWinner(point, detection.copy(swapped = true)))
        val swapped = point.copy(auto = point.auto!!.copy(nearPlayer = 2))
        assertEquals(2, AdvancedReview.nearPlayer(swapped, detection))
        assertEquals(2, AdvancedReview.detectedWinner(swapped, detection))
        assertNull(AdvancedReview.detectedWinner(point, detection.copy(rally = rally.copy(winner = null))))
    }

    @Test
    fun `the list shows an ending only on a checked point, and the serve fault always`() {
        assertNull(AdvancedReview.listEnding(Ending.WINNER, checked = false))
        assertEquals(Ending.WINNER, AdvancedReview.listEnding(Ending.WINNER, checked = true))
        assertEquals(Ending.SERVE_FAULT, AdvancedReview.listEnding(Ending.SERVE_FAULT, checked = false))
        assertNull(AdvancedReview.listEnding(null, checked = true))
    }
}
