package org.litvin.ui.tabs.points.detect

import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Html
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.heightAtWidth
import java.awt.Component
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Insets
import javax.swing.JComponent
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

    /** Two halves, or (the user, 2026-12-18: a narrower list) each button its width and a half of the rest. */
    private fun inRow(width: Int): Boolean =
        single != null || width <= 0 || left.preferredSize.width + GAP + right.preferredSize.width <= width

    private fun halves(width: Int): Boolean = (width - GAP) / 2 >= maxOf(left.preferredSize.width, right.preferredSize.width)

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
                val spare = width - GAP - left.preferredSize.width - right.preferredSize.width
                val leftWidth = if (halves(width)) (width - GAP) / 2 else left.preferredSize.width + spare / 2
                left.setBounds(0, 0, leftWidth, height)
                right.setBounds(leftWidth + GAP, 0, width - leftWidth - GAP, height)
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
 * The buttons of the side of the review: [accept] with the full width, then [previous] over the [pair] of [delete] and
 * [add], then the [message]. When all points are reviewed and possible points are open, [finish] with its [note] is in
 * the place of [accept] (the user, 2026-12-27). The manager (2026-12-18): in a low window the list must keep about 5 rows. Then the review
 * sets [compact]: [previous] and the pair go into one row, and these 3 buttons show only their icon and key. Their
 * full text is in the tooltip and in the accessible name. A part that is not in this panel (the list is collapsed and
 * the part is in the row under the video) takes no space.
 */
