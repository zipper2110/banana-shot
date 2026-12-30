package org.litvin.ui.tabs.stats

import org.litvin.scoring.Sport
import org.litvin.stats.StatSection
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.JPanel
import javax.swing.JToggleButton
import kotlin.math.ceil
import org.litvin.i18n.tr

/*
 * The row of group names of the Stats tab with the Advanced numbers (design/stats-advanced/options-3.html). It stays at
 * the top under the player names. A click on a name scrolls to its group, and the name of the group in view is marked.
 */

/** One group name of the [SectionJumpRow]: a rounded button with the full title. */
internal class SectionPill(val section: StatSection, private val sport: Sport) : JToggleButton() {
    init {
        name = "stats-jump-${section.name.lowercase()}"
        plain()
        model.addChangeListener { repaint() }
    }

    // The row of group names uses the short name, for example "Ratings" (one line at 1280 px, S7)
    val title: String get() = section.chipTitle(sport)

    override fun getPreferredSize(): Dimension {
        val icon = if (section.detection) SparkIcon.SIZE + ICON_GAP else 0
        return Dimension(ceil(UiKit.textWidth(title, FONT)).toInt() + 1 + PAD_X * 2 + icon, HEIGHT)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val hover = model.isRollover
            val border = if (isSelected) Palette.LIME_LINE else Palette.LINE_2
            UiKit.paintBox(g2, 0, 0, width, height, height / 2, if (isSelected) Palette.RAISED_2 else null, border)
            val color = if (isSelected || hover) Palette.FG else Palette.FG_2
            UiKit.drawText(g2, title, FONT, color, PAD_X.toFloat(), 0f, height.toFloat())
            if (section.detection) {
                SparkIcon(Palette.LIME).paintIcon(this, g2, PAD_X + ceil(UiKit.textWidth(title, FONT)).toInt() + ICON_GAP, (height - SparkIcon.SIZE) / 2)
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val PAD_X = 10
        const val HEIGHT = 24
        const val ICON_GAP = 4
        val FONT = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
    }
}

/**
 * The group names in one or more lines. [show] sets the groups that the tab shows, [select] marks the group in view.
 * A click calls [onJump]. A name is never cut: a name that does not fit goes to the next line.
 */
internal class SectionJumpRow(private val onJump: (StatSection) -> Unit) : JPanel(null), HeightForWidth {
    private var pills: List<SectionPill> = emptyList()

    init {
        name = "stats-jump"
        isOpaque = false
        getAccessibleContext().accessibleName = tr("stats.jump.accessible")
    }

    private var sport: Sport? = null

    /** Shows one name for each of [sections] of a match of [sport]. The names are made again only for other groups. */
    fun show(sections: List<StatSection>, sport: Sport) {
        if (sections == pills.map { it.section } && sport == this.sport) return
        this.sport = sport
        val selected = pills.firstOrNull { it.isSelected }?.section
        removeAll()
        pills = sections.map { section ->
            SectionPill(section, sport).apply {
                addActionListener {
                    // A click does not unselect the name: the name of the group in view stays marked.
                    isSelected = true
                    onJump(section)
                }
            }
        }
        pills.forEach { add(it) }
        select(selected ?: sections.firstOrNull())
        revalidate()
        repaint()
    }

    /** Marks the name of [section] and no other name. */
    fun select(section: StatSection?) {
        pills.forEach { it.isSelected = it.section == section }
    }

    val selected: StatSection? get() = pills.firstOrNull { it.isSelected }?.section

    private fun lines(width: Int): List<List<SectionPill>> {
        val lines = mutableListOf<MutableList<SectionPill>>()
        var used = 0
        for (pill in pills) {
            val w = pill.preferredSize.width
            val line = lines.lastOrNull()
            if (line != null && used + GAP + w <= width) {
                line += pill
                used += GAP + w
            } else {
                lines += mutableListOf(pill)
                used = w
            }
        }
        return lines
    }

    override fun heightForWidth(width: Int): Int {
        val count = lines(width).size
        if (count == 0) return 0
        return PAD_TOP + count * SectionPillHeight + (count - 1) * LINE_GAP + PAD_BOTTOM
    }

    override fun getPreferredSize() = Dimension(
        pills.sumOf { it.preferredSize.width } + GAP * (pills.size - 1).coerceAtLeast(0),
        heightForWidth(if (width > 0) width else Int.MAX_VALUE),
    )

    override fun doLayout() {
        var y = PAD_TOP
        for (line in lines(width)) {
            var x = 0
            for (pill in line) {
                val size = pill.preferredSize
                pill.setBounds(x, y, size.width, size.height)
                x += size.width + GAP
            }
            y += SectionPillHeight + LINE_GAP
        }
    }

    private companion object {
        const val GAP = 4
        const val LINE_GAP = 4
        const val PAD_TOP = 8
        const val PAD_BOTTOM = 8
        const val SectionPillHeight = 24
    }
}

/**
 * The small spark of a number from the detection (the mockup: a large and a small four-point star), drawn on the
 * 24-unit grid of the Material icons at [SIZE] px in [color].
 */
internal class SparkIcon(private val color: java.awt.Color, private val size: Int = SIZE) : javax.swing.Icon {
    override fun getIconWidth() = size
    override fun getIconHeight() = size

    override fun paintIcon(c: java.awt.Component?, g: Graphics, x: Int, y: Int) {
        val g2 = UiKit.smooth(g)
        try {
            g2.translate(x, y)
            g2.scale(size / 24.0, size / 24.0)
            g2.color = color
            g2.stroke = java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
            g2.draw(star(12.0, 10.0, 7.0, 1.9))
            g2.draw(star(19.0, 18.0, 3.0, 0.8))
        } finally {
            g2.dispose()
        }
    }

    /** A four-point star with its center at ([cx], [cy]), the points at [r] and the inner corners at [inner]. */
    private fun star(cx: Double, cy: Double, r: Double, inner: Double) = java.awt.geom.Path2D.Double().apply {
        moveTo(cx, cy - r)
        lineTo(cx + inner, cy - inner)
        lineTo(cx + r, cy)
        lineTo(cx + inner, cy + inner)
        lineTo(cx, cy + r)
        lineTo(cx - inner, cy + inner)
        lineTo(cx - r, cy)
        lineTo(cx - inner, cy - inner)
        closePath()
    }

    companion object {
        const val SIZE = 11
    }
}

/** Two icons side by side with [gap] px between them, centered on the height. [first] can be null. */
internal class IconPair(private val first: javax.swing.Icon?, private val second: javax.swing.Icon, private val gap: Int = 4) : javax.swing.Icon {
    override fun getIconWidth() = (first?.iconWidth?.plus(gap) ?: 0) + second.iconWidth
    override fun getIconHeight() = maxOf(first?.iconHeight ?: 0, second.iconHeight)

    override fun paintIcon(c: java.awt.Component?, g: Graphics, x: Int, y: Int) {
        var left = x
        first?.let {
            it.paintIcon(c, g, left, y + (iconHeight - it.iconHeight) / 2)
            left += it.iconWidth + gap
        }
        second.paintIcon(c, g, left, y + (iconHeight - second.iconHeight) / 2)
    }
}
