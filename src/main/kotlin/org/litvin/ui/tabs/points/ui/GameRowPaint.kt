package org.litvin.ui.tabs.points.ui

import org.kordamp.ikonli.material2.Material2AL
import org.litvin.i18n.tr
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.tabs.points.detect.ReviewGameMarks
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.font.TextAttribute
import java.awt.geom.Line2D
import javax.swing.Icon

/**
 * The game row of a points list: the end of a game, or the end of a set, after the last point of the game. The review
 * window (A197 item 19) and the Points tab (the user, 2026-12-15, "Game rows on the Points tab") paint the same row.
 *
 * The look is the game row of the review mock (design/detect-wizard-redesign/step-6-review.html, .game; the user,
 * 2026-12-17, "Game rows in the mock style"): a dashed line on each side, and a filled flag and the text in the middle.
 * The lines, the flag and the text have the color of the winner of the game. A set row is of the same family, but
 * stronger (the user, 2026-12-17, "Set rows: another icon and a double line"): a higher row on a darker band, a filled
 * trophy in place of the flag, a double dashed line on each side, bold text, and the set score.
 */
internal object GameRowPaint {
    const val GAME_HEIGHT = 28
    const val SET_HEIGHT = 40

    /** The place of the name of the winner in [template]. */
    const val NAME_MARK = "\u0001"

    /** The space between the edges of the row and the lines. */
    private const val EDGE = 12

    /** The space between a line, the flag and the text. */
    private const val GAP = 8

    /** The opacity of the dashed lines (the mock: 70 %). */
    private const val LINE_ALPHA = 0.7f
    private val DASH = floatArrayOf(4f, 3f)

    /** The width of a dashed line. */
    private const val LINE_WIDTH = 1.5f

    /** The space between the centers of the two lines of a set row. */
    private const val DOUBLE_GAP = 3f

    private const val GAME_FLAG = 14
    private const val SET_TROPHY = 16

    /** The letter spacing of the mock: 0.02 em. */
    private const val TRACKING = 0.02f

    private val icons = HashMap<Pair<Color, Boolean>, Icon>()

    fun height(mark: ReviewGameMarks.Mark): Int = if (mark.set != null) SET_HEIGHT else GAME_HEIGHT

    /** The text of the row, with [NAME_MARK] at the place of the name of the winner: "Game · \u0001 4–2". */
    fun template(mark: ReviewGameMarks.Mark): String {
        val args = arrayOf("name" to NAME_MARK, "won" to mark.won, "lost" to mark.lost)
        return mark.set?.let { tr("review.setEnd", *args, "set" to it) } ?: tr("review.gameEnd", *args)
    }

    /** The text of the row with the name of the winner: "Game · Dima 4–2". */
    fun text(mark: ReviewGameMarks.Mark, name: String): String = template(mark).replace(NAME_MARK, name)

    /**
     * Paints the row in a [width] x [height] area: the band, the line at the bottom, and in the middle the icon (a flag,
     * or a trophy in a set row) and the text with [name], with a dashed line on each side. The icon, the text and the
     * lines are in [color], the color of the winner. When the icon and the text do not fit between the edges, they start
     * at the left edge and have no lines.
     */
    fun paint(g: Graphics, mark: ReviewGameMarks.Mark, width: Int, height: Int, name: String, color: Color) {
        val g2 = UiKit.smooth(g)
        try {
            val set = mark.set != null
            g2.color = if (set) Palette.BG else Palette.PANEL_DIM
            g2.fillRect(0, 0, width, height)
            g2.color = Palette.LINE
            g2.drawLine(0, height - 1, width, height - 1)

            val font = UiKit.font(if (set) 12f else 11f, if (set) UiKit.Weight.BOLD else UiKit.Weight.SEMIBOLD)
                .deriveFont(mapOf(TextAttribute.TRACKING to TRACKING))
            val text = text(mark, name)
            val metrics = g2.getFontMetrics(font)
            val icon = icons.getOrPut(color to set) {
                if (set) UiKit.icon(Material2AL.EMOJI_EVENTS, SET_TROPHY, color) else UiKit.icon(Material2AL.FLAG, GAME_FLAG, color)
            }
            val content = icon.iconWidth + GAP + metrics.stringWidth(text)
            val mid = (height - 1) / 2
            val left = ((width - content) / 2).coerceAtLeast(EDGE)
            val right = left + content

            if (left - GAP > EDGE) dashes(g2, color, set, EDGE, left - GAP, mid)
            if (right + GAP < width - EDGE) dashes(g2, color, set, right + GAP, width - EDGE, mid)
            icon.paintIcon(null, g2, left, mid - icon.iconHeight / 2)
            g2.font = font
            g2.color = color
            g2.drawString(text, left + icon.iconWidth + GAP, mid + (metrics.ascent - metrics.descent) / 2)
        } finally {
            g2.dispose()
        }
    }

    /**
     * A dashed line from [x1] to [x2] at [y], in [color] at [LINE_ALPHA]. A set row has two lines, [DOUBLE_GAP] apart,
     * with [y] between them.
     */
    private fun dashes(g2: Graphics2D, color: Color, set: Boolean, x1: Int, x2: Int, y: Int) {
        val composite = g2.composite
        val stroke = g2.stroke
        g2.composite = AlphaComposite.SrcOver.derive(LINE_ALPHA)
        g2.stroke = BasicStroke(LINE_WIDTH, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, DASH, 0f)
        g2.color = color
        if (set) {
            for (line in listOf(y + 0.5f - DOUBLE_GAP / 2, y + 0.5f + DOUBLE_GAP / 2)) g2.draw(Line2D.Float(x1.toFloat(), line, x2.toFloat(), line))
        } else {
            g2.drawLine(x1, y, x2, y)
        }
        g2.composite = composite
        g2.stroke = stroke
    }

    /**
     * The old form of [paint], for the review window. The text is now in the middle, so [textX] has no effect. Remove
     * it when RoughReview calls [paint] without the text x (S2 edits RoughReview now).
     */
    @Suppress("UNUSED_PARAMETER")
    fun paint(g: Graphics, mark: ReviewGameMarks.Mark, width: Int, height: Int, name: String, color: Color, textX: Int) =
        paint(g, mark, width, height, name, color)
}
