package org.litvin.stats

import org.litvin.export.scoreboard.Corners
import org.litvin.export.scoreboard.SceneItem
import org.litvin.export.scoreboard.ScenePoint
import org.litvin.export.scoreboard.TextAnchor
import org.litvin.i18n.tr
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.Ratio
import org.litvin.i18n.DisplayFormats
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A map of the Stats tab that the video card can show on a page of its own. [key] is its key in [StatsSettingsV1.videoMaps]. */
enum class CardMap(val key: String) {
    SERVE("serve_direction"),
    SERVE_PLACE("serve_placement"),
    BOUNCES("bounces"),
    POSITIONS("positions"),
    ;

    val title: String
        get() = when (this) {
            SERVE -> tr("stats.map.serve.title")
            SERVE_PLACE -> tr("stats.map.servePlace.title")
            BOUNCES -> tr("stats.map.bounces.title")
            POSITIONS -> tr("stats.map.positions.title")
        }
}

/** The data of one map page of the card: [maps] for the bounces and the positions, [directions] for the serve. */
data class CardMapPage(val map: CardMap, val maps: DetectedMaps, val directions: PerPlayer<ServeDirections>)

/**
 * The map pages of the video card (design/stats-advanced: each map is a card page of its own). The page has the title
 * of the map, the two courts side by side with the name of the player over each court, and a caption under each court.
 * The court drawing is the same as in the Stats tab ([CourtMapPanel][org.litvin.ui.tabs.stats.CourtMapPanel]), in
 * scene units.
 */
internal object StatsCardMaps {
    /** The body height that a map page needs, in scene units. */
    const val BODY_HEIGHT = 600.0

    private const val TITLE_Y = 34.0
    private const val NAMES_Y = 88.0
    private const val COURTS_TOP = 120.0
    private const val CAPTION_SPACE = 72.0
    private const val COLUMN_GAP = 56.0

    // The court area in metres, as in the tab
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
    private const val BOUNCE_RADIUS = 0.17
    private const val PLACE_RADIUS = 0.45
    private const val SERVE_BOX_ASPECT = 0.6
    private const val ZONE_ALPHA_BASE = 0.1
    private const val ZONE_ALPHA_STEP = 1.6
    private const val ZONE_ALPHA_MAX = 0.85

    private const val SURROUND = 0x2E5573
    private const val COURT = 0x3D6B8C
    private const val WHITE = 0xFFFFFF
    private const val NET = 0x10151C
    private const val DOT_EDGE = 0x0B0F14
    private const val SERVE_BOX_LINE = 0xE9E9E9

