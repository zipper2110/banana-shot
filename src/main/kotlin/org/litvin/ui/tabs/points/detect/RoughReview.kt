package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.feather.Feather
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.SessionSettings
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.DisabledAnalytics
import org.litvin.autodetect.DeclinedPoint
import org.litvin.autodetect.DeepFinds
import org.litvin.autodetect.DetectDeclined
import org.litvin.autodetect.GapItems
import org.litvin.autodetect.LabelFile
import org.litvin.autodetect.LabelItem
import org.litvin.autodetect.LabelMode
import org.litvin.autodetect.LabelRecord
import org.litvin.autodetect.ReviewStatsRecord
import org.litvin.autodetect.WarningCandidates
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.i18n.tr
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointOverlaps
import org.litvin.points.PointV1
import org.litvin.points.reviewed
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.shared.util.Timecode
import org.litvin.ui.commons.AppShortcuts
import org.litvin.ui.commons.EllipsisLabel
import org.litvin.ui.commons.FullTextLabel
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.Html
import org.litvin.ui.commons.MessageDialog
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.tabs.points.analyticsSport
import org.litvin.ui.tabs.points.ui.GameRowPaint
import org.litvin.ui.tabs.points.ui.PlaybackBar
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Insets
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.event.ActionEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.Rectangle2D
import java.io.File
import java.util.Locale
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.DefaultListModel
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.KeyStroke
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel
import javax.swing.ScrollPaneConstants
import javax.swing.SwingUtilities
import kotlin.math.abs

/**
 * A197 (way B): the review of the first release (Basic Rough only). S6 (the user, 2026-12-15, the Detect tab): it is a
 * panel of the Detect tab ([DetectTab]), not a window. It is the User view of the lab review
 * ([ReviewWindow] with [ReviewHost.roughOnly]) with no lab parts: the points have no winners ("we give no winners for
 * the rough"), so the window has no outcome markup, no near end and server lines, no scoreboard, no court image, no
 * overlay, no game check and no Expert tab.
 *
 * The user plays each point, corrects its bounds, deletes wrong points, and adds missing points. "Accept all points
 * and close" completes the review. The review owns [player] and closes it. [onClosed] runs after [close]. The keys
 * work only while the review shows (the bindings are of this panel, [JComponent.WHEN_IN_FOCUSED_WINDOW]).
 * The component names and the keys are the same as in the lab review.
 */
