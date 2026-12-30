package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.GeometryPlan
import org.litvin.autodetect.DetectOverlayData
import org.litvin.autodetect.OverlayEvent
import org.litvin.autodetect.OverlayFlight
import org.litvin.media.OverlayShape
import org.litvin.media.mpv.MpvAssOverlay
import org.litvin.ui.commons.Palette
import java.awt.geom.Rectangle2D

/**
 * Draws the ball of a detection run on the video of the release review ([ReviewBallData], the user, 2026-12-30): the
 * ball with a trail ([OverlayLayer.BALL]), the calculated landings ([OverlayLayer.LANDINGS]), and the events of the
 * ball ([OverlayLayer.EVENTS]). The other parts of the old lab overlay (the court model, the poses, the other ball
 * candidates, the serves, the shot panel) went with the old lab review window.
 *
 * The data has points in px of the source frame. [plan] gives the crop and the zoom of the preview. The view does not
 * follow a rotation of the frame: with a rotation, the marks are near their objects but not on them.
 *
 * The companion has the sizes, the font and the court lines of the court image of the review ([ReviewCourtOverlay]).
 */
internal class DetectOverlay(private val data: DetectOverlayData, private val plan: () -> GeometryPlan?) {
    var layers: Set<OverlayLayer> = setOf(OverlayLayer.BALL, OverlayLayer.LANDINGS, OverlayLayer.EVENTS)

    /** The kinds of the events that [OverlayLayer.EVENTS] draws: "bounce", "net", "cord" and "hit". */
    var eventKinds: Set<String> = setOf("bounce", "net", "cord", "hit")

    /** The shots of the selected point: a bounce or a landing at the end of one of them has the color of that end. */
    var shotStarts: () -> List<ShotView> = { emptyList() }

    /**
     * The bounds of the selected point now in ms (also during a drag of a bound), or null for no bounds. The user
     * (2026-12-30): "The ball tracking should not be shown outside of the point". The ball, the events and the landings
     * outside the bounds do not show ([PointBounds]).
     */
    var bounds: () -> LongRange? = { null }

    private val ballTimes = DoubleArray(data.ball.size) { data.ball[it][0] }

    /** The events in time order, and their times: a draw looks up only the events of the last second. */
    private val eventOrder: IntArray = data.events.indices.sortedBy { data.events[it].t }.toIntArray()
    private val eventTimes = DoubleArray(eventOrder.size) { data.events[eventOrder[it]].t }

    /** The flights with a landing, in the order of their landing times, and these times. */
    private val landOrder: IntArray = data.flights.indices
        .filter { data.flights[it].landT?.takeUnless(Double::isNaN) != null && data.flights[it].land != null }
        .sortedBy { data.flights[it].landT }.toIntArray()
    private val landTimes = DoubleArray(landOrder.size) { data.flights[landOrder[it]].landT!! }

    /** The ASS events for the video time [timeMs], for a video that shows in [area] (overlay pixels). */
    fun events(timeMs: Long, area: Rectangle2D.Double): List<String> {
        val shapes = shapes(timeMs / 1000.0, area)
        if (shapes.isEmpty()) return emptyList()
        return MpvAssOverlay.events(shapes, 1.0).split("\n").filter { it.isNotEmpty() }
    }

