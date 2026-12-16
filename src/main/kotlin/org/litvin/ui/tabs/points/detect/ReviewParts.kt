package org.litvin.ui.tabs.points.detect

import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/*
 * S2 (option B "Focus card" of the review, the user, 2026-12-16): the small layout parts of the release review
 * ([RoughReview]). Each part gives its height for a width ([HeightForWidth]), so that no text is cut in a long language
 * or a narrow window: a part that does not fit on one line goes on two lines.
 */

/**
 * Two buttons in a row, each with half of the width. S2 (the Detect tab at 125 %, 2026-12-16): when a text does not
 * fit in half of the width (a long language, a narrow side), the buttons go one under the other with the full width,
 * so that no text is cut. When one button is hidden, the other gets the full width. Hide the pair itself when both are
 * hidden.
 */
internal class ButtonPair(private val left: JComponent, private val right: JComponent) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(left)
        add(right)
    }

    /** The one visible button, when the other is hidden. */
    private val single: JComponent? get() = if (!right.isVisible) left else if (!left.isVisible) right else null

    private fun inRow(width: Int): Boolean =
        single != null || width <= 0 || (width - GAP) / 2 >= maxOf(left.preferredSize.width, right.preferredSize.width)

    override fun heightForWidth(width: Int): Int = when {
        single != null -> single!!.preferredSize.height
        inRow(width) -> maxOf(left.preferredSize.height, right.preferredSize.height)
        else -> left.preferredSize.height + GAP + right.preferredSize.height
    }

    override fun getPreferredSize() =
        Dimension(left.preferredSize.width + GAP + right.preferredSize.width, heightForWidth(width))

    override fun doLayout() {
        when {
            single != null -> single!!.setBounds(0, 0, width, height)
            inRow(width) -> {
                val half = (width - GAP) / 2
                left.setBounds(0, 0, half, height)
                right.setBounds(half + GAP, 0, width - half - GAP, height)
            }
            else -> {
                val top = left.preferredSize.height
                left.setBounds(0, 0, width, top)
                right.setBounds(0, top + GAP, width, right.preferredSize.height)
            }
        }
    }

    companion object {
        const val GAP = 8
    }
}

/**
 * Two parts of one line: [left] at the left edge and [right] at the right edge. When the two parts do not fit on one
 * line, [right] goes under [left]. A hidden [right] takes no space.
 */
internal class SplitLine(private val left: JComponent, private val right: JComponent) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(left)
        add(right)
    }

    private fun inRow(width: Int): Boolean =
        !right.isVisible || width <= 0 || left.preferredSize.width + GAP + right.preferredSize.width <= width

    override fun heightForWidth(width: Int): Int = when {
        !right.isVisible -> left.preferredSize.height
        inRow(width) -> maxOf(left.preferredSize.height, right.preferredSize.height)
        else -> left.preferredSize.height + LINE_GAP + right.preferredSize.height
    }

    override fun getPreferredSize() =
        Dimension(left.preferredSize.width + GAP + right.preferredSize.width, heightForWidth(width))

    override fun doLayout() {
        val l = left.preferredSize
        val r = right.preferredSize
        if (inRow(width)) {
            left.setBounds(0, (height - l.height) / 2, minOf(l.width, width), l.height)
            right.setBounds(width - minOf(r.width, width), (height - r.height) / 2, minOf(r.width, width), r.height)
        } else {
            left.setBounds(0, 0, minOf(l.width, width), l.height)
            right.setBounds(0, l.height + LINE_GAP, minOf(r.width, width), r.height)
        }
    }

    private companion object {
        const val GAP = 10
        const val LINE_GAP = 4
    }
}

/** Small parts on a line, with a gap between them. A part that does not fit goes on the next line. */
internal class ChipLine : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
    }

    private fun shown(): List<Component> = components.filter { it.isVisible }

    /** Puts the parts into [width], and gives the height. With [apply], it also sets the bounds of the parts. */
    private fun place(width: Int, apply: Boolean): Int {
        var x = 0
        var y = 0
        var line = 0
        shown().forEach { part ->
            val size = part.preferredSize
            if (x > 0 && x + size.width > width) {
                x = 0
                y += line + LINE_GAP
                line = 0
            }
            if (apply) part.setBounds(x, y, minOf(size.width, width), size.height)
            x += size.width + GAP
            line = maxOf(line, size.height)
        }
        return if (line == 0) 0 else y + line
    }

    override fun heightForWidth(width: Int): Int = place(if (width > 0) width else Int.MAX_VALUE, false)

    override fun getPreferredSize() =
        Dimension(shown().sumOf { it.preferredSize.width + GAP }, heightForWidth(width))

    override fun doLayout() {
        place(width, true)
    }

    private companion object {
        const val GAP = 14
        const val LINE_GAP = 4
    }
}

/** A thin progress bar: the done part [part] (0 to 1) in lime on the track. */
internal class ThinBar : JComponent() {
    var part: Double = 0.0
        set(value) {
            field = value.coerceIn(0.0, 1.0)
            repaint()
        }

    override fun getPreferredSize() = Dimension(100, HEIGHT_PX)

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = Palette.TRACK
            g2.fillRoundRect(0, 0, width, height, height, height)
            g2.color = Palette.LIME
            g2.fillRoundRect(0, 0, (width * part).toInt(), height, height, height)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val HEIGHT_PX = 4
    }
}

/** A text on a round color field, for example "Point 13 of 38" on the video. */
internal class TagPill : JLabel() {
    var fill: Color = Palette.LIME
        set(value) {
            field = value
            repaint()
        }

    init {
        isOpaque = false
        font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
        border = BorderFactory.createEmptyBorder(3, 10, 3, 10)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = fill
            g2.fillRoundRect(0, 0, width, height, height, height)
        } finally {
            g2.dispose()
        }
        super.paintComponent(g)
    }
}
