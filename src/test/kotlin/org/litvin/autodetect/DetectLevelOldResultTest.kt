package org.litvin.autodetect

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * The level of a result made before the levels (A159). The user, 2026-12-10 (gap-program.md "Court image switch and
 * bounces"): the iPhone project, with a result of 2026-12-10 00:59 (before A159), showed no shots and no bounce marks on
 * the court image. Its settings have no "level", so the result was read as Medium, and the review window shows the shots
 * only for Advanced. A result of before with the shot chain is the full run, and before A159 the window showed its shots.
 */
class DetectLevelOldResultTest {
    /** The settings of the iPhone result of 2026-12-10 00:59, as detect.py wrote them. */
    private val iphone = mapOf<String, Any?>(
        "ballPass" to true, "threshold" to 0.5, "shortPoints" to false, "ballPasses" to "dim", "ballWeights" to "ball_e38.pth",
        "chain" to true, "endModel" to true, "courtTrack" to "", "netBand" to true, "range" to listOf(1184.589, 5545.787),
    )

    @Test
    fun `a result of before the levels with the shot chain is Advanced, so its shots show`() {
        assertEquals(DetectLevel.ADVANCED, DetectLevel.ofResult(iphone))
    }

    @Test
    fun `the level of a result with a level stays`() {
        assertEquals(DetectLevel.MEDIUM, DetectLevel.ofResult(iphone + ("level" to "medium")))
        assertEquals(DetectLevel.BASIC, DetectLevel.ofResult(iphone + ("level" to "basic")))
    }

    @Test
    fun `a result of before with no ball pass is Basic, and with no shot chain Medium`() {
        assertEquals(DetectLevel.BASIC, DetectLevel.ofResult(mapOf("ballPass" to false, "chain" to true)))
        assertEquals(DetectLevel.MEDIUM, DetectLevel.ofResult(mapOf("ballPass" to true)))
        assertEquals(DetectLevel.MEDIUM, DetectLevel.ofResult(mapOf("ballPass" to true, "chain" to false)))
    }
}
