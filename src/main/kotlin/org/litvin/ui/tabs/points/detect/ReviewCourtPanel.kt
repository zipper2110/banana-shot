package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.OverlayFlight
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JTextArea
import kotlin.math.min

/**
 * The court panel of the review window (A82), next to the video. From the top: the "2nd serve" chip when the point
 * starts after a first-serve fault, the court from the top (the near end at the bottom) with the flights and the
 * bounce marks of the selected point up to the play time with the speed of each shot, and the last event before the
 * play time in plain words.
 */
internal class ReviewCourtPanel : JPanel(BorderLayout(0, 10)) {
    private var rally: DetectedRally? = null
    private var shots: List<ShotView> = emptyList()
    private var flights: List<OverlayFlight> = emptyList()
    private var timeMs = 0L

    private val chip = SecondServeChip()
    private val court = CourtView()
    // A text area with line wrap asks for its full text height at a small width: the height here is fixed (3 lines).
    private val event = object : JTextArea() {
        override fun getPreferredSize() = Dimension(1, EVENT_HEIGHT)
    }.apply {
        name = "review-last-event"
        isEditable = false
        isFocusable = false
        lineWrap = true
        wrapStyleWord = true
        isOpaque = false
        font = UiKit.font(13f)
        foreground = Palette.FG
        rows = 3
    }

