package org.litvin.ui.tabs.stats

import org.kordamp.ikonli.material2.Material2MZ
import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.Sport
import org.litvin.stats.CardMap
import org.litvin.stats.CoverageKind
import org.litvin.stats.DetectedMaps
import org.litvin.stats.MapFilter
import org.litvin.stats.ServeDirections
import org.litvin.stats.MatchStat
import org.litvin.stats.StatCoverage
import org.litvin.stats.StatGroup
import org.litvin.stats.StatSection
import org.litvin.stats.StatRow
import org.litvin.stats.StatValue
import org.litvin.stats.StatsSettingsV1
import org.litvin.ui.commons.ClickListener
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.AWTEvent
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JViewport
import javax.swing.Scrollable
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import kotlin.math.max
import kotlin.math.min
import org.litvin.i18n.tr
import org.litvin.i18n.DisplayFormats

/**
 * The columns of the table: the value of player 1, the statistic, the value of player 2 and "In video".
 * The "In video" column has a fixed width. The other columns share the rest as 1 : 2.2 : 1, with a minimum width.
 */
internal data class StatsColumns(val mid: Int, val p2: Int, val lane: Int, val end: Int) {
    val sideWidth get() = mid
    val midWidth get() = p2 - mid
    val laneWidth get() = end - lane

    /** True for the narrow lane of the tab with the Advanced numbers: only the checkbox, no lime column. */
    val compact get() = laneWidth < LANE

    companion object {
        const val LANE = 88

        /** The lane of the tab with the Advanced numbers (the build spec of S7): 34 px, only the checkbox. */
        const val COMPACT_LANE = 34
        private const val SIDE_MIN = 100
        private const val MID_MIN = 228

        /** The smallest row width that shows all columns. */
        const val MIN_WIDTH = SIDE_MIN * 2 + MID_MIN + LANE

        fun of(width: Int, laneWidth: Int = LANE): StatsColumns {
            val lane = (width - laneWidth).coerceAtLeast(0)
            var side = max(SIDE_MIN, (lane / 4.2).toInt())
            var mid = lane - side * 2
            if (mid < MID_MIN) {
                mid = MID_MIN
                side = ((lane - MID_MIN) / 2).coerceAtLeast(0)
            }
            return StatsColumns(side, side + mid, lane, width)
        }
    }
}

/** Paints the "In video" column of a row: a light lime background with a line on its left. */
/**
 * The key of a client property: true on a parent of the rows when they use the compact lane ([columnsAt]). The tab
 * with the Advanced numbers sets it.
 */
internal const val COMPACT_LANE_PROPERTY = "stats.compactLane"

/** The columns of a row of [width] in this component, with the compact lane when a parent has [COMPACT_LANE_PROPERTY]. */
internal fun Component.columnsAt(width: Int): StatsColumns {
    var c: Component? = this
    while (c != null) {
        if (c is JComponent && c.getClientProperty(COMPACT_LANE_PROPERTY) == true) return StatsColumns.of(width, StatsColumns.COMPACT_LANE)
        c = c.parent
    }
    return StatsColumns.of(width)
}

/**
 * The "In video" lane from [x] to [width]. With [compact] (the build spec of S7), there is no lane column: a row in
 * the video gets a soft wash over all its width.
 */
internal fun paintLane(g: Graphics, x: Int, width: Int, height: Int, selected: Boolean = false, compact: Boolean = false) {
    if (compact) {
        if (selected) {
            g.color = Palette.LIME_WASH
            g.fillRect(0, 0, width, height)
        }
        return
    }
    g.color = if (selected) Palette.LIME_TINT else Palette.LIME_WASH
    g.fillRect(x, 0, width - x, height)
    g.color = Palette.LIME_EDGE
    g.fillRect(x, 0, 1, height)
}

/**
 * The x and the width of the rows in a table of [width]: the full width after [StatsTable.PAD_LEFT], or at most
 * [maxWidth] in the center. The tab with the Advanced numbers keeps the two values and the bar close together this way
 * (design/stats-advanced/options-3.html: a row is at most 684 px wide and stays in the center).
 */
internal fun rowArea(width: Int, maxWidth: Int?): Pair<Int, Int> {
    val inner = (width - StatsTable.PAD_LEFT).coerceAtLeast(0)
    if (maxWidth == null || inner <= maxWidth) return StatsTable.PAD_LEFT to inner
    return StatsTable.PAD_LEFT + (inner - maxWidth) / 2 to maxWidth
}

/** The player colors of the table, with enough contrast for the surface of the theme ([Palette.readableOnSurface]). */
internal typealias PlayerColors = PerPlayer<Color>

/**
 * The header of the table: the player names over their columns, "Statistic" and "In video".
 * It stays at the top while the table scrolls.
 */
internal class StatsTableHeader : JPanel(null) {
    private val names = PerPlayer(nameLabel("stats-player-1"), nameLabel("stats-player-2"))
    private var colors: PlayerColors = PerPlayer(Palette.FG, Palette.FG)
    private val laneIcon = UiKit.icon(Material2OutlinedMZ.MOVIE, 15, Palette.SAGE)

    /** The largest width of the rows, or null for the full width ([rowArea]). */
    var maxRowWidth: Int? = null
        set(value) {
            if (field == value) return
            field = value
            revalidate()
            repaint()
        }

    init {
        isOpaque = true
        background = Palette.BG
        add(names.p1)
        add(names.p2)
    }

    private fun nameLabel(componentName: String) = JLabel().apply {
        name = componentName
        font = UiKit.font(13.5f, UiKit.Weight.BOLD)
    }

    fun show(playerNames: PerPlayer<String>, playerColors: PlayerColors) {
        colors = playerColors
        names.p1.text = playerNames.p1
        names.p2.text = playerNames.p2
        names.p1.foreground = playerColors.p1
        names.p2.foreground = playerColors.p2
        names.p1.toolTipText = playerNames.p1
        names.p2.toolTipText = playerNames.p2
        revalidate()
        repaint()
    }

    override fun getPreferredSize() = Dimension(StatsColumns.MIN_WIDTH + StatsTable.PAD_LEFT, HEIGHT)

    private val area get() = rowArea(width, maxRowWidth)
    private val columns get() = columnsAt(area.second)

