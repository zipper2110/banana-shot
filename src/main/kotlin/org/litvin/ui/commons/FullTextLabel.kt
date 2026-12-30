package org.litvin.ui.commons

import java.awt.Dimension
import javax.swing.JLabel
import javax.swing.SwingUtilities
import kotlin.math.ceil

/**
 * A one-line label that a layout places at its preferred width, and that shows all of its text. The app paints text with
 * fractional widths ([UiKit.textWidth]), but a [JLabel] measures it in whole pixels of its font metrics. The painted
 * text can then be 1-3 px wider than the label, and the label cuts the last letter (2026-12-28, the review: "30 из 38
 * розыгрышей" showed no "й"). This label adds the difference to its preferred width. HTML text keeps the width of
 * [JLabel].
 */
open class FullTextLabel(text: String = "") : JLabel(text) {
    override fun getPreferredSize(): Dimension {
        val size = super.getPreferredSize()
        val text = text
        if (isPreferredSizeSet || text.isNullOrEmpty() || text.startsWith("<html", ignoreCase = true)) return size
        val measured = SwingUtilities.computeStringWidth(getFontMetrics(font), text)
        val painted = ceil(UiKit.textWidth(text, font)).toInt() + 1
        return if (painted > measured) Dimension(size.width + painted - measured, size.height) else size
    }
}

/**
 * A one-line label that ends its text with "…" when the text is wider than the label. The full text stays the text of
 * the label (the tooltip, the accessible name and the tests use it). JLabel cuts the text by the whole pixels of its
 * font metrics, but the app paints with fractional widths, so the "..." of JLabel could fall after the right edge and
 * not show (2026-12-28, the warning of the run in the review: "...points of this dou"). This label cuts by the larger of
 * the two widths. Its preferred width holds the painted text, as [FullTextLabel]: at its preferred width it shows the
 * full text (2026-12-30, the review at 2000 px: "Detected: no win…" with free space at its right).
 */
open class EllipsisLabel(text: String = "") : FullTextLabel(text) {
    private var painting = false

    override fun getText(): String? = if (painting) fittedText() else super.getText()

    override fun paintComponent(g: java.awt.Graphics) {
        painting = true
        try {
            super.paintComponent(g)
        } finally {
            painting = false
        }
    }

    /** The text that the label paints at its current width: the full text, or its start with "…". */
    fun fittedText(): String {
        val full = super.getText()
        if (full.isNullOrEmpty() || full.startsWith("<html", ignoreCase = true) || width <= 0) return full.orEmpty()
        val room = width - insets.left - insets.right - (icon?.let { it.iconWidth + iconTextGap } ?: 0)
        val fm = getFontMetrics(font)
        fun fits(s: String) = ceil(UiKit.textWidth(s, font)).toInt() + 1 <= room && SwingUtilities.computeStringWidth(fm, s) <= room
        if (fits(full)) return full
        var low = 0
        var high = full.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (fits(full.substring(0, mid).trimEnd() + ELLIPSIS)) low = mid else high = mid - 1
        }
        return full.substring(0, low).trimEnd() + ELLIPSIS
    }

    private companion object {
        const val ELLIPSIS = "\u2026"
    }
}
