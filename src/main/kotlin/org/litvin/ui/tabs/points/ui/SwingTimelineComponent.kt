package org.litvin.ui.tabs.points.ui

import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.points.CommentV1
import org.litvin.points.PointV1
import org.litvin.adjustments.TrimRange
import org.litvin.points.ReplayTimeline
import org.litvin.shared.util.Timecode
import org.litvin.ui.commons.Html
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Point
import java.awt.Rectangle
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseMotionAdapter
import java.awt.event.MouseWheelEvent
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.SwingUtilities
import javax.swing.ToolTipManager
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit

internal data class CommentMarkerLayout(
    val id: Int,
    val startMs: Long,
    val lineX: Int,
    val boxBounds: Rectangle,
    val lane: Int,
    val lineTop: Int,
    val lineBottom: Int,
)

/**
 * Three-track editor timeline for VIDEO, MARKS, and source-pinned COMMENTS.
 * A label column on the left names the tracks and shows the counts; the tracks start after it.
 * The MARKS track paints favorites yellow, draws an outline around the selected point, and shows
 * a pending point as a hatched range from its start to the playhead.
 * For a project of several video files (B-49), the VIDEO track shows one block for each file with its number and
 * name. The ruler shows the start time of each file, and a dashed line goes down through the tracks.
 *
 * The timeline can zoom and scroll (a [TimelineView] on the play time). Ctrl + wheel (Cmd + wheel on macOS) zooms at
 * the pointer. The wheel and Shift + wheel (also a horizontal swipe on a trackpad) scroll. Three buttons in the label
 * column zoom out, zoom in, and show the whole timeline. A thin scroll bar at the bottom shows the view and moves it.
 * The ruler ticks adapt to the zoom. During play, the view follows the playhead. All x positions, the paint, and the
 * hit tests use the view, and the paint and the hit tests use only the items in the view.
 */
