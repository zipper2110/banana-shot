package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.FontMetrics
import java.awt.Graphics
import java.awt.Rectangle

/** The actions of a gap row (A92). */
internal enum class ReviewGapAction {
    PLAY,
    ADD,
    CLOSE;

    val text: String
        get() = when (this) {
            PLAY -> tr("detect.review.gap.play")
            ADD -> tr("detect.review.gap.add")
            CLOSE -> tr("detect.review.gap.close")
        }

    val tip: String
        get() = when (this) {
            PLAY -> tr("detect.review.gap.playTip")
            ADD -> tr("detect.review.gap.addTip")
            CLOSE -> tr("detect.review.gap.closeTip")
        }
}

/**
 * A gap row of a review list (A92): its height, its buttons, and its picture. The lab review and the release review
 * draw the same gap rows (A197).
 */
internal object ReviewGapRows {
    /** The layout of a gap row (A92): the text starts at [TEXT_X]; a reason line has [ROW_LINE] px. */
    const val TEXT_X = 14
    const val ROW_TOP = 8
    const val ROW_LINE = 18
    const val CHIP_HEIGHT = 22
    const val CHIP_BOTTOM = 6
    const val CHIP_PAD = 9
    const val CHIP_GAP = 6
    const val PLAY_ICON = 11
    val CHIP_FONT: java.awt.Font get() = UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)

    /** The height of the row of [gap]: a line for each reason, and the line of the buttons. */
    fun height(gap: ReviewGaps.GapRow): Int = height(gap.reasons.size)

    /** The height of a gap row with [lines] reason lines (A197 item 31: the rows of label mode too). */
    fun height(lines: Int): Int = ROW_TOP + lines * ROW_LINE + CHIP_HEIGHT + 2 * CHIP_BOTTOM

    /**
     * The buttons of a gap row of the height [height], in row coordinates: a line at the bottom of the row. [text]: the
     * text of each button (a possible point of a warning gap has its own texts).
     */
    fun chips(metrics: FontMetrics, height: Int, text: (ReviewGapAction) -> String = { it.text }): List<Pair<ReviewGapAction, Rectangle>> {
        var x = TEXT_X
        val y = height - CHIP_BOTTOM - CHIP_HEIGHT
        return ReviewGapAction.entries.map { action ->
            val width = metrics.stringWidth(text(action)) + 2 * CHIP_PAD + (if (action == ReviewGapAction.PLAY) PLAY_ICON else 0)
            (action to Rectangle(x, y, width, CHIP_HEIGHT)).also { x += width + CHIP_GAP }
        }
    }

    /**
     * Paints the row of [gap] in a cell of [width] x [height]: a yellow strip, the reasons, and the buttons Play, "Add a
     * point here", and "Nothing missing". [metrics]: the metrics of [CHIP_FONT] that the hit test of the list uses.
     */
    fun paint(g: Graphics, gap: ReviewGaps.GapRow, width: Int, height: Int, selected: Boolean, metrics: FontMetrics) =
        paint(g, gap.reasons, width, height, selected, metrics)

    /** Paints a gap row with the reason lines [reasons] (A197 item 31: the rows of label mode too). [text]: as for [chips]. */
    fun paint(
        g: Graphics,
        reasons: List<String>,
        width: Int,
        height: Int,
        selected: Boolean,
        metrics: FontMetrics,
        text: (ReviewGapAction) -> String = { it.text },
    ) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = if (selected) Palette.SELECTED else Palette.PANEL
            g2.fillRect(0, 0, width, height)
            g2.color = Palette.YELLOW_TINT
            g2.fillRect(0, 0, width, height)
            g2.color = Palette.LINE
            g2.drawLine(0, height - 1, width, height - 1)
            g2.color = Palette.YELLOW
            g2.fillRect(0, 0, 4, height - 1)
            if (selected) UiKit.paintBox(g2, 0, 0, width, height, 0, null, Palette.LIME_LINE)
            g2.font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
            g2.color = Palette.YELLOW_TEXT
            reasons.forEachIndexed { index, text ->
                g2.drawString(text, TEXT_X, ROW_TOP + index * ROW_LINE + g2.fontMetrics.ascent)
            }
            g2.font = CHIP_FONT
            chips(metrics, height, text).forEach { (action, box) ->
                g2.color = Palette.YELLOW_TINT
                g2.fillRoundRect(box.x, box.y, box.width, box.height, 8, 8)
                g2.color = Palette.YELLOW_LINE
                g2.drawRoundRect(box.x, box.y, box.width, box.height, 8, 8)
                g2.color = Palette.FG
                var textX = box.x + CHIP_PAD
                val textY = box.y + (box.height + g2.fontMetrics.ascent - g2.fontMetrics.descent) / 2
                if (action == ReviewGapAction.PLAY) {
                    // A small play triangle before the text.
                    val top = box.y + box.height / 2 - 4
                    g2.fillPolygon(intArrayOf(textX, textX + 7, textX), intArrayOf(top, top + 4, top + 8), 3)
                    textX += PLAY_ICON
                }
                g2.drawString(text(action), textX, textY)
            }
        } finally {
            g2.dispose()
        }
    }
}
