package org.litvin.ui.tabs.points.ui

import org.litvin.adjustments.TrimRange
import org.litvin.points.PointV1
import org.litvin.points.ReplayTimeline
import org.litvin.points.ReplayV1
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The zoom and scroll math of the Points timeline: [TimelineView], [TimelineTicks], and the view of [TimelineScale]. */
class TimelineViewTest {
    private val total = 100_000L

    private fun view(offset: Long, span: Long) = TimelineView().apply { showRange(offset, offset + span, total) }

    private fun TimelineView.range(totalMs: Long = total) = offsetMs(totalMs) to offsetMs(totalMs) + spanMs(totalMs)

    @Test
    fun `a new view is the fit view`() {
        val view = TimelineView()
        assertTrue(view.isFit(total))
        assertEquals(0L to total, view.range())
    }

    @Test
    fun `a zoom keeps the time under the pointer in place`() {
        val view = TimelineView()
        // The pointer is at a quarter of the track: at 25 s.
        assertTrue(view.zoomAt(2.0, 0.25, total))
        assertEquals(12_500L to 62_500L, view.range())
        // A zoom out at the same place goes back.
        assertTrue(view.zoomAt(0.5, 0.25, total))
        assertTrue(view.isFit(total))
    }

    @Test
    fun `the zoom stops at 10 s across the track and at the fit view`() {
        val view = TimelineView()
        view.zoomAt(1_000.0, 0.5, total)
        assertEquals(TimelineView.MIN_SPAN_MS, view.spanMs(total))
        assertTrue(view.isMaxZoom(total))
        assertFalse(view.zoomAt(2.0, 0.5, total), "no zoom after the limit")
        view.zoomAt(0.000_1, 0.5, total)
        assertTrue(view.isFit(total))
        assertEquals(0L, view.offsetMs(total))
        assertFalse(view.zoomAt(0.5, 0.5, total), "no zoom out of the fit view")
    }

    @Test
    fun `a timeline of 10 s or less has no zoom`() {
        val view = TimelineView()
        assertFalse(view.zoomAt(2.0, 0.5, 8_000))
        assertTrue(view.isFit(8_000))
        assertTrue(view.isMaxZoom(8_000))
    }

    @Test
    fun `a scroll stays in the timeline`() {
        val view = view(0, 10_000)
        assertFalse(view.scrollBy(-5_000, total), "no scroll before the start")
        assertTrue(view.scrollBy(1_000_000, total))
        assertEquals(90_000L to total, view.range())
        assertTrue(view.scrollTo(-50, total))
        assertEquals(0L to 10_000L, view.range())
    }

    @Test
    fun `the fit view does not scroll`() {
        val view = TimelineView()
        assertFalse(view.scrollBy(5_000, total))
        assertEquals(0L to total, view.range())
    }

    @Test
    fun `a range out of the view comes to the center and a range in the view stays`() {
        val view = view(0, 10_000)
        assertTrue(view.reveal(50_000, 52_000, total))
        assertEquals(46_000L to 56_000L, view.range())
        assertFalse(view.reveal(47_000, 48_000, total))
        // A range longer than the view starts near the left edge.
        assertTrue(view.reveal(70_000, 90_000, total))
        assertEquals(69_500L to 79_500L, view.range())
    }

    @Test
    fun `a page puts the playhead near the left edge`() {
        val view = view(0, 10_000)
        assertTrue(view.pageTo(10_100, total))
        assertEquals(9_600L to 19_600L, view.range())
    }

    @Test
    fun `the view keeps its values and clamps them when the total changes`() {
        val view = view(85_000, 10_000)
        assertEquals(40_000L to 50_000L, view.range(50_000))
        assertEquals(85_000L to 95_000L, view.range(total))
    }