class SwingTimelineComponent(
    private val timeProvider: () -> Long,
    private val durationProvider: () -> Long,
    private val pointsProvider: () -> List<PointV1>,
    private val onSeekRequested: (Long) -> Unit,
    private val commentsProvider: () -> List<CommentV1> = { emptyList() },
    private val onCommentSelected: (Int) -> Unit = {},
    /** Called for each drag step. It must be fast. The release calls [onSeekRequested] for the exact frame. */
    private val onScrubRequested: (Long) -> Unit = onSeekRequested,
    private val selectedPointIdProvider: () -> String? = { null },
    private val pendingStartProvider: () -> Long? = { null },
    /** The winner color of a scored point. Null keeps the normal color. */
    private val winnerColorProvider: (pointId: String) -> java.awt.Color? = { null },
    /** True for a fault clip and a let clip in advanced mode (B-68). The track shows them dimmed. */
    private val dimmedProvider: (pointId: String) -> Boolean = { false },
    /** The play time of the replay that plays now, or null outside a replay. The playhead is in the block then. */
    private val replayPlayheadProvider: () -> Long? = { null },
    /** A click on a replay block (B-50 T5). */
    private val onReplaySelected: (pointId: String, replayIndex: Int) -> Unit = { _, _ -> },
    /** The trim for a source of the given length (B-62), or null. The timeline shows only the trimmed part. */
    private val trimProvider: (sourceTotalMs: Long) -> TrimRange? = { null },
    /** The video files of a project of several files (B-49). Empty for one file. */
    private val filesProvider: () -> List<TimelineFile> = { emptyList() },
    /** Called after each zoom or scroll of the user. */
    private val onZoomUsed: () -> Unit = {},
) : JComponent() {

    private val gutterBg get() = Palette.INSET
    private val rowLine get() = Palette.ROW_LINE
    private val tickColor get() = Palette.LINE_3
    private val defaultCommentColor get() = Palette.YELLOW
    private val tagText get() = Palette.ON_LIGHT
    private val tickFont = UiKit.font(10.5f)
    private val fileFont = UiKit.font(11f)
    private val tagFont = UiKit.font(10.5f, UiKit.Weight.BOLD)
    private val videoIcon: Icon = UiKit.icon(Material2MZ.MOVIE, ICON_SIZE, Palette.FG_3)
    private val marksIcon: Icon = UiKit.icon(Material2AL.FLAG, ICON_SIZE, Palette.FG_3)
    private val commentsIcon: Icon = UiKit.icon(Material2AL.CHAT_BUBBLE_OUTLINE, ICON_SIZE, Palette.FG_3)
    private val zoomIcons: Map<Pair<ZoomButton, Boolean>, Icon> = ZoomButton.entries.flatMap { button ->
        listOf(true, false).map { enabled ->
            (button to enabled) to UiKit.icon(button.ikon, ZOOM_ICON_SIZE, if (enabled) Palette.FG_2 else Palette.LINE_5)
        }
    }.toMap()
    private val minTickSpacing: Double = UiKit.textWidth("00:00:00.0", tickFont) + 3.0 * LABEL_SPACE + 8.0
    private var lastKnownLaneCount = -1
    private var pressPoint: Point? = null

    /** The zoom and the scroll. */
    private val view = TimelineView()

    /** The playhead (play time) and the selected point of the last paint. The view follows them when they change. */
    private var lastPlayheadMs: Long? = null
    private var lastSelectedId: String? = null

    /** After the user moves the view away from the playhead, the view does not follow the play until this time. */
    private var followPausedUntilMs = 0L
    private var hoveredButton: ZoomButton? = null

    /** The grab point on the thumb of the scroll bar while the user drags it, in pixels from the left of the thumb. */
    private var barGrabPx: Int? = null

    /** The zoom buttons in the label column, on the row of the ruler. */
    private enum class ZoomButton(val ikon: org.kordamp.ikonli.Ikon, val textKey: String, val keyName: String) {
        OUT(Material2MZ.ZOOM_OUT, "timeline.zoomOut", "-"),
        IN(Material2MZ.ZOOM_IN, "timeline.zoomIn", "+"),
        FIT(Material2MZ.ZOOM_OUT_MAP, "timeline.zoomFit", "0"),
    }

    /** The drag position while the user drags the playhead. Null when no drag occurs. */
    var scrubTimeMs: Long? = null
        private set

    init {
        isOpaque = true
        background = Palette.PANEL
        ToolTipManager.sharedInstance().registerComponent(this)
        addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) = handlePress(event)
            override fun mouseReleased(event: MouseEvent) = handleRelease()
            override fun mouseExited(event: MouseEvent) {
                updateCursor(null)
                updateHover(null)
            }
        })
        addMouseMotionListener(object : MouseMotionAdapter() {
            override fun mouseMoved(event: MouseEvent) {
                updateCursor(event.point)
                updateHover(event.point)
            }
            override fun mouseDragged(event: MouseEvent) = handleDrag(event)
        })
        addMouseWheelListener { event -> handleWheel(event) }
        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(event: ComponentEvent) {
                val laneCount = commentLaneCount()
                if (laneCount != lastKnownLaneCount) {
                    lastKnownLaneCount = laneCount
                    revalidate()
                }
            }
        })
    }

    /** Shows the name of a zoom button, or the comment time and text when the pointer is over a comment marker. */
    override fun getToolTipText(event: MouseEvent): String? {
        zoomButtonAt(event.point)?.let { return zoomTooltip(it) }
        val layout = commentMarkerAt(event.point) ?: return null
        val comment = commentsProvider().firstOrNull { it.id == layout.id } ?: return null
        val header = "#${comment.id} · ${Timecode.format(comment.startMs.toLong())}"
        return Html.wrappedTooltip(header + "\n" + comment.text)
    }

    private fun handlePress(event: MouseEvent) {
        if (event.x < GUTTER) {
            zoomButtonAt(event.point)?.let(::pressZoomButton)
            return
        }
        if (event.y >= scrollBarTop()) {
            pressScrollBar(event.x)
            return
        }
        pressPoint = event.point
        val comment = commentMarkerAt(event.point)
        if (comment != null) {
            onCommentSelected(comment.id)
            onSeekRequested(comment.startMs)
            return
        }

        val block = replayBlockAt(event.point)
        if (block != null) {
            pressPoint = null
            onReplaySelected(block.pointId, block.replayIndex)
            return
        }

        val mark = markAt(event.point)
        if (mark != null) {
            onSeekRequested(mark.startMs.toLong())
            return
        }
        scrubTo(event.x)
    }

    /** A drag moves the playhead. A drag that starts on a comment or a mark starts after a small movement. */
    private fun handleDrag(event: MouseEvent) {
        barGrabPx?.let { grab ->
            dragScrollBar(event.x, grab)
            return
        }
        val start = pressPoint ?: return
        if (scrubTimeMs == null && start.distance(event.point) < DRAG_THRESHOLD_PX) return
        scrubTo(event.x)
    }

    private fun handleRelease() {
        if (barGrabPx != null) {
            barGrabPx = null
            repaint()
        }
        pressPoint = null
        val target = scrubTimeMs ?: return
        scrubTimeMs = null
        onSeekRequested(target)
        repaint()
    }

    private fun scrubTo(x: Int) {
        val target = timeAtX(x)
        if (target == scrubTimeMs) return
        scrubTimeMs = target
        onScrubRequested(target)
        repaint()
    }

    private fun lanesWidth(): Int = (width - GUTTER).coerceAtLeast(1)

    /** The scale of the last call, while the points and the duration stay the same. */
    private var cachedScale: TimelineScale? = null
    private var cachedPoints: List<PointV1>? = null

    /** The scale with the current view. A new video (another length) starts with the fit view. */
    private fun scale(points: List<PointV1> = pointsProvider()): TimelineScale {
        val total = max(1L, durationProvider())
        val trim = trimProvider(total)
        val scale = cachedScale?.takeIf { cachedPoints === points && it.sourceTotalMs == total && it.trim == trim }
            ?: TimelineScale(ReplayTimeline(points), total, trim).also {
                if (cachedScale?.sourceTotalMs != total) view.fit()
                cachedScale = it
                cachedPoints = points
            }
        scale.show(view.offsetMs(scale.playTotalMs), view.spanMs(scale.playTotalMs))
        return scale
    }

    /** Runs [block] with the fit view on [scale], then sets the view again. */
    private fun <T> atFit(scale: TimelineScale, block: () -> T): T {
        val offset = scale.viewStartMs - scale.firstPlayMs
        val span = scale.viewSpanMs
        scale.show(0, scale.playTotalMs)
        try {
            return block()
        } finally {
            scale.show(offset, span)
        }
    }

    /** The play time of the playhead: the drag position, the time in a replay, or the time of the video. */
    private fun playheadPlayMs(scale: TimelineScale): Long {
        val scrub = scrubTimeMs
        if (scrub == null) replayPlayheadProvider()?.let { return it }
        return scale.playAt((scrub ?: timeProvider()).coerceIn(scale.sourceStartMs, scale.sourceEndMs))
    }

    /** The points that have a part in the view. */
    private fun visiblePoints(points: List<PointV1>, scale: TimelineScale): List<PointV1> {
        val from = scale.viewSourceStartMs
        val to = scale.viewSourceEndMs
        return points.filter { it.endMs >= from && it.startMs <= to }
    }

    private fun visibleBlocks(scale: TimelineScale): List<TimelineScale.Block> =
        scale.blocks.filter { it.endMs >= scale.viewStartMs && it.startMs <= scale.viewEndMs }

    // ---- Zoom and scroll ----

    private fun isZoomEnabled(button: ZoomButton, totalMs: Long): Boolean = when (button) {
        ZoomButton.IN -> !view.isMaxZoom(totalMs)
        ZoomButton.OUT, ZoomButton.FIT -> !view.isFit(totalMs)
    }

    private fun zoomButtonBounds(button: ZoomButton): Rectangle =
        Rectangle(ZOOM_BUTTONS_LEFT + button.ordinal * (ZOOM_BUTTON + ZOOM_BUTTON_GAP), TOP_BORDER + (RULER_HEIGHT - ZOOM_BUTTON) / 2, ZOOM_BUTTON, ZOOM_BUTTON)

    private fun zoomButtonAt(point: Point): ZoomButton? = ZoomButton.entries.firstOrNull { zoomButtonBounds(it).contains(point) }

    private fun zoomTooltip(button: ZoomButton): String {
        val wheel = tr("timeline.wheel")
        val withKey = if (isMac) "key.withCmd" else "key.withCtrl"
        val title = tr(button.textKey, "key" to tr(withKey, "key" to button.keyName))
        return Html.wrappedTooltip(title + "\n" + tr("timeline.zoomHint", "zoom" to tr(withKey, "key" to wheel), "scroll" to wheel))
    }

    /** The zoom keys (see [TimelineZoomKeys]) do the same as the zoom buttons. */
    fun zoomIn() = pressZoomButton(ZoomButton.IN)

    fun zoomOut() = pressZoomButton(ZoomButton.OUT)

    fun zoomToFit() = pressZoomButton(ZoomButton.FIT)

    /** A zoom button zooms at the playhead when it is in the view, else at the center of the view. */
    private fun pressZoomButton(button: ZoomButton) {
        val scale = scale()
        val total = scale.playTotalMs
        if (!isZoomEnabled(button, total)) return
        val playhead = playheadPlayMs(scale)
        val anchor = if (playhead in scale.viewStartMs..scale.viewEndMs) (playhead - scale.viewStartMs).toDouble() / scale.viewSpanMs else 0.5
        val changed = when (button) {
            ZoomButton.IN -> view.zoomAt(TimelineView.BUTTON_ZOOM, anchor, total)
            ZoomButton.OUT -> view.zoomAt(1 / TimelineView.BUTTON_ZOOM, anchor, total)
            ZoomButton.FIT -> view.fit()
        }
        if (changed) userChangedView()
    }

    /**
     * Ctrl + wheel (Cmd + wheel on macOS) zooms at the pointer. The wheel and Shift + wheel scroll: Java gives a
     * horizontal swipe on a trackpad as Shift + wheel. In the fit view, the wheel goes to the parent, as before.
     */
    private fun handleWheel(event: MouseWheelEvent) {
        val scale = scale()
        val total = scale.playTotalMs
        val rotation = event.preciseWheelRotation
        val zoomKey = event.isControlDown || event.isMetaDown
        val changed = if (zoomKey) {
            view.zoomAt(TimelineView.WHEEL_ZOOM.pow(-rotation), (event.x - GUTTER).toDouble() / lanesWidth(), total)
        } else {
            view.scrollBy((rotation * TimelineView.WHEEL_SCROLL * view.spanMs(total)).roundToLong(), total)
        }
        when {
            changed -> userChangedView()
            !zoomKey && view.isFit(total) -> parent?.let { it.dispatchEvent(SwingUtilities.convertMouseEvent(this, event, it)) }
        }
    }

    /** After a zoom or a scroll that hides the playhead, the view does not follow the play for a short time. */
    private fun userChangedView() {
        val scale = scale()
        val playhead = playheadPlayMs(scale)
        if (playhead !in scale.viewStartMs..scale.viewEndMs) followPausedUntilMs = System.currentTimeMillis() + FOLLOW_PAUSE_MS
        repaint()
        onZoomUsed()
    }

    /** Zooms by [factor] (more than 1 zooms in) at the pointer x [x], as Cmd + wheel does. The trackpad pinch on macOS. */
    internal fun zoomAtX(factor: Double, x: Int) {
        if (view.zoomAt(factor, (x - GUTTER).toDouble() / lanesWidth(), scale().playTotalMs)) userChangedView()
    }

    init {
        MacTrackpadZoom.install(this, ::zoomAtX)
    }

    /** The area of the three zoom buttons, in the coordinates of this component. The zoom hint points at it. */
    fun zoomButtonsArea(): Rectangle = ZoomButton.entries.map(::zoomButtonBounds).reduce(Rectangle::union)

    /**
     * Keeps the playhead and the selected point in the view. When the playhead moves out of the view, a small step
     * forward (play) pages the view, and a jump (a seek) brings the playhead to the center. A new selected point
     * out of the view comes to the center. Returns true when the view changed.
     */
    private fun follow(scale: TimelineScale, points: List<PointV1>): Boolean {
        val total = scale.playTotalMs
        val playhead = playheadPlayMs(scale)
        val previous = lastPlayheadMs
        lastPlayheadMs = playhead
        val selectedId = selectedPointIdProvider()
        val selectionChanged = selectedId != lastSelectedId
        lastSelectedId = selectedId
        if (view.isFit(total) || scrubTimeMs != null) return false
        var changed = false
        val at = playhead - scale.firstPlayMs
        if (previous != null && playhead != previous && !view.shows(at, at, total)) {
            val step = playhead - previous
            changed = when {
                step !in 1..FOLLOW_STEP_MS -> view.reveal(at, at, total)
                System.currentTimeMillis() >= followPausedUntilMs -> view.pageTo(at, total)
                else -> false
            }
        }
        if (selectionChanged && selectedId != null) {
            points.firstOrNull { it.id == selectedId }?.let { point ->
                val from = scale.playAt(point.startMs.toLong()) - scale.firstPlayMs
                val to = scale.playAt(point.endMs.toLong()) - scale.firstPlayMs
                changed = view.reveal(from, to, total) || changed
            }
        }
        return changed
    }

    private fun scrollBarTop(): Int = height - SCROLL_BAR_HEIGHT

    /** The thumb of the scroll bar, or null in the fit view. */
    private fun thumbBounds(scale: TimelineScale): Rectangle? {
        val total = scale.playTotalMs
        if (view.isFit(total)) return null
        val lanes = lanesWidth()
        val thumbWidth = max(MIN_THUMB_PX, (view.spanMs(total).toDouble() / total * lanes).roundToInt()).coerceAtMost(lanes)
        val maxOffset = max(1L, total - view.spanMs(total))
        val x = GUTTER + (view.offsetMs(total).toDouble() / maxOffset * (lanes - thumbWidth)).roundToInt()
        return Rectangle(x, scrollBarTop() + 2, thumbWidth, SCROLL_BAR_HEIGHT - 4)
    }

    /** The x on the scroll bar of the play time [playMs]. The times in the view are on the thumb. */
    private fun barXAt(playMs: Long, scale: TimelineScale, thumb: Rectangle): Int {
        val lanesEnd = GUTTER + lanesWidth()
        return when {
            playMs < scale.viewStartMs -> GUTTER + ((playMs - scale.firstPlayMs).toDouble() / max(1L, scale.viewStartMs - scale.firstPlayMs) * (thumb.x - GUTTER)).toInt()
            playMs > scale.viewEndMs -> thumb.x + thumb.width + ((playMs - scale.viewEndMs).toDouble() / max(1L, scale.lastPlayMs - scale.viewEndMs) * (lanesEnd - thumb.x - thumb.width)).toInt()
            else -> thumb.x + ((playMs - scale.viewStartMs).toDouble() / scale.viewSpanMs * thumb.width).toInt()
        }
    }

    /** A press on the thumb grabs it. A press next to the thumb moves the thumb there, and then grabs it. */
    private fun pressScrollBar(x: Int) {
        val thumb = thumbBounds(scale()) ?: return
        val grab = if (x >= thumb.x && x < thumb.x + thumb.width) x - thumb.x else thumb.width / 2
        barGrabPx = grab
        dragScrollBar(x, grab)
        repaint()
    }

    private fun dragScrollBar(x: Int, grab: Int) {
        val scale = scale()
        val total = scale.playTotalMs
        val thumb = thumbBounds(scale) ?: return
        val free = max(1, lanesWidth() - thumb.width)
        val offset = ((x - grab - GUTTER).toDouble() / free * (total - view.spanMs(total))).roundToLong()
        if (view.scrollTo(offset, total)) userChangedView()
    }

    private fun updateHover(point: Point?) {
        val next = point?.let(::zoomButtonAt)
        if (next == hoveredButton) return
        hoveredButton = next
        repaint(0, 0, GUTTER, TOP_BORDER + RULER_HEIGHT)
    }

    private fun timeAtX(x: Int): Long = scale().let { it.sourceAt(it.playAtX(x, GUTTER, lanesWidth())) }

    /** The x of the source time [ms]. */
    private fun xAt(ms: Long, scale: TimelineScale): Int = scale.xAtSource(ms, GUTTER, lanesWidth())

    private fun blockBounds(block: TimelineScale.Block, scale: TimelineScale): Rectangle {
        val x1 = scale.xAtPlay(block.startMs, GUTTER, lanesWidth())
        val x2 = scale.xAtPlay(block.endMs, GUTTER, lanesWidth())
        return Rectangle(x1, videoTrackTop() + 2, max(MIN_BLOCK_PX, x2 - x1), TRACK_HEIGHT - 4)
    }

    private fun replayBlockAt(point: Point): TimelineScale.Block? {
        val scale = scale()
        // A narrow block gets a wider hit area.
        return visibleBlocks(scale).firstOrNull { block ->
            val box = blockBounds(block, scale)
            point.y in box.y until box.y + box.height && point.x in box.x - 2..box.x + box.width + 1
        }
    }

    private fun commentMarkerAt(point: Point): CommentMarkerLayout? =
        commentMarkerLayouts().firstOrNull { it.boxBounds.contains(point) }

    private fun markAt(point: Point): PointV1? {
        val markRect = Rectangle(GUTTER, marksTrackTop(), lanesWidth(), TRACK_HEIGHT)
        if (!markRect.contains(point)) return null
        val scale = scale()
        val points = visiblePoints(pointsProvider(), scale)
        fun hits(mark: PointV1) = TimelineMarks.hits(
            point.x, xAt(mark.startMs.toLong(), scale), xAt(mark.endMs.toLong(), scale), TimelineMarks.isZeroLength(mark),
        )
        // A thin mark of zero length comes first, so that a clip next to it does not hide it.
        return points.firstOrNull { TimelineMarks.isZeroLength(it) && hits(it) } ?: points.firstOrNull(::hits)
    }

    /** Hand over the discrete targets (zoom buttons, comment labels, marks), crosshair over the scrubbable rest. */
    private fun cursorFor(point: Point?): Cursor = when {
        point == null -> Cursor.getDefaultCursor()
        point.x < GUTTER ->
            if (zoomButtonAt(point)?.let { isZoomEnabled(it, scale().playTotalMs) } == true) Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            else Cursor.getDefaultCursor()
        point.y >= scrollBarTop() -> Cursor.getDefaultCursor()
        commentMarkerAt(point) != null || markAt(point) != null || replayBlockAt(point) != null -> Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        else -> Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR)
    }

    private fun updateCursor(point: Point?) {
        val next = cursorFor(point)
        if (cursor != next) cursor = next
    }

    private fun videoTrackTop(): Int = TOP_BORDER + RULER_HEIGHT
    private fun marksTrackTop(): Int = videoTrackTop() + TRACK_HEIGHT
    private fun commentsTrackTop(): Int = marksTrackTop() + TRACK_HEIGHT

    private fun commentTrackHeight(laneCount: Int): Int = max(TRACK_HEIGHT, laneCount * TAG_LANE + 5)

    override fun paintComponent(graphics: Graphics) {
        val g = UiKit.smooth(graphics)
        try {
            paintTimeline(g)
        } finally {
            g.dispose()
        }
    }

    private fun paintTimeline(g: Graphics2D) {
        g.color = Palette.PANEL
        g.fillRect(0, 0, width, height)
        g.color = Palette.LINE
        g.fillRect(0, 0, width, TOP_BORDER)

        val points = pointsProvider()
        val comments = commentsProvider()
        var scale = scale(points)
        if (follow(scale, points)) scale = scale(points)
        val track = commentTrack(comments, scale)

        paintGutter(g, points.size, comments.size, commentTrackHeight(track.laneCount))
        paintZoomButtons(g, scale.playTotalMs)
        // With a trim or a zoom, the points outside the view are out of the lanes. The clip keeps them out of the gutter.
        g.clipRect(GUTTER, 0, lanesWidth(), height)
        paintRuler(g, scale)
        paintFileBoundaryLines(g, scale)
        paintVideoTrack(g, scale)
        paintMarksTrack(g, visiblePoints(points, scale), scale)
        paintCommentsTrack(g, comments, track.layouts, commentTrackHeight(track.laneCount))
        val playhead = playheadPlayMs(scale)
        paintScrollBar(g, scale, playhead)
        paintPlayhead(g, scale.xAtPlay(playhead, GUTTER, lanesWidth()))
    }

    private fun paintZoomButtons(g: Graphics2D, totalMs: Long) {
        ZoomButton.entries.forEach { button ->
            val box = zoomButtonBounds(button)
            val enabled = isZoomEnabled(button, totalMs)
            if (enabled && button == hoveredButton) {
                g.color = Palette.HIGHLIGHT_2
                g.fill(RoundRectangle2D.Double(box.x.toDouble(), box.y.toDouble(), box.width.toDouble(), box.height.toDouble(), 4.0, 4.0))
            }
            val icon = zoomIcons.getValue(button to enabled)
            icon.paintIcon(this, g, box.x + (box.width - icon.iconWidth) / 2, box.y + (box.height - icon.iconHeight) / 2)
        }
    }

    /** The thin scroll bar at the bottom. It shows the view as the thumb, and the playhead as a red line. */
    private fun paintScrollBar(g: Graphics2D, scale: TimelineScale, playheadMs: Long) {
        val thumb = thumbBounds(scale) ?: return
        g.color = gutterBg
        g.fillRect(GUTTER, scrollBarTop(), lanesWidth(), SCROLL_BAR_HEIGHT)
        g.color = if (barGrabPx != null) Palette.LINE_6 else Palette.LINE_5
        g.fill(RoundRectangle2D.Double(thumb.x.toDouble(), thumb.y.toDouble(), thumb.width.toDouble(), thumb.height.toDouble(), thumb.height.toDouble(), thumb.height.toDouble()))
        g.color = Palette.PLAYHEAD
        g.fillRect(barXAt(playheadMs, scale, thumb) - 1, scrollBarTop() + 1, 2, SCROLL_BAR_HEIGHT - 2)
    }

    private fun paintGutter(g: Graphics2D, markCount: Int, commentCount: Int, commentHeight: Int) {
        g.color = gutterBg
        g.fillRect(0, TOP_BORDER, GUTTER, height - TOP_BORDER)
        g.color = Palette.LINE
        g.fillRect(GUTTER - 1, TOP_BORDER, 1, height - TOP_BORDER)
        g.color = rowLine
        listOf(videoTrackTop(), marksTrackTop(), commentsTrackTop()).forEach { g.fillRect(0, it, GUTTER - 1, 1) }

        fun label(icon: Icon, text: String, count: String, top: Int, rowHeight: Int) {
            icon.paintIcon(this, g, GUTTER_PAD, top + (rowHeight - icon.iconHeight) / 2)
            UiKit.drawText(g, text, gutterFont, Palette.FG_2, (GUTTER_PAD + icon.iconWidth + LABEL_GAP).toFloat(), top.toFloat(), rowHeight.toFloat())
            if (count.isNotEmpty()) {
                val x = GUTTER - 1 - GUTTER_PAD - UiKit.textWidth(count, countFont)
                UiKit.drawText(g, count, countFont, Palette.FG_3, x, top.toFloat(), rowHeight.toFloat())
            }
        }
        label(videoIcon, DisplayFormats.upper(tr("timeline.video")), "", videoTrackTop(), TRACK_HEIGHT)
        label(marksIcon, DisplayFormats.upper(tr("timeline.marks")), markCount.toString(), marksTrackTop(), TRACK_HEIGHT)
        label(commentsIcon, DisplayFormats.upper(tr("timeline.comments")), if (commentCount > 0) commentCount.toString() else "", commentsTrackTop(), commentHeight)
    }

    /**
     * The ruler shows source times. Its ticks skip over the replay blocks (B-50, ruler option A). With a trim, the
     * ticks go from the trim start to the trim end (B-62). The step of the ticks adapts to the zoom: the step is a
     * round time (1 s, 5 s, 1 min, 15 min, ...), and the labels do not touch.
     */
    private fun paintRuler(g: Graphics2D, scale: TimelineScale) {
        val top = TOP_BORDER
        val lanes = lanesWidth()
        g.color = gutterBg
        g.fillRect(GUTTER, top, lanes, RULER_HEIGHT)
        g.color = Palette.LINE
        g.fillRect(GUTTER, top + RULER_HEIGHT - 1, lanes, 1)
        // The start times of the files (B-49) have priority. A tick label that touches one of them is not drawn.
        val boundaryLabels = fileBoundaries(scale).map { (ms, x) -> rulerLabel(Timecode.format(ms), x) }
        val step = TimelineTicks.step(scale.viewSpanMs.toDouble() / lanes, minTickSpacing)
        var previous: RulerLabel? = null
        for (tickMs in TimelineTicks.ticks(scale.viewSourceStartMs, scale.viewSourceEndMs, step)) {
            val x = xAt(tickMs, scale)
            g.color = tickColor
            g.fillRect(min(x, width - 1), top, 1, RULER_HEIGHT - 1)
            val label = rulerLabel(Timecode.format(tickMs), x)
            // A label at the right end goes left of its tick. It must not touch the label before it.
            if (boundaryLabels.any { it.overlaps(label) } || previous?.overlaps(label) == true) continue
            UiKit.drawText(g, label.text, tickFont, Palette.FG_3, label.x, top.toFloat(), RULER_HEIGHT - 1f)
            previous = label
        }
        boundaryLabels.forEach { label ->
            g.color = Palette.FG_2
            g.fillRect(label.tickX, top, 1, RULER_HEIGHT - 1)
            UiKit.drawText(g, label.text, tickFont, Palette.FG_2, label.x, top.toFloat(), RULER_HEIGHT - 1f)
        }
    }

    /** A text on the ruler right of the tick at [tickX], or left of it when the text does not fit before the end. */
    private data class RulerLabel(val text: String, val tickX: Int, val x: Float, val width: Float) {
        fun overlaps(other: RulerLabel): Boolean =
            x < other.x + other.width + LABEL_SPACE && other.x < x + width + LABEL_SPACE
    }

    private fun rulerLabel(text: String, tickX: Int): RulerLabel {
        val textWidth = UiKit.textWidth(text, tickFont)
        val right = tickX + 4f
        val x = if (right + textWidth > GUTTER + lanesWidth()) tickX - 4 - textWidth else right
        return RulerLabel(text, tickX, x, textWidth)
    }

    /** The start time and the x of each file boundary in the view (B-49). The start of the first file is not one. */
    private fun fileBoundaries(scale: TimelineScale): List<Pair<Long, Int>> {
        val from = scale.viewSourceStartMs
        val to = scale.viewSourceEndMs
        return filesProvider().drop(1).map { it.startMs }
            .filter { it > scale.sourceStartMs && it < scale.sourceEndMs && it in from..to }
            .map { it to xAt(it, scale) }
    }

    /** A dashed line at each file boundary, from the ruler down through all tracks (B-49). */
    private fun paintFileBoundaryLines(g: Graphics2D, scale: TimelineScale) {
        val boundaries = fileBoundaries(scale)
        if (boundaries.isEmpty()) return
        val old = g.stroke
        g.color = Palette.FG_3
        g.stroke = BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(3f, 3f), 0f)
        boundaries.forEach { (_, x) -> g.drawLine(x, videoTrackTop(), x, scrollBarTop()) }
        g.stroke = old
    }

    /**
     * The source video in blue, with a gap for each replay block. Each replay is a lime block in the gap.
     * A project of several files (B-49) shows a block for each file in place of the blue line.
     */
    private fun paintVideoTrack(g: Graphics2D, scale: TimelineScale) {
        val top = videoTrackTop()
        val fileBlocks = fileBlocks(scale)
        if (fileBlocks.isEmpty()) {
            videoRanges(scale).forEach { (x1, x2) -> paintVideoRange(g, x1, x2, top) }
        } else {
            fileBlocks.forEach { paintFileBlock(g, it) }
        }
        visibleBlocks(scale).forEach { block -> paintReplayBlock(g, blockBounds(block, scale)) }
    }

    /**
     * The x ranges of the source video between the replay blocks, in the view. A range that goes out of the view ends
     * [EDGE_PAD] px after the edge, so that the clip hides its round end.
     */
    private fun videoRanges(scale: TimelineScale): List<Pair<Int, Int>> {
        val lanes = lanesWidth()
        val low = GUTTER - EDGE_PAD
        val high = GUTTER + lanes + EDGE_PAD
        val ranges = mutableListOf<Pair<Int, Int>>()
        var from = scale.firstPlayMs
        for (insert in scale.inserts) {
            ranges += scale.xAtPlay(from, GUTTER, lanes) to scale.xAtPlay(insert.startMs, GUTTER, lanes)
            from = insert.endMs
        }
        ranges += scale.xAtPlay(from, GUTTER, lanes) to scale.xAtPlay(scale.lastPlayMs, GUTTER, lanes)
        return ranges.map { (x1, x2) -> x1.coerceIn(low, high) to x2.coerceIn(low, high) }.filter { (x1, x2) -> x2 > x1 }
    }

    /**
     * The blocks of the files (B-49). The replays cut the block of a file into parts. Only the widest part of a file
     * has its name, shortened when the part is too narrow. Some pixels stay free at the end of each file.
     */
    private fun fileBlocks(scale: TimelineScale): List<TimelineFileBlock> {
        val files = filesProvider()
        if (files.size < 2) return emptyList()
        val ranges = videoRanges(scale)
        val top = videoTrackTop() + 2
        val height = TRACK_HEIGHT - 4
        return files.flatMap { file ->
            if (file.endMs <= scale.sourceStartMs || file.startMs >= scale.sourceEndMs) return@flatMap emptyList()
            val fileX1 = xAt(maxOf(file.startMs, scale.sourceStartMs), scale).coerceAtLeast(GUTTER - EDGE_PAD)
            val fileX2 = (xAt(minOf(file.endMs, scale.sourceEndMs), scale) - FILE_GAP).coerceAtMost(GUTTER + lanesWidth() + EDGE_PAD)
            val parts = ranges.mapNotNull { (x1, x2) ->
                val left = max(x1, fileX1)
                val right = min(x2, fileX2)
                if (right - left >= 1) Rectangle(left, top, right - left, height) else null
            }
            val widest = parts.maxByOrNull { visibleWidth(it) }
            parts.map { part ->
                val label = if (part === widest) fittedFileLabel(file.label, visibleWidth(part) - 2 * FILE_TEXT_PAD) else null
                TimelineFileBlock(file, part, label)
            }
        }
    }

    /** The width of the part of [box] that is in the lanes. */
    private fun visibleWidth(box: Rectangle): Int = max(0, min(box.x + box.width, GUTTER + lanesWidth()) - max(box.x, GUTTER))

    /** [text] shortened with an ellipsis to [maxWidth], or null when less than [MIN_FILE_LABEL_CHARS] characters fit. */
    private fun fittedFileLabel(text: String, maxWidth: Int): String? {
        val shown = UiKit.ellipsize(text, fileFont, maxWidth.toFloat())
        val kept = if (shown == text) text.length else shown.length - 1
        return shown.takeIf { kept >= minOf(MIN_FILE_LABEL_CHARS, text.length) }
    }

    private fun paintFileBlock(g: Graphics2D, block: TimelineFileBlock) {
        val box = block.bounds
        val shape = RoundRectangle2D.Double(box.x + 0.5, box.y + 0.5, box.width - 1.0, box.height - 1.0, 4.0, 4.0)
        g.color = Palette.BLUE_TINT
        g.fill(shape)
        g.color = Palette.VIDEO_RANGE
        g.draw(shape)
        val label = block.label ?: return
        // In a zoom, the name stays in the part of the block that is in the view.
        UiKit.drawText(g, label, fileFont, Palette.FG, (max(box.x, GUTTER) + FILE_TEXT_PAD).toFloat(), box.y.toFloat(), box.height.toFloat())
    }

    private fun paintVideoRange(g: Graphics2D, x1: Int, x2: Int, top: Int) {
        if (x2 <= x1) return
        g.color = Palette.VIDEO_RANGE
        g.fill(RoundRectangle2D.Double(x1.toDouble(), top + 7.0, (x2 - x1).toDouble(), 8.0, 4.0, 4.0))
    }

    /**
     * A replay block: lime with spiky edges on all four sides (decision 10). A spike is 4 px wide and 2 px deep.
     * A block under 16 px wide is a plain lime tick.
     */
    private fun paintReplayBlock(g: Graphics2D, box: Rectangle) {
        g.color = Palette.LIME
        if (box.width < SPIKY_BLOCK_PX) {
            g.fillRect(box.x, box.y + SPIKE_DEPTH, box.width, box.height - 2 * SPIKE_DEPTH)
            return
        }
        g.fill(spikyPath(box))
    }

    private fun spikyPath(box: Rectangle): Path2D.Double {
        val path = Path2D.Double()
        val left = box.x.toDouble()
        val right = (box.x + box.width).toDouble()
        val top = box.y.toDouble()
        val bottom = (box.y + box.height).toDouble()
        val depth = SPIKE_DEPTH.toDouble()
        // Each edge has a whole number of spikes, so that the spikes fit the edge.
        val across = max(1, (box.width - 2 * SPIKE_DEPTH) / SPIKE_WIDTH)
        val down = max(1, (box.height - 2 * SPIKE_DEPTH) / SPIKE_WIDTH)
        val stepX = (right - left - 2 * depth) / across
        val stepY = (bottom - top - 2 * depth) / down
        path.moveTo(left + depth, top + depth)
        for (i in 0 until across) {
            val x = left + depth + i * stepX
            path.lineTo(x + stepX / 2, top)
            path.lineTo(x + stepX, top + depth)
        }
        for (i in 0 until down) {
            val y = top + depth + i * stepY
            path.lineTo(right, y + stepY / 2)
            path.lineTo(right - depth, y + stepY)
        }
        for (i in 0 until across) {
            val x = right - depth - i * stepX
            path.lineTo(x - stepX / 2, bottom)
            path.lineTo(x - stepX, bottom - depth)
        }
        for (i in 0 until down) {
            val y = bottom - depth - i * stepY
            path.lineTo(left, y - stepY / 2)
            path.lineTo(left + depth, y - stepY)
        }
        path.closePath()
        return path
    }

    /**
     * A scored point has the winner color. Otherwise a favorite is yellow and a point is green. A fault clip and a let
     * clip of advanced mode are dimmed (B-68).
     */
    private fun markColor(point: PointV1): Color {
        val color = winnerColorProvider(point.id) ?: if (point.favorite) Palette.YELLOW else Palette.GREEN
        return if (dimmedProvider(point.id)) Palette.withAlpha(color, DIMMED_ALPHA) else color
    }

    private fun paintMarksTrack(g: Graphics2D, points: List<PointV1>, scale: TimelineScale) {
        val top = marksTrackTop()
        g.color = rowLine
        g.fillRect(GUTTER, top, lanesWidth(), 1)
        val selectedId = selectedPointIdProvider()
        var selected: Rectangle? = null
        points.forEach { point ->
            // A clip of zero length is a thin mark over the full height of the track (B-68).
            val zeroLength = TimelineMarks.isZeroLength(point)
            val (x1, w) = TimelineMarks.span(xAt(point.startMs.toLong(), scale), xAt(point.endMs.toLong(), scale), zeroLength)
            if (point.id == selectedId) {
                selected = Rectangle(x1, top + 1, w, TRACK_HEIGHT - 2)
                return@forEach
            }
            g.color = markColor(point)
            val inset = if (zeroLength) 2.0 else 4.0
            g.fill(RoundRectangle2D.Double(x1.toDouble(), top + inset, w.toDouble(), TRACK_HEIGHT - 2 * inset, 2.0, 2.0))
        }
        pendingStartProvider()?.let { start -> paintPending(g, start, scale, top) }
        selected?.let { box ->
            g.color = points.firstOrNull { it.id == selectedId }?.let(::markColor) ?: Palette.GREEN
            g.fill(RoundRectangle2D.Double(box.x.toDouble(), box.y.toDouble(), box.width.toDouble(), box.height.toDouble(), 2.0, 2.0))
            g.color = Palette.FG_STRONG
            g.stroke = BasicStroke(1.5f)
            g.draw(RoundRectangle2D.Double(box.x - 0.75, box.y - 0.75, box.width + 1.5, box.height + 1.5, 3.0, 3.0))
        }
    }

    /** The pending point: a hatched range with a dashed lime border from its start to the playhead. */
    private fun paintPending(g: Graphics2D, startMs: Long, scale: TimelineScale, top: Int) {
        val now = scrubTimeMs ?: timeProvider()
        val low = GUTTER - EDGE_PAD
        val high = GUTTER + lanesWidth() + EDGE_PAD
        val start = xAt(min(startMs, now), scale)
        val end = xAt(max(startMs, now), scale)
        if (end < low || start > high) return
        // The clamp keeps the hatch lines few when the range is much longer than the view.
        val x1 = start.coerceAtLeast(low)
        val w = max(3, end.coerceAtMost(high) - x1)
        val box = Rectangle(x1, top + 3, w, TRACK_HEIGHT - 6)
        val clip = g.clip
        g.clip(box)
        g.color = Palette.LIME_EDGE
        g.stroke = BasicStroke(4f * 0.7071f)
        var x = box.x - box.height
        while (x < box.x + box.width + box.height) {
            g.drawLine(x, box.y + box.height, x + box.height, box.y)
            x += 8
        }
        g.clip = clip
        g.color = Palette.LIME
        g.stroke = BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(3f, 3f), 0f)
        g.draw(RoundRectangle2D.Double(box.x + 0.5, box.y + 0.5, box.width - 1.0, box.height - 1.0, 3.0, 3.0))
        g.stroke = BasicStroke(1f)
    }

    private fun paintCommentsTrack(g: Graphics2D, comments: List<CommentV1>, layouts: List<CommentMarkerLayout>, trackHeight: Int) {
        val top = commentsTrackTop()
        g.color = rowLine
        g.fillRect(GUTTER, top, lanesWidth(), 1)
        val byId = comments.associateBy { it.id }
        for (layout in layouts) {
            val color = byId[layout.id]?.colorHex?.let(::colorFor) ?: defaultCommentColor
            g.color = Palette.withAlpha(color, 204)
            g.fillRect(layout.lineX, layout.lineTop, 2, max(1, layout.lineBottom - layout.lineTop))
        }
        for (layout in layouts) {
            val comment = byId[layout.id] ?: continue
            val box = layout.boxBounds
            g.color = colorFor(comment.colorHex)
            g.fill(RoundRectangle2D.Double(box.x.toDouble(), box.y.toDouble(), box.width.toDouble(), box.height.toDouble(), 6.0, 6.0))
            UiKit.drawText(g, "#${layout.id}", tagFont, tagText, box.x + TAG_PAD.toFloat(), box.y.toFloat(), box.height.toFloat())
        }
    }

    private fun paintPlayhead(g: Graphics2D, x: Int) {
        g.color = Palette.PLAYHEAD
        g.fillRect(x - 1, TOP_BORDER, 2, scrollBarTop() - TOP_BORDER)
        val head = Path2D.Double().apply {
            moveTo(x - 6.0, TOP_BORDER.toDouble())
            lineTo(x + 6.0, TOP_BORDER.toDouble())
            lineTo(x.toDouble(), TOP_BORDER + 7.0)
            closePath()
        }
        g.fill(head)
    }

    /** A comment label on its lane. */
    private class PlacedComment(val comment: CommentV1, val lineX: Int, val box: Rectangle, val lane: Int)

    /** The comment labels in the view, and the lanes of the comment track. */
    private class CommentTrack(val layouts: List<CommentMarkerLayout>, val laneCount: Int)

    /**
     * Puts the labels of the comments in the view on lanes, so that no two labels touch. A label whose line is left
     * of the view, but whose box is still in the view, stays at the left edge.
     */
    private fun placeComments(comments: List<CommentV1>, scale: TimelineScale): List<PlacedComment> {
        val laneEnds = mutableListOf<Int>()
        val result = mutableListOf<PlacedComment>()
        val sorted = comments.asSequence()
            .filter { it.id > 0 && it.startMs >= 0 }
            .sortedWith(compareBy<CommentV1> { it.startMs }.thenBy { it.id })
            .toList()
        val top = commentsTrackTop()
        val right = GUTTER + lanesWidth()
        for (comment in sorted) {
            val x = xAt(comment.startMs.toLong(), scale)
            if (x > right) continue
            val boxWidth = ceil(UiKit.textWidth("#${comment.id}", tagFont)).toInt() + TAG_PAD * 2
            if (x + 3 + boxWidth < GUTTER) continue
            val lineX = x.coerceIn(GUTTER, max(GUTTER, width - 2))
            val boxLeft = lineX + 3
            val lane = laneEnds.indexOfFirst { previousEnd -> previousEnd < boxLeft }
                .let { if (it >= 0) it else laneEnds.size }
            if (lane == laneEnds.size) laneEnds += boxLeft + boxWidth else laneEnds[lane] = boxLeft + boxWidth
            result += PlacedComment(comment, lineX, Rectangle(boxLeft, top + 3 + lane * TAG_LANE, boxWidth, TAG_HEIGHT), lane)
        }
        return result
    }

    private fun laneCountOf(placed: List<PlacedComment>): Int = (placed.maxOfOrNull { it.lane } ?: -1) + 1

    /**
     * The labels and the lanes. The track has the lanes of the fit view, so that a zoom does not change the height of
     * the timeline (and the size of the video). A zoom spreads the labels, so it does not need more lanes.
     */
    private fun commentTrack(comments: List<CommentV1> = commentsProvider(), scale: TimelineScale = scale()): CommentTrack {
        val placed = placeComments(comments, scale)
        val fitLanes = if (view.isFit(scale.playTotalMs)) laneCountOf(placed) else atFit(scale) { laneCountOf(placeComments(comments, scale)) }
        val laneCount = max(laneCountOf(placed), fitLanes)
        val top = commentsTrackTop()
        val bottom = top + commentTrackHeight(laneCount)
        val layouts = placed.map {
            CommentMarkerLayout(it.comment.id, it.comment.startMs.toLong(), it.lineX, it.box, it.lane, lineTop = top, lineBottom = bottom)
        }
        return CommentTrack(layouts, laneCount)
    }

    private fun commentMarkerLayouts(): List<CommentMarkerLayout> = commentTrack().layouts

    private fun commentLaneCount(): Int = commentTrack().laneCount

    private fun colorFor(hex: String): Color = runCatching { Color.decode(hex) }.getOrDefault(defaultCommentColor)

    internal fun commentMarkerLayoutsForTest(): List<CommentMarkerLayout> = commentMarkerLayouts()

    /** The play times at the left edge and at the right edge of the view. */
    internal fun viewForTest(): Pair<Long, Long> = scale().let { it.viewStartMs to it.viewEndMs }

    /** Shows the source times [fromMs] to [toMs] across the track. */
    internal fun showSourceRangeForTest(fromMs: Long, toMs: Long) {
        val scale = scale()
        view.showRange(scale.playAt(fromMs) - scale.firstPlayMs, scale.playAt(toMs) - scale.firstPlayMs, scale.playTotalMs)
    }
    internal fun zoomButtonCenterForTest(name: String): Point = zoomButtonBounds(ZoomButton.valueOf(name)).let { Point(it.centerX.toInt(), it.centerY.toInt()) }
    internal fun scrollBarThumbForTest(): Rectangle? = thumbBounds(scale())
    internal fun scrollBarTopForTest(): Int = scrollBarTop()
    internal fun zoomTooltipForTest(name: String): String = zoomTooltip(ZoomButton.valueOf(name))
    internal fun playheadXForTest(): Int = scale().let { it.xAtPlay(playheadPlayMs(it), GUTTER, lanesWidth()) }
    internal fun commentLaneCountForTest(): Int = commentLaneCount()
    internal fun videoTrackTopForTest(): Int = videoTrackTop()
    internal fun marksTrackCenterYForTest(): Int = marksTrackTop() + TRACK_HEIGHT / 2
    internal fun commentsTrackTopForTest(): Int = commentsTrackTop()
    internal fun commentTrackBottomForTest(): Int = commentsTrackTop() + commentTrackHeight(commentLaneCountForTest())
    internal fun cursorAtForTest(x: Int, y: Int): Cursor = cursorFor(Point(x, y))
    internal fun markAtForTest(x: Int, y: Int): PointV1? = markAt(Point(x, y))
    internal fun xAtForTest(ms: Long): Int = xAt(ms, scale())
    internal fun replayBlockBoundsForTest(): List<Rectangle> = scale().let { s -> s.blocks.map { blockBounds(it, s) } }
    internal fun fileBlocksForTest(): List<TimelineFileBlock> = fileBlocks(scale())
    internal fun fileBoundariesForTest(): List<Pair<Long, Int>> = fileBoundaries(scale())

    override fun getPreferredSize(): Dimension {
        val laneCount = if (width > 0) commentLaneCount() else 1
        return Dimension(400, commentsTrackTop() + commentTrackHeight(laneCount) + SCROLL_BAR_HEIGHT)
    }

    internal companion object {
        private val gutterFont = UiKit.trackedFont(10.5f, 0.06, UiKit.Weight.SEMIBOLD)
        private val countFont = UiKit.font(10.5f)
        private const val GUTTER_MIN = 124
        private const val ICON_SIZE = 14
        private const val LABEL_GAP = 6

        /**
         * The width of the label column: 124 px, or more when a track name and its count do not fit (B-11 E3-T22,
         * "KOMMENTARE" in German). The app language does not change while the app runs.
         */
        val GUTTER: Int by lazy {
            gutterWidth(listOf("timeline.video", "timeline.marks", "timeline.comments").map { DisplayFormats.upper(tr(it)) })
        }

        /** The width of the label column for the track names [labels]. The longest name has room for a count of 2 digits. */
        fun gutterWidth(labels: List<String>): Int {
            val widest = labels.maxOf { UiKit.textWidth(it, gutterFont) }
            val needed = GUTTER_PAD + ICON_SIZE + LABEL_GAP + widest + LABEL_GAP + UiKit.textWidth("99", countFont) + GUTTER_PAD + 1
            return maxOf(GUTTER_MIN, kotlin.math.ceil(needed).toInt())
        }
        const val TOP_BORDER = 1
        const val RULER_HEIGHT = 20
        const val TRACK_HEIGHT = 22
        const val TAG_HEIGHT = 16
        const val TAG_LANE = 19
        const val TAG_PAD = 5
        const val GUTTER_PAD = 10
        const val DRAG_THRESHOLD_PX = 3.0

        /** The row of the scroll bar at the bottom, and the shortest thumb. */
        const val SCROLL_BAR_HEIGHT = 10
        const val MIN_THUMB_PX = 24

        /** The zoom buttons: their size, the gap between them, and the x of the first. */
        const val ZOOM_BUTTON = 18
        const val ZOOM_BUTTON_GAP = 2
        const val ZOOM_BUTTONS_LEFT = 6
        const val ZOOM_ICON_SIZE = 14

        /** A shape that goes out of the view ends this many px after the edge. The clip hides the end. */
        const val EDGE_PAD = 8

        /** A playhead step up to this length is play. The view pages then. A longer step is a seek. */
        const val FOLLOW_STEP_MS = 1_500L

        /** The time after a zoom or a scroll of the user, in which the view does not follow the play. */
        const val FOLLOW_PAUSE_MS = 5_000L

        private val isMac: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

        /** The free pixels at the end of the block of a file (B-49), so that two files do not touch. */
        const val FILE_GAP = 2
        const val FILE_TEXT_PAD = 6

        /** A file name shows only when at least this many characters fit. */
        const val MIN_FILE_LABEL_CHARS = 3

        /** The free pixels between two texts on the ruler. */
        const val LABEL_SPACE = 6f

        /** A replay block is at least this wide. A block of [SPIKY_BLOCK_PX] or more has spiky edges (decision 10). */
        const val MIN_BLOCK_PX = 3
        const val SPIKY_BLOCK_PX = 16
        const val SPIKE_WIDTH = 4
        const val SPIKE_DEPTH = 2

        /** The alpha of a dimmed mark: a fault clip or a let clip in advanced mode (B-68). */
        const val DIMMED_ALPHA = 90
    }
}