    fun items(content: StatsCardContent, page: CardMapPage, area: StatsCard.Area): List<SceneItem> {
        val items = mutableListOf<SceneItem>()
        val palette = content.palette
        val colors = content.cardColors
        items += StatsCard.label(area.center, area.top + TITLE_Y, DisplayFormats.upper(page.map.title), 28.0, palette.muted,
            TextAnchor.CENTER, spacing = 2.0, maxWidth = area.width)
        val courtsTop = area.top + COURTS_TOP
        val courtsBottom = area.bottom - CAPTION_SPACE
        val height = courtsBottom - courtsTop
        val columnWidth = min((area.width - COLUMN_GAP) / 2, height * AREA_WIDTH / AREA_LENGTH)
        val left = area.center - columnWidth - COLUMN_GAP / 2
        for (player in 1..2) {
            val x = if (player == 1) left else left + columnWidth + COLUMN_GAP
            val center = x + columnWidth / 2
            val color = colors[player]
            // The dots and the places on the blue court use the normal player color, also on the light card: the darker
            // color of the light card has little contrast on the blue court (the export of the user, 2026-12-31)
            val courtColor = content.colors[player]
            items += StatsCard.label(center, area.top + NAMES_Y, content.names[player], 32.0, color, TextAnchor.CENTER, maxWidth = columnWidth)
            val (count, minimum) = counts(page, player)
            val enough = count >= minimum
            when (page.map) {
                CardMap.SERVE -> items += serveBox(page.directions[player], x, courtsTop, columnWidth, color, palette.muted, enough)
                CardMap.SERVE_PLACE -> items += court(x, courtsTop, columnWidth, height, baselineTop = true, zones = true) { scale, toX, toY ->
                    if (!enough) return@court emptyList()
                    page.maps.serves[player].dots.flatMap { d ->
                        val r = BOUNCE_RADIUS * scale
                        val cx = toX(d.x)
                        val cy = toY(Court.HALF - d.fromNet)
                        if (!d.fault) listOf(circle(cx, cy, r + 2, DOT_EDGE, 0.5), circle(cx, cy, r, courtColor, 0.9))
                        else listOf(ring(cx, cy, r, (0.07 * scale).coerceAtLeast(3.0), palette.error))
                    }
                }
                CardMap.BOUNCES -> items += court(x, courtsTop, columnWidth, height, baselineTop = true) { scale, toX, toY ->
                    if (!enough) return@court emptyList()
                    page.maps.bounces[player].bounces.flatMap { b ->
                        val r = BOUNCE_RADIUS * scale
                        if (b.inCourt) listOf(circle(toX(b.x), toY(b.depth), r + 2, DOT_EDGE, 0.5), circle(toX(b.x), toY(b.depth), r, courtColor, 0.9))
                        else listOf(ring(toX(b.x), toY(b.depth), r, (0.07 * scale).coerceAtLeast(3.0), palette.error))
                    }
                }
                CardMap.POSITIONS -> items += court(x, courtsTop, columnWidth, height, baselineTop = false) { scale, toX, toY ->
                    if (!enough) return@court emptyList()
                    // A light color makes a white cloud that hides the court lines (S7): less of it
                    val luma = (0.299 * (courtColor shr 16 and 0xFF) + 0.587 * (courtColor shr 8 and 0xFF) + 0.114 * (courtColor and 0xFF)) / 255
                    val alpha = if (luma > 0.7) 0.12 else 0.2
                    page.maps.places[player].places.map { circle(toX(it.x), toY(it.fromBaseline), PLACE_RADIUS * scale, courtColor, alpha) }
                }
            }
            // Two caption lines: the main number, then the counts
            val (first, second) = if (enough) caption(page, player) else tooFew(page, count, minimum) to ""
            items += StatsCard.label(center, courtsBottom + CAPTION_SPACE * 0.3, first, 24.0, if (enough) palette.text else palette.muted,
                TextAnchor.CENTER, bold = enough, maxWidth = columnWidth)
            if (second.isNotEmpty()) items += StatsCard.label(center, courtsBottom + CAPTION_SPACE * 0.72, second, 22.0, palette.muted,
                TextAnchor.CENTER, bold = false, maxWidth = columnWidth)
        }
        return items
    }

    private fun counts(page: CardMapPage, player: Int): Pair<Int, Int> = when (page.map) {
        CardMap.SERVE -> page.directions[player].total to 1
        CardMap.SERVE_PLACE -> page.maps.serves[player].total to 1
        CardMap.BOUNCES -> page.maps.bounces[player].inCount to 1
        CardMap.POSITIONS -> page.maps.places[player].points to 1
    }

    private fun tooFew(page: CardMapPage, count: Int, minimum: Int): String = when (page.map) {
        CardMap.SERVE -> tr("stats.map.serve.none")
        CardMap.SERVE_PLACE -> tr("stats.map.servePlace.none")
        CardMap.BOUNCES -> tr("stats.map.bounces.none")
        CardMap.POSITIONS -> tr("stats.map.positions.none")
    }

    private fun caption(page: CardMapPage, player: Int): Pair<String, String> = when (page.map) {
        CardMap.SERVE -> tr("stats.map.serve.caption", "count" to page.directions[player].total) to ""
        CardMap.SERVE_PLACE -> page.maps.serves[player].let { s ->
            // The shares of all found serves: in, net and out, then the faults of a kind that is not known
            fun share(count: Int) = DisplayFormats.percent(Ratio(count, s.total).percent ?: 0)
            listOf(
                tr("stats.map.servePlace.captionIn", "percent" to share(s.inCount)),
                tr("stats.map.servePlace.caption", "net" to share(s.net), "out" to share(s.out)),
            ).joinToString(" · ") to tr("stats.map.servePlace.captionUnknown", "percent" to share(s.unknown))
        }
        CardMap.BOUNCES -> page.maps.bounces[player].let { b ->
            tr("stats.map.bounces.captionDeep", "percent" to DisplayFormats.percent(b.deep.percent ?: 0)) to tr(
                "stats.map.bounces.caption",
                "metres" to DisplayFormats.decimal(b.averageDepth ?: 0.0, 1),
                "count" to b.inCount,
                "long" to b.long,
                "wide" to b.wide,
            )
        }
        CardMap.POSITIONS -> page.maps.places[player].let { p ->
            tr("stats.map.positions.captionBehind", "percent" to DisplayFormats.percent(p.behind.percent ?: 0)) to tr(
                "stats.map.positions.caption",
                "percent" to DisplayFormats.percent(p.atNet.percent ?: 0),
                "count" to p.points,
            )
        }
    }