    @Test
    fun `the ruler step adapts to the zoom`() {
        // 2.5 h on 1500 px: 6 s for each pixel. The labels need 80 px: a step of 10 min.
        assertEquals(600_000L, TimelineTicks.step(6_000.0, 80.0))
        // 10 s on 1000 px: a step of 1 s.
        assertEquals(1_000L, TimelineTicks.step(10.0, 80.0))
        assertEquals(listOf(10_000L, 20_000L, 30_000L), TimelineTicks.ticks(5_500, 31_000, 10_000))
        assertEquals(listOf(0L, 10_000L), TimelineTicks.ticks(0, 10_000, 10_000))
        assertEquals(emptyList(), TimelineTicks.ticks(1_000, 9_000, 10_000))
    }

    // ---- The view of the scale ----

    // A point from 2 s to 4 s with one replay of 2 s at half speed: the replay adds 4 s. The play time is 14 s.
    private val point = PointV1("p1", 2_000, 4_000, replays = listOf(ReplayV1(2_000, 4_000, speed = 0.5)))

    @Test
    fun `a view of the scale shows its part of the play time across the track`() {
        val scale = TimelineScale(ReplayTimeline(listOf(point)), 10_000)
        scale.show(6_000, 4_000)
        assertEquals(6_000, scale.viewStartMs)
        assertEquals(10_000, scale.viewEndMs)
        assertEquals(0, scale.xAtPlay(6_000, 0, 400))
        assertEquals(200, scale.xAtPlay(8_000, 0, 400))
        assertEquals(400, scale.xAtPlay(10_000, 0, 400))
        assertEquals(-200, scale.xAtPlay(4_000, 0, 400), "a time before the view is left of the track")
        assertEquals(8_000, scale.playAtX(200, 0, 400))
        assertEquals(6_000, scale.playAtX(-50, 0, 400), "an x left of the track gives the left edge")
        assertEquals(10_000, scale.playAtX(450, 0, 400))
    }

    @Test
    fun `x and play time go there and back in a view`() {
        val scale = TimelineScale(ReplayTimeline(listOf(point)), 10_000)
        scale.show(3_000, 5_000)
        for (x in 0..400 step 8) {
            val back = scale.xAtPlay(scale.playAtX(x + 100, 100, 400), 100, 400)
            assertTrue(abs(back - (x + 100)) <= 1, "x $x came back as ${back - 100}")
        }
    }

    @Test
    fun `a replay block moves and grows with the view`() {
        val scale = TimelineScale(ReplayTimeline(listOf(point)), 10_000)
        val block = scale.blocks.single()
        assertEquals(4_000, block.startMs)
        assertEquals(8_000, block.endMs)
        scale.show(2_000, 4_000)
        assertEquals(200, scale.xAtPlay(block.startMs, 0, 400))
        assertEquals(600, scale.xAtPlay(block.endMs, 0, 400), "the block end is right of the track")
        // A time in the block maps to the point end. A source time after the block skips it.
        assertEquals(4_000, scale.sourceAt(scale.playAtX(300, 0, 400)))
        scale.show(8_000, 4_000)
        assertEquals(100, scale.xAtSource(5_000, 0, 400))
    }

    @Test
    fun `a view of a trimmed scale stays in the trim`() {
        // The window is 3 s to 6 s of the source, and the replay of 4 s: 7 s of play time.
        val trimmed = TimelineScale(ReplayTimeline(listOf(point)), 10_000, TrimRange(3_000, 6_000))
        trimmed.show(1_000, 3_000)
        assertEquals(4_000, trimmed.viewStartMs)
        assertEquals(7_000, trimmed.viewEndMs)
        assertEquals(0, trimmed.xAtSource(4_000, 0, 30))
        // The view cannot go after the trim end.
        trimmed.show(10_000, 3_000)
        assertEquals(7_000, trimmed.viewStartMs)
        assertEquals(10_000, trimmed.viewEndMs)
        assertEquals(6_000, trimmed.viewSourceEndMs)
        assertEquals(30, trimmed.xAtSource(6_000, 0, 30))
    }
}
