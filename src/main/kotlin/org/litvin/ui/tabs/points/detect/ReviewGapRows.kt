package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.FontMetrics
import java.awt.Graphics
import java.awt.Rectangle
import javax.swing.Icon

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
            ADD -> trUndo("detect.review.gap.addTip")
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

    /**
     * The height of a gap row with [lines] reason lines (A197 item 31: the rows of label mode too) and [chipLines] lines
     * of buttons.
     */
    fun height(lines: Int, chipLines: Int = 1): Int =
        ROW_TOP + lines * ROW_LINE + chipLines * CHIP_HEIGHT + (chipLines - 1) * CHIP_GAP + 2 * CHIP_BOTTOM

    /** S2 (option B of the review): the space for the icon before the reason text. */
    const val ICON_SPACE = 22

    /** The left edge of the reason text: after the icon when the row has one. */
    fun textX(icon: Boolean): Int = if (icon) TEXT_X + ICON_SPACE else TEXT_X

    /**
     * S2 (option B of the review, a narrow list): the lines of [reasons] in a row of [width] px. A reason wraps at the
     * spaces, or at any character in a text with no spaces (Japanese, Chinese).
     */
    fun wrap(reasons: List<String>, metrics: FontMetrics, width: Int, icon: Boolean): List<String> {
        val room = (width - textX(icon) - TEXT_X).coerceAtLeast(40)
        return reasons.flatMap { reason ->
            val words = if (' ' in reason) reason.split(' ').map { "$it " } else reason.map(Char::toString)
            val lines = ArrayList<String>()
            var line = ""
            words.forEach { word ->
                if (line.isNotEmpty() && metrics.stringWidth((line + word).trimEnd()) > room) {
                    lines += line.trimEnd()
                    line = ""
                }
                line += word
            }
            if (line.isNotBlank()) lines += line.trimEnd()
            lines
        }
    }

    /** The number of button lines in a row of [width] px. */
    fun chipLines(metrics: FontMetrics, width: Int, text: (ReviewGapAction) -> String = { it.text }): Int =
        chipRows(metrics, width, text).size

    private fun chipRows(metrics: FontMetrics, width: Int, text: (ReviewGapAction) -> String): List<List<Pair<ReviewGapAction, Int>>> {
        val rows = ArrayList<MutableList<Pair<ReviewGapAction, Int>>>()
        var x = TEXT_X
        ReviewGapAction.entries.forEach { action ->
            val chip = metrics.stringWidth(text(action)) + 2 * CHIP_PAD + (if (action == ReviewGapAction.PLAY) PLAY_ICON else 0)
            if (rows.isEmpty() || (x > TEXT_X && x + chip > width - TEXT_X)) {
                rows += mutableListOf<Pair<ReviewGapAction, Int>>()
                x = TEXT_X
            }
            rows.last() += action to chip
            x += chip + CHIP_GAP
        }
        return rows
    }

    /**
     * The buttons of a gap row of the height [height], in row coordinates: a line at the bottom of the row. [text]: the
     * text of each button (a possible point of a warning gap has its own texts).
     */
    fun chips(
        metrics: FontMetrics,
        height: Int,
        text: (ReviewGapAction) -> String = { it.text },
        /** S2: the width of the row: the buttons that do not fit go on a new line. */
        width: Int = Int.MAX_VALUE,
    ): List<Pair<ReviewGapAction, Rectangle>> {
        val rows = chipRows(metrics, width, text)
        val top = height - CHIP_BOTTOM - rows.size * CHIP_HEIGHT - (rows.size - 1) * CHIP_GAP
        return rows.flatMapIndexed { index, row ->
            var x = TEXT_X
            val y = top + index * (CHIP_HEIGHT + CHIP_GAP)
            row.map { (action, chip) -> (action to Rectangle(x, y, chip, CHIP_HEIGHT)).also { x += chip + CHIP_GAP } }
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
        /** S2 (option B): the icon before the reasons, or null. With an icon, the buttons wrap in [width] too. */
        icon: Icon? = null,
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
            icon?.paintIcon(null, g2, TEXT_X, ROW_TOP + (ROW_LINE - icon.iconHeight) / 2)
            reasons.forEachIndexed { index, text ->
                g2.drawString(text, textX(icon != null), ROW_TOP + index * ROW_LINE + g2.fontMetrics.ascent)
            }
            g2.font = CHIP_FONT
            chips(metrics, height, text, if (icon != null) width else Int.MAX_VALUE).forEach { (action, box) ->
                // S2 (option B): "Add a point here" is the main action of the row: a lime outline
                val main = icon != null && action == ReviewGapAction.ADD
                g2.color = Palette.YELLOW_TINT
                g2.fillRoundRect(box.x, box.y, box.width, box.height, 8, 8)
                g2.color = if (main) Palette.LIME else Palette.YELLOW_LINE
                g2.drawRoundRect(box.x, box.y, box.width, box.height, 8, 8)
                g2.color = if (main) Palette.LIME else Palette.FG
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