    override fun doLayout() {
        val cols = columns
        val left = area.first
        val nameWidth = (cols.sideWidth - PAD - DOT - DOT_GAP).coerceAtLeast(0)
        val h = names.p1.preferredSize.height
        val y = (height - 1 - h) / 2
        val w1 = min(nameWidth, names.p1.preferredSize.width)
        val w2 = min(nameWidth, names.p2.preferredSize.width)
        if (cols.compact) {
            // The tab with the Advanced numbers: each name over its value, next to the center column. A long name that
            // does not fit there goes toward "vs" (a long name was cut at the width of the value column)
            val vs = UiKit.textWidth(tr("stats.table.vs"), VS_FONT).toInt()
            val vsLeft = cols.mid + (cols.midWidth - vs) / 2
            val p1End = (cols.mid - VALUE_GAP).let { end ->
                if (names.p1.preferredSize.width <= end - PAD - DOT - DOT_GAP) end
                else min(vsLeft - NAME_GAP, PAD + DOT + DOT_GAP + names.p1.preferredSize.width)
            }
            val c1 = min(p1End - PAD - DOT - DOT_GAP, names.p1.preferredSize.width).coerceAtLeast(0)
            val p2Start = (cols.p2 + VALUE_GAP + DOT + DOT_GAP).let { start ->
                if (names.p2.preferredSize.width <= cols.lane - PAD - start) start
                else max(vsLeft + vs + NAME_GAP + DOT + DOT_GAP, cols.lane - PAD - names.p2.preferredSize.width)
            }
            val c2 = min(cols.lane - PAD - p2Start, names.p2.preferredSize.width).coerceAtLeast(0)
            names.p1.setBounds(left + p1End - c1, y, c1, h)
            names.p2.setBounds(left + p2Start, y, c2, h)
            return
        }
        names.p1.setBounds(left + PAD + DOT + DOT_GAP, y, w1, h)
        names.p2.setBounds(left + cols.lane - PAD - w2, y, w2, h)
    }

    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        val g2 = UiKit.smooth(g)
        try {
            val cols = columns
            val left = area.first
            val centerY = (height - 1) / 2.0
            fun dot(x: Int, color: Color) {
                g2.color = color
                g2.fill(Ellipse2D.Double(x.toDouble(), centerY - DOT / 2.0, DOT.toDouble(), DOT.toDouble()))
            }
            if (cols.compact) {
                dot(names.p1.x - DOT_GAP - DOT, colors.p1)
                dot(names.p2.x - DOT_GAP - DOT, colors.p2)
            } else {
                dot(left + PAD, colors.p1)
                dot(names.p2.x - DOT_GAP - DOT, colors.p2)
            }
            val statistic = tr(if (cols.compact) "stats.table.vs" else "stats.table.statistic")
            val statisticFont = VS_FONT
            UiKit.drawText(
                g2, statistic, statisticFont, Palette.FG,
                left + cols.mid + (cols.midWidth - UiKit.textWidth(statistic, statisticFont)) / 2f, 0f, height - 1f,
            )
            g2.translate(left, 0)
            paintLane(g2, cols.lane, cols.end, height - 1, compact = cols.compact)
            if (cols.compact) {
                // Only the film icon over the narrow lane
                laneIcon.paintIcon(this, g2, cols.lane + (cols.laneWidth - laneIcon.iconWidth) / 2, (height - 1 - laneIcon.iconHeight) / 2)
                g2.translate(-left, 0)
                g2.color = Palette.LINE
                g2.fillRect(0, height - 1, width, 1)
                return
            }
            val caption = DisplayFormats.upper(tr("stats.table.inVideo"))
            val room = cols.laneWidth - laneIcon.iconWidth - CAPTION_GAP - CAPTION_PAD * 2f
            val lines = captionLines(caption, room, CAPTION_FONT)
            val textWidth = lines.maxOf { UiKit.textWidth(it, CAPTION_FONT) }
            val x = max(cols.lane + CAPTION_PAD.toFloat(), cols.lane + (cols.laneWidth - laneIcon.iconWidth - CAPTION_GAP - textWidth) / 2f)
            laneIcon.paintIcon(this, g2, x.toInt(), (height - 1 - laneIcon.iconHeight) / 2)
            val blockTop = (height - 1 - lines.size * CAPTION_LINE) / 2f
            lines.forEachIndexed { index, line ->
                UiKit.drawText(
                    g2, line, CAPTION_FONT, Palette.SAGE,
                    x + laneIcon.iconWidth + CAPTION_GAP, blockTop + index * CAPTION_LINE, CAPTION_LINE,
                )
            }
            g2.translate(-left, 0)
            g2.color = Palette.LINE
            g2.fillRect(0, height - 1, width, 1)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val HEIGHT = 42
        const val PAD = 12
        /** The space between a value (or a name) and the center column in the tab with the Advanced numbers. */
        const val VALUE_GAP = StatRowView.VALUE_GAP
        const val DOT = 9
        const val DOT_GAP = 7
        const val NAME_GAP = 16
        val VS_FONT = UiKit.font(15f)
        val CAPTION_FONT = UiKit.trackedFont(11f, 0.05, UiKit.Weight.SEMIBOLD)
        const val CAPTION_GAP = 4
        const val CAPTION_PAD = 4
        const val CAPTION_LINE = 14f
    }
}

/**
 * The lines of the "In video" caption of the statistics header. A caption that is wider than [room] breaks at a space
 * into 2 lines, so a longer translation ("DANS LA VIDÉO") fits in the column (B-11 E3-T22). The split gives the
 * narrowest widest line. A caption without a space stays one line.
 */
internal fun captionLines(caption: String, room: Float, font: Font): List<String> {
    if (UiKit.textWidth(caption, font) <= room) return listOf(caption)
    val splits = caption.indices.filter { caption[it] == ' ' }
    val best = splits.minByOrNull { index ->
        max(UiKit.textWidth(caption.substring(0, index), font), UiKit.textWidth(caption.substring(index + 1), font))
    } ?: return listOf(caption)
    return listOf(caption.substring(0, best), caption.substring(best + 1))
}

/**
 * The fixed part above the scrolled rows: the [StatsTableHeader], the row of group names ([jumpRow], only in the tab
 * with the Advanced numbers) and the Match / Set control. All stay at the top while the table scrolls. The control is
 * hidden for a match with one set.
 */
internal class StatsTableTop(
    private val header: StatsTableHeader,
    private val scopeRow: ScopeRow,
    private val jumpRow: SectionJumpRow? = null,
) : JPanel(null) {
    init {
        isOpaque = true
        background = Palette.BG
        add(header)
        jumpRow?.let { add(it) }
        add(scopeRow)
    }

    private fun area(width: Int) = rowArea(width, header.maxRowWidth)

    private fun scopeHeight(width: Int) = if (scopeRow.isVisible) scopeRow.heightForWidth(area(width).second) else 0

    private fun jumpHeight(width: Int) = jumpRow?.takeIf { it.isVisible }?.heightForWidth(area(width).second) ?: 0

    override fun getPreferredSize(): Dimension {
        val headerSize = header.preferredSize
        // Before the first layout, a wide guess: the narrow width of the header put the group names on 2 lines, and
        // the space of that second line stayed empty above the momentum chart (S7)
        val w = width.takeIf { it > 0 } ?: parent?.width?.takeIf { it > 0 } ?: WIDE
        return Dimension(headerSize.width, headerSize.height + jumpHeight(w) + scopeHeight(w))
    }

    override fun doLayout() {
        val headerHeight = header.preferredSize.height
        // The height came from another width: lay out the scroll pane again with the height of this width
        if (headerHeight + jumpHeight(width) + scopeHeight(width) != height) SwingUtilities.invokeLater { revalidate() }
        header.setBounds(0, 0, width, headerHeight)
        val (x, w) = area(width)
        val jump = jumpHeight(width)
        jumpRow?.setBounds(x, headerHeight, w, jump)
        scopeRow.setBounds(x, headerHeight + jump, w, scopeHeight(width))
    }

    private companion object {
        const val WIDE = 10_000
    }
}

/** The Match / Set control under the table header. It uses the full width of the table. */
internal class ScopeRow(private val control: ScopeControl) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(control)
    }

    override fun heightForWidth(width: Int) = PAD_Y * 2 + control.preferredSize.height + 1

    override fun getPreferredSize() = Dimension(StatsColumns.MIN_WIDTH, heightForWidth(width))

    override fun doLayout() {
        control.setBounds(0, PAD_Y, (width - PAD_RIGHT).coerceAtLeast(0), control.preferredSize.height)
    }

    override fun paintComponent(g: Graphics) {
        g.color = Palette.LINE
        g.fillRect(0, height - 1, width, 1)
    }

    private companion object {
        const val PAD_Y = 10
        const val PAD_RIGHT = 12
    }
}

