package org.litvin.ui.tabs.points.ui

import org.litvin.points.CommentV1
import org.litvin.points.PointV1
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The zoom and the scroll of the Points timeline: the wheel, the buttons, the scroll bar, and the follow of the playhead. */
class TimelineZoomTest {
    private class Fixture(durationMs: Long, points: List<PointV1> = emptyList(), comments: List<CommentV1> = emptyList()) {
        var timeMs = 0L
        var selectedId: String? = null
        val seeks = mutableListOf<Long>()
        val timeline = SwingTimelineComponent(
            timeProvider = { timeMs },
            durationProvider = { durationMs },
            pointsProvider = { points },
            onSeekRequested = { seeks += it },
            commentsProvider = { comments },
            selectedPointIdProvider = { selectedId },
        ).apply { setSize(GUTTER + LANES, preferredSize.height) }

        fun wheel(x: Int, rotation: Int, modifiers: Int = 0) = timeline.dispatchEvent(
            MouseWheelEvent(timeline, MouseEvent.MOUSE_WHEEL, 0, modifiers, x, 30, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation),
        )

        /** A wheel event with a fractional rotation, as a touchpad gives it. */
        fun preciseWheel(x: Int, rotation: Double, modifiers: Int = 0) = timeline.dispatchEvent(
            MouseWheelEvent(
                timeline, MouseEvent.MOUSE_WHEEL, 0, modifiers, x, 30, x, 30, 0, false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation.toInt(), rotation,
            ),
        )

        fun press(x: Int, y: Int) = timeline.dispatchEvent(mouse(MouseEvent.MOUSE_PRESSED, x, y))
        fun drag(x: Int, y: Int) = timeline.dispatchEvent(mouse(MouseEvent.MOUSE_DRAGGED, x, y))
        fun release(x: Int, y: Int) = timeline.dispatchEvent(mouse(MouseEvent.MOUSE_RELEASED, x, y))

        fun click(x: Int, y: Int) {
            press(x, y)
            release(x, y)
        }

        fun clickButton(name: String) = timeline.zoomButtonCenterForTest(name).let { click(it.x, it.y) }

        fun paint() {
            val image = BufferedImage(timeline.width, timeline.height, BufferedImage.TYPE_INT_ARGB)
            val g = image.createGraphics()
            timeline.paint(g)
            g.dispose()
        }

        private fun mouse(id: Int, x: Int, y: Int): MouseEvent {
            val modifiers = if (id == MouseEvent.MOUSE_RELEASED) 0 else MouseEvent.BUTTON1_DOWN_MASK
            return MouseEvent(timeline, id, 0, modifiers, x, y, 1, false, MouseEvent.BUTTON1)
        }
    }

    @Test
    fun `ctrl and the wheel zoom at the pointer`() = onEdt {
        val f = Fixture(100_000)
        // The pointer is at a quarter of the track: at 25 s. One step up zooms in by 1.25.
        f.wheel(GUTTER + LANES / 4, -1, InputEvent.CTRL_DOWN_MASK)
        assertEquals(5_000L to 85_000L, f.timeline.viewForTest())
        // One step down zooms out at the same place.
        f.wheel(GUTTER + LANES / 4, 1, InputEvent.CTRL_DOWN_MASK)
        assertEquals(0L to 100_000L, f.timeline.viewForTest())
    }

    @Test
    fun `the meta key and the wheel also zoom, for macOS`() = onEdt {
        val f = Fixture(100_000)
        f.wheel(GUTTER, -1, InputEvent.META_DOWN_MASK)
        assertEquals(0L to 80_000L, f.timeline.viewForTest())
    }

    @Test
    fun `the wheel and shift with the wheel scroll a zoomed view, and the fit view stays`() = onEdt {
        val f = Fixture(100_000)
        f.wheel(GUTTER + 50, 1)
        assertEquals(0L to 100_000L, f.timeline.viewForTest())
        f.timeline.showSourceRangeForTest(0, 20_000)
        // One step scrolls a tenth of the view.
        f.wheel(GUTTER + 50, 1)
        assertEquals(2_000L to 22_000L, f.timeline.viewForTest())
        f.wheel(GUTTER + 50, 2, InputEvent.SHIFT_DOWN_MASK)
        assertEquals(6_000L to 26_000L, f.timeline.viewForTest())
        f.wheel(GUTTER + 50, -10)
        assertEquals(0L to 20_000L, f.timeline.viewForTest())
    }

