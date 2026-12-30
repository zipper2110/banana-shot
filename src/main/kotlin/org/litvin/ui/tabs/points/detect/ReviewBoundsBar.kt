package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.shared.util.Timecode
import org.kordamp.ikonli.material2.Material2AL
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiButton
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
 *
 * The user (2026-12-17): an edge can go over the next or the previous point (the detection can split one point into
 * two). While the pointer stays at the left or the right end of the bar during a drag, the window grows on that side
 * ([growWindow]), so the edge can go far. A point that the selected point now covers shows as a gray block with a red
 * line, and a Delete button over it ([onDeleteOther]): one click deletes that point.
 */
internal class ReviewBoundsBar(
    private val onPreview: (Long) -> Unit,
    private val onCommit: (Long, Long) -> Unit,
    private val onSeek: (Long) -> Unit,
    private val onDeleteOther: (String) -> Unit = {},
) : JComponent() {
    /** A point that the selected point overlaps: its id, its number in the list, and its times. */
    data class Covered(val id: String, val number: Int, val range: LongRange)

    /**
     * Step 5, part 4: a shot of an Advanced point as a mark under the bar: the time of the hit, the color of the hitter,
     * a short [label] (the speed in km/h, or null), and a [tip] for the pointer.
     */
    data class ShotMark(val timeMs: Long, val color: java.awt.Color, val label: String?, val tip: String, val dim: Boolean = false)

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
    private var marks: List<ShotMark> = emptyList()
    private var covered: List<Covered> = emptyList()

    /** The Delete button over each covered point, in the order of [covered]. */
    private var deleteButtons: List<UiButton> = emptyList()

    private enum class Drag { NONE, START, END, SEEK }

    private var drag = Drag.NONE

    /** The x of the pointer in the last drag event: the grow timer moves the edge with it. */
    private var dragX = 0

    /** During a drag of an edge: grows the window while the pointer is at an end of the bar. */
    private val growTimer = javax.swing.Timer(GROW_TICK_MS, { growWindow() })

    /** The start and the end that the bar shows now: during a drag, the times of the drag. */
    val shownStart: Long get() = start
    val shownEnd: Long get() = end

    init {
        name = "review-bounds-bar"
        isOpaque = false
        layout = null
        val mouse = object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (!isEnabled || (!hasPoint && gapItemSelected == null)) return
                drag = (if (hasPoint) edgeAt(e.x) else Drag.NONE).takeUnless { it == Drag.NONE } ?: Drag.SEEK
                moved(e.x)
            }

            override fun mouseDragged(e: MouseEvent) = moved(e.x)

            override fun mouseReleased(e: MouseEvent) {
                val was = drag
                drag = Drag.NONE
                growTimer.stop()
                if (was == Drag.START || was == Drag.END) {
                    onCommit(start, end)
                    layoutButtons()
                }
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
        val grows = shots.isEmpty() != this.shots.isEmpty()
        this.shots = shots
        if (grows) revalidate()
        repaint()
    }

    /** Step 5, part 4: shows [marks] under the bar (the release review with an Advanced point), or no marks. */
    fun setShotMarks(marks: List<ShotMark>) {
        if (marks == this.marks) return
        val grows = marks.isEmpty() != this.marks.isEmpty()
        this.marks = marks
        if (grows) revalidate()
        repaint()
    }

    /** For tests: the shot marks under the bar. */
    internal val shotMarksForTest: List<ShotMark> get() = marks

    /**
     * The user (2026-12-18): on a small window the track is 30 % lower ([LOW_TRACK_HEIGHT]), and the video gets the
     * height. A drag of an edge works in the full height of the bar, so the edges stay easy to grab.
     */
    var low: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            revalidate()
            layoutButtons()
            repaint()
        }

    private val trackHeight: Int get() = if (low) LOW_TRACK_HEIGHT else TRACK_HEIGHT

    /** The shot under the pointer on the shot tracks. */
    override fun getToolTipText(event: MouseEvent): String? {
        if (event.y < shotsTop) return null
        if (marks.isNotEmpty()) return marks.minByOrNull { abs(xOf(it.timeMs) - event.x) }?.takeIf { abs(xOf(it.timeMs) - event.x) <= MARK_HIT }?.tip
        val ms = msAt(event.x)
        return shots.lastOrNull { ms >= it.startMs && ms <= it.untilMs }?.tip
    }

    private val shotsTop get() = LABEL_HEIGHT + trackHeight + SHOTS_GAP

    /**
     * Shows the clip from [pointStart] to [pointEnd] in the window from [windowStart] to [windowEnd]. The edges stay
     * between [minStart] and [maxEnd], the ends of the free time around the clip. Null times show an empty bar.
     * Gap items: [gapItems] are the open gap items of the run (a yellow outline with no fill, not a point), and
     * [gapItemSelected] is the row to check that is selected (a yellow band with its times and no handles). With no
     * point, a click or a drag on the bar moves the playhead.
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
        covered: List<Covered> = emptyList(),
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
        showCovered(covered)
        repaint()
    }

    /** Makes a Delete button for each covered point, when the covered points change. */
    private fun showCovered(covered: List<Covered>) {
        if (covered == this.covered) return layoutButtons()
        this.covered = covered
        deleteButtons.forEach(::remove)
        deleteButtons = covered.map { other ->
            UiButton(tr("detect.review.overlap.delete", "number" to other.number), Material2AL.DELETE_OUTLINE, UiButton.Kind.DANGER, buttonHeight = BUTTON_HEIGHT, fontSize = 11.5f, padX = 8, iconSize = 14).apply {
                name = "review-delete-overlapped-${other.number}"
                toolTipText = trUndo("detect.review.overlap.deleteTip", "number" to other.number)
                // Space plays the video, so the button does not take the focus
                isFocusable = false
                addActionListener { onDeleteOther(other.id) }
            }
        }
        deleteButtons.forEach { add(it) }
        layoutButtons()
    }

    /** Puts each Delete button in the middle of the shown part of its point, on the bar. No shown part: no button. */
    private fun layoutButtons() {
        val dragging = drag == Drag.START || drag == Drag.END
        covered.zip(deleteButtons).forEach { (other, button) ->
            val from = maxOf(other.range.first, windowStart)
            val to = minOf(other.range.last, windowEnd)
            button.isVisible = !dragging && to > from
            if (!button.isVisible) return@forEach
            val size = button.preferredSize
            val x = ((xOf(from) + xOf(to) - size.width) / 2).coerceIn(trackX, (trackX + trackWidth - size.width).coerceAtLeast(trackX))
            button.setBounds(x, LABEL_HEIGHT + (trackHeight - BUTTON_HEIGHT) / 2, size.width, BUTTON_HEIGHT)
        }
    }

    override fun doLayout() = layoutButtons()

    /** For tests: the Delete buttons over the covered points. */
    internal val deleteButtonsForTest: List<UiButton> get() = deleteButtons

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
        dragX = x
        if (drag == Drag.START || drag == Drag.END) layoutButtons()
        if ((drag == Drag.START || drag == Drag.END) && atEnd(x) != 0) growTimer.start() else growTimer.stop()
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

    /** -1 when [x] is at the left end of the bar, 1 at the right end, else 0. */
    private fun atEnd(x: Int): Int = when {
        x <= trackX + GROW_ZONE -> -1
        x >= trackX + trackWidth - GROW_ZONE -> 1
        else -> 0
    }

    /** One step of the window growth: the side of the pointer grows (not past [minStart] or [maxEnd]), and the edge follows. */
    internal fun growWindow() {
        if (drag != Drag.START && drag != Drag.END) return growTimer.stop()
        when (atEnd(dragX)) {
            -1 -> windowStart = (windowStart - GROW_STEP_MS).coerceAtLeast(minOf(minStart, windowStart))
            1 -> windowEnd = (windowEnd + GROW_STEP_MS).coerceAtMost(maxOf(maxEnd, windowEnd))
            else -> return growTimer.stop()
        }
        moved(dragX)
    }

    /** For tests: a drag of an edge, as the mouse does it. */
    internal fun dragForTest(fromX: Int, toX: Int, grows: Int = 0, release: Boolean = true) {
        val frame = this
        val y = LABEL_HEIGHT + trackHeight / 2
        fun event(id: Int, x: Int) = MouseEvent(frame, id, 0L, 0, x, y, x, y, 1, false, MouseEvent.BUTTON1)
        mouseListeners.forEach { it.mousePressed(event(MouseEvent.MOUSE_PRESSED, fromX)) }
        mouseMotionListeners.forEach { it.mouseDragged(event(MouseEvent.MOUSE_DRAGGED, toX)) }
        repeat(grows) { growWindow() }
        if (release) mouseListeners.forEach { it.mouseReleased(event(MouseEvent.MOUSE_RELEASED, toX)) }
    }

    /** For tests: the x of a time on the bar now. */
    internal fun xForTest(ms: Long): Int = xOf(ms)

    /** For tests: the window that the bar shows now. */
    internal val windowForTest: LongRange get() = windowStart..windowEnd

    /** No shots (the release review): no shot tracks, only the room for the edges below the track. */
    override fun getPreferredSize() =
        Dimension(400, LABEL_HEIGHT + trackHeight + when {
            shots.isNotEmpty() -> SHOTS_GAP + 2 * SHOT_TRACK + 6
            marks.isNotEmpty() -> SHOTS_GAP + MARKS_ROOM
            else -> BOTTOM_ROOM
        })

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val top = LABEL_HEIGHT
            val h = trackHeight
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
            // The points that the selected point covers: over the lime, so the user sees them, with a red line
            covered.forEach { other ->
                val x1 = xOf(other.range.first.coerceAtLeast(windowStart))
                val x2 = xOf(other.range.last.coerceAtMost(windowEnd))
                if (x2 > x1) {
                    g2.color = Palette.LINE_3
                    g2.fillRoundRect(x1, top + 6, x2 - x1, h - 12, 6, 6)
                    g2.color = Palette.RED
                    g2.drawRoundRect(x1, top + 6, x2 - x1, h - 12, 6, 6)
                }
            }
            g2.clip = null
            // The times and the length of the point, or of the row to check
            val shown = if (hasPoint) start..end else gapItemSelected
            if (shown != null) {
                val start = shown.first
                val end = shown.last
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
            // Step 5, part 4: a tick for each shot in the hitter color, with the speed under it when it has room
            g2.font = UiKit.font(10.5f, UiKit.Weight.SEMIBOLD)
            val metrics = g2.fontMetrics
            var labelEnd = Int.MIN_VALUE
            val solid = g2.composite
            marks.forEach { mark ->
                val x = xOf(mark.timeMs)
                g2.color = mark.color
                // The manager (2026-12-30): a hit that does not count for the winner shows dimmed
                g2.composite = if (mark.dim) java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, DIM_ALPHA) else solid
                g2.fillRoundRect(x - 2, upper - 3, 4, MARK_TICK, 2, 2)
                val label = mark.label ?: return@forEach
                val textX = x - metrics.stringWidth(label) / 2
                if (textX <= labelEnd + 3) return@forEach
                g2.drawString(label, textX, upper - 3 + MARK_TICK + metrics.ascent)
                labelEnd = textX + metrics.stringWidth(label)
            }
            g2.composite = solid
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
        const val LOW_TRACK_HEIGHT = 29

        /** Below the track with no shots: the edges go 2 px over the track. */
        const val BOTTOM_ROOM = 4

        /** Below the bar: two shot tracks of this height. */
        const val SHOTS_GAP = 6
        const val SHOT_TRACK = 7

        /** The opacity of a shot mark that does not count for the winner ([ShotMark.dim]). */
        private const val DIM_ALPHA = 0.35f

        /** Step 5, part 4: the room under the bar for the shot marks: a tick and a line of 10.5 pt text. */
        const val MARKS_ROOM = 22
        const val MARK_TICK = 7

        /** The tip of a mark shows within this distance of the pointer (px). */
        const val MARK_HIT = 6
        const val EDGE = 6
        const val GRAB = 9
        const val MIN_LENGTH_MS = 300L
        const val BUTTON_HEIGHT = 24

        /** The drag grows the window when the pointer is this near to an end of the bar: a step of time each tick. */
        const val GROW_ZONE = 12
        const val GROW_TICK_MS = 40
        const val GROW_STEP_MS = 250L
    }
}
