package org.litvin.ui.tabs.points.ui

import org.junit.jupiter.api.Test
import org.litvin.ui.commons.Palette
import org.litvin.ui.tabs.points.detect.ReviewGameMarks
import java.awt.Color
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The game row in the mock style (the user, 2026-12-17, "Game rows in the mock style"). */
class GameRowPaintTest {
    private val width = 420

    private fun paint(mark: ReviewGameMarks.Mark, color: Color): BufferedImage {
        val image = BufferedImage(width, GameRowPaint.height(mark), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        GameRowPaint.paint(g, mark, width, image.height, "Dima", color)
        g.dispose()
        return image
    }

    /** True when [rgb] is nearer to [color] than to the band [band]. */
    private fun near(rgb: Int, color: Color, band: Color): Boolean {
        val c = Color(rgb)
        fun d(a: Color) = abs(c.red - a.red) + abs(c.green - a.green) + abs(c.blue - a.blue)
        return d(color) < d(band)
    }

    /** True when [rgb] is clearly not the band [band]: a line pixel. A faint edge of the gray bottom line does not count. */
    private fun tinted(rgb: Int, band: Color): Boolean {
        val c = Color(rgb)
        return abs(c.red - band.red) + abs(c.green - band.green) + abs(c.blue - band.blue) > 60
    }

    @Test
    fun aGameRowHasADashedLineOnEachSideAndTheFlagAndTextInTheMiddleInTheWinnerColor() {
        val color = Palette.PLAYER_1
        val image = paint(ReviewGameMarks.Mark(1, 4, 2), color)
        val mid = (image.height - 1) / 2
        val inColor = (0 until width).map { near(image.getRGB(it, mid), color, Palette.PANEL_DIM) }
        val first = inColor.indexOf(true)
        val last = inColor.lastIndexOf(true)
        assertTrue(first in 12..13, "the left line starts at the edge space: $first")
        assertTrue(last in width - 14..width - 12, "the right line ends at the edge space: $last")
        // The lines are dashed: the color stops and starts again in the first 40 px
        val switches = (first until first + 40).count { inColor[it] != inColor[it + 1] }
        assertTrue(switches >= 6, "the left line is dashed: $switches switches")
        // The middle has the flag and the text in the color of the winner, and no band color alone
        val center = (width / 2 - 60 until width / 2 + 60).count { x -> (0 until image.height).any { near(image.getRGB(x, it), color, Palette.PANEL_DIM) } }
        assertTrue(center > 60, "the flag and the text are in the middle, in the winner color: $center columns")
        assertEquals(Palette.PANEL_DIM.rgb, image.getRGB(2, 2), "a game row has the quiet band")
    }

    @Test
    fun aSetRowIsStrongerHigherWithTheDarkBandATrophyAndADoubleDashedLine() {
        val color = Palette.PLAYER_2
        val image = paint(ReviewGameMarks.Mark(2, 6, 4, set = 1), color)
        assertEquals(40, GameRowPaint.SET_HEIGHT, "the user, 2026-12-17: a set row is 40 px high")
        assertEquals(28, GameRowPaint.GAME_HEIGHT)
        assertEquals(Palette.BG.rgb, image.getRGB(2, 2), "a set row has the dark band")
        // The last row is the line at the bottom of the row, so the scans stop above it.
        // In a column of a dash of the left line: two runs of the winner color with the band color between them
        val column = (14 until 40).first { x -> (0 until image.height - 1).count { tinted(image.getRGB(x, it), Palette.BG) } >= 3 }
        val runs = (0 until image.height - 1).map { tinted(image.getRGB(column, it), Palette.BG) }
            .zipWithNext().count { (a, b) -> !a && b }
        assertEquals(2, runs, "a set row has a double line: two runs in column $column")
        // The lines are centered in the row
        val rows = (0 until image.height - 1).filter { tinted(image.getRGB(column, it), Palette.BG) }
        assertTrue(abs((rows.first() + rows.last()) / 2.0 - (image.height - 1) / 2.0) <= 1.0, "the double line is centered: $rows")
    }

    @Test
    fun aGameRowHasASingleLine() {
        val color = Palette.PLAYER_1
        val image = paint(ReviewGameMarks.Mark(1, 4, 2), color)
        val column = (14 until 40).first { x -> (0 until image.height - 1).any { tinted(image.getRGB(x, it), Palette.PANEL_DIM) } }
        val runs = (0 until image.height - 1).map { tinted(image.getRGB(column, it), Palette.PANEL_DIM) }
            .zipWithNext().count { (a, b) -> !a && b }
        assertEquals(1, runs, "a game row has one line")
    }

    @Test
    fun aLongTextStartsAtTheLeftEdgeWithoutLines() {
        val image = BufferedImage(80, GameRowPaint.GAME_HEIGHT, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        GameRowPaint.paint(g, ReviewGameMarks.Mark(1, 4, 2), 80, image.height, "Konstantin Konstantinopolsky", Palette.PLAYER_1)
        g.dispose()
        val inColor = (0 until 80).map { x -> (0 until image.height).any { near(image.getRGB(x, it), Palette.PLAYER_1, Palette.PANEL_DIM) } }
        assertTrue(inColor.indexOf(true) in 12..16, "the flag starts at the edge space: ${inColor.indexOf(true)}")
    }
}
