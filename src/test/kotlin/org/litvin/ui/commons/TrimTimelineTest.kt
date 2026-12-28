package org.litvin.ui.commons

import org.litvin.adjustments.TrimRange
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The trim timeline under the video on the Trim sub-tab (B-62). */
class TrimTimelineTest {
    private val seeks = mutableListOf<Long>()
    private val commits = mutableListOf<Pair<TrimEnd, Long>>()
    private val previews = mutableListOf<Pair<TrimEnd, Long?>>()
    private val timeline = TrimTimeline(
        onSeek = { seeks += it },
        onCommit = { end, ms -> commits += end to ms },
        onPreview = { end, ms -> previews += end to ms },
    ).apply {
        setSize(800, preferredSize.height)
        render(DURATION, TrimRange(10_000, 50_000), listOf(5_000L to 8_000L, 20_000L to 25_000L))
    }

    private fun mouse(id: Int, x: Int) {
        val modifiers = if (id == MouseEvent.MOUSE_RELEASED) 0 else MouseEvent.BUTTON1_DOWN_MASK
        val event = MouseEvent(timeline, id, 0L, modifiers, x, timeline.trackMiddle, 1, false, MouseEvent.BUTTON1)
        timeline.dispatchEvent(event)
    }

    private fun onEdt(body: () -> Unit) = SwingUtilities.invokeAndWait(body)

    @Test
    fun `a drag of the start handle seeks with it and the release commits the new start`() = onEdt {
        val from = timeline.handleX(TrimEnd.START)
        mouse(MouseEvent.MOUSE_PRESSED, from)
        mouse(MouseEvent.MOUSE_DRAGGED, from + 40)
        mouse(MouseEvent.MOUSE_RELEASED, from + 40)
        val (end, ms) = commits.single()
        assertEquals(TrimEnd.START, end)
        assertTrue(ms in 12_000L..14_000L, "start $ms")
        assertEquals(ms, seeks.last())
    }

    @Test
    fun `a handle cannot pass the other handle`() = onEdt {
        val from = timeline.handleX(TrimEnd.END)
        mouse(MouseEvent.MOUSE_PRESSED, from)
        mouse(MouseEvent.MOUSE_DRAGGED, 0)
        mouse(MouseEvent.MOUSE_RELEASED, 0)
        assertEquals(TrimEnd.END to 10_000L + TrimRange.MIN_LENGTH_MS, commits.single())
    }

    @Test
    fun `a click on the track seeks and does not change the trim`() = onEdt {
        mouse(MouseEvent.MOUSE_PRESSED, 400)
        mouse(MouseEvent.MOUSE_RELEASED, 400)
        assertEquals(emptyList(), commits)
        assertTrue(seeks.single() in 29_000L..31_000L, "seek ${seeks.single()}")
    }

    @Test
    fun `a click on a handle with no move changes nothing`() = onEdt {
        TrimEnd.entries.forEach { end ->
            val x = timeline.handleX(end)
            mouse(MouseEvent.MOUSE_PRESSED, x)
            mouse(MouseEvent.MOUSE_RELEASED, x)
            assertEquals(x, timeline.handleX(end), "the $end handle stays")
        }
        assertEquals(emptyList(), commits)
        assertEquals(emptyList(), previews)
        assertEquals(emptyList(), seeks)
    }

    @Test
    fun `a click on a handle after a drag of the other handle changes nothing`() = onEdt {
        // The user, 2026-12-28 (Mac): a click on the start handle after a drag of the end handle set the start to the
        // time of the old drag, and the trim was lost.
        val endX = timeline.handleX(TrimEnd.END)
        mouse(MouseEvent.MOUSE_PRESSED, endX)
        mouse(MouseEvent.MOUSE_DRAGGED, endX - 40)
        mouse(MouseEvent.MOUSE_RELEASED, endX - 40)
        val (_, newEnd) = commits.single()
        assertEquals(TrimEnd.END to null, previews.last(), "the release ends the preview")
        timeline.render(DURATION, TrimRange(10_000, newEnd), listOf(5_000L to 8_000L, 20_000L to 25_000L))
        commits.clear()
        previews.clear()

        val startX = timeline.handleX(TrimEnd.START)
        mouse(MouseEvent.MOUSE_PRESSED, startX)
        mouse(MouseEvent.MOUSE_RELEASED, startX)
        assertEquals(emptyList(), commits)
        assertEquals(emptyList(), previews)
        assertEquals(startX, timeline.handleX(TrimEnd.START))

        // A drag that starts after this click begins at the real start, not at the time of the old drag.
        mouse(MouseEvent.MOUSE_PRESSED, startX)
        mouse(MouseEvent.MOUSE_DRAGGED, startX + 40)
        mouse(MouseEvent.MOUSE_RELEASED, startX + 40)
        val (end, ms) = commits.single()
        assertEquals(TrimEnd.START, end)
        assertTrue(ms in 12_000L..14_000L, "start $ms")
    }

    private companion object {
        const val DURATION = 60_000L
    }
}