/**
 * The match summary in words (B-74) above the momentum chart: a title and short sentences. A dot in the color of the
 * player is before each sentence about one player: a full dot for a strong side, a ring for a weak side. A sentence
 * with points opens its first point on a click, and the numbers of its points are small links under it. The row is
 * hidden when it has no sentences.
 */
internal class SummaryRow : JPanel(null), HeightForWidth {
    /**
     * One sentence, the color of its dot (null for no dot), and true for a ring in place of a full dot. A sentence with
     * [onClick] is a link: for example, it opens a point. [points] are the links of the points behind the sentence.
     */
    data class Item(
        val text: String,
        val color: Color?,
        val ring: Boolean = false,
        val onClick: (() -> Unit)? = null,
        val points: List<PointLink> = emptyList(),
        /** True for the title of a part, for example "What to work on": no dot, and space above it. */
        val heading: Boolean = false,
    )

    /** The number of a point as the Points tab shows it, and the action that opens the point. */
    data class PointLink(val number: Int, val open: () -> Unit)

    private var title = ""
    private var pointsLabel = ""
    private val texts = mutableListOf<WrapText>()
    private val links = mutableListOf<PointLinks?>()
    private var items: List<Item> = emptyList()

    init {
        name = "stats-summary"
        isOpaque = false
        isVisible = false
    }

    /** Shows [lines], or hides the row with no lines. [pointsLabel] is the text before the point links. */
    fun show(title: String, lines: List<Item>, pointsLabel: String = "") {
        this.title = title
        this.pointsLabel = pointsLabel
        removeAll()
        texts.clear()
        links.clear()
        lines.forEachIndexed { index, item ->
            val font = if (index == 0 || item.heading) UiKit.font(13f, UiKit.Weight.BOLD) else UiKit.font(13f)
            val click = item.onClick
            // A sentence with its point links stays in the text color: the links show that it opens points
            val color = when {
                item.heading -> Palette.SAGE
                click != null && item.points.isEmpty() -> Palette.YELLOW_TEXT
                else -> Palette.FG
            }
            texts += WrapText(item.text, font, color, lineSpacing = LINE_SPACING).also { text ->
                if (click != null) {
                    text.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    text.addMouseListener(object : MouseAdapter() {
                        override fun mouseClicked(e: MouseEvent) = click()
                    })
                }
                add(text)
            }
            links += item.points.takeIf { it.isNotEmpty() }?.let { points ->
                PointLinks(pointsLabel, points).also { it.name = "stats-summary-points-$index"; add(it) }
            }
        }
        items = lines
        getAccessibleContext().accessibleName = (listOf(title) + lines.map { it.text }).joinToString(" ")
        isVisible = lines.isNotEmpty()
        revalidate()
        repaint()
    }

    /** The sentences, for the tests. */
    val sentences: List<String> get() = texts.map { it.text }

    /** The point numbers that each sentence shows as links, for the tests. */
    val shownPoints: List<List<Int>> get() = links.map { it?.shown.orEmpty() }

    private fun textWidth(width: Int) = (columnsAt(width).lane - PAD_X * 2 - DOT_SPACE).coerceAtLeast(0)

    override fun heightForWidth(width: Int): Int {
        val w = textWidth(width)
        return PAD_TOP + TITLE + TITLE_GAP +
            texts.indices.sumOf { i ->
                headingGap(i) + texts[i].heightForWidth(w) + (links[i]?.let { LINKS_GAP + it.heightForWidth(w) } ?: 0)
            } +
            LINE_GAP * (texts.size - 1).coerceAtLeast(0) + PAD_BOTTOM + 1
    }

    override fun getPreferredSize() = Dimension(StatsColumns.MIN_WIDTH, heightForWidth(if (width > 0) width else StatsColumns.MIN_WIDTH))

    override fun doLayout() {
        val w = textWidth(width)
        var y = PAD_TOP + TITLE + TITLE_GAP
        texts.forEachIndexed { i, text ->
            y += headingGap(i)
            val h = text.heightForWidth(w)
            // A heading starts at the dots, as the title
            val x = if (items.getOrNull(i)?.heading == true) PAD_X else PAD_X + DOT_SPACE
            text.setBounds(x, y, w + PAD_X + DOT_SPACE - x, h)
            y += h
            links[i]?.let { line ->
                val lh = line.heightForWidth(w)
                line.setBounds(PAD_X + DOT_SPACE, y + LINKS_GAP, w, lh)
                y += LINKS_GAP + lh
            }
            y += LINE_GAP
        }
    }

    private fun headingGap(index: Int) = if (items.getOrNull(index)?.heading == true) HEADING_GAP else 0

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val cols = columnsAt(width)
            paintLane(g2, cols.lane, width, height, compact = cols.compact)
            val titleFont = UiKit.font(13f, UiKit.Weight.BOLD)
            g2.font = titleFont
            g2.color = Palette.SAGE
            g2.drawString(title, PAD_X.toFloat(), UiKit.baseline(titleFont, PAD_TOP.toFloat(), TITLE.toFloat()))
            texts.forEachIndexed { index, text ->
                val item = items.getOrNull(index) ?: return@forEachIndexed
                val color = item.color ?: return@forEachIndexed
                val lineHeight = text.font.size2D * LINE_SPACING
                val cy = text.y + lineHeight / 2.0
                g2.color = color
                if (item.ring) {
                    g2.stroke = BasicStroke(1.5f)
                    g2.draw(Ellipse2D.Double(PAD_X + 0.75, cy - DOT / 2.0 + 0.75, DOT - 1.5, DOT - 1.5))
                } else {
                    g2.fill(Ellipse2D.Double(PAD_X.toDouble(), cy - DOT / 2.0, DOT.toDouble(), DOT.toDouble()))
                }
            }
            g2.color = Palette.LINE
            g2.fillRect(0, height - 1, width, 1)
        } finally {
            g2.dispose()
        }
    }

    /**
     * The links of the points of one sentence: "Points: 12 35 78 + 3". At most [MAX_LINKS] show first; a click on
     * "+ n" shows all. The links wrap to the next line when the width is too small.
     */
    private inner class PointLinks(label: String, private val points: List<PointLink>) : JPanel(null), HeightForWidth {
        private var expanded = false
        private val font = UiKit.font(12f)

        init {
            isOpaque = false
            build(label)
        }

        val shown: List<Int> get() = (if (expanded) points else points.take(MAX_LINKS)).map { it.number }

        private fun build(label: String) {
            removeAll()
            if (label.isNotEmpty()) add(JLabel(label).also { it.font = font; it.foreground = Palette.FG_2 })
            for (point in if (expanded) points else points.take(MAX_LINKS)) {
                add(link(point.number.toString(), "stats-summary-point-${point.number}", point.open))
            }
            val more = points.size - MAX_LINKS
            if (!expanded && more > 0) {
                add(link("+\u00a0$more", "stats-summary-more") {
                    expanded = true
                    build(label)
                    this@SummaryRow.revalidate()
                    this@SummaryRow.repaint()
                })
            }
        }

        private fun link(text: String, componentName: String, action: () -> Unit) = JLabel(text).also { label ->
            label.name = componentName
            label.font = font
            label.foreground = Palette.YELLOW_TEXT
            label.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            label.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) = action()
            })
        }

        /** The place of each label for [width], and the height. */
        private fun place(width: Int, apply: Boolean): Int {
            var x = 0
            var y = 0
            var lineHeight = 0
            for (c in components) {
                val size = c.preferredSize
                if (x > 0 && x + size.width > width) {
                    x = 0
                    y += lineHeight + LINK_ROW_GAP
                    lineHeight = 0
                }
                if (apply) c.setBounds(x, y, size.width, size.height)
                x += size.width + LINK_GAP
                lineHeight = maxOf(lineHeight, size.height)
            }
            return y + lineHeight
        }

        override fun heightForWidth(width: Int): Int = place(width, apply = false)

        override fun getPreferredSize() = Dimension(width, heightForWidth(if (width > 0) width else StatsColumns.MIN_WIDTH))

        override fun doLayout() {
            place(width, apply = true)
        }
    }

    private companion object {
        const val PAD_X = 12
        const val PAD_TOP = 12
        const val PAD_BOTTOM = 10
        const val TITLE = 18
        const val TITLE_GAP = 4
        const val LINE_GAP = 3
        const val LINKS_GAP = 1
        const val HEADING_GAP = 8
        const val LINK_GAP = 8
        const val LINK_ROW_GAP = 2
        const val MAX_LINKS = 8
        const val DOT = 7
        const val DOT_SPACE = 16
        const val LINE_SPACING = 1.4f
    }
}