    internal fun shapes(t: Double, area: Rectangle2D.Double): List<OverlayShape> {
        val crop = plan()?.crop ?: GeometryPlan.FULL_FRAME
        val unit = area.width / REFERENCE_WIDTH

        fun x(px: Double) = area.x + ((px / data.width - crop.x) / crop.width) * area.width
        fun y(px: Double) = area.y + ((px / data.height - crop.y) / crop.height) * area.height

        val shapes = ArrayList<OverlayShape>()
        val inside = bounds()
        // The calculated landing points of the flights that ended a short time ago: a ring in the color of the place. A
        // landing with a seen bounce has the mark of the bounce event only ([landingShown]).
        if (OverlayLayer.LANDINGS in layers) landingsAt(t).forEach { flight ->
            val land = flight.land ?: return@forEach
            val color = placeColor(flight.landT!! * 1000.0, flight.landM)
            shapes += OverlayShape.Circle(x(land[0]), y(land[1]), 7.0 * unit, stroke = color, strokeWidth = 2.0 * unit)
        }
        // The ball: a trail of the last detections, and a ring at the newest one.
        val last = if (OverlayLayer.BALL in layers) lastBallIndex(t) else -1
        if (last >= 0) {
            var index = last
            while (index >= 0 && t - ballTimes[index] <= TRAIL_S) {
                val age = (t - ballTimes[index]) / TRAIL_S
                val row = data.ball[index]
                if (PointBounds.inside(ballTimes[index], inside)) {
                    shapes += OverlayShape.Circle(x(row[1]), y(row[2]), (3.5 - 2.0 * age) * unit, fill = Palette.LIME)
                }
                index--
            }
            if (t - ballTimes[last] <= BALL_FRESH_S && PointBounds.inside(ballTimes[last], inside)) {
                val row = data.ball[last]
                shapes += OverlayShape.Circle(x(row[1]), y(row[2]), 9.0 * unit, stroke = Palette.LIME, strokeWidth = 2.0 * unit)
            }
        }
        // The events of the ball of the last second: a seen bounce is a cross in the color of its place, a net touch a
        // red square on its corner, a hit a white ring.
        if (OverlayLayer.EVENTS in layers) eventsAt(t).forEach { event ->
            val px = event.px?.takeIf { it.size >= 2 } ?: return@forEach
            val cx = x(px[0])
            val cy = y(px[1])
            val size = 9.0 * unit
            when (event.kind) {
                "bounce" -> {
                    val color = placeColor(event.t * 1000.0, event.court)
                    shapes += OverlayShape.Line(cx - size, cy, cx + size, cy, color, 2.0 * unit)
                    shapes += OverlayShape.Line(cx, cy - size, cx, cy + size, color, 2.0 * unit)
                }
                "net", "cord" -> shapes += OverlayShape.Rect(
                    cx - size, cy - size, 2 * size, 2 * size, stroke = Palette.RED, strokeWidth = 2.5 * unit, rotationDeg = 45.0,
                )
                "hit" -> shapes += OverlayShape.Circle(cx, cy, 6.0 * unit, stroke = Palette.FG, strokeWidth = 1.5 * unit)
            }
        }
        return shapes
    }

    /**
     * The color of a bounce or a landing at [ms] with the [court] place in m, as on the court image. The end of a shot of
     * the selected point has the color of that end (red also for a bounce on the side of the hitter). Another one is
     * green in the singles court and red out of it. Yellow: the place on the court is not known.
     */
    private fun placeColor(ms: Double, court: List<Double>?): java.awt.Color {
        shotStarts().firstOrNull { it.endMs != null && kotlin.math.abs(it.endMs - ms) <= BOUNCE_MATCH_MS }?.endColor?.let { return it }
        val place = court?.takeIf { it.size >= 2 } ?: return Palette.YELLOW
        return if (kotlin.math.abs(place[0]) <= COURT_SINGLES && kotlin.math.abs(place[1]) <= COURT_BASE) Palette.GREEN else Palette.RED
    }

    /** The events of [eventKinds] from [EVENT_SHOWN_S] before [t] to [t]. */
    internal fun eventsAt(t: Double): List<OverlayEvent> {
        val from = firstIndexFrom(eventTimes, t - EVENT_SHOWN_S)
        val to = firstIndexFrom(eventTimes, Math.nextUp(t))
        val inside = bounds()
        return (from until to).map { data.events[eventOrder[it]] }.filter { it.kind in eventKinds && PointBounds.inside(it.t, inside) }
    }

    /** The landings that [OverlayLayer.LANDINGS] draws at [t]: from [LAND_SHOWN_S] before [t] to [t] ([landingShown]). */
    internal fun landingsAt(t: Double): List<OverlayFlight> {
        val from = firstIndexFrom(landTimes, t - LAND_SHOWN_S)
        val to = firstIndexFrom(landTimes, Math.nextUp(t))
        val inside = bounds()
        return (from until to).map { data.flights[landOrder[it]] }.filter { landingShown(it) && PointBounds.inside(it.landT!!, inside) }
    }

    /**
     * True when the calculated landing of [flight] shows. Not for a bad fit, and not for a flight that the shot chain
     * does not use. Not when the flight has a seen bounce at its landing and the overlay draws the bounce events: one
     * bounce has one mark. Not when a hit ends the track of the flight before the landing time: the ball did not land
     * there (for example a volley).
     */
    private fun landingShown(flight: OverlayFlight): Boolean {
        if (!flight.good || flight.used == false) return false
        val landT = flight.landT ?: return false
        val seen = flight.bounceEv?.let(data.events::getOrNull)?.takeIf { it.kind == "bounce" }
        if (seen != null && OverlayLayer.EVENTS in layers && "bounce" in eventKinds) return false
        val end = flight.ev1?.let(data.events::getOrNull)
        return !(end != null && end.kind == "hit" && end.t < landT - 1e-6)
    }

