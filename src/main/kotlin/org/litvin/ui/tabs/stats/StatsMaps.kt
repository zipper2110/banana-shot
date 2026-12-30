package org.litvin.ui.tabs.stats

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.Ratio
import org.litvin.stats.CardMap
import org.litvin.stats.Court
import org.litvin.stats.DetectedMaps
import org.litvin.stats.DetectedRules
import org.litvin.stats.DetectedStats
import org.litvin.stats.MapFilter
import org.litvin.stats.ServeDirections
import org.litvin.stats.ServePlaces
import org.litvin.stats.ZoneServes
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.UiKit
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Rectangle
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JPanel
import kotlin.math.min
import kotlin.math.roundToInt

/** The three maps of the tab with the Advanced numbers (the build spec of S7, part 4). */
internal enum class MapKind(val componentName: String, val card: CardMap?) {
    SERVE("stats-map-serve", CardMap.SERVE),

    /** Each serve as a dot in the service boxes (the user: "can we also have serve map?"). */
    SERVE_PLACE("stats-map-serve-place", CardMap.SERVE_PLACE),
    BOUNCES("stats-map-bounces", CardMap.BOUNCES),
    POSITIONS("stats-map-positions", CardMap.POSITIONS),
}

/**
 * A map of the tab with the Advanced numbers: a panel with a title, a line with the filter or a note, the courts of the
 * two players side by side, a caption under each court, and a legend. With too few values of a player, the court of
 * that player shows a box that says so. A court draws its dots from 1 value on, with the count in its caption (the user). The filter of
 * the bounces and of the positions is one setting: the tab shows the same value in the two panels.
 */
