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

    @Test
    fun `the chips and the warning label keep away from the watermark, but the scoreboard comes first (B-101)`() {
        val area = Rectangle2D.Double(0.0, 0.0, 1000.0, 562.5)
        val chips = listOf(VideoChip("Point 1 of 146", VideoChip.Kind.POINT))
        fun box(it: ReviewChipsAss.Placed) = Rectangle2D.Double(it.x, it.y, it.width, it.height)
        val board = Rectangle2D.Double(20.0, 20.0, 300.0, 80.0)
        // A watermark at the top right: the chips go to the bottom right
        val topRight = Rectangle2D.Double(800.0, 20.0, 186.0, 34.0)
        val moved = ReviewChipsAss.place(chips, area, board = board, watermark = topRight).single()
        assertTrue(moved.y > area.centerY && moved.x > area.centerX, "$moved")
        // A watermark at the bottom left: the warning label goes to the bottom right
        val bottomLeft = Rectangle2D.Double(14.0, 510.0, 186.0, 34.0)
        val label = ReviewChipsAss.placeWarning("Warning at this point", area, board = board, watermark = bottomLeft)!!
        assertTrue(label.y > area.centerY && label.x > area.centerX, "$label")
        // No corner is free of both: the chips stay away from the scoreboard only
        val tall = Rectangle2D.Double(700.0, 0.0, 300.0, 562.5)
        val left = Rectangle2D.Double(0.0, 0.0, 300.0, 562.5)
        val row = ReviewChipsAss.place(chips, area, board = tall, watermark = left).single()
        assertTrue(!box(row).intersects(tall), "$row")
    }

    @Test
    fun `the warning label is at the bottom, or at the top when the scoreboard is at the bottom, and never on the board or the chips`() {
        // The author (2026-12-18): the label of a collapsed list is over the video, away from the scoreboard and the chips
        val area = Rectangle2D.Double(100.0, 50.0, 1000.0, 562.5)
        val chips = ReviewChipsAss.place(listOf(VideoChip("Point 1 of 146", VideoChip.Kind.POINT), VideoChip("Deuce side", VideoChip.Kind.SIDE)), area)
        fun label(board: Rectangle2D.Double?, scale: Double = 1.0, placed: List<ReviewChipsAss.Placed> = chips) =
            ReviewChipsAss.placeWarning("Warning at this point", area, scale, board, placed)!!
        fun clear(box: ReviewChipsAss.Placed, others: List<Rectangle2D>) = others.none { Rectangle2D.Double(box.x, box.y, box.width, box.height).intersects(it) }
        fun chipBoxes(list: List<ReviewChipsAss.Placed>) = list.map { Rectangle2D.Double(it.x, it.y, it.width, it.height) }
        // No board: the bottom left, 12 px from the edges, in the yellow of a check
        val free = label(null)
        assertEquals(112.0, free.x, 0.01)
        assertEquals(50.0 + 562.5 - 12.0, free.y + free.height, 0.01)
        assertEquals(VideoChip.Kind.CHECK, free.chip.kind)
        // A board at the top left: the label stays at the bottom left
        assertEquals(free, label(Rectangle2D.Double(125.0, 75.0, 300.0, 80.0)))
        // A board at the bottom left: the top (the chips are at the top right, so the top left)
        val bottomLeft = Rectangle2D.Double(125.0, 500.0, 300.0, 80.0)
        val moved = label(bottomLeft)
        assertTrue(moved.y < area.centerY && moved.x < area.centerX)
        assertTrue(clear(moved, listOf(bottomLeft) + chipBoxes(chips)))
        // A wide board at the bottom: the top; the chips are at the top right, so the top left
        val wide = Rectangle2D.Double(125.0, 500.0, 950.0, 80.0)
        val top = label(wide)
        assertTrue(top.y < area.centerY && top.x < area.centerX)
        assertTrue(clear(top, listOf(wide) + chipBoxes(chips)))
        // A wide board at the bottom and chips at the top left: the top right
        val leftChips = ReviewChipsAss.place(listOf(VideoChip("Point 1 of 146", VideoChip.Kind.POINT)), area, board = Rectangle2D.Double(775.0, 75.0, 300.0, 80.0))
        val board2 = Rectangle2D.Double(125.0, 500.0, 950.0, 80.0)
        val topRight = label(board2, placed = leftChips)
        assertTrue(clear(topRight, listOf(board2) + chipBoxes(leftChips)), "$topRight")
        // At 125 %, the sizes are in overlay pixels, as for the chips
        assertEquals(ReviewChipsAss.HEIGHT * 1.25, label(null, 1.25).height, 0.01)
        // A blank text has no label; the events are a box and a text
        assertEquals(null, ReviewChipsAss.placeWarning(" ", area))
        val events = ReviewChipsAss.eventsOf(listOf(free))
        assertEquals(2, events.size)
        assertTrue(events[1].endsWith("Warning at this point"), events[1])
    }
}