/** The momentum chart with its title, and its "In video" checkbox in the last column. */
internal class MomentumRow(private val chart: MomentumChart, private val check: InVideoCheck) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(chart)
        add(check)
    }

    /**
     * The chart has the same height in each layout. The chart takes its two name lines from this height, so 64 px of
     * the mockup left only about 16 px for the line (the user, 2026-12-31: "so cramped vertically").
     */
    override fun heightForWidth(width: Int) = PAD_TOP + TITLE + 2 + CHART + PAD_BOTTOM + 1

    override fun getPreferredSize() = Dimension(StatsColumns.MIN_WIDTH, heightForWidth(width))

    override fun doLayout() {
        val cols = columnsAt(width)
        chart.setBounds(PAD_X, PAD_TOP + TITLE + 2, (cols.lane - PAD_X * 2).coerceAtLeast(0), CHART)
        val size = check.preferredSize
        check.setBounds(cols.lane + (cols.laneWidth - size.width) / 2, LANE_TOP, size.width, size.height)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val cols = columnsAt(width)
            paintLane(g2, cols.lane, width, height, compact = cols.compact)
            val titleFont = UiKit.font(13f, UiKit.Weight.BOLD)
            val helpFont = UiKit.font(11.5f)
            val title = tr("stats.group.momentum")
            val baseline = UiKit.baseline(titleFont, PAD_TOP.toFloat(), TITLE.toFloat())
            g2.font = titleFont
            g2.color = Palette.SAGE
            g2.drawString(title, PAD_X.toFloat(), baseline)
            val helpX = PAD_X + UiKit.textWidth(title, titleFont) + 10
            val help = UiKit.ellipsize(HELP, helpFont, cols.lane - PAD_X - helpX)
            g2.font = helpFont
            g2.color = Palette.FG_2
            g2.drawString(help, helpX, baseline)
            g2.color = Palette.LINE
            g2.fillRect(0, height - 1, width, 1)
        } finally {
            g2.dispose()
        }
    }

    companion object {
        val HELP: String get() = tr("stats.momentum.help")
        private const val PAD_X = 12
        private const val PAD_TOP = 12
        private const val PAD_BOTTOM = 8
        private const val TITLE = 18
        // The same as the preferred height of MomentumChart
        private const val CHART = 160
        private const val LANE_TOP = 10
    }
}

/**
 * The title of a group, between two lines, and the count of its rows in the video ("2 of 4") in the last column.
 * A group with only numbers from the detection ([detection]) has a small spark after its title.
 */
internal class GroupHeaderRow(
    componentName: String,
    private val titleOf: () -> String,
    private val detection: Boolean = false,
) : JPanel(null), HeightForWidth {
    constructor(group: StatGroup, sport: () -> Sport) :
        this("stats-group-${group.name.lowercase()}", { group.title(sport()) }, group == StatGroup.SHOTS)

    /** The count in the "In video" column, for example "2 of 4". */
    var countText: String = ""
        private set
    private var hasSelected = false

    init {
        name = componentName
        isOpaque = false
    }

    fun showCount(selected: Int, total: Int) {
        // A group with no row for the video (the rows from the detection, for now) shows no count.
        countText = if (total == 0) "" else tr("stats.table.groupCount", "selected" to selected, "total" to total)
        hasSelected = selected > 0
        getAccessibleContext().accessibleName = tr("stats.table.groupCount.accessible", "group" to titleOf(), "count" to countText)
        repaint()
    }

    override fun heightForWidth(width: Int) = padTop(width) + LINE + PAD_BOTTOM

    override fun getPreferredSize() = Dimension(StatsColumns.MIN_WIDTH, heightForWidth(width))

    /** The space above the title: 16 in the tab with the Advanced numbers (the build spec of S7), else 18. */
    private fun padTop(width: Int) = if (columnsAt(width).compact) COMPACT_PAD_TOP else PAD_TOP

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val cols = columnsAt(width)
            paintLane(g2, cols.lane, width, height, compact = cols.compact)
            val title = DisplayFormats.upper(titleOf())
            val spark = if (detection) SparkIcon.SIZE + GAP / 2 else 0
            val titleWidth = UiKit.textWidth(title, TITLE_FONT) + spark
            val lineTop = padTop(width).toFloat()
            val free = (cols.lane - PAD_X * 2 - titleWidth - GAP * 2).coerceAtLeast(0f)
            // The tab with the Advanced numbers: the title at the left, the line only after it (S7)
            val before = if (cols.compact) 0f else min(BEFORE_MAX, free / 2)
            val lineY = (lineTop + LINE / 2).toInt()
            g2.color = Palette.LINE_2
            g2.fillRect(PAD_X, lineY, before.toInt(), 1)
            val titleX = PAD_X + before + if (cols.compact) 0 else GAP
            UiKit.drawText(g2, title, TITLE_FONT, Palette.SAGE, titleX, lineTop, LINE.toFloat())
            if (detection) {
                val sparkX = (titleX + titleWidth - SparkIcon.SIZE).toInt()
                SparkIcon(Palette.LIME).paintIcon(this, g2, sparkX, (lineTop + (LINE - SparkIcon.SIZE) / 2f).toInt())
            }
            val afterX = (titleX + titleWidth + GAP).toInt()
            g2.color = Palette.LINE_2
            g2.fillRect(afterX, lineY, (cols.lane - PAD_X - afterX).coerceAtLeast(0), 1)
            val countWidth = UiKit.textWidth(countText, COUNT_FONT)
            UiKit.drawText(
                g2, countText, COUNT_FONT, if (hasSelected) Palette.LIME else Palette.FG_3,
                cols.lane + (cols.laneWidth - countWidth) / 2f, (height - PAD_BOTTOM - LINE).toFloat(), LINE.toFloat(),
            )
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val PAD_X = 12
        const val PAD_TOP = 18
        const val PAD_BOTTOM = 6
        const val LINE = 16
        const val COMPACT_PAD_TOP = 16
        const val GAP = 12
        const val BEFORE_MAX = 64f
        val TITLE_FONT = UiKit.trackedFont(11.5f, 0.08, UiKit.Weight.BOLD)
        val COUNT_FONT = UiKit.font(11f)
    }
}