    /** A half court in [x], [top], [width] x [height]: the baseline at the top ([baselineTop]) or at the bottom. */
    private fun court(
        x: Double,
        top: Double,
        width: Double,
        height: Double,
        baselineTop: Boolean,
        /** The dashed lines of wide, body and T in the service boxes, in place of the line 3 m from the baseline. */
        zones: Boolean = false,
        dots: (Double, (Double) -> Double, (Double) -> Double) -> List<SceneItem>,
    ): List<SceneItem> {
        val scale = min(width / AREA_WIDTH, height / AREA_LENGTH)
        val w = AREA_WIDTH * scale
        val h = AREA_LENGTH * scale
        val left = x + (width - w) / 2
        val toX = { m: Double -> left + (m + SIDE) * scale }
        val toY = { fromBaseline: Double ->
            if (baselineTop) top + (fromBaseline + BEHIND) * scale else top + (Court.HALF + PAST_NET - fromBaseline) * scale
        }
        val items = mutableListOf<SceneItem>()
        items += SceneItem.Box(left, top, w, h, SURROUND, corners = Corners.all(6.0))
        items += rect(toX(0.0), toY(0.0), toX(Court.WIDTH), toY(Court.HALF), COURT, 1.0)
        val line = (LINE * scale).coerceAtLeast(2.0)
        fun line(x1: Double, b1: Double, x2: Double, b2: Double) {
            items += SceneItem.Polyline(listOf(ScenePoint(toX(x1), toY(b1)), ScenePoint(toX(x2), toY(b2))), line, WHITE, opacity = 0.9)
        }
        line(0.0, 0.0, Court.WIDTH, 0.0)
        line(0.0, 0.0, 0.0, Court.HALF)
        line(Court.WIDTH, 0.0, Court.WIDTH, Court.HALF)
        line(Court.SINGLES_LEFT, 0.0, Court.SINGLES_LEFT, Court.HALF)
        line(Court.SINGLES_RIGHT, 0.0, Court.SINGLES_RIGHT, Court.HALF)
        val service = Court.HALF - Court.SERVICE_FROM_NET
        line(Court.SINGLES_LEFT, service, Court.SINGLES_RIGHT, service)
        line(Court.WIDTH / 2, service, Court.WIDTH / 2, Court.HALF)
        line(Court.WIDTH / 2, 0.0, Court.WIDTH / 2, CENTER_MARK)
        fun dashed(x1: Double, b1: Double, x2: Double, b2: Double) {
            val length = kotlin.math.hypot(x2 - x1, b2 - b1)
            var m = 0.0
            while (m < length) {
                val end = min(m + DASH, length)
                val f1 = m / length
                val f2 = end / length
                items += SceneItem.Polyline(
                    listOf(
                        ScenePoint(toX(x1 + (x2 - x1) * f1), toY(b1 + (b2 - b1) * f1)),
                        ScenePoint(toX(x1 + (x2 - x1) * f2), toY(b1 + (b2 - b1) * f2)),
                    ),
                    line, WHITE, opacity = 0.55,
                )
                m += DASH + DASH_GAP
            }
        }
        if (zones) {
            for (offset in listOf(-ServePlaces.BODY_LIMIT, -ServePlaces.T_LIMIT, ServePlaces.T_LIMIT, ServePlaces.BODY_LIMIT)) {
                dashed(ServePlaces.CENTER + offset, service, ServePlaces.CENTER + offset, Court.HALF)
            }
        } else if (baselineTop) {
            // The dashed line 3 m from the baseline
            var m = 0.0
            while (m < Court.WIDTH) {
                val end = min(m + DASH, Court.WIDTH)
                items += SceneItem.Polyline(
                    listOf(ScenePoint(toX(m), toY(DetectedStats.DEEP_METRES)), ScenePoint(toX(end), toY(DetectedStats.DEEP_METRES))),
                    line, WHITE, opacity = 0.55,
                )
                m += DASH + DASH_GAP
            }
        }
        // The net: a dark band at the net line, a little wider than the court
        val netY = toY(Court.HALF)
        val band = NET_BAND * scale
        items += SceneItem.Box(toX(-NET_OUT), netY - band / 2, (Court.WIDTH + 2 * NET_OUT) * scale, band, NET, opacity = 0.85)
        items += dots(scale, toX, toY).filter { inside(it, left, top, w, h) }
        return items
    }

