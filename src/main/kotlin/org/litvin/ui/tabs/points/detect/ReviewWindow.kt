package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.GeometryTimeline
import org.litvin.autodetect.DetectOverlayData
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.OverlayFlight
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.i18n.tr
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.shared.util.Timecode
import org.litvin.ui.commons.MessageDialog
import org.litvin.ui.commons.Html
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.SwitchBox
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.SessionSettings
import org.litvin.ui.tabs.points.ui.PlaybackBar
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.GraphicsEnvironment
import java.awt.GridLayout
import java.awt.Insets
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.ActionEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.util.Locale
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.DefaultListModel
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.SwingUtilities
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.KeyStroke
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel
import javax.swing.ScrollPaneConstants
import javax.swing.Timer
import javax.swing.WindowConstants
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What the review window needs from the Points tab. Each change goes into the project at once. */
internal interface ReviewHost {
    val players: ScorePlayers

    /** All clips of the project, in time order. */
    fun points(): List<PointV1>

    fun winnerOf(pointId: String): Outcome

    /** The player (1 or 2) that the detection saw at the near end in the clip, or null when it is not known. */
    fun nearPlayerOf(pointId: String): Int?

    /** Gives the clip the winner, with no ending kind. */
    fun setWinner(pointId: String, winner: Outcome)

    /** Moves the start and the end of the clip. Returns false when the project does not accept the new times. */
    fun setBounds(pointId: String, startMs: Long, endMs: Long): Boolean

    fun deletePoint(pointId: String)

    /** Deletes an automatic clip that the user declined (a false rally), and records it for the lab. */
    fun declinePoint(pointId: String) = deletePoint(pointId)

    /** Puts back a deleted clip with its id, its mark and [winner] (Undo). False when the project does not accept it. */
    fun restorePoint(point: PointV1, winner: Outcome): Boolean = false

    /** Adds a clip. Returns its id, or null when the project does not accept the clip. */
    fun addPoint(startMs: Long, endMs: Long): String?

    /** Marks the automatic clips as reviewed. */
    fun markChecked(pointIds: Collection<String>)

    /** Gives each of the clips the other winner. */
    fun swapWinners(pointIds: Set<String>)

    /** The detected rally of the clip, or null when the project has no detection data for it. */
    fun detectionOf(pointId: String): DetectedRally? = null

    /**
     * The level of the run that gave the detection of the clip (A159), or null when it is not known. The window shows
     * the shots of a clip (the timeline track and the shot panel) only for [DetectLevel.ADVANCED] (the user, 2026-12-10)
     * or an unknown level.
     */
    fun levelOf(pointId: String): DetectLevel? = null

    /**
     * A194 (the user, 2026-12-12): the view of the first release, Basic Rough only. The points have no winners ("we give
     * no winners for the rough"; the winners stay in the Points tab): the window has no outcome markup, no near end and
     * server lines, no scoreboard, no game check and no Expert tab. The lab switch is
     * [org.litvin.autodetect.DetectLab.labTools].
     */
    fun roughOnly(): Boolean = false

    /** The note of the user about the detection of the clip. */
    fun noteOf(pointId: String): String = ""

    fun setNote(pointId: String, text: String) {}

    /** The warnings of the newest detection result, for example "no court found". The window shows them at the top. */
    fun warnings(): List<String> = emptyList()

    /** The names of the overlay parts ([OverlayLayer]) that the user had on the last time. */
    fun overlayLayers(): Set<String> = emptySet()

    fun setOverlayLayers(layers: Set<String>) {}

    /** The name of the [ReviewTab] that the user had open the last time, or null. */
    fun reviewTab(): String? = null

    fun setReviewTab(tab: String) {}

    /** The ids of the clips that end a game in the score. A gap after a game end is a changeover ([ReviewGaps]). */
    fun gameEnds(): Set<String> = emptySet()

    /** The game ends and the set ends of the score, by clip id ([ReviewGameMarks.of]). The list shows them as rows. */
    fun gameMarks(): Map<String, ReviewGameMarks.Mark> = emptyMap()

    /** The place of each clip in the score: its game, and its point in a tie-break ([ReviewGameMarks.places]). */
    fun gamePlaces(): Map<String, ReviewGameMarks.Place> = emptyMap()

    /** The ids of the clips with a server that the user set by hand (S): the server check takes it as the truth. */
    fun handServers(): Set<String> = emptySet()

    /** The ids of the clips after which the user changed the score by hand (a score override). */
    fun scoreOverrides(): Set<String> = emptySet()

    /** The server (1 or 2) of the clip in the score, or null when the score has no server. */
    fun serverOf(pointId: String): Int? = null

    /** The other player serves the clip, as S in the Points tab. The next points of the game follow. */
    fun switchServer(pointId: String) {}

    /**
     * The server (1 or 2) that the detection saw in the clip: the player at the server end. Null when it is not
     * known. "Swap players" changes the player at the near end, and thus also this server.
     */
    fun detectedServerOf(pointId: String): Int? =
        detectionOf(pointId)?.serverNear?.let { serverNear -> nearPlayerOf(pointId)?.let { if (serverNear) it else 3 - it } }

    /**
     * The scoreboard at [timeMs] (A82): the scene and the style of the project board, with the score of the points of
     * the review. Null: no board at that time.
     */
    fun scoreboardAt(timeMs: Long): Pair<ScoreboardScene, ScoreboardSettingsV1>? = null

    /** The serve side of the clip that the score gives (A87), or null when the score gives no side. */
    fun scoreServeSideOf(pointId: String): ServeSide? = null

    /** The serve side that the detection saw in the clip (A86, "serveSide" of result.json), or null. */
    fun detectedServeSideOf(pointId: String): ServeSide? = ServeSide.of(detectionOf(pointId)?.serveSide)

    /**
     * The outcome markup of the review (A85): the outcome controls of the Points tab for the scoring mode of the
     * project. The default has the winner buttons of basic mode, with [winnerOf] and [setWinner].
     */
    fun markup(): ReviewMarkup = ReviewMarkup(BasicReviewScoring(this))

    /** The review window closed: [markup] does not show any more. */
    fun markupClosed(markup: ReviewMarkup) {}
}

/** The scoring of the default markup of [ReviewHost]: basic mode, with the winner of each clip only. */
internal class BasicReviewScoring(private val host: ReviewHost) : ReviewMarkup.Scoring {
    override val players: ScorePlayers get() = host.players
    override val isAdvanced: Boolean = false

    override fun stateOf(pointId: String?): org.litvin.ui.tabs.points.PointControlsState {
        val points = host.points()
        val index = points.indexOfFirst { it.id == pointId }
        val point = points.getOrNull(index) ?: return org.litvin.ui.tabs.points.PointControlsState(total = points.size)
        return org.litvin.ui.tabs.points.PointControlsState(
            index = index, total = points.size, outcome = host.winnerOf(point.id), canScore = point.endMs > point.startMs,
            server = host.serverOf(point.id),
        )
    }

    override fun apply(request: org.litvin.ui.tabs.points.ScoreRequest, pointId: String) {
        if (request is org.litvin.ui.tabs.points.ScoreRequest.Winner) host.setWinner(pointId, request.outcome)
    }

    override fun answerServer(pointId: String, player: Int) {}
    override fun overrideScore(pointId: String, parent: JComponent) {}
    override fun endingOf(pointId: String): org.litvin.scoring.Ending? = null
    override fun choiceOf(choices: List<org.litvin.scoring.EndingChoice>, pointId: String) = choices.first()
}

/**
 * The tabs of the review window (A61). [USER] is the review that we ship: only what helps a review decision. [EXPERT]
 * is the full detection view, for the developer: the evidence text, the detection note, the winner confidence, the
 * overlay and the colors help.
 */
internal enum class ReviewTab {
    USER,
    EXPERT;

    val text: String
        get() = when (this) {
            USER -> tr("detect.review.tab.user")
            EXPERT -> tr("detect.review.tab.expert")
        }

    val tooltip: String
        get() = when (this) {
            USER -> tr("detect.review.tab.userTip")
            EXPERT -> tr("detect.review.tab.expertTip")
        }
}

/** Which automatic points "Swap players" changes. */
internal enum class SwapScope {
    POINT,
    FROM_POINT,
    ALL;

