package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Graphics
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingConstants

// A197: the parts of the wizard window (the step row, the callout, the owner block, the row label width), out of DetectWizard.kt.

/**
 * The width of the row labels of a [DialogGroup] of the wizard: [DialogGroup]'s default, or more for a long label of
 * a language (the label font of [DialogGroup.row] is 12.5 pt; 4 px of slack). At most [MAX_ROW_LABEL_WIDTH].
 */
internal fun rowLabelWidth(vararg labels: String): Int {
    val font = UiKit.font(12.5f)
    val widest = labels.maxOfOrNull { kotlin.math.ceil(UiKit.textWidth(it, font)).toInt() + 4 } ?: 0
    return widest.coerceIn(DialogGroup.LABEL_WIDTH, MAX_ROW_LABEL_WIDTH)
}

private const val MAX_ROW_LABEL_WIDTH = 200

/**
 * The step row of the wizard (A136, A147): a numbered circle and a label for each item, joined by a line. The items
 * before [current] are done (a check), the [current] one is filled, and the last item (the review window) has an
 * icon. [firstNumber] is the number of the first item (0 when the row starts with step 0). The [crossed] item has a red
 * cross and a red label (the failed step; no line through the label), and with [failedEnd] the last item is the red
 * end step.
 */
internal class StepRow(labels: List<String>) : JComponent() {
    var labels: List<String> = labels
        set(value) {
            field = value
            revalidate()
            repaint()
        }

    init {
        // A label of a language can need two lines at one width and one line at another: the height follows.
        addComponentListener(object : java.awt.event.ComponentAdapter() {
            override fun componentResized(e: java.awt.event.ComponentEvent) {
                if (preferredSize.height != height) revalidate()
            }
        })
    }
    var current = 0
        set(value) {
            field = value
            repaint()
        }
    var firstNumber = 1
        set(value) {
            field = value
            repaint()
        }
    var crossed: Int? = null
        set(value) {
            field = value
            repaint()
        }
    var failedEnd = false
        set(value) {
            field = value
            repaint()
        }

    /** Two lines of labels when a label of the row does not fit its slot on one line (a long word of a language). */
    override fun getPreferredSize(): Dimension {
        val metrics = getFontMetrics(UiKit.font(11.5f, UiKit.Weight.SEMIBOLD))
        val slot = if (width > 0 && labels.isNotEmpty()) width / labels.size else Int.MAX_VALUE
        val twoLines = labels.any { lines(it, slot, metrics).size > 1 }
        return Dimension(400, if (twoLines) ROW_HEIGHT + LINE_HEIGHT else ROW_HEIGHT)
    }

