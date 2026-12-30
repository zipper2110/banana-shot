package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectedRally
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.autodetect.OverlayFlight
import org.litvin.media.OverlayShape
import org.litvin.media.mpv.MpvAssOverlay
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.Font
import java.awt.geom.Rectangle2D
import kotlin.math.abs
import kotlin.math.min

/**
 * The court image of the release review (step 5 of the advanced plan; A82, A83, A85), over the video: a court from the
 * top at the top right of the video, with the near end at the bottom. When the chips of the review or the project
 * scoreboard are at the top right, the court is under them.
 * - The flight of the shot that is in the air, up to the play time, in the color of the hitter. It goes away when the
 *   shot ends.
 * - The bounce marks of the shots that ended (green in, red out or own, yellow net; a ring for a predicted end). The
 *   newest mark has a white ring and its shot number.
 * - The ball now.
 * - Under the court lines: the label of the last hit and the label of the last bounce. The review shows "2nd serve" in
 *   its own chips.
 */
internal class ReviewCourtOverlay {
    private var rally: DetectedRally? = null
    private var shots: List<ShotView> = emptyList()
    private var flights: List<OverlayFlight> = emptyList()
    private var timeMs = 0L

    /** The scoreboard on the video now (A85): the court goes under it when it is at the top right. */
    var board: Pair<ScoreboardScene, ScoreboardSettingsV1>? = null

    /**
     * The box of the chips of the review over the video (step 5 of the advanced plan), or null. When it is at the top
     * right, the court goes under it.
     */
    var chipsBox: java.awt.geom.Rectangle2D? = null

    /**
     * The height of the drawn court for each m of the court, as a part of its width for each m. 1.0 is a court with its
     * true shape. The release review uses [SHORT_HEIGHT]. The marks keep their round shape and their place on the lines.
     */
    var heightScale = 1.0

    /** True when the selected point has detection data: the overlay then draws the court. */
    val active: Boolean get() = rally != null

    /**
     * Shows the point with [rally] (null: no detection data), its [shots], and the fitted [flights] of the video (the
     * overlay keeps the flights from 1 s before [startMs] to 2 s after [endMs]).
     */
    fun setPoint(rally: DetectedRally?, shots: List<ShotView>, flights: List<OverlayFlight>, startMs: Long, endMs: Long) {
        this.rally = rally
        this.shots = shots
        val from = (startMs - 1_000) / 1000.0
        val to = (endMs + 2_000) / 1000.0
        this.flights = flights.filter { it.good && it.t1 >= from && it.t0 <= to && (it.curve?.firstOrNull()?.size ?: 0) >= 5 }
    }

    fun setTime(ms: Long) {
        timeMs = ms
    }

    /** The last event at the play time, or "No shot yet." Empty with no detection data. */
    val eventText: String
        get() = if (rally == null) "" else ReviewEventText.at(shots, timeMs) ?: NO_SHOT

    /** The ASS events for a video that shows in [area] (overlay pixels). */
    fun events(area: Rectangle2D.Double): List<String> {
        val shapes = shapes(area)
        if (shapes.isEmpty()) return emptyList()
        return MpvAssOverlay.events(shapes, 1.0).split("\n").filter { it.isNotEmpty() }
    }