    /** The service box of the receiver, seen from the server: the zones Wide, Body and T with their shares. */
    private fun serveBox(
        directions: ServeDirections,
        x: Double,
        top: Double,
        width: Double,
        color: Int,
        muted: Int,
        enough: Boolean,
    ): List<SceneItem> {
        val items = mutableListOf<SceneItem>()
        val w = width
        val h = w * SERVE_BOX_ASPECT
        val y = top + 50
        items += SceneItem.Box(x, y - 16, w, 8.0, 0x8A8A8A)
        items += StatsCard.label(x + w / 2, y - 34, tr("stats.map.serve.net"), 22.0, muted, TextAnchor.CENTER, bold = false)
        val zones = listOf(
            tr("stats.map.serve.zoneWide") to directions.wide,
            tr("stats.map.serve.zoneBody") to directions.body,
            tr("stats.map.serve.zoneT") to directions.t,
        )
        val total = directions.total
        val zoneWidth = w / 3
        zones.forEachIndexed { i, (zoneName, zone) ->
            val zx = x + i * zoneWidth
            val share = if (total == 0) 0.0 else zone.serves.toDouble() / total
            if (enough) {
                items += SceneItem.Box(zx, y, zoneWidth, h, color, opacity = min(ZONE_ALPHA_MAX, ZONE_ALPHA_BASE + share * ZONE_ALPHA_STEP))
                items += StatsCard.label(zx + zoneWidth / 2, y + h / 2, DisplayFormats.percent((share * 100).roundToInt()), 52.0, WHITE,
                    TextAnchor.CENTER, maxWidth = zoneWidth - 8)
            }
            items += StatsCard.label(zx + zoneWidth / 2, y + h + 30, zoneName, 26.0, muted, TextAnchor.CENTER, bold = false,
                maxWidth = zoneWidth - 4)
        }
        fun edge(x1: Double, y1: Double, x2: Double, y2: Double, lineWidth: Double, rgb: Int) {
            items += SceneItem.Polyline(listOf(ScenePoint(x1, y1), ScenePoint(x2, y2)), lineWidth, rgb)
        }
        edge(x, y, x + w, y, 3.0, SERVE_BOX_LINE)
        edge(x, y + h, x + w, y + h, 3.0, SERVE_BOX_LINE)
        edge(x, y, x, y + h, 3.0, SERVE_BOX_LINE)
        for (i in 1..2) edge(x + i * zoneWidth, y, x + i * zoneWidth, y + h, 3.0, SERVE_BOX_LINE)
        // The center service line next to the T
        edge(x + w, y, x + w, y + h, 6.0, WHITE)
        return items
    }

    private fun rect(x1: Double, y1: Double, x2: Double, y2: Double, rgb: Int, opacity: Double): SceneItem.Box =
        SceneItem.Box(min(x1, x2), min(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1), rgb, opacity)

    private fun circle(cx: Double, cy: Double, r: Double, rgb: Int, opacity: Double): SceneItem.Box =
        SceneItem.Box(cx - r, cy - r, 2 * r, 2 * r, rgb, opacity, Corners.all(r))

    private fun ring(cx: Double, cy: Double, r: Double, width: Double, rgb: Int): SceneItem.Polyline =
        SceneItem.Polyline((0..RING_POINTS).map { i ->
            val a = 2 * PI * i / RING_POINTS
            ScenePoint(cx + r * cos(a), cy + r * sin(a))
        }, width, rgb)

    /** True when the center of a dot is in the court area: the card has no clip. */
    private fun inside(item: SceneItem, left: Double, top: Double, w: Double, h: Double): Boolean {
        val (cx, cy) = when (item) {
            is SceneItem.Box -> item.x + item.width / 2 to item.y + item.height / 2
            is SceneItem.Polyline -> item.points.map { it.x }.average() to item.points.map { it.y }.average()
            else -> return true
        }
        return cx in left..(left + w) && cy in top..(top + h)
    }

    private const val RING_POINTS = 16
}
