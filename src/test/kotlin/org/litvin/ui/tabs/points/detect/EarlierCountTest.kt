package org.litvin.ui.tabs.points.detect

import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The count under the clips of step 0 (the author, 2026-12-18: design/detect-earlier-run). */
class EarlierCountTest {
    private fun points(reviewed: Int, count: Int) = (0 until count).map { i ->
        PointV1(id = "p$i", startMs = i * 10_000, endMs = i * 10_000 + 5_000, auto = AutoMarkV1(AutoKind.RALLY, checked = i < reviewed))
    }

    @Test
    fun `all reviewed, the review in progress, and not reviewed`() {
        assertEquals(ClipsCount("38", "points, all reviewed"), FocusPages.earlierCount(points(38, 38)))
        val open = FocusPages.earlierCount(points(12, 38))
        assertEquals("12 of 38", open.big)
        assertEquals("points reviewed", open.sub)
        assertEquals(12.0 / 38, open.part!!, 1e-9)
        val fresh = FocusPages.earlierCount(points(0, 38))
        assertEquals(ClipsCount("38", "points, not reviewed yet"), fresh)
        assertNull(fresh.part)
    }

    @Test
    fun `the clips picture with a count is higher than the clips of the Result step`() {
        assertEquals(150.0, ClipsArt().designHeight)
        val art = ClipsArt(check = false, count = ClipsCount("38", "points, not reviewed yet"))
        assertEquals(true, art.designHeight > 200.0)
    }
}