    /** The shapes of the court image at the play time, for a video in [area]. */
    fun shapes(area: Rectangle2D.Double): List<OverlayShape> {
        rally ?: return emptyList()
        val unit = area.width / DetectOverlay.REFERENCE_WIDTH
        val shapes = ArrayList<OverlayShape>()
        val map = CourtMap.place(area, topOf(area), heightScale)
        val (left, top) = map.x(-HALF_X) to map.y(HALF_Y)
        val boxWidth = 2 * HALF_X * map.scale
        val courtHeight = 2 * HALF_Y * map.scaleY
        // Step 5: under the court lines, in the same dark box, the label of the last hit and then the label of the last
        // bounce (the user, 2026-12-30). Each label has its own place, and the place stays empty before the first event
        // of its kind. Each label has the lines that the longest label of its kind in the point needs (at most 2), thus
        // the box keeps its height during the play.
        val captionSize = CAPTION_SIZE * unit
        val width = boxWidth - 2 * CAPTION_PAD * unit
        val played = shots.filter { !it.afterPoint }
        val caption = labelLines(ReviewEventText.hitLabel(shots, timeMs), played.map { ReviewEventText.hitLabel(it) }, width, captionSize) +
            labelLines(ReviewEventText.bounceLabel(shots, timeMs), played.mapNotNull { ReviewEventText.bounceLabel(it) }, width, captionSize)
        val captionHeight = caption.size * captionSize * 1.3 + CAPTION_PAD * unit
        shapes += OverlayShape.Rect(left, top, boxWidth, courtHeight + captionHeight, fill = Palette.withAlpha(Palette.SCRIM, DetectOverlay.LABEL_BOX_ALPHA), radius = 8.0 * unit)
        caption.forEachIndexed { i, line ->
            if (line.isNotEmpty()) {
                shapes += OverlayShape.Text(left + CAPTION_PAD * unit, top + courtHeight + i * captionSize * 1.3, line, captionSize, Palette.FG, DetectOverlay.FONT, bold = false)
            }
        }
        DetectOverlay.COURT_LINES.forEach { (x1, y1, x2, y2) ->
            shapes += OverlayShape.Line(map.x(x1), map.y(y1), map.x(x2), map.y(y2), Palette.FG_2, 1.0 * unit)
        }
        shapes += OverlayShape.Line(map.x(-NET_HALF), map.y(0.0), map.x(NET_HALF), map.y(0.0), Palette.FG, 2.0 * unit)
        val now = timeMs / 1000.0
        // The flight of the shot in the air: from its start to its end (or to the next shot when the end was not seen).
        inAir()?.let { shot ->
            val end = airEndMs(shot)
            flights.filter { it.t0 * 1000 >= shot.startMs - HIT_MATCH_MS && it.t0 * 1000 < end && it.t0 <= now }.forEach { flight ->
                var last: Pair<Double, Double>? = null
                flight.curve.orEmpty().forEach { row ->
                    if (row.size >= 5 && row[0] <= now) {
                        val point = map.x(row[3].coerceIn(-HALF_X, HALF_X)) to map.y(row[4].coerceIn(-HALF_Y, HALF_Y))
                        last?.let { (x0, y0) -> shapes += OverlayShape.Line(x0, y0, point.first, point.second, shot.color, 2.0 * unit) }
                        last = point
                    }
                }
            }
        }
        // The bounce marks of the shots that ended. A net touch has no place on the court: its mark is on the net line,
        // a little on the side of the hitter.
        val ended = shots.filter { !it.afterPoint && it.endColor != null && it.endMs != null && it.endMs <= timeMs }
        ended.forEachIndexed { index, shot ->
            val color = shot.endColor ?: return@forEachIndexed
            val place = shot.court ?: if (shot.end == "net") listOf(0.0, if (shot.near == false) 0.5 else -0.5) else return@forEachIndexed
            val cx = map.x(place[0].coerceIn(-HALF_X, HALF_X))
            val cy = map.y(place[1].coerceIn(-HALF_Y, HALF_Y))
            val newest = index == ended.lastIndex
            val radius = (if (newest) 4.5 else 3.5) * unit
            if (shot.end == "own" && !shot.playedOn) {
                // The manager (2026-12-30): a bounce on the side of the hitter (a fault) is a red ring with a cross, so
                // that a mark inside the lines does not look like a wrong "out" (a filled red circle)
                val arm = radius * 0.7
                shapes += OverlayShape.Circle(cx, cy, radius, stroke = color, strokeWidth = 1.5 * unit)
                shapes += OverlayShape.Line(cx - arm, cy - arm, cx + arm, cy + arm, color, 1.5 * unit)
                shapes += OverlayShape.Line(cx - arm, cy + arm, cx + arm, cy - arm, color, 1.5 * unit)
            } else {
                shapes += if (shot.predicted) {
                    OverlayShape.Circle(cx, cy, radius, stroke = color, strokeWidth = 1.5 * unit)
                } else {
                    OverlayShape.Circle(cx, cy, radius, fill = color)
                }
            }
            if (newest) {
                shapes += OverlayShape.Circle(cx, cy, radius + 0.75 * unit, stroke = Palette.FG, strokeWidth = 1.5 * unit)
                shapes += OverlayShape.Text(cx + 8.0 * unit, cy - 8.0 * unit, shot.number.toString(), 13.0 * unit, Palette.FG, DetectOverlay.FONT, bold = true)
            }
        }
        // The ball now.
        CourtMap.ballAt(flights, now)?.takeIf { (bx, by) -> abs(bx) <= HALF_X && abs(by) <= HALF_Y }?.let { (bx, by) ->
            shapes += OverlayShape.Circle(map.x(bx), map.y(by), 3.0 * unit, fill = Palette.YELLOW, stroke = Palette.VIDEO_BG, strokeWidth = 1.0 * unit)
        }
        return shapes
    }