    @Test
    fun `the mouse wheel with no key scrolls a zoomed view, and a step down goes to later times`() = onEdt {
        val f = Fixture(100_000)
        f.timeline.showSourceRangeForTest(40_000, 50_000)
        f.wheel(GUTTER + 50, 1)
        assertEquals(41_000L to 51_000L, f.timeline.viewForTest())
        f.wheel(GUTTER + 50, -3)
        assertEquals(38_000L to 48_000L, f.timeline.viewForTest())
    }

    /**
     * Java on Windows gives a horizontal swipe of a touchpad and a tilt of the mouse wheel (WM_MOUSEHWHEEL) as Shift +
     * wheel: a step to the right has the rotation +1. A probe with the bundled JDK showed this (2026-12-15).
     */
    @Test
    fun `a horizontal swipe or a wheel tilt scrolls in its direction`() = onEdt {
        val f = Fixture(100_000)
        f.timeline.showSourceRangeForTest(40_000, 50_000)
        f.wheel(GUTTER + 50, 1, InputEvent.SHIFT_DOWN_MASK)
        assertEquals(41_000L to 51_000L, f.timeline.viewForTest())
        f.wheel(GUTTER + 50, -2, InputEvent.SHIFT_DOWN_MASK)
        assertEquals(39_000L to 49_000L, f.timeline.viewForTest())
    }

    @Test
    fun `small touchpad steps move the view a little and do not round to 0`() = onEdt {
        val f = Fixture(100_000)
        f.timeline.showSourceRangeForTest(40_000, 50_000)
        f.preciseWheel(GUTTER + 50, 0.1)
        assertEquals(40_100L to 50_100L, f.timeline.viewForTest())
        f.preciseWheel(GUTTER + 50, -0.01, InputEvent.SHIFT_DOWN_MASK)
        assertEquals(40_090L to 50_090L, f.timeline.viewForTest())
        // A small step with Ctrl zooms a little at the pointer, the left edge of the track: 20 s / 1.25^0.1 = 19.56 s.
        f.timeline.showSourceRangeForTest(40_000, 60_000)
        f.preciseWheel(GUTTER, -0.1, InputEvent.CTRL_DOWN_MASK)
        val (start, end) = f.timeline.viewForTest()
        assertEquals(40_000L, start)
        assertTrue(end - start in 19_500L..19_600L, "the view was ${end - start} ms")
    }

    @Test
    fun `in the fit view the wheel goes to the parent, and in a zoomed view it does not`() = onEdt {
        val f = Fixture(100_000)
        var parentWheels = 0
        javax.swing.JPanel(null).apply {
            addMouseWheelListener { parentWheels++ }
            add(f.timeline)
        }
        f.wheel(GUTTER + 50, 1)
        assertEquals(1, parentWheels)
        assertEquals(0L to 100_000L, f.timeline.viewForTest())
        f.timeline.showSourceRangeForTest(40_000, 50_000)
        f.wheel(GUTTER + 50, 1)
        assertEquals(1, parentWheels)
        assertEquals(41_000L to 51_000L, f.timeline.viewForTest())
    }

    @Test
    fun `the zoom buttons zoom in, zoom out, and show the whole timeline`() = onEdt {
        val f = Fixture(100_000)
        f.timeMs = 50_000
        f.paint()
        // Zoom out and fit do nothing in the fit view.
        f.clickButton("OUT")
        f.clickButton("FIT")
        assertEquals(0L to 100_000L, f.timeline.viewForTest())
        // Zoom in keeps the playhead in place.
        f.clickButton("IN")
        assertEquals(25_000L to 75_000L, f.timeline.viewForTest())
        f.clickButton("IN")
        assertEquals(37_500L to 62_500L, f.timeline.viewForTest())
        f.clickButton("OUT")
        assertEquals(25_000L to 75_000L, f.timeline.viewForTest())
        f.clickButton("FIT")
        assertEquals(0L to 100_000L, f.timeline.viewForTest())
        assertEquals(emptyList(), f.seeks, "a click on a button does not seek")
    }

    @Test
    fun `in a zoomed view a click seeks to the time under the pointer, and the marks use the view`() = onEdt {
        val points = listOf(PointV1("p1", 5_000, 6_000), PointV1("p2", 40_000, 41_000))
        val f = Fixture(100_000, points)
        f.timeline.showSourceRangeForTest(0, 10_000)
        val y = f.timeline.marksTrackCenterYForTest()
        // 10 s on 200 px: the point p1 is from x 100 to x 120.
        assertEquals("p1", f.timeline.markAtForTest(GUTTER + 110, y)?.id)
        // In the fit view, p2 is at x 80. In this view, it is out of the track.
        assertNull(f.timeline.markAtForTest(GUTTER + 80, y))
        f.click(GUTTER + 150, f.timeline.videoTrackTopForTest() + 2)
        assertEquals(listOf(7_500L, 7_500L), f.seeks)
    }