internal class CourtMapPanel(
    val kind: MapKind,
    onFilter: (MapFilter) -> Unit,
    onInVideo: (CardMap, Boolean, InVideoCheck) -> Unit = { _, _, _ -> },
) : JPanel(null), HeightForWidth {
    private var names = PerPlayer("", "")
    private var colors: PlayerColors = PerPlayer(Palette.FG, Palette.FG_2)
    private var maps: DetectedMaps? = null
    private var directions: PerPlayer<ServeDirections>? = null

    /** The scope of the numbers before the filter, for example "Match" or "Set 1 6-4" (S7). */
    var scopeText: String = ""
        set(value) {
            if (field == value) return
            field = value
            revalidate()
            repaint()
        }

    private fun scopeWidth(): Int = if (scopeText.isEmpty()) 0 else UiKit.textWidth(scopeText, SCOPE_FONT).toInt() + SCOPE_GAP

    /** The filter of the points. The serve direction has none. */
    val filterChoice: SegmentedChoice<MapFilter>? = if (kind == MapKind.SERVE || kind == MapKind.SERVE_PLACE) null else SegmentedChoice(
        "${kind.componentName}-filter",
        listOf(
            SegmentedChoice.Option(MapFilter.ALL, tr("stats.map.filter.all")),
            SegmentedChoice.Option(MapFilter.ON_SERVE, tr("stats.map.filter.serve")),
            SegmentedChoice.Option(MapFilter.ON_RETURN, tr("stats.map.filter.return")),
        ),
        focusable = false,
    ).apply {
        selected = MapFilter.ALL
        onChange(onFilter)
    }

    /** The "In video" checkbox at the right of the title: the map gets a card page of its own. */
    val check = InVideoCheck("${kind.componentName}-in-video").apply {
        toolTipText = tr("stats.inVideo.tooltip")
        addActionListener { kind.card?.let { card -> onInVideo(card, isSelected, this) } }
        isVisible = kind.card != null
    }

    init {
        name = kind.componentName
        isOpaque = false
        filterChoice?.let { add(it) }
        add(check)
        toolTipText = if (kind == MapKind.SERVE_PLACE) tr("stats.map.servePlace.tooltip") else tr("stats.map.detection.tooltip")
    }

    /** Shows the maps of [maps] (bounces, positions) or the serve [directions], for the players [names]. */
    fun show(names: PerPlayer<String>, colors: PlayerColors, maps: DetectedMaps?, directions: PerPlayer<ServeDirections>?, filter: MapFilter) {
        this.names = names
        this.colors = colors
        this.maps = maps
        this.directions = directions
        filterChoice?.selected = filter
        revalidate()
        repaint()
    }

    private val title: String
        get() = when (kind) {
            MapKind.SERVE -> tr("stats.map.serve.title")
            MapKind.SERVE_PLACE -> tr("stats.map.servePlace.title")
            MapKind.BOUNCES -> tr("stats.map.bounces.title")
            MapKind.POSITIONS -> tr("stats.map.positions.title")
        }

    /** The places of the parts at [width]. */
    private inner class Geometry(width: Int) {
        val panel = Rectangle(0, MARGIN_TOP, width, 0)
        val innerX = PAD_X
        val innerWidth = (width - 2 * PAD_X).coerceAtLeast(0)
        val titleTop = MARGIN_TOP + PAD_TOP
        val lineTop = titleTop + TITLE_HEIGHT + GAP

        /** The note of the filter in full, on its own lines under the control (the manager: it was cut beside it). */
        val noteLines = if (filterChoice != null) wrap(note(), UiKit.font(11.5f), innerWidth) else emptyList()
        val noteTop = lineTop + FILTER_HEIGHT + NOTE_GAP
        val namesTop = lineTop + FILTER_HEIGHT + (if (noteLines.isEmpty()) 0 else NOTE_GAP + noteLines.size * LEGEND_LINE) + GAP_LARGE
        val courtWidth = min(MAX_COURT_WIDTH, ((innerWidth - COLUMN_GAP) / 2).coerceAtLeast(0))
        val courtHeight = when (kind) {
            MapKind.SERVE -> (courtWidth * SERVE_BOX_SHARE * SERVE_BOX_ASPECT).roundToInt() + SERVE_NET_SPACE + SERVE_NAMES_SPACE
            else -> (courtWidth * AREA_LENGTH / AREA_WIDTH).roundToInt()
        }
        val courtsTop = namesTop + NAME_HEIGHT + GAP_SMALL
        val captionTop = courtsTop + courtHeight + GAP_SMALL
        val legendLines = legend(innerWidth).size
        val captionLines = captionLines(courtWidth)
        val legendTop = captionTop + captionLines * CAPTION_HEIGHT + GAP
        val bottom = legendTop + legendLines * LEGEND_LINE + PAD_BOTTOM

        fun columnX(player: Int): Int {
            val both = 2 * courtWidth + COLUMN_GAP
            val left = innerX + (innerWidth - both) / 2
            return if (player == 1) left else left + courtWidth + COLUMN_GAP
        }

        init {
            panel.height = bottom - MARGIN_TOP
        }
    }

    override fun heightForWidth(width: Int): Int = Geometry(width).bottom + MARGIN_BOTTOM

    override fun doLayout() {
        val g = Geometry(width)
        val checkSize = check.preferredSize
        check.setBounds(g.innerX + g.innerWidth - checkSize.width + CHECK_OUTSET, g.titleTop + (TITLE_HEIGHT - checkSize.height) / 2,
            checkSize.width, checkSize.height)
        val choice = filterChoice ?: return
        val size = choice.preferredSize
        choice.setBounds(g.innerX + scopeWidth(), g.lineTop + (FILTER_HEIGHT - size.height) / 2, size.width, size.height)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val geo = Geometry(width)
            val p = geo.panel
            g2.color = Palette.PANEL
            g2.fill(RoundRectangle2D.Double(p.x + 0.5, p.y + 0.5, p.width - 1.0, p.height - 1.0, RADIUS, RADIUS))
            g2.color = Palette.LINE
            g2.draw(RoundRectangle2D.Double(p.x + 0.5, p.y + 0.5, p.width - 1.0, p.height - 1.0, RADIUS, RADIUS))
            paintTitle(g2, geo)
            paintLine(g2, geo)
            for (player in 1..2) paintColumn(g2, geo, player)
            paintLegend(g2, geo)
        } finally {
            g2.dispose()
        }
    }

    private fun paintTitle(g2: Graphics2D, geo: Geometry) {
        val font = UiKit.font(13f, UiKit.Weight.BOLD)
        g2.font = font
        g2.color = Palette.SAGE
        val text = title.uppercase(java.util.Locale.ROOT)
        val fm = g2.fontMetrics
        val base = geo.titleTop + (TITLE_HEIGHT + fm.ascent - fm.descent) / 2
        g2.drawString(text, geo.innerX, base)
        // The DETECTION chip after the title
        val chipFont = UiKit.font(9.5f, UiKit.Weight.BOLD)
        val chipText = tr("stats.map.detection")
        val chipX = geo.innerX + fm.stringWidth(text) + 8
        val chipWidth = 6 + SPARK + 3 + g2.getFontMetrics(chipFont).stringWidth(chipText) + 6
        val chipHeight = 16
        val chipY = geo.titleTop + (TITLE_HEIGHT - chipHeight) / 2
        g2.color = Palette.LIME_GLOW
        g2.draw(RoundRectangle2D.Double(chipX + 0.5, chipY + 0.5, chipWidth - 1.0, chipHeight - 1.0, chipHeight.toDouble(), chipHeight.toDouble()))
        SparkIcon(Palette.LIME, SPARK).paintIcon(this, g2, chipX + 6, chipY + (chipHeight - SPARK) / 2)
        g2.font = chipFont
        g2.color = Palette.LIME
        val cfm = g2.fontMetrics
        g2.drawString(chipText, chipX + 6 + SPARK + 3, chipY + (chipHeight + cfm.ascent - cfm.descent) / 2)
    }

    /** The note: what the present choice shows (the user did not see the difference of the choices). */
    private fun note(): String {
        val places = kind == MapKind.POSITIONS
        return when (filterChoice?.selected) {
            null -> if (kind == MapKind.SERVE_PLACE) tr("stats.map.servePlace.note") else tr("stats.map.serve.note")
            MapFilter.ON_SERVE -> if (places) tr("stats.map.note.places.serve") else tr("stats.map.note.shots.serve")
            MapFilter.ON_RETURN -> if (places) tr("stats.map.note.places.return") else tr("stats.map.note.shots.return")
            else -> if (places) tr("stats.map.note.places.all") else tr("stats.map.note.shots.all")
        }
    }

    /** The note of the serve maps on the line, or the note of the filter on its own lines under the control. */
    private fun paintLine(g2: Graphics2D, geo: Geometry) {
        if (scopeText.isNotEmpty()) {
            UiKit.drawText(g2, scopeText, SCOPE_FONT, Palette.FG_2, geo.innerX.toFloat(), geo.lineTop.toFloat(), FILTER_HEIGHT.toFloat())
        }
        g2.font = UiKit.font(11.5f)
        g2.color = Palette.FG_3
        val fm = g2.fontMetrics
        if (filterChoice == null) {
            val x = geo.innerX + scopeWidth()
            g2.drawString(UiKit.ellipsize(note(), g2.font, (geo.innerX + geo.innerWidth - x).toFloat()), x, geo.lineTop + (FILTER_HEIGHT + fm.ascent - fm.descent) / 2)
            return
        }
        geo.noteLines.forEachIndexed { i, line ->
            g2.drawString(line, geo.innerX, geo.noteTop + i * LEGEND_LINE + (LEGEND_LINE + fm.ascent - fm.descent) / 2)
        }
    }

    private fun paintColumn(g2: Graphics2D, geo: Geometry, player: Int) {
        val x = geo.columnX(player)
        val w = geo.courtWidth
        if (w <= 0) return
        val color = colors[player]
        // The name with a dot before it
        g2.font = UiKit.font(13f, UiKit.Weight.BOLD)
        val fm = g2.fontMetrics
        val name = UiKit.ellipsize(names[player], g2.font, (w - DOT - 6).toFloat())
        val nameWidth = DOT + 6 + fm.stringWidth(name)
        val nameX = x + (w - nameWidth) / 2
        val base = geo.namesTop + (NAME_HEIGHT + fm.ascent - fm.descent) / 2
        g2.color = color
        g2.fill(Ellipse2D.Double(nameX.toDouble(), base - fm.ascent / 2.0 - DOT / 2.0 + 1, DOT.toDouble(), DOT.toDouble()))
        g2.color = Palette.FG
        g2.drawString(name, nameX + DOT + 6, base)

        val area = Rectangle(x, geo.courtsTop, w, geo.courtHeight)
        val (count, min) = counts(player)
        val enough = count >= min
        when (kind) {
            MapKind.SERVE -> paintServeBox(g2, area, directions?.get(player), color, enough)
            MapKind.SERVE_PLACE -> paintCourt(g2, area, baselineTop = true, threeMetre = false) { scale, toX, toY ->
                paintZoneLines(g2, scale, toX, toY)
                if (!enough) return@paintCourt
                for (dot in maps?.serves?.get(player)?.dots.orEmpty()) {
                    val cx = toX(dot.x)
                    val cy = toY(Court.HALF - dot.fromNet)
                    val r = BOUNCE_RADIUS * scale
                    val shape = Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r)
                    if (!dot.fault) {
                        g2.color = Palette.withAlpha(color, 230)
                        g2.fill(shape)
                        g2.color = Palette.COURT_DOT_EDGE
                        g2.stroke = BasicStroke((0.04 * scale).toFloat().coerceAtLeast(0.6f))
                        g2.draw(shape)
                    } else {
                        g2.color = Palette.RED
                        g2.stroke = BasicStroke((0.07 * scale).toFloat().coerceAtLeast(1f))
                        g2.draw(shape)
                    }
                }
            }
            MapKind.BOUNCES -> paintCourt(g2, area, baselineTop = true, threeMetre = true) { scale, toX, toY ->
                if (!enough) return@paintCourt
                for (b in maps?.bounces?.get(player)?.bounces.orEmpty()) {
                    val cx = toX(b.x)
                    val cy = toY(b.depth)
                    val r = BOUNCE_RADIUS * scale
                    val dot = Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r)
                    if (b.inCourt) {
                        g2.color = Palette.withAlpha(color, 230)
                        g2.fill(dot)
                        g2.color = Palette.COURT_DOT_EDGE
                        g2.stroke = BasicStroke((0.04 * scale).toFloat().coerceAtLeast(0.6f))
                        g2.draw(dot)
                    } else {
                        g2.color = Palette.RED
                        g2.stroke = BasicStroke((0.07 * scale).toFloat().coerceAtLeast(1f))
                        g2.draw(dot)
                    }
                }
            }
            MapKind.POSITIONS -> paintCourt(g2, area, baselineTop = false, threeMetre = false) { scale, toX, toY ->
                if (!enough) return@paintCourt
                // A light color makes a white cloud that hides the court lines (S7): less of it
                val light = (0.299 * color.red + 0.587 * color.green + 0.114 * color.blue) / 255 > LIGHT_LUMA
                g2.color = Palette.withAlpha(color, if (light) 31 else 51)
                val r = PLACE_RADIUS * scale
                for (place in maps?.places?.get(player)?.places.orEmpty()) {
                    g2.fill(Ellipse2D.Double(toX(place.x) - r, toY(place.fromBaseline) - r, 2 * r, 2 * r))
                }
            }
        }
        if (!enough) paintTooFew(g2, area, tooFewText(count, min))
        if (enough) paintCaption(g2, geo, x, w, player)
    }

    /** The count of the values of [player] for this map, and the count that the map needs. */
    private fun counts(player: Int): Pair<Int, Int> = when (kind) {
        MapKind.SERVE -> (directions?.get(player)?.total ?: 0) to 1
        MapKind.SERVE_PLACE -> (maps?.serves?.get(player)?.total ?: 0) to 1
        MapKind.BOUNCES -> (maps?.bounces?.get(player)?.inCount ?: 0) to 1
        MapKind.POSITIONS -> (maps?.places?.get(player)?.points ?: 0) to 1
    }

    private fun tooFewText(count: Int, min: Int): String = when (kind) {
        MapKind.SERVE -> tr("stats.map.serve.none")
        MapKind.SERVE_PLACE -> tr("stats.map.servePlace.none")
        MapKind.BOUNCES -> tr("stats.map.bounces.none")
        MapKind.POSITIONS -> tr("stats.map.positions.none")
    }

    /** The caption of [player]: the bold first part and the rest, or null without data. */
    private fun captionTexts(player: Int): Pair<String, String>? = when (kind) {
        MapKind.SERVE -> "" to tr("stats.map.serve.caption", "count" to (directions?.get(player)?.total ?: 0))
        MapKind.SERVE_PLACE -> maps?.serves?.get(player)?.let { s ->
            fun share(count: Int) = percent(Ratio(count, s.total))
            tr("stats.map.servePlace.captionIn", "percent" to share(s.inCount)) to
                tr("stats.map.servePlace.caption", "net" to share(s.net), "out" to share(s.out))
        }
        MapKind.BOUNCES -> maps?.bounces?.get(player)?.let { b ->
            tr("stats.map.bounces.captionDeep", "percent" to DisplayFormats.percent(b.deep.percent ?: 0)) to tr(
                "stats.map.bounces.caption",
                "metres" to DisplayFormats.decimal(b.averageDepth ?: 0.0, 1),
                "count" to b.inCount,
                "long" to b.long,
                "wide" to b.wide,
            )
        }
        MapKind.POSITIONS -> maps?.places?.get(player)?.let { p ->
            tr("stats.map.positions.captionBehind", "percent" to percent(p.behind)) to tr(
                "stats.map.positions.caption",
                "percent" to percent(p.atNet),
                "count" to p.points,
            )
        }
    }

    /**
     * The caption of [player] at the width [w]: the first line (the bold part and the parts of the rest that fit), then
     * the other lines. A long caption (Russian, German) goes on more lines at its " · " separators in place of being cut.
     */
    private fun captionLayout(player: Int, w: Int): Pair<Pair<String, String>, List<String>>? {
        val (bold, rest) = captionTexts(player) ?: return null
        val head = if (bold.isEmpty()) "" else bold + SEPARATOR
        val parts = rest.split(SEPARATOR)
        val room = w.toFloat()
        var first = ""
        var index = 0
        while (index < parts.size) {
            val next = if (first.isEmpty()) parts[index] else first + SEPARATOR + parts[index]
            if (index > 0 && UiKit.textWidth(head, CAPTION_BOLD) + UiKit.textWidth(next, CAPTION_FONT) > room) break
            first = next
            index++
        }
        val more = mutableListOf<String>()
        while (index < parts.size) {
            var line = parts[index++]
            while (index < parts.size && UiKit.textWidth(line + SEPARATOR + parts[index], CAPTION_FONT) <= room) line += SEPARATOR + parts[index++]
            more += line
        }
        if (kind == MapKind.SERVE_PLACE) {
            // Do not hide the faults of a kind that is not known: they are many (the manager)
            maps?.serves?.get(player)?.let { s ->
                more += tr("stats.map.servePlace.captionUnknown", "percent" to percent(Ratio(s.unknown, s.total)))
                more += tr("stats.map.servePlace.captionCount", "count" to s.total, "noPlace" to s.noPlace)
            }
        }
        return (head to first) to more
    }

    /** The lines of the captions: the most of the two players. */
    private fun captionLines(w: Int): Int = (1..2).maxOf { player -> captionLayout(player, w)?.let { 1 + it.second.size } ?: 1 }

    /** The caption under the court of [player]: the first part bold. */
    private fun paintCaption(g2: Graphics2D, geo: Geometry, x: Int, w: Int, player: Int) {
        val (firstLine, more) = captionLayout(player, w) ?: return
        val (head, first) = firstLine
        val boldWidth = g2.getFontMetrics(CAPTION_BOLD).stringWidth(head)
        val restText = UiKit.ellipsize(first, CAPTION_FONT, (w - boldWidth).toFloat().coerceAtLeast(0f))
        val fm = g2.getFontMetrics(CAPTION_FONT)
        val total = boldWidth + fm.stringWidth(restText)
        var left = x + (w - total) / 2
        val base = geo.captionTop + (CAPTION_HEIGHT + fm.ascent - fm.descent) / 2
        g2.font = CAPTION_BOLD
        g2.color = Palette.FG
        g2.drawString(head, left, base)
        left += boldWidth
        g2.font = CAPTION_FONT
        g2.color = Palette.FG_3
        g2.drawString(restText, left, base)
        more.forEachIndexed { i, line ->
            val text = UiKit.ellipsize(line, CAPTION_FONT, w.toFloat())
            g2.drawString(text, x + (w - fm.stringWidth(text)) / 2, base + (i + 1) * CAPTION_HEIGHT)
        }
    }

    private fun percent(ratio: Ratio): String = DisplayFormats.percent(ratio.percent ?: 0)

    /** The lines of the legend at [width]. */
    private fun legend(width: Int): List<String> = when (kind) {
        MapKind.SERVE -> emptyList()
        MapKind.SERVE_PLACE -> wrap(tr("stats.map.servePlace.legend"), UiKit.font(11.5f), width)
        MapKind.BOUNCES -> listOf(tr("stats.map.bounces.legendNet"))
        MapKind.POSITIONS -> wrap(tr("stats.map.positions.legend"), UiKit.font(11.5f), width)
    }

    private fun paintLegend(g2: Graphics2D, geo: Geometry) {
        val font = UiKit.font(11.5f)
        g2.font = font
        val fm = g2.fontMetrics
        val lines = legend(geo.innerWidth)
        if (kind == MapKind.BOUNCES) {
            // The symbols before the text: a dot "In", a ring "Out", a dashed line "3 m from the baseline"
            val parts = listOf(tr("stats.map.bounces.legendIn"), tr("stats.map.bounces.legendOut"), tr("stats.map.bounces.legend3m"), lines.first())
            val symbol = 14
            val gap = 14
            val widths = parts.mapIndexed { i, text -> (if (i < 3) symbol else 0) + fm.stringWidth(text) }
            val total = widths.sum() + gap * (parts.size - 1)
            var left = geo.innerX + ((geo.innerWidth - total) / 2).coerceAtLeast(0)
            val base = geo.legendTop + (LEGEND_LINE + fm.ascent - fm.descent) / 2
            val mid = base - fm.ascent / 2.0 + 2
            parts.forEachIndexed { i, text ->
                when (i) {
                    0 -> {
                        g2.color = Palette.FG_2
                        g2.fill(Ellipse2D.Double(left + 2.0, mid - 4, 8.0, 8.0))
                    }
                    1 -> {
                        g2.color = Palette.RED
                        g2.stroke = BasicStroke(1.5f)
                        g2.draw(Ellipse2D.Double(left + 2.0, mid - 4, 8.0, 8.0))
                    }
                    2 -> {
                        g2.color = Palette.COURT_LINE_2
                        g2.stroke = BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(3f, 2f), 0f)
                        g2.draw(Line2D.Double(left.toDouble(), mid, left + 11.0, mid))
                    }
                }
                g2.color = Palette.FG_2
                g2.drawString(text, left + if (i < 3) symbol else 0, base)
                left += widths[i] + gap
            }
            return
        }
        g2.color = Palette.FG_2
        lines.forEachIndexed { i, line ->
            val base = geo.legendTop + i * LEGEND_LINE + (LEGEND_LINE + fm.ascent - fm.descent) / 2
            g2.drawString(line, geo.innerX + (geo.innerWidth - fm.stringWidth(line)) / 2, base)
        }
    }

    /**
     * A half court in [area]: the court of [Court.HALF] m with [SIDE] m at each side, [BEHIND] m behind the baseline and
     * [PAST_NET] m past the net. [baselineTop]: the baseline at the top (the bounces), else at the bottom (the
     * positions). [dots] paints the values with the scale (px for each m) and the place of an x and of a distance from
     * the baseline.
     */
    private fun paintCourt(
        g2: Graphics2D,
        area: Rectangle,
        baselineTop: Boolean,
        threeMetre: Boolean,
        dots: (Double, (Double) -> Double, (Double) -> Double) -> Unit,
    ) {
        val scale = area.width / AREA_WIDTH
        val toX = { x: Double -> area.x + (x + SIDE) * scale }
        val toY = { fromBaseline: Double ->
            if (baselineTop) area.y + (fromBaseline + BEHIND) * scale else area.y + (Court.HALF + PAST_NET - fromBaseline) * scale
        }
        val clip = g2.clip
        g2.clip(area)
        g2.color = Palette.COURT_HARD_SURROUND
        g2.fill(area)
        g2.color = Palette.COURT_HARD
        g2.fill(box(toX(0.0), toY(0.0), toX(Court.WIDTH), toY(Court.HALF)))
        g2.color = Palette.COURT_MAP_LINE
        g2.stroke = BasicStroke((LINE * scale).toFloat().coerceAtLeast(1f))
        fun line(x1: Double, b1: Double, x2: Double, b2: Double) = g2.draw(Line2D.Double(toX(x1), toY(b1), toX(x2), toY(b2)))
        line(0.0, 0.0, Court.WIDTH, 0.0)
        line(0.0, 0.0, 0.0, Court.HALF)
        line(Court.WIDTH, 0.0, Court.WIDTH, Court.HALF)
        line(Court.SINGLES_LEFT, 0.0, Court.SINGLES_LEFT, Court.HALF)
        line(Court.SINGLES_RIGHT, 0.0, Court.SINGLES_RIGHT, Court.HALF)
        val service = Court.HALF - Court.SERVICE_FROM_NET
        line(Court.SINGLES_LEFT, service, Court.SINGLES_RIGHT, service)
        line(Court.WIDTH / 2, service, Court.WIDTH / 2, Court.HALF)
        line(Court.WIDTH / 2, 0.0, Court.WIDTH / 2, CENTER_MARK)
        if (threeMetre) {
            g2.color = Palette.COURT_LINE_2
            val dash = (DASH * scale).toFloat().coerceAtLeast(1f)
            val space = (DASH_GAP * scale).toFloat().coerceAtLeast(1f)
            g2.stroke = BasicStroke((LINE * scale).toFloat().coerceAtLeast(1f), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(dash, space), 0f)
            line(0.0, DetectedStats.DEEP_METRES, Court.WIDTH, DetectedStats.DEEP_METRES)
        }
        // The net: a dark band at the net line, a little wider than the court
        g2.color = Palette.COURT_NET_DARK
        val netY = toY(Court.HALF)
        val half = NET_BAND * scale / 2
        g2.fill(Rectangle2D.Double(toX(-NET_OUT), netY - half, (Court.WIDTH + 2 * NET_OUT) * scale, 2 * half))
        dots(scale, toX, toY)
        g2.clip = clip
    }

    /**
     * The service box of the receiver, seen from the server: the net line above it, the zones Wide, Body and T from
     * left to right, each with its share of the serves and, from [DetectedRules.MIN_POINTS_FOR_WIN] serves, the points
     * won. The zone names are under the box.
     */
    private fun paintServeBox(g2: Graphics2D, area: Rectangle, directions: ServeDirections?, color: Color, enough: Boolean) {
        val w = (area.width * SERVE_BOX_SHARE).roundToInt()
        val h = (w * SERVE_BOX_ASPECT).roundToInt()
        val x = area.x + (area.width - w) / 2
        val y = area.y + SERVE_NET_SPACE
        // The net line with its word
        g2.color = Palette.LINE_6
        g2.stroke = BasicStroke(5f)
        g2.draw(Line2D.Double(x.toDouble(), y - 8.0, (x + w).toDouble(), y - 8.0))
        g2.font = UiKit.font(11f)
        g2.color = Palette.FG_3
        val netWord = tr("stats.map.serve.net")
        g2.drawString(netWord, x + (w - g2.fontMetrics.stringWidth(netWord)) / 2, y - 14)
        val zones = listOf(
            tr("stats.map.serve.zoneWide") to directions?.wide,
            tr("stats.map.serve.zoneBody") to directions?.body,
            tr("stats.map.serve.zoneT") to directions?.t,
        )
        val total = directions?.total ?: 0
        val zoneWidth = w / 3.0
        zones.forEachIndexed { i, (zoneName, zone) ->
            val zx = x + i * zoneWidth
            val share = if (total == 0 || zone == null) 0.0 else zone.serves.toDouble() / total
            if (enough) {
                g2.color = Palette.withAlpha(color, (255 * min(ZONE_ALPHA_MAX, ZONE_ALPHA_BASE + share * ZONE_ALPHA_STEP)).roundToInt())
                g2.fill(Rectangle2D.Double(zx, y.toDouble(), zoneWidth, h.toDouble()))
                paintZoneTexts(g2, zx, y.toDouble(), zoneWidth, h.toDouble(), share, zone)
            }
            g2.font = UiKit.font(14f)
            g2.color = Palette.FG_2
            val fm = g2.fontMetrics
            g2.drawString(zoneName, (zx + (zoneWidth - fm.stringWidth(zoneName)) / 2).toFloat(), (y + h + 6 + fm.ascent).toFloat())
        }
        g2.color = Palette.SERVE_BOX_LINE
        g2.stroke = BasicStroke(2f)
        g2.draw(Rectangle2D.Double(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble()))
        for (i in 1..2) g2.draw(Line2D.Double(x + i * zoneWidth, y.toDouble(), x + i * zoneWidth, (y + h).toDouble()))
        // The center service line next to the T
        g2.color = Palette.COURT_MAP_LINE
        g2.stroke = BasicStroke(4f)
        g2.draw(Line2D.Double((x + w).toDouble(), y.toDouble(), (x + w).toDouble(), (y + h).toDouble()))
    }

    private fun paintZoneTexts(g2: Graphics2D, x: Double, y: Double, w: Double, h: Double, share: Double, zone: ZoneServes?) {
        val big = DisplayFormats.percent((share * 100).roundToInt())
        val won = zone?.takeIf { it.serves > 0 }?.let {
            tr("stats.map.serve.wonOf", "percent" to DisplayFormats.percent(Ratio(it.won, it.serves).percent ?: 0), "count" to it.serves)
        }
        val bigFont = UiKit.font(24f, UiKit.Weight.BOLD)
        val smallFont = UiKit.font(14f)
        // A long text (German "gewonnen 100 % · 1") goes on 2 lines in place of being cut
        val lines = won?.let { wrap(it, smallFont, (w - 4).toInt()) }.orEmpty()
        val bigHeight = g2.getFontMetrics(bigFont).ascent
        val line = g2.getFontMetrics(smallFont).ascent + 4
        val top = y + (h - bigHeight - lines.size * line) / 2
        outlined(g2, big, bigFont, x, w, top + bigHeight)
        lines.forEachIndexed { i, text -> outlined(g2, text, smallFont, x, w, top + bigHeight + (i + 1) * line) }
    }

    /** White [text] centered in [x]..[x]+[w] at the baseline [base], with a dark outline for any zone color. */
    private fun outlined(g2: Graphics2D, text: String, font: Font, x: Double, w: Double, base: Double) {
        g2.font = font
        val shown = UiKit.ellipsize(text, font, w.toFloat() - 4)
        val left = (x + (w - g2.fontMetrics.stringWidth(shown)) / 2).toFloat()
        g2.color = Palette.COURT_DOT_EDGE
        for ((dx, dy) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) g2.drawString(shown, left + dx, base.toFloat() + dy)
        g2.color = Palette.COURT_TEXT
        g2.drawString(shown, left, base.toFloat())
    }

    /** The "Too few" box over a court: 40 % from the top, 6 % from the sides. */
    private fun paintTooFew(g2: Graphics2D, area: Rectangle, text: String) {
        val side = (area.width * 0.06).roundToInt()
        val w = area.width - 2 * side
        val font = UiKit.font(11.5f)
        val lines = wrap(text, font, w - ICON - 24)
        val lineHeight = g2.getFontMetrics(font).height
        val h = 16 + lines.size * lineHeight
        val x = area.x + side
        val y = area.y + (area.height * 0.4).roundToInt() - h / 2
        val shape = RoundRectangle2D.Double(x + 0.5, y + 0.5, w - 1.0, h - 1.0, 6.0, 6.0)
        g2.color = Palette.withAlpha(Palette.BG, 235)
        g2.fill(shape)
        g2.color = Palette.YELLOW_LINE
        g2.stroke = BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(4f, 3f), 0f)
        g2.draw(shape)
        UiKit.icon(Material2OutlinedAL.INFO, ICON, Palette.YELLOW).paintIcon(this, g2, x + 8, y + (h - ICON) / 2)
        g2.font = font
        g2.color = Palette.FG_2
        val fm = g2.fontMetrics
        lines.forEachIndexed { i, line -> g2.drawString(line, x + 8 + ICON + 8, y + 8 + i * lineHeight + fm.ascent) }
    }

    /** The dashed lines of the zones wide, body and T in both service boxes (the zone rule of stats_facts.py). */
    private fun paintZoneLines(g2: Graphics2D, scale: Double, toX: (Double) -> Double, toY: (Double) -> Double) {
        g2.color = Palette.COURT_LINE_2
        val dash = (DASH * scale).toFloat().coerceAtLeast(1f)
        val space = (DASH_GAP * scale).toFloat().coerceAtLeast(1f)
        g2.stroke = BasicStroke((LINE * scale).toFloat().coerceAtLeast(1f), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(dash, space), 0f)
        val net = Court.HALF
        val service = Court.HALF - Court.SERVICE_FROM_NET
        for (offset in listOf(-ServePlaces.BODY_LIMIT, -ServePlaces.T_LIMIT, ServePlaces.T_LIMIT, ServePlaces.BODY_LIMIT)) {
            val x = toX(ServePlaces.CENTER + offset)
            g2.draw(Line2D.Double(x, toY(service), x, toY(net)))
        }
    }

    private fun box(x1: Double, y1: Double, x2: Double, y2: Double) =
        Rectangle2D.Double(min(x1, x2), min(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))

    companion object {
        private const val MARGIN_TOP = 10
        /** The checkbox has an empty border: this moves its box to the right edge of the text. */
        private const val CHECK_OUTSET = 4
        private const val MARGIN_BOTTOM = 6
        private const val PAD_X = 16
        private const val PAD_TOP = 12
        private const val PAD_BOTTOM = 14
        private const val TITLE_HEIGHT = 20
        private const val FILTER_HEIGHT = 28
        private const val NAME_HEIGHT = 20
        private const val CAPTION_HEIGHT = 16
        private const val LEGEND_LINE = 17
        private const val NOTE_GAP = 4
        private const val SEPARATOR = " · "
        private val CAPTION_FONT = UiKit.font(11f)
        private val CAPTION_BOLD = UiKit.font(11f, UiKit.Weight.BOLD)
        private const val LIGHT_LUMA = 0.7
        private const val SCOPE_GAP = 12
        private val SCOPE_FONT = UiKit.font(12f, UiKit.Weight.BOLD)
        private const val GAP = 8
        private const val GAP_SMALL = 6
        private const val GAP_LARGE = 12
        private const val COLUMN_GAP = 14
        private const val MAX_COURT_WIDTH = 430
        private const val RADIUS = 8.0
        private const val DOT = 9
        private const val SPARK = 11
        private const val ICON = 15

        /** The area around the court in m (the build spec): at each side, behind the baseline, and past the net. */
        private const val SIDE = 2.6
        private const val BEHIND = 3.6
        private const val PAST_NET = 1.4
        private const val AREA_WIDTH = Court.WIDTH + 2 * SIDE
        private const val AREA_LENGTH = Court.HALF + BEHIND + PAST_NET
        private const val LINE = 0.07
        private const val NET_BAND = 0.22
        private const val NET_OUT = 0.9
        private const val CENTER_MARK = 0.3
        private const val DASH = 0.35
        private const val DASH_GAP = 0.25
        private const val BOUNCE_RADIUS = 0.15
        private const val PLACE_RADIUS = 0.45

        /** The service box: its width of the column (400 of 430 in the spec), its height for its width. */
        private const val SERVE_BOX_SHARE = 0.93
        private const val SERVE_BOX_ASPECT = 0.6
        private const val SERVE_NET_SPACE = 30
        private const val SERVE_NAMES_SPACE = 28
        private const val ZONE_ALPHA_BASE = 0.1
        private const val ZONE_ALPHA_STEP = 1.6
        private const val ZONE_ALPHA_MAX = 0.85

        /** [text] cut into lines at the spaces, so that each line fits in [width]. */
        fun wrap(text: String, font: Font, width: Int): List<String> {
            val lines = mutableListOf<String>()
            var line = ""
            for (word in text.split(' ')) {
                val next = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && UiKit.textWidth(next, font) > width) {
                    lines += line
                    line = word
                } else {
                    line = next
                }
            }
            if (line.isNotEmpty()) lines += line
            return lines
        }
    }
}