    override fun paintComponent(g: Graphics) {
        if (labels.isEmpty()) return
        val g2 = UiKit.smooth(g)
        try {
            val slot = width.toDouble() / labels.size
            val cy = RADIUS + 2
            for (i in labels.indices) {
                val cx = (slot * (i + 0.5)).toInt()
                if (i < labels.lastIndex) {
                    val next = (slot * (i + 1.5)).toInt()
                    g2.color = if (i < current) Palette.LIME_LINE else Palette.LINE_2
                    g2.fillRect(cx + RADIUS + 4, cy - 1, next - cx - 2 * RADIUS - 8, 2)
                }
                val last = i == labels.lastIndex
                val cross = i == crossed
                val failEnd = failedEnd && last
                val done = i < current && !cross
                val now = i == current
                g2.stroke = BasicStroke(1.5f)
                when {
                    cross || (failEnd && !now) -> {
                        g2.color = Palette.RED_TINT
                        g2.fillOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                        g2.color = Palette.RED
                        g2.drawOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                    failEnd -> {
                        g2.color = Palette.RED
                        g2.fillOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                    now -> {
                        g2.color = Palette.LIME_FILL
                        g2.fillOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                    done -> {
                        g2.color = Palette.LIME_TINT_2
                        g2.fillOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                        g2.color = Palette.LIME
                        g2.drawOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                    else -> {
                        g2.color = Palette.LINE_5
                        g2.drawOval(cx - RADIUS, cy - RADIUS, 2 * RADIUS, 2 * RADIUS)
                    }
                }
                val mark = when {
                    cross -> UiKit.icon(Material2OutlinedAL.CLOSE, 14, Palette.RED)
                    failEnd -> UiKit.icon(Material2OutlinedMZ.PRIORITY_HIGH, 14, if (now) Palette.ON_LIME else Palette.RED)
                    done -> UiKit.icon(Material2OutlinedAL.CHECK, 14, Palette.LIME)
                    last -> UiKit.icon(Material2OutlinedMZ.OPEN_IN_NEW, 13, if (now) Palette.ON_LIME else Palette.FG_3)
                    else -> null
                }
                if (mark != null) {
                    mark.paintIcon(this, g2, cx - mark.iconWidth / 2, cy - mark.iconHeight / 2)
                } else {
                    g2.font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
                    g2.color = if (now) Palette.ON_LIME else Palette.FG_3
                    val number = "${i + firstNumber}"
                    val fm = g2.fontMetrics
                    g2.drawString(number, cx - fm.stringWidth(number) / 2, cy + (fm.ascent - fm.descent) / 2)
                }
                g2.font = UiKit.font(11.5f, if (now) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR)
                g2.color = when {
                    cross || failEnd -> Palette.RED_TEXT
                    now -> Palette.FG_STRONG
                    done -> Palette.FG_2
                    else -> Palette.FG_3
                }
                val fm = g2.fontMetrics
                val ty = cy + RADIUS + 8 + fm.ascent
                // The user (2026-12-10): no line through the label of the failed step; the red cross and color stay.
                lines(labels[i], slot.toInt(), getFontMetrics(UiKit.font(11.5f, UiKit.Weight.SEMIBOLD))).forEachIndexed { n, line ->
                    g2.drawString(line, cx - fm.stringWidth(line) / 2, ty + n * LINE_HEIGHT)
                }
            }
        } finally {
            g2.dispose()
        }
    }

    internal companion object {
        const val RADIUS = 12
        /** The circles, the labels under them, and the space for the letters under the line (g, p, y). */
        const val ROW_HEIGHT = 54
        /** The added height of the second line of a label. */
        const val LINE_HEIGHT = 15
        /** The space between two labels. */
        const val LABEL_GAP = 8

        /**
         * The lines of [label] in a slot of [slot] px: one line when it fits, else two lines, broken at the space
         * that gives the shortest longer line. A label with no space stays on one line.
         */
        fun lines(label: String, slot: Int, metrics: java.awt.FontMetrics): List<String> {
            if (metrics.stringWidth(label) <= slot - LABEL_GAP) return listOf(label)
            val breaks = label.indices.filter { label[it] == ' ' }
            val best = breaks.minByOrNull { maxOf(metrics.stringWidth(label.substring(0, it)), metrics.stringWidth(label.substring(it + 1))) }
                ?: return listOf(label)
            return listOf(label.substring(0, best), label.substring(best + 1))
        }
    }
}

/**
 * A box with a tinted background, an icon, a main line and a second line: a note that the user must see. Option B (the
 * user, 2026-12-16): [tone] gives the color (yellow: a warning, red: an error, blue: information), [textId] and
 * [secondId] the names of the two texts, and [action] a button. The button is at the right of the texts when the box
 * is wide, so that the box is low; else it is under the texts.
 */
internal class Callout(
    icon: Ikon,
    text: String,
    second: String? = null,
    private val tone: Tone = Tone.YELLOW,
    textId: String = "detect-load-text",
    secondId: String = "detect-callout-second",
    private val action: JComponent? = null,
    small: Boolean = false,
    /** .callout.info: the box has the card colors and only the icon is in the tone; null: the [tone] colors. */
    private val iconOnly: Boolean = false,
    /** The color of the second text; null: --fg (--yellow-text in a warning). */
    secondColor: java.awt.Color? = null,
) : JPanel(null), HeightForWidth, DensityAware {
    private val padY = if (small) 13 else 14

    /** TIGHT (a low tab): 6 px less padding over and under the texts. */
    override var density = Density.FULL
        set(v) {
            field = v
            val y = if (v == Density.TIGHT) padY - 6 else padY
            border = BorderFactory.createEmptyBorder(y, 17, y, 17)
        }

    // .callout of the mockups (padding 13 16, a 22 px icon, the title 600 13 px in the tone color, the text --fg; a
    // warning has --yellow-text) and the smaller .again-box (padding 12 16, a 20 px icon)
    private val iconLabel = JLabel(UiKit.icon(icon, if (small) 20 else 22, tone.ink)).apply { verticalAlignment = SwingConstants.TOP }
    private val texts = Stack(gap = 0).apply {
        add(WrapText(text, UiKit.font(13f, UiKit.Weight.SEMIBOLD), if (iconOnly) Palette.FG else tone.text, 1.45f, TEXT_WIDTH).apply {
            name = textId
        }, gapAfter = 2)
        if (second != null) {
            val color = secondColor ?: if (tone == Tone.YELLOW) Palette.YELLOW_TEXT else Palette.FG
            add(WrapText(second, UiKit.font(13f), color, 1.45f, TEXT_WIDTH).apply { name = secondId })
        }
    }

    init {
        isOpaque = false
        // the CSS padding is inside the 1 px border
        border = if (small) BorderFactory.createEmptyBorder(13, 17, 13, 17) else BorderFactory.createEmptyBorder(14, 17, 14, 17)
        add(iconLabel)
        add(texts)
        action?.let { add(it) }
    }

    /** The left edge of the texts and the width of the row of the texts and the button. */
    private fun row(width: Int): Pair<Int, Int> {
        val x = insets.left + iconLabel.preferredSize.width + ICON_GAP
        return x to (width - x - insets.right).coerceAtLeast(1)
    }

    /** True when the button goes at the right of the texts at [width]. */
    private fun actionAtRight(width: Int): Boolean {
        val a = action ?: return false
        return row(width).second - a.preferredSize.width - ACTION_GAP >= MIN_TEXT_WIDTH
    }

    private fun textWidth(width: Int): Int {
        val w = row(width).second
        return if (actionAtRight(width)) w - action!!.preferredSize.width - ACTION_GAP else w
    }

    /** A153: the height of the texts at the real width of their column, so that a second line of a text is not cut. */
    override fun heightForWidth(width: Int): Int {
        val pad = insets
        val textH = heightAtWidth(texts, textWidth(width))
        val a = action?.preferredSize?.height ?: 0
        val content = when {
            action == null -> textH
            actionAtRight(width) -> maxOf(textH, a)
            else -> textH + ACTION_TOP + a
        }
        return pad.top + pad.bottom + maxOf(iconLabel.preferredSize.height, content)
    }

    override fun getPreferredSize(): Dimension {
        val w = if (width > 0) width else TEXT_WIDTH + insets.left + insets.right + iconLabel.preferredSize.width + ICON_GAP
        return Dimension(w, heightForWidth(w))
    }

    override fun doLayout() {
        val pad = insets
        val icon = iconLabel.preferredSize
        iconLabel.setBounds(pad.left, pad.top, icon.width, icon.height)
        val (x, rowWidth) = row(width)
        val w = textWidth(width)
        val textH = heightAtWidth(texts, w)
        val a = action ?: run {
            texts.setBounds(x, pad.top, w, textH)
            return
        }
        val size = a.preferredSize
        if (actionAtRight(width)) {
            val inner = height - pad.top - pad.bottom
            texts.setBounds(x, pad.top + ((inner - textH) / 2).coerceAtLeast(0), w, textH)
            a.setBounds(x + rowWidth - size.width, pad.top + ((inner - size.height) / 2).coerceAtLeast(0), size.width, size.height)
        } else {
            texts.setBounds(x, pad.top, w, textH)
            a.setBounds(x, pad.top + textH + ACTION_TOP, minOf(size.width, rowWidth), size.height)
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            // .callout.info and a neutral callout have the card colors; .callout.preview (blue) is tinted
            val plain = iconOnly || tone == Tone.NEUTRAL
            g2.color = if (plain) Palette.CARD else tone.fill
            g2.fillRoundRect(0, 0, width - 1, height - 1, 20, 20)
            g2.color = if (plain) Palette.LINE else tone.line
            g2.drawRoundRect(0, 0, width - 1, height - 1, 20, 20)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val TEXT_WIDTH = 540
        const val ICON_GAP = 12
        const val ACTION_GAP = 16
        const val ACTION_TOP = 10
        const val MIN_TEXT_WIDTH = 380
    }
}

/**
 * The modal behavior of the wizard frame (the user, 2026-12-10: the maximize button of the title bar, as the review
 * window has, needs a frame; a dialog has no such button). While the wizard is open, [owner] is disabled, so it takes
 * no input, also not in its native video. When the system activates [owner] (the taskbar, Alt+Tab), [front] comes to
 * the front. [release] enables [owner] again; the wizard calls it on each way out.
 */
internal class OwnerBlock(private val owner: Window?, private val front: Window) {
    /** True while [owner] is disabled by this block. */
    var blocked = false
        private set

    private val bringFront = object : WindowAdapter() {
        override fun windowActivated(event: WindowEvent?) {
            if (front.isShowing) EventQueue.invokeLater { front.toFront() }
        }
    }

    fun block() {
        val window = owner ?: return
        if (blocked) return
        blocked = true
        window.isEnabled = false
        window.addWindowListener(bringFront)
    }

    fun release() {
        val window = owner ?: return
        if (!blocked) return
        blocked = false
        window.removeWindowListener(bringFront)
        window.isEnabled = true
        if (window.isShowing) window.toFront()
    }
}