    /**
     * The top of the court image in [area]: at the top right, under the chips of the review when they are at the top
     * right, and under the scoreboard when the board is at the top right (A74 review item 10).
     */
    internal fun topOf(area: Rectangle2D.Double): Double {
        val unit = area.width / DetectOverlay.REFERENCE_WIDTH
        var top = area.y + TOP_MARGIN * unit
        chipsBox?.takeIf { it.maxX > area.centerX && it.y < area.centerY }?.let { top = maxOf(top, it.maxY + GAP * unit) }
        board?.takeIf { (_, style) -> style.position == ScoreboardPosition.TOP_RIGHT }?.let { (scene, style) ->
            runCatching { ScoreboardAss.place(scene, style, area.x, area.y, area.width, area.height) }.getOrNull()?.let { place ->
                top = maxOf(top, place.y + scene.height * place.scale + GAP * unit)
            }
        }
        return top
    }

    /** The shot that is in the air now: it started, and its end (or the next shot) did not come yet. */
    private fun inAir(): ShotView? {
        val shot = shots.lastOrNull { !it.afterPoint && it.startMs <= timeMs } ?: return null
        return shot.takeIf { timeMs < airEndMs(it) }
    }

    private fun airEndMs(shot: ShotView): Long = shot.endMs ?: shot.untilMs

    private fun captionWidth(text: String, size: Double) = UiKit.textWidth(text, CAPTION_FONT) / 100.0 * size

    /**
     * The lines of the label [text] (null: an empty place) in [width] px at the font [size]. The count of lines is the
     * count that the longest of [all] labels of its kind needs: 1 or 2. A text that needs more ends with "…".
     */
    private fun labelLines(text: String?, all: List<String>, width: Double, size: Double): List<String> {
        val count = (all.maxOfOrNull { wrap(it, width, size).size } ?: 1).coerceIn(1, MAX_LABEL_LINES)
        val lines = text?.let { wrap(it, width, size) }.orEmpty()
        if (lines.size <= count) return lines + List(count - lines.size) { "" }
        return lines.take(count - 1) + ellipsis(lines.drop(count - 1).joinToString(" "), width, size)
    }

    /** [text] cut at the end with "…" so that it fits in [width] px at the font [size]. */
    private fun ellipsis(text: String, width: Double, size: Double): String {
        if (captionWidth(text, size) <= width) return text
        var end = text.length
        while (end > 1 && captionWidth(text.take(end).trimEnd() + "…", size) > width) end--
        return text.take(end).trimEnd() + "…"
    }

