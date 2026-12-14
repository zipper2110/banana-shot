package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.shared.util.Timecode
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.Locale
import javax.swing.JComponent
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The bar under the video of the review window (decision 22): the selected clip in lime with an edge at each end, the
 * time around it, the other clips as dim blocks, and the playhead. A drag of an edge moves the start or the end of
 * the clip. A click or a drag in another place moves the playhead.
 *
 * During a drag of an edge, [onPreview] gets the time of the edge, so the video can show it. [onCommit] gets the new
 * start and end when the user releases the edge.
 */
internal class ReviewBoundsBar(
    private val onPreview: (Long) -> Unit,
    private val onCommit: (Long, Long) -> Unit,
    private val onSeek: (Long) -> Unit,
) : JComponent() {
    private var windowStart = 0L
    private var windowEnd = 1L
    private var start = 0L
    private var end = 0L
    private var minStart = 0L
    private var maxEnd = 1L
    private var others: List<LongRange> = emptyList()
    private var gapItems: List<LongRange> = emptyList()
    private var gapItemSelected: LongRange? = null
    private var playheadMs = 0L
    private var hasPoint = false
    private var shots: List<ShotView> = emptyList()

    private enum class Drag { NONE, START, END, SEEK }

    private var drag = Drag.NONE

    /** The start and the end that the bar shows now: during a drag, the times of the drag. */
    val shownStart: Long get() = start
    val shownEnd: Long get() = end

    init {
        name = "review-bounds-bar"
        isOpaque = false
        val mouse = object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (!isEnabled || !hasPoint) return
                drag = edgeAt(e.x).takeUnless { it == Drag.NONE } ?: Drag.SEEK
                moved(e.x)
            }

            override fun mouseDragged(e: MouseEvent) = moved(e.x)

            override fun mouseReleased(e: MouseEvent) {
                val was = drag
                drag = Drag.NONE
                if (was == Drag.START || was == Drag.END) onCommit(start, end)
            }

            override fun mouseMoved(e: MouseEvent) {
                cursor = if (hasPoint && edgeAt(e.x) != Drag.NONE) Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR) else Cursor.getDefaultCursor()
            }
        }
        addMouseListener(mouse)
        addMouseMotionListener(mouse)
        javax.swing.ToolTipManager.sharedInstance().registerComponent(this)
    }

    /**
     * Shows the shots of the clip below the bar, on two tracks. The upper track has the color of the hitter from the
     * start of the shot to the next shot. The lower track shows the time with a ball track, and its color says how
     * the hitter is known (white: the hit was seen, blue: the ball came back, gray: the hit was not seen). A line at
     * the end of the shot is green for in, red for out, and yellow for net.
     */
    fun setShots(shots: List<ShotView>) {
        if (shots == this.shots) return
        this.shots = shots
        repaint()
    }

    /** The shot under the pointer on the shot tracks. */
    override fun getToolTipText(event: MouseEvent): String? {
        if (event.y < shotsTop) return null
        val ms = msAt(event.x)
        return shots.lastOrNull { ms >= it.startMs && ms <= it.untilMs }?.tip
    }

    private val shotsTop get() = LABEL_HEIGHT + TRACK_HEIGHT + SHOTS_GAP

    /**
     * Shows the clip from [pointStart] to [pointEnd] in the window from [windowStart] to [windowEnd]. The edges stay
     * between [minStart] and [maxEnd], the ends of the free time around the clip. Null times show an empty bar.
     * Gap items: [gapItems] are the open gap items of the run (a yellow outline with no fill, not a point), and
     * [gapItemSelected] is the gap item of the selected row (a yellow band with no handles).
     */
    fun setState(
        windowStart: Long,
        windowEnd: Long,
        pointStart: Long?,
        pointEnd: Long?,
        minStart: Long,
        maxEnd: Long,
        others: List<LongRange>,
        gapItems: List<LongRange> = emptyList(),
        gapItemSelected: LongRange? = null,
    ) {
        if (drag == Drag.START || drag == Drag.END) return
        this.windowStart = windowStart
        this.windowEnd = windowEnd.coerceAtLeast(windowStart + 1)
        hasPoint = pointStart != null && pointEnd != null
        start = pointStart ?: 0L
        end = pointEnd ?: 0L
        this.minStart = minStart
        this.maxEnd = maxEnd
        this.others = others
        this.gapItems = gapItems
        this.gapItemSelected = gapItemSelected
        repaint()
    }

    fun setPlayhead(ms: Long) {
        if (ms == playheadMs) return
        playheadMs = ms
        repaint()
    }

    private val trackX get() = PAD
    private val trackWidth get() = (width - 2 * PAD).coerceAtLeast(1)

    private fun xOf(ms: Long): Int = trackX + ((ms - windowStart).toDouble() / (windowEnd - windowStart) * trackWidth).roundToInt()

    private fun msAt(x: Int): Long =
        (windowStart + (x - trackX).toDouble() / trackWidth * (windowEnd - windowStart)).roundToLong().coerceIn(windowStart, windowEnd)

    private fun edgeAt(x: Int): Drag {
        val toStart = abs(x - xOf(start))
        val toEnd = abs(x - xOf(end))
        return when {
            toStart > GRAB && toEnd > GRAB -> Drag.NONE
            // Between two near edges, the nearer edge wins. Outside the clip, the edge on that side wins.
            toStart <= toEnd -> Drag.START
            else -> Drag.END
        }
    }

    private fun moved(x: Int) {
        val ms = msAt(x)
        when (drag) {
            Drag.START -> {
                start = ms.coerceIn(minStart, end - MIN_LENGTH_MS)
                onPreview(start)
            }
            Drag.END -> {
                end = ms.coerceIn(start + MIN_LENGTH_MS, maxEnd)
                onPreview(end)
            }
            Drag.SEEK -> onSeek(ms)
            Drag.NONE -> return
        }
        repaint()
    }

    override fun getPreferredSize() = Dimension(400, BAR_HEIGHT)

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val top = LABEL_HEIGHT
            val h = TRACK_HEIGHT
            g2.color = Palette.BG
            g2.fillRoundRect(trackX, top, trackWidth, h, 8, 8)
            g2.color = Palette.LINE_2
            g2.drawRoundRect(trackX, top, trackWidth, h, 8, 8)
            // A tick for each second, so the user sees the length of a drag.
            g2.color = Palette.LINE_2
            var tick = (windowStart / 1000 + 1) * 1000
            while (tick < windowEnd) {
                val x = xOf(tick)
                g2.drawLine(x, top + h - (if (tick % 5000 == 0L) 9 else 4), x, top + h - 1)
                tick += 1000
            }
            g2.clipRect(trackX, 0, trackWidth + 1, height)
            others.forEach { other ->
                val x1 = xOf(other.first.coerceAtLeast(windowStart))
                val x2 = xOf(other.last.coerceAtMost(windowEnd))
                if (x2 > x1) {
                    g2.color = Palette.LINE_3
                    g2.fillRoundRect(x1, top + 6, x2 - x1, h - 12, 6, 6)
                }
            }
            gapItems.forEach { place ->
                val x1 = xOf(place.first.coerceAtLeast(windowStart))
                val x2 = xOf(place.last.coerceAtMost(windowEnd))
                if (x2 > x1) {
                    if (place == gapItemSelected) {
                        g2.color = Palette.YELLOW_LINE
                        g2.fillRoundRect(x1, top + 3, x2 - x1, h - 6, 6, 6)
                    }
                    g2.color = Palette.YELLOW
                    g2.drawRoundRect(x1, top + 3, x2 - x1, h - 6, 6, 6)
                }
            }
            if (hasPoint) {
                val x1 = xOf(start)
                val x2 = xOf(end)
                g2.color = Palette.LIME_GLOW
                g2.fillRect(x1, top + 1, x2 - x1, h - 1)
                g2.color = Palette.LIME
                g2.fillRoundRect(x1 - EDGE / 2, top - 2, EDGE, h + 4, 4, 4)
                g2.fillRoundRect(x2 - EDGE / 2, top - 2, EDGE, h + 4, 4, 4)
            }
            g2.clip = null
            if (hasPoint) {
                g2.font = UiKit.font(11f)
                g2.color = Palette.FG_2
                val metrics = g2.fontMetrics
                val startText = Timecode.format(start)
                val endText = Timecode.format(end)
                val length = tr("detect.review.seconds", "seconds" to String.format(Locale.ROOT, "%.1f", (end - start) / 1000.0))
                val startX = (xOf(start) - metrics.stringWidth(startText) / 2).coerceIn(0, width - metrics.stringWidth(startText))
                val endX = (xOf(end) - metrics.stringWidth(endText) / 2).coerceIn(0, width - metrics.stringWidth(endText))
                g2.drawString(startText, startX, metrics.ascent)
                // The two times can be at the same place for a short clip: then only the start shows.
                if (endX > startX + metrics.stringWidth(startText) + 8) g2.drawString(endText, endX, metrics.ascent)
                val middle = (xOf(start) + xOf(end) - metrics.stringWidth(length)) / 2
                if (xOf(end) - xOf(start) > metrics.stringWidth(length) + 24) {
                    g2.color = Palette.FG
                    g2.drawString(length, middle, top + (h + metrics.ascent) / 2 - 1)
                }
            }
            g2.clipRect(trackX, 0, trackWidth + 1, height)
            val upper = shotsTop
            val lower = upper + SHOT_TRACK + 2
            shots.forEach { shot ->
                val x1 = xOf(shot.startMs)
                g2.color = shot.color
                g2.fillRoundRect(x1, upper, (xOf(shot.untilMs) - x1 - 1).coerceAtLeast(2), SHOT_TRACK, 3, 3)
                g2.color = shot.howColor
                g2.fillRoundRect(x1, lower, (xOf(shot.trackedMs) - x1).coerceAtLeast(2), SHOT_TRACK, 3, 3)
            }
            shots.forEach { shot ->
                val color = shot.endColor ?: return@forEach
                val x = xOf(shot.endMs ?: shot.trackedMs)
                g2.color = Palette.BG
                g2.fillRect(x - 2, upper - 2, 5, 2 * SHOT_TRACK + 6)
                g2.color = color
                if (shot.predicted) {
                    // A predicted end: a broken line.
                    val part = (2 * SHOT_TRACK + 6) / 5
                    (0..2).forEach { g2.fillRect(x - 1, upper - 2 + 2 * it * part, 3, part) }
                } else {
                    g2.fillRect(x - 1, upper - 2, 3, 2 * SHOT_TRACK + 6)
                }
            }
            g2.clip = null
            if (playheadMs in windowStart..windowEnd) {
                val x = xOf(playheadMs)
                g2.color = Palette.FG
                g2.fillRect(x - 1, top - 3, 2, height - top + 2)
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val PAD = 10
        const val LABEL_HEIGHT = 18
        const val TRACK_HEIGHT = 42

        /** Below the bar: two shot tracks of this height. */
        const val SHOTS_GAP = 6
        const val SHOT_TRACK = 7
        const val BAR_HEIGHT = LABEL_HEIGHT + TRACK_HEIGHT + SHOTS_GAP + 2 * SHOT_TRACK + 6
        const val EDGE = 6
        const val GRAB = 9
        const val MIN_LENGTH_MS = 300L
    }
}
