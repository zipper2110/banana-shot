package org.litvin.ui.tabs.points.ui

import org.litvin.i18n.tr
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.tabs.points.detect.ReviewGameMarks
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics

/**
 * The game row of a points list: the end of a game, or the end of a set, after the last point of the game. The review
 * window (A197 item 19) and the Points tab (the user, 2026-12-15, "Game rows on the Points tab") paint the same row.
 * A game row is a quiet divider with the game score and the name of the winner in the color of the player. A set row is
 * stronger: a darker band, a brighter line, and the set score.
 */
internal object GameRowPaint {
    const val GAME_HEIGHT = 20
    const val SET_HEIGHT = 26

    /** The place of the name of the winner in [template]. */
    const val NAME_MARK = "\u0001"

    /** The x where the left line starts. */
    private const val LINE_LEFT = 14

    /** The right line ends this far from the right edge. */
    private const val LINE_RIGHT = 16
    private const val TEXT_GAP = 8

    fun height(mark: ReviewGameMarks.Mark): Int = if (mark.set != null) SET_HEIGHT else GAME_HEIGHT

    /** The text of the row, with [NAME_MARK] at the place of the name of the winner: "Game · \u0001 4–2". */
    fun template(mark: ReviewGameMarks.Mark): String {
        val args = arrayOf("name" to NAME_MARK, "won" to mark.won, "lost" to mark.lost)
        return mark.set?.let { tr("review.setEnd", *args, "set" to it) } ?: tr("review.gameEnd", *args)
    }

    /** The text of the row with the name of the winner: "Game · Dima 4–2". */
    fun text(mark: ReviewGameMarks.Mark, name: String): String = template(mark).replace(NAME_MARK, name)

    /**
     * Paints the row in a [width] x [height] area: the band, the line at the bottom, a line from the left to the text at
     * [textX], the text with [name] in [color], and a line from the text to the right edge.
     */
    fun paint(g: Graphics, mark: ReviewGameMarks.Mark, width: Int, height: Int, name: String, color: Color, textX: Int) {
        val g2 = UiKit.smooth(g)
        try {
            val set = mark.set != null
            g2.color = if (set) Palette.BG else Palette.PANEL
            g2.fillRect(0, 0, width, height)
            g2.color = Palette.LINE
            g2.drawLine(0, height - 1, width, height - 1)
            val text = template(mark)
            val before = text.substringBefore(NAME_MARK)
            val after = text.substringAfter(NAME_MARK, "")
            val plain = UiKit.font(if (set) 12f else 11f, if (set) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR)
            val bold = UiKit.font(if (set) 12f else 11f, UiKit.Weight.BOLD)
            val textColor = if (set) Palette.FG_2 else Palette.FG_3
            val lineColor = if (set) Palette.FG_3 else Palette.LINE_3
            val baseline = (height + g2.getFontMetrics(plain).ascent - g2.getFontMetrics(plain).descent) / 2
            val mid = height / 2
            var x = textX
            g2.color = lineColor
            g2.stroke = BasicStroke(if (set) 2f else 1f)
            g2.drawLine(LINE_LEFT, mid, x - TEXT_GAP, mid)
            g2.font = plain
            g2.color = textColor
            g2.drawString(before, x, baseline)
            x += g2.fontMetrics.stringWidth(before)
            g2.font = bold
            g2.color = color
            g2.drawString(name, x, baseline)
            x += g2.fontMetrics.stringWidth(name)
            g2.font = plain
            g2.color = textColor
            g2.drawString(after, x, baseline)
            x += g2.fontMetrics.stringWidth(after)
            g2.color = lineColor
            if (x + TEXT_GAP < width - LINE_RIGHT) g2.drawLine(x + TEXT_GAP, mid, width - LINE_RIGHT, mid)
        } finally {
            g2.dispose()
        }
    }
}
