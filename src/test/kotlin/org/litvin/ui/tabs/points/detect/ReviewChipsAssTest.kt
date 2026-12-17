package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.geom.Rectangle2D

class ReviewChipsAssTest {
    @Test
    fun `the chips are at the top right of the video, 12 px from the edges and 6 px apart (the user, 2026-12-17)`() {
        val chips = listOf(VideoChip("Point 5 of 38", VideoChip.Kind.POINT), VideoChip("Ad side", VideoChip.Kind.SIDE))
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
        assertTrue(events[3].endsWith("Ad side"), events[3])
        assertEquals(emptyList<String>(), ReviewChipsAss.events(emptyList(), area))
    }

    @Test
    fun `the chips keep away from the scoreboard (the user, 2026-12-18)`() {
        val chips = listOf(VideoChip("Point 1 of 146", VideoChip.Kind.POINT), VideoChip("Deuce side", VideoChip.Kind.SIDE))
        val area = Rectangle2D.Double(100.0, 50.0, 1000.0, 562.5)
        fun boxes(board: Rectangle2D.Double?) = ReviewChipsAss.place(chips, area, board = board)
        fun cornerOf(board: Rectangle2D.Double?): String {
            val row = boxes(board)
            val top = row.first().y < area.centerY
            val right = row.last().x + row.last().width > area.centerX
            return (if (top) "top " else "bottom ") + (if (right) "right" else "left")
        }
        // No board: the top right, as before
        assertEquals("top right", cornerOf(null))
        assertEquals(boxes(null), ReviewChipsAss.place(chips, area))
        // A board at the top left: the chips stay at the top right
        val topLeft = Rectangle2D.Double(125.0, 75.0, 300.0, 80.0)
        assertEquals("top right", cornerOf(topLeft))
        // A board at the top right: the chips go to the top left, 12 px from the edges
        val topRight = Rectangle2D.Double(775.0, 75.0, 300.0, 80.0)
        assertEquals("top left", cornerOf(topRight))
        assertEquals(112.0, boxes(topRight).first().x, 0.01)
        assertEquals(62.0, boxes(topRight).first().y, 0.01)
        // A wide board over both top corners: the chips go to the bottom right
        val wide = Rectangle2D.Double(125.0, 75.0, 950.0, 80.0)
        assertEquals("bottom right", cornerOf(wide))
        assertEquals(50.0 + 562.5 - 12.0, boxes(wide).first().let { it.y + it.height }, 0.01)
        // A board at the bottom: no conflict, the top right
        assertEquals("top right", cornerOf(Rectangle2D.Double(775.0, 500.0, 300.0, 80.0)))
        // A board that touches the row only in the gap of 6 px around the board is a conflict too
        val near = Rectangle2D.Double(1100.0 - 12.0 - boxes(null).let { it.last().x + it.last().width - it.first().x } - 100.0, 50.0 + 12.0 + 22.0 + 4.0, 100.0, 40.0)
        assertEquals("top left", cornerOf(near))
        // The chips keep their order from left to right in each corner
        assertEquals(listOf("Point 1 of 146", "Deuce side"), boxes(topRight).map { it.chip.text })
        assertTrue(boxes(topRight)[0].x < boxes(topRight)[1].x)
    }
}
