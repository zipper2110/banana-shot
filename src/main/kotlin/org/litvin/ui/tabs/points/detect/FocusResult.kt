package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.Dimension
import java.awt.Graphics
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * One task of the review on the Result step (.b-step of step-5-result.html, option B): --panel-dim, --line, radius 10,
 * padding 14 16, 8 px between the parts. The top row has the number (a 26 px --raised circle, 700 12 px), the
 * [badge] ("optional", --fg-3 12 px) and the [ikon] (--fg-3) at the right. The [text] (13 px, --fg, 1.5) is under it.
 */
internal class ReviewStep(number: Int, ikon: Ikon, text: String, badge: String?, textId: String?) : JPanel(null), HeightForWidth, DensityAware {
    /**
     * TIGHT (a low tab): less padding, and the number at the left of the badge and the text, with no icon, so
     * that the Result page fits a work area of 1280x700.
     */
    override var density = Density.FULL
    private val tight get() = density == Density.TIGHT
    private val padY get() = if (tight) PAD_Y - 7 else PAD_Y
    private val padX get() = if (tight) PAD_X - 5 else PAD_X
    private val textX get() = if (tight) padX + DISC + 10 else PAD_X
    private val badgeHeight get() = badgeLabel?.preferredSize?.height ?: 0

    private val disc = object : JComponent() {
        init {
            preferredSize = Dimension(DISC, DISC)
        }

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = Palette.RAISED
                g2.fillOval(0, 0, DISC, DISC)
                val f = UiKit.font(12f, UiKit.Weight.BOLD)
                val text = number.toString()
                UiKit.drawText(g2, text, f, Palette.FG, (DISC - UiKit.textWidth(text, f)) / 2f, 0f, DISC.toFloat())
            } finally {
                g2.dispose()
            }
        }
    }
    private val badgeLabel = badge?.let { JLabel(it).apply { font = UiKit.font(12f); foreground = Palette.FG_3 } }
    private val icon = JLabel(UiKit.icon(ikon, ICON, Palette.FG_3))
    private val body = WrapText(text, UiKit.font(13f), Palette.FG, 1.5f, 300).apply { name = textId }

    init {
        isOpaque = false
        add(disc)
        badgeLabel?.let { add(it) }
        add(icon)
        add(body)
    }

    override fun heightForWidth(width: Int): Int {
        val textW = width - textX - padX
        if (!tight) return 2 * padY + DISC + GAP + heightAtWidth(body, textW)
        return 2 * padY + maxOf(DISC, (if (badgeLabel != null) badgeHeight + 2 else 0) + heightAtWidth(body, textW))
    }

    override fun getPreferredSize() = Dimension(260, heightForWidth(260))

    override fun doLayout() {
        disc.setBounds(padX, padY, DISC, DISC)
        icon.isVisible = !tight
        val w = width - textX - padX
        if (tight) {
            badgeLabel?.let { it.setBounds(textX, padY, it.preferredSize.width, badgeHeight) }
            val top = padY + if (badgeLabel != null) badgeHeight + 2 else 0
            body.setBounds(textX, top, w, heightAtWidth(body, w))
            return
        }
        badgeLabel?.let { val p = it.preferredSize; it.setBounds(PAD_X + DISC + 10, padY + (DISC - p.height) / 2, p.width, p.height) }
        val i = icon.preferredSize
        icon.setBounds(width - PAD_X - i.width, padY + (DISC - i.height) / 2, i.width, i.height)
        body.setBounds(PAD_X, padY + DISC + GAP, w, heightAtWidth(body, w))
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val shape = RoundRectangle2D.Double(0.5, 0.5, width - 1.0, height - 1.0, 20.0, 20.0)
            g2.color = Palette.PANEL_DIM
            g2.fill(shape)
            g2.color = Palette.LINE
            g2.draw(shape)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        // the CSS padding is inside the 1 px border
        const val PAD_X = 17
        const val PAD_Y = 15
        const val DISC = 26
        const val GAP = 8
        const val ICON = 20
    }
}

/** A line of the "What happened" card: the name, the value, and the look of the value. */
internal data class Fact(val key: String, val value: String, val kind: Kind = Kind.PLAIN, val id: String? = null) {
    enum class Kind { PLAIN, ERROR, PATH }
}

/**
 * The "What happened" card of a failed or stopped run (.card with .group-cap and .facts of step-5-result.html): the
 * head (a 16 px --fg-3 icon and the eyebrow, padding 14 18 4), then a line for each fact (a 120 px name column,
 * 11 px above and under each line, a --line between the lines). The name is 12.5 px --fg-2; the value is --fg, an
 * error is --red-text, and a path is 12 px Consolas in --fg-2. [action]: a small button at the right end of the head; it
 * is in the space around the head, so the card does not get higher.
 */