    init {
        name = "review-court-panel"
        background = Palette.PANEL
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 1, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(12, 12, 12, 12),
        )
        add(chip, BorderLayout.NORTH)
        // The event text is directly under the court.
        add(JPanel(BorderLayout(0, 10)).apply {
            isOpaque = false
            add(court, BorderLayout.NORTH)
            add(event, BorderLayout.CENTER)
        }, BorderLayout.CENTER)
        preferredSize = Dimension(WIDTH_PX, 1)
        showTime()
    }

    /**
     * Shows the point with [rally] (null: no detection data), its [shots], and the fitted [flights] of the video (the
     * panel keeps the flights from 1 s before [startMs] to 2 s after [endMs]).
     */
    fun setPoint(rally: DetectedRally?, shots: List<ShotView>, flights: List<OverlayFlight>, startMs: Long, endMs: Long) {
        this.rally = rally
        this.shots = shots
        val from = (startMs - 1_000) / 1000.0
        val to = (endMs + 2_000) / 1000.0
        this.flights = flights.filter { it.good && it.t1 >= from && it.t0 <= to && (it.curve?.firstOrNull()?.size ?: 0) >= 5 }
        chip.isVisible = ReviewEventText.secondServe(rally)
        chip.detail = ReviewEventText.firstServeEnd(rally)
        showTime()
    }

    fun setTime(ms: Long) {
        if (ms == timeMs) return
        timeMs = ms
        showTime()
    }

    /** The text of the last event now. For tests. */
    internal val eventText: String get() = event.text

    internal val secondServeShown: Boolean get() = chip.isVisible

    private fun showTime() {
        val text = when {
            rally == null -> "No detection data for this point."
            else -> ReviewEventText.at(shots, timeMs) ?: "No shot yet."
        }
        if (event.text != text) event.text = text
        court.repaint()
    }

    /** The lime chip "2nd serve", with the end of the first serve under it when the detection saw it. */
    private class SecondServeChip : JComponent() {
        var detail: String? = null
            set(value) {
                field = value
                toolTipText = "The point starts after a first-serve fault" + (value?.let { " ($it)" } ?: "")
                repaint()
            }
        private val chipFont = UiKit.font(12.5f, UiKit.Weight.SEMIBOLD)
        private val detailFont = UiKit.font(12f)

        init {
            name = "review-second-serve"
            isVisible = false
        }

        override fun getPreferredSize() = Dimension(1, CHIP_HEIGHT)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val w = UiKit.textWidth(CHIP_TEXT, chipFont).toInt() + 2 * CHIP_PAD
                UiKit.paintBox(g2, 0, 0, w, CHIP_HEIGHT, 6, Palette.LIME_FILL, null)
                g2.font = chipFont
                g2.color = Palette.ON_LIME
                val base = (CHIP_HEIGHT + g2.fontMetrics.ascent - g2.fontMetrics.descent) / 2
                g2.drawString(CHIP_TEXT, CHIP_PAD, base)
                detail?.let {
                    g2.font = detailFont
                    g2.color = Palette.FG_2
                    g2.drawString(it, w + 10, base)
                }
            } finally {
                g2.dispose()
            }
        }
    }

    /** The court from the top: x across (more than 0 to the right), y along (more than 0 is the far end, at the top). */
    private inner class CourtView : JComponent() {
        init {
            name = "review-court"
        }

        override fun getPreferredSize() = Dimension(WIDTH_PX - 24, ((WIDTH_PX - 24) * HALF_Y / HALF_X).toInt())

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                paintCourt(g2)
            } finally {
                g2.dispose()
            }
        }

        private fun paintCourt(g2: Graphics2D) {
            val map = CourtMap.fit(width.toDouble(), height.toDouble())
            g2.color = Palette.COURT_GRASS_DARK
            g2.fillRoundRect(map.x(-HALF_X).toInt(), map.y(HALF_Y).toInt(), (2 * HALF_X * map.scale).toInt(), (2 * HALF_Y * map.scale).toInt(), 8, 8)
            g2.color = Palette.COURT_GRASS
            g2.fill(java.awt.geom.Rectangle2D.Double(map.x(-COURT_DOUBLES), map.y(COURT_BASE), 2 * COURT_DOUBLES * map.scale, 2 * COURT_BASE * map.scale))
            g2.color = Palette.COURT_LINE_2
            g2.stroke = BasicStroke(1.2f)
            DetectOverlay.COURT_LINES.forEach { (x1, y1, x2, y2) -> g2.draw(Line2D.Double(map.x(x1), map.y(y1), map.x(x2), map.y(y2))) }
            g2.stroke = BasicStroke(2.2f)
            g2.draw(Line2D.Double(map.x(-NET_HALF), map.y(0.0), map.x(NET_HALF), map.y(0.0)))
            g2.font = UiKit.font(10.5f)
            g2.color = Palette.COURT_LINE_2
            g2.drawString("Far end", map.x(-HALF_X).toFloat() + 6f, map.y(HALF_Y).toFloat() + 13f)
            g2.drawString("Near end", map.x(-HALF_X).toFloat() + 6f, map.y(-HALF_Y).toFloat() - 5f)
            if (rally == null) return
            val now = timeMs / 1000.0
            // The flights up to the play time, in the color of the hitter.
            g2.stroke = BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            flights.filter { it.t0 <= now }.forEach { flight ->
                val path = Path2D.Double()
                var started = false
                flight.curve.orEmpty().forEach { row ->
                    if (row.size >= 5 && row[0] <= now) {
                        val px = map.x(row[3].coerceIn(-HALF_X, HALF_X))
                        val py = map.y(row[4].coerceIn(-HALF_Y, HALF_Y))
                        if (started) path.lineTo(px, py) else path.moveTo(px, py)
                        started = true
                    }
                }
                if (started) {
                    g2.color = Palette.withAlpha(hitterColor(flight.t0), FLIGHT_ALPHA)
                    g2.draw(path)
                }
            }
            // The bounce marks of the shots that ended: a dot, or a ring for an end that the fit predicts.
            shots.filter { !it.afterPoint && it.endMs != null && it.endMs <= timeMs && it.court != null }.forEach { shot ->
                val color = shot.endColor ?: return@forEach
                val court = shot.court ?: return@forEach
                val cx = map.x(court[0].coerceIn(-HALF_X, HALF_X))
                val cy = map.y(court[1].coerceIn(-HALF_Y, HALF_Y))
                val mark = Ellipse2D.Double(cx - MARK_R, cy - MARK_R, 2 * MARK_R, 2 * MARK_R)
                if (shot.predicted) {
                    g2.stroke = BasicStroke(2f)
                    g2.color = color
                    g2.draw(mark)
                } else {
                    g2.color = color
                    g2.fill(mark)
                    g2.stroke = BasicStroke(1f)
                    g2.color = Palette.VIDEO_BG
                    g2.draw(mark)
                }
            }
            // The speed of each shot that started, at the place of the hit (else at its bounce mark).
            g2.font = UiKit.font(10.5f, UiKit.Weight.SEMIBOLD)
            shots.filter { !it.afterPoint && it.startMs <= timeMs }.forEach { shot ->
                val text = ReviewEventText.speedText(shot.kmh) ?: return@forEach
                val (mx, my) = shotPlace(shot) ?: return@forEach
                val w = UiKit.textWidth(text, g2.font).toDouble() + 8
                val h = 15.0
                val lx = (map.x(mx.coerceIn(-HALF_X, HALF_X)) + 6).coerceIn(0.0, width - w)
                val ly = (map.y(my.coerceIn(-HALF_Y, HALF_Y)) - h / 2).coerceIn(0.0, height - h)
                g2.color = Palette.withAlpha(Palette.VIDEO_BG, LABEL_ALPHA)
                g2.fill(java.awt.geom.RoundRectangle2D.Double(lx, ly, w, h, 6.0, 6.0))
                g2.color = Palette.FG
                g2.drawString(text, (lx + 4).toFloat(), (ly + h - 4).toFloat())
            }
            // The ball now.
            CourtMap.ballAt(flights, now)?.let { (bx, by) ->
                if (kotlin.math.abs(bx) <= HALF_X && kotlin.math.abs(by) <= HALF_Y) {
                    val ball = Ellipse2D.Double(map.x(bx) - BALL_R, map.y(by) - BALL_R, 2 * BALL_R, 2 * BALL_R)
                    g2.color = Palette.YELLOW
                    g2.fill(ball)
                    g2.stroke = BasicStroke(1f)
                    g2.color = Palette.VIDEO_BG
                    g2.draw(ball)
                }
            }
        }

        /** The place of the hit of [shot] on the court: the start of its flight, else the place of its end. */
        private fun shotPlace(shot: ShotView): Pair<Double, Double>? {
            val flight = flights.firstOrNull { it.t0 * 1000 >= shot.startMs - HIT_MATCH_MS && it.t0 * 1000 <= shot.untilMs }
            val row = flight?.curve?.firstOrNull()?.takeIf { it.size >= 5 }
            if (row != null) return row[3] to row[4]
            return shot.court?.let { it[0] to it[1] }
        }

        private fun hitterColor(t0: Double): Color =
            shots.lastOrNull { !it.afterPoint && it.startMs <= t0 * 1000 + HIT_MATCH_MS }?.color ?: Palette.FG_2
    }

    /** The map from the court in m to the pixels of the view: the view of [HALF_X] x [HALF_Y] in the center. */
    internal data class CourtMap(val centerX: Double, val centerY: Double, val scale: Double) {
        fun x(m: Double) = centerX + m * scale
        fun y(m: Double) = centerY - m * scale

        companion object {
            fun fit(width: Double, height: Double): CourtMap =
                CourtMap(width / 2, height / 2, min(width / (2 * HALF_X), height / (2 * HALF_Y)))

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
        const val WIDTH_PX = 236
        const val HALF_X = DetectOverlay.DIAGRAM_HALF_X
        const val HALF_Y = DetectOverlay.DIAGRAM_HALF_Y
        const val COURT_DOUBLES = DetectOverlay.COURT_DOUBLES
        const val COURT_BASE = 11.885
        /** The net goes 0.914 m past each doubles line. */
        const val NET_HALF = 6.4
        const val CHIP_TEXT = "2nd serve"
        const val CHIP_HEIGHT = 24
        const val CHIP_PAD = 9
        const val MARK_R = 5.0
        const val BALL_R = 4.0
        const val FLIGHT_ALPHA = 210
        const val LABEL_ALPHA = 170
        const val EVENT_HEIGHT = 58
        /** A flight starts with the shot that starts up to this time after it. */
        const val HIT_MATCH_MS = 150.0
    }
}