    /**
     * A text that changes when the marks at [t] change: the newest ball row, the first row of its trail, the fresh ring,
     * the shown events and landings, and the crop. The video draws again only for a new text.
     */
    fun marksKey(t: Double): String {
        val parts = StringBuilder()
        if (OverlayLayer.BALL in layers) {
            val last = lastBallIndex(t)
            parts.append(last).append(':').append(firstIndexFrom(ballTimes, t - TRAIL_S))
            parts.append(':').append(last >= 0 && t - ballTimes[last] <= BALL_FRESH_S)
        }
        if (OverlayLayer.EVENTS in layers) {
            parts.append('|').append(firstIndexFrom(eventTimes, t - EVENT_SHOWN_S)).append(':').append(firstIndexFrom(eventTimes, Math.nextUp(t)))
        }
        if (OverlayLayer.LANDINGS in layers) {
            parts.append('|').append(firstIndexFrom(landTimes, t - LAND_SHOWN_S)).append(':').append(firstIndexFrom(landTimes, Math.nextUp(t)))
        }
        plan()?.crop?.let { parts.append('|').append(it) }
        bounds()?.let { parts.append('|').append(it.first).append('-').append(it.last) }
        return parts.toString()
    }

    /** The index of the first of the sorted [times] at or after [t]. */
    private fun firstIndexFrom(times: DoubleArray, t: Double): Int {
        var low = 0
        var high = times.size
        while (low < high) {
            val middle = (low + high) / 2
            if (times[middle] < t) low = middle + 1 else high = middle
        }
        return low
    }

    /** The index of the last ball row at or before [t], or -1. */
    private fun lastBallIndex(t: Double): Int {
        val found = ballTimes.binarySearch(t)
        return if (found >= 0) found else -found - 2
    }

    companion object {
        /** The sizes of the marks are for a video that shows this wide, and they scale with the video. */
        const val REFERENCE_WIDTH = 1280.0

        /** The ball trail: the detections of this last time. The newest detection has a ring for this time. */
        const val TRAIL_S = 0.5
        const val BALL_FRESH_S = 0.08

        /** The mark of a landing, and of an event, stays this long. */
        const val LAND_SHOWN_S = 1.0
        const val EVENT_SHOWN_S = 1.0

        /** A bounce is the end of a shot if their times are not farther apart than this. */
        const val BOUNCE_MATCH_MS = 60.0

        /** The court diagram: its width, and the half sizes of its view in m (the court is 10.97 x 23.77 m). */
        const val DIAGRAM_WIDTH = 150.0
        const val DIAGRAM_HALF_X = 8.0
        const val DIAGRAM_HALF_Y = 15.5
        private const val COURT_DOUBLES = 5.485
        private const val COURT_SINGLES = 4.115
        private const val COURT_BASE = 11.885
        private const val COURT_SERVICE = 6.40

        /** The lines of a tennis court in m: x1, y1, x2, y2. */
        val COURT_LINES = listOf(
            listOf(-COURT_DOUBLES, -COURT_BASE, COURT_DOUBLES, -COURT_BASE), listOf(-COURT_DOUBLES, COURT_BASE, COURT_DOUBLES, COURT_BASE),
            listOf(-COURT_DOUBLES, -COURT_BASE, -COURT_DOUBLES, COURT_BASE), listOf(COURT_DOUBLES, -COURT_BASE, COURT_DOUBLES, COURT_BASE),
            listOf(-COURT_SINGLES, -COURT_BASE, -COURT_SINGLES, COURT_BASE), listOf(COURT_SINGLES, -COURT_BASE, COURT_SINGLES, COURT_BASE),
            listOf(-COURT_SINGLES, -COURT_SERVICE, COURT_SINGLES, -COURT_SERVICE), listOf(-COURT_SINGLES, COURT_SERVICE, COURT_SINGLES, COURT_SERVICE),
            listOf(0.0, -COURT_SERVICE, 0.0, COURT_SERVICE),
        )

        /** The box behind a text is black with this opacity (0 to 255): 90 %. */
        const val LABEL_BOX_ALPHA = 230
        const val FONT = "Arial"
    }
}

/**
 * A part of the detection overlay. The court image of the review replaces [DIAGRAM] and [DIAGRAM_BALL]
 * ([ReviewCourtOverlay]). The release review draws [BALL], [LANDINGS] and [EVENTS] ([ReviewBallData]).
 */
internal enum class OverlayLayer {
    COURT,
    BALL,
    BALL_OTHER,
    LANDINGS,
    EVENTS,
    SERVES,
    POSES,
    SHOTS,
    OUTCOME,
    DIAGRAM,
    DIAGRAM_BALL,
}