internal class RoughReview(
    private val player: SwingMediaPlayer,
    videoFile: File,
    private val adjustments: AdjustmentsV1,
    private val host: ReviewPoints,
    /** The point to select first, or null for the first point to review. */
    selectId: String?,
    /** The folder of the project, or null. Label mode needs it (A197 item 31). */
    projectDir: File? = null,
    /** A197 item 31: the hidden label mode ([LabelMode]). Off for normal users. */
    labelMode: Boolean = projectDir != null && LabelMode.isOn(),
    /** The review accuracy of a finished review goes here ([finishStats]). */
    private val analytics: Analytics = DisabledAnalytics,
    /** The one-time hints of the review (the author, 2026-12-18): [updateHints]. */
    private val hints: HintController = HintController.NONE,
    /** Step 5 of the advanced plan: true in the paid app. Only the paid app shows the advanced tools ([AdvancedReview]). */
    private val paid: () -> Boolean = { org.litvin.shared.util.Edition.isPaid },
    /**
     * The detected rally of each automatic point, from the files of the project, read for the paid app (true) or the
     * free app. The review only reads them.
     */
    private val readDetections: (File, Boolean) -> Map<String, org.litvin.autodetect.PointDetection> =
        { dir, paid -> org.litvin.autodetect.DetectImport.detectionsOfRecords(dir, paid) },
    /** Decision 5 of the advanced plan: the lab switch. Only with it the review shows the Expert texts and the notes. */
    private val labTools: Boolean = false,
    /** Step B: the judge of a point with moved bounds ([BoundsJudging]); null while its switch is off. */
    clipJudge: org.litvin.autodetect.ClipJudge? = null,
    private val onClosed: () -> Unit,
) : JPanel(BorderLayout()), ReviewView {
    private var points: List<PointV1> = emptyList()

    /** The user (2026-12-17): for each index of [points] with an overlap, the indexes of the other points ([PointOverlaps]). */
    private var overlaps: Map<Int, List<Int>> = emptyMap()
    private var selectedId: String? = null

    /** The selected point, or null: the Detect tab opens the review there again when the user comes back. */
    internal val selectedPointId: String? get() = selectedId

    /** The open gap rows of the list (A92): the long gaps. A Rough run gives no server, so no "same server" row. */
    private var gapRows: List<ReviewGaps.GapRow> = emptyList()

    /** The keys of the gap rows that the user closed with "Nothing missing" (kept while the window is open). */
    private val gapClosed = HashSet<String>()

    /** The key of the selected gap row, or null when a point row is selected. */
    private var selectedGap: String? = null

    /**
     * A197 item 31, label mode: the project folder (null when label mode is off). The user checks all places where a
     * point can be missing (the rows of [LabelRecord]); the states go into `autodetect/gaps.json` at once.
     */
    private val labelDir: File? = projectDir?.takeIf { labelMode }

    /** A197 item 32: the project folder (the removed rows of the run are in its declined.json), or null in the tests. */
    private val reviewDir: File? = projectDir

    /**
     * A197 item 32: the open rows that a rule of the run removed (the same-side fault rule), in time order. Each shows as
     * a row in the list: "Add a point here" brings the point back, "Nothing missing" keeps it removed.
     */
    private var removedRows: List<DeclinedPoint> = emptyList()

    /**
     * Idea 6: the newest import of the project and its run, read once: the curve, the rows of the run (also the rows
     * that a rule removed) and the clip padding, for the possible points of the warning gaps ([candidateRows]).
     */
    private val newestRun: Pair<org.litvin.autodetect.ImportRecord, org.litvin.autodetect.DetectResult>? by lazy {
        reviewDir?.let { org.litvin.autodetect.DetectImport.newestRun(it) }
    }

    /** Idea 6: the rows of the run in ms (the rallies and the removed rows of the result). */
    private val runRowsMs: List<LongRange> by lazy {
        val result = newestRun?.second ?: return@lazy emptyList()
        (org.litvin.autodetect.DetectImport.importRallies(result).map { it.start to it.end } + result.removedRows.map { it.start to it.end })
            .map { (start, end) -> Math.round(start * 1000)..Math.round(end * 1000) }
    }

    /** Idea 6: the points with a serve warning of the serve check (not the check across games), from [serveCheck]. */
    private var serveWarned: Set<String> = emptySet()

    /**
     * The review accuracy: the sure serve reads of the last check where the score knows the side, and the reads with no
     * serve warning ([ReviewTally.serveReads], [ReviewTally.serveMatched]).
     */
    private var serveTally: Pair<Int, Int> = 0 to 0

    /** The review accuracy: the newest import of the project (the run) and its record name, read once. */
    private val statsRun: Pair<String, org.litvin.autodetect.ImportRecord>? by lazy {
        reviewDir?.let { ReviewStatsRecord.newestImport(it) }
    }

    /** The review accuracy: the record of the run ([ReviewStatsRecord]), or null with no project or no import. */
    private var stats: ReviewStatsRecord? = null

    /** Detection steps (the author, 2026-12-18): the open counted, its active time, and the warnings told in this open. */
    private var openTold = false
    private val activeTime = ReviewActiveTime()
    private val warningsTold = HashSet<String>()

    /** True when the import of the run made its gap items ([org.litvin.autodetect.GapItems]). */
    private val runGapItems: Boolean = reviewDir?.let { org.litvin.autodetect.DetectImport.hasGapItems(it) } == true

    /**
     * A197 item 32: the detected row of each automatic point (the import records of the project), read once. The Rough
     * runner gives the server end and the serve side of each row: the serve check of the score uses them.
     */
    private val runDetections: Map<String, org.litvin.autodetect.PointDetection> by lazy {
        reviewDir?.let { dir -> runCatching { readDetections(dir, paid()) }.getOrNull() } ?: emptyMap()
    }

    /** B-83: [runDetections] and the points that the user made from sure deep search finds in this window (null: none). */
    private var withDeepDetections: Map<String, org.litvin.autodetect.PointDetection>? = null

    /** The detections of the points, with the new outcome of a point with moved bounds (step B, [judging]). */
    private val detections: Map<String, org.litvin.autodetect.PointDetection> get() = judging.detections(points)

    /** The detected rally of the point [id] for the advanced tools, or null ([AdvancedReview.rallyOf]). */
    private fun advancedRally(id: String): org.litvin.autodetect.DetectedRally? = AdvancedReview.rallyOf(detections[id], paid())

    /**
     * Step 5, part 1: true while the list shows only the open points of an Advanced result with a winner that is not sure
     * (a click on the count above the list). It goes off when no such point is left.
     */
    internal var notSureOnly = false
        private set

    /** The open points of an Advanced result with a winner that is not sure, at the last [reload]. */
    private var notSureCount = 0

    /** B-83: reads the points made from deep search finds again (a point made in this window has a new record). */
    private fun refreshDeepDetections(records: List<DeclinedPoint>) {
        val deep = org.litvin.autodetect.DetectImport.deepDetections(records)
        withDeepDetections = if (deep.isEmpty()) null else runDetections + deep
    }

    // A197 item 33: the ends of the players across games
    /** The answers of the review for the ends ([EndsRecord]): the first server, a skip, and the switches of the rule. */
    private var ends: org.litvin.autodetect.EndsRecord = reviewDir?.let { org.litvin.autodetect.EndsRecord.read(it) } ?: org.litvin.autodetect.EndsRecord()

    /** The point of the first-server question, or null when the review does not ask. */
    private var endsAskPoint: String? = null

    /** The warning of the check across games: the point and its text, or null. */
    private var endsWarning: Pair<String, String>? = null

    /** A197 item 34: the rule at the warning across games (true: the standard end changes). */
    private var endsStandard = true

    /** The games of the points at the last check (for the game of a switch). */
    private var lastPlaces: Map<String, ReviewGameMarks.Place> = emptyMap()

    /** The points with a warning on the server end inside their game that the user did not dismiss ([dismissWarning]). */
    private var endWarned: Set<String> = emptySet()

    /**
     * The facts of the open serve side warnings and server changes of each point (the user, 2026-12-18): "Dismiss" keeps
     * them in [org.litvin.autodetect.EndsRecord.dismissedChecks], and the warning stays closed while they stay the same.
     */
    private val cardKeys = HashMap<String, MutableList<String>>()

    /** For each point: the points before it in its game, with their winners ([priorKeys]). */
    private var priorKeys: Map<String, String> = emptyMap()

    /** The points before each point in its game, with their winners: "id:winner" joined with ",". */
    private fun priorKeys(winners: List<org.litvin.scoring.Outcome?>, places: Map<String, ReviewGameMarks.Place>): Map<String, String> {
        val byGame = HashMap<Int, MutableList<String>>()
        return points.mapIndexedNotNull { index, point ->
            val game = places[point.id]?.game ?: return@mapIndexedNotNull null
            val before = byGame.getOrPut(game) { mutableListOf() }
            val key = before.joinToString(",")
            before += "${point.id}:${winners[index]}"
            point.id to key
        }.toMap()
    }
    private var labelFile: LabelFile = labelDir?.let { dir ->
        val saved = LabelRecord.read(dir) ?: LabelFile()
        saved.copy(firstOpened = saved.firstOpened ?: LabelRecord.now())
    } ?: LabelFile()
    private var labelWritten: LabelFile? = null

    /** The current rows of label mode with their states (open, closed, added). */
    private var labelRows: List<LabelItem> = emptyList()
    private val labelCurve = labelDir?.let(LabelRecord::curve)
    private var lastActionMs = System.currentTimeMillis()

    /** Counts the review time of label mode: a key press or a mouse press in the window is a user action. */
    private val actionListener = java.awt.event.AWTEventListener { event ->
        val source = event.source as? Component ?: return@AWTEventListener
        if (source != this && !SwingUtilities.isDescendingFrom(source, this)) return@AWTEventListener
        val now = System.currentTimeMillis()
        labelFile = labelFile.copy(activeMs = labelFile.activeMs + minOf(now - lastActionMs, LabelRecord.IDLE_CAP_MS).coerceAtLeast(0))
        lastActionMs = now
    }

    /** The open items and the complete mark of label mode, under the heading. Hidden when label mode is off. */
    private val labelStatus = JLabel(" ").apply {
        name = "review-label-status"
        font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
        isVisible = labelDir != null
    }

    /** The deletes and the adds of the review, the last at the end: Ctrl+Z undoes them. */
    private val undoSteps = ArrayDeque<UndoStep>()
    private var closed = false

    /** The playback pauses at this time: the end of the point that plays, or the end of the shown range. */
    private var stopAtMs: Long? = null

    /** The time range that the timeline shows (A91). Null when no point is selected. */
    internal var shownRange: LongRange? = null
        private set

    /** The gap that G or Go plays, with the id of the point before it: the timeline also shows the gap (A91). */
    private var gapView: Pair<String, LongRange>? = null

    private val bar = ReviewBoundsBar(
        onPreview = { ms -> stopAtMs = null; previewBounds(); player.pause(); player.seek(ms); showTime(ms) },
        onCommit = { start, end -> commitBounds(start, end) },
        onSeek = { ms -> seekInRange(ms) },
        onDeleteOther = { id -> deleteCovered(id) },
    )
    private val startHereButton = button(tr("detect.review.startHere"), Material2AL.FIRST_PAGE, "review-start-here", tr("detect.review.startHereTip"), keys = listOf("I")) { setStartHere() }
    private val endHereButton = button(tr("detect.review.endHere"), Material2AL.LAST_PAGE, "review-end-here", tr("detect.review.endHereTip"), keys = listOf("O")) { setEndHere() }

    /** The playback bar of the Points tab (A82), with "Start here" and "End here" on its right side. */
    private val playbackBar = PlaybackBar(
        onTogglePlay = { togglePlay(); focusVideo() },
        onNudge = { delta -> nudge(delta); focusVideo() },
        onAddComment = {},
        onSpeedIndex = { index -> setSpeedIndex(index); focusVideo() },
        onToggleFrameStep = { toggleFrameStep(); focusVideo() },
        actions = listOf(startHereButton, endHereButton),
        low = true,
    ).apply {
        name = "review-playback-bar"
        frameStep.on = SessionSettings.frameStepWhenPaused
        speed.setSpeedIndex(SessionSettings.clampIndex(SessionSettings.playbackSpeedIndex))
    }

    /**
     * A197 item 17 (the user, 2026-12-13): the controls of the point bar of the Points tab under the video, above the
     * point bar, as in the lab review: the serve button (S), the winner buttons (Q, W, E) and Override score. They change
     * the score of the project as in the Points tab, and the scoreboard on the video follows at once. The winner is
     * optional: Accept and "Accept all" need none. Null when no project is open: then the review has no markup.
     */
    private val markup: ReviewMarkup? = host.markup { scoreChanged() }?.apply {
        onChanged = { scoreChanged() }
        onSwitchServer = { switchServer() }
        onPick = { action -> pickOnRow(action) }
    }

    private val sub = FullTextLabel().apply {
        name = "review-count"
        font = UiKit.font(12f)
        foreground = Palette.FG_3
    }
    private val model = DefaultListModel<Item>()
    private val list: JList<Item> = object : JList<Item>(model) {
        /**
         * One mouse gesture does one thing (the user, 2026-12-28: "Not a point" also selected the point that came under
         * the mouse). A press on a button of a card or on a star runs its action, and the list can change at once. The
         * rest of that gesture (the drags, the release, the click) then goes to no row: a drag of 1 px would else
         * select the row that is now under the pointer. [actionPress]: the last first press ran an action, so the next
         * presses of the same multi-click (a double click, from the click count of the system) also do nothing.
         */
        private var swallow = false
        private var actionPress = false

        // A press on a button of a gap row or on the star of a point row runs its action, and does not select the row.
        override fun processMouseEvent(event: MouseEvent) {
            when (event.id) {
                MouseEvent.MOUSE_PRESSED -> {
                    swallow = event.clickCount > 1 && actionPress
                    if (swallow) {
                        event.consume()
                        return
                    }
                    actionPress = false
                    if (SwingUtilities.isLeftMouseButton(event) && runPressAction(event)) {
                        event.consume()
                        actionPress = true
                        swallow = true
                        return
                    }
                }
                MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED -> if (swallow) {
                    event.consume()
                    return
                }
            }
            super.processMouseEvent(event)
        }

        override fun processMouseMotionEvent(event: MouseEvent) {
            // The hover (a move) works always. A drag of a swallowed gesture selects no row.
            if (event.id == MouseEvent.MOUSE_DRAGGED && swallow) {
                event.consume()
                return
            }
            super.processMouseMotionEvent(event)
        }

        /** Runs the action of the star or of the card button at the press, and tells if there was one. */
        private fun runPressAction(event: MouseEvent): Boolean {
            headAt(event.x, event.y)?.let { group ->
                toggleGame(group)
                return true
            }
            noteButtonAt(event.x, event.y)?.let { (note, index) ->
                runNote(note, index)
                return true
            }
            starAt(event.x, event.y)?.let { id ->
                toggleFavorite(id)
                return true
            }
            val (item, action) = gapActionAt(event.x, event.y) ?: return false
            when (item) {
                is GapItem -> runGapAction(item.gap, action)
                is LabelRowItem -> runLabelAction(item.row, action)
                is RemovedItem -> runRemovedAction(item.row, action)
                else -> Unit
            }
            return true
        }

        override fun getToolTipText(event: MouseEvent): String? = gapActionAt(event.x, event.y)?.let { (item, action) ->
            if (item is RemovedItem) removedTip(item.row, action) else action.tip
        } ?: starAt(event.x, event.y)?.let { tr("points.favorite.tooltip", "key" to AppShortcuts.TOGGLE_FAVORITE.display) }
            ?: super.getToolTipText(event)

        // The rows to check wrap their texts and buttons at the width of the list: a new width needs new row heights at
        // once, before the next paint (a resize event comes too late, and the buttons then overlap the text)
        override fun setBounds(x: Int, y: Int, width: Int, height: Int) {
            val changed = width != this.width
            super.setBounds(x, y, width, height)
            if (changed) {
                fixedCellHeight = ROW_HEIGHT
                fixedCellHeight = -1
            }
        }
    }.apply {
        name = "review-list"
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        cellRenderer = RowRenderer()
        addMouseMotionListener(object : MouseAdapter() {
            override fun mouseMoved(event: MouseEvent) {
                hoverAt(event.point)
                val onButton = gapActionAt(event.x, event.y) != null || starAt(event.x, event.y) != null || headAt(event.x, event.y) != null ||
                    noteButtonAt(event.x, event.y) != null
                cursor = if (onButton) Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) else Cursor.getDefaultCursor()
            }
        })
        addMouseListener(object : MouseAdapter() {
            override fun mouseExited(event: MouseEvent) = hoverAt(null)
        })
        background = Palette.PANEL
        // The keys of the window select the rows. A list with the focus would use the letter keys for a search.
        isFocusable = false
    }
    private var listSync = false

    /** The point row under the pointer: it shows the outline star, as a row of the Points tab. Null: no point row. */
    private var hoveredId: String? = null

    /**
     * The chips over the video (the user, 2026-12-17, option B): "Point N of M" or the title of a row to check, and the
     * serve side that the score expects (A197 item 23). They are ASS events of the video overlay ([ReviewChipsAss]).
     */
    private var videoChips: List<VideoChip> = emptyList()

    /** A197 item 20: the game check text of the selected point, by point id, from the last [reload]. */
    private var gameWarnings: Map<String, String> = emptyMap()

    /**
     * The games of the list of an Advanced result (the user, 2026-12-30, [ReviewGameGroups]), from the last [reload], or
     * null: the list is not grouped (Basic results, label mode, a manual score, no-ad, or no detected server).
     */
    private var gameLayout: ReviewGameGroups.Layout? = null

    /** The games that the user opened or closed. */
    private val gameOpen = ReviewGameGroups.Opened()

    /** The keys of the games that started to fit in this window: the header says "Score fits now". */
    private val fitsNow = HashSet<String>()

    // The first reload() runs in the init block: these fields stand before it, so that they have their values there.

    /**
     * The manager (2026-12-30, step B of S2): the points whose winner changed after new bounds, while their note shows.
     * Such a point is "not sure", the user must look at it also in a game that fits, and "Accept all points of this
     * game" and the end of the review do not accept it with its game. S2 adds and removes the ids.
     */
    internal val winnerChanged = LinkedHashSet<String>()

    /** Step B (S2): a new judge of a point after a move of a bound; it adds and removes the ids of [winnerChanged]. */
    private val judging = BoundsJudging(projectDir, clipJudge, host, { withDeepDetections ?: runDetections }, winnerChanged,
        { EventQueue.invokeLater(it) }) { if (!closed) reload() }

    /** The probability of the winner of each point with the score of its game ([ReviewGameFit.Result.sureness]). */
    private var gameSureness: Map<String, Double> = emptyMap()

    /** The undo step of the action that runs now, until the end of its event, or null ([joinUnaccepted]). */
    private var freshStep: UndoStep? = null

    /** A197 item 33: the first-server question, under the heading: the text, the two players and Skip. */
    private val endsAskText = JLabel().apply {
        name = "review-ends-ask-text"
        font = UiKit.font(13.5f, UiKit.Weight.SEMIBOLD)
        foreground = Palette.FG
    }

    /**
     * Why the question helps: the score and the serve statistics, and with sure serve reads of the run also the check of
     * the ends across games ([refreshEnds]).
     */
    private val endsAskWhy = WrapText(tr("review.ends.askWhyScore"), UiKit.font(12.5f), Palette.FG_2, 1.35f, 600).apply {
        name = "review-ends-ask-why"
    }

    /**
     * S2 (option B, the user, 2026-12-16): the question as a card above the video: the question, why it helps, the two
     * players and Skip.
     */
    private val endsAsk: JPanel by lazy {
        val answers = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            val players = listOf(1, 2).map { player ->
                button(host.players.name(player), null, "review-ends-p$player", tr("review.ends.playerTip", "name" to host.players.name(player))) {
                    answerFirstServer(player)
                }.apply { swatch = host.players.color(player) }
            }
            add(ButtonPair(players[0], players[1]), BorderLayout.CENTER)
            add(button(tr("review.ends.skip"), null, "review-ends-skip", tr("review.ends.skipTip"), UiButton.Kind.QUIET) { skipFirstServer() }, BorderLayout.EAST)
        }
        val question = JPanel(BorderLayout(10, 0)).apply {
            isOpaque = false
            add(JLabel(UiKit.icon(Material2MZ.SPORTS_TENNIS, 20, Palette.LIME)).apply { verticalAlignment = JLabel.TOP }, BorderLayout.WEST)
            add(Stack(gap = 2).apply {
                add(endsAskText)
                add(endsAskWhy)
            }, BorderLayout.CENTER)
        }
        object : Stack(pad = Insets(12, 14, 12, 14), gap = 10) {
            override fun paintComponent(g: Graphics) {
                val g2 = UiKit.smooth(g)
                try {
                    UiKit.paintBox(g2, 0, 0, width, height, 10, Palette.LIME_WASH, Palette.LIME_LINE)
                } finally {
                    g2.dispose()
                }
            }
        }.apply {
            name = "review-ends-ask"
            isOpaque = false
            isVisible = false
            add(question)
            add(answers)
        }
    }

    /**
     * The user (2026-12-17): one "Dismiss" button under an end warning of the selected point ([dismissWarning]). It
     * replaced "They stayed on their ends" / "They changed ends here" and "Check the points".
     */
    private val endsAnswers: JPanel by lazy {
        JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)).apply {
            name = "review-ends-answers"
            isOpaque = false
            isVisible = false
            add(button(tr("review.ends.dismiss"), null, "review-ends-dismiss", trUndo("review.ends.dismissTip")) { dismissWarning() })
        }
    }

    /**
     * A197 item 20: the game check of the selected point, under its title. Hidden with no warning. The user (2026-12-17):
     * a card, yellow with dark text on a dark theme (a light yellow tint with dark yellow text on a light theme), with no
     * "Point N, game G" in front: the point is the selected one. All warnings of the point are in one card.
     */
    private val gameWarning = JLabel().apply {
        name = "review-game-warning"
        font = UiKit.font(12f)
        foreground = if (Palette.isLightBackground) Palette.YELLOW_TEXT else Palette.ON_LIGHT
    }
    /** The yellow box of a warning card ([gameWarningCard], [dockWarning]). */
    private fun paintWarningBox(g: Graphics, width: Int, height: Int) {
        val g2 = g.create() as java.awt.Graphics2D
        g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        if (Palette.isLightBackground) {
            g2.color = Palette.YELLOW_TINT
            g2.fillRoundRect(0, 0, width - 1, height - 1, WARNING_ARC, WARNING_ARC)
            g2.color = Palette.YELLOW_LINE
            g2.drawRoundRect(0, 0, width - 1, height - 1, WARNING_ARC, WARNING_ARC)
        } else {
            g2.color = Palette.YELLOW
            g2.fillRoundRect(0, 0, width, height, WARNING_ARC, WARNING_ARC)
        }
        g2.dispose()
    }

    private val gameWarningCard = object : JPanel(BorderLayout()) {
        override fun paintComponent(g: Graphics) = paintWarningBox(g, width, height)
    }.apply {
        name = "review-game-warning-card"
        isOpaque = false
        border = BorderFactory.createEmptyBorder(8, 10, 8, 10)
        isVisible = false
        add(gameWarning)
    }
    /**
     * The user (2026-12-17): the selected point goes over another point. The note says which point, in red, above the
     * bounds bar, near the Delete button over that point. Not in the list column: on a small screen the list there
     * must keep its rows.
     */
    private val overlapNote = JLabel().apply {
        name = "review-overlap-note"
        font = UiKit.font(12f)
        foreground = Palette.RED_TEXT
        isVisible = false
    }
    private val acceptButton = button(tr("detect.review.accept"), Material2AL.CHECK, "review-accept", tr("detect.review.acceptTip"), UiButton.Kind.LIME, listOf("R")) { acceptAndNext() }.apply {
        // The text is "Next" on a reviewed point (the user, 2026-12-27): the button keeps the width of the longer text
        widthText = listOf(tr("detect.review.accept"), tr("detect.review.next")).maxBy { preferredWidthFor(it) }
    }

    /** S2 (option B): the point before the selected row (Shift+R, as in the Points tab). */
    private val previousButton =
        button(tr("detect.review.previous"), Material2MZ.UNDO, "review-previous", tr("detect.review.previousTip"), keys = listOf("Shift+R")) { previousPoint() }
    private val deleteButton = button(
        tr("detect.review.delete"),
        Material2AL.DELETE_OUTLINE,
        "review-delete",
        trUndo("detect.review.deleteTip", "key" to AppShortcuts.DELETE.display),
        UiButton.Kind.DANGER,
        listOf(AppShortcuts.deleteBadge()),
    ) { deleteSelected() }
    private val addButton = button(tr("detect.review.add"), Material2AL.ADD, "review-add", trUndo("detect.review.addTip"), keys = listOf("N")) { addAfterSelected() }

    /** Delete and "Add point after": they hide on a row to check (S2, option B). */
    private val editPair = ButtonPair(deleteButton, addButton)

    // ---- The end of the review (the user, 2026-12-27; design/review-finish) ----

    /**
     * "Finish review": the large button in the place of "Accept, next" while all points are reviewed and possible points
     * are open ([finishReady]). It has no key, so that a key press for the last point cannot finish the review.
     */
    private val finishButton = button(
        tr("review.finish.finish"), Material2AL.CHECK, "review-finish", Html.wrappedTooltip(tr("review.finish.note"), SideActions.TIP_WIDTH), UiButton.Kind.LIME,
    ) { finishReview() }.apply { isVisible = false }

    /** The possible points stay in the review: the text under [finishButton] in the side. */
    private val finishNote = WrapText(tr("review.finish.note"), UiKit.font(12f), Palette.FG_2, 1.35f, 300).apply {
        name = "review-finish-note"
        isVisible = false
    }

    /** The same text under the row of [dock], while the list is collapsed. */
    private val dockNote = FullTextLabel(tr("review.finish.note")).apply {
        name = "review-dock-finish-note"
        font = UiKit.font(12f)
        foreground = Palette.FG_2
        isVisible = false
    }

    /**
     * The answers of the selected row to check while the list is collapsed: the buttons of the row are in the list, so
     * without these the user could answer only with the keys.
     */
    private val dockRowAdd = button("", null, "review-dock-row-add", "", UiButton.Kind.LIME_OUTLINE, listOf("R")) { runSelectedRow(ReviewGapAction.ADD) }
        .apply { isVisible = false }
    private val dockRowClose = button("", null, "review-dock-row-close", "", keys = listOf(AppShortcuts.deleteBadge())) { runSelectedRow(ReviewGapAction.CLOSE) }
        .apply { isVisible = false }

    /** Asks if the review is finished while possible points are open. Tests replace the window. */
    internal var finishAsk: ReviewFinishAsk = ReviewFinishDialog

    /** True after the window of [finishAsk] showed: it shows one time for each opened review. */
    private var finishAsked = false

    /** True while [finishButton] shows: all points are reviewed, and possible points are open. */
    private var finishReady = false

    /** True when the user finished the review with open possible points ([finishReview]). */
    private var finishedByUser = false

    /**
     * The last point that the user added by hand and did not accept yet, or null. While it is selected, "Accept, next"
     * shows in the place of "Finish review".
     */
    private var addedToAccept: String? = null
    private val message = FullTextLabel(" ").apply {
        name = "review-message"
        font = UiKit.font(12f)
        foreground = Palette.YELLOW
        isVisible = false
    }

    // ---- S2: option B "Focus card" (the user, 2026-12-16) ------------------------------------------

    /** "Step 6 of 6 · Review" above the list. The Detect tab sets the step numbers ([stepLabel]). */
    private val stepLine = FullTextLabel().apply {
        name = "review-step"
        font = UiKit.font(11.5f, UiKit.Weight.BOLD)
        foreground = Palette.LIME
        isVisible = false
    }

    /** The step of the review in the step row of the wizard, as "Step 6 of 6 · Review"; null shows no step line. */
    var stepLabel: String? = null
        set(value) {
            field = value
            stepLine.text = value?.uppercase(Locale.ROOT).orEmpty()
            stepLine.isVisible = value != null
        }

    private val doneBar = ThinBar().apply { name = "review-progress" }

    /** The rows to check in one quiet line: the removed points, the long gaps and the possible points. */
    private fun checkChip(name: String, icon: org.kordamp.ikonli.Ikon) = FullTextLabel().apply {
        this.name = name
        font = UiKit.font(12f)
        foreground = Palette.FG_2
        this.icon = UiKit.icon(icon, 15, Palette.YELLOW)
        iconTextGap = 5
        isVisible = false
    }
    private val removedChip = checkChip("review-chip-removed", Material2MZ.REPORT)
    private val gapChip = checkChip("review-chip-gap", Material2MZ.TIMER)
    private val candidateChip = checkChip("review-chip-candidate", Material2AL.HELP_OUTLINE)

    /** Step 5, part 1: the count of the winners that are not sure. A click shows only those points, and all again. */
    private val notSureChip = checkChip("review-chip-not-sure", Material2MZ.SIGNAL_CELLULAR_ALT).apply {
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) = toggleNotSure()
        })
    }
    private val chips = ChipLine().apply {
        name = "review-chips"
        add(removedChip)
        add(gapChip)
        add(candidateChip)
        add(notSureChip)
    }

    /** Step 5, part 2: the player at the near end of an Advanced point. */
    private val nearLabel = FullTextLabel().apply {
        name = "review-advanced-near"
        font = UiKit.font(12.5f)
        foreground = Palette.FG
        iconTextGap = 6
        toolTipText = tr("detect.review.nearTip")
    }

    /** Step 5, part 2: "Swap players" with a menu: this point, this point and the next points, or all. */
    private val swapButton = button(
        tr("detect.review.swapPlayers"), Material2MZ.SWAP_VERT, "review-swap", tr("detect.review.swapPlayersTip"),
    ) { showSwapMenu() }

    /** Step 5, part 2: the winner that the detection found, with the "sure" bars and "likely" or "not sure". */
    private val detectedLabel = object : EllipsisLabel() {
        // The manager (2026-12-30): a long text ends with "…", and the tooltip gives the full text
        override fun getToolTipText(): String? {
            val tip = super.getToolTipText()
            val full = text.orEmpty()
            if (width <= 0 || fittedText() == full) return tip
            return Html.wrappedTooltip(listOfNotNull(full, tip).joinToString("\n"), 360)
        }
    }.apply {
        name = "review-detected"
        font = UiKit.font(12.5f)
        foreground = Palette.FG_2
        iconTextGap = 6
    }

    /** Step 5, part 3: "Court image" (C) shows or hides the court image on the video. */
    private val courtButton = button(
        tr("detect.review.courtImage"), Material2MZ.SPORTS_TENNIS, "review-court", tr("detect.review.courtImageTip"), keys = listOf("C"),
    ) { toggleCourt() }

    /** The user (2026-12-30): "Ball" (B) shows or hides the ball and its bounces on the video ([ReviewBallData]). */
    private val ballButton = button(
        tr("detect.review.ball"), Material2MZ.TRIP_ORIGIN, "review-ball", tr("detect.review.ballTip"), keys = listOf("B"),
    ) { toggleBall() }

    /** Step 5, part 2: the line over the winner buttons; it shows only for a point of an Advanced result. */
    private val advancedLine = ChipLine(flex = detectedLabel).apply {
        name = "review-advanced-line"
        // The same band as the markup under it: its background, its side space, and space above and below
        isOpaque = true
        background = Palette.OVERLAY
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(8, 16, 8, 16),
        )
        add(nearLabel)
        add(swapButton)
        add(detectedLabel)
        add(courtButton)
        add(ballButton)
        isVisible = false
    }

    /** Step 5, part 5 (lab tools only): the confidence text and the evidence lines of the detection of the point. */
    private val expertText = javax.swing.JTextArea().apply {
        name = "review-expert"
        isEditable = false
        isFocusable = false
        lineWrap = true
        wrapStyleWord = true
        isOpaque = false
        font = UiKit.font(11.5f)
        foreground = Palette.FG_2
        border = BorderFactory.createEmptyBorder(0, 0, 4, 0)
    }

    /** Step 5, part 5 (lab tools only): the note of the user about the detection of the point. [noteForId] is its point. */
    private val noteArea = javax.swing.JTextArea(NOTE_ROWS, 20).apply {
        name = "review-expert-note"
        lineWrap = true
        wrapStyleWord = true
        font = UiKit.font(12f)
        foreground = Palette.FG
        caretColor = Palette.FG
        background = Palette.PANEL_DIM
        border = BorderFactory.createEmptyBorder(4, 8, 4, 8)
        toolTipText = tr("detect.review.noteTip")
        addFocusListener(object : java.awt.event.FocusAdapter() {
            override fun focusLost(e: java.awt.event.FocusEvent?) = saveNote()
        })
    }
    private var noteForId: String? = null

    /** Step 5, part 5: the Expert parts under the line of an Advanced point. Only with the lab tools. */
    private val expertBox = JPanel(BorderLayout(0, 2)).apply {
        name = "review-expert-box"
        isOpaque = false
        border = BorderFactory.createEmptyBorder(4, 16, 0, 16)
        add(expertText, BorderLayout.NORTH)
        add(FullTextLabel(tr("detect.review.noteLabel")).apply {
            font = UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)
            foreground = Palette.FG_3
        }, BorderLayout.CENTER)
        add(JPanel(BorderLayout()).apply {
            isOpaque = false
            val insets = noteArea.insets
            preferredSize = Dimension(100, NOTE_ROWS * noteArea.getFontMetrics(noteArea.font).height + insets.top + insets.bottom + 2)
            add(javax.swing.JScrollPane(noteArea).apply {
                border = BorderFactory.createLineBorder(Palette.LINE)
                horizontalScrollBarPolicy = javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            }, BorderLayout.CENTER)
        }, BorderLayout.SOUTH)
        isVisible = false
    }

    /** Saves the text of the note field for its point, when the text is new. */
    private fun saveNote() {
        val id = noteForId ?: return
        val text = noteArea.text.trim()
        if (text != host.noteOf(id)) host.setNote(id, text)
    }

    /** Step 5, part 5: the Expert parts of [point] (null: none), with its [rally] of an Advanced result. */
    private fun refreshExpert(point: PointV1?, rally: org.litvin.autodetect.DetectedRally?, near: Int?) {
        val shown = labTools && point != null && rally != null
        if (expertBox.isVisible != shown) {
            expertBox.isVisible = shown
            expertBox.revalidate()
        }
        if (point?.id != noteForId) {
            saveNote()
            noteForId = point?.id.takeIf { shown }
            noteArea.text = noteForId?.let(host::noteOf).orEmpty()
            noteArea.caretPosition = 0
        }
        if (!shown) return
        expertText.text = (listOfNotNull(PointConfidence.text(rally!!)) + EvidenceTexts.lines(rally, near, host.players)).joinToString("\n")
    }

    /** Step 5, part 5: the Expert text, or null when it hides. For the tests. */
    internal val expertTextForTest: String? get() = expertText.text.takeIf { expertBox.isVisible }

    /** Step 5, part 5: types [text] into the note field and leaves it. For the tests. */
    internal fun typeNoteForTest(text: String) {
        noteArea.text = text
        saveNote()
    }

    /**
     * Step 5, part 3 (layout A, the user, 2026-12-29): the court image at the top right of the video, with the bounces
     * and the last event ([ReviewCourtOverlay]). Only a point of an Advanced result with shots has it. "2nd serve" is a
     * chip of the review ([videoChips]), so the court does not show it again.
     */
    private val court = ReviewCourtOverlay().apply {
        heightScale = ReviewCourtOverlay.SHORT_HEIGHT
    }

    /** The point, the rally and the near player of the court image now, or null: no court image. */
    private var courtOf: Triple<String, org.litvin.autodetect.DetectedRally, Int?>? = null

    /** The shots of the court image now. */
    private var courtShots: List<ShotView> = emptyList()

    /**
     * The bounds of the selected point now in ms, also during a drag of a bound ([previewBounds]), or null: no point.
     * The shots, the marks under the bar and the ball show only inside them ([PointBounds], the user, 2026-12-30).
     */
    private var pointBounds: LongRange? = null

    /** The state of the court image that the video shows now ([drawBoard]), or null for no court image. */
    private var shownCourt: String? = null

    /** True when the user hid the court image (C). The review keeps the choice with its other kept choices. */
    private val courtHidden: Boolean get() = COURT_HIDDEN in host.overlayLayers()

    /** True when the video shows the court image of the selected point. */
    internal val courtShown: Boolean get() = courtOf != null && !courtHidden

    /** C and "Court image": hides or shows the court image. */
    private fun toggleCourt() {
        if (courtOf == null) return
        val kept = host.overlayLayers()
        host.setOverlayLayers(if (courtHidden) kept - COURT_HIDDEN else kept + COURT_HIDDEN)
        drawBoard(player.currentTimeMs(), force = true)
    }

    /**
     * The overlay file of the imported result (null: the run saved none), for the ball on the video. Only an Advanced
     * result in the paid app has the ball.
     */
    private val ballFile: File? by lazy {
        val record = newestRun?.first ?: return@lazy null
        reviewDir?.let { ReviewBallData.fileOf(it, record.resultFile) }
    }

    /** The ball, the landings and the bounces on the video, or null until the data is read (or with no data). */
    private var ball: DetectOverlay? = null

    /** True after the start of the read of [ballFile] (one time for each review). */
    private var ballRead = false

    /** True when the user hid the ball (B). The review keeps the choice with its other kept choices. */
    private val ballHidden: Boolean get() = BALL_HIDDEN in host.overlayLayers()

    /** True when the video shows the ball of an Advanced result. */
    internal val ballShown: Boolean get() = ball != null && !ballHidden && advancedLine.isVisible

    /** The state of the ball marks that the video shows now ([drawBoard]), or null for no marks. */
    private var shownBall: String? = null

    /** B and "Ball": hides or shows the ball on the video. */
    private fun toggleBall() {
        if (!advancedLine.isVisible || ballFile == null) return
        val kept = host.overlayLayers()
        host.setOverlayLayers(if (ballHidden) kept - BALL_HIDDEN else kept + BALL_HIDDEN)
        drawBoard(player.currentTimeMs(), force = true)
    }

    /**
     * Starts the read of the ball data in the background, at the first point of an Advanced result. The review does
     * not wait: the marks come when the data is ready. With no file, the button is off and its tooltip says why.
     */
    private fun readBall() {
        if (ballRead) return
        ballRead = true
        val file = ballFile
        if (file == null) {
            ballButton.isEnabled = false
            ballButton.toolTipText = tr("detect.review.ballMissingTip")
            return
        }
        Thread({
            val data = runCatching { ReviewBallData.read(file) }.getOrNull()
            EventQueue.invokeLater { ballReady(data) }
        }, "review-ball-read").apply { isDaemon = true }.start()
    }

    /** The ball data is read ([readBall]); null: the file cannot be read. */
    private fun ballReady(data: org.litvin.autodetect.DetectOverlayData?) {
        if (closed) return
        if (data == null) {
            ballButton.isEnabled = false
            ballButton.toolTipText = tr("detect.review.ballFailedTip")
            return
        }
        ball = ReviewBallData.overlayOf(data) {
            player.videoSize()?.let { size -> org.litvin.adjustments.GeometryTimeline.planAt(adjustments, player.currentTimeMs(), size.width, size.height) }
        }.apply {
            shotStarts = { courtShots }
            bounds = { pointBounds }
        }
        drawBoard(player.currentTimeMs(), force = true)
    }

    /** For tests: reads the ball data now, on this thread. */
    internal fun readBallNowForTest() {
        ballRead = true
        ballFile?.let { ballReady(runCatching { ReviewBallData.read(it) }.getOrNull()) }
    }

    /** The shapes of the ball marks for a video in [area] now, or none. For the snapshot programs. */
    internal fun ballShapesForTest(area: Rectangle2D.Double): List<org.litvin.media.OverlayShape> =
        ball?.takeIf { ballShown }?.shapes(player.currentTimeMs() / 1000.0, area).orEmpty()

    /** For tests: the state of the "Ball" button: shown, on, and its tooltip. */
    internal val ballButtonForTest: Triple<Boolean, Boolean, String?> get() = Triple(ballButton.isVisible, ballButton.isEnabled, ballButton.toolTipText)

    /**
     * During a drag of a bound of the selected point: the shots, the marks under the bar and the ball follow the bounds
     * of the drag.
     */
    private fun previewBounds() {
        val point = selectedPoint() ?: return
        setCourtPoint(point, bar.shownStart..bar.shownEnd)
    }

    /**
     * Step 5, part 3: the court image of [point] (null: none) with the [bounds] of the point now. It shows only with
     * shots of an Advanced result.
     */
    private fun setCourtPoint(point: PointV1?, bounds: LongRange? = point?.let { it.startMs.toLong()..it.endMs.toLong() }) {
        val detection = point?.let { detections[it.id] }
        val rally = point?.let { advancedRally(it.id) }?.takeIf { it.chain?.shots.orEmpty().isNotEmpty() }
        val next = if (point != null && detection != null && rally != null) Triple(point.id, rally, AdvancedReview.nearPlayer(point, detection)) else null
        courtButton.isVisible = next != null
        if (next == courtOf && bounds == pointBounds) return
        courtOf = next
        pointBounds = bounds
        // Step B: the new outcome of these bounds decides which shots count, also in the added part
        val judged = bounds != null && judging.judged(next?.first, bounds)
        courtShots = if (next == null || bounds == null) emptyList() else PointBounds.shots(next.second, next.third, host.players, bounds.first, bounds.last, judged)
        court.setPoint(rally, courtShots, emptyList(), bounds?.first ?: 0L, bounds?.last ?: 0L)
        // Step 5, part 4: the shots as marks under the bar, in the hitter color, with the speed
        fun mark(shot: ShotView) = ReviewBoundsBar.ShotMark(
            shot.startMs, shot.color,
            shot.kmh?.takeIf { ReviewEventText.speedText(it) != null }?.let { kotlin.math.round(it).toInt().toString() },
            ReviewEventText.at(listOf(shot), maxOf(shot.startMs, shot.endMs ?: shot.startMs)).orEmpty(),
        )
        // The manager (2026-12-30): each known hit inside the bounds; a hit that does not count for the winner is dimmed
        val notCounting = if (next == null || bounds == null) emptyList() else PointBounds.notCounting(next.second, next.third, host.players, bounds.first, bounds.last, judged)
        bar.setShotMarks((courtShots.filter { !it.afterPoint }.map(::mark) +
            notCounting.map { mark(it).copy(tip = tr("detect.review.shotNoCountTip"), dim = true) }).sortedBy { it.timeMs })
        drawBoard(player.currentTimeMs(), force = true)
    }

    /** The state of the court image at [nowMs]: the shots that ended, and the last event. Null: no court image. */
    private fun courtStateAt(nowMs: Long): String? {
        if (!courtShown) return null
        court.setTime(nowMs)
        val ended = courtShots.count { !it.afterPoint && it.endMs != null && it.endMs <= nowMs }
        return "${courtOf?.first}|$ended|${court.eventText}"
    }

    /** Step 5, part 3: the shapes of the court image for a video in [area], or none. For the snapshot programs. */
    internal fun courtShapesForTest(area: Rectangle2D.Double): List<org.litvin.media.OverlayShape> {
        if (!courtShown) return emptyList()
        court.board = shownBoard
        court.chipsBox = boxOf(ReviewChipsAss.place(videoChips, area, board = boardBoxForTest(area)))
        court.setTime(player.currentTimeMs())
        return court.shapes(area)
    }

    /** The scoreboard on the video now, or null. For the snapshot programs. */
    internal val boardForTest: Pair<ScoreboardScene, ScoreboardSettingsV1>? get() = shownBoard

    /** The box of the scoreboard in the video [area], as the overlay places it, or null. For the snapshot programs. */
    internal fun boardBoxForTest(area: Rectangle2D.Double): Rectangle2D? = shownBoard?.let { boardBoxOf(it, area) }

    /** The box of [board] in the video [area]. */
    private fun boardBoxOf(board: Pair<ScoreboardScene, ScoreboardSettingsV1>, area: Rectangle2D.Double): Rectangle2D? =
        runCatching {
            val (scene, style) = board
            val at = ScoreboardAss.place(scene, style, area.x, area.y, area.width, area.height)
            Rectangle2D.Double(at.x, at.y, scene.width * at.scale, scene.height * at.scale)
        }.getOrNull()

    /** Step 5, part 4: the shot marks under the bar. For the tests. */
    internal val shotMarksForTest: List<ReviewBoundsBar.ShotMark> get() = bar.shotMarksForTest

    /** Step 5, part 3: the last event of the court image, or null when the video shows no court image. For the tests. */
    internal val courtEventForTest: String?
        get() = if (!courtShown) null else court.setTime(player.currentTimeMs()).let { court.eventText }

    /** Shows only the open points with a winner that is not sure, or all rows again (the count above the list). */
    internal fun toggleNotSure() {
        notSureOnly = !notSureOnly && notSureCount > 0
        reload()
        // The filter selects the first point that it shows, when the selected row is not in the list
        if (notSureOnly && (selectedGap != null || notSurePoints().none { it.id == selectedId })) {
            notSurePoints().firstOrNull()?.let { select(it.id, play = false) }
        }
    }

    /** The points that the list shows while [notSureOnly] is on, in list order. */
    private fun notSurePoints(): List<PointV1> = (0 until model.size).mapNotNull { (model[it] as? PointItem)?.row?.point }

    /** True when the review closed because it is done (the last open item, "Finish review", or Accept all): the Detect tab then shows step 0. */
    internal var closedDone = false
        private set

    /** The open items at the last [refresh], or null before the first: the review closes when the last one goes. */
    private var lastOpenItems: Int? = null

    /** The open points at the last [refresh], or null before the first ([finishWhenDone]). */
    private var lastOpenPoints: Int? = null

    /** The open rows to check at the last [refresh] ([finishFacts]). */
    private var lastOpenRows = 0

    /**
     * The user (2026-12-18): the list can collapse. Then the side hides, the video gets its width, and this row under
     * the playback bar shows "Show the list", the count of the points to review, and the buttons of the selected point
     * (the same buttons: they move here from the side). The keys work the same in both states.
     */
    private val dockCount = FullTextLabel().apply {
        name = "review-dock-count"
        font = UiKit.font(12f)
        foreground = Palette.FG_3
    }
    private val showSideButton = UiButton(tr("detect.review.side.show"), Feather.SIDEBAR).apply {
        name = "review-side-show"
        toolTipText = tr("detect.review.side.showTip")
        isFocusable = false
        addActionListener { setSideCollapsed(false) }
    }
    /**
     * The author (2026-12-18, option 2 of design/review-list-toggle): "Hide the list" is a full-width button at the bottom
     * of the list panel, in the same corner as "Show the list" while the list is hidden, so the toggle stays in one place.
     */
    private val hideSideButton = UiButton(tr("detect.review.side.hide"), Feather.SIDEBAR).apply {
        name = "review-side-hide"
        toolTipText = tr("detect.review.side.hideTip")
        isFocusable = false
        addActionListener { setSideCollapsed(true) }
    }
    /**
     * The author (2026-12-18, way A): a collapsed list must not hide the warning of the selected point. A short yellow
     * label is over the video ([videoWarning]; a click on it shows the list with the card). Dismiss stays a Swing button
     * in the row under the video, with the warning sign, the full warning in its tooltip, and keyboard access.
     */
    private val dockDismiss = button(tr("review.ends.dismiss"), Material2MZ.REPORT_PROBLEM, "review-dock-dismiss", trUndo("review.check.dismissTip")) { dismissWarning() }.apply {
        isVisible = false
    }

    /** The warning of the selected point (the text of the card), or null. */
    private var selectedWarning: String? = null

    /** The short label over the video while the list is collapsed and the selected point has a warning, or null. */
    private var videoWarning: String? = null

    /** The box of the label of [videoWarning] in overlay pixels, as the overlay drew it last; null with no label. */
    @Volatile private var videoWarningBox: Rectangle2D.Double? = null

    /** Shows or hides the label over the video ([videoWarning]) after a change of the list or the selection. */
    private fun syncVideoWarning() {
        val next = if (sideCollapsed && selectedWarning != null) tr("detect.review.dock.warning") else null
        if (next == videoWarning) return
        videoWarning = next
        if (next == null) videoWarningBox = null
        showOverlay()
    }

    /** True when the mouse point ([x], [y] in the pixels of the video component) is on the label over the video. */
    private fun onVideoWarning(x: Int, y: Int): Boolean {
        val scale = player.overlayScale()
        return videoWarning != null && videoWarningBox?.contains(x * scale, y * scale) == true
    }

    /** A click on the label over the video: the list shows again, with the warning card. */
    internal fun openVideoWarning() {
        if (videoWarning != null) setSideCollapsed(false)
    }

    /** For tests: the label over the video, or null. */
    internal val videoWarningForTest: String? get() = videoWarning

    private val dock: JPanel by lazy {
        JPanel(DockLayout()).apply {
            name = "review-dock"
            isOpaque = true
            background = Palette.OVERLAY
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
                BorderFactory.createEmptyBorder(8, 16, 8, 16),
            )
            isVisible = false
            add(showSideButton)
            add(dockDismiss)
            add(dockCount)
            add(dockNote)
            add(dockRowAdd)
            add(dockRowClose)
        }
    }

    /** True while the list is collapsed ([setSideCollapsed]). Kept for the next review ([SIDE_COLLAPSED]). */
    internal var sideCollapsed = false
        private set

    /** The scroll pane of the list ([buildSide]). */
    private var listScroll: JScrollPane? = null

    /** The box of the warning card of the selected point in the side ([buildSide]). */
    private var currentBox: JComponent? = null

    /** The side panel and the box of its buttons ([buildSide]); the buttons move to [dock] while the list is collapsed. */
    private var sidePanel: JComponent? = null
    private var sideActionsBox: JComponent? = null

    /**
     * The width of the side panel. The user (2026-12-18): the list gets the smallest width where it fits, and the video
     * gets the rest. That is the width of the widest row and the column names ([listNeed]) with the scroll bar and the
     * border, and not less than [SIDE_MIN_WIDTH]. The same rule on Windows and macOS: the text widths come from the fonts
     * of the system. It does not change with the width of the window.
     */
    private val sideWidth: Int by lazy {
        val chrome = listScroll?.let { it.verticalScrollBar.preferredSize.width + it.insets.left + it.insets.right } ?: 0
        maxOf(SIDE_MIN_WIDTH, listNeed() + chrome + list.insets.left + list.insets.right + 1)
    }

    init {
        name = "detect-review"
        isFocusable = true
        background = Palette.PANEL
        // S2 (option B): the list and its actions at the left, the video at the right
        add(buildVideoColumn(), BorderLayout.CENTER)
        add(buildSide(), BorderLayout.WEST)
        installKeys()
        if (SIDE_COLLAPSED in host.overlayLayers()) setSideCollapsed(true)
        list.addListSelectionListener { event ->
            if (!listSync && !event.valueIsAdjusting) {
                // A click on a row: the row stays where it is under the pointer ([showSelected])
                byClick = true
                try {
                    when (val item = list.selectedValue) {
                        is PointItem -> select(item.row.point.id, play = true)
                        is GapItem -> playGap(item.gap)
                        is LabelRowItem -> playLabel(item.row)
                        is RemovedItem -> playRemoved(item.row)
                        // A game row is not a place to select: the selection goes back to the point or the gap
                        is GameItem, is GameHeadItem, is GameNoteItem -> EventQueue.invokeLater { syncListSelection() }
                        null -> Unit
                    }
                } finally {
                    byClick = false
                }
            }
        }

        player.onTimeChanged = { t -> EventQueue.invokeLater { onTime(t) } }
        player.onStatusChanged = { _ -> EventQueue.invokeLater { refreshPlayButton() } }

        player.load(videoFile)
        player.pause()
        player.applyPreviewAdjustments(adjustments)
        player.setRate(SessionSettings.toRate(SessionSettings.clampIndex(SessionSettings.playbackSpeedIndex)))
        reload()
        // The user (2026-12-30): the review starts in a game to check, not in a game that fits
        (points.firstOrNull { it.id == selectId } ?: reviewStartPoint(pointsToLookAt(), null) ?: reviewStartPoint(points, null))
            ?.let { select(it.id, play = false) }
        // After the first selection: the point that the window selects at the open is not a point that the user looked at
        openStats()
        if (labelDir != null) {
            Toolkit.getDefaultToolkit().addAWTEventListener(actionListener, java.awt.AWTEvent.KEY_EVENT_MASK or java.awt.AWTEvent.MOUSE_EVENT_MASK)
            deleteButton.toolTipText = trUndo("detect.label.deleteTip", "key" to AppShortcuts.DELETE.display)       // the second delete key of label mode
        }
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
        this.keys = keys
        toolTipText = tooltip
        // Space plays the video, so a button does not take the focus.
        isFocusable = false
        addActionListener { action(); focusVideo() }
    }

    /**
     * S2 (option B "Focus card", the user, 2026-12-16): the right part. The first-server question (a card), the video
     * with the chips of the selected row over it ([videoChips]), the winner row, the bounds bar, and the playback bar. The
     * user (2026-12-17): no strip above the video and no hint under the bar; their height goes to the video.
     */
    private fun buildVideoColumn(): JComponent {
        val video = JPanel(BorderLayout()).apply {
            background = Palette.VIDEO_BG
            add(player.component, BorderLayout.CENTER)
        }
        // The warning label over the video: mpv draws it, and the video component gets the mouse of the video on Windows
        // and macOS (as for the comment drag of the Points tab). A click on the label shows the list with the card.
        val labelMouse = object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (onVideoWarning(e.x, e.y)) openVideoWarning()
            }

            override fun mouseMoved(e: MouseEvent) {
                val hand = onVideoWarning(e.x, e.y)
                val next = if (hand) Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) else Cursor.getDefaultCursor()
                if (player.component.cursor != next) player.component.cursor = next
            }
        }
        player.component.addMouseListener(labelMouse)
        player.component.addMouseMotionListener(labelMouse)
        // The user (2026-12-18): less space between the bounds bar and the playback bar, and no line there
        val controls = Stack(pad = Insets(4, 16, 0, 16), gap = 6).apply {
            isOpaque = true
            background = Palette.OVERLAY
            border = BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE)
            add(overlapNote)
            add(bar)
        }
        return JPanel(BorderLayout()).apply {
            background = Palette.PANEL
            add(JPanel(BorderLayout()).apply {
                name = "review-ends-box"
                isOpaque = false
                border = BorderFactory.createEmptyBorder(10, 12, 10, 12)
                add(endsAsk, BorderLayout.CENTER)
                isVisible = false
            }.also { box -> endsBox = box }, BorderLayout.NORTH)
            add(video, BorderLayout.CENTER)
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                add(JPanel(BorderLayout()).apply {
                    isOpaque = false
                    // Step 5, part 2: the line of an Advanced point over the markup (part 5: the Expert card, lab tools only)
                    add(JPanel(BorderLayout()).apply {
                        isOpaque = false
                        add(advancedLine, BorderLayout.NORTH)
                        add(expertBox, BorderLayout.CENTER)
                    }, BorderLayout.NORTH)
                    // A197 item 17: the markup above the point bar
                    add(JPanel(BorderLayout()).apply {
                        isOpaque = false
                        markup?.let { add(it.panel, BorderLayout.NORTH) }
                        add(controls, BorderLayout.CENTER)
                        add(playbackBar, BorderLayout.SOUTH)
                    }, BorderLayout.CENTER)
                }, BorderLayout.CENTER)
                add(dock, BorderLayout.SOUTH)
            }, BorderLayout.SOUTH)
        }
    }

    /** The buttons of the side that move to [dock] while the list is collapsed, in the order of the side. */
    private val sideActions: List<JComponent> get() = listOf(acceptButton, previousButton, editPair, finishButton, message)

    /** Collapses or shows the list ([dock]). The state is kept with the other kept choices of the review. */
    internal fun setSideCollapsed(collapsed: Boolean) {
        if (collapsed == sideCollapsed) return
        sideCollapsed = collapsed
        if (collapsed) hints.dismiss(HintId.REVIEW_HIDE_LIST)
        // The row under the video has room for the texts
        if (collapsed) (sideActionsBox as? SideActions)?.compact = false
        val from = if (collapsed) sideActionsBox else dock
        val to = if (collapsed) dock else sideActionsBox
        sideActions.forEach { part ->
            from?.remove(part)
            to?.add(part)
        }
        showDockRow(selectedRowToCheck())
        sidePanel?.isVisible = !collapsed
        dock.isVisible = collapsed
        syncVideoWarning()
        val kept = host.overlayLayers()
        val next = if (collapsed) kept + SIDE_COLLAPSED else kept - SIDE_COLLAPSED
        if (next != kept) host.setOverlayLayers(next)
        revalidate()
        repaint()
    }

    /**
     * The row of [dock]: "Show the list" at the left, then the warning and its Dismiss (while the selected point has a
     * warning), then the count (or the message, while there is one), and the buttons at the right. A count or a message
     * with no room does not show. While "Finish review" shows, its note is on a line under the row ([dockNote]).
     */
    private inner class DockLayout : java.awt.LayoutManager {
        override fun addLayoutComponent(name: String?, comp: Component?) = Unit
        override fun removeLayoutComponent(comp: Component?) = Unit
        override fun minimumLayoutSize(parent: java.awt.Container) = preferredLayoutSize(parent)

        private val leftParts: List<Component> get() = listOf(showSideButton, dockDismiss)

        private fun buttons(parent: java.awt.Container) =
            parent.components.filter { it.isVisible && it !in leftParts && it !== dockCount && it !== message && it !== dockNote }

        /**
         * The height of [c] in the row, at its preferred width. The user (2026-12-28): Delete and "Add point after" were
         * 2 times higher than the other buttons. The pair of these buttons ([ButtonPair]) gives the height for its current
         * width, and that was still the width of the narrow side: the 2 buttons one over the other.
         */
        private fun rowHeight(c: Component): Int =
            if (c is HeightForWidth) c.heightForWidth(c.preferredSize.width) else c.preferredSize.height

        override fun preferredLayoutSize(parent: java.awt.Container): Dimension {
            val insets = parent.insets
            val parts = parent.components.filter { it.isVisible && it !== dockNote }
            val width = parts.sumOf { it.preferredSize.width } + DOCK_GAP * (parts.size - 1).coerceAtLeast(0)
            val height = parts.maxOfOrNull { rowHeight(it) } ?: 0
            return Dimension(insets.left + insets.right + width, insets.top + insets.bottom + height + noteHeight())
        }

        private fun noteHeight() = if (dockNote.isVisible) dockNote.preferredSize.height + DOCK_NOTE_GAP else 0

        override fun layoutContainer(parent: java.awt.Container) {
            val insets = parent.insets
            val height = parent.height - insets.top - insets.bottom - noteHeight()
            if (dockNote.isVisible) {
                val room = parent.width - insets.left - insets.right
                val w = minOf(dockNote.preferredSize.width, room)
                dockNote.setBounds(parent.width - insets.right - w, insets.top + height + DOCK_NOTE_GAP, w, dockNote.preferredSize.height)
            }
            fun place(c: Component, x: Int, w: Int) {
                val h = rowHeight(c)
                c.setBounds(x, insets.top + (height - h) / 2, w, h)
            }
            // A narrow window (2026-12-28: Dismiss went over "Next"): Previous, Delete and Add show only their icon and
            // key, as in the low side ([SideActions.compact]). Their full text is in the tooltip.
            (sideActionsBox as? SideActions)?.let { actions ->
                val parts = leftParts.filter { it.isVisible } + buttons(parent)
                // The width that the compact buttons get back with their full texts (SideActions keeps the text in the
                // accessible name)
                val saving = if (!actions.compact) 0 else listOf(previousButton, deleteButton, addButton).filter { it.isVisible }.sumOf { b ->
                    b.getAccessibleContext().accessibleName?.takeIf { it.isNotEmpty() }?.let { b.getFontMetrics(b.font).stringWidth(it) + b.iconTextGap } ?: 0
                }
                val need = parts.sumOf { it.preferredSize.width } + saving + DOCK_GAP * (parts.size - 1).coerceAtLeast(0)
                actions.compact = need > parent.width - insets.left - insets.right
            }
            var left = insets.left
            leftParts.filter { it.isVisible }.forEach { part ->
                place(part, left, part.preferredSize.width)
                left += part.preferredSize.width + DOCK_GAP
            }
            var right = parent.width - insets.right
            buttons(parent).asReversed().forEach { button ->
                val w = button.preferredSize.width
                right -= w
                place(button, right, w)
                right -= DOCK_GAP
            }
            val text: JLabel = if (message.isVisible && message.parent === parent) message else dockCount
            val other = if (text === message) dockCount else message
            if (other.parent === parent) other.setBounds(0, 0, 0, 0)
            val room = right - left
            if (text.preferredSize.width <= room) place(text, left, text.preferredSize.width) else text.setBounds(0, 0, 0, 0)
        }
    }

    /** The box of the first-server question above the video: it shows only with the question. */
    private var endsBox: JPanel? = null

    /**
     * S2 (option B): the left part. A calm head (the step, the count, a thin bar, and one line of the rows to check), the
     * selected row, the column names, the list, and the actions of the selected point. "Accept all points and close" and
     * "Continue later" stay at the bottom (the user, 2026-12-16: keep all functions).
     */
    private fun buildSide(): JComponent {
        val head = Stack(pad = Insets(14, 16, 10, 16), gap = 6).apply {
            isOpaque = false
            add(SplitLine(stepLine, sub))
            add(doneBar)
            add(chips)
            if (labelDir != null) add(labelStatus)
            // The warnings of the detection. The manager (2026-12-18): one line with an ellipsis, so that the list keeps
            // its rows in a small window; the full text is in the tooltip and the accessible description.
            DetectTexts.warnings(host.warnings())?.let { text ->
                add(object : EllipsisLabel(host.warnings().joinToString(" · ", transform = DetectTexts::warning)) {
                    // The text must not make the side wider: the label shows what fits, with an ellipsis that shows also
                    // with the fractional text widths of the app (2026-12-28: "...of this dou" with no ellipsis)
                    override fun getPreferredSize(): Dimension = super.getPreferredSize().apply { width = minOf(width, SIDE_MIN_WIDTH - 32) }
                    override fun getMinimumSize(): Dimension = Dimension(0, super.getMinimumSize().height)
                }.apply {
                    name = "review-warning"
                    font = UiKit.font(12f)
                    foreground = Palette.YELLOW
                    icon = UiKit.icon(Material2MZ.REPORT_PROBLEM, 14, Palette.YELLOW)
                    iconTextGap = 6
                    toolTipText = Html.wrappedTooltip(text, 320)
                    accessibleContext.accessibleDescription = text
                })
            }
        }
        // The user (2026-12-18): no title row of the selected point ("Point 14 · 04:33:51.0 · 18.0 s"): the chip over
        // the video names it, and the list starts higher. The box shows only with a warning card.
        val current = Stack(pad = Insets(10, 16, 10, 16), gap = 6).apply {
            isOpaque = false
            isVisible = false
            border = BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE)
            add(gameWarningCard)
            add(endsAnswers)
        }.also { currentBox = it }
        val scroll = JScrollPane(list).also { listScroll = it }.apply {
            // The start of the review: the selected row goes to the top when the list gets its size
            viewport.addComponentListener(object : java.awt.event.ComponentAdapter() {
                override fun componentResized(event: java.awt.event.ComponentEvent) {
                    if (topPending != null) EventQueue.invokeLater { scrollToTop() }
                }
            })
            // The row hints follow the rows in view
            viewport.addChangeListener {
                hintsLater()
                // A scroll moves another row under the pointer
                if (hoveredId != null) hoverAt(list.mousePosition)
            }
            border = BorderFactory.createEmptyBorder()
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBar.unitIncrement = ROW_HEIGHT
            viewport.background = Palette.PANEL
            setColumnHeaderView(ColumnNames())
        }
        // A197 item 14 (the user, 2026-12-13): no Fast review switch in the release review for now
        // The user (2026-12-17, option B): no "Next gap row", "Accept all" or "Continue later" buttons. The review ends
        // when the last open item goes; the user leaves it with the sidebar. G and Esc stay, as Help says.
        val actions = SideActions(acceptButton, finishButton, finishNote, previousButton, editPair, deleteButton, addButton, message, Insets(12, 14, 12, 14), 8)
            .also { sideActionsBox = it }.apply {
                isOpaque = true
                background = Palette.PANEL
                border = BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE)
                listOf(acceptButton, finishButton, finishNote, previousButton, editPair, message).forEach { add(it) }
            }
        val north = Stack().apply {
            isOpaque = false
            add(head)
            add(current)
        }
        lateinit var south: JComponent
        return object : JPanel(BorderLayout()) {
            override fun getPreferredSize() = Dimension(sideWidth, 100)

            // The manager (2026-12-18): when the list would show fewer than MIN_LIST_ROWS rows with the full buttons,
            // the buttons are compact. The full height comes from the full texts, so the choice does not change
            // back and forth.
            override fun doLayout() {
                val w = width - insets.left - insets.right
                if (w > 0) {
                    val full = actions.heightWith(w, false)
                    val now = org.litvin.ui.commons.heightAtWidth(actions, w)
                    val list = height - insets.top - insets.bottom - org.litvin.ui.commons.heightAtWidth(north, w) -
                        (south.preferredSize.height - now + full) - COLUMN_NAMES_HEIGHT
                    // While the list is collapsed, the row under the video decides ([DockLayout])
                    if (!sideCollapsed) actions.compact = list < MIN_LIST_ROWS * ROW_HEIGHT
                }
                super.doLayout()
            }
        }.also { sidePanel = it }.apply {
            name = "review-side"
            background = Palette.PANEL_DIM
            border = BorderFactory.createMatteBorder(0, 0, 0, 1, Palette.LINE)
            add(north, BorderLayout.NORTH)
            add(scroll, BorderLayout.CENTER)
            add(object : JPanel(BorderLayout()) {
                // A199 (S2): the height of the buttons follows the width (a ButtonPair in one row or in two). Before
                // the first layout the stacks have no width, and the buttons went out of their stack (1202x754). The
                // height comes from the width of the side.
                override fun getPreferredSize(): Dimension {
                    val side = parent?.let { it.width - it.insets.left - it.insets.right }?.takeIf { it > 0 }
                    val w = side ?: (sideWidth - 1)
                    return Dimension(w, org.litvin.ui.commons.heightAtWidth(actions, w))
                }
            }.apply {
                isOpaque = false
                add(actions, BorderLayout.CENTER)
            }.let { buttons ->
                JPanel(BorderLayout()).also { south = it }.apply {
                    isOpaque = false
                    add(buttons, BorderLayout.CENTER)
                    // "Hide the list" under the buttons, with a line above it (the padding of the row of "Show the list")
                    add(JPanel(BorderLayout()).apply {
                        name = "review-side-hide-row"
                        isOpaque = true
                        background = Palette.PANEL
                        border = BorderFactory.createCompoundBorder(
                            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
                            BorderFactory.createEmptyBorder(8, 14, 8, 14),
                        )
                        add(hideSideButton, BorderLayout.CENTER)
                    }, BorderLayout.SOUTH)
                }
            }, BorderLayout.SOUTH)
        }
    }

    /** The names of the columns of the list, at the places of the row texts ([RowRenderer]). */
    private inner class ColumnNames : JComponent() {
        init {
            name = "review-columns"
            isOpaque = true
            background = Palette.PANEL
            font = UiKit.font(11f, UiKit.Weight.SEMIBOLD)
            layout = null
        }

        override fun getPreferredSize() = Dimension(100, COLUMN_NAMES_HEIGHT)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = background
                g2.fillRect(0, 0, width, height)
                g2.color = Palette.LINE
                g2.drawLine(0, 0, width, 0)
                g2.drawLine(0, height - 1, width, height - 1)
                g2.font = font
                g2.color = Palette.FG_3
                val baseline = (height + g2.fontMetrics.ascent - g2.fontMetrics.descent) / 2
                g2.drawString(tr("detect.review.col.start"), START_X, baseline)
                g2.drawString(tr("detect.review.col.length"), LENGTH_X, baseline)
                g2.drawString(tr("detect.review.col.serve"), SERVER_RING_X - (SERVER_DISC - 8) / 2, baseline)
                val gap = tr("detect.review.col.gap")
                g2.drawString(gap, width - GAP_RIGHT - g2.fontMetrics.stringWidth(gap), baseline)
            } finally {
                g2.dispose()
            }
        }
    }

    private fun installKeys() {
        fun bind(key: String, action: () -> Unit) {
            val id = "review.$key"
            // Swing uses a binding of the focused window only while this panel shows: on another tab, the keys go
            getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), id)
            actionMap.put(id, object : AbstractAction() {
                override fun actionPerformed(e: ActionEvent?) {
                    // Step 5, part 5: the note field gets the keys. Escape goes back to the keys of the review.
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
                    // Backspace and Delete edit the text of a focused text field: they do not delete a point
                    if (key.endsWith("BACK_SPACE") || key.endsWith("DELETE")) {
                        val focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
                        if (focus is javax.swing.text.JTextComponent && focus.isEditable) return
                    }
                    action()
                }
            })
        }
        bind("SPACE") { togglePlay() }
        bind("UP") { changeSpeedBy(-1) }
        bind("DOWN") { changeSpeedBy(1) }
        bind("ENTER") { acceptAndNext() }
        bind("LEFT") { playbackBar.flashSeek(-STEP_MS); nudge(-STEP_MS) }
        bind("RIGHT") { playbackBar.flashSeek(STEP_MS); nudge(STEP_MS) }
        bind("shift LEFT") { playbackBar.flashSeek(-LONG_STEP_MS); nudge(-LONG_STEP_MS) }
        bind("shift RIGHT") { playbackBar.flashSeek(LONG_STEP_MS); nudge(LONG_STEP_MS) }
        bind("F") { toggleFrameStep() }
        bind("I") { setStartHere() }
        bind("O") { setEndHere() }
        bind("R") { acceptAndNext() }
        bind("shift R") { previousPoint() }
        bind("N") { addAfterSelected() }
        bind("G") { nextLongGap() }
        bind("C") { toggleCourt() }
        bind("B") { toggleBall() }
        bind("T") { toggleSelectedGame() }
        bind(AppShortcuts.TOGGLE_FAVORITE.keyStroke) { toggleFavoriteSelected() }
        // On macOS also Backspace: the delete key of a Mac keyboard (the user, 2026-12-18)
        AppShortcuts.deleteStrokes().forEach { stroke ->
            bind(stroke) { deleteSelected() }
            // A197 item 31: label mode has a second delete: the clip is a fault serve, not a rally.
            if (labelDir != null) bind("shift $stroke") { deleteSelected(DeclinedPoint.REASON_FAULT) }
        }
        bind(AppShortcuts.UNDO.keyStroke) { undoLast() }
        bind("ESCAPE") { close() }
        markup?.let { m ->
            // The keys of the markup are the keys of the Points tab: Q, W, E (and the advanced keys), and S for the serve
            m.keys().forEach { key -> bind(key.stroke) { key.action() } }
            bind(AppShortcuts.SWITCH_SERVE.keyStroke) { switchServer() }
        }
    }

    /** A197 item 17: the other player serves the selected point (the serve button or S), as S in the Points tab. */
    private fun switchServer() {
        // The user (2026-12-27): a row to check is not the point before it
        if (selectedRowToCheck()) return
        val id = selectedId ?: return
        host.switchServer(id)
        scoreChanged()
    }

    /** A: the selected point becomes a favorite or stops being one, as A in the Points tab. A row to check has no star. */
    private fun toggleFavoriteSelected() {
        if (selectedRowToCheck()) return
        selectedId?.let(::toggleFavorite)
    }

    /** The star of a row or A. The review state of the point does not change: a favorite is not an accepted point. */
    private fun toggleFavorite(id: String) {
        host.toggleFavorite(id)
        reload()
    }

    /** The score of the project changed (a winner, the server, Override score): the rows, the markup and the board. */
    private fun scoreChanged() {
        if (closed) return
        reload()
        markup?.render()
        drawBoard(player.currentTimeMs(), force = true)
    }

    private fun focusVideo() {
        requestFocusInWindow()
    }

    /** The user (2026-12-18): on a small window the bounds bar has a lower track, and the video gets the height. */
    override fun doLayout() {
        bar.low = height in 1 until LOW_TRACK_BELOW
        super.doLayout()
    }

    override fun addNotify() {
        super.addNotify()
        if (!openTold && !closed) {
            openTold = true
            analytics.record(AnalyticsEvent.DetectReviewShown(true))
            activeTime.start(javax.swing.SwingUtilities.getWindowAncestor(this))
        }
        EventQueue.invokeLater { if (!closed) focusVideo() }
        hintsLater()
    }

    // ---- Hints (the author, 2026-12-18) -------------------------------------------------------------------

    /** The open points and the open rows to check, of the last [refresh]. */
    private var hintOpen = 0
    private var hintRows = 0
    private var hintsPending = false

    /** Asks for [updateHints] after the layout, one time for many calls. */
    private fun hintsLater() {
        if (hints === HintController.NONE || hintsPending) return
        hintsPending = true
        EventQueue.invokeLater {
            hintsPending = false
            updateHints()
        }
    }

    /** The hint of a row of the list: the first row of each kind has one. */
    private fun hintOf(item: Item): HintId? = when (item) {
        is RemovedItem -> when {
            item.row.candidate -> HintId.REVIEW_CANDIDATE
            item.row.gapItem -> HintId.REVIEW_GAP
            else -> HintId.REVIEW_REMOVED
        }
        is GapItem, is LabelRowItem -> HintId.REVIEW_GAP
        is PointItem -> HintId.REVIEW_WARNING.takeIf { item.row.point.id in gameWarnings }
        is GameItem, is GameHeadItem, is GameNoteItem -> null
    }

    /**
     * The one-time hints of the review. First the panel under the video (the author, 2026-12-19): play, the start or
     * end, the winner. Then "Accept, next" after the user closed it, and the other hints after that (HintController
     * `after`). The first balloon is above the panel under the video: it covers only the lower part of the video, never
     * the playback bar. The other balloons stay in the list column. A row hint points at the first row of its kind
     * while that row is in view.
     */
    private fun updateHints() {
        if (hints === HintController.NONE || closed || !isShowing) return
        val side = sidePanel ?: return
        val under = markup?.panel?.takeIf { it.isShowing } ?: bar.takeIf { it.isShowing }
        if (under != null) {
            // Not first: "New: Detect" at the sidebar goes before it (the author, 2026-12-18). The other review hints
            // wait for it through `after`.
            hints.show(HintId.REVIEW_PLAY, under, tr("detect.hint.reviewPlay"), HintBalloon.Placement.ABOVE)
        }
        if (acceptButton.isShowing) {
            hints.show(HintId.REVIEW_ACCEPT, acceptButton, tr("detect.hint.reviewAccept", "key" to "R"), HintBalloon.Placement.ABOVE,
                within = side, after = HintId.REVIEW_PLAY)
        }
        val view = listScroll?.viewport?.viewRect
        val firsts = LinkedHashMap<HintId, Int>()
        for (i in 0 until model.size) hintOf(model[i])?.let { firsts.putIfAbsent(it, i) }
        for (id in ROW_HINTS) {
            val index = firsts[id]
            val cell = index?.let { list.getCellBounds(it, it) }
            if (cell == null || view == null || sideCollapsed || !view.contains(cell.x, cell.y + cell.height / 2)) {
                hints.hide(id)
                continue
            }
            val below = cell.y + cell.height / 2 - view.y < view.height / 2
            val text = tr(
                when (id) {
                    HintId.REVIEW_CANDIDATE -> "detect.hint.reviewCandidate"
                    HintId.REVIEW_REMOVED -> "detect.hint.reviewRemoved"
                    HintId.REVIEW_GAP -> "detect.hint.reviewGap"
                    else -> "detect.hint.reviewWarning"
                },
            )
            hints.show(id, list, text, if (below) HintBalloon.Placement.BELOW else HintBalloon.Placement.ABOVE,
                area = cell, within = side, after = HintId.REVIEW_ACCEPT)
        }
        // Not with "Finish review": its window and its note say what is left (the user, 2026-12-27)
        if (hintOpen == 0 && hintRows > 0 && !finishReady && sub.isShowing) {
            hints.show(HintId.REVIEW_ROWS_LEFT, sub, tr("detect.hint.reviewRowsLeft", "n" to hintRows), HintBalloon.Placement.BELOW,
                within = side, after = HintId.REVIEW_ACCEPT)
        } else {
            hints.hide(HintId.REVIEW_ROWS_LEFT)
        }
        // A small window: the video is narrow next to the list
        if (hideSideButton.isShowing && width - side.width < SMALL_VIDEO_WIDTH) {
            hints.show(HintId.REVIEW_HIDE_LIST, hideSideButton, tr("detect.hint.hideList"), HintBalloon.Placement.ABOVE,
                within = side, after = HintId.REVIEW_ACCEPT)
        } else {
            hints.hide(HintId.REVIEW_HIDE_LIST)
        }
    }

    /** The Detect tab shows the review already: the focus goes to it. */
    override fun toFront() = focusVideo()

    // ---- State ---------------------------------------------------------------------------------------

    private fun selectedPoint(): PointV1? = points.firstOrNull { it.id == selectedId }

    /** The Points tab calls it after the clips of the project changed. */
    override fun pointsChanged() {
        if (!closed) reload()
    }

    /**
     * Reads the clips of the project again and shows them. The selection stays, or goes to the nearest clip. The list
     * keeps its scroll place (the user, 2026-12-30): the row [anchor] (else the first row in view) stays at its place on
     * the screen. Only a change of the selected point scrolls the list ([showSelected]).
     */
    private fun reload(anchor: String? = null) {
        val before = selectedPoint()
        points = host.points()
        judging.sync(points)
        overlaps = PointOverlaps.byIndex(points)
        if (points.none { it.id == selectedId }) {
            selectedId = before?.let { old -> points.minByOrNull { abs(it.startMs - old.startMs) }?.id }
        }
        listSync = true
        try {
            val gaps = ReviewGaps.gaps(points)
            // With the gap items of the run, the review does not compute gap rows from the points of now.
            // With the gap items off (GapItems.enabled), no long-gap rows show outside label mode.
            gapRows = if (labelDir == null && GapItems.enabled && !runGapItems) ReviewGaps.gapRows(points, emptySet(), { null }, { null }, gapClosed) else emptyList()
            reviewDir?.let { dir -> refreshDeepDetections(runCatching { DetectDeclined.read(dir) }.getOrDefault(emptyList())) }
            removedRows = readRemoved()
            if (labelDir != null) refreshLabel()
            val labelOpen = labelRows.filter { it.state == LabelItem.STATE_OPEN }
            val servers = points.associate { it.id to host.serverOf(it.id) }
            // A197 item 20: the game check of the project score: the server changes inside a game of the score, so a point
            // is probably missing in that game or a winner is wrong. Only the user's winners, servers and overrides.
            val places = host.gamePlaces()
            val winners = points.map { host.winnerSet(it.id) }
            priorKeys = priorKeys(winners, places)
            cardKeys.clear()
            val warned = ReviewGameMarks.midGame(points.map { it.id }, servers, places)
            gameWarnings = warned.mapNotNull { id ->
                val index = points.indexOfFirst { it.id == id }
                val before = points.subList(0, index).lastOrNull { servers[it.id] != null }?.let { servers[it.id] }
                // The user (2026-12-18): a dismissed warning stays closed until its facts change ([dismissWarning])
                val key = "server|$id|$before|${servers[id]}|${priorKeys[id].orEmpty()}"
                if (key in ends.dismissedChecks) return@mapNotNull null
                cardKeys.getOrPut(id) { mutableListOf() } += key
                id to tr(
                    "review.server.midGame",
                    "from" to (before?.let(host.players::name) ?: "?"), "to" to (servers[id]?.let(host.players::name) ?: "?"),
                )
            }.toMap()
            val sides = points.indices.map { serveSide(points, winners, places, it) }
            // A197 item 32: the serve check of the score: the sure server end and serve side that the run saw. The game
            // of a point is known when each point before it has a winner (or "No point"), as the game rows.
            val undecided = winners.indexOfFirst { it == null }
            val known = points.take(if (undecided < 0) points.size else undecided + 1).map { it.id }
            // E496 (the user, 2026-12-20, option A): the side check goes past up to 2 points with no winner in a row
            // (they keep the score) and warns once for each break (rules R1-R3 of ReviewGameMarks)
            val checkedCount = ReviewGameMarks.checkedCount(winners.map { it != null })
            val checked = points.take(checkedCount).map { it.id }
            val checkSides = points.indices.map { if (it < checkedCount) host.serveSideOf(points[it].id) else null }
            val decided = points.indices.filter { winners[it] != null }.map { points[it].id }.toSet()
            val serveWarnings = serveCheck(known, sides, places, servers, checked, checkSides, decided)
            val seen = seenServes()
            val reads = points.indices.filter { points[it].id in seen && points[it].id in checked && checkSides[it] != null }.map { points[it].id }
            // The reads that agree with the score (the side and, where it is checked, the end): one warning stands for a
            // break of several reads, so the warnings do not count them
            serveTally = reads.size to reads.count { it !in endWarned && seen.getValue(it).side == checkSides[points.indexOfFirst { p -> p.id == it }] }
            gameWarnings = (gameWarnings.keys + serveWarnings.keys).associateWith { id ->
                listOfNotNull(gameWarnings[id], serveWarnings[id]).joinToString(" ")
            }
            // Idea 6: the possible point of each warning gap, live: it goes when its warning goes
            removedRows = (removedRows + candidateRows()).sortedBy { it.pointStartMs }
            // The user (2026-12-30): the list of an Advanced result grouped by games. A game that fits shows no possible
            // point and no removed point; they come back when the game does not fit any more.
            val layoutBefore = gameLayout
            gameLayout = gameLayoutOf(winners)
            gameLayout?.let { layout ->
                val fitting = ReviewGameGroups.nowFitting(layoutBefore, layout)
                fitsNow += fitting
                // The user (2026-12-30): a game that starts to fit closes, and the review goes to the next game to check
                selectedId?.let { layoutBefore?.groupOf(it)?.key }?.takeIf { it in fitting }?.let { key ->
                    EventQueue.invokeLater { if (!closed) nextGameToCheck(key) }
                }
                // The manager (2026-12-30): while the review is not finished, a game that does not fit any more loses the
                // mark "accepted with its game", in the same undo step as the change
                if (!closedDone) {
                    val cleared = ReviewGameGroups.toUnaccept(layoutBefore, layout, points).takeIf { it.isNotEmpty() }?.let { host.setGameAccepted(it, false) }
                    if (!cleared.isNullOrEmpty()) {
                        points = host.points()
                        joinUnaccepted(cleared)
                    }
                }
                // A game that is checked (it fits, or it has one message) shows no warnings of the server, the serve
                // side or the ends on its points
                gameWarnings = gameWarnings.filterKeys { id -> layout.groupOf(id)?.let { it.game.state == ReviewGameFit.State.NOT_CHECKED && !it.scoreSet } == true }
                val starts = points.map { it.startMs.toLong() to it.id }
                removedRows = removedRows.filter { ReviewGameGroups.groupAt(it.pointStartMs.toLong(), starts, layout)?.done != true }
                gapRows = gapRows.filter { gap -> points.getOrNull(gap.afterIndex)?.let { layout.groupOf(it.id)?.done } != true }
            }
            // The manager (2026-12-30): a point after a point with no winner in the same game has no warning of the server,
            // the serve side or the ends: the score cannot count the point with no winner, so the cause is that point, and
            // that point has the warning sign. (A checked point keeps its warning: the serve check of the score warns on
            // the points that the user decided; question to the manager.)
            val indexOf = points.withIndex().associate { (i, point) -> point.id to i }
            val sameGame = { a: String, b: String ->
                gameLayout?.let { it.groupOf(a)?.key != null && it.groupOf(a)?.key == it.groupOf(b)?.key }
                    ?: (places[a]?.game != null && places[a]?.game == places[b]?.game)
            }
            gameWarnings = gameWarnings.filterKeys { id ->
                val i = indexOf[id] ?: return@filterKeys false
                (0 until i).none { j -> winners[j] == null && sameGame(points[j].id, id) }
            }
            if (gapRows.none { it.key == selectedGap } && labelOpen.none { it.key == selectedGap } &&
                removedRows.none { removedKey(it) == selectedGap }
            ) {
                selectedGap = null
            }
            val suspects = suspectsOf(gameLayout, winners)
            val rows = points.mapIndexed { index, point ->
                // Step 5, part 1: the facts of a point of an Advanced result (the paid app only)
                val rally = advancedRally(point.id)
                val open = point.auto?.reviewed == false
                // The manager (2026-12-30): a point with no winner has the warning sign until the user decides or accepts it,
                // in each game state and also in a list with no games
                val noWinner = winners[index] == null && open
                Row(
                    // The manager (2026-12-30): in a grouped list the row shows the server of its game, so the header and
                    // its rows never show two servers
                    index + 1, point, winners[index], gaps[index], gameLayout?.groupOf(point.id)?.game?.server ?: servers[point.id],
                    point.id in gameWarnings,
                    sides[index], overlaps[index].orEmpty().map { it + 1 },
                    sure = rally?.takeIf { open }?.let { sureFor(point.id, it) },
                    ending = rally?.let { markup?.endingOf(point.id) }?.let { AdvancedReview.listEnding(it, checked = !open) },
                    suspect = if (noWinner) tr("review.games.noWinnerTip") else suspects[point.id]?.tip,
                    probable = noWinner || suspects[point.id]?.probable == true,
                    calmBars = gameLayout?.groupOf(point.id)?.game?.state == ReviewGameFit.State.CHECK,
                )
            }
            // The manager (2026-12-30): the count and the filter leave out the games that fit, as the progress does
            val toCheck = { row: Row ->
                row.sure?.notSure == true && (row.point.id in winnerChanged || gameLayout?.groupOf(row.point.id)?.done != true)
            }
            notSureCount = rows.count(toCheck)
            if (notSureCount == 0) notSureOnly = false
            // A gap row goes between the two points of its gap (A92).
            val gapsBefore = gapRows.associateBy { it.afterIndex }
            // A197 item 19: a game row goes after the last point of its game. The rows come from the project score (the
            // user's winners, servers and overrides): a point with no winner does not change the score.
            val marks = host.gameMarks()
            // A197 item 31: an open row of label mode goes before the first point that starts at its start or later.
            // A197 item 32: the same for a removed row of the run.
            val extra = (labelOpen.map { it.startMs to LabelRowItem(it) } + removedRows.map { it.pointStartMs.toLong() to RemovedItem(it) })
                .sortedBy { it.first }
            var nextExtra = 0
            val layout = gameLayout
            val items = if (notSureOnly) {
                // Step 5, part 1: only the points with a winner that is not sure, with no other rows
                rows.filter(toCheck).map(::PointItem)
            } else if (layout != null) {
                // The user (2026-12-30): a header for each game, and the rows of the open games. A row to check goes into
                // the game of the point after it. The header shows the game, so the list has no game rows of the score.
                val flat = rows.flatMapIndexed { index, row ->
                    val label = ArrayList<Item>()
                    while (nextExtra < extra.size && extra[nextExtra].first <= row.point.startMs) label += extra[nextExtra++].second
                    label + listOfNotNull(gapsBefore[index]?.let(::GapItem), PointItem(row))
                } + extra.drop(nextExtra).map { it.second }
                gameItems(flat, layout)
            } else {
                rows.flatMapIndexed { index, row ->
                    val label = ArrayList<Item>()
                    while (nextExtra < extra.size && extra[nextExtra].first <= row.point.startMs) label += extra[nextExtra++].second
                    label + listOfNotNull(gapsBefore[index]?.let(::GapItem), PointItem(row), marks[row.point.id]?.let(::GameItem))
                } + extra.drop(nextExtra).map { it.second }
            }
            val place = scrollPlace(anchor)
            if (model.size != items.size) {
                model.clear()
                items.forEach(model::addElement)
            } else {
                items.forEachIndexed { index, item -> if (model[index] != item) model[index] = item }
            }
            syncListSelection()
            place?.let(::restoreScrollPlace)
        } finally {
            listSync = false
        }
        refresh()
        // The last detected point can be gone, or the first one can be back, also while the video is paused (B-101).
        if ((host.watermark?.isShown == true) != shownWatermark) drawBoard(player.currentTimeMs())
    }

    private fun refresh() {
        val point = selectedPoint()
        val total = player.totalDurationMs().takeIf { it > 0 } ?: points.lastOrNull()?.endMs?.toLong()?.plus(WINDOW_PAD_MS) ?: 1L
        val place = selectedPlace()
        if (place != null) {
            // The user (2026-12-27): the bar shows the range of each row to check, also before the first point. The point
            // before the row can be minutes away, so the window is around the row, with no edges to drag.
            val windowStart = (place.first - WINDOW_PAD_MS).coerceAtLeast(0)
            val windowEnd = (place.last + WINDOW_PAD_MS).coerceAtMost(total.coerceAtLeast(place.last))
            shownRange = windowStart..windowEnd
            val rows = removedRows.filter { it.gapItem || it.candidate }.map { it.pointStartMs.toLong()..it.pointEndMs.toLong() }
            bar.setState(
                windowStart, windowEnd, null, null, 0L, total,
                points.map { it.startMs.toLong()..it.endMs.toLong() },
                (rows + listOf(place)).distinct(),
                place,
            )
        } else if (point == null) {
            shownRange = null
            bar.setState(0, 1, null, null, 0, 1, emptyList())
        } else {
            val index = points.indexOf(point)
            // The user (2026-12-17): an edge can go over the points around it (the detection can split one point into two)
            val minStart = 0L
            val maxEnd = total.coerceAtLeast(point.endMs.toLong())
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
                removedRows.filter { it.gapItem || it.candidate }.map { it.pointStartMs.toLong()..it.pointEndMs.toLong() },
                selectedRuleRow()?.let { it.pointStartMs.toLong()..it.pointEndMs.toLong() },
                overlaps[index].orEmpty().map { other ->
                    ReviewBoundsBar.Covered(points[other].id, other + 1, points[other].startMs.toLong()..points[other].endMs.toLong())
                },
            )
        }
        // The user (2026-12-30): the progress counts only the points outside the games that fit
        val look = pointsToLookAt()
        val open = look.count { it.auto?.reviewed == false }
        sub.text = if (open > 0) {
            tr("detect.review.toReview", "open" to open, "count" to look.size)
        } else {
            tr("detect.review.allReviewed", "count" to points.size)
        }
        sub.foreground = if (open > 0) Palette.FG_3 else Palette.LIME
        dockCount.text = sub.text
        dockCount.foreground = sub.foreground
        doneBar.part = if (look.isEmpty()) 0.0 else (look.size - open).toDouble() / look.size
        // S2 (option B): the rows to check in one quiet line. Gap items: the open items do not block the reviewed mark.
        // Idea 6: the same for the possible points of the warning gaps.
        val candidates = removedRows.count { it.candidate }
        val removed = removedRows.count { !it.candidate && !it.gapItem }
        val longGaps = gapItemRows.size + gapRows.size
        removedChip.text = tr("detect.review.removed.count", "count" to removed)
        removedChip.isVisible = removed > 0
        gapChip.text = tr("detect.review.gapItem.count", "count" to longGaps)
        gapChip.isVisible = longGaps > 0
        candidateChip.text = tr("detect.review.candidate.count", "count" to candidates)
        candidateChip.isVisible = candidates > 0
        notSureChip.text = tr(if (notSureOnly) "detect.review.notSure.shown" else "detect.review.notSure.count", "count" to notSureCount)
        notSureChip.toolTipText = tr(if (notSureOnly) "detect.review.notSure.showAllTip" else "detect.review.notSure.filterTip")
        notSureChip.foreground = if (notSureOnly) Palette.LIME else Palette.FG_2
        notSureChip.isVisible = notSureCount > 0
        chips.isVisible = removed + longGaps + candidates + notSureCount > 0
        // Any selected rule row, also a fault serve that a rule removed, names itself on the video
        val gapItem = selectedGap?.let { key -> removedRows.firstOrNull { removedKey(it) == key } }
        acceptButton.isEnabled = point != null
        val reviewed = point != null && point.auto?.reviewed != false
        acceptButton.text = tr(if (reviewed) "detect.review.next" else "detect.review.accept")
        acceptButton.toolTipText = tr(if (reviewed) "detect.review.nextTip" else "detect.review.acceptTip")
        deleteButton.isEnabled = point != null
        // S2 (option B, as the design): a row to check has its own actions in the list; the point actions hide
        val onRow = selectedRowToCheck()
        startHereButton.isEnabled = point != null && place == null
        endHereButton.isEnabled = point != null && place == null
        val gapCount = (if (labelDir != null) labelRows.count { it.state == LabelItem.STATE_OPEN } else gapRows.size) + removedRows.size
        // The user (2026-12-27): with all points reviewed, the user can finish and leave the possible points. Label mode
        // needs an answer for each row.
        finishReady = labelDir == null && open == 0 && gapCount > 0 && (onRow || point == null || point.id != addedToAccept)
        finishButton.isVisible = finishReady
        finishNote.isVisible = finishReady
        dockNote.isVisible = finishReady
        if (finishReady) dockCount.text = (listOf(sub.text) + listOf(removedChip, gapChip, candidateChip).filter { it.isVisible }.map { it.text }).joinToString(" · ")
        showDockRow(onRow)
        acceptButton.isVisible = !onRow && !finishReady
        previousButton.isVisible = !onRow
        deleteButton.isVisible = !onRow
        addButton.isVisible = !onRow
        editPair.isVisible = !onRow
        // The user (2026-12-27): on a row to check the markup shows no point (point is the point before the row), and a
        // pick on a row that can become a point makes it one ([pickOnRow])
        val markupId = if (onRow) null else point?.id
        if (markup != null && markup.pointId != markupId) markup.pointId = markupId
        refreshAdvancedLine(points.firstOrNull { it.id == markupId }.takeIf { gapItem == null })
        setCourtPoint(points.firstOrNull { it.id == markupId }.takeIf { gapItem == null })
        markup?.pickable = onRow && pickRow() != null
        val side = point?.let { p -> (0 until model.size).firstNotNullOfOrNull { (model[it] as? PointItem)?.row?.takeIf { row -> row.point.id == p.id } }?.side }
        // S2 (option B): the tag on the video: the point and its place in the list, or the kind of the row to check
        val ruleTag = when {
            gapItem?.candidate == true -> tr("detect.review.tag.candidate")
            gapItem?.gapItem == true -> tr("detect.review.tag.gap")
            gapItem != null -> tr("detect.review.tag.removed")
            else -> null
        }
        showChips(
            listOfNotNull(
                when {
                    ruleTag != null -> VideoChip("$ruleTag · ${seconds(gapItem!!.pointEndMs - gapItem.pointStartMs)}", VideoChip.Kind.CHECK)
                    point != null -> VideoChip(tr("detect.review.pointOf", "number" to points.indexOf(point) + 1, "count" to points.size), VideoChip.Kind.POINT)
                    else -> null
                },
                side?.takeIf { gapItem == null }?.let { VideoChip(it.chipLabel, VideoChip.Kind.SIDE) },
                // Step 5, part 2 (A82): the point comes after a serve fault that the detection saw
                point?.takeIf { gapItem == null && ReviewEventText.secondServe(advancedRally(it.id)) }
                    ?.let { VideoChip(tr("points.serve.second"), VideoChip.Kind.SIDE) },
            ),
        )
        val warning = point?.let { gameWarnings[it.id] }
        gameWarning.text = warning?.let { Html.wrappedTooltip(it, SIDE_MIN_WIDTH - 60) }
        gameWarningCard.isVisible = warning != null
        currentBox?.isVisible = warning != null
        val overlapped = point?.let { overlaps[points.indexOf(it)] }.orEmpty().takeIf { gapItem == null }.orEmpty()
        overlapNote.text = overlapped.takeIf { it.isNotEmpty() }?.let { others ->
            tr("detect.review.overlap.note", "numbers" to others.joinToString(", ") { (it + 1).toString() })
        }
        overlapNote.isVisible = overlapped.isNotEmpty()
        // The user (2026-12-18): each warning of the card can be dismissed
        endsAnswers.isVisible = point != null && gapItem == null && point.id in gameWarnings
        val dismissTip = trUndo(if (point != null && endsWarning?.first == point.id) "review.ends.dismissTip" else "review.check.dismissTip")
        (endsAnswers.getComponent(0) as JComponent).toolTipText = dismissTip
        // For a collapsed list: the label over the video, and Dismiss under it with the full warning in its tooltip
        selectedWarning = warning
        syncVideoWarning()
        dockDismiss.isVisible = endsAnswers.isVisible
        dockDismiss.toolTipText = warning?.let { Html.wrappedTooltip("$it\n\n$dismissTip", SIDE_MIN_WIDTH) } ?: dismissTip
        dock.revalidate()
        addButton.isEnabled = point != null
        previousButton.isEnabled = point != null || gapItem != null
        refreshPlayButton()
        // A hand-added point that covers the last possible point: the review waits until the user accepts the point
        val pending = if (labelDir == null && point != null && !onRow && point.id == addedToAccept) 1 else 0
        finishWhenDone(open, gapCount, pending)
        // A197 window check: a warning and its answers make the point panel taller, and the list shorter. The list
        // brings the selected row into view again after that layout, else the selected row can be under the panel.
        // The user (2026-12-30): only after a change of the selection; other actions keep the scroll place.
        val selection = selectedGap ?: selectedId
        if (selection != ensuredFor) {
            ensuredFor = selection
            SwingUtilities.invokeLater { list.selectedIndex.takeIf { it >= 0 }?.let(list::ensureIndexIsVisible) }
        }
        hintOpen = open
        hintRows = gapCount
        hintsLater()
    }

    /**
     * Step 5, part 2: the line of an Advanced point ([advancedLine]): the near end with "Swap players", and the detected
     * winner. It hides for a point with no advanced data, and for a row to check.
     */
    private fun refreshAdvancedLine(point: PointV1?) {
        val detection = point?.let { detections[it.id] }
        val rally = point?.let { advancedRally(it.id) }
        val shown = point != null && detection != null && rally != null
        if (advancedLine.isVisible != shown) {
            advancedLine.isVisible = shown
            advancedLine.revalidate()
        }
        refreshExpert(point.takeIf { shown }, rally, if (shown) AdvancedReview.nearPlayer(point!!, detection!!) else null)
        if (!shown) return
        readBall()
        val near = AdvancedReview.nearPlayer(point!!, detection!!)
        nearLabel.text = near?.let { tr("detect.review.near", "name" to host.players.name(it)) } ?: tr("detect.review.nearUnknown")
        nearLabel.icon = near?.let { AdvancedReview.PlayerDot(host.players.color(it)) }
        swapButton.isEnabled = points.any { it.auto != null && advancedRally(it.id) != null }
        val winner = AdvancedReview.detectedWinner(point, detection)
        val sure = sureFor(point.id, rally!!)
        detectedLabel.text = when {
            winner == null -> tr("detect.review.detected.none")
            sure == null -> tr("detect.review.detected.name", "name" to host.players.name(winner))
            else -> tr(
                "detect.review.detected", "name" to host.players.name(winner),
                "sure" to tr(if (sure.notSure) "detect.review.detected.notSure" else "detect.review.detected.likely"),
            )
        }
        // Step B (the manager, 2026-12-30): a new winner after new bounds is never set in silence
        val from = judging.changedFrom(point.id)
        if (from != null && winner != null) {
            detectedLabel.text = tr("detect.review.winnerChanged", "from" to outcomeName(from), "to" to host.players.name(winner))
        }
        fitsIfText(point.id)?.let { detectedLabel.text += " · $it" }
        when (point.id) {
            in judging.pending -> detectedLabel.text += " · " + tr("detect.review.judging")
            in judging.failed -> detectedLabel.text += " · " + tr("detect.review.oldBounds")
        }
        detectedLabel.icon = sure?.takeIf { winner != null }?.let(AdvancedReview::SureIcon)
        detectedLabel.foreground = if (sure?.notSure == true && winner != null) Palette.YELLOW else Palette.FG_2
        detectedLabel.toolTipText = sure?.let {
            tr("detect.review.detected.tip", "bars" to it.bars, "max" to AdvancedReview.MAX_BARS)
        }
    }

    /** The name of the winner [outcome]: a player, or "no winner". */
    private fun outcomeName(outcome: Outcome): String = when (outcome) {
        Outcome.P1 -> host.players.name(1)
        Outcome.P2 -> host.players.name(2)
        else -> tr("detect.review.winnerChanged.none")
    }

    /** Step 5, part 2: the menu of "Swap players". */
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
     * Step 5, part 2 (decision 27 of the lab review): gives the automatic points of an Advanced result in [scope] the
     * other player at the near end and the other winner. A point with an ending keeps its winner (the user set it). It
     * is not a review of the points: their dots stay.
     */
    internal fun swapPlayers(scope: SwapScope) {
        val ids = AdvancedReview.swapIds(scope, points.filter { advancedRally(it.id) != null }, selectedPoint())
        if (ids.isEmpty()) return
        val fallback = ids.mapNotNull { id ->
            detections[id]?.let { d -> org.litvin.autodetect.DetectImport.nearPlayer(d.rally, d.swapped)?.let { id to it } }
        }.toMap()
        host.swapPlayers(ids, fallback)
        reload()
        say(tr("detect.review.swapped", "count" to ids.size))
    }

    /** Step 5, part 2: the texts of the line of an Advanced point, or null when it hides. For the tests. */
    internal val advancedLineForTest: List<String>?
        get() = if (!advancedLine.isVisible) null else listOf(nearLabel.text, detectedLabel.text.orEmpty())

    private fun refreshPlayButton() {
        playbackBar.setPlaying(player.status() == PlayerStatus.PLAYING)
    }

    private fun say(text: String) {
        message.text = text.ifEmpty { " " }
        if (message.isVisible != text.isNotEmpty()) {
            message.isVisible = text.isNotEmpty()
            message.parent?.revalidate()
        }
    }

    /**
     * The user (2026-12-16, option B): when the last open item goes (no open point, no open removed row, no open gap row),
     * the review closes by itself, and the Detect tab shows step 0 ("Reviewed"). A review that opens with no open item
     * stays open ("Go back to review").
     *
     * The user (2026-12-27): when the last open point goes and rows to check are open, a window asks if the review is
     * finished ([askFinish]), one time for each opened review. Not in label mode. [openPoints] and [openRows]: the open
     * points and the open rows to check now. [pending]: 1 while the selected point is added by hand and not accepted.
     */
    private fun finishWhenDone(openPoints: Int, openRows: Int, pending: Int) {
        val before = lastOpenItems
        val pointsBefore = lastOpenPoints
        val now = openPoints + openRows + pending
        lastOpenItems = now
        lastOpenPoints = openPoints
        lastOpenRows = openRows
        if (closed) return
        if (before != null && before > 0 && now == 0) {
            EventQueue.invokeLater { if (!closed && lastOpenItems == 0) finish() }
        } else if (labelDir == null && !finishAsked && pointsBefore != null && pointsBefore > 0 && openPoints == 0 && points.isNotEmpty()) {
            EventQueue.invokeLater { if (!closed && !finishAsked && lastOpenPoints == 0 && lastOpenRows > 0) askFinish() }
        }
    }

    /** Asks if the review is finished: "Finish review" closes it, "Check possible points" goes to the first open row. */
    private fun askFinish() {
        finishAsked = true
        player.pause()
        val choice = finishAsk.ask(this, finishFacts())
        if (closed) return
        when (choice) {
            ReviewFinishChoice.FINISH -> finishReview()
            ReviewFinishChoice.CHECK -> openRowPlays().firstOrNull()?.second?.invoke()
        }
    }

    /**
     * The facts of the window. The score shows only when the serve check of the score went over all points: with many
     * points with no winner, the result is not right, and "no warnings" would say too much.
     */
    private fun finishFacts(): ReviewFinishFacts {
        val decided = points.map { host.winnerSet(it.id) != null }
        val known = decided.any { it } && ReviewGameMarks.checkedCount(decided) == points.size
        val marks = host.gameMarks()
        val lastWon = points.lastOrNull { host.winnerSet(it.id).let { w -> w != null && w != Outcome.NONE } }?.id
        val score = if (known) ReviewFinish.text(marks.values.toList(), marks.keys.lastOrNull() == lastWon, host.players::name) else null
        return ReviewFinishFacts(points.size, lastOpenRows, gameWarnings.size, score)
    }

    /**
     * "Finish review" with open possible points: the review closes as done ([finish]). The open possible points stay in
     * the project, and the next review of the project shows them.
     */
    private fun finishReview() {
        finishedByUser = true
        finish()
    }

    /** The buttons of the selected row to check in [dock], with the texts of the row. */
    private fun showDockRow(onRow: Boolean) {
        val show = onRow && sideCollapsed
        dockRowAdd.isVisible = show
        dockRowClose.isVisible = show
        if (!show) return
        val row = removedRows.firstOrNull { removedKey(it) == selectedGap }
        val text: (ReviewGapAction) -> String = row?.let { cardOf(RemovedItem(it))::text } ?: { action -> action.text }
        listOf(dockRowAdd to ReviewGapAction.ADD, dockRowClose to ReviewGapAction.CLOSE).forEach { (button, action) ->
            button.text = text(action)
            button.toolTipText = Html.wrappedTooltip(row?.let { removedTip(it, action) } ?: action.tip, SideActions.TIP_WIDTH)
        }
    }

    /** Closes the review as done: the Detect tab shows step 0 ("Reviewed"). */
    private fun finish() {
        // The user (2026-12-30): the end of the review accepts the open points of the games that fit, with their game
        gameLayout?.let { layout -> host.setGameAccepted(ReviewGameGroups.toAccept(layout, host.points()) - winnerChanged, true) }
        closedDone = true
        close()
    }

    /** The end of the review, as after the last open point. For the tests. */
    internal fun finishForTest() = finish()

    /** Selects the point [id] with no playback. For the snapshot programs and the tests. */
    internal fun selectPoint(id: String) = select(id, play = false)

    /** S2 (option B): Shift+R selects the point before the selected row, and plays it. */
    internal fun previousPoint() {
        val from = list.selectedIndex.takeIf { it >= 0 } ?: return
        (from - 1 downTo 0).firstNotNullOfOrNull { (model[it] as? PointItem)?.row?.point }?.let { select(it.id, play = true) }
    }

    private fun seconds(ms: Int) = tr("detect.review.seconds", "seconds" to String.format(Locale.ROOT, "%.1f", ms / 1000.0))

    private fun wholeSeconds(ms: Int) = tr("detect.review.seconds", "seconds" to String.format(Locale.ROOT, "%.0f", ms / 1000.0))

    private fun showTime(ms: Long) {
        bar.setPlayhead(ms)
        playbackBar.setTime(ms, player.totalDurationMs())
        drawBoard(ms)
    }

    /** The scoreboard that the video shows now, or null. */
    private var shownBoard: Pair<ScoreboardScene, ScoreboardSettingsV1>? = null

    /** True when the video shows the watermark now (B-101). */
    private var shownWatermark = false

    /** Shows [next] over the video, when the chips change. */
    private fun showChips(next: List<VideoChip>) {
        if (next == videoChips) return
        videoChips = next
        showOverlay()
    }

    /** For tests: the texts of the chips over the video, from left to right. */
    internal val chipTextsForTest: List<String> get() = videoChips.map { it.text }

    /** For the snapshot programs: the chips over the video. */
    internal val chipsForTest: List<VideoChip> get() = videoChips

    /**
     * The video overlay: the scoreboard ([shownBoard]), the watermark ([shownWatermark]) and the chips ([videoChips]). No
     * overlay when all are empty.
     */
    /** The box around the placed [chips], or null for no chip. */
    private fun boxOf(chips: List<ReviewChipsAss.Placed>): Rectangle2D? =
        chips.map { Rectangle2D.Double(it.x, it.y, it.width, it.height) as Rectangle2D }.reduceOrNull { a, b -> a.createUnion(b) }

    private fun showOverlay() {
        if (closed) return
        val board = shownBoard
        val shown = videoChips
        val warning = videoWarning
        val watermark = host.watermark.takeIf { shownWatermark }
        val courtOn = courtShown
        val marks = ball?.takeIf { ballShown }
        if (board == null && shown.isEmpty() && warning == null && watermark == null && !courtOn && marks == null) {
            videoWarningBox = null
            player.setPreviewOverlay(null)
            return
        }
        player.setPreviewOverlay(VideoOverlay { area ->
            val events = ArrayList<String>()
            // The ball and its bounces come first: the court image, the chips, the board and the watermark are over them
            marks?.let { events += it.events(player.currentTimeMs(), area) }
            // The chips keep away from the box of the board (the user, 2026-12-18). The overlay draws again when the
            // board, its style or its corner changes ([drawBoard]), or when the video area changes.
            var boardBox: Rectangle2D? = null
            board?.let { (scene, style) ->
                runCatching {
                    val at = ScoreboardAss.place(scene, style, area.x, area.y, area.width, area.height)
                    boardBox = Rectangle2D.Double(at.x, at.y, scene.width * at.scale, scene.height * at.scale)
                    ScoreboardAss.events(scene, at)
                }.getOrNull()?.let(events::addAll)
            }
            // The scale is read at each draw: the OSD size of mpv can come after the overlay is set.
            val scale = player.overlayScale()
            val watermarkBox = watermark?.box(area)
            val chips = ReviewChipsAss.place(shown, area, scale, boardBox, watermarkBox)
            // The warning label of a collapsed list keeps away from the board and the chips (the author, 2026-12-18)
            val label = warning?.let { ReviewChipsAss.placeWarning(it, area, scale, boardBox, chips, watermarkBox) }
            videoWarningBox = label?.let { Rectangle2D.Double(it.x, it.y, it.width, it.height) }
            // The user reads the chips and clicks the label. In a video with no free place, the watermark does not show.
            val covered = (chips + listOfNotNull(label)).any { watermarkBox?.intersects(it.x, it.y, it.width, it.height) == true }
            if (!covered) watermark?.let { events += it.events(area) }
            events += ReviewChipsAss.eventsOf(chips)
            label?.let { events += ReviewChipsAss.eventsOf(listOf(it)) }
            // Step 5, part 3: the court image at the top right, under a board at the top right
            if (courtOn) {
                court.board = board
                court.chipsBox = boxOf(chips)                                    // the court goes under the chips
                court.setTime(player.currentTimeMs())
                events += court.events(area)
            }
            events
        })
    }

    /**
     * A197 item 12 (the user, 2026-12-13): the scoreboard of the Points tab on the video, with its style. It follows the
     * winners: a winner set here changes the score at once; a point with no winner does not change it. No lab overlay
     * (no markup, servers or court image). The overlay changes only when the board changes.
     */
    private fun drawBoard(nowMs: Long, force: Boolean = false) {
        if (closed) return
        val board = host.scoreboardAt(nowMs)
        val watermark = host.watermark?.isShown == true
        val courtState = courtStateAt(nowMs)
        val ballState = if (ballShown) ball?.marksKey(nowMs / 1000.0) else null
        if (!force && board == shownBoard && watermark == shownWatermark && courtState == shownCourt && ballState == shownBall) return
        shownBoard = board
        shownWatermark = watermark
        shownCourt = courtState
        shownBall = ballState
        showOverlay()
    }

    /** The key of the row that the list showed last ([showSelected]), or null. */
    private var shownKey: String? = null

    /** True while the list handles a click on one of its rows. */
    private var byClick = false

    /**
     * The key of the row to bring to the top after the layout of the change ([scrollToTop]), also when the list gets its
     * size (the start of the review), or null.
     */
    private var topPending: String? = null

    /** The key of a row of the list: a point, a gap row, a label row or a removed row. Null for a game row. */
    private fun rowKey(item: Item): String? = when (item) {
        is PointItem -> "point:${item.row.point.id}"
        is GapItem -> item.gap.key
        is LabelRowItem -> item.row.key
        is RemovedItem -> removedKey(item.row)
        is GameItem -> null
        is GameHeadItem -> "game:${item.group.key}"
        is GameNoteItem -> null
    }

    /**
     * The user (2026-12-27): after a switch to another row (R, Next, Shift+R, Delete, undo, the start of the review) the
     * list scrolls so that the selected row is the first row in view; near the end the list stops at its end. After a
     * click on a row, the row only comes fully into view, so it does not move away from under the pointer. The same row
     * again (an edit of the current point) does not move the list.
     */
    private fun showSelected(index: Int) {
        val key = rowKey(model[index])
        shownKey = key
        // The user (2026-12-30): the list scrolls only when the selected point (or row to check) changes. A new list of
        // the same selection, or the closed game of the selected point, keeps the scroll place.
        val selection = selectedGap ?: selectedId
        val changed = selection != scrolledFor
        scrolledFor = selection
        if (!changed) return
        if (byClick) {
            list.ensureIndexIsVisible(index)
            return
        }
        // After the model and the layout of this change: the row heights differ, so the cell bounds give the place
        topPending = key
        EventQueue.invokeLater { scrollToTop() }
    }

    /** Scrolls the list so that the row of [topPending] is the first row in view, when that row is still selected. */
    private fun scrollToTop() {
        val key = topPending ?: return
        val index = list.selectedIndex.takeIf { it >= 0 && rowKey(model[it]) == key }
        if (index == null) {
            topPending = null
            return
        }
        val viewport = listScroll?.viewport ?: return
        listScroll?.validate()
        // The list has no size yet (the start of the review): the resize of the list does it ([buildSide])
        if (viewport.extentSize.height <= 0) return
        topPending = null
        val cell = list.getCellBounds(index, index) ?: return
        // The user (2026-12-30): a selected row that is fully in view already does not move the list
        val view = viewport.viewRect
        if (cell.y >= view.y && cell.y + cell.height <= view.y + view.height) return
        val end = (list.height - viewport.extentSize.height).coerceAtLeast(0)
        viewport.viewPosition = java.awt.Point(viewport.viewPosition.x, cell.y.coerceIn(0, end))
    }

    /**
     * The selection (a gap row, a row to check or a point) of the last scroll of the list ([showSelected]): the list
     * scrolls only when the selection changes.
     */
    private var scrolledFor: String? = null

    /** The selection of the last "bring the selected row into view" after a layout ([refresh]). */
    private var ensuredFor: String? = null

    /** The place of a row of the list on the screen: its key and its distance from the top of the view, in px. */
    private data class ScrollPlace(val key: String, val gameKey: String?, val offset: Int)

    /** The row [anchor] (when it is in the list), else the first row in view with a key, and its place on the screen. */
    private fun scrollPlace(anchor: String?): ScrollPlace? {
        val viewport = listScroll?.viewport ?: return null
        if (model.size == 0 || viewport.extentSize.height <= 0) return null
        val top = viewport.viewPosition.y
        val index = anchor?.let { key -> (0 until model.size).firstOrNull { rowKey(model[it]) == key } }
            ?: (list.locationToIndex(java.awt.Point(0, top)).takeIf { it >= 0 } ?: return null).let { first ->
                (first until model.size).firstOrNull { rowKey(model[it]) != null }
            } ?: return null
        val key = rowKey(model[index]) ?: return null
        val cell = list.getCellBounds(index, index) ?: return null
        val gameKey = (model[index] as? PointItem)?.row?.point?.id?.let { gameLayout?.groupOf(it)?.key }?.let { "game:$it" }
        return ScrollPlace(key, gameKey, cell.y - top)
    }

    /**
     * Puts the row of [place] again at its place on the screen. A row that is not in the list any more (its game
     * closed) gives the place to the header of its game.
     */
    private fun restoreScrollPlace(place: ScrollPlace) {
        val viewport = listScroll?.viewport ?: return
        val index = (0 until model.size).firstOrNull { rowKey(model[it]) == place.key }
            ?: place.gameKey?.let { key -> (0 until model.size).firstOrNull { rowKey(model[it]) == key } }
            ?: return
        listScroll?.validate()
        val cell = list.getCellBounds(index, index) ?: return
        val end = (list.preferredSize.height - viewport.extentSize.height).coerceAtLeast(0)
        viewport.viewPosition = java.awt.Point(viewport.viewPosition.x, (cell.y - place.offset).coerceIn(0, end))
    }

    /** For tests: the distance in px of the row of point [id] (or of the header of game N with "game#N") from the top of the list view, or null. */
    internal fun rowScreenYForTest(id: String): Int? {
        val index = (0 until model.size).firstOrNull { i ->
            when (val item = model[i]) {
                is GameHeadItem -> id == "game#${item.group.number}"
                is PointItem -> id == item.row.point.id
                else -> false
            }
        } ?: return null
        listScroll?.validate()
        return list.getCellBounds(index, index)?.y?.minus(listScroll?.viewport?.viewPosition?.y ?: 0)
    }

    /** For tests: scrolls the list view to [y] px. */
    internal fun scrollListToForTest(y: Int) {
        listScroll?.validate()
        listScroll?.viewport?.viewPosition = java.awt.Point(0, y)
    }

    /** For tests: the index of the first row in view of the list. */
    internal val firstVisibleRowForTest: Int get() = list.firstVisibleIndex

    /** For the snapshot programs: scrolls the list to its first row. */
    internal fun scrollListToStartForTest() {
        topPending = null
        listScroll?.viewport?.viewPosition = java.awt.Point(0, 0)
    }

    /** For tests: the scroll that waits for the layout ([scrollToTop]), now. */
    internal fun scrollForTest() = scrollToTop()

    /** Selects the row of the selected gap row, or else of the selected point, and brings it into view. */
    private fun syncListSelection() {
        val before = listSync
        listSync = true
        try {
            val index = (0 until model.size).firstOrNull { index ->
                when (val item = model[index]) {
                    is GapItem -> selectedGap != null && item.gap.key == selectedGap
                    is LabelRowItem -> selectedGap != null && item.row.key == selectedGap
                    is RemovedItem -> selectedGap != null && removedKey(item.row) == selectedGap
                    is PointItem -> selectedGap == null && item.row.point.id == selectedId
                    is GameItem, is GameHeadItem, is GameNoteItem -> false
                }
            } ?: closedGameIndex()
            if (index == null && openGameOfSelectedRow()) {
                reload()
                return
            }
            if (index == null) {
                list.clearSelection()
            } else {
                list.selectedIndex = index
                showSelected(index)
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
        stats?.let { if (id !in it.looked) stats = it.copy(looked = it.looked + id) }
        selectedGap = null
        gapView = null
        say("")
        // The user (2026-12-30): going to a point of a closed game opens the game
        if (openGameOf(id)) reload()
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

    /** Space: pauses, or plays (A91), as in the lab review. */
    private fun togglePlay() {
        if (player.status() == PlayerStatus.PLAYING) {
            stopAtMs = null
            player.pause()
        } else {
            val point = selectedPoint()
            val place = selectedPlace()
            val range = shownRange
            val now = player.currentTimeMs()
            if (place != null) {
                // A row to check: from its start again when its end is reached, as for a point
                val again = range == null || now < range.first || now >= range.last - END_NEAR_MS || abs(now - place.last) <= END_NEAR_MS
                val start = if (again) place.first else now
                if (again) {
                    player.seek(start)
                    showTime(start)
                }
                stopAtMs = stopFor(start)
            } else if (point != null && range != null && (now >= range.last - END_NEAR_MS || now < range.first)) {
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

    /** Where the playback of [point] starts: its start (A197 item 14: no Fast review in the release review). */
    private fun playStart(point: PointV1): Long = point.startMs.toLong()

    /** The time where the playback from [nowMs] pauses (A91): the end of the selected clip, else the end of the range. */
    private fun stopFor(nowMs: Long): Long? {
        selectedPlace()?.let { place -> return if (nowMs < place.last - END_NEAR_MS) place.last else shownRange?.last }
        val point = selectedPoint() ?: return null
        val end = shownRange?.last
        return if (nowMs < point.endMs - END_NEAR_MS) point.endMs.toLong() else end
    }

    private fun inRange(ms: Long): Long = shownRange?.let { ms.coerceIn(it.first, it.last) } ?: ms.coerceAtLeast(0)

    /** Moves the playhead to [ms] in the shown range. During playback, the stop time changes with it (A91). */
    private fun seekInRange(ms: Long) {
        val target = inRange(ms)
        player.seek(target)
        showTime(target)
        stopAtMs = if (player.status() == PlayerStatus.PLAYING) stopFor(target) else null
    }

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
            stopAtMs = null
            player.pause()
            player.seek(range.last)
            showTime(range.last)
            refreshPlayButton()
        }
    }

    private fun setStartHere() {
        if (selectedPlace() != null) return // the bar does not show the point before the row, so it must not change
        val point = selectedPoint() ?: return
        commitBounds(player.currentTimeMs(), point.endMs.toLong())
    }

    private fun setEndHere() {
        if (selectedPlace() != null) return
        val point = selectedPoint() ?: return
        commitBounds(point.startMs.toLong(), player.currentTimeMs())
    }

    /** Step B: a move of the bounds of the selected point, as the bar does it. For the snapshot programs. */
    internal fun moveBoundsForTest(startMs: Long, endMs: Long) = commitBounds(startMs, endMs)

    /** Step B: true while a new judge of a point runs. For the snapshot programs. */
    internal val judgingForTest: Boolean get() = judging.pending.isNotEmpty()

    private fun commitBounds(startMs: Long, endMs: Long) {
        val point = selectedPoint() ?: return
        if (startMs == point.startMs.toLong() && endMs == point.endMs.toLong()) return
        stopAtMs = null
        if (host.setBounds(point.id, startMs, endMs)) {
            say("")
            // The user (2026-12-27): a new start or end does not review the point; only an accept does
            analytics.record(AnalyticsEvent.DetectReviewAction(AnalyticsEvent.DetectReviewAct.MOVED))
            // Step B: the point of an Advanced result gets the outcome of its new bounds; Ctrl+Z brings back the old one
            judging.moved(point, startMs, endMs)?.let { pushUndo(UndoStep.Moved(it)) }
        } else {
            say(tr("detect.review.badBounds"))
        }
        reload()
    }

    /**
     * R, Enter and the accept button (the user, 2026-12-27): accepts the selected point when it is not reviewed, and then
     * plays the next point of the list, also a reviewed one ([nextAfterAccept]). Only an accept marks a point as reviewed.
     */
    private fun acceptAndNext() {
        // The rows to check (S2, option B: all kinds): R and Enter add a point there.
        if (runSelectedRow(ReviewGapAction.ADD)) return
        val current = selectedPoint() ?: return
        // The user did what the first hint teaches
        hints.dismiss(HintId.REVIEW_ACCEPT)
        // The manager (2026-12-30): in an Advanced list with games, R on a point that shows a warning is the answer "it is
        // right" to it (as Dismiss): the warning closes and stays closed until its facts change
        if (gameLayout != null && current.id in gameWarnings) dismissWarningOf(current.id)
        if (current.auto?.checked == false) host.markChecked(listOf(current.id))
        analytics.record(AnalyticsEvent.DetectReviewAction(AnalyticsEvent.DetectReviewAct.ACCEPT))
        if (addedToAccept == current.id) addedToAccept = null
        reload()
        // Step 5, part 1: with the filter on, the next point that the filter shows; the accepted point leaves the list
        val next = if (notSureOnly) {
            notSurePoints().let { shown -> shown.firstOrNull { it.startMs >= current.startMs } ?: shown.firstOrNull() }
        } else {
            // The user (2026-12-30): R jumps over the games that fit
            nextAfterAccept(pointsToLookAt(current.id), current.id)
        }
        if (next != null) select(next.id, play = true) else say(tr("detect.review.allDone"))
    }

    /**
     * Delete: an automatic point goes with no question, and the project records it as declined. Ctrl+Z puts it back.
     * A point that the user added needs a confirmation.
     */
    private fun deleteSelected(reason: String? = labelDir?.let { DeclinedPoint.REASON_OTHER }) {
        // The rows to check (S2, option B: all kinds): Delete closes the row ("Nothing missing", "Not a point"); no point goes.
        if (runSelectedRow(ReviewGapAction.CLOSE)) return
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
        when {
            point.auto == null -> host.deletePoint(point.id)
            reason == null -> host.declinePoint(point.id)
            else -> host.declinePoint(point.id, reason)
        }
        pushUndo(UndoStep.Deleted(point, winner))
        selectedId = next?.id
        reload()
        next?.let { select(it.id, play = false) }
        val fault = reason == DeclinedPoint.REASON_FAULT && point.auto != null
        say(if (fault) trUndo("detect.label.faultDeleted", "number" to index + 1) else trUndo("detect.review.deleted", "number" to index + 1))
    }

    /**
     * The user (2026-12-17): the Delete button over a point that the selected point covers. The point goes with no
     * question, as Delete does for an automatic point; Ctrl+Z puts it back. The selected point stays selected.
     */
    private fun deleteCovered(id: String, reason: String? = labelDir?.let { DeclinedPoint.REASON_OTHER }) {
        val point = points.firstOrNull { it.id == id } ?: return
        player.pause()
        val index = points.indexOf(point)
        val winner = host.winnerOf(point.id)
        when {
            point.auto == null -> host.deletePoint(point.id)
            reason == null -> host.declinePoint(point.id)
            else -> host.declinePoint(point.id, reason)
        }
        pushUndo(UndoStep.Deleted(point, winner))
        reload()
        say(trUndo("detect.review.deleted", "number" to index + 1))
    }

    /** For tests: the numbers of the points that each point row overlaps, by point id (only rows with an overlap). */
    internal fun overlapsForTest(): Map<String, List<Int>> =
        overlaps.entries.associate { (index, others) -> points[index].id to others.map { it + 1 } }

    /**
     * The state of this review that the project files do not keep: the undo steps (Ctrl+Z) and the gap rows that the
     * user closed. The Detect tab gives it to the next review of the same project, when the user comes back to the tab.
     */
    internal class Session(internal val undo: List<UndoStep>, internal val gapClosed: Set<String>)

    /** The state of this review for the next review of the same project ([Session]). */
    internal fun session(): Session = Session(undoSteps.toList(), gapClosed.toSet())

    /**
     * Continues the [Session] of an earlier review of the same project. A step whose point is gone (for example deleted on
     * the Points tab) says so at Ctrl+Z, as before.
     */
    internal fun continueSession(session: Session) {
        undoSteps.clear()
        undoSteps.addAll(session.undo)
        gapClosed.clear()
        gapClosed.addAll(session.gapClosed)
        reload()
    }

    /** Ctrl+Z: undoes the last delete (puts the point back) or the last add (removes the new point). */
    internal fun undoLast() {
        val step = undoSteps.removeLastOrNull()
        if (step == null) say(tr("detect.review.nothingToUndo")) else undo(step)
    }

    private fun undo(step: UndoStep) {
        if (freshStep === step) freshStep = null
        when (step) {
            is UndoStep.GameAccepted -> {
                host.setGameAccepted(step.ids, false)
                reload()
                say(tr("review.games.acceptUndone"))
            }
            is UndoStep.Unaccepted -> {
                undo(step.step)
                host.setGameAccepted(step.ids, true)
                reload()
            }
            is UndoStep.Deleted -> undoDelete(step)
            is UndoStep.Added -> undoAdd(step)
            is UndoStep.BroughtBack -> undoBringBack(step)
            is UndoStep.Kept -> undoKeep(step)
            is UndoStep.GapAdded -> undoGapAdd(step)
            is UndoStep.CandidateDone -> undoCandidate(step)
            is UndoStep.EndsDismissed -> undoDismiss(step)
            is UndoStep.Moved -> {
                judging.undo(step.moved)
                reload()
                say(tr("detect.review.boundsUndone"))
            }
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
        step.labelKey?.let { key ->
            labelFile.items.firstOrNull { it.key == key }?.let { item ->
                val left = item.pointIds - step.pointId
                labelFile = LabelRecord.setState(labelFile, key, if (left.isEmpty()) LabelItem.STATE_OPEN else LabelItem.STATE_ADDED, left)
            }
        }
        reload()
        step.afterId.let { if (points.any { p -> p.id == it }) select(it, play = false) }
        say(tr("detect.review.addRemoved"))
    }

    /** N, "Add point after this one" (A93): adds a point after the selected point ([ReviewAdd.rangeAfter]). */
    internal fun addAfterSelected() {
        if (selectedRowToCheck()) return                                 // S2 (option B): a row to check has its own Add
        selectedPoint()?.let { addAfter(it.id) }
    }

    /** S2 (option B): true when the selected row is a row to check (a gap row, a removed point, a label row). */
    private fun selectedRowToCheck(): Boolean {
        val key = selectedGap ?: return false
        return removedRows.any { removedKey(it) == key } || gapRows.any { it.key == key } || labelRows.any { it.key == key }
    }

    /**
     * S2 (option B): runs [action] of the selected row to check. R and Enter run "Add a point here", Delete runs
     * "Nothing missing" (or "Not a point", "The removal is right"). Ctrl+Z undoes both. False when no such row is selected.
     */
    private fun runSelectedRow(action: ReviewGapAction): Boolean {
        val key = selectedGap ?: return false
        removedRows.firstOrNull { removedKey(it) == key }?.let { runRemovedAction(it, action); return true }
        gapRows.firstOrNull { it.key == key }?.let { runGapAction(it, action); return true }
        labelRows.firstOrNull { it.key == key }?.let { runLabelAction(it, action); return true }
        return false
    }

    /** Adds a point after the point [beforeId]. "Add point after" and "Add a point here" of a gap row use this path. */
    internal fun addAfter(beforeId: String): String? {
        val point = points.firstOrNull { it.id == beforeId } ?: return null
        val next = points.getOrNull(points.indexOf(point) + 1)
        val range = ReviewAdd.rangeAfter(point.endMs.toLong(), next?.startMs?.toLong(), player.totalDurationMs())
        val id = range?.let { host.addPoint(it.first, it.last) }
        if (id == null) {
            say(tr("detect.review.noRoom"))
            return null
        }
        pushUndo(UndoStep.Added(id, point.id))
        addedToAccept = id
        reload()
        select(id, play = true)
        say(trUndo("detect.review.added"))
        return id
    }

    /** A step that Ctrl+Z undoes. */
    /** Adds an undo step of a user action, and tells the analytics the action (detection steps). */
    private fun pushUndo(step: UndoStep) {
        undoSteps.addLast(step)
        DetectStepAnalytics.reviewAction(step)?.let { analytics.record(AnalyticsEvent.DetectReviewAction(it)) }
        freshStep = step
        EventQueue.invokeLater { if (freshStep === step) freshStep = null }
    }

    /**
     * The clips [ids] lost the mark "accepted with its game" after the action of [freshStep]: Ctrl+Z of that action puts
     * the marks back too (the manager, 2026-12-30). A change with no undo step (a winner) keeps no record.
     */
    private fun joinUnaccepted(ids: Set<String>) {
        val step = freshStep?.takeIf { undoSteps.lastOrNull() === it } ?: return
        undoSteps.removeLast()
        val joined = UndoStep.Unaccepted(step, ids)
        undoSteps.addLast(joined)
        freshStep = joined
        EventQueue.invokeLater { if (freshStep === joined) freshStep = null }
    }

    internal sealed interface UndoStep {
        data class Deleted(val point: PointV1, val winner: Outcome) : UndoStep

        /** [afterId]: the point that was selected when the user added [pointId]. [labelKey]: the row of label mode. */
        data class Added(val pointId: String, val afterId: String, val labelKey: String? = null) : UndoStep

        /** The manager (2026-12-30): "Accept all points of this game" marked the clips [ids] ([AutoMarkV1.gameAccepted]). */
        data class GameAccepted(val ids: Set<String>) : UndoStep

        /** [step] made a game not fit any more, and the clips [ids] lost the mark "accepted with its game". */
        data class Unaccepted(val step: UndoStep, val ids: Set<String>) : UndoStep

        /** A197 item 32: the user brought back the removed row [row]. */
        data class BroughtBack(val row: DeclinedPoint) : UndoStep

        /** The user closed the gap item [row] ("Nothing missing"). */
        data class Kept(val row: DeclinedPoint) : UndoStep

        /** The user added the point [pointId] at the gap item [row]. */
        data class GapAdded(val row: DeclinedPoint, val pointId: String) : UndoStep

        /** Idea 6: the user decided a possible point: [recordId] is its record; [pointId] the point it became, or null. */
        data class CandidateDone(val recordId: String, val pointId: String?) : UndoStep

        /** "Dismiss" of an end warning: the answers of the ends before it (the user, 2026-12-17). */
        data class EndsDismissed(val before: org.litvin.autodetect.EndsRecord) : UndoStep

        /** Step B: a move of a bound of a point of an Advanced result, with its old outcome ([BoundsJudging.Moved]). */
        data class Moved(val moved: BoundsJudging.Moved) : UndoStep
    }

    /** G: goes to the next open gap row after the playhead (after the last row, the first row), and plays its gap (A92). */
    internal fun nextLongGap() {
        val sorted = openRowPlays()
        if (sorted.isEmpty()) {
            say(tr("detect.review.noGap"))
            return
        }
        val now = player.currentTimeMs()
        (sorted.firstOrNull { it.first > now + END_NEAR_MS } ?: sorted.first()).second()
    }

    /** The start of each open row to check, and how to play it, in time order: also the removed rows and the gap items of the run. */
    private fun openRowPlays(): List<Pair<Long, () -> Unit>> {
        val rows: List<Pair<Long, () -> Unit>> = if (labelDir != null) {
            labelRows.filter { it.state == LabelItem.STATE_OPEN }.map { row -> row.startMs to { playLabel(row) } }
        } else {
            gapRows.map { row -> (points.getOrNull(row.afterIndex - 1)?.endMs?.toLong() ?: 0L) to { playGap(row) } }
        } + removedRows.map { row -> row.pointStartMs.toLong() to { playRemoved(row) } }
        return rows.sortedBy { it.first }
    }

    /** Selects the gap row [gap] and plays its gap. The side shows the point before the gap. */
    private fun playGap(gap: ReviewGaps.GapRow) {
        playGapBefore(gap.afterIndex)
        selectedGap = gap.key
        syncListSelection()
        val number = gapRows.indexOfFirst { it.key == gap.key } + 1
        say(
            tr(
                "detect.review.gapPlayed",
                "number" to number, "total" to gapRows.size, "point" to gap.afterIndex + 1, "add" to ReviewGapAction.ADD.text,
            ),
        )
    }

    /** Runs the action [action] of the gap row [gap]. */
    internal fun runGapAction(gap: ReviewGaps.GapRow, action: ReviewGapAction) {
        if (action != ReviewGapAction.PLAY) hints.dismiss(HintId.REVIEW_GAP)
        when (action) {
            ReviewGapAction.PLAY -> playGap(gap)
            ReviewGapAction.ADD -> addAfter(gap.beforeId)?.let { id -> stats?.let { stats = it.copy(gapAdded = it.gapAdded + id) } }
            ReviewGapAction.CLOSE -> {
                gapClosed += gap.key
                if (selectedGap == gap.key) selectedGap = null
                reload()
                say(tr("detect.review.gapClosed"))
            }
        }
    }

    /** The keys of the open gap rows, in the order of the list. For tests. */
    internal val gapKeys: List<String> get() = gapRows.map { it.key }

    /** For tests: runs [action] on the open gap row with the key [key] ("beforeId|afterId"). */
    internal fun gapAction(key: String, action: ReviewGapAction) {
        gapRows.firstOrNull { it.key == key }?.let { runGapAction(it, action) }
    }

    // ---- The serve check of the score (A197 item 32) -----------------------------------------------------

    /**
     * The warnings of the serve check, by point id: the sure server end and serve side of the run ([detections], only
     * rows with serveSure) against the score. [sides]: the side of the score of each point of [points], or null when it
     * is not known. See [ReviewGameMarks.serveCheck].
     */
    private fun serveCheck(
        known: List<String>,
        sides: List<ServeSide?>,
        places: Map<String, ReviewGameMarks.Place>,
        servers: Map<String, Int?>,
        checked: List<String>,
        checkSides: List<ServeSide?>,
        decided: Set<String>,
    ): Map<String, String> {
        val seen = seenServes()
        refreshEnds(seen, known, places, servers)
        // Detection steps: each warning once for each point and kind in an open of the review
        endsWarning?.let { (id, _) ->
            if (warningsTold.add("$id|ends")) analytics.record(AnalyticsEvent.DetectReviewWarning(AnalyticsEvent.DetectReviewWarn.ENDS_CHANGED))
        }
        serveWarned = emptySet()
        endWarned = emptySet()
        if (seen.isEmpty()) return endsWarning?.let { (id, text) -> mapOf(id to text) } ?: emptyMap()
        val ids = points.map { it.id }
        val scoreSides = ids.zip(sides).toMap()
        // E496: the side warnings are at the breaks of the checked points only (R1, R2), with their stretch (R3)
        val breaks = ReviewGameMarks.sideBreaks(checked, seen, ids.zip(checkSides).toMap(), places, decided)
        val endProblems = ReviewGameMarks.serveCheck(known, seen, scoreSides, places)
            .mapValues { (_, list) -> list - ReviewGameMarks.ServeProblem.SIDE }
        val sideProblems = breaks.keys.associateWith { listOf(ReviewGameMarks.ServeProblem.SIDE) }
        val raw = (endProblems.keys + sideProblems.keys).associateWith { endProblems[it].orEmpty() + sideProblems[it].orEmpty() }
        // A dismissed point has no warning on its server end (the user, 2026-12-17). A dismissed serve side warning
        // stays closed until its facts change (the user, 2026-12-18; [dismissWarning]).
        val problems = raw.mapValues { (id, list) ->
            var left = if (id in ends.dismissed) list - ReviewGameMarks.ServeProblem.END else list
            if (ReviewGameMarks.ServeProblem.SIDE in left) {
                val key = "side|$id|${seen.getValue(id).side.name}|${checkSides[ids.indexOf(id)]?.name}|${priorKeys[id].orEmpty()}"
                if (key in ends.dismissedChecks) {
                    left = left - ReviewGameMarks.ServeProblem.SIDE
                } else {
                    cardKeys.getOrPut(id) { mutableListOf() } += key
                }
            }
            left
        }.filterValues { it.isNotEmpty() }
        serveWarned = problems.keys
        endWarned = problems.filterValues { ReviewGameMarks.ServeProblem.END in it }.keys
        problems.forEach { (id, list) ->
            list.forEach { problem ->
                if (warningsTold.add("$id|$problem")) analytics.record(AnalyticsEvent.DetectReviewWarning(DetectStepAnalytics.warning(problem)))
            }
        }
        val across = endsWarning
        val checked = problems.mapValues { (id, problems) ->
            val index = ids.indexOf(id)
            val near = seen.getValue(id).near
            problems.map { problem ->
                when (problem) {
                    // The user (2026-12-17): the end in the video against the end of the other points of the game. The
                    // warning across games is never at the same point: END is at the minority end of a game, and the
                    // check across games warns at a point of the majority end ([ReviewGameMarks]).
                    ReviewGameMarks.ServeProblem.END -> tr("review.serve.endChanged", *endArgs(near, servers[id], other = true, score = false))
                    ReviewGameMarks.ServeProblem.SIDE -> sideText(
                        index, seen.getValue(id).side, checkSides[index], breaks.getValue(id), ids,
                    )
                }
            }.joinToString(" ")
        }
        across ?: return checked
        return checked + (across.first to listOfNotNull(across.second, checked[across.first]).joinToString(" "))
    }

    /**
     * E496 option A (the user, 2026-12-20): the text of a serve side warning at the point [index]: the sides, the
     * stretch of points to check ([ReviewGameMarks.SideBreak.from] to this point), and the points with no winner.
     */
    private fun sideText(index: Int, seen: ServeSide, expected: ServeSide?, place: ReviewGameMarks.SideBreak, ids: List<String>): String {
        val to = index + 1
        val from = ids.indexOf(place.from) + 1
        val sides = tr("review.serve.sideOff", "seen" to seen.label, "expected" to (expected?.label ?: "?"))
        val stretch = if (from in 1 until to) {
            tr("review.serve.sideStretch", "from" to from.toString(), "to" to to.toString())
        } else {
            tr("review.serve.sideAt", "to" to to.toString())
        }
        val open = place.noWinner.map { ids.indexOf(it) + 1 }.filter { it > 0 }
        val noWinner = open.takeIf { it.isNotEmpty() }?.let { numbers ->
            tr("review.serve.noWinner", "points" to numbers.joinToString(", ") { tr("review.serve.pointNumber", "number" to it.toString()) })
        }
        return listOfNotNull(sides, stretch, noWinner).joinToString(" ")
    }

    /**
     * The words of a warning on the server end (the user, 2026-12-17): "at" the end of the video ([near]: the near end,
     * closer to the camera); with [other], "other" the other end (of the other points of the game); with [score],
     * "name" the server of the score and "from" the end of the score (the other end too).
     */
    private fun endArgs(near: Boolean, server: Int?, other: Boolean, score: Boolean): Array<Pair<String, Any?>> = listOfNotNull(
        "at" to tr(if (near) "review.end.near" else "review.end.far"),
        ("other" to tr(if (near) "review.end.far" else "review.end.near")).takeIf { other },
        ("name" to (server?.let(host.players::name) ?: "?")).takeIf { score },
        ("from" to tr(if (near) "review.end.fromFar" else "review.end.fromNear")).takeIf { score },
    ).toTypedArray()

    /** The sure serves of the run ([detections], only rows with serveSure and both values), by point id. */
    private fun seenServes(): Map<String, ReviewGameMarks.Seen> = points.mapNotNull { point ->
        val rally = detections[point.id]?.rally?.takeIf { it.serveSure == true } ?: return@mapNotNull null
        val near = rally.serverNear ?: return@mapNotNull null
        val side = ServeSide.of(rally.serveSide) ?: return@mapNotNull null
        point.id to ReviewGameMarks.Seen(near, side)
    }.toMap()

    // ---- The ends of the players across games (A197 item 33) ------------------------------------------

    /**
     * Computes the first-server question and the warning of the check across games ([ReviewGameMarks.endsCheck]) from
     * the sure serves [seen], the points with a known game [known], the games [places] and the servers of the score.
     *
     * The manager (2026-12-18, the author's decision): the review always asks "Who serves at point N?" at the first point
     * that is not in a tie-break, with or without sure serve reads, while the score has no server mark and the user did
     * not answer or skip it. An answer at a later point (the records of before) stays, and no new question comes. The
     * check across games takes the server at the first sure point from the servers of the score (the answer decides
     * them); it runs only when the run has a sure point.
     */
    private fun refreshEnds(
        seen: Map<String, ReviewGameMarks.Seen>,
        known: List<String>,
        places: Map<String, ReviewGameMarks.Place>,
        servers: Map<String, Int?>,
    ) {
        lastPlaces = places
        val ids = points.map { it.id }
        val answered = ends.firstPoint?.takeIf { it in ids && ends.firstServer != null }
        val marked = host.hasServerMark()
        endsAskPoint = if (reviewDir == null || ends.skipped || answered != null || marked) null else ReviewGameMarks.firstPlayPoint(ids, places)
        val switches = ends.switches.map { ReviewGameMarks.Switch(it.point, it.game, it.changes) }
        val firstSure = ReviewGameMarks.firstSurePoint(known, seen, places)
        val firstServer = firstSure?.let { first -> servers[first] ?: ends.firstServer?.takeIf { first == ends.firstPoint } }
        val warning = if (ends.skipped || (answered == null && !marked) || firstSure == null || firstServer == null) null
            else ReviewGameMarks.endsCheck(known, seen, servers, places, firstSure, firstServer, switches)
        val why = tr(if (ReviewGameMarks.firstSurePoint(ids, seen, places) != null) "review.ends.askWhyBoth" else "review.ends.askWhyScore")
        if (endsAskWhy.text != why) endsAskWhy.runs = endsAskWhy.runs.map { it.copy(text = why) }
        endsStandard = warning?.standard ?: true
        // The warning point is one where the end of the video is not the end of the score: the score has the other end.
        // A dismissed point has no warning (the user, 2026-12-17).
        endsWarning = warning?.point?.takeIf { it !in ends.dismissed }?.let { id ->
            id to tr("review.ends.changed", *endArgs(seen.getValue(id).near, servers[id], other = false, score = true))
        }
        endsAsk.isVisible = endsAskPoint != null
        endsBox?.isVisible = endsAskPoint != null
        endsAskPoint?.let { id -> endsAskText.text = tr("review.ends.askTitle", "point" to ids.indexOf(id) + 1) }
    }

    private fun writeEnds(record: org.litvin.autodetect.EndsRecord) {
        ends = record
        reviewDir?.let { dir -> runCatching { org.litvin.autodetect.EndsRecord.write(dir, record) } }
    }

    /** The answer [player] to the first-server question: it is saved, and the score gets that server at the point. */
    internal fun answerFirstServer(player: Int) {
        val id = endsAskPoint ?: return
        writeEnds(ends.copy(firstPoint = id, firstServer = player, skipped = false))
        analytics.record(AnalyticsEvent.DetectReviewServer(answered = true))
        host.setServer(id, player)
        scoreChanged()
    }

    /** "Skip" of the first-server question: no check across games. */
    internal fun skipFirstServer() {
        writeEnds(ends.copy(skipped = true))
        analytics.record(AnalyticsEvent.DetectReviewServer(answered = false))
        reload()
    }

    /**
     * "Dismiss" (the user, 2026-12-17): closes the end warnings of the selected point, and the review keeps them closed
     * ([org.litvin.autodetect.EndsRecord.dismissed]). For the warning across games, from the game of the point on the
     * review takes the ends that the video shows in that game as right: a switch with the same rule, so the later games
     * do not warn for the same cause. Ctrl+Z undoes it.
     * The user (2026-12-18): the serve side warning and the server change inside a game close with the same button. They
     * stay closed until their facts change ([org.litvin.autodetect.EndsRecord.dismissedChecks]): the serve side that the
     * video shows and the side of the score, or the two servers, and the points before the point in its game (a point
     * added or removed there, or another winner).
     */
    internal fun dismissWarning() {
        if (selectedRowToCheck()) return
        val id = selectedPoint()?.id ?: return
        if (dismissWarningOf(id)) {
            say(trUndo("review.ends.dismissed"))
            reload()
        }
    }

    /** Closes the warnings of the point [id] as "Dismiss" does ([dismissWarning]). True: a warning closed. */
    private fun dismissWarningOf(id: String): Boolean {
        hints.dismiss(HintId.REVIEW_WARNING)
        val across = endsWarning?.first == id
        val end = id in endWarned
        val keys = cardKeys[id].orEmpty()
        if (!across && !end && keys.isEmpty()) return false
        val before = ends
        val switches = if (across) {
            ends.switches + org.litvin.autodetect.EndsSwitch(id, lastPlaces[id]?.game ?: 0, changes = endsStandard)
        } else {
            ends.switches
        }
        val dismissed = if (across || end) (ends.dismissed + id).distinct() else ends.dismissed
        writeEnds(ends.copy(switches = switches, dismissed = dismissed, dismissedChecks = (ends.dismissedChecks + keys).distinct()))
        pushUndo(UndoStep.EndsDismissed(before))
        return true
    }

    private fun undoDismiss(step: UndoStep.EndsDismissed) {
        writeEnds(step.before)
        reload()
    }

    /** For tests: the warning text of the point [id] (server, serve side, ends), or null. */
    internal fun warningTextForTest(id: String): String? = gameWarnings[id]

    /** For tests: the point of the first-server question, or null. */
    internal val endsAskId: String? get() = endsAskPoint

    /** For tests: the point of the warning across games, or null. */
    internal val endsWarningId: String? get() = endsWarning?.first

    // ---- Removed rows of the run (A197 item 32) ---------------------------------------------------------

    /**
     * The open removed rows of the project that are not points now, and the open gap items of the run. Label mode has
     * its own gap rows, so it does not show the gap items.
     */
    private fun readRemoved(): List<DeclinedPoint> {
        val dir = reviewDir ?: return emptyList()
        val ids = points.map { it.id }.toSet()
        return runCatching { DetectDeclined.read(dir) }.getOrDefault(emptyList())
            .filter { it.openRemoved && it.pointId !in ids && !(it.gapItem && (labelDir != null || !GapItems.enabled)) }
            .sortedBy { it.pointStartMs }
    }

    private fun removedKey(row: DeclinedPoint) = "removed:${row.pointId}"

    /** The open gap items of the run ([GapItems]), in time order. */
    private val gapItemRows: List<DeclinedPoint> get() = removedRows.filter { it.gapItem }

    /** The gap item or the possible point of a warning gap of the selected row, or null. */
    private fun selectedRuleRow(): DeclinedPoint? =
        selectedGap?.let { key -> removedRows.firstOrNull { (it.gapItem || it.candidate) && removedKey(it) == key } }

    /** The time of the selected row that a rule of the run made or removed (a gap item, a possible point, a removed point), or null. */
    private fun selectedPlace(): LongRange? =
        selectedGap?.let { key -> removedRows.firstOrNull { removedKey(it) == key } }?.let { it.pointStartMs.toLong()..it.pointEndMs.toLong() }

    private fun removedTip(row: DeclinedPoint, action: ReviewGapAction): String = if (row.candidate) {
        when (action) {
            ReviewGapAction.PLAY -> tr("detect.review.candidate.playTip")
            ReviewGapAction.ADD -> trUndo("detect.review.candidate.addTip")
            ReviewGapAction.CLOSE -> trUndo("detect.review.candidate.closeTip", "key" to AppShortcuts.DELETE.display)
        }
    } else if (row.gapItem) {
        when (action) {
            ReviewGapAction.PLAY -> tr("detect.review.gapItem.playTip")
            ReviewGapAction.ADD -> trUndo("detect.review.gapItem.addTip")
            ReviewGapAction.CLOSE -> trUndo("detect.review.gapItem.closeTip", "key" to AppShortcuts.DELETE.display)
        }
    } else {
        when (action) {
            ReviewGapAction.PLAY -> tr("detect.review.removed.playTip")
            ReviewGapAction.ADD -> trUndo("detect.review.removed.addTip")
            ReviewGapAction.CLOSE -> tr("detect.review.removed.closeTip")
        }
    }

    /** For tests: the id of the selected row that a rule of the run made or removed, or null. */
    internal val selectedRowForTest: String? get() = selectedGap?.let { key -> removedRows.firstOrNull { removedKey(it) == key } }?.pointId

    /** For tests: "Play" of the open row [id] (a possible point, a gap item or a removed point). */
    internal fun playPlaceForTest(id: String) = playRemoved(removedRows.first { it.pointId == id })

    /** Selects the removed row [row] and plays its time. The side shows the point before it. */
    private fun playRemoved(row: DeclinedPoint) {
        val before = points.lastOrNull { it.endMs <= row.pointStartMs }
        if (before != null) select(before.id, play = false) else selectedId = null
        selectedGap = removedKey(row)
        gapView = before?.let { it.id to row.pointStartMs.toLong()..row.pointEndMs.toLong() }
        refresh()
        syncListSelection()
        player.seek(row.pointStartMs.toLong())
        showTime(row.pointStartMs.toLong())
        stopAtMs = row.pointEndMs.toLong()
        player.play()
        refreshPlayButton()
    }

    /**
     * Runs [action] on the removed row [row]: "Add a point here" brings the point back (an automatic point that the
     * user checked; Ctrl+Z removes it again), "Nothing missing" keeps it removed ([DeclinedPoint.kept]).
     */
    internal fun runRemovedAction(row: DeclinedPoint, action: ReviewGapAction) {
        val dir = reviewDir ?: return
        if (action != ReviewGapAction.PLAY) {
            hints.dismiss(if (row.candidate) HintId.REVIEW_CANDIDATE else if (row.gapItem) HintId.REVIEW_GAP else HintId.REVIEW_REMOVED)
        }
        when (action) {
            ReviewGapAction.PLAY -> playRemoved(row)
            ReviewGapAction.ADD -> if (row.candidate) addAtCandidate(row, dir) else if (row.gapItem) addAtGapItem(row, dir) else bringBack(row, dir)
            ReviewGapAction.CLOSE -> if (row.candidate) closeCandidate(row, dir) else {
                runCatching { DetectDeclined.put(dir, row.copy(kept = true)) }
                if (row.gapItem) pushUndo(UndoStep.Kept(row))
                if (selectedGap == removedKey(row)) selectedGap = null
                reload()
                say(tr(if (row.gapItem) "detect.review.gapClosed" else "detect.review.removed.kept"))
            }
        }
    }

    /**
     * "Add it back" of the removed point [row]: an automatic point that the user checked, with no winner. It plays the
     * point when [play]. Returns the id of the point, or null when there is no room (nothing is saved then). Ctrl+Z
     * removes it again.
     */
    private fun bringBack(row: DeclinedPoint, dir: File, play: Boolean = true): String? {
        player.pause()
        val point = PointV1(
            id = row.pointId, startMs = row.pointStartMs, endMs = row.pointEndMs,
            auto = AutoMarkV1(AutoKind.RALLY, checked = true),
        )
        if (points.any { it.startMs < point.endMs && point.startMs < it.endMs } || !host.restorePoint(point, Outcome.NONE)) {
            say(tr("detect.review.noRoom"))
            return null
        }
        // The host removes the record of a restored point; the window needs it for Ctrl+Z
        runCatching { DetectDeclined.remove(dir, row.pointId) }
        pushUndo(UndoStep.BroughtBack(row))
        if (selectedGap == removedKey(row)) selectedGap = null
        reload()
        select(point.id, play = play)
        say(trUndo("detect.review.removed.back"))
        return point.id
    }

    /** The selected row to check that a pick of the markup makes a point (a possible point, a removed point), or null. */
    private fun pickRow(): DeclinedPoint? =
        selectedGap?.let { key -> removedRows.firstOrNull { !it.gapItem && removedKey(it) == key } }

    /**
     * The user (2026-12-27): a winner, an ending, X or L on a possible point or a removed point makes it a point with
     * that pick, in one action. The new point stays selected and checked. The video does not start again: the playhead
     * stays where it was (when it is in the point), and a video that played goes on to the end of the point. One Ctrl+Z
     * removes the point with its pick, and the row is open again. With no room, nothing is saved.
     */
    private fun pickOnRow(action: (String) -> Unit) {
        val row = pickRow() ?: return
        val dir = reviewDir ?: return
        val at = player.currentTimeMs()
        val playing = player.status() == PlayerStatus.PLAYING
        hints.dismiss(if (row.candidate) HintId.REVIEW_CANDIDATE else HintId.REVIEW_REMOVED)
        val id = (if (row.candidate) addAtCandidate(row, dir, play = false) else bringBack(row, dir, play = false)) ?: return
        action(id)
        scoreChanged()
        val point = points.firstOrNull { it.id == id } ?: return
        if (at in point.startMs.toLong() until point.endMs.toLong()) {
            player.seek(at)
            showTime(at)
            if (playing) {
                stopAtMs = point.endMs.toLong()
                player.play()
            }
            refreshPlayButton()
        }
    }

    /**
     * "Add a point here" of the gap item [row], as a gap row of label mode: a point in the gap ([ReviewAdd.rangeAfter])
     * between the points around the playhead (or around the start of the gap). The item closes and keeps the id of the
     * point ([DeclinedPoint.addedId]). Ctrl+Z removes the point and opens the item again.
     */
    private fun addAtGapItem(row: DeclinedPoint, dir: File) {
        player.pause()
        val start = row.pointStartMs.toLong()
        val end = row.pointEndMs.toLong()
        val anchor = player.currentTimeMs().takeIf { it >= start && it < end } ?: start
        val prevEnd = maxOf(start, points.filter { it.endMs <= anchor }.maxOfOrNull { it.endMs.toLong() } ?: 0L)
        val nextStart = minOf(end, points.filter { it.startMs >= anchor }.minOfOrNull { it.startMs.toLong() } ?: Long.MAX_VALUE)
        val range = ReviewAdd.rangeAfter(prevEnd, nextStart, player.totalDurationMs())
        val id = range?.let { host.addPoint(it.first, it.last) }
        if (id == null) {
            say(tr("detect.review.noRoom"))
            return
        }
        runCatching { DetectDeclined.put(dir, row.copy(kept = true, addedId = id)) }
        pushUndo(UndoStep.GapAdded(row, id))
        if (selectedGap == removedKey(row)) selectedGap = null
        reload()
        select(id, play = true)
        say(trUndo("detect.review.added"))
    }

    // ---- The possible points of the warning gaps (idea 6) --------------------------------------------

    /**
     * The open possible points of the warning gaps ([WarningCandidates]): for each point with a warning of the serve
     * check, the candidate of the gap from the end of the point before it to its start. A point of the run has the
     * times of its row; the gap of the first point starts [WarningCandidates.FIRST_GAP_MS] before the first row. The
     * rows of the run and the points that are not rows of the run are taken. A candidate at a decided record (a point,
     * or "Not a point") does not show. None in label mode, and none without a curve.
     * R1 (the user, 2026-12-20): then the curve candidates of all gaps ([WarningCandidates.curveCandidates], id
     * [WarningCandidates.CURVE_ID] + start), also with no warning, except where they overlap a warning candidate.
     * B-83: then the finds of the deep search of the run ([DeepFinds.candidates], id [DeepFinds.DEEP_ID] + toss), except
     * where they overlap a row of the run, a point, a warning or R1 candidate, or a decided record. A find keeps its sure
     * server end and serve side.
     */
    private fun candidateRows(): List<DeclinedPoint> {
        val dir = reviewDir ?: return emptyList()
        if (labelDir != null) return emptyList()
        val finds = newestRun?.second?.deepSearch?.finds.orEmpty()
        val curve = newestRun?.second?.curve
        if (curve == null && finds.isEmpty()) return emptyList()
        val decided = runCatching { DetectDeclined.read(dir) }.getOrDefault(emptyList()).filter { it.candidate }
        val taken = runRowsMs + points.filter { detections[it.id] == null }.map { it.startMs.toLong()..it.endMs.toLong() }
        fun startOf(point: PointV1) = detections[point.id]?.rally?.let { Math.round(it.start * 1000) } ?: point.startMs.toLong()
        fun endOf(point: PointV1) = detections[point.id]?.rally?.let { Math.round(it.end * 1000) } ?: point.endMs.toLong()
        val firstGapStart = ((runRowsMs.minOfOrNull { it.first } ?: 0L) - WarningCandidates.FIRST_GAP_MS).coerceAtLeast(0L)
        // The match range of the run, not the trim of now: no possible point is outside it ([WarningCandidates.inRange])
        val rangeMs = WarningCandidates.rangeMsOf(newestRun?.second?.range)
        fun row(id: String, stretch: WarningCandidates.Stretch) = DeclinedPoint(
            pointId = id, pointStartMs = stretch.startMs.toInt(), pointEndMs = stretch.endMs.toInt(),
            rallyStart = stretch.startMs / 1000.0, rallyEnd = stretch.endMs / 1000.0, rallyProb = stretch.peak,
            reason = DeclinedPoint.REASON_CANDIDATE, removedBy = DeclinedPoint.REMOVED_BY_RULE,
        )
        fun overlaps(startMs: Long, endMs: Long, rows: List<DeclinedPoint>) = rows.any { startMs < it.pointEndMs && it.pointStartMs < endMs }
        val warning = points.withIndex().filter { it.value.id in serveWarned }.mapNotNull { (index, warned) ->
            val gapStart = points.getOrNull(index - 1)?.let(::endOf) ?: firstGapStart
            val stretch = WarningCandidates.candidate(curve, gapStart, startOf(warned), taken, rangeMs) ?: return@mapNotNull null
            if (overlaps(stretch.startMs, stretch.endMs, decided)) return@mapNotNull null
            row("cand:${warned.id}", stretch)
        }
        // R1 (the user, 2026-12-20): the curve candidates of all gaps, also with no serve warning: the gap before the
        // first point, the gaps between the points, and the gap after the last point. A warning candidate goes first;
        // a curve candidate that overlaps it or a decided record does not show.
        val gaps = WarningCandidates.gaps(points.map { startOf(it) to endOf(it) }, firstGapStart, curve, rangeMs)
        val blocked = (warning + decided).map { it.pointStartMs.toLong()..it.pointEndMs.toLong() }
        val curveRows = WarningCandidates.notBlocked(WarningCandidates.curveCandidates(curve, gaps, taken), blocked)
            .map { row(WarningCandidates.CURVE_ID + it.startMs, it) }
        if (finds.isEmpty()) return warning + curveRows
        // B-83: a find whose toss starts an R1 row (S5) is the start of that row: the row starts at the start of the find
        // when that is earlier, and it gets the sure serve of the find. The find makes no row of its own.
        val joinedRows = curveRows.map { r ->
            val find = DeepFinds.joined(finds, r.pointStartMs.toLong(), r.pointEndMs.toLong()) ?: return@map r
            val start = minOf(r.pointStartMs, Math.round(DeepFinds.pointStart(find.toss) * 1000).toInt().coerceAtLeast(0))
                .coerceAtLeast(rangeMs?.first?.toInt() ?: 0)
            r.copy(pointStartMs = start, rallyStart = start / 1000.0, source = DeclinedPoint.SOURCE_CURVE_DEEP,
                serverNear = find.serverNear.takeIf { find.serveSure == true }, serveSide = find.serveSide.takeIf { find.serveSure == true })
        }
        val deepBlocked = runRowsMs + points.flatMap { listOf(it.startMs.toLong()..it.endMs.toLong(), startOf(it)..endOf(it)) } +
            (warning + curveRows + decided).map { it.pointStartMs.toLong()..it.pointEndMs.toLong() }
        val own = finds.filter { f -> curveRows.none { DeepFinds.joined(listOf(f), it.pointStartMs.toLong(), it.pointEndMs.toLong()) != null } }
        // A find of the deep search outside the match range of the run makes no row; a row at an edge is cut at it
        val deepRows = DeepFinds.candidates(own, deepBlocked).mapNotNull { c ->
            val (startMs, endMs) = WarningCandidates.inRange(listOf(c.startMs to c.endMs), rangeMs).singleOrNull() ?: return@mapNotNull null
            row(c.id, WarningCandidates.Stretch(startMs, endMs, 0.0)).copy(
                rallyProb = null,
                source = DeclinedPoint.SOURCE_DEEP,
                serverNear = c.find.serverNear.takeIf { c.find.serveSure == true },
                serveSide = c.find.serveSide.takeIf { c.find.serveSure == true },
            )
        }
        return warning + joinedRows + deepRows
    }

    /**
     * "Make it a point" of the possible point [row]: an automatic point that the user checked, with no winner. It plays
     * the point when [play]. Returns the id of the point, or null when there is no room (nothing is saved then). Its
     * times: the stretch with the clip padding of the import, cut at the points around it. The decided record keeps the
     * stretch and the point ([DeclinedPoint.addedId]). Ctrl+Z removes the point and opens the row again.
     */
    private fun addAtCandidate(row: DeclinedPoint, dir: File, play: Boolean = true): String? {
        player.pause()
        val settings = (newestRun?.first?.settings ?: org.litvin.autodetect.DetectSettings()).normalized()
        val lower = points.filter { it.startMs < row.pointStartMs }.maxOfOrNull { it.endMs.toLong() } ?: 0L
        val upper = points.filter { it.startMs >= row.pointStartMs }.minOfOrNull { it.startMs.toLong() } ?: Long.MAX_VALUE
        val total = player.totalDurationMs().takeIf { it > 0 } ?: Long.MAX_VALUE
        val start = maxOf(lower, row.pointStartMs - settings.padBeforeMs.toLong(), 0L)
        val end = minOf(upper, total, row.pointEndMs + settings.padAfterMs.toLong())
        val id = org.litvin.points.EdlIO.generateId()
        // Step 4 (auto-detect): a possible point of an Advanced result gives its winner and its near player
        val accepted = newestRun?.let { (record, result) ->
            org.litvin.autodetect.DetectImport.possibleOf(result, row)?.let {
                org.litvin.autodetect.DetectImport.acceptValues(it, org.litvin.autodetect.DetectImport.possibleSwapped(result, record, it), settings)
            }
        }
        val point = PointV1(id = id, startMs = start.toInt(), endMs = end.toInt(), auto = accepted?.mark ?: AutoMarkV1(AutoKind.RALLY, checked = true))
        if (end - start < ReviewAdd.MIN_MS || !host.restorePoint(point, accepted?.outcome ?: Outcome.NONE)) {
            say(tr("detect.review.noRoom"))
            return null
        }
        val recordId = "cand-$id"
        runCatching { DetectDeclined.put(dir, row.copy(pointId = recordId, kept = true, addedId = id, candidateId = row.pointId)) }
        pushUndo(UndoStep.CandidateDone(recordId, id))
        if (selectedGap == removedKey(row)) selectedGap = null
        reload()
        select(id, play = play)
        say(trUndo("detect.review.candidate.back"))
        return id
    }

    /** "Not a point" of the possible point [row]: a decided record, so the row does not show again. Ctrl+Z opens it. */
    private fun closeCandidate(row: DeclinedPoint, dir: File) {
        val recordId = "cand-${org.litvin.points.EdlIO.generateId()}"
        runCatching { DetectDeclined.put(dir, row.copy(pointId = recordId, kept = true)) }
        pushUndo(UndoStep.CandidateDone(recordId, null))
        if (selectedGap == removedKey(row)) selectedGap = null
        reload()
        say(trUndo("detect.review.candidate.closed"))
    }

    /** Ctrl+Z of a decided possible point: the point goes (if it became one), and the record goes. */
    private fun undoCandidate(step: UndoStep.CandidateDone) {
        player.pause()
        step.pointId?.let { id ->
            if (points.none { it.id == id }) {
                say(tr("detect.review.addedGone"))
                return
            }
            host.deletePoint(id)
        }
        reviewDir?.let { dir -> runCatching { DetectDeclined.remove(dir, step.recordId) } }
        reload()
        say(tr("detect.review.candidate.reopened"))
    }

    /** Ctrl+Z of a point that the user added at a gap item: the point goes, and the item is open again. */
    private fun undoGapAdd(step: UndoStep.GapAdded) {
        player.pause()
        if (points.none { it.id == step.pointId }) {
            say(tr("detect.review.addedGone"))
            return
        }
        host.deletePoint(step.pointId)
        reviewDir?.let { dir -> runCatching { DetectDeclined.put(dir, step.row) } }
        reload()
        say(tr("detect.review.addRemoved"))
    }

    /** Ctrl+Z of a brought-back row: the point goes, and the row is open again (no record of a user delete). */
    private fun undoBringBack(step: UndoStep.BroughtBack) {
        player.pause()
        if (points.none { it.id == step.row.pointId }) {
            say(tr("detect.review.addedGone"))
            return
        }
        host.deletePoint(step.row.pointId)
        reviewDir?.let { dir -> runCatching { DetectDeclined.put(dir, step.row) } }
        reload()
        say(tr("detect.review.addRemoved"))
    }

    /** Ctrl+Z of a closed gap item: the item is open again. */
    private fun undoKeep(step: UndoStep.Kept) {
        reviewDir?.let { dir -> runCatching { DetectDeclined.put(dir, step.row) } }
        reload()
        say(tr("detect.review.gapItem.reopened"))
    }

    /** The point ids of the open removed rows, in list order. For tests. */
    internal val removedIds: List<String> get() = (0 until model.size).mapNotNull { (model[it] as? RemovedItem)?.row?.pointId }

    /** For tests: runs [action] on the open removed row of the point [pointId]. */
    internal fun removedAction(pointId: String, action: ReviewGapAction) {
        removedRows.firstOrNull { it.pointId == pointId }?.let { runRemovedAction(it, action) }
    }

    // ---- Label mode (A197 item 31) ----------------------------------------------------------------

    /** Computes the rows of label mode again, gives them the saved states, and writes gaps.json when it changed. */
    private fun refreshLabel() {
        val dir = labelDir ?: return
        val rows = LabelRecord.rows(points, player.totalDurationMs(), labelCurve, host.matchRangeMs)
        val (file, current) = LabelRecord.merge(labelFile, rows, points.none { it.auto?.checked == false } && removedRows.isEmpty())
        labelFile = file
        labelRows = current
        writeLabel(dir)
        val open = points.count { it.auto?.checked == false } + current.count { it.state == LabelItem.STATE_OPEN } + removedRows.size
        labelStatus.text = if (file.complete) {
            tr("detect.label.complete", "minutes" to ((file.activeMs + 30_000) / 60_000).toString())
        } else {
            tr("detect.label.open", "count" to open.toString())
        }
        labelStatus.foreground = if (file.complete) Palette.LIME else Palette.YELLOW
    }

    private fun writeLabel(dir: File) {
        if (labelFile == labelWritten) return
        runCatching { LabelRecord.write(dir, labelFile) }.onSuccess { labelWritten = labelFile }
    }

    /** The reason lines of the row [row] of label mode. */
    private fun labelTitle(row: LabelItem): String = when (row.kind) {
        LabelItem.KIND_START -> tr("detect.label.start.title")
        LabelItem.KIND_END -> tr("detect.label.end.title")
        LabelItem.KIND_WEAK -> tr("detect.label.weak.title")
        else -> ReviewGaps.LONG_TEXT
    }

    /** Selects the row [row] of label mode and plays its time. The side shows the point before it. */
    private fun playLabel(row: LabelItem) {
        val before = points.lastOrNull { it.endMs <= row.startMs }
        // A197 F4: with no point before the row, the side shows no point (not the point that was selected before)
        if (before != null) select(before.id, play = false) else selectedId = null
        selectedGap = row.key
        gapView = before?.let { it.id to row.startMs..row.endMs }
        refresh()
        syncListSelection()
        player.seek(row.startMs)
        showTime(row.startMs)
        stopAtMs = row.endMs
        player.play()
        refreshPlayButton()
    }

    /** Runs [action] on the row [row] of label mode. */
    internal fun runLabelAction(row: LabelItem, action: ReviewGapAction) {
        if (action != ReviewGapAction.PLAY) hints.dismiss(HintId.REVIEW_GAP)
        val dir = labelDir ?: return
        when (action) {
            ReviewGapAction.PLAY -> playLabel(row)
            ReviewGapAction.ADD -> {
                player.pause()
                // A point at the playhead when it is inside the row, else at the start of the row; not over other points.
                val anchor = player.currentTimeMs().takeIf { it >= row.startMs && it < row.endMs } ?: row.startMs
                val prevEnd = maxOf(row.startMs, points.filter { it.endMs <= anchor }.maxOfOrNull { it.endMs.toLong() } ?: 0L)
                val nextStart = minOf(row.endMs, points.filter { it.startMs >= anchor }.minOfOrNull { it.startMs.toLong() } ?: Long.MAX_VALUE)
                val range = ReviewAdd.rangeAfter(prevEnd, nextStart, player.totalDurationMs())
                val id = range?.let { host.addPoint(it.first, it.last) }
                if (id == null) {
                    say(tr("detect.review.noRoom"))
                    return
                }
                labelFile = LabelRecord.setState(labelFile, row.key, LabelItem.STATE_ADDED, row.pointIds + id)
                pushUndo(UndoStep.Added(id, points.lastOrNull { it.endMs <= row.startMs }?.id ?: "", row.key))
                if (selectedGap == row.key) selectedGap = null
                reload()
                select(id, play = true)
                say(trUndo("detect.review.added"))
            }
            ReviewGapAction.CLOSE -> {
                labelFile = LabelRecord.setState(labelFile, row.key, LabelItem.STATE_CLOSED, row.pointIds)
                if (selectedGap == row.key) selectedGap = null
                reload()
                say(tr("detect.review.gapClosed"))
            }
        }
        writeLabel(dir)
    }

    /** The open rows of label mode, in list order. For tests. */
    internal val labelKeys: List<String> get() = (0 until model.size).mapNotNull { (model[it] as? LabelRowItem)?.row?.key }

    /** For tests: the rows of label mode in the list (A197 F5). */
    internal val labelItems: List<LabelItem> get() = (0 until model.size).mapNotNull { (model[it] as? LabelRowItem)?.row }

    /** For tests: runs [action] on the open row of label mode with the key [key]. */
    internal fun labelAction(key: String, action: ReviewGapAction) {
        labelRows.firstOrNull { it.key == key && it.state == LabelItem.STATE_OPEN }?.let { runLabelAction(it, action) }
    }

    /** For tests: the text of the label status line, or null when label mode is off. */
    internal val labelStatusText: String? get() = labelStatus.text.takeIf { labelDir != null }

    /** For tests: the delete keys of the window (Delete, and Shift+Delete in label mode). */
    internal fun deleteSelectedAs(reason: String?) = deleteSelected(reason)

    /** The area of the button [action] of the gap row at the list index [index], in list coordinates, or null. */
    internal fun gapButtonBounds(index: Int, action: ReviewGapAction): Rectangle? {
        if (model.getElementAt(index).let { it !is GapItem && it !is LabelRowItem && it !is RemovedItem }) return null
        val cell = list.getCellBounds(index, index) ?: return null
        return cardLayout(model.getElementAt(index), list.isSelectedIndex(index)).buttons.firstOrNull { it.first == action }?.second?.let {
            Rectangle(cell.x + it.x, cell.y + it.y, it.width, it.height)
        }
    }

    /** The point row at [y] of the list with its bounds, or null. */
    private fun pointRowAt(y: Int): Pair<String, Rectangle>? {
        val index = list.locationToIndex(java.awt.Point(0, y)).takeIf { it >= 0 } ?: return null
        val item = model.getElementAt(index) as? PointItem ?: return null
        val cell = list.getCellBounds(index, index)?.takeIf { y >= it.y && y < it.y + it.height } ?: return null
        return item.row.point.id to cell
    }

    /** The id of the point whose star is at ([x], [y]) of the list, or null. The full height of the row is the target. */
    private fun starAt(x: Int, y: Int): String? =
        pointRowAt(y)?.takeIf { (_, cell) -> x - (cell.x + cell.width - STAR_RIGHT) in 0 until STAR_WIDTH }?.first

    /** The pointer is at [place] of the list, or left it (null). */
    private fun hoverAt(place: java.awt.Point?) {
        val id = place?.let { pointRowAt(it.y)?.first }
        if (id == hoveredId) return
        hoveredId = id
        list.repaint()
    }

    /** The gap row and the action of the button at [x], [y] of the list, or null. */
    private fun gapActionAt(x: Int, y: Int): Pair<Item, ReviewGapAction>? {
        val index = list.locationToIndex(java.awt.Point(x, y)).takeIf { it >= 0 } ?: return null
        val item = model.getElementAt(index).takeIf { it is GapItem || it is LabelRowItem || it is RemovedItem } ?: return null
        val cell = list.getCellBounds(index, index) ?: return null
        if (y < cell.y || y >= cell.y + cell.height) return null
        return cardLayout(item, list.isSelectedIndex(index)).buttons.firstOrNull { it.second.contains(x - cell.x, y - cell.y) }?.let { item to it.first }
    }

    /**
     * The layout of the card of the row to check [item] in the list (the user, 2026-12-27). [selected]: the buttons show
     * their keys. The height does not change with the selection.
     */
    private fun cardLayout(item: Item, selected: Boolean): ReviewGapRows.Layout =
        ReviewGapRows.layout(cardOf(item), rowWidth(), ReviewGapRows.Measure(list::getFontMetrics), selected)

    private fun rowWidth(): Int = list.width.takeIf { it > 0 } ?: SIDE_WIDTH

    /** The length on a card: "38 s" below a minute, else minutes and seconds ("1:42"), as the long gaps showed before. */
    private fun cardLength(ms: Long): String {
        val seconds = (ms + 500) / 1000
        return if (seconds < 60) wholeSeconds(ms.toInt()) else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }

    /** For tests: the reason of the card of the list row [index] (its second line after the time). */
    internal fun reasonsForTest(index: Int): List<String> = listOf(cardOf(list.model.getElementAt(index)).why)

    /**
     * The texts of the card of the row to check [item] (the user, 2026-12-27): the title and the length, the start time
     * and the short reason of its kind, and the texts and keys of its two buttons. R (or Enter) runs the main button and
     * Delete the quiet button of the selected card ([runSelectedRow]).
     */
    private fun cardOf(item: Item): ReviewGapRows.Card {
        fun card(title: String, startMs: Long, endMs: Long, why: String, add: String = ReviewGapAction.ADD.text, close: String = ReviewGapAction.CLOSE.text) =
            ReviewGapRows.Card(
                title = title,
                length = cardLength(endMs - startMs),
                time = Timecode.format(startMs).substringBeforeLast('.'),
                why = why,
                add = add,
                close = close,
                addKey = AppShortcuts.NEXT_POINT.display,
                closeKey = AppShortcuts.DELETE.display,
            )
        return when (item) {
            is GapItem -> {
                val start = points.firstOrNull { it.id == item.gap.beforeId }?.endMs?.toLong() ?: 0L
                card(tr("detect.review.tag.gap"), start, start + item.gap.gapMs, if (item.gap.long) tr("detect.review.gapItem.why") else ReviewGaps.SAME_SIDE_TEXT)
            }
            is LabelRowItem -> card(
                labelTitle(item.row), item.row.startMs, item.row.endMs,
                tr(if (item.row.kind == LabelItem.KIND_WEAK) "detect.label.weak.why" else "detect.label.why"),
            )
            is RemovedItem -> {
                val row = item.row
                val start = row.pointStartMs.toLong()
                val end = row.pointEndMs.toLong()
                when {
                    row.candidate -> card(
                        tr("detect.review.tag.candidate"), start, end,
                        tr(
                            when {
                                // R1: a curve candidate of a gap with no serve warning: the score does not expect a point there
                                row.pointId.startsWith(WarningCandidates.CURVE_ID) -> "detect.review.candidate.curve.why"
                                // B-83: a find of the deep search: a serve was seen in the gap
                                row.pointId.startsWith(DeepFinds.DEEP_ID) -> "detect.review.candidate.deep.why"
                                else -> "detect.review.candidate.why"
                            },
                        ),
                        tr("detect.review.candidate.add"), tr("detect.review.candidate.close"),
                    )
                    row.gapItem -> card(tr("detect.review.tag.gap"), start, end, tr("detect.review.gapItem.why"))
                    else -> card(
                        tr("detect.review.removed.title"), start, end, tr("detect.review.removed.why"),
                        tr("detect.review.removed.add"), tr("detect.review.removed.close"),
                    )
                }
            }
            else -> error("not a row to check: $item")
        }
    }

    /** Selects the point before the point at [index], and plays the gap between them. For the first point, it plays the point. */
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
     * Checks all points and closes the review as done. The user (2026-12-17) removed the "Accept all points and close"
     * button; the tests use this to finish a review in one step.
     */
    internal fun acceptAll() {
        host.markChecked(points.filter { it.auto != null }.map { it.id })
        // The user (2026-12-16): Accept all goes to step 0 ("Reviewed") too
        finish()
    }

    // ---- Close ---------------------------------------------------------------------------------------

    /** Closes the window. The review stays open for the clips that are not accepted (decision 25). */
    override fun close() {
        if (closed) return
        saveNote()
        labelDir?.let { dir ->
            Toolkit.getDefaultToolkit().removeAWTEventListener(actionListener)
            // "Accept all" checks the points just before the close: the complete mark needs the points of now.
            points = host.points()
            refreshLabel()
            writeLabel(dir)
        }
        runCatching { finishStats() }
        if (openTold) analytics.record(AnalyticsEvent.DetectReviewShown(false))
        closed = true
        judging.close()
        player.onTimeChanged = null
        player.onStatusChanged = null
        player.setPreviewOverlay(null)
        markup?.let(host::markupClosed)
        player.pause()
        player.close()
        onClosed()
    }

    // ---- The review accuracy (the user, 2026-12-15) -------------------------------------------------------

    /** The detected points of the run: the rally clips of its import (not the filled older clips, not the fault clips). */
    private fun detectedIds(): List<String> = statsRun?.second?.rows.orEmpty().filter { !it.updated }.mapNotNull { it.pointId }

    /**
     * Reads the record of the run at the open. A newer run starts a new record with the bounds of its detected points
     * of now (the first open of the review for the run).
     */
    private fun openStats() {
        val dir = reviewDir ?: return
        val (name, _) = statsRun ?: return
        val saved = ReviewStatsRecord.read(dir)?.takeIf { it.importFile == name }
        stats = saved ?: ReviewStatsRecord(
            importFile = name,
            bounds = detectedIds().mapNotNull { id -> points.firstOrNull { it.id == id }?.let { id to listOf(it.startMs, it.endMs) } }.toMap(),
        )
    }

    /**
     * At the close: when the review is finished ([finished]) and the run did not send yet, sends the accuracy of the run
     * ([ReviewTally]) once. Writes the record of the run in all cases, so the next open adds up the looked points.
     */
    private fun finishStats() {
        // Detection steps: the active seconds of this open add to the record, so the review time counts across sessions
        val openSeconds = activeTime.stop()
        val dir = reviewDir ?: return
        val record = stats ?: return
        val now = host.points()
        val detected = detectedIds()
        var next = record.copy(activeSeconds = record.activeSeconds + openSeconds)
        val run = statsRun?.second
        val existing = run?.existingPointIds.orEmpty().toSet()
        val back by lazy {
            val declined = runCatching { DetectDeclined.read(dir) }.getOrDefault(emptyList())
            run?.removed.orEmpty().mapNotNull { it.pointId }.toSet() + declined.mapNotNull { it.addedId } + record.gapAdded
        }
        fun tally() = ReviewTally.of(
            detectedIds = detected,
            existingIds = existing,
            backIds = back,
            firstBounds = record.bounds,
            points = now,
            serveReads = serveTally.first,
            serveMatched = serveTally.second,
        )
        val isFinished = finished(now, detected, record)
        if (!record.sent && isFinished) {
            val tally = tally()
            val score = runCatching { org.litvin.scoring.ScoreIO.readForProjectDir(dir.absolutePath) }.getOrNull()
            analytics.record(
                AnalyticsEvent.DetectReviewDone.fromCounts(
                    sport = (score?.sport ?: org.litvin.scoring.Sport.TENNIS).analyticsSport(),
                    doubles = run?.settings?.format == org.litvin.autodetect.DetectSettings.FORMAT_DOUBLES,
                    detected = tally.detected,
                    kept = tally.kept,
                    serveReads = tally.serveReads,
                    serveMatched = tally.serveMatched,
                    final = tally.final,
                    back = tally.back,
                    added = tally.added,
                    moved = tally.moved,
                    activeSeconds = next.activeSeconds,
                ),
            )
            next = next.copy(sent = true)
        } else if (!record.sent) {
            analytics.record(AnalyticsEvent.DetectReviewLeft(DetectStepAnalytics.lookedPercent(detected.count { it in record.looked }, detected.size)))
        }
        ReviewStatsRecord.write(dir, next)
        stats = next
        // B-87: the moments "review done" and "review left" of the poor-detection check (once for each run)
        record.importFile?.takeIf { detected.isNotEmpty() }?.let { name ->
            runCatching {
                PoorDetectionAsk.reviewClosed(dir, name, isFinished, tally(), checked = {
                    PoorDetection.checkedPartEnd(now)?.let { end -> PoorDetection.checkedPart(end, detected, existing, back, record.bounds, now) }
                }, labelMode = labelDir != null)
            }
        }
    }

    /**
     * The rule of a finished review: the run has detected points; no automatic point is open; no row that a rule of the
     * run removed, and no gap item, is open; and the user looked at (selected) half or more of the detected points, in
     * all opens of the review. "Accept all" with no look does not finish a review.
     *
     * The user (2026-12-27): "Finish review" finishes the review also with open rows, and it stays finished in the next
     * opens (the record of the run is sent).
     */
    private fun finished(now: List<PointV1>, detected: List<String>, record: ReviewStatsRecord): Boolean {
        if (detected.isEmpty()) return false
        // The manager (2026-12-30): the sent values keep the old rule. A point with only the mark "accepted with its game"
        // is not checked by the user, so a review with such points is not finished here, and sends as before.
        if (now.any { it.auto?.checked == false }) return false
        if (!finishedByUser && !record.sent && readRemoved().isNotEmpty()) return false
        return detected.count { it in record.looked } * 2 >= detected.size
    }

    // ---- List ----------------------------------------------------------------------------------------

    /** A row of the list: a point, or a gap row between two points (A92). */
    private sealed interface Item

    private data class PointItem(val row: Row) : Item

    private data class GapItem(val gap: ReviewGaps.GapRow) : Item

    /** A197 item 31: an open row of label mode (a long gap, the start or end of the video, or a weak place). */
    private data class LabelRowItem(val row: LabelItem) : Item

    /** A197 item 32: a row that a rule of the run removed. */
    private data class RemovedItem(val row: DeclinedPoint) : Item

    /** A197 item 19: a game row after the last point of a game: the game score, or the set score after a set. */
    private data class GameItem(val mark: ReviewGameMarks.Mark) : Item

    /**
     * The header of a game of a grouped list (the user, 2026-12-30): [count] points, [open] or closed. [fitsNow]: the game
     * started to fit in this window.
     */
    private data class GameHeadItem(val group: ReviewGameGroups.Group, val open: Boolean, val count: Int, val fitsNow: Boolean) : Item

    /** The texts of the game headers of the list, in list order (title, detail, state, open or closed). For the tests. */
    internal val gameHeadTexts: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? GameHeadItem)?.let(::headText) }

    /** The tooltips of the game headers, in list order. For the tests. */
    internal val gameHeadTipsForTest: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? GameHeadItem)?.group?.let(::headTip) }

    /**
     * The tooltip of the header of [group]. The manager (2026-12-30): a game that the score cannot check says why (the
     * last game, or a score that the user typed).
     */
    private fun headTip(group: ReviewGameGroups.Group): String {
        val game = group.game.takeIf { it.state == ReviewGameFit.State.NOT_CHECKED }
        val why = when (game?.reason) {
            ReviewGameFit.Reason.OPEN -> tr("review.games.openTip")
            ReviewGameFit.Reason.SCORE_SET -> tr("review.games.scoreSetTip")
            else -> null
        }
        return listOfNotNull(why, tr("review.games.toggleTip")).joinToString(" ")
    }

    /** Opens or closes the game [number] (from 1), as a click on its header. For the tests. */
    internal fun toggleGameForTest(number: Int) {
        gameLayout?.groups?.firstOrNull { it.number == number }?.let(::toggleGame)
    }

    /**
     * The points that the user must look at: all points, but not the points of a game that fits (the user, 2026-12-30),
     * and [keep] (the point of now) in all cases.
     */
    private fun pointsToLookAt(keep: String? = null): List<PointV1> {
        val layout = gameLayout ?: return points
        return points.filter { it.id == keep || it.id in winnerChanged || layout.groupOf(it.id)?.done != true }
    }

    /** The ids of the point rows that the list shows, in list order. For the tests. */
    internal val shownPointIds: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? PointItem)?.row?.point?.id }

    private fun headTitle(item: GameHeadItem) =
        ReviewGameGroups.title(item.group, host.players::name, item.group.game.pointIds.lastOrNull()?.let { host.gameMarks()[it] })
    private fun headDetail(item: GameHeadItem) = ReviewGameGroups.detail(item.group, item.count, host.players::name)
    private fun headState(item: GameHeadItem) = ReviewGameGroups.stateText(item.group, item.fitsNow)
    private fun headText(item: GameHeadItem) = ReviewGameGroups.accessibleText(headTitle(item), headDetail(item), headState(item), item.open)

    /**
     * The games of the list ([ReviewGameGroups.layout]) from the points, their [winners] and the detection: only for an
     * Advanced result of the paid app, out of label mode, with rules that [ReviewGameFit] knows. Null: no groups.
     */
    private fun gameLayoutOf(winners: List<Outcome?>): ReviewGameGroups.Layout? {
        gameSureness = emptyMap()
        if (labelDir != null || points.isEmpty()) return null
        val rules = host.matchRules() ?: return null
        if (points.none { advancedRally(it.id) != null }) return null
        val seen = seenServes()
        val marks = host.serverMarks()
        val typed = host.scoreSetIds()
        val input = points.mapIndexed { index, point ->
            val detection = detections[point.id]
            val winner = when (winners[index]) {
                Outcome.P1 -> 1
                Outcome.P2 -> 2
                else -> null
            }
            // The manager (2026-12-30): a winner that the user selected with Q or E is the decision of the user, also with
            // no accept (R). The project does not record who set a winner, so a winner that is not the detected winner
            // is the user's. A new winner after moved bounds is the detected winner, so it is not the user's.
            val detected = detection?.takeIf { advancedRally(point.id) != null }?.let { AdvancedReview.detectedWinner(point, it) }
            ReviewGameFit.Point(
                id = point.id,
                winner = winner,
                decided = point.auto?.checked != false || (winner != null && winner != detected),
                p1Wins = detection?.takeIf { advancedRally(point.id) != null }?.let { ReviewGameFit.probability(point, it) },
                detectedServer = detection?.let { org.litvin.autodetect.DetectImport.serverPlayer(it.rally, it.swapped) },
                side = seen[point.id]?.side,
                userServer = marks[point.id],
                noPoint = winners[index] == Outcome.NONE,
                scoreSet = point.id in typed,
            )
        }
        // An Advanced result is never a doubles match (the run is off for doubles)
        val fit = ReviewGameFit.check(input, rules, doubles = false) ?: return null
        gameSureness = fit.sureness
        return ReviewGameGroups.layout(points.map { it.id }, fit.games)
    }

    /**
     * The "sure" value of the point [pointId] (the user, 2026-12-30): in a list grouped by games, the probability with
     * the score of the game, with the same limit ([AdvancedReview.NOT_SURE_BELOW]); else, or with no such value, the
     * value of the detection, as before.
     */
    private fun sureFor(pointId: String, rally: org.litvin.autodetect.DetectedRally): AdvancedReview.Sure? {
        val sure = gameSureness[pointId]?.takeIf { gameLayout != null && rally.winner != null }?.let { AdvancedReview.sureOf(it) }
            ?: AdvancedReview.sureOf(rally)
        // A winner that changed after new bounds is not sure, also with a high probability ([winnerChanged])
        return if (pointId in winnerChanged) (sure ?: AdvancedReview.Sure(0, true)).copy(notSure = true) else sure
    }

    /** The items of a grouped list: a header for each game, and the rows of [flat] of the open games. */
    private fun gameItems(flat: List<Item>, layout: ReviewGameGroups.Layout): List<Item> {
        val byGroup = layout.groups.associate { it.number to ArrayList<Item>() }
        val pending = ArrayList<Item>()
        flat.forEach { item ->
            if (item is PointItem) {
                val rows = byGroup[layout.groupOf(item.row.point.id)?.number] ?: return@forEach
                rows += pending
                pending.clear()
                rows += item
            } else {
                pending += item
            }
        }
        layout.groups.lastOrNull()?.let { byGroup[it.number]?.addAll(pending) }
        return layout.groups.flatMap { group ->
            val open = gameOpen.isOpen(group)
            val count = byGroup[group.number].orEmpty().count { it is PointItem }
            listOf(GameHeadItem(group, open, count, group.key in fitsNow)) +
                if (open) listOfNotNull(noteOf(group)) + byGroup[group.number].orEmpty() else emptyList()
        }
    }

    /** What a button of the message of a game does: play a point, or give a point a winner. */
    private sealed interface NoteAct {
        data class AcceptGame(val key: String) : NoteAct
    }

    /** The message under the header of a game to check (the user, 2026-12-30), with its buttons. */
    private data class GameNoteItem(
        val group: ReviewGameGroups.Group,
        val text: String,
        val buttons: List<ReviewGameGroups.NoteButton>,
        val acts: List<NoteAct>,
    ) : Item

    /**
     * The message of a game to check, or null. WINNER: where the score ends the game and where the server changes, and
     * the point to look at first. A new winner shows only when this one change makes the game fit (S5: right in 10 of
     * 12 games with one change, 7 of 16 with more), and the app changes a winner only after a click. MISSING: a point is
     * missing, or one of the two points beside the break is not a point.
     */
    private fun noteOf(group: ReviewGameGroups.Group): GameNoteItem? {
        if (group.done) {
            // The manager (2026-12-30): an open game that fits accepts its open points in one click
            val layout = gameLayout ?: return null
            if ((ReviewGameGroups.toAccept(layout, points, group) - winnerChanged).isEmpty()) return null
            return GameNoteItem(
                group, tr("review.games.fitsNote"),
                listOf(ReviewGameGroups.NoteButton(tr("review.games.acceptGame"), true)),
                listOf(NoteAct.AcceptGame(group.key)),
            )
        }
        return null
    }

    /**
     * The user (2026-12-30): the suspicious points of the games that do not fit, with the reason in one sentence. They
     * have the warning look of a row, in place of a message with buttons: [ReviewGameFit.Game.suspects]. WINNER: the point
     * that ReviewGameFit names, then the points with no winner or a low sureness. MISSING: the two points beside the break
     * (the possible points between them are rows to check already). A point that the user checked is not suspicious. The map is new after each count.
     */
    private fun suspectsOf(layout: ReviewGameGroups.Layout?, winners: List<Outcome?>): Map<String, Suspect> {
        layout ?: return emptyMap()
        val index = points.withIndex().associate { (i, point) -> point.id to i }
        val number = { id: String -> (index[id] ?: -1) + 1 }
        val result = LinkedHashMap<String, Suspect>()
        layout.groups.filter { it.game.state == ReviewGameFit.State.CHECK }.forEach { group ->
            val game = group.game
            val (ids, reason) = when (game.reason) {
                ReviewGameFit.Reason.WINNER -> {
                    val last = game.pointIds.lastOrNull() ?: return@forEach
                    val server = game.server?.let { host.players.name(it) } ?: tr("review.games.theServer")
                    val reason = game.scoreEndId?.let { end ->
                        tr("review.games.endsEarly", "end" to number(end), "name" to server, "last" to number(last))
                    } ?: if (game.open) {
                        // S5 (2026-12-30): the end of the last game is not known; a point with no winner is the reason
                        tr("review.games.openTip")
                    } else {
                        tr("review.games.notEnded", "last" to number(last), "name" to server)
                    }
                    val noWinner = layout.idsOf(group).filter { id -> index[id]?.let { winners[it] } == null }
                    // The manager (2026-12-30): the triangle only on the most probable faults (rule c of S5,
                    // ReviewGameFit.Game.probable). The others: "the winner is not sure".
                    val probable = game.probable.ifEmpty {
                        listOfNotNull(game.pointId) + noWinner + game.suspects.filter { id ->
                            gameSureness[id]?.let { it < PROBABLE_FAULT_BELOW } == true
                        }
                    }.toSet()
                    val changes = game.changes.associate { it.pointId to it.newWinner }
                    game.suspects.ifEmpty { listOfNotNull(game.pointId) + noWinner }.forEach { id ->
                        val change = changes[id]
                        val tip = when {
                            // The manager (2026-12-30): the changes lead to both players, so the last point decides the game
                            game.lastPointFirst && id == game.pointId -> tr("review.games.lastFirst") + " " + reason
                            // A point of a single change that makes the game fit: its sureness can be high
                            change != null -> {
                                val fits = tr("review.games.fitsIf", "name" to host.players.name(change))
                                if (id in probable) tr("review.games.probableTip", "reason" to "$fits $reason") else "$fits $reason"
                            }
                            else -> tr(if (id in probable) "review.games.probableTip" else "review.games.notSureTip", "reason" to reason)
                        }
                        if (index[id]?.let { points[it].auto?.checked } != true) result.putIfAbsent(id, Suspect(tip, id in probable))
                    }
                    return@forEach
                }
                ReviewGameFit.Reason.MISSING -> {
                    val before = game.beforeId ?: return@forEach
                    val after = game.afterId
                    val reason = if (after == null) {
                        tr("review.games.missingStart", "before" to number(before))
                    } else {
                        tr("review.games.missing", "after" to number(after), "before" to number(before))
                    }
                    // The two points beside the break have the background and the triangle
                    game.suspects.ifEmpty { listOfNotNull(after, before) } to reason
                }
                else -> return@forEach
            }
            ids.filter { id -> index[id]?.let { points[it].auto?.checked } != true }.forEach { result.putIfAbsent(it, Suspect(reason, true)) }
        }
        return result
    }

    /** A suspicious point: the [tip] of its row, and [probable]: a most probable fault, with the triangle. */
    private data class Suspect(val tip: String, val probable: Boolean)

    /**
     * The user (2026-12-30): "The game fits if Oksana won this point." for each point of [ReviewGameFit.Game.changes] in a
     * game that does not fit, and "The winner of the last point wins the game. Check this point first." for the last point
     * when the changes lead to both players. The user then presses Q or E as for each point.
     */
    private fun fitsIfText(pointId: String): String? {
        val game = gameLayout?.groupOf(pointId)?.game?.takeIf { it.state == ReviewGameFit.State.CHECK && it.reason == ReviewGameFit.Reason.WINNER }
            ?: return null
        if (points.firstOrNull { it.id == pointId }?.auto?.checked == true) return null
        if (game.lastPointFirst && game.pointId == pointId) return tr("review.games.lastFirst")
        val winner = game.changes.firstOrNull { it.pointId == pointId }?.newWinner
            ?: game.takeIf { it.pointId == pointId }?.newWinner ?: return null
        return tr("review.games.fitsIf", "name" to host.players.name(winner))
    }

    /** Runs the button [index] of the message [note]. */
    private fun runNote(note: GameNoteItem, index: Int) {
        when (val act = note.acts.getOrNull(index) ?: return) {
            is NoteAct.AcceptGame -> acceptGame(act.key)
        }
    }

    /**
     * "Accept all points of this game": the open points of the game that fits get the mark "accepted with its game"
     * ([AutoMarkV1.gameAccepted]); [AutoMarkV1.checked] stays false, because the user did not look at them. Ctrl+Z
     * removes the marks.
     */
    private fun acceptGame(key: String) {
        val layout = gameLayout ?: return
        val group = layout.groups.firstOrNull { it.key == key } ?: return
        val ids = host.setGameAccepted(ReviewGameGroups.toAccept(layout, points, group) - winnerChanged, true)
        if (ids.isEmpty()) return
        pushUndo(UndoStep.GameAccepted(ids))
        reload()
        say(tr("review.games.acceptedSay", "number" to group.number, "count" to ids.size))
    }

    /** The layout of the message [note] in the list. */
    private fun noteLayout(note: GameNoteItem): ReviewGameGroups.NoteLayout =
        ReviewGameGroups.noteLayout(note.text, note.buttons, rowWidth(), list::getFontMetrics)

    /** The message and the index of its button at [x], [y] of the list, or null. */
    private fun noteButtonAt(x: Int, y: Int): Pair<GameNoteItem, Int>? {
        val index = list.locationToIndex(java.awt.Point(x, y)).takeIf { it >= 0 } ?: return null
        val item = model.getElementAt(index) as? GameNoteItem ?: return null
        val cell = list.getCellBounds(index, index)?.takeIf { y >= it.y && y < it.y + it.height } ?: return null
        val button = noteLayout(item).buttons.indexOfFirst { it.contains(x - cell.x, y - cell.y) }.takeIf { it >= 0 } ?: return null
        return item to button
    }

    /**
     * The game with the key [key] started to fit while the user was in it: the review goes to the first open point of
     * the next game to check (after the end, from the start), and says why the game closed.
     */
    private fun nextGameToCheck(key: String) {
        val layout = gameLayout ?: return
        val from = layout.groups.indexOfFirst { it.key == key }
        if (from < 0) return
        val order = layout.groups.drop(from + 1) + layout.groups.take(from)
        val next = order.firstOrNull { it.game.state == ReviewGameFit.State.CHECK }
        val target = next?.let { group ->
            val ids = layout.idsOf(group)
            points.firstOrNull { it.id in ids && it.auto?.reviewed == false } ?: points.firstOrNull { it.id in ids }
        }
        target?.let { select(it.id, play = false) }
        say(tr("review.games.fitsSay", "number" to layout.groups[from].number))
    }

    /** The texts of the messages of the games to check, in list order. For the tests. */
    internal val gameNoteTexts: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? GameNoteItem)?.text }

    /** The texts of the buttons of the message of game [number]. For the tests. */
    internal fun gameNoteButtonsForTest(number: Int): List<String> =
        (0 until model.size).mapNotNull { model[it] as? GameNoteItem }.firstOrNull { it.group.number == number }?.buttons?.map { it.text }.orEmpty()

    /** Runs the button [index] of the message of game [number]. For the tests. */
    internal fun runGameNoteForTest(number: Int, index: Int) {
        (0 until model.size).mapNotNull { model[it] as? GameNoteItem }.firstOrNull { it.group.number == number }?.let { runNote(it, index) }
    }

    /** The list index of the header of the closed game of the selected point, or null. */
    private fun closedGameIndex(): Int? {
        if (selectedGap != null) return null
        val group = selectedId?.let { gameLayout?.groupOf(it) } ?: return null
        return (0 until model.size).firstOrNull { (model[it] as? GameHeadItem)?.takeIf { head -> !head.open }?.group?.key == group.key }
    }

    /** Opens the game of the point [id] when it is closed. True: it was closed. */
    private fun openGameOf(id: String): Boolean {
        val group = gameLayout?.groupOf(id) ?: return false
        if (gameOpen.isOpen(group)) return false
        gameOpen.set(group, true)
        return true
    }

    /** Opens the closed game of the selected row to check, when it has one. True: a game opened. */
    private fun openGameOfSelectedRow(): Boolean {
        val key = selectedGap ?: return false
        val layout = gameLayout ?: return false
        val starts = points.map { it.startMs.toLong() to it.id }
        val group = removedRows.firstOrNull { removedKey(it) == key }?.let { ReviewGameGroups.groupAt(it.pointStartMs.toLong(), starts, layout) }
            ?: gapRows.firstOrNull { it.key == key }?.let { points.getOrNull(it.afterIndex)?.id }?.let(layout::groupOf)
            ?: return false
        if (gameOpen.isOpen(group)) return false
        gameOpen.set(group, true)
        return true
    }

    /**
     * A click on a game header: opens or closes the game. The selection stays, and the header stays at its place on the
     * screen (the user, 2026-12-30); the rows open or close under it.
     */
    private fun toggleGame(group: ReviewGameGroups.Group) {
        gameOpen.set(group, !gameOpen.isOpen(group))
        reload(anchor = "game:${group.key}")
    }

    /** T: opens or closes the game of the selected point (the game headers with the keyboard). */
    internal fun toggleSelectedGame() {
        val id = selectedId ?: return
        val group = gameLayout?.groupOf(id) ?: return
        selectedGap = null
        toggleGame(group)
    }

    /** The game header at [x], [y] of the list, or null. */
    private fun headAt(x: Int, y: Int): ReviewGameGroups.Group? {
        val index = list.locationToIndex(java.awt.Point(x, y)).takeIf { it >= 0 } ?: return null
        val item = model.getElementAt(index) as? GameHeadItem ?: return null
        val cell = list.getCellBounds(index, index)?.takeIf { y >= it.y && y < it.y + it.height } ?: return null
        return item.group.takeIf { x >= cell.x }
    }

    /** The texts of the game rows of the list, in list order. For the tests. */
    internal val gameRowTexts: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? GameItem)?.mark?.let(::gameText) }

    /** The hover tips (the winners) of the point rows, in list order. For the tests. */
    internal val rowWinnerTips: List<String?>
        get() = (0 until model.size).mapNotNull { model[it] as? PointItem }.map { winnerTip(it.row) }

    /** A197 item 23: the serve sides of the point rows, in list order. For the tests. */
    internal val rowSides: List<ServeSide?>
        get() = (0 until model.size).mapNotNull { model[it] as? PointItem }.map { it.row.side }

    /** The games to check, with their numbers in the list. For the snapshot program. */
    internal val checkGamesForTest: List<Pair<Int, ReviewGameFit.Game>>
        get() = gameLayout?.groups.orEmpty().filter { it.game.state == ReviewGameFit.State.CHECK }.map { it.number to it.game }

    /** Sets the text beside the winner buttons. For the snapshot program (the longest texts). */
    internal fun setDetectedTextForTest(text: String) {
        detectedLabel.text = text
        advancedLine.revalidate()
    }

    /** The line over the winner buttons. For the snapshot program. */
    internal val advancedLinePanelForTest: java.awt.Container get() = advancedLine

    /** The ids of the suspicious point rows of the games that do not fit, in list order, and their reasons. For the tests. */
    internal val suspectRows: List<Pair<String, String>>
        get() = (0 until model.size).mapNotNull { (model[it] as? PointItem)?.row?.let { row -> row.suspect?.let { row.point.id to it } } }

    /** The ids of the suspicious point rows with the warning sign (the most probable faults), in list order. For the tests. */
    internal val probableRowIds: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? PointItem)?.row?.takeIf { row -> row.probable }?.point?.id }

    /** A197 item 20: the ids of the point rows with the game check warning, in list order. For the tests. */
    internal val gameWarningIds: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? PointItem)?.row?.takeIf { row -> row.midGame }?.point?.id }

    /** The ids of the point rows with the yellow star, in list order. For the tests. */
    internal val favoriteIds: List<String>
        get() = (0 until model.size).mapNotNull { (model[it] as? PointItem)?.row?.point?.takeIf { point -> point.favorite }?.id }

    /** Step 5, part 1: the "sure" values of the point rows, in list order. For the tests. */
    internal val rowSure: List<AdvancedReview.Sure?>
        get() = (0 until model.size).mapNotNull { model[it] as? PointItem }.map { it.row.sure }

    /** Step 5, part 1: the endings of the point rows that the list shows, in list order. For the tests. */
    internal val rowEndings: List<org.litvin.scoring.Ending?>
        get() = (0 until model.size).mapNotNull { model[it] as? PointItem }.map { it.row.ending }

    /** Step 5, part 1: the text of the count of the winners that are not sure, or null when it does not show. For the tests. */
    internal val notSureText: String? get() = notSureChip.text.takeIf { notSureChip.isVisible }

    /** The servers of the point rows (the color ring), in list order. For the tests. */
    internal val rowServers: List<Int?>
        get() = (0 until model.size).mapNotNull { (model[it] as? PointItem)?.row?.server }

    /** The text of a game row (the same row as the Points tab: [GameRowPaint]). */
    private fun gameText(mark: ReviewGameMarks.Mark): String = GameRowPaint.text(mark, host.players.name(mark.winner))

    /** [gapMs]: the gap to the point before it (null for the first point), as plain text. */
    private data class Row(
        val number: Int,
        val point: PointV1,
        val winner: Outcome?,
        val gapMs: Long? = null,
        val server: Int? = null,
        /** A197 item 20: the server changes inside the game of the score at this point. */
        val midGame: Boolean = false,
        /** A197 item 23: the serve side that the score expects, or null when the score before the point is not known. */
        val side: ServeSide? = null,
        /** The user (2026-12-17): the numbers of the points that this point overlaps. */
        val overlaps: List<Int> = emptyList(),
        /** Step 5, part 1: how sure the detection is of the winner of an open point of an Advanced result, or null. */
        val sure: AdvancedReview.Sure? = null,
        /** Step 5, part 1: the ending that the list shows ([AdvancedReview.listEnding]), or null. */
        val ending: org.litvin.scoring.Ending? = null,
        /** The user (2026-12-30): why the point is suspicious in a game that does not fit ([suspectsOf]), or null. */
        val suspect: String? = null,
        /** The manager (2026-12-30): a most probable fault of its game: the triangle too, not only the background. */
        val probable: Boolean = false,
        /** The manager (2026-12-30): in a game that does not fit, the bars keep their level, with no yellow color. */
        val calmBars: Boolean = false,
    ) {
        /** The row has the warning background: a server warning of the score, or a suspicious point of its game. */
        val warning: Boolean get() = midGame || suspect != null

        /** The row has the warning sign: a server warning, or a most probable fault of its game. */
        val sign: Boolean get() = midGame || probable
    }

    /**
     * A197 item 23: the serve side of the point at [index] from the project score (the user's winners, servers and
     * overrides). Null when a point before it in the same game of the score has no winner: the score before the point
     * is then not known. "No point" (W) is a choice of the user: the score stays, so it is known. The tie-break rule and the deciding point are those of [PointsScoring.serveSideOf].
     */
    private fun serveSide(points: List<PointV1>, winners: List<Outcome?>, places: Map<String, ReviewGameMarks.Place>, index: Int): ServeSide? {
        val game = places[points[index].id]?.game ?: return null
        val unknown = (0 until index).any { i -> places[points[i].id]?.game == game && winners[i] == null }
        return if (unknown) null else host.serveSideOf(points[index].id)
    }

    /**
     * The hover tip of a point row: the winner that the user set (here or in the Points tab), "No winner" when the user
     * chose it (W), else no tip (a Rough run gives no winners). The user (2026-12-15, "Review rows without the winner
     * name"): the row paints the winner only as the color bar at the left edge.
     */
    private fun winnerTip(row: Row): String? {
        val winner = when (row.winner) {
            Outcome.P1 -> tr("points.outcome.won.tooltip", "name" to host.players.name(1))
            Outcome.P2 -> tr("points.outcome.won.tooltip", "name" to host.players.name(2))
            Outcome.NONE -> tr("points.outcome.noWinner")
            null -> null
        }
        // Step 5, part 1: the ending, and a winner that the detection is not sure of
        val parts = listOfNotNull(
            row.suspect,
            winner,
            row.ending?.let(AdvancedReview::endingText),
            row.sure?.takeIf { it.notSure }?.let { tr("detect.review.notSure.tip") },
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    // A JPanel (not a plain JComponent) has an accessible context: the cards give their names to a screen reader
    private inner class RowRenderer : JPanel(null), ListCellRenderer<Item> {
        init {
            isOpaque = false
        }

        private var item: Item? = null
        private var selected = false

        override fun getListCellRendererComponent(list: JList<out Item>, value: Item, index: Int, isSelected: Boolean, cellHasFocus: Boolean): Component {
            item = value
            selected = isSelected
            // The card of a row to check has a name for a screen reader
            getAccessibleContext().accessibleName = if (value is GapItem || value is LabelRowItem || value is RemovedItem) cardOf(value).accessibleName else null
            // The winner of a point row is only a color bar; the hover tip says it in words
            toolTipText = (value as? PointItem)?.row?.let(::winnerTip)
            if (value is GameNoteItem) getAccessibleContext().accessibleName = value.text
            if (value is GameHeadItem) {
                getAccessibleContext().accessibleName = headText(value)
                // The manager (2026-12-30): the last game that the score cannot check says why
                toolTipText = headTip(value.group)
            }
            return this
        }

        override fun getPreferredSize(): Dimension = when (val current = item) {
            is GapItem, is LabelRowItem, is RemovedItem -> Dimension(1, cardLayout(current, false).height)
            is GameItem -> Dimension(1, GameRowPaint.height(current.mark))
            is GameHeadItem -> Dimension(1, ReviewGameGroups.HEIGHT)
            is GameNoteItem -> Dimension(1, noteLayout(current).height)
            else -> Dimension(1, ROW_HEIGHT)
        }

        override fun paintComponent(g: Graphics) {
            when (val current = item) {
                is PointItem -> paintPoint(g, current.row)
                is GapItem, is LabelRowItem, is RemovedItem -> cardOf(current).let { card ->
                    val layout = ReviewGapRows.layout(card, width, ReviewGapRows.Measure(list::getFontMetrics), selected)
                    ReviewGapRows.paint(g, card, layout, width, height, selected)
                }
                is GameItem -> GameRowPaint.paint(
                    g, current.mark, width, height, host.players.name(current.mark.winner), host.players.color(current.mark.winner),
                )
                is GameHeadItem -> ReviewGameGroups.paint(
                    g, current.group, width, height, current.open, headTitle(current), headDetail(current), headState(current), selected,
                )
                is GameNoteItem -> ReviewGameGroups.paintNote(g, current.buttons, noteLayout(current), width, height)
                null -> Unit
            }
        }

        /**
         * Step 5, part 1: how sure the detection is of the winner, as [AdvancedReview.MAX_BARS] bars from [x]: the bars of
         * the value are full, yellow when the winner is not sure (at least one bar, so that the yellow shows).
         */
        private fun paintSure(g2: java.awt.Graphics2D, sure: AdvancedReview.Sure, x: Int, lime: Boolean) {
            val on = when {
                lime && sure.notSure -> Palette.ON_LIME_GOLD
                lime -> Palette.ON_LIME
                sure.notSure -> Palette.YELLOW
                else -> Palette.FG_2
            }
            val off = if (lime) Palette.ON_LIME_MUTED else Palette.LINE_5
            AdvancedReview.paintBars(g2, sure, x, (height + AdvancedReview.BARS_HEIGHT) / 2, on, off)
        }

        /** The racket of the server on a disc in [color], centered at [SERVER_RING_X] + [SERVER_DISC] / 2. */
        private fun paintServer(g2: java.awt.Graphics2D, color: Color, midY: Int) {
            val x = SERVER_RING_X - (SERVER_DISC - 8) / 2
            val y = midY - SERVER_DISC / 2
            g2.color = color
            g2.fillOval(x, y, SERVER_DISC, SERVER_DISC)
            val icon = serverIcons.getOrPut(color) { UiKit.icon(Material2MZ.SPORTS_TENNIS, SERVER_RACKET, serverInk(color)) }
            icon.paintIcon(this, g2, x + (SERVER_DISC - icon.iconWidth) / 2, y + (SERVER_DISC - icon.iconHeight) / 2)
        }

        private val serverIcons = HashMap<Color, javax.swing.Icon>()

        /** The mark of a point over another point (the user, 2026-12-17). */
        private val overlapIcon by lazy { UiKit.icon(Material2AL.LAYERS, OVERLAP_ICON, Palette.RED_TEXT) }

        /** The star of a favorite, and the outline star of the row under the pointer: the look of the Points tab. */
        private val favoriteIcon by lazy { UiKit.icon(Material2MZ.STAR, STAR_ICON, Palette.YELLOW) }
        private val starIcon by lazy { UiKit.icon(Material2MZ.STAR_BORDER, STAR_ICON, Palette.FG_3) }
        private val warningStarIcon by lazy { UiKit.icon(Material2MZ.STAR_BORDER, STAR_ICON, Palette.WARNING_ROW_TEXT) }

        /** The stars and the overlap mark of the current row in lime ([paintPoint]). Icons keep their color: by theme. */
        private val limeIcons = HashMap<Pair<Color, org.kordamp.ikonli.Ikon>, javax.swing.Icon>()
        private fun limeIcon(ikon: org.kordamp.ikonli.Ikon, size: Int, color: Color) =
            limeIcons.getOrPut(Color(color.rgb, true) to ikon) { UiKit.icon(ikon, size, Color(color.rgb, true)) }

        /** A point row: the number, the start, the length, the winner, the gap before it, and the review state. */
        private fun paintPoint(g: Graphics, current: Row) {
            val point = current.point
            val g2 = UiKit.smooth(g)
            try {
                // The row of a point with a warning is dark yellow, also when it is selected (the user, 2026-12-27: the red
                // triangle was not very noticeable; before, the row was dark red)
                val warning = current.warning
                // The user (2026-12-27, look D of design/review-current-row): the current point is a full lime row with
                // dark text, also with a warning. No frame. The cards of the rows to check keep their look.
                val lime = selected
                val muted = when {
                    lime -> Palette.ON_LIME
                    warning -> Palette.WARNING_ROW_TEXT
                    else -> Palette.FG_3
                }
                g2.color = when {
                    lime -> Palette.LIME_FILL
                    warning -> Palette.WARNING_ROW
                    else -> Palette.PANEL
                }
                g2.fillRect(0, 0, width, height)
                g2.color = Palette.LINE
                g2.drawLine(0, height - 1, width, height - 1)
                g2.color = when (current.winner) {
                    Outcome.P1 -> host.players.color(1)
                    Outcome.P2 -> host.players.color(2)
                    else -> Palette.LINE_3
                }
                // The user (2026-12-15, "Review rows without the winner name"): the winner shows only as this bar, 2 times
                // wider than before; a name after the serve racket looked like the name of the server
                g2.fillRect(0, 0, WINNER_BAR, height - 1)
                val baseline = (height + g2.getFontMetrics(UiKit.font(13f)).ascent) / 2 - 2
                // The number and the start of the current row are bold: semibold when bold does not fit in the column
                fun strong(size: Float, text: String, room: Int) = if (!lime) UiKit.font(size) else
                    UiKit.font(size, UiKit.Weight.BOLD).takeIf { g2.getFontMetrics(it).stringWidth(text) <= room }
                        ?: UiKit.font(size, UiKit.Weight.SEMIBOLD)
                val number = current.number.toString()
                g2.font = strong(12f, number, START_X - 14 - 4)
                g2.color = if (lime) Palette.ON_LIME else muted
                g2.drawString(number, 14, baseline)
                // S2 (option B): whole seconds in the list; the tenths are in the bar and in the title of the point
                val start = Timecode.format(point.startMs.toLong()).substringBeforeLast('.')
                g2.font = strong(13f, start, LENGTH_X - START_X - 4)
                g2.color = if (lime) Palette.ON_LIME else Palette.FG
                g2.drawString(start, START_X, baseline)
                g2.font = UiKit.font(12f)
                g2.color = if (lime) Palette.ON_LIME else Palette.FG_2
                g2.drawString(wholeSeconds(point.endMs - point.startMs), LENGTH_X, baseline)
                // A197 item 19: the server of the project score. Item 30: a racket (the icon of the serve button) on a
                // disc in the server color, not a ring, because a ring looks like a winner mark.
                current.server?.let { server -> paintServer(g2, host.players.color(server), height / 2) }
                // No winner name: the warning sign and the serve side come right after the serve racket
                var markX = WHO_X
                if (current.sign) {
                    if (lime) {
                        WarningSign.paint(g2, markX.toDouble(), height / 2.0, Palette.ON_LIME_GOLD, Palette.ON_LIME_GOLD_INK)
                    } else {
                        WarningSign.paint(g2, markX.toDouble(), height / 2.0, Palette.YELLOW, Palette.ON_LIGHT)
                    }
                    markX += WarningSign.WIDTH + SIGN_GAP
                }
                // A197 item 23: the serve side that the score expects, small and muted, after the serve racket
                current.side?.let { side ->
                    g2.font = UiKit.font(11f)
                    g2.color = muted
                    g2.drawString(side.listLabel, markX, baseline)
                    markX += g2.fontMetrics.stringWidth(side.listLabel) + SIGN_GAP
                }
                // Step 5, part 1: the left edge of the gap (or overlap) text at the right; the advanced marks stay left of it
                val rightLeft = if (current.overlaps.isNotEmpty()) {
                    val text = current.overlaps.joinToString(", ")
                    width - GAP_RIGHT - g2.getFontMetrics(UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)).stringWidth(text) - OVERLAP_ICON - 3
                } else {
                    width - GAP_RIGHT - (current.gapMs?.let { g2.getFontMetrics(UiKit.font(11.5f)).stringWidth(ReviewGaps.text(it)) } ?: 0)
                }
                var advancedRight = rightLeft - SIGN_GAP
                current.sure?.let { sure ->
                    advancedRight -= AdvancedReview.BARS_WIDTH
                    paintSure(g2, if (current.calmBars) sure.copy(notSure = false) else sure, advancedRight, lime)
                    advancedRight -= SIGN_GAP
                }
                // The ending of a checked point, only when it fits in full; the hover tip always has it
                current.ending?.let(AdvancedReview::endingText)?.let { text ->
                    g2.font = UiKit.font(11f, UiKit.Weight.SEMIBOLD)
                    if (markX + g2.fontMetrics.stringWidth(text) <= advancedRight) {
                        g2.color = if (lime) Palette.ON_LIME else Palette.FG_2
                        g2.drawString(text, markX, baseline)
                    }
                }
                // The user (2026-12-17): a point over another point shows that point in red, in place of the gap: a layers
                // icon and the number. A text was too long for the column and went over the serve side (ru).
                if (current.overlaps.isNotEmpty()) {
                    val text = current.overlaps.joinToString(", ")
                    g2.font = UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)
                    g2.color = if (lime) Palette.ON_LIME_RED else Palette.RED_TEXT
                    val textX = width - GAP_RIGHT - g2.fontMetrics.stringWidth(text)
                    g2.drawString(text, textX, baseline)
                    val icon = if (lime) limeIcon(Material2AL.LAYERS, OVERLAP_ICON, Palette.ON_LIME_RED) else overlapIcon
                    icon.paintIcon(this, g2, textX - icon.iconWidth - 3, (height - icon.iconHeight) / 2)
                } else {
                    current.gapMs?.let { gap ->
                        val text = ReviewGaps.text(gap)
                        g2.font = UiKit.font(11.5f)
                        g2.color = muted
                        g2.drawString(text, width - GAP_RIGHT - g2.fontMetrics.stringWidth(text), baseline)
                    }
                }
                // The star of a favorite always shows; the outline star shows only in the row under the pointer
                val star = when {
                    lime && point.favorite -> limeIcon(Material2MZ.STAR, STAR_ICON, Palette.ON_LIME_GOLD)
                    lime -> limeIcon(Material2MZ.STAR_BORDER, STAR_ICON, Palette.ON_LIME_MUTED).takeIf { point.id == hoveredId }
                    point.favorite -> favoriteIcon
                    else -> (if (warning) warningStarIcon else starIcon).takeIf { point.id == hoveredId }
                }
                star?.paintIcon(this, g2, width - STAR_RIGHT + (STAR_WIDTH - star.iconWidth) / 2, (height - star.iconHeight) / 2)
                // The state: a dot for a clip to review, a check mark for a reviewed automatic clip.
                val mark = point.auto
                val x = width - STATE_RIGHT
                val y = height / 2
                if (mark != null && !mark.reviewed) {
                    g2.color = if (lime) Palette.ON_LIME_BLUE else Palette.BLUE
                    g2.fillOval(x, y - 4, 8, 8)
                } else if (mark != null) {
                    g2.color = if (lime) Palette.ON_LIME_GREEN else Palette.GREEN
                    g2.stroke = java.awt.BasicStroke(1.8f)
                    g2.drawPolyline(intArrayOf(x - 1, x + 3, x + 9), intArrayOf(y, y + 4, y - 4), 3)
                }
            } finally {
                g2.dispose()
            }
        }
    }

    internal companion object {
        /**
         * The manager (2026-12-30, rule c of S5): under this game sureness a suspicious point is a most probable fault
         * (the warning sign). Above it, up to [AdvancedReview.NOT_SURE_BELOW], the row has only the background.
         */
        private const val PROBABLE_FAULT_BELOW = 0.5

        /**
         * The point that R plays after [currentId] (the user, 2026-12-27): the next point of [points] (time order), also a
         * reviewed one. The possible points and the removed clips are rows, not points, so R does not stop there. After
         * the last point: the first point that is not reviewed, or null (all done).
         */
        internal fun nextAfterAccept(points: List<PointV1>, currentId: String): PointV1? {
            val index = points.indexOfFirst { it.id == currentId }
            if (index >= 0) points.getOrNull(index + 1)?.let { return it }
            return points.firstOrNull { it.auto?.reviewed == false }
        }

        /**
         * The side panel is not narrower than this. The buttons, the head and the warning card fit from 332 px in all
         * 11 languages (ReviewOptionBSnapshotMain -Dreview.minSide=true, 2026-12-18); the HTML texts have widths for
         * this width. Before the user's change of 2026-12-18 the side was 372 px (340 px in a narrow tab).
         */
        const val SIDE_MIN_WIDTH = 340

        /** The review hint "Hide the list" shows when the video column is narrower than this (a small window). */
        const val SMALL_VIDEO_WIDTH = 720

        /** The hints of the rows of the list, in the order of the queue. */
        private val ROW_HINTS = listOf(HintId.REVIEW_CANDIDATE, HintId.REVIEW_REMOVED, HintId.REVIEW_GAP, HintId.REVIEW_WARNING)

        /** The kept mark of a collapsed list, with the other kept choices of the review ([ReviewPoints.overlayLayers]). */
        const val SIDE_COLLAPSED = "review-side-collapsed"

        /** Step 5, part 5: the rows of the note field. */
        const val NOTE_ROWS = 2

        /** Step 5, part 3: the kept choice "the court image is hidden" (C). */
        const val COURT_HIDDEN = "review-court-hidden"

        /** The kept choice "the ball is hidden" (B, the user, 2026-12-30). */
        const val BALL_HIDDEN = "review-ball-hidden"

        const val DOCK_GAP = 8

        /** The space between the row of the dock and the note under it. */
        const val DOCK_NOTE_GAP = 5

        /** The user (2026-12-18): a review lower than this has the lower track of the bounds bar. */
        const val LOW_TRACK_BELOW = 1100

        /** The width of the list before the first layout ([rowWidth]). */
        const val SIDE_WIDTH = SIDE_MIN_WIDTH

        /** The least space between the serve side and the gap of a row, and between the column names. */
        const val SIDE_TO_GAP = 8
        const val OVERLAP_ICON = 14

        /**
         * The width that the widest row of the list and the column names need, in the app language and the fonts of
         * the system: the warning sign, the longest serve side, and the gap ("+999 s") or the overlap ("38, 39").
         */
        fun listNeed(): Int {
            val side = ServeSide.entries.maxOf { UiKit.textWidth(it.listLabel, UiKit.font(11f)) }
            val gap = UiKit.textWidth(ReviewGaps.text(999_000), UiKit.font(11.5f))
            val overlap = UiKit.textWidth("38, 39", UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)) + OVERLAP_ICON + 3
            val row = WHO_X + WarningSign.WIDTH + SIGN_GAP + side + SIDE_TO_GAP + maxOf(gap, overlap) + GAP_RIGHT
            val names = UiKit.font(11f, UiKit.Weight.SEMIBOLD)
            val columns = SERVER_RING_X - (SERVER_DISC - 8) / 2 + UiKit.textWidth(tr("detect.review.col.serve"), names) +
                SIDE_TO_GAP + UiKit.textWidth(tr("detect.review.col.gap"), names) + GAP_RIGHT
            return kotlin.math.ceil(maxOf(row, columns)).toInt()
        }

        const val ROW_HEIGHT = 32

        /** The manager (2026-12-18): the list keeps at least this many rows in a low window ([SideActions.compact]). */
        const val MIN_LIST_ROWS = 5
        const val COLUMN_NAMES_HEIGHT = 26
        const val START_X = 40
        const val LENGTH_X = 104
        const val WHO_X = 176
        const val WINNER_BAR = 8
        const val SERVER_RING_X = 158
        const val SERVER_DISC = 14
        const val SERVER_RACKET = 11

        /** The space between the warning sign ([WarningSign]) and the serve side. */
        const val SIGN_GAP = 6
        const val WARNING_ARC = 10

        /**
         * The gap text of a row ends this far from the right edge, before the star and the state mark. The star has
         * [STAR_WIDTH] px from [STAR_RIGHT]. The state mark starts [STATE_RIGHT] px from the right edge. The user
         * (2026-12-18): less empty space, so the list can be narrower. The check mark ends 8 px from the right edge.
         */
        const val GAP_RIGHT = 39
        const val STAR_RIGHT = 37
        const val STAR_WIDTH = 18
        const val STAR_ICON = 15
        const val STATE_RIGHT = 17
        const val STEP_MS = 1_000L
        const val LONG_STEP_MS = 5_000L

        /** The bounds bar shows this time before and after the selected clip. */
        const val WINDOW_PAD_MS = 8_000L
        const val END_NEAR_MS = 250L
    }
}

/**
 * The racket color on the server disc of the release review list (A197 item 30): white or the dark text color, the one
 * with more contrast on [fill].
 */
internal fun serverInk(fill: Color): Color =
    if (org.litvin.ui.tabs.points.ui.ScoringUi.contrast(Palette.PURE_WHITE, fill) >= org.litvin.ui.tabs.points.ui.ScoringUi.contrast(Palette.ON_LIGHT, fill)) {
        Palette.PURE_WHITE
    } else {
        Palette.ON_LIGHT
    }

/** [tr] with {undo}: the undo key of the platform (Ctrl+Z, or ⌘Z on macOS) in the texts that name it. */
internal fun trUndo(key: String, vararg args: Pair<String, Any?>): String = tr(key, *args, "undo" to AppShortcuts.UNDO.display)