internal class SideActions(
    private val accept: JComponent,
    private val finish: JComponent,
    private val note: JComponent,
    private val previous: UiButton,
    private val pair: ButtonPair,
    private val delete: UiButton,
    private val add: UiButton,
    private val message: JComponent,
    private val pad: Insets,
    private val gap: Int,
) : JPanel(null), HeightForWidth {
    private val small = listOf(previous, delete, add)

    /** The texts and the tooltips of the 3 buttons as they are with the full texts. */
    private val texts = small.associateWith { it.text }
    private val tips = small.associateWith { it.toolTipText }

    init {
        small.forEach { it.accessibleContext.accessibleName = it.text }
    }

    /** True: [previous] and the pair in one row, with the icons and the keys only. */
    var compact = false
        set(value) {
            if (field == value) return
            field = value
            small.forEach { b ->
                b.text = if (value) "" else texts[b]
                b.toolTipText = if (value) Html.wrappedTooltip(texts[b] + "\n" + tips[b], TIP_WIDTH) else tips[b]
            }
        }

    private fun here(c: Component) = c.isVisible && c.parent === this

    /** The padding in the [compactMode] layout: less space over and under the buttons. */
    private fun padFor(compactMode: Boolean) =
        if (compactMode) Insets(pad.top - COMPACT_LESS, pad.left, pad.bottom - COMPACT_LESS, pad.right) else pad

    private val pairShown get() = here(pair) && (delete.isVisible || add.isVisible)

    /** The height of the row of [previous] and the pair, or of the two rows, from the full texts when not [compactMode]. */
    private fun middleHeight(inner: Int, compactMode: Boolean): Int {
        val h = previous.preferredSize.height
        val prev = here(previous)
        if (compactMode) return if (prev || pairShown) h else 0
        val pairHeight = when {
            !pairShown -> 0
            !(delete.isVisible && add.isVisible) -> h
            delete.preferredWidthFor(texts[delete]) + ButtonPair.GAP + add.preferredWidthFor(texts[add]) <= inner -> h
            else -> 2 * h + ButtonPair.GAP
        }
        return listOf(if (prev) h else 0, pairHeight).filter { it > 0 }.let { it.sum() + gap * (it.size - 1).coerceAtLeast(0) }
    }

    /** The height at [width] in the [compactMode] layout. The full layout comes from the full texts. */
    fun heightWith(width: Int, compactMode: Boolean): Int {
        val pad = padFor(compactMode)
        val inner = width - pad.left - pad.right
        val parts = listOfNotNull(
            accept.takeIf(::here)?.let { heightAtWidth(it, inner) },
            finish.takeIf(::here)?.let { heightAtWidth(it, inner) },
            // In a low window the list needs the height: the note is then only in the tooltip of the button
            note.takeIf { here(it) && !compactMode }?.let { heightAtWidth(it, inner) },
            middleHeight(inner, compactMode).takeIf { it > 0 },
            message.takeIf(::here)?.let { heightAtWidth(it, inner) },
        )
        return pad.top + pad.bottom + parts.sum() + gap * (parts.size - 1).coerceAtLeast(0)
    }

    override fun heightForWidth(width: Int) = heightWith(width, compact)

    override fun getPreferredSize() = Dimension(200, heightForWidth(if (width > 0) width else 200))

    override fun doLayout() {
        val pad = padFor(compact)
        val inner = width - pad.left - pad.right
        var y = pad.top
        fun row(c: Component, h: Int, x: Int = pad.left, w: Int = inner) {
            c.setBounds(x, y, w, h)
            y += h + gap
        }
        if (here(accept)) row(accept, heightAtWidth(accept, inner))
        if (here(finish)) row(finish, heightAtWidth(finish, inner))
        if (here(note)) {
            if (compact) note.setBounds(0, 0, 0, 0) else row(note, heightAtWidth(note, inner))
        }
        val h = previous.preferredSize.height
        if (compact) {
            val buttons = (if (here(previous)) 1 else 0) + (if (pairShown) listOf(delete, add).count { it.isVisible } else 0)
            if (buttons > 0) {
                val cell = (inner - ButtonPair.GAP * (buttons - 1)) / buttons
                var x = pad.left
                if (here(previous)) {
                    previous.setBounds(x, y, if (pairShown) cell else inner, h)
                    x += cell + ButtonPair.GAP
                }
                if (pairShown) pair.setBounds(x, y, pad.left + inner - x, h)
                y += h + gap
            }
        } else {
            if (here(previous)) row(previous, h)
            if (pairShown) row(pair, heightAtWidth(pair, inner))
        }
        if (here(message)) row(message, heightAtWidth(message, inner))
    }

    companion object {
        const val TIP_WIDTH = 300

        /** The compact layout has this much less padding over and under the buttons. */
        const val COMPACT_LESS = 4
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

/**
 * Small parts on a line, with a gap between them, inside the border. A part that does not fit goes on the next line.
 * The parts of a line are centered on it.
 *
 * With [flex] (the manager, 2026-12-30): the parts stay on one line with the same height. Only [flex] gets narrower when
 * there is not enough space (an [org.litvin.ui.commons.EllipsisLabel] then ends with "…"); no part moves to a next
 * line. Only when the other parts alone do not fit, the parts go on more lines.
 */
internal class ChipLine(private val flex: Component? = null) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
    }

    private fun shown(): List<Component> = components.filter { it.isVisible }

    /** With [flex]: the width of [flex] on one line in [inner], or null when the other parts alone do not fit. */
    private fun flexWidth(shown: List<Component>, inner: Int): Int? {
        val flex = flex?.takeIf { it in shown } ?: return null
        val others = shown.filter { it !== flex }.sumOf { it.preferredSize.width } + GAP * (shown.size - 1)
        val room = inner - others
        return if (room >= MIN_FLEX) minOf(flex.preferredSize.width, room) else null
    }

    /** Puts the parts into [width], and gives the height. With [apply], it also sets the bounds of the parts. */
    private fun place(width: Int, apply: Boolean): Int {
        val shown = shown()
        if (shown.isEmpty()) return 0
        val insets = insets
        val inner = (width.toLong() - insets.left - insets.right).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
        val lines = ArrayList<MutableList<Pair<Component, Dimension>>>()
        flexWidth(shown, inner)?.let { flexWidth ->
            lines += shown.map { part ->
                val size = part.preferredSize
                part to if (part === flex) Dimension(flexWidth, size.height) else size
            }.toMutableList()
        }
        var x = 0
        if (lines.isEmpty()) shown.forEach { part ->
            val size = part.preferredSize
            if (lines.isEmpty() || (x > 0 && x + size.width > inner)) {
                lines += ArrayList<Pair<Component, Dimension>>()
                x = 0
            }
            lines.last() += part to size
            x += size.width + GAP
        }
        var y = insets.top
        lines.forEachIndexed { i, line ->
            val height = line.maxOf { it.second.height }
            if (apply) {
                var left = insets.left
                line.forEach { (part, size) ->
                    part.setBounds(left, y + (height - size.height) / 2, minOf(size.width, inner), size.height)
                    left += size.width + GAP
                }
            }
            y += height + if (i < lines.lastIndex) LINE_GAP else 0
        }
        return y + insets.bottom
    }

    override fun heightForWidth(width: Int): Int = place(if (width > 0) width else Int.MAX_VALUE, false)

    override fun getPreferredSize() =
        Dimension(shown().sumOf { it.preferredSize.width + GAP } + insets.left + insets.right, heightForWidth(width))

    override fun doLayout() {
        place(width, true)
    }

    private companion object {
        const val GAP = 14
        const val LINE_GAP = 4

        /** [flex] narrower than this: the parts go on more lines. */
        const val MIN_FLEX = 80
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