    @Test
    fun `during play the view pages, and a seek brings the playhead to the center`() = onEdt {
        val f = Fixture(100_000)
        f.timeline.showSourceRangeForTest(0, 10_000)
        f.timeMs = 9_900
        f.paint()
        assertEquals(0L to 10_000L, f.timeline.viewForTest())
        // A small step out of the view: the view pages, and the playhead is 5 % after the left edge.
        f.timeMs = 10_100
        f.paint()
        assertEquals(9_600L to 19_600L, f.timeline.viewForTest())
        // A jump: the playhead goes to the center.
        f.timeMs = 50_000
        f.paint()
        assertEquals(45_000L to 55_000L, f.timeline.viewForTest())
        assertTrue(f.timeline.playheadXForTest() in GUTTER..GUTTER + LANES)
    }

    @Test
    fun `the view does not move when the user scrolls while the playhead stops`() = onEdt {
        val f = Fixture(100_000)
        f.timeline.showSourceRangeForTest(0, 10_000)
        f.timeMs = 5_000
        f.paint()
        f.wheel(GUTTER + 50, 30)
        f.paint()
        f.paint()
        assertEquals(30_000L to 40_000L, f.timeline.viewForTest())
    }

    @Test
    fun `a new selected point out of the view comes into the view`() = onEdt {
        val points = listOf(PointV1("p1", 60_000, 62_000))
        val f = Fixture(100_000, points)
        f.timeline.showSourceRangeForTest(0, 10_000)
        f.paint()
        f.selectedId = "p1"
        f.paint()
        assertEquals(56_000L to 66_000L, f.timeline.viewForTest())
    }

    @Test
    fun `the scroll bar shows the view, and a drag of the thumb moves the view`() = onEdt {
        val f = Fixture(100_000)
        assertNull(f.timeline.scrollBarThumbForTest(), "the fit view has no scroll bar")
        f.timeline.showSourceRangeForTest(0, 10_000)
        val thumb = assertNotNull(f.timeline.scrollBarThumbForTest())
        assertEquals(GUTTER, thumb.x)
        assertEquals(SwingTimelineComponent.MIN_THUMB_PX, thumb.width)
        assertTrue(thumb.y >= f.timeline.scrollBarTopForTest())
        // The thumb has 176 px of free room for 90 s of offset. A drag of 88 px moves the view by 45 s.
        val y = thumb.y + 1
        f.press(thumb.x + 12, y)
        f.drag(thumb.x + 12 + 88, y)
        f.release(thumb.x + 12 + 88, y)
        assertEquals(45_000L to 55_000L, f.timeline.viewForTest())
        // A press next to the thumb moves the thumb there.
        f.click(GUTTER + 12, y)
        assertEquals(0L to 10_000L, f.timeline.viewForTest())
        assertEquals(emptyList(), f.seeks, "the scroll bar does not seek")
    }

    @Test
    fun `a zoom does not change the height of the timeline`() = onEdt {
        // In the fit view, the labels of the two comments touch: two lanes. In the zoom, they have room on one lane.
        val comments = listOf(CommentV1(1, 50_000, 1_000, "A", "#FFFFFF"), CommentV1(2, 52_000, 1_000, "B", "#FFFFFF"))
        val f = Fixture(100_000, comments = comments)
        val height = f.timeline.preferredSize.height
        assertEquals(2, f.timeline.commentLaneCountForTest())
        f.timeline.showSourceRangeForTest(45_000, 55_000)
        assertEquals(listOf(0, 0), f.timeline.commentMarkerLayoutsForTest().map { it.lane })
        assertEquals(2, f.timeline.commentLaneCountForTest())
        assertEquals(height, f.timeline.preferredSize.height)
    }

    @Test
    fun `a comment out of the view has no label`() = onEdt {
        val comments = listOf(CommentV1(1, 5_000, 1_000, "A", "#FFFFFF"), CommentV1(2, 80_000, 1_000, "B", "#FFFFFF"))
        val f = Fixture(100_000, comments = comments)
        f.timeline.showSourceRangeForTest(0, 10_000)
        assertEquals(listOf(1), f.timeline.commentMarkerLayoutsForTest().map { it.id })
    }

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private companion object {
        val GUTTER = SwingTimelineComponent.GUTTER
        const val LANES = 200
    }
}