/**
 * The point length limits in a dashed box under the title of the Point length group.
 * The parts go to a second line when the box is too narrow.
 */
internal class LimitsBox(shortLimit: LimitStepper, longLimit: LimitStepper) : JPanel(null) {
    private val items: List<List<JComponent>> = listOf(
        listOf(JLabel(UiKit.icon(Material2MZ.TUNE, 16, Palette.SAGE))),
        listOf(text(tr("stats.limits.short")), shortLimit, text(tr("stats.limits.short.unit"))),
        listOf(text(tr("stats.limits.long")), longLimit, text(tr("stats.limits.long.unit"))),
    )

    init {
        isOpaque = false
        toolTipText = TOOLTIP
        items.flatten().forEach { add(it) }
    }

    private fun text(value: String) = JLabel(value).apply {
        font = UiKit.font(12f)
        foreground = Palette.FG_2
    }

    private fun itemWidth(item: List<JComponent>) = item.sumOf { it.preferredSize.width } + PAIR_GAP * (item.size - 1)

    /** The items of each line for an inner width. */
    private fun lines(inner: Int): List<List<List<JComponent>>> {
        val lines = mutableListOf<MutableList<List<JComponent>>>()
        var used = 0
        for (item in items) {
            val w = itemWidth(item)
            val line = lines.lastOrNull()
            if (line != null && used + ITEM_GAP + w <= inner) {
                line += item
                used += ITEM_GAP + w
            } else {
                lines += mutableListOf(item)
                used = w
            }
        }
        return lines
    }

    fun heightForWidth(width: Int): Int {
        val count = lines(width - PAD_X * 2).size
        return PAD_Y * 2 + count * LINE + (count - 1) * LINE_GAP
    }

    override fun getPreferredSize() = Dimension(
        items.sumOf { itemWidth(it) } + ITEM_GAP * (items.size - 1) + PAD_X * 2,
        heightForWidth(if (width > 0) width else 600),
    )

    override fun doLayout() {
        val inner = width - PAD_X * 2
        var y = PAD_Y
        for (line in lines(inner)) {
            val lineWidth = line.sumOf { itemWidth(it) } + ITEM_GAP * (line.size - 1)
            var x = PAD_X + (inner - lineWidth) / 2
            for (item in line) {
                for (part in item) {
                    val size = part.preferredSize
                    part.setBounds(x, y + (LINE - size.height) / 2, size.width, size.height)
                    x += size.width + PAIR_GAP
                }
                x += ITEM_GAP - PAIR_GAP
            }
            y += LINE + LINE_GAP
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val shape = RoundRectangle2D.Double(0.5, 0.5, width - 1.0, height - 1.0, 11.0, 11.0)
            g2.color = Palette.CARD
            g2.fill(shape)
            g2.color = Palette.LINE_2
            g2.stroke = BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(3f, 3f), 0f)
            g2.draw(shape)
        } finally {
            g2.dispose()
        }
    }

    companion object {
        val TOOLTIP: String get() = tr("stats.limits.tooltip")
        private const val PAD_X = 12
        private const val PAD_Y = 7
        private const val LINE = 24
        private const val LINE_GAP = 6
        private const val ITEM_GAP = 16
        private const val PAIR_GAP = 6
    }
}

/** The row of the [LimitsBox]. The box uses the width of the first three columns. */
internal class LimitsRow(private val box: LimitsBox) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(box)
    }

    private fun boxWidth(width: Int) = (columnsAt(width).lane - PAD_X * 2).coerceAtLeast(0)

    override fun heightForWidth(width: Int) = box.heightForWidth(boxWidth(width)) + PAD_BOTTOM

    override fun getPreferredSize() = Dimension(StatsColumns.MIN_WIDTH, heightForWidth(width))

    override fun doLayout() {
        box.setBounds(PAD_X, 0, boxWidth(width), height - PAD_BOTTOM)
    }

    override fun paintComponent(g: Graphics) = columnsAt(width).let { paintLane(g, it.lane, width, height, compact = it.compact) }

    private companion object {
        const val PAD_X = 12
        const val PAD_BOTTOM = 6
    }
}

/**
 * A value of the table: the main text, and the detail in a smaller, muted line under it.
 * A value that comes from one point has a play icon, and a click opens the point in the Points tab.
 */
