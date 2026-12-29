package org.litvin.ui.tabs.points.ui

import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.i18n.tr
import org.litvin.ui.commons.MessageDialog
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * The line at the top of the points list after "Dismiss" in the dialog of a review that is not complete (the author,
 * 2026-12-18; design/review-incomplete-dialog, mock 2): "9 points are not reviewed" and "Go to review". It goes away
 * when the review is complete.
 */
internal class ReviewIncompleteLine(private val columnWidth: Int, onReview: () -> Unit) : JPanel(BorderLayout(8, 0)) {
    private val text = WrapText(emptyList(), 1.4f, columnWidth)

    /** "Go to review": a lime text link with keyboard access. */
    val reviewLink = object : JButton(tr("review.incomplete.goToReview")) {
        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val font = UiKit.font(12.5f, UiKit.Weight.SEMIBOLD)
                g2.font = font
                g2.color = Palette.LIME
                val metrics = g2.fontMetrics
                val y = (height + metrics.ascent - metrics.descent) / 2
                g2.drawString(getText(), 0, y)
                if (isFocusOwner || model.isRollover) g2.fillRect(0, y + 2, metrics.stringWidth(getText()), 1)
            } finally {
                g2.dispose()
            }
        }

        override fun getPreferredSize(): Dimension {
            val metrics = getFontMetrics(UiKit.font(12.5f, UiKit.Weight.SEMIBOLD))
            return Dimension(metrics.stringWidth(getText()) + 2, metrics.height + 4)
        }
    }.apply {
        name = "points-review-incomplete-review"
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        isOpaque = false
        isRolloverEnabled = true
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addActionListener { onReview() }
    }

    private val icon = JLabel(UiKit.icon(Material2MZ.WARNING, 15, Palette.YELLOW)).apply {
        verticalAlignment = JLabel.TOP
        border = BorderFactory.createEmptyBorder(2, 0, 0, 0)
    }

    init {
        name = "points-review-incomplete"
        isOpaque = false
        isVisible = false
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 1, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(PAD_Y, PAD_X, PAD_Y, PAD_X),
        )
        add(icon, BorderLayout.WEST)
        add(text, BorderLayout.CENTER)
        add(JPanel(BorderLayout()).apply {
            isOpaque = false
            add(reviewLink, BorderLayout.NORTH)
        }, BorderLayout.EAST)
    }

    /** Shows the line for [open] points that are not reviewed, or hides it for 0. */
    fun show(open: Int) {
        isVisible = open > 0
        if (open > 0) text.runs = MessageDialog.runsOf(tr("review.incomplete.line", "count" to open), Palette.FG_2)
        revalidate()
        repaint()
    }

    /** The text for tests: the line with no bold marks. */
    internal val textForTest: String get() = text.runs.joinToString("") { it.text }

    override fun getPreferredSize(): Dimension {
        val width = if (width > 0) width else columnWidth
        val textWidth = width - 2 * PAD_X - icon.preferredSize.width - reviewLink.preferredSize.width - 16
        val height = maxOf(text.heightForWidth(textWidth), reviewLink.preferredSize.height)
        return Dimension(width, height + 2 * PAD_Y + 2)
    }

    override fun getMaximumSize(): Dimension = Dimension(Int.MAX_VALUE, preferredSize.height)

    override fun paintComponent(g: Graphics) {
        g.color = Palette.YELLOW_TINT
        g.fillRect(0, 0, width, height)
    }

    private companion object {
        const val PAD_X = 16
        const val PAD_Y = 9
    }
}
