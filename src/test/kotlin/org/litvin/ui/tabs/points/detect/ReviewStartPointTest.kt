package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import kotlin.test.assertEquals

/**
 * The point that the review window selects when it opens (user bug, 2026-12-10: "Start review" of a finished run with
 * 126 points and none reviewed selected the LAST point, the point selected in the Points tab). No window.
 */
class ReviewStartPointTest {
    private fun auto(id: String, startMs: Int, checked: Boolean = false) =
        PointV1(id = id, startMs = startMs, endMs = startMs + 10_000, auto = AutoMarkV1(AutoKind.RALLY, 80, checked, 1))

    private val points = listOf(auto("p1", 0), auto("p2", 20_000), auto("p3", 40_000))

    private fun opened(selected: String?, points: List<PointV1>, fromPoint: Boolean = false) =
        reviewStartPoint(points, reviewSelectId(selected, points, fromPoint))?.id

    @Test
    fun `start review opens on the first point, not on the point selected in the Points tab`() {
        assertEquals("p1", opened(selected = "p3", points))
    }

    @Test
    fun `continue review opens on the first point not yet reviewed`() {
        val some = listOf(auto("p1", 0, checked = true), auto("p2", 20_000), auto("p3", 40_000))
        assertEquals("p2", opened(selected = "p3", some))
    }

    @Test
    fun `back to review with all points reviewed opens on the first point`() {
        val all = points.map { it.copy(auto = it.auto?.copy(checked = true)) }
        assertEquals("p1", opened(selected = "p3", all))
    }

    @Test
    fun `no selection opens on the first point to review`() {
        assertEquals("p1", opened(selected = null, points))
    }

    @Test
    fun `an open from a selected point keeps that point`() {
        assertEquals("p3", opened(selected = "p3", points, fromPoint = true))
    }
}