    val text: String
        get() = when (this) {
            POINT -> tr("detect.review.swap.point")
            FROM_POINT -> tr("detect.review.swap.fromPoint")
            ALL -> tr("detect.review.swap.all")
        }
}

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
        return shots.lastOrNull { ms >= it.startMs && ms <= it.untilMs }?.let(ShotViews::tip)
    }

    private val shotsTop get() = LABEL_HEIGHT + TRACK_HEIGHT + SHOTS_GAP

    /**
     * Shows the clip from [pointStart] to [pointEnd] in the window from [windowStart] to [windowEnd]. The edges stay
     * between [minStart] and [maxEnd], the ends of the free time around the clip. Null times show an empty bar.
     */
    fun setState(windowStart: Long, windowEnd: Long, pointStart: Long?, pointEnd: Long?, minStart: Long, maxEnd: Long, others: List<LongRange>) {
        if (drag == Drag.START || drag == Drag.END) return
        this.windowStart = windowStart
        this.windowEnd = windowEnd.coerceAtLeast(windowStart + 1)
        hasPoint = pointStart != null && pointEnd != null
        start = pointStart ?: 0L
        end = pointEnd ?: 0L
        this.minStart = minStart
        this.maxEnd = maxEnd
        this.others = others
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

/** The point that the review window selects when it opens: [selectId], else the first point not reviewed, else the first point. */
internal fun reviewStartPoint(points: List<PointV1>, selectId: String?): PointV1? =
    points.firstOrNull { it.id == selectId } ?: points.firstOrNull { it.auto?.checked == false } ?: points.firstOrNull()

/**
 * The selectId of the review window. [selected]: the point selected in the Points tab; [points]: the points of the
 * project. [fromPoint]: the user opened the review from that selected point. A button of the detection wizard ("Start
 * review", "Continue review", "Back to review") gives null: the window opens on the first point not yet reviewed, not
 * on the point that the Points tab selected (user bug, 2026-12-10: the last point after a run).
 */
internal fun reviewSelectId(selected: String?, points: List<PointV1>, fromPoint: Boolean): String? =
    if (!fromPoint) null else selected?.takeIf { id -> points.any { it.id == id && it.auto?.checked == false } }

/**
 * The review window of the automatic points (decisions 21 to 26 of docs/auto-analysis/app-integration.md): a window
 * that is not modal, with its own player, as the replay editor is. The user plays each point, corrects its winner and
 * its bounds, deletes wrong points, and adds missing points. "Accept all points and close" completes the review.
 *
 * The window owns [player] and closes it. [onClosed] runs after the window closes.
 */
internal class ReviewWindow(
    owner: Window?,
    private val player: SwingMediaPlayer,
    videoFile: File,
    private val adjustments: AdjustmentsV1,
    private val host: ReviewHost,
    /**
     * The detection overlay: its data file, or why the run has none. Null when the project has no detection result:
     * then the window has no overlay row.
     */
    private val overlayInfo: org.litvin.autodetect.DetectImportLab.OverlayInfo?,
    /** The point to select first, or null for the first point to review. */
    selectId: String?,
    private val onClosed: () -> Unit,
) : JFrame(tr("detect.review.title")) {
    /** The data of the detection overlay, or null when the run wrote none. */
    private val overlayFile: File? = overlayInfo?.file

    /** A194: the release view (see [ReviewHost.roughOnly]). */
    private val roughOnly = host.roughOnly()

    /** The open tab. The window keeps it for the next time (A61). A194: the release view has only the User tab. */
    private var tab: ReviewTab =
        if (roughOnly) ReviewTab.USER else ReviewTab.entries.firstOrNull { it.name == host.reviewTab() } ?: ReviewTab.USER
    private val expert get() = tab == ReviewTab.EXPERT
    private val tabChoice = SegmentedChoice(
        "review-tab",
        ReviewTab.entries.map { SegmentedChoice.Option(it, it.text, tooltip = it.tooltip) },
        focusable = false,
    )

    /** The parts of the window that only the Expert tab shows. */
    private val expertParts = ArrayList<JComponent>()

    private var points: List<PointV1> = emptyList()
    private var selectedId: String? = null

    /** The open gap rows of the list (A92): a long gap, or two points with the same server and serve side. */
    private var gapRows: List<ReviewGaps.GapRow> = emptyList()

    /** The keys of the gap rows that the user closed with "Nothing missing" (kept while the window is open). */
    private val gapClosed = HashSet<String>()

    /** The key of the selected gap row, or null when a point row is selected. */
    private var selectedGap: String? = null

    /** The server and serve side check of each point against the score (A87), by point id. */
    private var checks: Map<String, ReviewServeCheck.Result> = emptyMap()

    /** True after "Accept all points and close" found games that do not agree with the server ([ReviewGameCheck]). */
    private var checkShown = false

    /** The id of the point after the gap that G or Go played last. */
    private var playedGapBefore: String? = null

    /** The deletes and the adds of the review, the last at the end: Ctrl+Z undoes them (A93: also an add). */
    private val undoSteps = ArrayDeque<UndoStep>()

    /** The keys of the check items that the user closed with "No point is missing here". */
    private val checkClosed = HashSet<String>()
    private var closed = false

    /** The playback pauses at this time: the end of the point that plays, or the end of the shown range. */
    private var stopAtMs: Long? = null

    /**
     * The time range that the review timeline shows (A91). Playback, the step keys and a click on the bar stay in it.
     * Null when no point is selected.
     */
    internal var shownRange: LongRange? = null
        private set

    /** The gap that G or Go plays, with the id of the point before it: the timeline also shows the gap (A91). */
    private var gapView: Pair<String, LongRange>? = null

    private val bar = ReviewBoundsBar(
        onPreview = { ms -> stopAtMs = null; player.pause(); player.seek(ms); showTime(ms) },
        onCommit = { start, end -> commitBounds(start, end) },
        onSeek = { ms -> seekInRange(ms) },
    )
    private val startHereButton = button(tr("detect.review.startHere"), Material2AL.FIRST_PAGE, "review-start-here", tr("detect.review.startHereTip"), keys = listOf("I")) { setStartHere() }
    private val endHereButton = button(tr("detect.review.endHere"), Material2AL.LAST_PAGE, "review-end-here", tr("detect.review.endHereTip"), keys = listOf("O")) { setEndHere() }

    /**
     * The playback bar of the Points tab (A82): the same clock, speed, Frame step, seek and play buttons, and the
     * same keys. "Start here" and "End here" are on its right side, in the place of Comment and Replay.
     * Up and Down change the speed, as in the Points tab. No key moves between the points: a click in the list
     * selects a point, and Enter accepts the point and goes to the next point (the user, 2026-12-08).
     */
    private val playbackBar = PlaybackBar(
        onTogglePlay = { togglePlay(); focusVideo() },
        onNudge = { delta -> nudge(delta); focusVideo() },
        onAddComment = {},
        onSpeedIndex = { index -> setSpeedIndex(index); focusVideo() },
        onToggleFrameStep = { toggleFrameStep(); focusVideo() },
        actions = listOf(startHereButton, endHereButton),
    ).apply {
        name = "review-playback-bar"
        frameStep.on = SessionSettings.frameStepWhenPaused
        speed.setSpeedIndex(SessionSettings.clampIndex(SessionSettings.playbackSpeedIndex))
    }

    /** Shows what the colors of the timeline mean. */
    private val colorsHelp = UiButton(tr("detect.review.colorsHelp"), Material2AL.HELP_OUTLINE, UiButton.Kind.SECONDARY).apply {
        name = "review-colors-help"
        toolTipText = tr("detect.review.colorsHelpTip")
        isFocusable = false
        addActionListener { showColorsHelp() }
    }

    /** Shows or hides all parts of the overlay. The switches of the parts keep their state. */
    private val overlayMaster = SwitchBox(tr("detect.review.overlayAll"), 12f).apply {
        name = "review-overlay-all"
        toolTipText = tr("detect.review.overlayAllTip")
        isFocusable = false
        isSelected = OVERLAY_OFF !in host.overlayLayers()
        isEnabled = overlayFile != null
    }

    /**
     * One switch for each part of the detection overlay (debug view). The window keeps their state for the next time.
     * The court image of the review ([courtOverlay]) is at the place of the court diagram, so the diagram parts have no
     * switch (A83).
     */
    private val overlaySwitches = OverlayLayer.entries.filter { it !in ReviewCourtOverlay.REPLACED_LAYERS }.associateWith { layer ->
        SwitchBox(layer.text, 12f).apply {
            name = "review-overlay-${layer.name.lowercase(Locale.ROOT)}"
            toolTipText = tr("detect.review.layerTip")
            isFocusable = false
            isSelected = overlayFile != null && layer.name in host.overlayLayers()
        }
    }
    /**
     * Shows or hides the court image over the video, in both tabs (A85, A74 review item 10). The window keeps the
     * choice. It replaces the switches of the Expert court diagram, so those stay hidden. The user, 2026-12-10
     * (gap-program.md "Court image switch and bounces"): in the Expert tab the switch is in the overlay settings with
     * the other overlay parts; in the User tab it shows below the video only for an Advanced result ([placeCourtSwitch]).
     */
    private val courtSwitch = SwitchBox(tr("detect.review.courtImage"), 12f).apply {
        name = "review-court-switch"
        toolTipText = tr("detect.review.courtImageTip")
        isFocusable = false
        isSelected = COURT_OFF !in host.overlayLayers()
    }

    /**
     * Fast review (A74 review item 28): a point plays from [FAST_LEAD_MS] before its end, not from its start, so the
     * user sees the deciding shots and less of the rally. The window keeps the choice.
     */
    private val fastSwitch = SwitchBox(tr("detect.review.fast"), 12f).apply {
        name = "review-fast"
        toolTipText = tr("detect.review.fastTip")
        isFocusable = false
        isSelected = FAST_ON in host.overlayLayers()
    }

    /** Opens the window with the switches of the overlay parts. */
    private val overlaySettings = UiButton(tr("detect.review.overlaySettings"), Material2MZ.TUNE, UiButton.Kind.SECONDARY).apply {
        name = "review-overlay-settings"
        toolTipText = tr("detect.review.overlaySettingsTip")
        isFocusable = false
        isEnabled = overlayFile != null
        addActionListener { showOverlaySettings() }
    }

    /** Why the overlay switches are off: the run of the result wrote no overlay data (A61). */
    private val overlayMissing = JLabel(overlayInfo?.missing.orEmpty()).apply {
        name = "review-overlay-missing"
        font = UiKit.font(11.5f)
        foreground = Palette.YELLOW
        isVisible = overlayFile == null && overlayInfo?.missing != null
    }

    /** The switches go to a second line when the window is too narrow for one line: the row then has the height of its lines. */
    private val overlayRow = object : JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEFT, OVERLAY_ROW_GAP, OVERLAY_ROW_GAP / 2)) {
        override fun getPreferredSize(): Dimension {
            val one = super.getPreferredSize()
            val width = parent?.width?.takeIf { it > 0 } ?: return one
            var lines = 1
            var x = OVERLAY_ROW_GAP
            var lineHeight = 0
            components.filter { it.isVisible }.forEach { part ->
                val size = part.preferredSize
                if (x > OVERLAY_ROW_GAP && x + size.width + OVERLAY_ROW_GAP > width) {
                    lines++
                    x = OVERLAY_ROW_GAP
                }
                x += size.width + OVERLAY_ROW_GAP
                lineHeight = maxOf(lineHeight, size.height)
            }
            return Dimension(width, lines * lineHeight + (lines + 1) * OVERLAY_ROW_GAP / 2)
        }
    }.apply {
        name = "review-overlay-row"
        isOpaque = false
        // The row shows for each project with a detection result. Without overlay data, the switches are off and a
        // note says why (A61: a run that found no court wrote no overlay, and the row was not there at all).
        isVisible = overlayInfo != null
        add(overlayMaster)
        add(overlaySettings)
        add(overlayMissing)
    }

    /** The switches below the video at the right: the court image switch (User tab) and the colors help. */
    private val videoSwitches = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply { isOpaque = false }

    /** True when the selected point shows its shots: no point, or a point of an Advanced result (A159). */
    private var shotsShown = true

    /**
     * The places where the server does not agree ([ReviewServerPlaces]): the list marks, the check panel, and "Go". It is
     * before the init block, so the first reload keeps its value.
     */
    private var serverPlaces: List<ReviewServerPlaces.Place> = emptyList()

    /** The window with the switches of the overlay parts. It is not modal: the user changes a switch and sees the video. */
    private var overlayDialog: javax.swing.JDialog? = null
    private var overlay: DetectOverlay? = null

    /** The shots of the selected point, from the shot chain of its rally. */
    private var shotViews: List<ShotView> = emptyList()

    /** The shots of the selected point that the window shows (A159: none for a result below Advanced). For the tests. */
    internal val shownShots: List<ShotView> get() = shotViews
    private var overlayShownMs = -1L
    private val overlayTicker = Timer(OVERLAY_TICK_MS) {
        val now = player.currentTimeMs()
        if (now != overlayShownMs) drawOverlay(now)
    }

    /** True when the Expert tab shows the detection overlay ([overlay]) on the video. */
    private var detectOverlayOn = false

    /** The scoreboard that the video shows now (A82). The overlay changes only when the board changes. */
    private var shownBoard: Pair<ScoreboardScene, ScoreboardSettingsV1>? = null

    /** The court image, the last event and the 2nd serve chip of the selected point, over the video (A82, A83). */
    internal val courtOverlay = ReviewCourtOverlay()

    /** The fitted flights of the overlay file. A background thread reads the file one time. */
    private var overlayData: DetectOverlayData? = null

    /** True when the court image has the flights of the overlay file. For tests. */
    internal val courtReady: Boolean get() = overlayData != null

    private val sub = JLabel().apply {
        name = "review-count"
        font = UiKit.font(12f)
        foreground = Palette.FG_3
    }
    private val model = DefaultListModel<Item>()
    private val list: JList<Item> = object : JList<Item>(model) {
        // A press on a button of a gap row runs its action, and does not select the row.
        override fun processMouseEvent(event: MouseEvent) {
            if (event.id == MouseEvent.MOUSE_PRESSED && SwingUtilities.isLeftMouseButton(event)) {
                gapActionAt(event.x, event.y)?.let { (gap, action) ->
                    event.consume()
                    runGapAction(gap, action)
                    return
                }
            }
            super.processMouseEvent(event)
        }

        override fun getToolTipText(event: MouseEvent): String? =
            gapActionAt(event.x, event.y)?.second?.tip ?: serverPlaceTipAt(event.x, event.y) ?: super.getToolTipText(event)
    }.apply {
        name = "review-list"
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        cellRenderer = RowRenderer()
        // The point rows have the height ROW_HEIGHT; a gap row is higher (A92).
        addMouseMotionListener(object : MouseAdapter() {
            override fun mouseMoved(event: MouseEvent) {
                cursor = if (gapActionAt(event.x, event.y) != null) Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) else Cursor.getDefaultCursor()
            }
        })
        background = Palette.PANEL
        // The keys of the window select the rows. A list with the focus would use the letter keys for a search.
        isFocusable = false
    }
    private var listSync = false
    private val pointTitle = JLabel(" ").apply {
        name = "review-point-title"
        font = UiKit.font(13f, UiKit.Weight.SEMIBOLD)
        foreground = Palette.FG
    }
    private val pointNote = JLabel(" ").apply {
        name = "review-point-note"
        font = UiKit.font(12f)
        foreground = Palette.FG_3
    }
    private val nearLabel = JLabel(" ").apply {
        name = "review-near"
        font = UiKit.font(12.5f)
        foreground = Palette.FG
        toolTipText = tr("detect.review.nearTip")
    }
    private val serverLabel = JLabel(" ").apply {
        name = "review-server"
        font = UiKit.font(12.5f)
        foreground = Palette.FG
        toolTipText = tr("detect.review.serverTip")
    }
    /** The serve side of the score, and the side that the detection saw when it is another side (A87). */
    private val sideLabel = JLabel(" ").apply {
        name = "review-serve-side"
        font = UiKit.font(12.5f)
        foreground = Palette.FG
        toolTipText = tr("detect.review.sideTip")
    }
    /** What the server mark of the point means, or where its run starts (A87, the manager's review of E266). */
    private val checkNote = JLabel(" ").apply {
        name = "review-check-note"
        font = UiKit.font(12f)
        foreground = Palette.YELLOW
    }
    private val serverButton = button(
        tr("detect.review.switchServer"),
        Material2MZ.SWAP_VERT,
        "review-switch-server",
        tr("detect.review.switchServerTip"),
        keys = listOf("S"),
    ) { switchServer() }
    /**
     * The outcome markup under the video (A85): the outcome controls of the Points tab for the scoring mode of the
     * project, with the same look and keys. A change by the markup accepts the point.
     */
    internal val markup: ReviewMarkup = host.markup().apply {
        onChanged = { id ->
            host.markChecked(listOf(id))
            reload()
        }
        onSwitchServer = { switchServer() }
    }
    private val acceptButton = button(tr("detect.review.accept"), Material2AL.CHECK, "review-accept", tr("detect.review.acceptTip"), UiButton.Kind.LIME_OUTLINE, listOf("R")) { acceptAndNext() }
    private val deleteButton = button(
        tr("detect.review.delete"),
        Material2AL.DELETE_OUTLINE,
        "review-delete",
        tr("detect.review.deleteTip"),
        UiButton.Kind.DANGER,
        listOf("Del"),
    ) { deleteSelected() }
    private val addButton = button(
        tr("detect.review.add"),
        Material2AL.ADD,
        "review-add",
        tr("detect.review.addTip"),
        keys = listOf("N"),
    ) { addAfterSelected() }
    private val gapButton = button(
        tr("detect.review.nextGap"),
        Material2MZ.SKIP_NEXT,
        "review-next-gap",
        GAP_BUTTON_TIP,
        keys = listOf("G"),
    ) { nextLongGap() }
    private val swapButton = button(
        tr("detect.review.swapPlayers"),
        Material2MZ.SWAP_HORIZ,
        "review-swap",
        tr("detect.review.swapPlayersTip"),
    ) { showSwapMenu() }
    /** "Near end" with "Swap players", and "Serves" with "Switch server": a Basic point hides both (rallies only). */
    private val nearRow = JPanel(BorderLayout(8, 0)).apply {
        isOpaque = false
        add(nearLabel, BorderLayout.CENTER)
        add(swapButton, BorderLayout.EAST)
    }
    private val serverRow = JPanel(BorderLayout(8, 0)).apply {
        isOpaque = false
        add(serverLabel, BorderLayout.CENTER)
        add(serverButton, BorderLayout.EAST)
    }
    /** What the detection found in the selected point, and why it gave the winner (decision 29). */
    private val evidence = javax.swing.JTextArea().apply {
        name = "review-evidence"
        isEditable = false
        isFocusable = false
        isOpaque = false
        lineWrap = true
        wrapStyleWord = true
        font = UiKit.font(11.5f)
        foreground = Palette.FG_2
        border = BorderFactory.createEmptyBorder()
    }

    /** The evidence text can have a line for each shot. The box has a height limit, so the list of points stays in view. */
    private val evidenceBox = object : JPanel(BorderLayout()) {
        override fun getPreferredSize(): Dimension {
            val size = super.getPreferredSize()
            val limit = EVIDENCE_ROWS * evidence.getFontMetrics(evidence.font).height
            return Dimension(size.width, minOf(size.height, limit))
        }
    }.apply {
        name = "review-evidence-box"
        isOpaque = false
        add(JScrollPane(evidence).apply {
            border = BorderFactory.createEmptyBorder()
            isOpaque = false
            viewport.isOpaque = false
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBar.unitIncrement = 16
        }, BorderLayout.CENTER)
    }

    /** The note of the user about the detection of the selected point. [noteForId] is the point of the text. */
    private val noteArea = javax.swing.JTextArea(NOTE_ROWS, 20).apply {
        name = "review-note"
        lineWrap = true
        wrapStyleWord = true
        font = UiKit.font(12f)
        foreground = Palette.FG
        caretColor = Palette.FG
        background = Palette.PANEL_DIM
        border = BorderFactory.createEmptyBorder(6, 8, 6, 8)
        toolTipText = tr("detect.review.noteTip")
        addFocusListener(object : java.awt.event.FocusAdapter() {
            override fun focusLost(e: java.awt.event.FocusEvent?) = saveNote()
        })
    }
    private var noteForId: String? = null
    private val message = JLabel(" ").apply {
        name = "review-message"
        font = UiKit.font(12f)
        foreground = Palette.YELLOW
    }
    private val acceptAllButton =
        button(tr("detect.review.acceptAll"), Material2AL.DONE_ALL, "review-accept-all", tr("detect.review.acceptAllTip"), UiButton.Kind.LIME) { acceptAll() }
    private val laterButton = button(tr("detect.review.later"), null, "review-later", tr("detect.review.laterTip"), keys = listOf("Esc")) { close() }

    /** The panel of the game check: the games that do not agree with the detected server. */
    private val checkPanel = Stack(gap = 6).apply {
        name = "review-check"
        isOpaque = false
        isVisible = false
    }

    init {
        name = "detect-review"
        defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
        addWindowListener(object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent?) = close()
            override fun windowOpened(e: WindowEvent?) = focusVideo()
        })
        contentPane = JPanel(BorderLayout()).apply {
            isFocusable = true
            background = Palette.PANEL
            add(buildVideoColumn(), BorderLayout.CENTER)
            add(buildSide(), BorderLayout.EAST)
        }
        installKeys()
        list.addListSelectionListener { event ->
            if (!listSync && !event.valueIsAdjusting) {
                when (val item = list.selectedValue) {
                    is PointItem -> select(item.row.point.id, play = true)
                    is GapItem -> playGap(item.gap)
                    // A game row is not a place to select: the selection stays on its point.
                    is GameItem -> syncListSelection()
                    null -> Unit
                }
            }
        }
        expertParts += listOf(pointNote, colorsHelp)
        tabChoice.onChange { setTab(it) }
        (overlaySwitches.values + overlayMaster + courtSwitch + fastSwitch).forEach {
            it.addActionListener {
                val names = overlaySwitches.filterValues { switch -> switch.isSelected }.keys.map { layer -> layer.name }.toSet()
                host.setOverlayLayers(
                    names + listOfNotNull(
                        OVERLAY_OFF.takeUnless { overlayMaster.isSelected },
                        COURT_OFF.takeUnless { courtSwitch.isSelected },
                        FAST_ON.takeIf { fastSwitch.isSelected },
                    ),
                )
                applyOverlay()
            }
        }
        applyTab()

        player.onTimeChanged = { t -> EventQueue.invokeLater { onTime(t) } }
        player.onStatusChanged = { _ -> EventQueue.invokeLater { refreshPlayButton() } }

        owner?.iconImages?.takeIf { it.isNotEmpty() }?.let { iconImages = it }
        placeOnScreenOf(owner)

        player.load(videoFile)
        player.pause()
        player.applyPreviewAdjustments(adjustments)
        player.setRate(SessionSettings.toRate(SessionSettings.clampIndex(SessionSettings.playbackSpeedIndex)))
        reload()
        reviewStartPoint(points, selectId)?.let { select(it.id, play = false) }
        overlayTicker.start()
        overlayFile?.let(::readOverlayData)
    }

    /** Reads the overlay file in a background thread, for the court image and the overlay of the Expert tab. */
    private fun readOverlayData(file: File) {
        Thread({
            val data = runCatching { DetectOverlayData.read(file) }.getOrNull()
            EventQueue.invokeLater {
                if (!closed && data != null && overlayData == null) {
                    overlayData = data
                    refreshCourt()
                }
            }
        }, "review-overlay-read").apply { isDaemon = true }.start()
    }

    /** Gives the court panel the selected point. */
    private fun refreshCourt() {
        val point = selectedPoint()
        if (point == null) {
            courtOverlay.setPoint(null, emptyList(), emptyList(), 0, 0)
        } else {
            courtOverlay.setPoint(host.detectionOf(point.id), shotViews, overlayData?.flights.orEmpty(), point.startMs.toLong(), point.endMs.toLong())
        }
        if (!closed) drawOverlay(player.currentTimeMs(), force = true)
    }

    // ---- Layout --------------------------------------------------------------------------------------

    private fun button(
        text: String,
        ikon: org.kordamp.ikonli.Ikon?,
        componentName: String,
        tooltip: String,
        kind: UiButton.Kind = UiButton.Kind.SECONDARY,
        keys: List<String> = emptyList(),
        action: () -> Unit,
    ) = UiButton(text, ikon, kind).apply {
        name = componentName
        // The hotkey shows as key chips on the button, as in the Points tab (A74 review item 25).
        this.keys = keys
        toolTipText = tooltip
        // Space plays the video, so a button does not take the focus.
        isFocusable = false
        addActionListener { action(); focusVideo() }
    }

    private fun placeOnScreenOf(owner: Window?) {
        val config = owner?.graphicsConfiguration
            ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val screen = config.bounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        val usableWidth = screen.width - insets.left - insets.right
        val usableHeight = screen.height - insets.top - insets.bottom
        minimumSize = Dimension(MIN_WIDTH.coerceAtMost(usableWidth), MIN_HEIGHT.coerceAtMost(usableHeight))
        val width = (usableWidth * SCREEN_SHARE).toInt().coerceAtLeast(minimumSize.width)
        val height = (usableHeight * SCREEN_SHARE).toInt().coerceAtLeast(minimumSize.height)
        setBounds(screen.x + insets.left + (usableWidth - width) / 2, screen.y + insets.top + (usableHeight - height) / 2, width, height)
    }

    private fun buildVideoColumn(): JComponent {
        val video = JPanel(BorderLayout()).apply {
            background = Palette.VIDEO_BG
            add(player.component, BorderLayout.CENTER)
        }
        val hint = JLabel(tr("detect.review.barHint")).apply {
            font = UiKit.font(11.5f)
            foreground = Palette.FG_3
        }
        val controls = JPanel(BorderLayout(0, 8)).apply {
            background = Palette.OVERLAY
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
                BorderFactory.createEmptyBorder(10, 16, 12, 16),
            )
            // The overlay switches have their own line: there are many of them.
            add(JPanel(BorderLayout(0, 6)).apply {
                isOpaque = false
                add(overlayRow, BorderLayout.NORTH)
                add(hint, BorderLayout.CENTER)
                add(videoSwitches.apply {
                    add(courtSwitch)
                    add(colorsHelp)
                }, BorderLayout.EAST)
            }, BorderLayout.NORTH)
            add(bar, BorderLayout.CENTER)
        }
        // The outcome controls are right below the video, as on the Points tab (A91). The playback bar of the Points
        // tab is under the review timeline, with its own border and background.
        return JPanel(BorderLayout()).apply {
            add(video, BorderLayout.CENTER)
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                if (!roughOnly) add(markup.panel, BorderLayout.NORTH)     // A194: no winners
                add(controls, BorderLayout.CENTER)
                add(playbackBar, BorderLayout.SOUTH)
            }, BorderLayout.SOUTH)
        }
    }

    private fun buildSide(): JComponent {
        val head = Stack(pad = Insets(14, 16, 10, 16), gap = 2).apply {
            isOpaque = false
            add(JPanel(BorderLayout(8, 0)).apply {
                isOpaque = false
                add(JLabel(tr("detect.review.heading")).apply {
                    font = UiKit.font(16f, UiKit.Weight.SEMIBOLD)
                    foreground = Palette.FG
                }, BorderLayout.CENTER)
                if (!roughOnly) add(tabChoice.apply { preferredSize = Dimension(TAB_CHOICE_WIDTH, preferredSize.height) }, BorderLayout.EAST)
            })
            add(sub)
            // The warnings of the detection, for example "no court found": they tell why the points have no winners.
            // G13: all warnings, one on each line. The HDR warning shows only in the Expert tab (A85, A74 review item 9):
            // the user cannot act on it.
            val (expertOnly, all) = host.warnings().partition(::isExpertWarning)
            listOf("review-warning" to all, "review-warning-expert" to expertOnly).forEach { (id, warnings) ->
                DetectTexts.warnings(warnings)?.let { text ->
                    add(JLabel(Html.wrappedTooltip(text, SIDE_WIDTH - 32)).apply {
                        name = id
                        font = UiKit.font(12f)
                        foreground = Palette.YELLOW
                        border = BorderFactory.createEmptyBorder(6, 0, 0, 0)
                        if (id == "review-warning-expert") expertParts += this
                    })
                }
            }
        }
        val scroll = JScrollPane(list).apply {
            border = BorderFactory.createMatteBorder(1, 0, 1, 0, Palette.LINE)
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBar.unitIncrement = ROW_HEIGHT
            viewport.background = Palette.PANEL
        }
        fun pair(left: JComponent, right: JComponent) = JPanel(GridLayout(1, 2, 8, 0)).apply {
            isOpaque = false
            add(left)
            add(right)
        }
        // Fast review under the list of the points (A74 review item 28), in both tabs.
        val listBox = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(scroll, BorderLayout.CENTER)
            add(JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 16, 6)).apply {
                isOpaque = false
                border = BorderFactory.createMatteBorder(0, 0, 1, 0, Palette.LINE)
                add(fastSwitch)
            }, BorderLayout.SOUTH)
        }
        val selected = Stack(pad = Insets(12, 16, 12, 16), gap = 8).apply {
            isOpaque = false
            add(pointTitle)
            add(pointNote)
            add(nearRow)
            add(serverRow)
            add(sideLabel)
            add(checkNote)
            add(evidenceBox)
            add(JLabel(tr("detect.review.noteLabel")).apply {
                name = "review-note-label"
                font = UiKit.font(11f)
                foreground = Palette.FG_3
                expertParts += this
            })
            // A Stack gives a scroll pane the height of its text. The panel around it keeps the height of the rows.
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                name = "review-note-box"
                expertParts += this
                val insets = noteArea.insets
                val rowsHeight = NOTE_ROWS * noteArea.getFontMetrics(noteArea.font).height + insets.top + insets.bottom + 2
                preferredSize = java.awt.Dimension(100, rowsHeight)
                add(JScrollPane(noteArea).apply {
                    border = BorderFactory.createLineBorder(Palette.LINE)
                    horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
                }, BorderLayout.CENTER)
            })
            add(pair(acceptButton, deleteButton))
            add(pair(addButton, gapButton))
            add(message)
        }
        val footer = Stack(pad = Insets(12, 16, 14, 16), gap = 8).apply {
            isOpaque = true
            background = Palette.OVERLAY
            border = BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE)
            add(checkPanel)
            add(acceptAllButton)
            add(laterButton)
        }
        return JPanel(BorderLayout()).apply {
            name = "review-side"
            background = Palette.PANEL
            border = BorderFactory.createMatteBorder(0, 1, 0, 0, Palette.LINE)
            preferredSize = Dimension(SIDE_WIDTH, 100)
            add(head, BorderLayout.NORTH)
            add(listBox, BorderLayout.CENTER)
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                add(selected, BorderLayout.CENTER)
                add(footer, BorderLayout.SOUTH)
            }, BorderLayout.SOUTH)
        }
    }

    private fun installKeys() {
        val root = rootPane
        fun bind(key: String, action: () -> Unit) {
            val id = "review.$key"
            root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), id)
            root.actionMap.put(id, object : AbstractAction() {
                override fun actionPerformed(e: ActionEvent?) {
                    // The note field gets the keys. Escape goes back to the keys of the window.
                    if (java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner === noteArea) {
                        if (key == "ESCAPE") focusVideo()
                        return
                    }
                    // An open menu gets the keys. Escape closes the menu, and not the window.
                    val menus = javax.swing.MenuSelectionManager.defaultManager()
                    if (menus.selectedPath.isNotEmpty()) {
                        if (key == "ESCAPE") menus.clearSelectedPath()
                        return
                    }
                    action()
                }
            })
        }
        bind("SPACE") { togglePlay() }
        // Up and Down change the speed, as in the Points tab (presets go from high to low).
        bind("UP") { changeSpeedBy(-1) }
        bind("DOWN") { changeSpeedBy(1) }
        // Enter accepts the selected point and goes to the next point. The buttons of the window do not take the
        // focus, so Enter presses no button. In the note field, Enter is a new line.
        bind("ENTER") { acceptAndNext() }
        bind("LEFT") { playbackBar.flashSeek(-STEP_MS); nudge(-STEP_MS) }
        bind("RIGHT") { playbackBar.flashSeek(STEP_MS); nudge(STEP_MS) }
        bind("shift LEFT") { playbackBar.flashSeek(-LONG_STEP_MS); nudge(-LONG_STEP_MS) }
        bind("shift RIGHT") { playbackBar.flashSeek(LONG_STEP_MS); nudge(LONG_STEP_MS) }
        bind("F") { toggleFrameStep() }
        bind("V") { if (expert && overlayRow.isVisible && overlayMaster.isEnabled) overlayMaster.doClick() }
        bind("I") { setStartHere() }
        bind("O") { setEndHere() }
        // Q, W, E, the ending keys, X, and L: the keys of the outcome markup, as in the Points tab (A85). R accepts the
        // point and goes to the next point, as R goes to the next point in the Points tab (A74 review item 25). The
        // review does not bind Shift+R, Ctrl+R, or Ctrl+Shift+R.
        if (!roughOnly) markup.keys().forEach { key -> bind(key.stroke) { key.action() } }
        bind("R") { acceptAndNext() }
        bind("N") { addAfterSelected() }
        bind("G") { nextLongGap() }
        if (!roughOnly) bind("S") { switchServer() }
        bind("DELETE") { deleteSelected() }
        bind("ctrl Z") { undoLast() }
        bind("ESCAPE") { close() }
    }

    private fun focusVideo() {
        contentPane.requestFocusInWindow()
    }

    // ---- State ---------------------------------------------------------------------------------------

    private fun selectedPoint(): PointV1? = points.firstOrNull { it.id == selectedId }

    /** The Points tab calls it after the clips of the project changed. */
    fun pointsChanged() {
        if (!closed) reload()
    }

    /** Reads the clips of the project again and shows them. The selection stays, or goes to the nearest clip. */
    private fun reload() {
        val before = selectedPoint()
        points = host.points()
        if (points.none { it.id == selectedId }) {
            selectedId = before?.let { old -> points.minByOrNull { abs(it.startMs - old.startMs) }?.id }
        }
        listSync = true
        try {
            val gaps = ReviewGaps.gaps(points)
            val gameEnds = host.gameEnds()
            gapRows = ReviewGaps.gapRows(
                points, gameEnds, host::detectedServerOf, { host.detectedServeSideOf(it)?.text }, gapClosed,
            )
            if (gapRows.none { it.key == selectedGap }) selectedGap = null
            // A run that starts at a place that the user closed ("No point is missing here") has no server tag either:
            // one warning, and one close for it.
            val serveChecks = ReviewServeCheck.places(
                points.map { it.id },
                points.associate { it.id to serveCheck(it.id) },
                points.filter { it.auto?.checked == true }.map { it.id }.toSet(),
            ).mapValues { (_, check) ->
                if (check.serverFrom in checkClosed) check.copy(serverPlace = ReviewServeCheck.Place.NONE, serverFrom = null) else check
            }
            val rows = points.mapIndexed { index, point ->
                Row(
                    index + 1, point, host.winnerOf(point.id), gaps[index],
                    markup.isServeFault(point), serveChecks.getValue(point.id), host.detectedServerOf(point.id),
                )
            }
            checks = rows.associate { it.point.id to it.check }
            // A gap row goes between the two points of its gap (A92). A game row goes after the last point of its game
            // ("Game markers"), up to the first point with no winner.
            val gapsBefore = gapRows.associateBy { it.afterIndex }
            val marks = ReviewGameMarks.shown(
                rows.map { it.point.id },
                rows.map { it.fault || it.winner == Outcome.P1 || it.winner == Outcome.P2 },
                host.gameMarks(),
            )
            // The server places ("Server markers", the game 11 report): the same places as the check panel, computed
            // again at each change, so the list, the panel and "Go" agree.
            val decided = rows.indexOfFirst { !(it.fault || it.winner == Outcome.P1 || it.winner == Outcome.P2) }.takeIf { it >= 0 } ?: rows.size
            serverPlaces = ReviewServerPlaces.of(
                rows.map { it.point.id }, decided, rows.associate { it.point.id to it.detectedServer }, host.gamePlaces(),
                ReviewGameCheck.items(points, host.gameEnds(), host::serverOf, host::detectedServerOf), checkClosed,
                host.handServers(), host.scoreOverrides(),
            )
            val placeIds = serverPlaces.map { it.pointId }.toSet()
            val items = rows.map { it.copy(midGame = it.point.id in placeIds) }.flatMapIndexed { index, row ->
                listOfNotNull(gapsBefore[index]?.let(::GapItem), PointItem(row), marks[row.point.id]?.let { GameItem(it) })
            }
            if (model.size != items.size) {
                model.clear()
                items.forEach(model::addElement)
            } else {
                items.forEachIndexed { index, item -> if (model[index] != item) model[index] = item }
            }
            syncListSelection()
        } finally {
            listSync = false
        }
        // The check panel and the place text of the selected point follow each change at once.
        refreshCheck()
        // A new winner changes the score on the board.
        if (!closed) drawOverlay(player.currentTimeMs(), force = true)
        refresh()
    }

    private fun refresh() {
        val point = selectedPoint()
        val total = player.totalDurationMs().takeIf { it > 0 } ?: points.lastOrNull()?.endMs?.toLong()?.plus(WINDOW_PAD_MS) ?: 1L
        if (point == null) {
            shownRange = null
            bar.setState(0, 1, null, null, 0, 1, emptyList())
        } else {
            val index = points.indexOf(point)
            val minStart = points.getOrNull(index - 1)?.endMs?.toLong() ?: 0L
            val maxEnd = points.getOrNull(index + 1)?.startMs?.toLong() ?: total
            val gap = gapView?.takeIf { it.first == point.id }?.second
            val windowStart = (point.startMs - WINDOW_PAD_MS).coerceAtLeast(0)
            val windowEnd = (maxOf(point.endMs.toLong(), gap?.last ?: 0L) + WINDOW_PAD_MS).coerceAtMost(total.coerceAtLeast(point.endMs.toLong()))
            shownRange = windowStart..windowEnd
            bar.setState(
                windowStart,
                windowEnd,
                point.startMs.toLong(),
                point.endMs.toLong(),
                minStart,
                maxEnd,
                points.filter { it.id != point.id }.map { it.startMs.toLong()..it.endMs.toLong() },
            )
        }
        val auto = points.filter { it.auto != null }
        val open = auto.count { it.auto?.checked == false }
        val countText = if (open > 0) {
            tr("detect.review.toReview", "open" to open, "count" to points.size)
        } else {
            tr("detect.review.allReviewed", "count" to points.size)
        }
        sub.text = countText + ReviewServeCheck.headerText(checks.values)
        sub.toolTipText = ReviewServeCheck.HEADER_TIP.takeIf { checks.values.any { it.marked } }
        pointTitle.text = point?.let {
            val number = points.indexOf(it) + 1
            val start = Timecode.format(it.startMs.toLong())
            val length = seconds(it.endMs - it.startMs)
            if (markup.isServeFault(it)) {
                tr("detect.review.pointTitleFault", "number" to number, "start" to start, "length" to length)
            } else {
                tr("detect.review.pointTitle", "number" to number, "start" to start, "length" to length)
            }
        } ?: tr("detect.review.noPoint")
        pointNote.text = when {
            point == null -> " "
            point.auto == null -> tr("detect.review.addedByYou")
            point.auto.checked -> tr("detect.review.noteReviewed", "note" to DetectTexts.rowNote(point.auto))
            else -> DetectTexts.rowNote(point.auto)
        }
        val near = point?.let { host.nearPlayerOf(it.id) }
        val rally = point?.let { host.detectionOf(it.id) }
        shotsShown = point?.let { host.levelOf(it.id) }.let { it == null || it == DetectLevel.ADVANCED }
        shotViews = rally?.takeIf { shotsShown }?.let { ShotViews.of(it, near, host.players) }.orEmpty()
        placeCourtSwitch()
        refreshShots()
        refreshCourt()
        evidence.text = when {
            rally != null -> (listOfNotNull(PointConfidence.text(rally)) + EvidenceTexts.lines(rally, near, host.players)).joinToString("\n")
            point?.auto != null -> tr("detect.review.noDetectionData")
            else -> ""
        }
        evidence.caretPosition = 0
        evidenceBox.isVisible = expert && evidence.text.isNotEmpty()
        if (noteForId != point?.id) {
            saveNote()
            noteForId = point?.id
            noteArea.text = point?.let { host.noteOf(it.id) }.orEmpty()
            noteArea.caretPosition = 0
        }
        noteArea.isEnabled = point != null
        nearLabel.text = when {
            near != null -> tr("detect.review.near", "name" to host.players.name(near))
            point?.auto != null -> tr("detect.review.nearUnknown")
            else -> " "
        }
        nearLabel.icon = near?.let { PlayerDot(host.players.color(it)) }
        val server = point?.let { host.serverOf(it.id) }
        val detectedServer = point?.let { host.detectedServerOf(it.id) }
        val serverOff = server != null && detectedServer != null && detectedServer != server
        serverLabel.text = when {
            point == null -> " "
            server != null && detectedServer != null && serverOff -> tr(
                "detect.review.servesDetected",
                "name" to host.players.name(server), "detected" to host.players.name(detectedServer),
            )
            server != null -> tr("detect.review.serves", "name" to host.players.name(server))
            else -> tr("detect.review.servesUnknown")
        }
        serverLabel.icon = server?.let { PlayerDot(host.players.color(it)) }
        serverLabel.foreground = if (serverOff) Palette.YELLOW else Palette.FG
        val scoreSide = point?.let { host.scoreServeSideOf(it.id) }
        val detectedSide = point?.let { host.detectedServeSideOf(it.id) }
        sideLabel.text = if (point == null) " " else ReviewServeCheck.sideText(scoreSide, detectedSide)
        sideLabel.foreground = if (point != null && checks[point.id]?.sideOff == true) Palette.YELLOW else Palette.FG
        val note = when {
            point == null -> " "
            // Server markers: a click on the red row shows the same text as its warning sign and the check panel.
            else -> serverPlaces.firstOrNull { it.pointId == point.id }?.let(::placeText)
                ?: checks[point.id]?.let { ReviewServeCheck.noteText(point.id, it, ::numberOf) } ?: " "
        }
        // A place text has 2 or 3 sentences: it wraps, so the user can read all of it.
        if (note.isBlank()) checkNote.text = note else Html.setWrapped(checkNote, note, PLACE_TEXT_WIDTH)
        serverButton.isEnabled = point != null && point.endMs > point.startMs
        // A Basic result gives rallies only (no near end, no server, no serve side): the window hides those lines.
        // The serve button under the video stays for all levels.
        val basic = roughOnly || point?.let { host.levelOf(it.id) } == DetectLevel.BASIC
        listOf(nearRow, nearLabel, swapButton, serverRow, serverLabel, serverButton, sideLabel).forEach { it.isVisible = !basic }
        markup.pointId = point?.id
        acceptButton.isEnabled = point != null
        deleteButton.isEnabled = point != null
        addButton.isEnabled = point != null
        swapButton.isEnabled = auto.isNotEmpty()
        acceptAllButton.isEnabled = points.isNotEmpty()
        gapButton.isEnabled = gapRows.isNotEmpty()
        gapButton.toolTipText = tr("detect.review.nextGapTipCount", "count" to gapRows.size)
        refreshPlayButton()
    }

    private fun refreshPlayButton() {
        playbackBar.setPlaying(player.status() == PlayerStatus.PLAYING)
    }

    /** Saves the text of the note field for its point, when the text is new. */
    private fun saveNote() {
        val id = noteForId ?: return
        val text = noteArea.text.trim()
        if (text != host.noteOf(id)) host.setNote(id, text)
    }

    private fun say(text: String) {
        message.text = text.ifEmpty { " " }
    }

    private fun seconds(ms: Int) = tr("detect.review.seconds", "seconds" to String.format(Locale.ROOT, "%.1f", ms / 1000.0))

    private fun showTime(ms: Long) {
        bar.setPlayhead(ms)
        playbackBar.setTime(ms, player.totalDurationMs())
        courtOverlay.setTime(ms)
    }

    /** Selects the row of the selected gap row, or else of the selected point, and brings it into view. */
    private fun syncListSelection() {
        val before = listSync
        listSync = true
        try {
            val index = (0 until model.size).firstOrNull { index ->
                when (val item = model[index]) {
                    is GapItem -> selectedGap != null && item.gap.key == selectedGap
                    is PointItem -> selectedGap == null && item.row.point.id == selectedId
                    is GameItem -> false
                }
            }
            if (index == null) {
                list.clearSelection()
            } else {
                list.selectedIndex = index
                list.ensureIndexIsVisible(index)
            }
        } finally {
            listSync = before
        }
    }

    // ---- Actions -------------------------------------------------------------------------------------

    /** Selects the clip with [id], brings its row into view, and shows its start. With [play], it plays the clip. */
    private fun select(id: String, play: Boolean) {
        val point = points.firstOrNull { it.id == id } ?: return
        selectedId = id
        selectedGap = null
        gapView = null
        say("")
        syncListSelection()
        refresh()
        val start = playStart(point)
        player.seek(start)
        showTime(start)
        if (play) {
            stopAtMs = point.endMs.toLong()
            player.play()
        } else {
            stopAtMs = null
            player.pause()
        }
        refreshPlayButton()
    }

    /**
     * Space: pauses, or plays (A91). Before the end of the selected clip, the playback pauses at the end of the clip.
     * From the end of the clip, it plays on to the end of the shown range and pauses there. At the end of the shown
     * range, Play shows the clip again.
     */
    private fun togglePlay() {
        if (player.status() == PlayerStatus.PLAYING) {
            stopAtMs = null
            player.pause()
        } else {
            val point = selectedPoint()
            val range = shownRange
            val now = player.currentTimeMs()
            if (point != null && range != null && (now >= range.last - END_NEAR_MS || now < range.first)) {
                val start = playStart(point)
                player.seek(start)
                showTime(start)
                stopAtMs = stopFor(start)
            } else {
                stopAtMs = stopFor(now)
            }
            player.play()
        }
        refreshPlayButton()
    }

    /** Where the playback of [point] starts: its start, or with Fast review [FAST_LEAD_MS] before its end. */
    private fun playStart(point: PointV1): Long {
        val start = point.startMs.toLong()
        return if (fastSwitch.isSelected) maxOf(start, point.endMs.toLong() - FAST_LEAD_MS) else start
    }

    /**
     * The time where the playback from [nowMs] pauses (A91): the end of the selected clip when [nowMs] is before it
     * (more than [END_NEAR_MS]), else the end of the shown range. Null when no point is selected.
     */
    private fun stopFor(nowMs: Long): Long? {
        val point = selectedPoint() ?: return null
        val end = shownRange?.last
        return if (nowMs < point.endMs - END_NEAR_MS) point.endMs.toLong() else end
    }

    /** [ms] in the shown range (A91). */
    private fun inRange(ms: Long): Long = shownRange?.let { ms.coerceIn(it.first, it.last) } ?: ms.coerceAtLeast(0)

    /** Moves the playhead to [ms] in the shown range. During playback, the stop time changes with it (A91). */
    private fun seekInRange(ms: Long) {
        val target = inRange(ms)
        player.seek(target)
        showTime(target)
        stopAtMs = if (player.status() == PlayerStatus.PLAYING) stopFor(target) else null
    }

    /** Gives the speed preset [index] to the player and keeps it for the session. */
    private fun setSpeedIndex(index: Int) {
        val clamped = SessionSettings.clampIndex(index)
        SessionSettings.playbackSpeedIndex = clamped
        player.setRate(SessionSettings.toRate(clamped))
        playbackBar.speed.setSpeedIndex(clamped)
    }

    private fun changeSpeedBy(delta: Int) {
        setSpeedIndex(SessionSettings.playbackSpeedIndex + delta)
    }

    private fun toggleFrameStep() {
        SessionSettings.frameStepWhenPaused = !SessionSettings.frameStepWhenPaused
        playbackBar.frameStep.on = SessionSettings.frameStepWhenPaused
    }

    /** A step of the playhead. It stays in the shown range (A91). */
    private fun nudge(deltaMs: Long) {
        // With Frame step on, a step of 1 s is a step of one frame while the video is paused (as in the Points tab).
        if (abs(deltaMs) == STEP_MS && SessionSettings.frameStepWhenPaused && player.status() != PlayerStatus.PLAYING) {
            stopAtMs = null
            val range = shownRange
            showTime(
                if (deltaMs > 0) player.stepFrameForward(range?.last ?: Long.MAX_VALUE)
                else player.stepFrameBackward(range?.first ?: 0L),
            )
            return
        }
        seekInRange(player.currentTimeMs() + deltaMs)
    }

    /** The time event of the player. Internal for tests. */
    internal fun onTime(sourceMs: Long) {
        if (closed) return
        showTime(sourceMs)
        val stop = stopAtMs
        val range = shownRange
        if (stop != null && sourceMs >= stop) {
            stopAtMs = null
            player.pause()
            refreshPlayButton()
        } else if (range != null && player.status() == PlayerStatus.PLAYING && sourceMs > range.last) {
            // A play with no stop time (for example a play that the user started in the player) stays in the range.
            stopAtMs = null
            player.pause()
            player.seek(range.last)
            showTime(range.last)
            refreshPlayButton()
        }
    }

    private fun setStartHere() {
        val point = selectedPoint() ?: return
        commitBounds(player.currentTimeMs(), point.endMs.toLong())
    }

    private fun setEndHere() {
        val point = selectedPoint() ?: return
        commitBounds(point.startMs.toLong(), player.currentTimeMs())
    }

    private fun commitBounds(startMs: Long, endMs: Long) {
        val point = selectedPoint() ?: return
        if (startMs == point.startMs.toLong() && endMs == point.endMs.toLong()) return
        stopAtMs = null
        if (host.setBounds(point.id, startMs, endMs)) {
            say("")
            host.markChecked(listOf(point.id))
        } else {
            say(tr("detect.review.badBounds"))
        }
        reload()
    }

    private fun showSwapMenu() {
        val menu = javax.swing.JPopupMenu().apply { name = "review-swap-menu" }
        SwapScope.entries.forEach { scope ->
            menu.add(javax.swing.JMenuItem(scope.text).apply {
                name = "review-swap-${scope.name.lowercase(Locale.ROOT)}"
                isEnabled = scope == SwapScope.ALL || selectedPoint()?.auto != null
                addActionListener { swapPlayers(scope); focusVideo() }
            })
        }
        menu.show(swapButton, 0, swapButton.height)
    }

    /**
     * Gives the automatic points of [scope] the other player at the near end and the other winner (decision 27). It
     * is not a review of the points: their dots stay.
     */
    internal fun swapPlayers(scope: SwapScope) {
        val current = selectedPoint()
        val auto = points.filter { it.auto != null }
        val ids = when (scope) {
            SwapScope.POINT -> listOfNotNull(current?.takeIf { it.auto != null })
            SwapScope.FROM_POINT -> if (current == null) emptyList() else auto.filter { it.startMs >= current.startMs }
            SwapScope.ALL -> auto
        }.map { it.id }.toSet()
        if (ids.isEmpty()) return
        host.swapWinners(ids)
        reload()
        say(tr("detect.review.swapped", "count" to ids.size))
    }

    /** S: the other player serves the selected point. */
    private fun switchServer() {
        val point = selectedPoint() ?: return
        if (!serverButton.isEnabled) return
        host.switchServer(point.id)
        reload()
    }

    /** Accepts the selected clip, and plays the next clip to review after it. After the last, it goes to the first. */
    private fun acceptAndNext() {
        val current = selectedPoint() ?: return
        host.markChecked(listOf(current.id))
        reload()
        val open = points.filter { it.auto?.checked == false }
        val next = open.firstOrNull { it.startMs > current.startMs } ?: open.firstOrNull()
        if (next != null) select(next.id, play = true) else say(tr("detect.review.allDone"))
    }

    /**
     * Delete: an automatic point goes with no question, and the project records it as declined. Ctrl+Z puts it back.
     * A point that the user added needs a confirmation.
     */
    private fun deleteSelected() {
        val point = selectedPoint() ?: return
        player.pause()
        if (point.auto == null) {
            val name = Timecode.format(point.startMs.toLong()) + " - " + Timecode.format(point.endMs.toLong())
            val confirmed = MessageDialog.confirm(
                this,
                tr("detect.review.deleteDialog.title"),
                tr("detect.review.deleteDialog.message", "range" to name),
                confirmLabel = tr("detect.review.deleteDialog.confirm"),
                destructive = true,
                confirmKeys = true,
            )
            if (!confirmed) return
        }
        val index = points.indexOf(point)
        val next = points.getOrNull(index + 1) ?: points.getOrNull(index - 1)
        val winner = host.winnerOf(point.id)
        if (point.auto != null) host.declinePoint(point.id) else host.deletePoint(point.id)
        undoSteps.addLast(UndoStep.Deleted(point, winner))
        selectedId = next?.id
        reload()
        next?.let { select(it.id, play = false) }
        say(tr("detect.review.deleted", "number" to index + 1))
    }

    /** Ctrl+Z: undoes the last delete (puts the point back) or the last add (removes the new point). */
    internal fun undoLast() {
        when (val step = undoSteps.removeLastOrNull()) {
            null -> say(tr("detect.review.nothingToUndo"))
            is UndoStep.Deleted -> undoDelete(step)
            is UndoStep.Added -> undoAdd(step)
        }
    }

    private fun undoDelete(step: UndoStep.Deleted) {
        if (!host.restorePoint(step.point, step.winner)) {
            say(tr("detect.review.restoreFailed"))
            return
        }
        reload()
        select(step.point.id, play = false)
        say(tr("detect.review.restored"))
    }

    private fun undoAdd(step: UndoStep.Added) {
        player.pause()
        if (points.none { it.id == step.pointId }) {
            say(tr("detect.review.addedGone"))
            return
        }
        host.deletePoint(step.pointId)
        reload()
        step.afterId.let { if (points.any { p -> p.id == it }) select(it, play = false) }
        say(tr("detect.review.addRemoved"))
    }

    /**
     * N, "Add point after this one" (A93): adds a point after the selected point, in the range of
     * [ReviewAdd.rangeAfter] (up to the next point, or 15 s when no point comes after it). The new point is selected
     * and plays from its start; it has no winner. Ctrl+Z removes it.
     */
    internal fun addAfterSelected() {
        selectedPoint()?.let { addAfter(it.id) }
    }

    /**
     * Adds a point after the point [beforeId] with the rule of [addAfterSelected]. "Add point after this one" and
     * "Add a point here" of a gap row (A92) use this one path, so Ctrl+Z works the same for both.
     */
    internal fun addAfter(beforeId: String) {
        val point = points.firstOrNull { it.id == beforeId } ?: return
        val next = points.getOrNull(points.indexOf(point) + 1)
        val range = ReviewAdd.rangeAfter(point.endMs.toLong(), next?.startMs?.toLong(), player.totalDurationMs())
        val id = range?.let { host.addPoint(it.first, it.last) }
        if (id == null) {
            say(tr("detect.review.noRoom"))
            return
        }
        undoSteps.addLast(UndoStep.Added(id, point.id))
        playedGapBefore = null
        reload()
        select(id, play = true)
        say(tr("detect.review.added"))
    }

    /** A step that Ctrl+Z undoes. */
    private sealed interface UndoStep {
        data class Deleted(val point: PointV1, val winner: Outcome) : UndoStep

        /** [afterId]: the point that was selected when the user added [pointId]. */
        data class Added(val pointId: String, val afterId: String) : UndoStep
    }

    /**
     * G: goes to the next open gap row after the playhead (after the last row, the first row), and plays its gap
     * (A92). The playback pauses at the start of the point after the gap.
     */
    internal fun nextLongGap() {
        if (gapRows.isEmpty()) {
            say(tr("detect.review.noGap"))
            return
        }
        val now = player.currentTimeMs()
        val next = gapRows.firstOrNull { row -> (points.getOrNull(row.afterIndex - 1)?.endMs ?: 0) > now + END_NEAR_MS } ?: gapRows.first()
        playGap(next)
    }

    /** Selects the gap row [gap] and plays its gap. The side shows the point before the gap. */
    private fun playGap(gap: ReviewGaps.GapRow) {
        playGapBefore(gap.afterIndex)
        playedGapBefore = gap.afterId
        selectedGap = gap.key
        syncListSelection()
        val number = gapRows.indexOfFirst { it.key == gap.key } + 1
        // The row shows the reasons: the message stays short.
        say(
            tr(
                "detect.review.gapPlayed",
                "number" to number, "total" to gapRows.size, "point" to gap.afterIndex + 1, "add" to GapAction.ADD.text,
            ),
        )
    }

    /** The actions of a gap row (A92). */
    internal enum class GapAction {
        PLAY,
        ADD,
        CLOSE;

        val text: String
            get() = when (this) {
                PLAY -> tr("detect.review.gap.play")
                ADD -> tr("detect.review.gap.add")
                CLOSE -> tr("detect.review.gap.close")
            }

        val tip: String
            get() = when (this) {
                PLAY -> tr("detect.review.gap.playTip")
                ADD -> tr("detect.review.gap.addTip")
                CLOSE -> tr("detect.review.gap.closeTip")
            }
    }

    /** Runs the action [action] of the gap row [gap]. */
    internal fun runGapAction(gap: ReviewGaps.GapRow, action: GapAction) {
        when (action) {
            GapAction.PLAY -> playGap(gap)
            // The path of "Add point after this one" (A93): the same range rule and the same Ctrl+Z step.
            GapAction.ADD -> addAfter(gap.beforeId)
            GapAction.CLOSE -> {
                gapClosed += gap.key
                if (selectedGap == gap.key) selectedGap = null
                reload()
                say(tr("detect.review.gapClosed"))
            }
        }
    }

    /** For tests: runs [action] on the open gap row with the key [key] ("beforeId|afterId"). */
    internal fun gapAction(key: String, action: GapAction) {
        gapRows.firstOrNull { it.key == key }?.let { runGapAction(it, action) }
    }

    /** The keys of the open gap rows, in the order of the list. For tests. */
    internal val gapKeys: List<String> get() = gapRows.map { it.key }

    /** The area of the button [action] of the gap row at the list index [index], in list coordinates, or null. */
    internal fun gapButtonBounds(index: Int, action: GapAction): Rectangle? {
        if (model.getElementAt(index) !is GapItem) return null
        val cell = list.getCellBounds(index, index) ?: return null
        return gapChips(cell.height).firstOrNull { it.first == action }?.second?.let {
            Rectangle(cell.x + it.x, cell.y + it.y, it.width, it.height)
        }
    }

    /** The tip of the warning sign of a server place row at [x], [y] of the list, or null ("Server markers"). */
    internal fun serverPlaceTipAt(x: Int, y: Int): String? {
        val index = list.locationToIndex(java.awt.Point(x, y)).takeIf { it >= 0 } ?: return null
        if (list.getCellBounds(index, index)?.contains(x, y) != true) return null
        val row = (model.getElementAt(index) as? PointItem)?.row?.takeIf { it.midGame } ?: return null
        val sign = midGameSignX(row)
        if (x !in sign - 6..sign + SIGN_SIZE + 6) return null
        return serverPlaces.firstOrNull { it.pointId == row.point.id }?.let(::placeText)
    }

    /** The gap row and the action of the button at [x], [y] of the list, or null. */
    private fun gapActionAt(x: Int, y: Int): Pair<ReviewGaps.GapRow, GapAction>? {
        val index = list.locationToIndex(java.awt.Point(x, y)).takeIf { it >= 0 } ?: return null
        val item = model.getElementAt(index) as? GapItem ?: return null
        val cell = list.getCellBounds(index, index) ?: return null
        if (y < cell.y || y >= cell.y + cell.height) return null
        return gapChips(cell.height).firstOrNull { it.second.contains(x - cell.x, y - cell.y) }?.let { item.gap to it.first }
    }

    /** The buttons of a gap row of the height [height], in row coordinates: a line at the bottom of the row. */
    private fun gapChips(height: Int): List<Pair<GapAction, Rectangle>> {
        val metrics = list.getFontMetrics(GAP_CHIP_FONT)
        var x = GAP_TEXT_X
        val y = height - GAP_CHIP_BOTTOM - GAP_CHIP_HEIGHT
        return GapAction.entries.map { action ->
            val width = metrics.stringWidth(action.text) + 2 * GAP_CHIP_PAD + (if (action == GapAction.PLAY) GAP_PLAY_ICON else 0)
            (action to Rectangle(x, y, width, GAP_CHIP_HEIGHT)).also { x += width + GAP_CHIP_GAP }
        }
    }

    /**
     * Selects the point before the point at [index], and plays the gap between them. The playback pauses at the start
     * of the point at [index]. For the first point, it plays the point.
     */
    private fun playGapBefore(index: Int) {
        val after = points.getOrNull(index) ?: return
        val before = points.getOrNull(index - 1)
        if (before == null) {
            select(after.id, play = true)
            return
        }
        select(before.id, play = false)
        gapView = before.id to before.endMs.toLong()..after.startMs.toLong()
        refresh()
        player.seek(before.endMs.toLong())
        showTime(before.endMs.toLong())
        stopAtMs = after.startMs.toLong()
        player.play()
        refreshPlayButton()
    }

    /**
     * "Accept all points and close" (option A of the audit): first the game check. When games do not agree with the
     * detected server, the check panel lists them, and the window stays open. A second click closes the window.
     */
    internal fun acceptAll() {
        if (!checkShown) {
            // The places of the current points and score (the game 11 report: never a stale check).
            reload()
            // A194: the release view has no servers, so no game check
            if (!roughOnly && serverPlaces.isNotEmpty()) {
                checkShown = true
                refreshCheck()
                player.pause()
                refreshPlayButton()
                say("")
                return
            }
        }
        host.markChecked(points.filter { it.auto != null }.map { it.id })
        close()
    }

    /**
     * Shows the server places ([serverPlaces], computed again by each reload) in the check panel: one line for each place,
     * in plain words, with "Go" (selects the point of the place) and "No point is missing here" (closes the place).
     */
    private fun refreshCheck() {
        if (!checkShown) return
        checkPanel.removeAll()
        val title = if (serverPlaces.isEmpty()) {
            tr("detect.review.check.allAgree")
        } else {
            tr("detect.review.check.places", "count" to serverPlaces.size)
        }
        checkPanel.add(JLabel(title).apply {
            name = "review-check-title"
            font = UiKit.font(13f, UiKit.Weight.SEMIBOLD)
            foreground = if (serverPlaces.isEmpty()) Palette.GREEN else Palette.YELLOW
            // The list of the points needs the height: the explanation is a tooltip.
            toolTipText = Html.wrappedTooltip(CHECK_HINT, SIDE_WIDTH)
        })
        serverPlaces.forEachIndexed { index, place ->
            val text = placeText(place)
            // The text has the full width, and the buttons are below it: the text has 2 or 3 sentences.
            checkPanel.add(JPanel(BorderLayout(0, 4)).apply {
                isOpaque = false
                add(JLabel().apply {
                    name = "review-check-item-${index + 1}"
                    font = UiKit.font(12f)
                    foreground = Palette.FG
                    Html.setWrapped(this, text, PLACE_TEXT_WIDTH)
                }, BorderLayout.CENTER)
                add(JPanel(FlowLayout(FlowLayout.RIGHT, 6, 0)).apply {
                    isOpaque = false
                    // "Go" selects the point of the place: its row is the red row with the warning sign, and the note
                    // under the point title says the same text. It does not play a gap.
                    add(button(tr("detect.review.check.go"), Material2MZ.PLAY_ARROW, "review-check-go-${index + 1}", tr("detect.review.check.goTip", "number" to place.index + 1)) {
                        select(place.pointId, play = true)
                    })
                    add(button(tr("detect.review.check.close"), null, "review-check-close-${index + 1}", tr("detect.review.check.closeTip")) {
                        checkClosed += place.pointId
                        reload()
                    })
                }, BorderLayout.SOUTH)
            })
        }
        checkPanel.isVisible = true
        acceptAllButton.text = if (serverPlaces.isEmpty()) tr("detect.review.acceptAll") else tr("detect.review.acceptAllAnyway")
        checkPanel.revalidate()
        checkPanel.repaint()
    }

    // ---- Overlay -------------------------------------------------------------------------------------

    /** The rows of the color help: a color (null for a title row) and its meaning. */
    internal fun colorRows(): List<Pair<Color?, String>> = listOf(
        null to tr("detect.review.colors.bar"),
        Palette.LIME to tr("detect.review.colors.selected"),
        Palette.LINE_3 to tr("detect.review.colors.others"),
        null to tr("detect.review.colors.upperTrack"),
        host.players.p1Color to host.players.p1Name,
        host.players.p2Color to host.players.p2Name,
        null to tr("detect.review.colors.lowerTrack"),
        Palette.FG to tr("detect.review.colors.hitSeen"),
        Palette.BLUE to tr("detect.review.colors.ballBack"),
        Palette.FG_3 to tr("detect.review.colors.hitNotSeen"),
        null to tr("detect.review.colors.endLine"),
        Palette.GREEN to tr("detect.review.colors.in"),
        Palette.RED to tr("detect.review.colors.out"),
        Palette.YELLOW to tr("detect.review.colors.net"),
        null to tr("detect.review.colors.brokenLine"),
        null to tr("detect.review.colors.noLine", "shots" to OverlayLayer.SHOTS.text),
        // A92: the marks of the point list. The row tooltips say the same.
        null to tr("detect.review.colors.list"),
        Palette.BLUE to tr("detect.review.colors.dot"),
        Palette.GREEN to tr("detect.review.colors.checkMark"),
        Palette.RED to tr("detect.review.colors.serverTag", "fromHere" to tr("detect.serve.tagFrom"), "server" to tr("detect.serve.tag")),
        Palette.RED to tr("review.colors.midGame"),
        null to tr("review.colors.serverRing"),
        Palette.YELLOW to tr("detect.review.colors.gapRow"),
        null to tr("detect.review.colors.longGap", "longGap" to ReviewGaps.LONG_TEXT),
        null to tr("detect.review.colors.sameSide", "sameSide" to ReviewGaps.SAME_SIDE_TEXT),
        null to tr("detect.review.colors.gapText"),
    )

    private fun showColorsHelp() {
        val panel = JPanel(GridLayout(0, 1, 0, 4)).apply {
            name = "review-colors-panel"
            background = Palette.OVERLAY
            border = BorderFactory.createEmptyBorder(10, 14, 10, 14)
            colorRows().forEach { (color, text) ->
                add(JLabel(text).apply {
                    font = UiKit.font(12f)
                    foreground = if (color == null) Palette.FG_2 else Palette.FG
                    if (color != null) {
                        icon = PlayerDot(color)
                        iconTextGap = 8
                    }
                })
            }
        }
        javax.swing.JPopupMenu().apply {
            border = BorderFactory.createLineBorder(Palette.LINE)
            add(panel)
            show(colorsHelp, 0, -preferredSize.height - 4)
        }
    }

    /** Opens [next], and keeps it for the next time. */
    internal fun setTab(next: ReviewTab) {
        if (next == tab) return
        saveNote()
        tab = next
        host.setReviewTab(next.name)
        applyTab()
        focusVideo()
    }

    /** Shows the parts of the open tab. The User tab has no evidence, no detection note, and no overlay. */
    private fun applyTab() {
        tabChoice.selected = tab
        expertParts.forEach { it.isVisible = expert }
        overlayRow.isVisible = expert && overlayInfo != null
        if (!expert) overlayDialog?.isVisible = false
        placeCourtSwitch()
        applyOverlay()
        reload()
        contentPane.revalidate()
        contentPane.repaint()
    }

    private fun showOverlaySettings() {
        val dialog = overlaySettingsDialog()
        // Above the button, so the video stays in view.
        val at = runCatching { overlaySettings.locationOnScreen }.getOrNull()
        if (at != null) dialog.setLocation(at.x, maxOf(0, at.y - dialog.height - 8)) else dialog.setLocationRelativeTo(this)
        dialog.isVisible = true
        dialog.toFront()
    }

    /** The overlay settings window, made the first time. It does not show it. Internal for the tests. */
    internal fun overlaySettingsDialog(): javax.swing.JDialog =
        overlayDialog ?: javax.swing.JDialog(this, tr("detect.review.overlaySettings"), false).apply {
            name = "review-overlay-dialog"
            // The keys of the review window (play, step, V) continue to operate while this window is open.
            focusableWindowState = false
            isResizable = false
            contentPane = JPanel(GridLayout(0, 1, 0, 8)).apply {
                background = Palette.BG
                border = BorderFactory.createEmptyBorder(14, 18, 14, 24)
                overlaySwitches.values.forEach { add(it) }
            }
        }.also {
            overlayDialog = it
            placeCourtSwitch()
        }

    /**
     * Puts the court image switch at its place. Expert tab with overlay data: in the overlay settings window, after the
     * switches of the overlay parts. Else: below the video, and in the User tab only when the point shows its shots
     * (an Advanced result).
     */
    private fun placeCourtSwitch() {
        val dialog = overlayDialog
        val inSettings = expert && overlayFile != null
        // Before the settings window is made, the switch is in no panel; the window adds it when it is made.
        val target: java.awt.Container? = if (inSettings) dialog?.contentPane else videoSwitches
        if (courtSwitch.parent !== target) {
            courtSwitch.parent?.remove(courtSwitch)
            if (target === videoSwitches) target.add(courtSwitch, 0) else target?.add(courtSwitch)
        }
        courtSwitch.isVisible = expert || shotsShown
        dialog?.pack()
        videoSwitches.revalidate()
        videoSwitches.repaint()
    }

    /** The shots are on the timeline when the "Shots" switch is on. */
    private fun refreshShots() {
        val on = expert && overlayFile != null && overlayMaster.isSelected && overlaySwitches[OverlayLayer.SHOTS]?.isSelected == true
        bar.setShots(if (on) shotViews else emptyList())
    }

    private fun applyOverlay() {
        val file = overlayFile
        // The User tab has no overlay. The switches keep their state for the Expert tab.
        val layers = if (expert && overlayMaster.isSelected) overlaySwitches.filterValues { it.isSelected }.keys else emptySet()
        overlaySwitches.values.forEach { it.isEnabled = overlayMaster.isSelected }
        refreshShots()
        if (layers.isEmpty() || file == null) {
            detectOverlayOn = false
            drawOverlay(player.currentTimeMs(), force = true)
            return
        }
        // The window reads the data one time: in the background at the start, or here at the first switch.
        val current = overlay ?: runCatching { overlayData ?: DetectOverlayData.read(file).also { overlayData = it } }
            .map { data ->
                DetectOverlay(data) {
                    player.videoSize()?.let { size -> GeometryTimeline.planAt(adjustments, player.currentTimeMs(), size.width, size.height) }
                }
            }
            .onFailure {
                overlaySwitches.values.forEach { switch -> switch.isSelected = false }
                say(tr("detect.review.overlayFailed", "error" to it.message.toString()))
            }
            .getOrNull() ?: return
        overlay = current
        current.layers = layers
        // The shot panel shows during the selected point, with the same size for each shot.
        current.shotStarts = { shotViews }
        current.shotPanel = { t ->
            val ms = (t * 1000).toLong()
            selectedPoint()?.takeIf { shotViews.isNotEmpty() && ms >= it.startMs && ms <= it.endMs + SHOT_PANEL_AFTER_MS }
                ?.let { ShotViews.panelAt(shotViews, ms) }
        }
        // The outcome texts are for the selected point: from 1 s before its last shot to 3 s after the rally.
        current.outcome = { t ->
            selectedPoint()?.let { point ->
                host.detectionOf(point.id)?.takeIf { it.kind != org.litvin.autodetect.DetectImport.FAULT_KIND }?.let { rally ->
                    val from = (rally.lastShot?.t ?: rally.end) - 1.0
                    if (t >= from && t <= rally.end + 3.0) {
                        OutcomeMark(EvidenceTexts.outcomeLines(rally, host.nearPlayerOf(point.id), host.players), rally.lastShot?.t)
                    } else {
                        null
                    }
                }
            }
        }
        detectOverlayOn = true
        drawOverlay(player.currentTimeMs(), force = true)
    }

    /**
     * Draws the overlay of [nowMs] on the video: the detection overlay of the Expert tab, and the scoreboard on top of
     * it (both tabs, A82). With only the scoreboard, the overlay changes only when the board changes.
     */
    private fun drawOverlay(nowMs: Long, force: Boolean = false) {
        overlayShownMs = nowMs
        val detect = overlay?.takeIf { detectOverlayOn }
        val board = if (roughOnly) null else host.scoreboardAt(nowMs)     // A194: no score with no winners
        // The User tab draws the court image only for a point that shows its shots (an Advanced result).
        val court = courtOverlay.takeIf { it.active && courtSwitch.isSelected && (expert || shotsShown) }
        court?.setTime(nowMs)
        court?.board = board
        court?.underPanel = detect != null && OverlayLayer.SHOTS in detect.layers
        if (!force && detect == null && court == null && board == shownBoard) return
        shownBoard = board
        if (detect == null && court == null && board == null) {
            player.setPreviewOverlay(null)
            return
        }
        player.setPreviewOverlay(VideoOverlay { area ->
            detect?.events(nowMs, area).orEmpty() + court?.events(area).orEmpty() + boardEvents(board, area)
        })
    }

    private fun boardEvents(board: Pair<ScoreboardScene, ScoreboardSettingsV1>?, area: java.awt.geom.Rectangle2D.Double): List<String> {
        val (scene, style) = board ?: return emptyList()
        return runCatching { ScoreboardAss.events(scene, ScoreboardAss.place(scene, style, area.x, area.y, area.width, area.height)) }
            .getOrDefault(emptyList())
    }

    /** The server and serve side check of the clip with [pointId] against the score (A87). */
    /** The number of the point with [pointId] in the list (1 for the first point), or null. */
    private fun numberOf(pointId: String): Int? = points.indexOfFirst { it.id == pointId }.takeIf { it >= 0 }?.plus(1)

    private fun serveCheck(pointId: String) = ReviewServeCheck.check(
        host.serverOf(pointId), host.detectedServerOf(pointId), host.scoreServeSideOf(pointId), host.detectedServeSideOf(pointId),
    )

    /** True for a warning that only the Expert tab shows: the HDR warning of detect.py (A85). */
    private fun isExpertWarning(text: String): Boolean = text.startsWith(HDR_WARNING)

    // ---- Close ---------------------------------------------------------------------------------------

    /** Closes the window. The review stays open for the clips that are not accepted (decision 25). */
    fun close() {
        if (closed) return
        closed = true
        saveNote()
        overlayTicker.stop()
        overlayDialog?.dispose()
        player.onTimeChanged = null
        player.onStatusChanged = null
        player.setPreviewOverlay(null)
        player.pause()
        player.close()
        host.markupClosed(markup)
        dispose()
        onClosed()
    }

    // ---- List ----------------------------------------------------------------------------------------

    /** A row of the list: a point, or a gap row between two points (A92). */
    private sealed interface Item

    private data class PointItem(val row: Row) : Item

    private data class GapItem(val gap: ReviewGaps.GapRow) : Item

    /** A game row after the last point of a game: the game score, or the set score after a set ("Game markers"). */
    private data class GameItem(val mark: ReviewGameMarks.Mark) : Item

    /** The texts of the game rows of the list, in list order. For the tests. */
    internal val gameRowTexts: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? GameItem)?.mark?.let(::gameText) }

    /** The text of a game row, with the name of the winner at [NAME_MARK]. */
    private fun gameMarkText(mark: ReviewGameMarks.Mark): String {
        val args = arrayOf("name" to NAME_MARK, "won" to mark.won, "lost" to mark.lost)
        return mark.set?.let { tr("review.setEnd", *args, "set" to it) } ?: tr("review.gameEnd", *args)
    }

    private fun gameText(mark: ReviewGameMarks.Mark): String = gameMarkText(mark).replace(NAME_MARK, host.players.name(mark.winner))

    /**
     * [gapMs]: the gap to the point before it (null for the first point), as plain text. A long gap has its own gap
     * row (A92).
     */
    private data class Row(
        val number: Int,
        val point: PointV1,
        val winner: Outcome,
        val gapMs: Long? = null,
        /** The point is a serve fault (A85): see [ReviewMarkup.isServeFault]. */
        val fault: Boolean = false,
        /** What does not agree with the score: the server or the serve side (A87). */
        val check: ReviewServeCheck.Result = ReviewServeCheck.Result(),
        /** The server that the detection saw (1 or 2), or null ("Server markers": a ring after the time). */
        val detectedServer: Int? = null,
        /** The detected server changes in this point, inside a game: a red row with a warning sign. */
        val midGame: Boolean = false,
    ) {
        /** The text after the time: the winner, or the serve fault. */
        val whoKey: Int get() = if (fault) 0 else when (winner) { Outcome.P1 -> 1; Outcome.P2 -> 2; else -> 3 }
    }

    /** The text of a server place: what does not agree, and the probable cause, in plain words. */
    private fun placeText(place: ReviewServerPlaces.Place): String {
        val text = when (place.kind) {
            ReviewServerPlaces.Kind.MID_GAME -> tr(
                "review.server.midGame", "point" to place.index + 1, "game" to place.game,
                "from" to (place.from?.let(host.players::name) ?: "?"), "to" to (place.to?.let(host.players::name) ?: "?"),
            )
            ReviewServerPlaces.Kind.FLIPPED -> tr("review.server.flipped", "point" to place.index + 1, "game" to place.game)
        }
        // A score override inside the game: the cause is probably there, so the text says it.
        return place.overrideAt?.let { "$text " + tr("review.server.override", "point" to it + 1) } ?: text
    }

    /** The ids of the rows with the server warning sign, in list order. For the tests. */
    internal val serverPlaceRows: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? PointItem)?.row?.takeIf { row -> row.midGame }?.point?.id }

    /** The text after the time of a point row: the winner, the serve fault, or "no winner". */
    private fun whoText(row: Row): String = when (row.whoKey) {
        0 -> FAULT_TEXT
        1 -> host.players.name(1)
        2 -> host.players.name(2)
        else -> tr("detect.review.noWinner")
    }

    /** The place of the warning sign of a mid-game row: after the winner text. */
    private fun midGameSignX(row: Row): Int = WHO_X + list.getFontMetrics(UiKit.font(12f)).stringWidth(whoText(row)) + 8

    /** The color of a player as a round icon. */
    private class PlayerDot(private val color: Color) : javax.swing.Icon {
        override fun getIconWidth() = 12
        override fun getIconHeight() = 12
        override fun paintIcon(component: Component?, g: Graphics, x: Int, y: Int) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = color
                g2.fillOval(x + 1, y + 1, 10, 10)
            } finally {
                g2.dispose()
            }
        }
    }

    /** The height of the gap row [gap]: a text line for each reason, and a line of buttons. */
    private fun gapRowHeight(gap: ReviewGaps.GapRow): Int =
        GAP_ROW_TOP + gap.reasons.size * GAP_ROW_LINE + GAP_CHIP_HEIGHT + 2 * GAP_CHIP_BOTTOM

    private inner class RowRenderer : JComponent(), ListCellRenderer<Item> {
        private var item: Item? = null
        private var selected = false

        override fun getListCellRendererComponent(list: JList<out Item>, value: Item, index: Int, isSelected: Boolean, cellHasFocus: Boolean): Component {
            item = value
            selected = isSelected
            // No tooltip on a row (A74 review item 20, the user): a tooltip is not the place to explain the marks. The
            // Colors help explains them; the buttons of a gap row keep their tooltips.
            toolTipText = null
            return this
        }

        override fun getPreferredSize(): Dimension = when (val current = item) {
            is GapItem -> Dimension(1, gapRowHeight(current.gap))
            is GameItem -> Dimension(1, if (current.mark.set != null) SET_ROW_HEIGHT else GAME_ROW_HEIGHT)
            else -> Dimension(1, ROW_HEIGHT)
        }

        override fun paintComponent(g: Graphics) {
            when (val current = item) {
                is PointItem -> paintPoint(g, current.row)
                is GapItem -> paintGap(g, current.gap)
                is GameItem -> paintGame(g, current.mark)
                null -> Unit
            }
        }

        /**
         * A gap row (A92): a yellow strip, the reasons, and the buttons Play, "Add a point here", and "Nothing missing".
         * The buttons are painted; the list runs their actions ([gapActionAt]).
         */
        private fun paintGap(g: Graphics, gap: ReviewGaps.GapRow) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = if (selected) Palette.SELECTED else Palette.PANEL
                g2.fillRect(0, 0, width, height)
                g2.color = Palette.YELLOW_TINT
                g2.fillRect(0, 0, width, height)
                g2.color = Palette.LINE
                g2.drawLine(0, height - 1, width, height - 1)
                g2.color = Palette.YELLOW
                g2.fillRect(0, 0, 4, height - 1)
                if (selected) UiKit.paintBox(g2, 0, 0, width, height, 0, null, Palette.LIME_LINE)
                g2.font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
                g2.color = Palette.YELLOW_TEXT
                gap.reasons.forEachIndexed { index, text ->
                    g2.drawString(text, GAP_TEXT_X, GAP_ROW_TOP + index * GAP_ROW_LINE + g2.fontMetrics.ascent)
                }
                g2.font = GAP_CHIP_FONT
                gapChips(height).forEach { (action, box) ->
                    g2.color = Palette.YELLOW_TINT
                    g2.fillRoundRect(box.x, box.y, box.width, box.height, 8, 8)
                    g2.color = Palette.YELLOW_LINE
                    g2.drawRoundRect(box.x, box.y, box.width, box.height, 8, 8)
                    g2.color = Palette.FG
                    var textX = box.x + GAP_CHIP_PAD
                    val textY = box.y + (box.height + g2.fontMetrics.ascent - g2.fontMetrics.descent) / 2
                    if (action == GapAction.PLAY) {
                        // A small play triangle before the text.
                        val top = box.y + box.height / 2 - 4
                        g2.fillPolygon(intArrayOf(textX, textX + 7, textX), intArrayOf(top, top + 4, top + 8), 3)
                        textX += GAP_PLAY_ICON
                    }
                    g2.drawString(action.text, textX, textY)
                }
            } finally {
                g2.dispose()
            }
        }

        /**
         * A game row ("Game markers"): a quiet divider with the game score, the name of the winner in the color of the
         * player. A set row is stronger: a darker band, a brighter line, and the set score.
         */
        private fun paintGame(g: Graphics, mark: ReviewGameMarks.Mark) {
            val g2 = UiKit.smooth(g)
            try {
                val set = mark.set != null
                g2.color = if (set) Palette.BG else Palette.PANEL
                g2.fillRect(0, 0, width, height)
                g2.color = Palette.LINE
                g2.drawLine(0, height - 1, width, height - 1)
                val text = gameMarkText(mark)
                val name = host.players.name(mark.winner)
                val before = text.substringBefore(NAME_MARK)
                val after = text.substringAfter(NAME_MARK, "")
                val plain = UiKit.font(if (set) 12f else 11f, if (set) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR)
                val bold = UiKit.font(if (set) 12f else 11f, UiKit.Weight.BOLD)
                val textColor = if (set) Palette.FG_2 else Palette.FG_3
                val baseline = (height + g2.getFontMetrics(plain).ascent - g2.getFontMetrics(plain).descent) / 2
                val mid = height / 2
                var x = GAME_TEXT_X
                g2.color = if (set) Palette.FG_3 else Palette.LINE_3
                g2.stroke = java.awt.BasicStroke(if (set) 2f else 1f)
                g2.drawLine(14, mid, x - 8, mid)
                g2.font = plain
                g2.color = textColor
                g2.drawString(before, x, baseline)
                x += g2.fontMetrics.stringWidth(before)
                g2.font = bold
                g2.color = host.players.color(mark.winner)
                g2.drawString(name, x, baseline)
                x += g2.fontMetrics.stringWidth(name)
                g2.font = plain
                g2.color = textColor
                g2.drawString(after, x, baseline)
                x += g2.fontMetrics.stringWidth(after)
                g2.color = if (set) Palette.FG_3 else Palette.LINE_3
                if (x + 8 < width - 16) g2.drawLine(x + 8, mid, width - 16, mid)
            } finally {
                g2.dispose()
            }
        }

        /** A red warning triangle with "!", its left side at [x] and its middle at [midY]. */
        private fun paintWarningSign(g2: java.awt.Graphics2D, x: Int, midY: Int) {
            val top = midY - SIGN_SIZE / 2
            g2.color = Palette.RED
            g2.fillPolygon(intArrayOf(x, x + SIGN_SIZE / 2, x + SIGN_SIZE), intArrayOf(top + SIGN_SIZE, top, top + SIGN_SIZE), 3)
            g2.color = Palette.VIDEO_BG
            g2.font = UiKit.font(10f, UiKit.Weight.BOLD)
            val metrics = g2.fontMetrics
            g2.drawString("!", x + (SIGN_SIZE - metrics.stringWidth("!")) / 2, top + SIGN_SIZE - 2)
        }

        private fun paintPoint(g: Graphics, current: Row) {
            val point = current.point
            val g2 = UiKit.smooth(g)
            try {
                // A point where the server starts to disagree with the score has a red row (A87). The selected row has the selected
                // style of the Points tab list (A91, review item 17): a brighter background, a lime outline, bright text.
                g2.color = when {
                    selected -> Palette.SELECTED
                    current.check.marked || current.midGame -> Palette.RED_ROW
                    else -> Palette.PANEL
                }
                g2.fillRect(0, 0, width, height)
                g2.color = Palette.LINE
                g2.drawLine(0, height - 1, width, height - 1)
                // The winner: a strip in the color of the player.
                g2.color = when (current.winner) {
                    Outcome.P1 -> host.players.color(1)
                    Outcome.P2 -> host.players.color(2)
                    else -> Palette.LINE_3
                }
                g2.fillRect(0, 0, 4, height - 1)
                if (selected) UiKit.paintBox(g2, 0, 0, width, height, 0, null, Palette.LIME_LINE)
                val baseline = (height + g2.getFontMetrics(UiKit.font(13f)).ascent) / 2 - 2
                g2.font = UiKit.font(12f)
                g2.color = if (selected) Palette.FG else Palette.FG_3
                g2.drawString(current.number.toString(), 14, baseline)
                g2.font = UiKit.font(13f)
                g2.color = Palette.FG
                g2.drawString(Timecode.format(point.startMs.toLong()), 48, baseline)
                g2.font = UiKit.font(12f)
                g2.color = Palette.FG_2
                g2.drawString(seconds(point.endMs - point.startMs), 132, baseline)
                // Server markers: a ring in the color of the server that the detection saw.
                current.detectedServer?.let { server ->
                    g2.color = host.players.color(server)
                    g2.stroke = java.awt.BasicStroke(2f)
                    g2.drawOval(SERVER_RING_X, height / 2 - 4, 8, 8)
                    g2.stroke = java.awt.BasicStroke(1f)
                }
                val who = whoText(current)
                g2.color = if (selected) Palette.FG else Palette.FG_3
                g2.drawString(who, WHO_X, baseline)
                // The tag of the check against the score (A87), after the winner.
                var tagX = WHO_X + g2.fontMetrics.stringWidth(who)
                // The detected server changes inside the game: a warning sign. It replaces the server tag of the check,
                // so the row has one warning.
                if (current.midGame) {
                    paintWarningSign(g2, tagX + 8, height / 2)
                    tagX += 8 + SIGN_SIZE
                }
                fun tag(text: String, fill: Color, line: Color, color: Color) {
                    g2.font = UiKit.font(10.5f, UiKit.Weight.SEMIBOLD)
                    val tagWidth = g2.fontMetrics.stringWidth(text) + 10
                    val tagHeight = g2.fontMetrics.height
                    val x = tagX + 8
                    val y = (height - tagHeight) / 2
                    g2.color = fill
                    g2.fillRoundRect(x, y, tagWidth, tagHeight, 6, 6)
                    g2.color = line
                    g2.drawRoundRect(x, y, tagWidth, tagHeight, 6, 6)
                    g2.color = color
                    g2.drawString(text, x + 5, y + g2.fontMetrics.ascent)
                    tagX = x + tagWidth
                }
                // The check tag stops before the gap text: when the long tag does not fit, the short tag shows.
                val gapWidth = current.gapMs?.let { gap ->
                    g2.getFontMetrics(UiKit.font(11.5f)).stringWidth(ReviewGaps.text(gap))
                } ?: 0
                val limit = width - GAP_RIGHT - gapWidth - 8
                val tagMetrics = g2.getFontMetrics(UiKit.font(10.5f, UiKit.Weight.SEMIBOLD))
                listOfNotNull(ReviewServeCheck.tag(current.check), ReviewServeCheck.tag(current.check, short = true))
                    .takeUnless { current.midGame }.orEmpty()
                    .firstOrNull { tagX + 8 + tagMetrics.stringWidth(it) + 10 <= limit }
                    ?.let { tag(it, Palette.RED_TINT, Palette.RED_LINE, Palette.RED_TEXT) }
                // The gap to the point before it, as plain text. A long gap has its own gap row (A92).
                current.gapMs?.let { gap ->
                    val text = ReviewGaps.text(gap)
                    g2.font = UiKit.font(11.5f)
                    g2.color = Palette.FG_3
                    g2.drawString(text, width - GAP_RIGHT - g2.fontMetrics.stringWidth(text), baseline)
                }
                // The state: a dot for a clip to review, a check mark for a reviewed automatic clip. The dot shows only
                // the review state (A92).
                val mark = point.auto
                val x = width - 26
                val y = height / 2
                if (mark != null && !mark.checked) {
                    g2.color = Palette.BLUE
                    g2.fillOval(x, y - 4, 8, 8)
                } else if (mark != null) {
                    g2.color = Palette.GREEN
                    g2.stroke = java.awt.BasicStroke(1.8f)
                    g2.drawPolyline(intArrayOf(x - 1, x + 3, x + 9), intArrayOf(y, y + 4, y - 4), 3)
                }
            } finally {
                g2.dispose()
            }
        }
    }

    private companion object {
        const val SCREEN_SHARE = 0.86
        const val MIN_WIDTH = 1000
        const val MIN_HEIGHT = 620
        const val SIDE_WIDTH = 440

        /** The wrap width of a server place text. Swing draws an HTML width about 1.3 times larger: 280 fits the side panel. */
        const val PLACE_TEXT_WIDTH = 280

        /** The shot panel stays this long after the end of the point. */
        const val SHOT_PANEL_AFTER_MS = 1_000L

        /** In the saved overlay switches: the master switch is off. */
        const val OVERLAY_OFF = "OFF"

        /** In the saved overlay switches: the court image is off (A85). */
        const val COURT_OFF = "COURT_OFF"

        /** The mark of Fast review in the kept overlay choices. */
        const val FAST_ON = "FAST_REVIEW"

        /** Fast review plays a point from this time before its end (A74 review item 28). */
        const val FAST_LEAD_MS = 7_000L

        /** A serve fault in the list (A85). The title of the selected point has its own text (detect.review.pointTitleFault). */
        val FAULT_TEXT: String get() = tr("detect.review.fault")

        /** The start of the HDR warning of detect.py ("The video is HDR (HLG). ..."). */
        const val HDR_WARNING = "The video is HDR"

        /** The height of the detection note field, in text rows. */
        const val NOTE_ROWS = 4

        /** The gap between two overlay switches. */
        const val OVERLAY_ROW_GAP = 14

        /** The evidence text shows this many rows. The other rows need a scroll. */
        const val EVIDENCE_ROWS = 8
        const val ROW_HEIGHT = 32
        const val WHO_X = 186
        const val SERVER_RING_X = 173
        const val SIGN_SIZE = 13
        const val GAME_ROW_HEIGHT = 20
        const val SET_ROW_HEIGHT = 26
        const val GAME_TEXT_X = 48

        /** Stands for the name of the winner in the text of a game row, so the row can draw the name in bold. */
        const val NAME_MARK = "\u0001"

        /** The width of the User and Expert tabs at the top of the side. */
        const val TAB_CHOICE_WIDTH = 170

        val CHECK_HINT: String get() = tr("detect.review.check.hint")

        /** The gap text of a row ends this far from the right edge, before the state mark. */
        const val GAP_RIGHT = 40

        /** The layout of a gap row (A92): the text starts at [GAP_TEXT_X]; a reason line has [GAP_ROW_LINE] px. */
        const val GAP_TEXT_X = 14
        const val GAP_ROW_TOP = 8
        const val GAP_ROW_LINE = 18
        const val GAP_CHIP_HEIGHT = 22
        const val GAP_CHIP_BOTTOM = 6
        const val GAP_CHIP_PAD = 9
        const val GAP_CHIP_GAP = 6
        const val GAP_PLAY_ICON = 11
        val GAP_CHIP_FONT: java.awt.Font get() = UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)

        /** The tooltip of "Next gap row". With the count of the open gap rows, it is detect.review.nextGapTipCount. */
        val GAP_BUTTON_TIP: String get() = tr("detect.review.nextGapTip")
        const val STEP_MS = 1_000L
        const val LONG_STEP_MS = 5_000L

        /** The bounds bar shows this time before and after the selected clip. */
        const val WINDOW_PAD_MS = 8_000L
        const val END_NEAR_MS = 250L
        const val OVERLAY_TICK_MS = 33
    }
}
