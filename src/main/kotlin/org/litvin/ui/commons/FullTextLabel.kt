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