internal class FactsCard(title: String, private val facts: List<Fact>, id: String? = null, private val action: JComponent? = null) : JPanel(null), HeightForWidth {
    private val head = JLabel(org.litvin.i18n.DisplayFormats.upper(title), UiKit.icon(Material2OutlinedAL.ERROR_OUTLINE, 16, Palette.FG_3), JLabel.LEFT).apply {
        font = UiKit.trackedFont(10.5f, 0.12, UiKit.Weight.BOLD)
        foreground = Palette.FG_3
        iconTextGap = 8
    }
    private val keys = facts.map { f -> WrapText(f.key, UiKit.font(12.5f), Palette.FG_2, 1.5f, KEY_WIDTH) }
    private val values = facts.map { f ->
        when (f.kind) {
            Fact.Kind.PLAIN -> WrapText(f.value, UiKit.font(13f, UiKit.Weight.SEMIBOLD), Palette.FG, 1.5f, 500)
            Fact.Kind.ERROR -> WrapText(f.value, UiKit.font(13f, UiKit.Weight.SEMIBOLD), Palette.RED_TEXT, 1.5f, 500)
            Fact.Kind.PATH -> WrapText(f.value, org.litvin.ui.commons.MonoFont.of(12f), Palette.FG_2, 1.5f, 500)
        }.apply { name = f.id }
    }

    init {
        name = id
        isOpaque = false
        add(head)
        action?.let { add(it) }
        keys.forEach { add(it) }
        values.forEach { add(it) }
    }

    private fun valueWidth(width: Int) = (width - 2 * PAD_X - KEY_WIDTH).coerceAtLeast(1)

    private fun lineHeight(i: Int, width: Int) =
        2 * LINE_PAD + maxOf(heightAtWidth(keys[i], KEY_WIDTH), heightAtWidth(values[i], valueWidth(width)))

    override fun heightForWidth(width: Int): Int =
        1 + HEAD_TOP + head.preferredSize.height + HEAD_BOTTOM + facts.indices.sumOf { lineHeight(it, width) + (if (it > 0) 1 else 0) } + LIST_BOTTOM + 1

    override fun getPreferredSize() = Dimension(600, heightForWidth(600))

    override fun doLayout() {
        val h = head.preferredSize
        head.setBounds(PAD_X, 1 + HEAD_TOP, h.width, h.height)
        action?.let {
            val a = it.preferredSize
            it.setBounds(width - PAD_X - a.width, 1 + HEAD_TOP + (h.height - a.height) / 2, a.width, a.height)
        }
        var y = 1 + HEAD_TOP + h.height + HEAD_BOTTOM
        facts.indices.forEach { i ->
            if (i > 0) y += 1
            val line = lineHeight(i, width)
            keys[i].setBounds(PAD_X, y + LINE_PAD, KEY_WIDTH, heightAtWidth(keys[i], KEY_WIDTH))
            values[i].setBounds(PAD_X + KEY_WIDTH, y + LINE_PAD, valueWidth(width), heightAtWidth(values[i], valueWidth(width)))
            y += line
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val shape = RoundRectangle2D.Double(0.5, 0.5, width - 1.0, height - 1.0, 20.0, 20.0)
            g2.color = Palette.CARD
            g2.fill(shape)
            g2.color = Palette.LINE
            g2.draw(shape)
            // the lines between the facts
            values.drop(1).forEach { v -> g2.fillRect(PAD_X, v.y - LINE_PAD - 1, width - 2 * PAD_X, 1) }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val PAD_X = 19
        const val HEAD_TOP = 14
        const val HEAD_BOTTOM = 8
        const val LINE_PAD = 11
        const val LIST_BOTTOM = 6
        const val KEY_WIDTH = 120
    }
}

/**
 * The parts of the Result step one under the other: 18 px apart (.b-main gap), 10 px at TIGHT. A part can have its
 * own gap after it ([gapAfter]).
 */
internal class DensityStack(private val gap: Int, private val tightGap: Int) : JPanel(null), HeightForWidth, DensityAware {
    override var density = Density.FULL
    private val gapsAfter = HashMap<java.awt.Component, Int>()

    init {
        isOpaque = false
    }

    fun add(component: JComponent, gapAfter: Int? = null): JComponent {
        super.add(component)
        if (gapAfter != null) gapsAfter[component] = gapAfter
        return component
    }

    private val shown get() = components.filter { it.isVisible }

    private fun gapAfter(c: java.awt.Component): Int = gapsAfter[c] ?: if (density == Density.TIGHT) tightGap else gap

    override fun heightForWidth(width: Int): Int {
        val parts = shown
        return parts.withIndex().sumOf { (i, c) -> heightAtWidth(c, width) + if (i < parts.lastIndex) gapAfter(c) else 0 }
    }

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 64, heightForWidth(FocusLayout.CARD_MAX - 64))

    override fun doLayout() {
        var y = 0
        shown.forEach { c ->
            val h = heightAtWidth(c, width)
            c.setBounds(0, y, width, h)
            y += h + gapAfter(c)
        }
    }
}

/** A part that a TIGHT card does not show, for example the eyebrow over the review tasks of the Result step. */
internal class HiddenWhenTight(part: JComponent) : JPanel(java.awt.BorderLayout()), DensityAware {
    override var density = Density.FULL
        set(v) {
            field = v
            isVisible = v != Density.TIGHT
        }

    init {
        isOpaque = false
        add(part)
    }
}
