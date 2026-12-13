package org.litvin.ui.commons

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.i18n.LineBreaks
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.JComponent
import kotlin.math.ceil

/**
 * A yellow notice of a side panel. The text wraps at the width of the panel. [text] gives the text each time the
 * notice paints, so a caller can change it and call revalidate. For example: the system has no live color preview,
 * or the trim cuts off points.
 */
internal class NoticeBox(
    private val text: () -> String,
    ikon: org.kordamp.ikonli.Ikon = Material2OutlinedAL.INFO,
) : JComponent(), HeightForWidth {
    private val infoIcon = UiKit.icon(ikon, 17, Palette.YELLOW)
    private val textFont = UiKit.font(12f)

    init {
        isOpaque = false
    }

    private fun textWidth(width: Int) = (width - MARGIN_X * 2 - PAD_X * 2 - infoIcon.iconWidth - GAP).toFloat()

    /** Breaks the text into lines that fit in [maxWidth]. */
    private fun lines(maxWidth: Float): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        for (word in text().split(' ')) {
            // A Japanese word breaks between its characters, and its pieces join without a space.
            LineBreaks.pieces(word).forEachIndexed { index, part ->
                val candidate = if (current.isEmpty()) part else if (index == 0) "$current $part" else "$current$part"
                if (current.isNotEmpty() && UiKit.textWidth(candidate, textFont) > maxWidth) {
                    lines += current
                    current = part
                } else {
                    current = candidate
                }
            }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }

    override fun heightForWidth(width: Int): Int = PAD_Y * 2 + ceil(lines(textWidth(width)).size * LINE).toInt()

    override fun getPreferredSize() = Dimension(SIDE_PANEL_WIDTH, heightForWidth(if (width > 0) width else SIDE_PANEL_WIDTH - 24))

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, MARGIN_X, 0, width - MARGIN_X * 2, height, 6, Palette.YELLOW_TINT, Palette.YELLOW_LINE)
            val iconX = MARGIN_X + PAD_X
            infoIcon.paintIcon(this, g2, iconX, PAD_Y)
            val textX = (iconX + infoIcon.iconWidth + GAP).toFloat()
            lines(textWidth(width)).forEachIndexed { index, line ->
                UiKit.drawText(g2, line, textFont, Palette.FG, textX, PAD_Y + index * LINE, LINE)
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val MARGIN_X = 4
        const val PAD_X = 10
        const val PAD_Y = 9
        const val GAP = 8
        const val LINE = 17.4f
    }
}