internal class ValueCell(
    componentName: String,
    align: Int,
    shared: Boolean,
    private val onOpenPoint: (String) -> Unit,
) : JPanel(null) {
    val main = JLabel().apply {
        name = "$componentName-text"
        font = UiKit.font(if (shared) 18f else 19f, UiKit.Weight.BOLD)
        // The icon is on the inner side of the value: after it on the left, and before it on the right.
        horizontalTextPosition = if (align == SwingConstants.RIGHT) SwingConstants.RIGHT else SwingConstants.LEFT
        iconTextGap = 4
    }
    val detail = JLabel().apply {
        name = "$componentName-detail"
        font = UiKit.font(11.5f)
        foreground = Palette.FG_3
    }
    private var pointId: String? = null
    private var color: Color = Palette.FG_2
    private var hover = false

    /** The side of the texts: [SwingConstants.LEFT], [SwingConstants.RIGHT] or [SwingConstants.CENTER]. */
    var align: Int = align
        set(value) {
            field = value
            main.horizontalTextPosition = if (value == SwingConstants.RIGHT) SwingConstants.RIGHT else SwingConstants.LEFT
            revalidate()
        }
    private val click = ClickListener { pointId?.let(onOpenPoint) }
    private val mouse = object : MouseAdapter() {
        override fun mousePressed(e: MouseEvent) = click.mousePressed(e)
        override fun mouseReleased(e: MouseEvent) = click.mouseReleased(e)
        override fun mouseEntered(e: MouseEvent) = setHover(true)
        override fun mouseExited(e: MouseEvent) = setHover(false)
    }

    init {
        name = componentName
        isOpaque = false
        add(main)
        add(detail)
    }

    fun show(value: StatValue, color: Color, pointId: String?) {
        this.color = color
        main.text = value.text
        main.icon = if (pointId != null) PLAY_ICON else null
        detail.text = value.detail.orEmpty()
        detail.isVisible = value.detail != null
        if (pointId != this.pointId) {
            if (this.pointId == null) addMouseListener(mouse)
            if (pointId == null) {
                removeMouseListener(mouse)
                hover = false
            }
            this.pointId = pointId
            // A tooltip adds a mouse listener, so only a value with a point has one.
            toolTipText = if (pointId != null) tr("stats.value.open.tooltip") else null
            cursor = Cursor.getPredefinedCursor(if (pointId != null) Cursor.HAND_CURSOR else Cursor.DEFAULT_CURSOR)
        }
        main.foreground = if (hover) Palette.FG_STRONG else color
        revalidate()
        repaint()
    }

    private fun setHover(value: Boolean) {
        if (hover == value) return
        hover = value
        main.foreground = if (hover) Palette.FG_STRONG else color
        repaint()
    }

    fun contentHeight(): Int = main.preferredSize.height + if (detail.isVisible) detail.preferredSize.height - DETAIL_OVERLAP else 0

    override fun getPreferredSize() = Dimension(
        max(main.preferredSize.width, if (detail.isVisible) detail.preferredSize.width else 0),
        contentHeight(),
    )

    override fun doLayout() {
        fun x(w: Int) = when (align) {
            SwingConstants.RIGHT -> width - w
            SwingConstants.CENTER -> (width - w) / 2
            else -> 0
        }
        val mainSize = main.preferredSize
        val mainWidth = min(mainSize.width, width)
        main.setBounds(x(mainWidth), 0, mainWidth, mainSize.height)
        val detailSize = detail.preferredSize
        val detailWidth = min(detailSize.width, width)
        detail.setBounds(x(detailWidth), mainSize.height - DETAIL_OVERLAP, detailWidth, detailSize.height)
    }

    override fun paintComponent(g: Graphics) {
        if (!hover || pointId == null) return
        val g2 = UiKit.smooth(g)
        try {
            val b = main.bounds
            UiKit.paintBox(g2, b.x - 2, b.y + 2, b.width + 4, b.height - 4, 3, Palette.LIME_TINT_2, null)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        /** The two lines are closer than the label heights, like a line height of 1.2. */
        const val DETAIL_OVERLAP = 3
        val PLAY_ICON = UiKit.icon(Material2MZ.PLAY_CIRCLE_FILLED, 15, Palette.LIME)
    }
}

/**
 * One statistic, mirrored like the video card: the value of player 1 on the left, the label and the bar
 * in the middle, the value of player 2 on the right, and the "In video" checkbox in the last column.
 * The value of the player that leads is brighter. A row without a value shows why under its label.
 */
internal class StatRowView(val stat: MatchStat, onInVideo: (MatchStat, Boolean, InVideoCheck) -> Unit, onOpenPoint: (String) -> Unit) :
    JPanel(null), HeightForWidth {
    private val key = stat.key
    val p1 = ValueCell("stats-value-$key-p1", SwingConstants.LEFT, shared = false, onOpenPoint)
    val p2 = ValueCell("stats-value-$key-p2", SwingConstants.RIGHT, shared = false, onOpenPoint)
    val shared = ValueCell("stats-value-$key", SwingConstants.CENTER, shared = true, onOpenPoint)
    val label = JLabel().apply {
        name = "stats-label-$key"
        font = UiKit.font(12.5f)
        horizontalAlignment = SwingConstants.CENTER
        horizontalTextPosition = SwingConstants.LEFT
        iconTextGap = 5
    }
    private val bar = CompareBar()
    val reason = WrapText("", UiKit.font(11.5f).deriveFont(Font.ITALIC), Palette.FG_3, SwingConstants.CENTER, lineSpacing = 1.3f).apply {
        name = "stats-reason-$key"
    }
    val check = InVideoCheck("stats-in-video-$key").apply {
        addActionListener { onInVideo(stat, isSelected, this) }
    }
    private var selected = false

    /** True in the tab with the Advanced numbers: the bars go out from a center line ([CompareBar.mirrored]). */
    var mirrored: Boolean
        get() = bar.mirrored
        set(value) {
            bar.mirrored = value
            // The values next to the center column (the build spec of S7: the user found them too far apart)
            p1.align = if (value) SwingConstants.RIGHT else SwingConstants.LEFT
            p2.align = if (value) SwingConstants.LEFT else SwingConstants.RIGHT
            revalidate()
        }

    var hovered = false
        set(value) {
            if (field == value) return
            field = value
            repaint()
        }

    init {
        name = "stats-row-$key"
        isOpaque = false
        listOf(p1, p2, shared, label, bar, reason, check).forEach { add(it) }
    }

    /** Shows [row]. [description] is the longer explanation of the row, or null. */
    fun show(row: StatRow, description: String?, inVideo: Boolean, colors: PlayerColors) {
        label.text = row.label
        label.foreground = if (row.available) Palette.FG else Palette.FG_3
        val icon = when {
            !row.available -> INFO_ICON
            description != null -> HELP_ICON
            else -> null
        }
        // A number from the detection has the small spark of the mockup after its label.
        label.icon = if (row.fromDetection) IconPair(icon, SPARK_ICON) else icon
        val source = tr("stats.detected.source").takeIf { row.fromDetection }
        label.toolTipText = (if (row.available) listOfNotNull(description, source) else listOfNotNull(row.unavailableReason, description, source))
            .joinToString(" ").ifEmpty { null }
        val values = row.values
        val sharedValue = row.shared
        when {
            !row.available -> {
                p1.show(StatValue("—"), Palette.HOVER_LINE, null)
                p2.show(StatValue("—"), Palette.HOVER_LINE, null)
                reason.text = row.unavailableReason.orEmpty()
                setParts(sides = true, bar = false, reason = true, shared = false)
            }
            sharedValue != null -> {
                shared.show(sharedValue, Palette.FG_STRONG, row.sharedPointId)
                setParts(sides = false, bar = false, reason = false, shared = true)
            }
            values != null -> {
                // The tab with the Advanced numbers colors the smaller count of the faults and errors (the build spec)
                val lower = row.lowerIsBetter || (mirrored && stat in StatSection.LOWER_IS_BETTER)
                val lead = if (row.neutral) 0 else leader(row.bar, lower)
                p1.show(values.p1, if (lead == 1) Palette.FG_STRONG else Palette.FG_2, null)
                p2.show(values.p2, if (lead == 2) Palette.FG_STRONG else Palette.FG_2, null)
                bar.values = row.bar
                bar.colors = colors
                bar.max = row.barMax
                bar.leader = lead
                // A row of advanced mode tells which part of the points it counts, under the bar (B-68).
                val coverage = row.coverage?.let(::coverageText)
                reason.text = coverage.orEmpty()
                setParts(sides = true, bar = row.bar != null, reason = coverage != null, shared = false)
            }
        }
        check.isVisible = true
        check.isSelected = inVideo
        check.toolTipText = if (row.available) tr("stats.inVideo.tooltip") else tr("stats.inVideo.noValue.tooltip")
        selected = inVideo
        revalidate()
        repaint()
    }

    /** Shows the new selection after a click, before the next [show]. */
    fun showSelected(inVideo: Boolean) {
        check.isSelected = inVideo
        selected = inVideo
        repaint()
    }

    private fun setParts(sides: Boolean, bar: Boolean, reason: Boolean, shared: Boolean) {
        p1.isVisible = sides
        p2.isVisible = sides
        this.bar.isVisible = bar
        this.reason.isVisible = reason
        this.shared.isVisible = shared
    }

    private fun midHeight(midWidth: Int): Int {
        var h = label.preferredSize.height
        if (bar.isVisible) h += BAR_TOP + bar.barHeight
        if (reason.isVisible) h += REASON_TOP + reason.heightForWidth(midWidth)
        if (shared.isVisible) h += shared.contentHeight() - SHARED_OVERLAP
        return h
    }

    private fun innerMidWidth(cols: StatsColumns) = (cols.midWidth - MID_PAD_X * 2).coerceAtLeast(0)

    override fun heightForWidth(width: Int): Int {
        val cols = columnsAt(width)
        val sides = if (p1.isVisible) max(p1.contentHeight(), p2.contentHeight()) else 0
        return maxOf(MIN_HEIGHT, midHeight(innerMidWidth(cols)) + PAD_Y * 2, sides + PAD_Y * 2)
    }

    override fun getPreferredSize() = Dimension(StatsColumns.MIN_WIDTH, heightForWidth(if (width > 0) width else StatsColumns.MIN_WIDTH))

    override fun doLayout() {
        val cols = columnsAt(width)
        val rowHeight = height - 1
        val sideWidth = (cols.sideWidth - SIDE_PAD_X).coerceAtLeast(0)
        fun side(cell: ValueCell, x: Int) {
            val h = cell.contentHeight()
            cell.setBounds(x, (rowHeight - h) / 2, sideWidth, h)
        }
        if (mirrored) {
            side(p1, (cols.mid - VALUE_GAP - sideWidth).coerceAtLeast(0))
            side(p2, cols.p2 + VALUE_GAP)
        } else {
            side(p1, SIDE_PAD_X)
            side(p2, cols.p2)
        }

        val midX = cols.mid + MID_PAD_X
        val midWidth = innerMidWidth(cols)
        var y = (rowHeight - midHeight(midWidth)) / 2
        val labelHeight = label.preferredSize.height
        label.setBounds(midX, y, midWidth, labelHeight)
        y += labelHeight
        if (bar.isVisible) {
            bar.setBounds(midX, y + BAR_TOP, midWidth, bar.barHeight)
            y += BAR_TOP + bar.barHeight
        }
        if (reason.isVisible) {
            val h = reason.heightForWidth(midWidth)
            reason.setBounds(midX, y + REASON_TOP, midWidth, h)
            y += REASON_TOP + h
        }
        if (shared.isVisible) shared.setBounds(midX, y - SHARED_OVERLAP, midWidth, shared.contentHeight())

        val size = check.preferredSize
        check.setBounds(cols.lane + (cols.laneWidth - size.width) / 2, (rowHeight - size.height) / 2, size.width, size.height)
    }

    override fun paintComponent(g: Graphics) {
        val cols = columnsAt(width)
        if (hovered) {
            g.color = Palette.ROW_HOVER
            g.fillRect(0, 0, width, height)
        }
        paintLane(g, cols.lane, width, height, selected, cols.compact)
        g.color = Palette.ROW_LINE
        g.fillRect(0, height - 1, width, 1)
    }

    companion object {
        const val MIN_HEIGHT = 52
        /** The space between a value and the center column in the tab with the Advanced numbers. */
        const val VALUE_GAP = 12
        private const val PAD_Y = 5
        private const val SIDE_PAD_X = 12
        private const val MID_PAD_X = 10
        private const val BAR_TOP = 6
        private const val REASON_TOP = 3
        private const val SHARED_OVERLAP = 2
        private val INFO_ICON = UiKit.icon(Material2OutlinedAL.INFO, 14, Palette.FG_3)
        private val HELP_ICON = UiKit.icon(Material2OutlinedAL.HELP_OUTLINE, 14, Palette.FG_3)
        private val SPARK_ICON = SparkIcon(Palette.LIME, 12)

        /** The sentence under a row that does not count all points, for example "In 40 points with details". */
        fun coverageText(coverage: StatCoverage): String = when (coverage.kind) {
            CoverageKind.DETAILED_POINTS -> tr("stats.coverage.detailedPoints", "count" to coverage.count)
            CoverageKind.ERRORS_WITH_KIND -> tr("stats.coverage.errorKinds", "count" to coverage.count)
            CoverageKind.ERRORS_NOT_CLEAR -> tr("stats.coverage.errorsNotClear", "count" to coverage.count)
            CoverageKind.FEW_POINTS -> tr("stats.coverage.fewPoints", "count" to coverage.count)
            CoverageKind.FEW_VALUES -> tr("stats.coverage.fewValues", "count" to coverage.count)
        }

        /**
         * The player that leads the row: 1, 2, or 0 for equal values and for rows without a bar. With [lowerIsBetter],
         * the smaller value leads.
         */
        fun leader(bar: PerPlayer<Double>?, lowerIsBetter: Boolean = false): Int = when {
            bar == null || bar.p1 == bar.p2 -> 0
            (bar.p1 > bar.p2) != lowerIsBetter -> 1
            else -> 2
        }
    }
}

/**
 * The scrolled part of the left side: the momentum chart and the statistics rows in groups.
 * The components stay the same for all projects. [show] and the other calls change their content in place,
 * so a control keeps the focus and the mouse while the values change.
 */
internal class StatsTable(
    onScope: (Int) -> Unit,
    onMomentumInVideo: (Boolean) -> Unit,
    onInVideo: (MatchStat, Boolean, InVideoCheck) -> Unit,
    onShortLimit: (Int) -> Unit,
    onLongLimit: (Int) -> Unit,
    onOpenPoint: (String) -> Unit,
    onMapFilter: (MapFilter) -> Unit = {},
    onMapInVideo: (CardMap, Boolean, InVideoCheck) -> Unit = { _, _, _ -> },
) : JPanel(null), Scrollable {
    val scope = ScopeControl(onScope)
    /** The row of the Match / Set control. It is in the fixed [StatsTableTop], not in the scrolled rows. */
    val scopeRow = ScopeRow(scope)
    val chart = MomentumChart(onOpenPoint)
    val momentumCheck = InVideoCheck("stats-in-video-momentum").apply {
        toolTipText = tr("stats.momentum.inVideo.tooltip")
        addActionListener { onMomentumInVideo(isSelected) }
    }
    val shortLimit = LimitStepper(
        "stats-short-point-limit", StatsSettingsV1.MIN_POINT_LIMIT_SECONDS, StatsSettingsV1.MAX_POINT_LIMIT_SECONDS - 1,
        StatsSettingsV1.DEFAULT_SHORT_POINT_MAX_SECONDS, onShortLimit,
    )
    val longLimit = LimitStepper(
        "stats-long-point-limit", StatsSettingsV1.MIN_POINT_LIMIT_SECONDS + 1, StatsSettingsV1.MAX_POINT_LIMIT_SECONDS,
        StatsSettingsV1.DEFAULT_LONG_POINT_MIN_SECONDS, onLongLimit,
    )
    val rows: Map<MatchStat, StatRowView> = MatchStat.entries.associateWith { StatRowView(it, onInVideo, onOpenPoint) }
    /** The sport of the shown match, for the group titles, for example "Serve & receive" in table tennis. */
    var sport: Sport = Sport.TENNIS
        set(value) {
            if (field == value) return
            field = value
            groups.values.forEach { it.revalidate(); it.repaint() }
        }

    val groups: Map<StatGroup, GroupHeaderRow> = StatGroup.entries.associateWith { GroupHeaderRow(it) { sport } }

    /** The group titles of the tab with the Advanced numbers: the same components as the groups of the classic tab. */
    val sections: Map<StatSection, GroupHeaderRow> = StatSection.entries.associateWith { groups.getValue(it.classic) }
    private val limitsRow = LimitsRow(LimitsBox(shortLimit, longLimit)).apply { name = "stats-point-limits" }

    /** The maps of the tab with the Advanced numbers, at the end of their group. */
    val maps: Map<StatSection, List<CourtMapPanel>> = mapOf(
        StatSection.SERVE to listOf(
            CourtMapPanel(MapKind.SERVE, onMapFilter, onMapInVideo),
            CourtMapPanel(MapKind.SERVE_PLACE, onMapFilter, onMapInVideo),
        ),
        StatSection.SHOTS to listOf(CourtMapPanel(MapKind.BOUNCES, onMapFilter, onMapInVideo)),
        StatSection.POINT_LENGTH to listOf(CourtMapPanel(MapKind.POSITIONS, onMapFilter, onMapInVideo)),
    ).onEach { (_, list) -> list.forEach { it.isVisible = false } }
    private val momentumRow = MomentumRow(chart, momentumCheck)

    /** The match summary in words (B-74). Only the tab with the Advanced numbers has it. */
    val summary = SummaryRow()

    /** True for the tab with the Advanced numbers: other groups, and one column of rows in the center. */
    var advanced = false
        private set

    /** The largest width of a row, or null for the full width. */
    val maxRowWidth: Int? get() = if (advanced) ADVANCED_ROW_WIDTH else null

    private val hoverListener = AWTEventListener { event -> if (event is MouseEvent) updateHover(event) }

    init {
        name = "stats-table"
        isOpaque = true
        background = Palette.BG
        addRows()
    }

    /** Adds the children in the order of the classic tab, or of the tab with the Advanced numbers. */
    private fun addRows() {
        if (advanced) add(summary)
        add(momentumRow)
        if (advanced) {
            for (section in StatSection.entries) {
                add(sections.getValue(section))
                if (section == StatSection.POINT_LENGTH) add(limitsRow)
                StatSection.ORDER.filter { StatSection.of(it) == section }.forEach { add(rows.getValue(it)) }
                maps[section]?.forEach { add(it) }
            }
            return
        }
        for (group in StatGroup.entries) {
            val groupRows = MatchStat.entries.filter { it.group == group }
            if (groupRows.isEmpty()) continue
            add(groups.getValue(group))
            if (group == StatGroup.POINT_LENGTH) add(limitsRow)
            groupRows.forEach { add(rows.getValue(it)) }
        }
    }

    /**
     * Shows the tab with the Advanced numbers ([on]) or the classic tab. The row components stay the same, so a
     * control keeps its state.
     */
    fun useAdvancedLayout(on: Boolean) {
        if (advanced == on) return
        advanced = on
        rows.values.forEach { it.mirrored = on }
        removeAll()
        addRows()
        revalidate()
        repaint()
    }

    /**
     * Shows the maps with the bounces and the positions of [maps] and the serve [directions], or hides them without
     * [maps] (no facts of the detection). [filter] is the one filter of the bounces and of the positions.
     */
    fun showMaps(
        names: PerPlayer<String>,
        colors: PlayerColors,
        maps: DetectedMaps?,
        directions: PerPlayer<ServeDirections>?,
        filter: MapFilter,
        inVideo: (CardMap) -> Boolean = { false },
        scopeText: String = "",
    ) {
        for (map in this.maps.values.flatten()) {
            map.isVisible = advanced && maps != null
            map.scopeText = scopeText
            if (map.isVisible) map.show(names, colors, maps, directions, filter)
            map.check.isSelected = map.kind.card?.let(inVideo) ?: false
        }
        revalidate()
    }

    /** The groups of the tab with the Advanced numbers that have a shown row, in display order. */
    fun shownSections(): List<StatSection> = if (!advanced) emptyList() else StatSection.entries.filter { sections.getValue(it).isVisible }

    /** The top of the title of [section] in the table, or null when the title is not shown. */
    fun sectionTop(section: StatSection): Int? = sections.getValue(section).takeIf { it.isVisible && it.parent === this }?.y

    /** Shows the Match / Set control for two sets or more. With [games], the control shows table tennis games. */
    fun showScopes(setScores: List<String>, scope: Int, games: Boolean = false) {
        scopeRow.isVisible = setScores.size > 1
        if (scopeRow.isVisible) this.scope.show(setScores, scope, games)
        scopeRow.parent?.revalidate()
        revalidate()
    }

    /**
     * Shows only the rows of [shown], for example no rows of advanced mode in basic mode (B-68). A group without a
     * shown row has no title.
     */
    fun showStats(shown: Collection<MatchStat>) {
        for ((stat, view) in rows) view.isVisible = stat in shown
        if (advanced) {
            for ((section, header) in sections) header.isVisible = shown.any { StatSection.of(it) == section }
        } else {
            for ((group, header) in groups) header.isVisible = shown.any { it.group == group }
        }
        // A project with no short and long point rows, for example table tennis, has no limits either.
        limitsRow.isVisible = MatchStat.SHORT_POINTS_WON in shown || MatchStat.LONG_POINTS_WON in shown
        revalidate()
    }

    /** Shows the count of rows in the video in each group title. Only the shown rows count. */
    fun showGroupCounts(inVideo: (MatchStat) -> Boolean) {
        if (advanced) {
            for ((section, header) in sections) {
                val sectionStats = MatchStat.entries.filter { StatSection.of(it) == section && rows.getValue(it).isVisible }
                header.showCount(sectionStats.count(inVideo), sectionStats.size)
            }
            return
        }
        for ((group, header) in groups) {
            val groupStats = MatchStat.entries.filter { it.group == group && !it.detection && rows.getValue(it).isVisible }
            header.showCount(groupStats.count(inVideo), groupStats.size)
        }
    }

    private val shown get() = components.filter { it.isVisible }

    override fun getPreferredSize(): Dimension {
        val viewportWidth = (parent as? JViewport)?.width?.takeIf { it > 0 } ?: width.takeIf { it > 0 } ?: MIN_WIDTH
        val width = max(viewportWidth, MIN_WIDTH)
        val inner = rowArea(width, maxRowWidth).second
        return Dimension(width, shown.sumOf { it.heightAt(inner) } + PAD_BOTTOM)
    }

    override fun doLayout() {
        val (x, inner) = rowArea(width, maxRowWidth)
        var y = 0
        for (child in shown) {
            val h = child.heightAt(inner)
            child.setBounds(x, y, inner, h)
            y += h
        }
    }

    override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
    override fun getScrollableUnitIncrement(visibleRect: Rectangle, orientation: Int, direction: Int) = 16
    override fun getScrollableBlockIncrement(visibleRect: Rectangle, orientation: Int, direction: Int) =
        max(16, visibleRect.height - 16)
    override fun getScrollableTracksViewportWidth() = ((parent as? JViewport)?.width ?: 0) >= MIN_WIDTH
    override fun getScrollableTracksViewportHeight() = false

    override fun addNotify() {
        super.addNotify()
        Toolkit.getDefaultToolkit().addAWTEventListener(
            hoverListener,
            AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK,
        )
    }

    override fun removeNotify() {
        Toolkit.getDefaultToolkit().removeAWTEventListener(hoverListener)
        setHovered(null)
        super.removeNotify()
    }

    /** Marks the row under the mouse. The rows get no mouse events when the mouse is on a child, so the table watches all events. */
    private fun updateHover(event: MouseEvent) {
        if (!isShowing) return
        val point = if (event.id == MouseEvent.MOUSE_EXITED) {
            // The mouse can leave a child to a place outside the table, so the exit point is not sufficient.
            getMousePosition(true)
        } else {
            val source = event.component ?: return
            if (!source.isShowing) return
            try {
                SwingUtilities.convertPoint(source, event.point, this)
            } catch (_: Exception) {
                return
            }
        }
        val row = if (point != null && visibleRect.contains(point)) rows.values.firstOrNull { it.isVisible && it.bounds.contains(point) } else null
        setHovered(row)
    }

    private var hoveredRow: StatRowView? = null

    private fun setHovered(row: StatRowView?) {
        if (hoveredRow === row) return
        hoveredRow?.hovered = false
        hoveredRow = row
        row?.hovered = true
    }

    companion object {
        /** The space at the left of the table and its header. */
        const val PAD_LEFT = 16
        private const val PAD_BOTTOM = 24
        const val MIN_WIDTH = StatsColumns.MIN_WIDTH + PAD_LEFT

        /**
         * The largest width of a row in the tab with the Advanced numbers: the 684 px of the mockup, with its 34 px
         * "In video" lane ([StatsColumns.COMPACT_LANE]).
         */
        const val ADVANCED_ROW_WIDTH = 684
    }
}
