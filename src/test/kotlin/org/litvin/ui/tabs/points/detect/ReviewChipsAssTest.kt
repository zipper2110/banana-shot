package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.geom.Rectangle2D

class ReviewChipsAssTest {
    @Test
    fun `the chips are at the top right of the video, 12 px from the edges and 6 px apart (the user, 2026-12-17)`() {
        val chips = listOf(VideoChip("Point 5 of 38", VideoChip.Kind.POINT), VideoChip("Serve side: ad", VideoChip.Kind.SIDE))
        val area = Rectangle2D.Double(100.0, 50.0, 1000.0, 562.5)
        val (point, side) = ReviewChipsAss.place(chips, area)
        assertEquals(1100.0 - 12.0, side.x + side.width, 0.01)
        assertEquals(62.0, side.y, 0.01)
        assertEquals(side.x - 6.0, point.x + point.width, 0.01)
        assertTrue(point.width > 2 * ReviewChipsAss.PAD_X)
        // At 125 %, the sizes are in overlay pixels
        val scaled = ReviewChipsAss.place(chips, area, 1.25).last()
        assertEquals(1100.0 - 15.0, scaled.x + scaled.width, 0.01)
        assertEquals(ReviewChipsAss.HEIGHT * 1.25, scaled.height, 0.01)
        // A box and a text for each chip, in the order of the list
        val events = ReviewChipsAss.events(chips, area)
        assertEquals(4, events.size)
        assertTrue(events[1].endsWith("Point 5 of 38"), events[1])
        assertTrue(events[3].endsWith("Serve side: ad"), events[3])
        assertEquals(emptyList<String>(), ReviewChipsAss.events(emptyList(), area))
    }
}