    /** The words of [text] on lines of at most [width] px at the font [size]. A long word stays on its own line. */
    private fun wrap(text: String, width: Double, size: Double): List<String> {
        val lines = ArrayList<String>()
        var line = ""
        text.split(' ').filter { it.isNotEmpty() }.forEach { word ->
            val next = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && captionWidth(next, size) > width) {
                lines += line
                line = word
            } else {
                line = next
            }
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }

    /** The map from the court in m to overlay pixels: [scale] px for each m across, [scaleY] px for each m along. */
    internal data class CourtMap(val centerX: Double, val centerY: Double, val scale: Double, val scaleY: Double = scale) {
        fun x(m: Double) = centerX + m * scale
        fun y(m: Double) = centerY - m * scaleY

        companion object {
            /** The view of [HALF_X] x [HALF_Y] m that fits in [width] x [height] px, in the center. For tests. */
            fun fit(width: Double, height: Double): CourtMap =
                CourtMap(width / 2, height / 2, min(width / (2 * HALF_X), height / (2 * HALF_Y)))

            /**
             * The court at the right of [area] with its top at [top], with the width of the Expert court diagram. Its
             * height is the true height times [heightScale].
             */
            fun place(area: Rectangle2D.Double, top: Double, heightScale: Double = 1.0): CourtMap {
                val unit = area.width / DetectOverlay.REFERENCE_WIDTH
                val width = DetectOverlay.DIAGRAM_WIDTH * unit
                val scale = width / (2 * HALF_X)
                val scaleY = scale * heightScale
                val left = area.x + area.width - 16.0 * unit - width
                return CourtMap(left + HALF_X * scale, top + HALF_Y * scaleY, scale, scaleY)
            }

            /** The place of the ball over the court at [t] (s), from the fitted flight of that time. Null: no flight. */
            fun ballAt(flights: List<OverlayFlight>, t: Double): Pair<Double, Double>? {
                val rows = flights.lastOrNull { flight ->
                    flight.curve?.let { it.isNotEmpty() && t >= it.first()[0] && t <= it.last()[0] } == true
                }?.curve ?: return null
                val next = rows.indexOfFirst { it[0] >= t }.takeIf { it >= 0 } ?: return null
                val b = rows[next]
                val a = rows[maxOf(0, next - 1)]
                if (a.size < 5 || b.size < 5) return null
                val part = if (b[0] > a[0]) (t - a[0]) / (b[0] - a[0]) else 0.0
                return (a[3] + part * (b[3] - a[3])) to (a[4] + part * (b[4] - a[4]))
            }
        }
    }

    companion object {
        /**
         * The font size and the side space of the hit and bounce labels inside the court image (px at 1280 px). The
         * size was 11 px up to 2026-12-30; the user asked for a slightly larger font.
         */
        const val CAPTION_SIZE = 13.0
        const val CAPTION_PAD = 6.0
        /** The most lines of one label. A longer label ends with "…". */
        const val MAX_LABEL_LINES = 2
        private val CAPTION_FONT = Font(DetectOverlay.FONT, Font.PLAIN, 100)

        /** The court height in the release review: 1.25 times less than the true shape (the user, 2026-12-30). */
        const val SHORT_HEIGHT = 1 / 1.25

        const val HALF_X = DetectOverlay.DIAGRAM_HALF_X
        const val HALF_Y = DetectOverlay.DIAGRAM_HALF_Y
        /** The net goes 0.914 m past each doubles line. */
        const val NET_HALF = 6.4
        val NO_SHOT get() = org.litvin.i18n.tr("detect.event.noShot")
        /** The space over the court at the top of the video, and under the chips or a board over it (px at 1280 px). */
        const val TOP_MARGIN = 14.0
        const val GAP = 10.0

        /** A flight starts with the shot that starts up to this time after it. */
        const val HIT_MATCH_MS = 150.0
    }
}
