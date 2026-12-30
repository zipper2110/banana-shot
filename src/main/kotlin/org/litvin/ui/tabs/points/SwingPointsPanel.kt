package org.litvin.ui.tabs.points

import org.litvin.points.reviewed
import org.litvin.projects.ProjectSource
import org.litvin.media.SourceVideo
import org.litvin.ui.commons.ErrorTexts
import org.litvin.ui.commons.SharedPlayhead
import org.litvin.GeometryViewportPanel
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.DisabledAnalytics
import org.litvin.SessionSettings
import org.litvin.projects.ManifestIO
import org.litvin.adjustments.AdjustmentsStore
import org.litvin.adjustments.AdjustmentsSession
import org.litvin.adjustments.TrimRange
import org.litvin.points.CommentAnimation
import org.litvin.points.CommentPosition
import org.litvin.points.CommentStyle
import org.litvin.points.CommentV1
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.points.Replays
import org.litvin.points.components.CommentDispatcher
import org.litvin.points.components.CommentPatch as DispatcherCommentPatch
import org.litvin.points.components.CommentState
import org.litvin.points.components.PointsDispatcher
import org.litvin.export.comments.CommentAnimations
import org.litvin.export.preview.ReplayDirector
import org.litvin.export.comments.CommentAss
import org.litvin.export.comments.CommentClock
import org.litvin.export.comments.CommentPreview
import org.litvin.media.PlayerStatus
import org.litvin.media.VideoOverlay
import org.litvin.media.relativeSeekDeltaMs
import org.litvin.media.mpv.MpvSwingMediaPlayerAdapter
import org.litvin.media.SwingMediaPlayer
import org.litvin.ui.commons.ClickListener
import org.litvin.ui.commons.CommentDialog
import org.litvin.ui.commons.CommentInput
import org.litvin.ui.commons.CommentLook
import org.litvin.ui.commons.CommentStyleDefaults
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.AppShortcuts
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.SwingUserDialogService
import org.litvin.ui.commons.UserDialogService
import org.litvin.ui.commons.VideoFrameLoader
import org.litvin.ui.commons.VideoFrameRequest
import org.litvin.ui.tabs.points.ui.SwingTimelineComponent
import org.litvin.ui.tabs.points.ui.TimelineMarks
import org.litvin.ui.tabs.points.ui.TimelineFile
import org.litvin.ui.tabs.points.components.Keybindings
import org.litvin.ui.tabs.points.replay.FramePick
import org.litvin.ui.tabs.points.components.PointsKeyActions
import org.litvin.ui.tabs.points.ui.EventsHeader
import org.litvin.ui.tabs.points.ui.PointStartButton
import org.litvin.ui.tabs.points.ui.PlaybackBar
import org.litvin.ui.tabs.points.ui.PointsTableView
import java.awt.*
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.*
import kotlin.math.abs
import kotlin.math.max
import org.litvin.projects.ProjectVideoLanguage
import org.litvin.i18n.tr
import org.litvin.ui.tabs.points.detect.isWeak
import org.litvin.shared.util.Timecode

/**
 * Swing Points editor panel. The layout comes from design/points-redesign/final.html:
 * - the video with the playback bar under it on the left,
 * - the side column on the right: the "Mark a point" panel, the counts and the points table,
 * - the timeline with its label column along the full width at the bottom.
 *
 * Behavior:
 * - EDL interactions via PointsDispatcher: Start(C)/End(V) auto-create, delete, edit in a dialog
 * - Keyboard mappings: Space, C, V, A, Delete, Left/Right, Shift+Left/Right, and Up/Down for the speed
 * - Autosave of the EDL (edl.json) with a 300 ms debounce
 */
class SwingPointsPanel internal constructor(
    private val player: SwingMediaPlayer,
    private val adjustments: AdjustmentsSession,
    autosaveExecutor: ExecutorService,
    private val dialogs: UserDialogService,
    private val hints: HintController = HintController.NONE,
    private val analytics: Analytics = DisabledAnalytics,
    private val commentStyles: CommentStyleDefaults = CommentStyleDefaults.inMemory(),
    // The scoreboard style defaults and the app credit request of the scoring.
    styleDefaults: ScoreboardStyleDefaults = ScoreboardStyleDefaults.NONE,
    appCreditRequest: AppCreditRequest = AppCreditRequest.NONE,
    /** The popup of the first project of an experimental sport, for example table tennis. */
    experimentalSportNotice: ExperimentalSportNotice = ExperimentalSportNotice.NONE,
    // Creates the player of the replay editor (B-50). The editor closes it.
    private val replayPlayers: () -> SwingMediaPlayer = { MpvSwingMediaPlayerAdapter() },
    // The default scoring mode of new projects (B-68).
    modeDefaults: ScoringModeDefaults = ScoringModeDefaults.NONE,
    // The automatic point detection, or null on a PC with no lab (docs/auto-analysis/app-integration.md).
    private val detect: org.litvin.ui.tabs.points.detect.DetectSetup? = null,
    /** Opens the feedback window with a start text: the "Send feedback" link of the detection wizard (the preview note). */
    private val openFeedback: (message: String) -> Unit = {},
    /** A detection review closed, with the count of points that the user accepted in it (the rating request). */
    private val onDetectReviewEnded: (looked: Int) -> Unit = {},
    /** The last video position of the project, which this tab shares with the Colors & Transform tab. */
    private val sharedPlayhead: SharedPlayhead = SharedPlayhead(),
) : JPanel(BorderLayout()), AutoCloseable {

    constructor() : this(
        MpvSwingMediaPlayerAdapter(),
        AdjustmentsStore.legacySession(),
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "points-autosave") },
        SwingUserDialogService(),
    )

    // Geometry viewport wrapper for the video component
    private var geometryViewport: GeometryViewportPanel

    // Media
    private val closed = AtomicBoolean(false)
    private var unsubscribeAdjustments: (() -> Unit)? = null

    // Deferred media loading
    private var pendingMediaFile: File? = null

    /** The video files of a project of several files (B-49), for the timeline. Empty for one file. */
    private var timelineFiles: List<TimelineFile> = emptyList()

    /** A197 item 29: the source video of the open project (one file or the EDL of several files), or null. */
    private var mediaSource: SourceVideo? = null
    private var isMediaLoaded: Boolean = false
    private var loadErrorShown: Boolean = false

    // EDL Dispatcher
    private val dispatcher = PointsDispatcher()
    private val commentDispatcher = CommentDispatcher()

    // The comments on the video at the playhead
    private val commentPreview = CommentPreview()

    // Plays the replays of the points after their ends (B-50)
    private val replays = ReplayDirector { FramePick.frameMs(player.frameRate() ?: FramePick.FALLBACK_FPS) }
    private var replayShown = false

    /** Ends the still frame of a replay (decision 22) after its time. */
    private val replayHold = javax.swing.Timer(0) { endReplayHold() }.apply { isRepeats = false }

    // The comments of the replay that plays now (decision 24). During a still frame, the ticker shows their changes.
    private val replayCommentClock = ReplayCommentClock()
    private var replayCommentsShown: List<CommentV1> = emptyList()
    private var pointCommentsHidden = false
    private val replayCommentTicker = javax.swing.Timer(REPLAY_COMMENT_TICK_MS) {
        if (!replays.isHolding) (it.source as javax.swing.Timer).stop()
        if (updateReplayComments(player.currentTimeMs()) || commentFramesChanged()) refreshOverlay()
    }

    /** The replay badge text over the video, or null when the video shows no badge. */
    private var badgeShown: String? = null

    // The open replay editor, or null. While it is open, it uses the video, and this player shows a note.
    private var replayEditor: org.litvin.ui.tabs.points.replay.ReplayEditorWindow? = null
    private val videoCards = java.awt.CardLayout()

    /** The note in place of the video while another window uses the video. */
    private val busyNote = javax.swing.JLabel().apply {
        font = org.litvin.ui.commons.UiKit.font(14f)
        foreground = Palette.FG_2
    }
    private val videoArea = JPanel(videoCards)

    // The comment that the comment dialog shows on the video before Save, or null when no dialog is open.
    private var dialogComment: CommentV1? = null

    // The source time of the comments on the video, and the animation states that the video shows now.
    private var commentTimeMs = 0L
    private var commentFramesShown: List<CommentAnimations.Frame> = emptyList()

    // Drags a comment on the video (B-51)
    private val commentDrag = CommentDragController(
        player = player,
        enabled = { isMediaLoaded },
        shownComments = { visiblePointComments() },
        onPreview = { refreshOverlay() },
        onChanged = { id, position, sizePercent, rotationDeg -> placeComment(id, position, sizePercent, rotationDeg) },
        onClicked = { id -> scrollToEvent("comment:$id") },
    )

    // Current project manifest path (projectDir derived from it)
    private var manifestPath: String? = null
    private var projectDir: String? = null

    /**
     * What the automatic detection needs from this tab. This declaration must be before the side column,
     * because the side column uses it when the panel is made.
     */
    private val detectHost = object : org.litvin.ui.tabs.points.detect.DetectHost {
        override val projectDir: File? get() = this@SwingPointsPanel.projectDir?.let(::File)

        override val hints: HintController get() = this@SwingPointsPanel.hints

        // A match of several files has no single video file (B-49).
        override val video: File? get() = pendingMediaFile?.takeIf { timelineFiles.size <= 1 }

        // A197 item 29: the release runner reads a match of several files too, with the places of the files on the timeline
        override val detectVideo: org.litvin.autodetect.DetectVideo?
            get() {
                val source = mediaSource?.takeIf { it.isJoined } ?: return video?.let { org.litvin.autodetect.DetectVideo.of(it) }
                return org.litvin.autodetect.DetectVideo(
                    source.parts.map { org.litvin.autodetect.DetectVideo.Part(File(it.path), it.offsetMs, it.durationMs) },
                )
            }

        override val videoSeconds: Double? get() = player.totalDurationMs().takeIf { it > 0 }?.let { it / 1000.0 }

        override val trimRangeMs: LongRange? get() = trimRange()?.let { it.startMs..it.endMs }

        override val advancedScoring: Boolean get() = scoring.isAdvanced

        override val players get() = scoring.scorePlayers

        override val playersScore: org.litvin.ui.tabs.points.detect.PlayersScore
            get() = scoring.scorePlayers.let {
                org.litvin.ui.tabs.points.detect.PlayersScore(it.p1Name, it.p2Name, it.p1Color, it.p2Color, scoring.finalScore)
            }

        override val matchRules get() = scoring.matchRules

        override val sport get() = scoring.sport

        override val canDetect: Boolean get() = this@SwingPointsPanel.canDetect

        override fun savePlayersScore(value: org.litvin.ui.tabs.points.detect.PlayersScore) =
            scoring.savePlayersScore(value.p1Name, value.p2Name, value.p1Color, value.p2Color, value.finalScore)

        override fun autoPoints(): List<PointV1> = dispatcher.getCompletedPoints().filter { it.auto != null }.sortedBy { it.startMs }

        override fun openReview() = openDetectReview()

        override fun openRangeVideo() = openDetectRangeVideo()

        override fun openFeedback(message: String) = this@SwingPointsPanel.openFeedback(message)

        override fun applyMatchRange(range: TrimRange, durationMs: Long) = applyDetectRange(range, durationMs)

        // The user (2026-12-10, "Erase and start over"): all points go, also the user's. The points list, the Detect
        // points button and the review follow at once (onPointsChanged), and the autosave writes the project.
        override fun eraseAllPoints() {
            detectLab?.erased()
            dispatcher.clearAll()
            setSelectedVisual(-1)
        }

        override fun importResult(
            resultFile: File,
            settings: org.litvin.autodetect.DetectSettings,
            swapped: Boolean,
            rangeMs: LongRange?,
            lookSwaps: List<Boolean>?,
        ): org.litvin.autodetect.ImportPlan? {
            val dir = this@SwingPointsPanel.projectDir ?: return null
            // The import changes the project files, so the files must have all changes of the tab first.
            autosave.flush()
            return try {
                val plan = org.litvin.autodetect.DetectImport.apply(File(dir), resultFile, settings, swapped, rangeMs, lookSwaps)
                loadEdl(EdlIO.readForProjectDir(dir))
                scoring.load(dir, ProjectVideoLanguage.read(manifestPath))
                plan
            } catch (t: Throwable) {
                dialogs.showError(this@SwingPointsPanel, ErrorTexts.of(t), tr("points.error.refresh"))
                null
            }
        }
    }


    // The review window of the automatic points. While it is open, it uses the video, as the replay editor does.
    private var detectReview: org.litvin.ui.tabs.points.detect.ReviewView? = null

    /**
     * S6 (the user, 2026-12-15): the Detect tab of the release, with the wizard and the review, or null (no detection,
     * or the lab with its own windows). The app puts it into the sidebar above this tab.
     */
    internal val detectTab: org.litvin.ui.tabs.points.detect.DetectTab? by lazy {
        detect?.tab(detectHost) { selectId -> openDetectReview(selectId) }?.also { it.analytics = analytics }
    }

    /** The app shows the Detect tab ("Detect points", "Create and detect points"). */
    var onShowDetect: () -> Unit = {}

    /** What the review window changes in the project. */
    /** A195: the release view of the detection (Basic Rough only, no winners): [org.litvin.ui.tabs.points.detect.DetectSetup.roughOnly]. */
    private val detectRough: Boolean get() = detect?.roughOnly == true

    /** The clips of the Points tab for the review windows (A197: the release part of the review host). */
    private val reviewPoints = object : org.litvin.ui.tabs.points.detect.ReviewPoints {
        override val players get() = scoring.scorePlayers

        override fun points(): List<PointV1> = dispatcher.getCompletedPoints().sortedWith(compareBy({ it.startMs }, { it.endMs }))

        override val matchRangeMs: LongRange? get() = trimRange()?.let { it.startMs..it.endMs }

        override fun winnerOf(pointId: String) = scoring.winnerOf(pointId)

        override fun winnerSet(pointId: String) = scoring.outcomeSet(pointId)

        // A197 item 17: the markup of the lab review (the point bar controls of this tab) for the release review
        private var reviewRenderer: org.litvin.ui.tabs.points.detect.ReviewRenderer? = null

        override fun markup(onScoreChanged: () -> Unit): org.litvin.ui.tabs.points.detect.ReviewMarkup? {
            if (!scoring.canRecordWinners) return null
            val markup = org.litvin.ui.tabs.points.detect.ReviewMarkup(scoring.reviewScoring { scoring.setPoints(dispatcher.getCompletedPoints()) })
            val renderer = org.litvin.ui.tabs.points.detect.ReviewRenderer {
                markup.render()
                onScoreChanged()
            }
            reviewRenderer = renderer
            scoring.reviewShown(renderer)
            return markup
        }

        override fun markupClosed(markup: org.litvin.ui.tabs.points.detect.ReviewMarkup) {
            reviewRenderer?.let(scoring::reviewClosed)
            reviewRenderer = null
        }

        override fun switchServer(pointId: String) {
            scoring.setPoints(dispatcher.getCompletedPoints())
            scoring.switchServerOf(pointId)
        }

        override fun toggleFavorite(pointId: String) = changeFavorite(pointId)

        override fun setServer(pointId: String, player: Int) {
            scoring.setPoints(dispatcher.getCompletedPoints())
            scoring.setServerOf(pointId, player)
        }

        // A197 item 19: the game rows and the server rings of the release review come from the project score
        override fun gameMarks() = scoring.gameMarks()

        override fun serverOf(pointId: String) = scoring.serverOf(pointId)

        override fun hasServerMark() = scoring.serverMarkIds().isNotEmpty()

        override fun serverMarks() = scoring.serverMarkIds().mapNotNull { id -> scoring.serverOf(id)?.let { id to it } }.toMap()

        override fun scoreSetIds() = scoring.scoreSetIds()

        override fun gamePlaces() = scoring.gamePlaces()

        override fun serveSideOf(pointId: String) = scoring.serveSideOf(pointId)

        override fun matchRules() = scoring.matchRules

        override fun scoreboardAt(timeMs: Long) = scoring.scoreboardAt(timeMs)

        override val watermark get() = scoring.watermark

        override fun setBounds(pointId: String, startMs: Long, endMs: Long): Boolean {
            val label = dispatcher.getCompletedPoints().firstOrNull { it.id == pointId }?.label
            // The user (2026-12-17): the review can save a point over another point
            val done = dispatcher.updatePoint(pointId, startMs, endMs, label, allowOverlap = true)
            dispatcher.consumeUserMessage()
            return done
        }

        override fun deletePoint(pointId: String) {
            if (dispatcher.deletePoint(pointId)) analytics.record(AnalyticsEvent.PointDeleted)
        }

        override fun declinePoint(pointId: String) = declinePoint(pointId, null)

        override fun declinePoint(pointId: String, reason: String?) {
            val point = dispatcher.getCompletedPoints().firstOrNull { it.id == pointId } ?: return
            // A197 item 25: the release writes the same record of the deleted point as the lab (local, for the statistics)
            val lab = detectLab
            if (lab != null) lab.pointDeclined(point) else projectDir?.let { DeclinedRecord.declined(File(it), point, reason) }
            scoring.setPoints(dispatcher.getCompletedPoints())
            scoring.moveServerMarkFrom(pointId)
            deletePoint(pointId)
        }

        override fun restorePoint(point: PointV1, winner: org.litvin.scoring.Outcome): Boolean {
            if (!dispatcher.restorePoint(point)) return false
            val lab = detectLab
            if (lab != null) lab.pointRestored(point.id) else projectDir?.let { DeclinedRecord.restored(File(it), point.id) }
            scoring.setPoints(dispatcher.getCompletedPoints())
            if (scoring.winnerOf(point.id) != winner) scoring.setWinner(point.id, winner)
            return true
        }

        override fun addPoint(startMs: Long, endMs: Long): String? {
            val before = dispatcher.getCompletedPoints().map { it.id }.toSet()
            dispatcher.clearPending()
            dispatcher.onPointStart(startMs)
            val added = dispatcher.onPointEnd(endMs)
            dispatcher.clearPending()
            dispatcher.consumeUserMessage()
            return if (added) dispatcher.getCompletedPoints().firstOrNull { it.id !in before }?.id else null
        }

        override fun markChecked(pointIds: Collection<String>) {
            dispatcher.markChecked(pointIds)
            reviewLooked += pointIds.size
        }

        // Step 5 of the advanced plan: the notes of the lab tools, and "Swap players" of the review, as in the lab review
        override fun noteOf(pointId: String) = detectLab?.noteOf(pointId).orEmpty()

        override fun setNote(pointId: String, text: String) {
            detectLab?.setNote(pointId, text)
        }

        override fun setGameAccepted(pointIds: Collection<String>, accepted: Boolean) = dispatcher.setGameAccepted(pointIds, accepted)

        override fun setDetectedWinner(pointId: String, winner: org.litvin.scoring.Outcome, percent: Int?) {
            scoring.setPoints(dispatcher.getCompletedPoints())
            scoring.setDetectedWinner(pointId, winner)
            dispatcher.setWinnerPercent(pointId, percent)
        }

        override fun swapPlayers(pointIds: Set<String>, nearFallback: Map<String, Int>) {
            scoring.setPoints(dispatcher.getCompletedPoints())
            scoring.swapWinners(pointIds)
            dispatcher.swapNearPlayers(pointIds, nearFallback)
        }

        override fun warnings() = detectWarnings

        override fun overlayLayers() = detect?.prefs?.loadOverlayLayers() ?: emptySet()

        override fun setOverlayLayers(layers: Set<String>) {
            detect?.prefs?.saveOverlayLayers(layers)
        }
    }

    /** The lab parts of the detection (the lab review, the lab records), or null in the release (A197). */
    private val detectLab: DetectPanelLab? by lazy {
        detect?.panelLab(reviewPoints, dispatcher, scoring) { projectDir?.let(::File) }
    }

    private var detectWarnings: List<String> = emptyList()

    // UI controls
    private var playbackBar: PlaybackBar
    private var markPanel: PointStartButton
    private val eventsHeader = EventsHeader()

    /**
     * The dialog for a detection review that is not complete (the author, 2026-12-18). It shows when the tab opens,
     * once for each open of the project: [reviewIncompleteAsked] is true after it showed. Such a project opens on the
     * Detect tab ([opensOnDetect]), so the dialog shows the first time the user goes to this tab. Tests replace the
     * dialog.
     */
    internal var reviewIncompleteAsk: org.litvin.ui.commons.ReviewIncompleteAsk = org.litvin.ui.commons.ReviewIncompleteDialogs.points
    private var reviewIncompleteAsked = false

    /** "N points are not reviewed" and "Go to review" at the top of the points list, after the dialog showed. */
    private val reviewIncompleteLine = org.litvin.ui.tabs.points.ui.ReviewIncompleteLine(org.litvin.ui.tabs.points.ui.TableColumns.SIDE_COLUMN_WIDTH) { goToReview() }

    // The playback speed of this tab: an index into SessionSettings.speedPresets.
    private var speedIndex = SessionSettings.speedPresets.indexOfFirst { it == 1.0f }

    // The points table of the side column
    private var cardsView: PointsTableView
    private var selectedVisualIndex: Int = -1 // visual index within composed list (pending at 0 when present)
    private var reloadingProjectFromDisk: Boolean = false

    // Consolidated keybindings helper
    private var keybindings: Keybindings? = null

    // The width of the side column
    private val SIDE_COLUMN_WIDTH = org.litvin.ui.tabs.points.ui.TableColumns.SIDE_COLUMN_WIDTH
    private val POINT_BAR_GAP = 16

    // The gap between the two rows of the point bar in advanced mode (B-68)
    private val POINT_BAR_ROW_GAP = 8

    // Idle UI refresher to keep time label and timeline handle in sync when paused/seeking
    private val idleUiTimer = Timer(100) { _ ->
        if (player.status() != PlayerStatus.PLAYING) {
            refreshUiAtCurrentTime()
        }
    }.apply { isRepeats = true }

    // The scoring of the points: the point controls, the score file, and the scoreboard over the video.
    private val scoring: PointsScoring = PointsScoring(
        onStep = { delta -> goToNeighborPoint(delta) },
        onToggleFavorite = { id -> toggleFavorite(id) },
        onScoreChanged = {
            cardsView.scoreChanged()
            timeline.repaint()
        },
        onError = { message -> dialogs.showError(this, message, tr("points.error.scoring")) },
        onOverlayChanged = { refreshOverlay() },
        onScoreRequest = { request -> endPoint(request) },
        loadFrame = { onLoaded ->
            pendingMediaFile?.let { file ->
                frameLoader.load(VideoFrameRequest(file.absolutePath, player.currentTimeMs(), adjustments.get()), onLoaded)
            }
        },
        hints = hints,
        analytics = analytics,
        styleDefaults = styleDefaults,
        appCreditRequest = appCreditRequest,
        isActive = { active },
        onGoToPoint = { id -> selectPoint(id) },
        onPlayPoint = { id -> selectPoint(id); player.play(); updatePlayPauseButton() },
        modeDefaults = modeDefaults,
        confirmServerChange = { title, message ->
            dialogs.confirm(this, message, title, confirmLabel = tr("points.serverChange.confirm"))
        },
        // In advanced mode, Point start shows the serve number (B-68).
        onServeNumber = { markPanel.serve = it },
        onFirstScoreSettings = { sport -> experimentalSportNotice.showOnce(this, sport) },
        comments = { commentDispatcher.state().comments },
        videoMs = { player.totalDurationMs().takeIf { it > 0 } },
    )
    private val frameLoader = VideoFrameLoader()

    // True while the tab is open
    private var active = false

    // Lifecycle hooks controlled by navigation
    fun onActivated() {
        active = true
        playbackBar.frameStep.on = SessionSettings.frameStepWhenPaused
        refreshPointsFromProject()
        scoring.load(projectDir, ProjectVideoLanguage.read(manifestPath))
        scoring.onActivated()
        ensurePlayerLoaded()
        player.activatePreview("points activated")
        player.pause()
        // The user, 2026-12-16: the video shows the frame of the last position of the other tab, paused
        sharedPlayhead.position?.let { ms -> if (ms != player.currentTimeMs()) showPosition(ms) }
        // The trim can change on the Trim sub-tab while this tab is closed.
        moveIntoTrim()

        EventQueue.invokeLater(::showTimelineZoomHint)
        // After the tab shows: the dialog for a detection review that is not complete
        EventQueue.invokeLater(::askReviewIncomplete)
        // Do not auto-play; optionally restore focus to player area
        EventQueue.invokeLater {
            player.component.requestFocusInWindow()
        }
    }

    /**
     * Selects the point with [pointId], brings its row into view and seeks to its start,
     * for example after "Open point" in the Stats tab.
     * Call it after [onActivated], because the activation reads the points again.
     */
    fun selectPoint(pointId: String) {
        val index = buildEvents().indexOfFirst { it is PointEventDto && it.point.id == pointId }
        if (index < 0) return
        setSelectedVisualAndScroll(index)
        jumpToSelected()
    }

    fun onDeactivated() {
        active = false
        replayEditor?.cancel()
        hints.hide(HintId.POINT_ROW)
        hints.hide(HintId.TIMELINE_ZOOM)
        scoring.onDeactivated()
        saveNow()
        player.pause()
        applyReplay(replays.stop())
        // The other tab shows this position (the user, 2026-12-16). A player with no video has no position.
        if (player.totalDurationMs() > 0L) sharedPlayhead.leave(player.currentTimeMs())
        player.deactivatePreview("points deactivated")
    }

    private fun ensurePlayerLoaded() {
        try {
            if (isMediaLoaded) return
            val f = pendingMediaFile ?: return
            val wnd = SwingUtilities.getWindowAncestor(player.component)

            if (!player.component.isDisplayable || wnd == null || !wnd.isShowing) return
            player.load(f)
            player.pause()
            isMediaLoaded = true
            applySpeed()
            // Re-apply current adjustments after media is loaded so the player picks them up
            try {
                val current = adjustments.get()
                player.applyPreviewAdjustments(current)
                geometryViewport.refreshGeometry()
            } catch (_: Throwable) { /* ignore */ }
        } catch (t: Throwable) {
            if (!loadErrorShown) {
                loadErrorShown = true
                dialogs.showError(this, ErrorTexts.of(t), tr("points.error.load"))

            }
        }
    }

    // Build a view snapshot for leaf components
    private fun buildViewState(): PointsViewState {
        val playing = player.status() == PlayerStatus.PLAYING
        val time = player.currentTimeMs()
        val pending = dispatcher.getPendingStart()?.toLong()
        val events = buildEvents()
        val autos = AutosaveState(pending = autosave.isPending(), lastSavedAtMs = autosave.lastSavedAtMs)

        val sel = selectedVisualIndex.takeIf { it >= 0 }
        return PointsViewState(
            isPlaying = playing,
            currentTimeMs = time,
            selectedVisualIndex = sel,
            pendingDraftStartMs = pending,
            events = events,
            autosave = autos,
        )
    }

    private fun buildEvents(): List<TimelineEventDto> {
        val pointEvents = dispatcher.getCompletedPoints().map { point ->
            PointEventDto(PointDto(
                id = point.id,
                startMs = point.startMs.toLong(),
                endMs = point.endMs.toLong(),
                label = point.label,
                flags = emptySet(),
                favorite = point.favorite,
                autoNote = point.auto?.takeIf { detect != null && !it.reviewed }?.let { org.litvin.ui.tabs.points.detect.DetectTexts.rowNote(it, detectRough) },
                autoWeak = point.auto?.isWeak(detectRough) == true,
                replays = point.replays.mapIndexed { index, replay ->
                    ReplayRowDto(
                        index = index,
                        speed = replay.speed,
                        zoomFactor = replay.zoom?.let { 1.0 / it.width },
                        muted = replay.muted,
                        freezeMs = replay.freeze?.durationMs?.toLong(),
                        commentCount = replay.comments.size,
                        addedMs = Replays.addedMs(replay),
                    )
                },
            ))
        }
        val comments = commentDispatcher.state().comments.map { comment ->
            CommentDto(
                id = comment.id,
                startMs = comment.startMs.toLong(),
                durationMs = comment.durationMs.toLong(),
                text = comment.text,
                colorHex = comment.colorHex,
                style = comment.style,
                sizePercent = comment.sizePercent,
                opacityPercent = comment.opacityPercent,
                rotationDeg = comment.rotationDeg,
                animation = comment.animation,
            )
        }
        return (pointEvents + comments).sortedWith(compareBy<TimelineEventDto> { it.startMs }.thenBy { it.stableKey })
    }

    private fun pushCardsState() {
        cardsView.setState(buildViewState())
    }

    private val timeline: SwingTimelineComponent = SwingTimelineComponent(
        timeProvider = { player.currentTimeMs() },
        durationProvider = { player.totalDurationMs() },
        pointsProvider = { dispatcher.getCompletedPoints() },
        onSeekRequested = { t ->
            player.seek(t)
            // Immediate UI refresh so the handle moves even when paused
            EventQueue.invokeLater {
                refreshUiAtCurrentTime()
                // If user clicked on a point interval on the timeline, select and scroll to it

                val point = TimelineMarks.clipAt(dispatcher.getCompletedPoints(), t)
                if (point != null) {
                    selectEventAndScroll("point:${point.id}")
                }

                player.component.requestFocusInWindow()

            }
        },
        commentsProvider = { commentDispatcher.state().comments },
        onCommentSelected = { id -> EventQueue.invokeLater { scrollToEvent("comment:$id") } },
        onScrubRequested = { t -> player.scrub(t); updateTimeUI(t) },
        selectedPointIdProvider = { (selectedEvent() as? PointEventDto)?.point?.id },
        pendingStartProvider = { dispatcher.getPendingStart()?.toLong() },
        winnerColorProvider = { id -> scoring.winnerColor(id) },
        dimmedProvider = { id -> scoring.isDimmedClip(id) },
        replayPlayheadProvider = { replays.activePlay?.playAt(player.currentTimeMs()) },
        onReplaySelected = { id, index -> EventQueue.invokeLater { openReplayEditor(pointId = id, replayIndex = index) } },
        // The timeline shows only the trimmed part of the video (B-62).
        trimProvider = { total -> adjustments.get().takeIf(TrimRange::isSet)?.let { TrimRange.of(it, total) } },
        filesProvider = { timelineFiles },
        // A zoom or a scroll is what the zoom hint teaches.
        onZoomUsed = { hints.dismiss(HintId.TIMELINE_ZOOM) },
    ).apply { name = "points-seek" }

    // Autosave controller (debounced, off-EDT persistence). The snapshot is taken on the EDT,
    // so the save thread does not read the dispatchers, and the project folder is that of the snapshot.
    private val autosave = AutosaveController(
        debounceMs = 300, executor = autosaveExecutor,
        snapshot = {
            projectDir?.let { dir ->
                val comments = commentDispatcher.state()
                EdlSnapshot(
                    dir,
                    EdlV1(
                        points = dispatcher.getCompletedPoints(),
                        comments = comments.comments,
                        commentDefaults = comments.defaults,
                        nextCommentId = comments.nextCommentId,
                        version = 1,
                    ),
                )
            }
        },
        saver = { snapshot ->
            try {
                EdlIO.writeForProjectDir(snapshot.projectDir, snapshot.edl)
            } catch (t: Throwable) {
                // Surface error on EDT
                EventQueue.invokeLater { dialogs.showError(this, ErrorTexts.of(t), tr("points.error.autosave")) }
            }
        })


    /** The actions of the leaf components: the points table and the dialogs. */
    private val panelActions: PointsActions = object : PointsActions {
        override fun togglePlayPause() = this@SwingPointsPanel.togglePlayPause()
        override fun seekTo(ms: Long) {
            player.seek(ms)
            EventQueue.invokeLater { refreshUiAtCurrentTime(); player.component.requestFocusInWindow() }
        }
        override fun jumpToSelected() = this@SwingPointsPanel.jumpToSelected()
        override fun setStartAtPlayhead() = this@SwingPointsPanel.onStartAtPlayhead()
        override fun createPointAt(ms: Long) = dispatcher.onPointStart(ms)
        override fun editPoint(id: String, patch: PointPatch) = this@SwingPointsPanel.editPoint(id, patch)
        override fun outcomeForm(id: String) = scoring.outcomeForm(id)
        // A195: the score reason row is a lab part
        override fun extraFields(id: String) = detect?.takeIf { !detectRough }?.let {
            org.litvin.ui.tabs.points.detect.ReasonField(scoring.reasonOf(id)) { reason -> scoring.setReason(id, reason) }
        }
        override fun deletePoint(id: String) = this@SwingPointsPanel.deletePoint(id)
        override fun toggleFavorite(id: String) = this@SwingPointsPanel.toggleFavorite(id)
        override fun selectByVisualIndex(index: Int) = this@SwingPointsPanel.setSelectedVisualAndScroll(index)
        override fun saveNow() = this@SwingPointsPanel.saveNow()
        override fun addCommentAtPlayhead() = this@SwingPointsPanel.addCommentAtPlayhead()
        override fun createComment(startMs: Long, durationMs: Long, text: String, colorHex: String) {
            val look = commentStyles.load()
            this@SwingPointsPanel.createComment(startMs, durationMs, text, colorHex, look.style, look.sizePercent, look.opacityPercent)
        }
        override fun editComment(id: Int, patch: CommentPatch) = this@SwingPointsPanel.editComment(id, patch)
        override fun previewComment(id: Int?, comment: CommentInput?) = this@SwingPointsPanel.previewComment(id, comment)
        override fun deleteComment(id: Int) = this@SwingPointsPanel.deleteComment(id)
        override fun openReplays(id: String, replayIndex: Int?) = openReplayEditor(pointId = id, replayIndex = replayIndex)
        override fun deleteReplay(id: String, replayIndex: Int) = this@SwingPointsPanel.deleteReplay(id, replayIndex)
        override fun moveReplay(id: String, replayIndex: Int, delta: Int) = this@SwingPointsPanel.moveReplay(id, replayIndex, delta)
    }

    override fun addNotify() {
        super.addNotify()
        // Keybindings are installed in init via helper; no global KeyEventDispatcher needed anymore
        SwingUtilities.invokeLater { ensurePlayerLoaded() }
    }

    override fun removeNotify() {
        // Uninstall keybindings
        keybindings?.uninstall()
        super.removeNotify()
    }

    init {
        isOpaque = true
        background = Palette.PANEL

        playbackBar = PlaybackBar(
            onTogglePlay = { togglePlayPause() },
            onNudge = { delta -> nudge(delta) },
            onAddComment = { addCommentAtPlayhead() },
            onSpeedIndex = { index -> setSpeedIndex(index); player.component.requestFocusInWindow() },
            onToggleFrameStep = { toggleFrameStep() },
            onReplay = { openReplayEditor(addNew = true) },
        )
        playbackBar.speed.setSpeedIndex(speedIndex)
        markPanel = PointStartButton(onStart = { onStartAtPlayhead() })

        // Left column: the video with the playback bar under it
        val leftColumn = JPanel(BorderLayout())
        leftColumn.isOpaque = true
        leftColumn.background = Palette.VIDEO_BG
        // Wrap the video component with the geometry viewport for live zoom/pan (Task 5.4)
        geometryViewport = GeometryViewportPanel(player.component)
        geometryViewport.name = "points-video"
        // A left click on the video plays or pauses it. A click on a comment selects the comment instead.
        player.component.addMouseListener(ClickListener { e ->
            if (SwingUtilities.isLeftMouseButton(e) && isMediaLoaded && !commentDrag.pressedOnComment) togglePlayPause()
        })
        videoArea.add(geometryViewport, VIDEO_CARD)
        videoArea.add(JPanel(java.awt.GridBagLayout()).apply {
            name = "points-replay-busy"
            background = Palette.VIDEO_BG
            add(busyNote)
        }, BUSY_CARD)
        leftColumn.add(videoArea, BorderLayout.CENTER)
        leftColumn.add(JPanel(BorderLayout()).apply {
            isOpaque = false
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                add(buildPointBar(), BorderLayout.CENTER)
                // The error kind strip is under the point bar, out of the video area (B-68, "Follow-up questions"). Its slot keeps
                // the space of the strip, so that the video does not move when the strip shows or hides (B-72).
                add(scoring.errorStripSlot, BorderLayout.SOUTH)
            }, BorderLayout.NORTH)
            add(playbackBar, BorderLayout.CENTER)
        }, BorderLayout.SOUTH)
        leftColumn.minimumSize = Dimension(320, 0)
        // Subscribe to central adjustments store to live-apply color and geometry
        unsubscribeAdjustments = adjustments.subscribe { adj ->
            player.applyPreviewAdjustments(adj)
            geometryViewport.refreshGeometry()
            timeline.repaint()
        }
        // Apply current state immediately
        val currentAdjustments = adjustments.get()
        player.applyPreviewAdjustments(currentAdjustments)
        geometryViewport.refreshGeometry()

        cardsView = PointsTableView(panelActions)
        cardsView.winnerColor = scoring::winnerColor
        cardsView.pointMarks = scoring::pointMarks
        cardsView.pointRowInfo = scoring::pointRowInfo
        cardsView.gameMarks = scoring::listGameMarks
        cardsView.sideName = scoring::sideName
        cardsView.sideColor = scoring::sideColor
        add(buildMainArea(leftColumn, buildSideColumn()), BorderLayout.CENTER)
        // Push initial state to views
        pushCardsState()

        // Timeline spans full width at the bottom
        add(timeline, BorderLayout.SOUTH)

        // Start idle UI refresher
        idleUiTimer.start()

        // Player callbacks → update UI and repaint timeline on EDT
        player.onTimeChanged = { t ->
            EventQueue.invokeLater {
                applyReplay(replays.onTime(t, player.status() == PlayerStatus.PLAYING))
                updateTimeUI(t)
                timeline.repaint()
                autoActivatePoint(t)
            }
        }
        player.onPlaybackRestart = { EventQueue.invokeLater { replays.onRestart() } }
        player.onReady = {
            EventQueue.invokeLater {
                // A new video starts at 0. With a trim, the playhead goes to the trim start (B-62).
                moveIntoTrim()
                updateTimeUI(player.currentTimeMs())
                timeline.repaint()
                updatePlayPauseButton()
                showTimelineZoomHint()
            }
        }
        player.onStatusChanged = { _ -> EventQueue.invokeLater { updatePlayPauseButton(); refreshUiAtCurrentTime() } }

        // Dispatcher callback to refresh UI for all leaf components
        dispatcher.onPointsChanged = ::onPointsChanged
        commentDispatcher.onCommentsChanged = ::onPointsChanged
        // A winner or an ending from the user ends the review of an automatic clip.
        scoring.onPointJudged = { id -> dispatcher.markChecked(listOf(id)) }

        // Consolidated keybindings helper
        keybindings = Keybindings(this, { isTextEditingFocus() }, object : PointsKeyActions {
            override fun toggle() {
                togglePlayPause()
            }

            override fun startAtPlayhead() {
                onStartAtPlayhead()
            }

            override fun deleteSelected() {
                this@SwingPointsPanel.deleteSelected()
            }

            override fun cancelPending() {
                // Esc closes the open error kind question first, and then it does not cancel the pending point (B-68).
                if (scoring.onEscape()) return
                dispatcher.clearPending()
            }

            override fun nudge(deltaMs: Long) {
                // With Frame step on, Left and Right step one frame while paused.
                if (abs(deltaMs) == 1_000L && SessionSettings.frameStepWhenPaused && player.status() != PlayerStatus.PLAYING) {
                    // A frame step stays in the trim (B-62).
                    val trim = trimRange()
                    when {
                        trim != null && player.currentTimeMs() !in trim -> moveIntoTrim()
                        deltaMs > 0 -> player.stepFrameForward(trim?.endMs ?: Long.MAX_VALUE)
                        else -> player.stepFrameBackward(trim?.startMs ?: 0L)
                    }
                    EventQueue.invokeLater { refreshUiAtCurrentTime() }
                    return
                }
                playbackBar.flashSeek(deltaMs)
                this@SwingPointsPanel.nudge(deltaMs)
            }

            override fun toggleFavoriteSelected() {
                toggleFavoriteSelectedPoint()
            }

            // Presets go from high to low, so Up goes to a lower index.
            override fun speedUp() {
                if (isPlayerAreaFocus()) changeSpeedBy(-1)
            }

            override fun speedDown() {
                if (isPlayerAreaFocus()) changeSpeedBy(1)
            }
        })

        scoring.installKeys(this) { isTextEditingFocus() }
        // Ctrl (Cmd on macOS) with +, - and 0 zooms the timeline.
        org.litvin.ui.tabs.points.ui.TimelineZoomKeys.install(this, timeline)
        // F turns Frame step on and off.
        listOf(WHEN_IN_FOCUSED_WINDOW, WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
            .forEach { getInputMap(it).put(KeyStroke.getKeyStroke(AppShortcuts.TOGGLE_FRAME_STEP.keyStroke), "points.toggleFrameStep") }
        actionMap.put("points.toggleFrameStep", object : AbstractAction() {
            override fun actionPerformed(e: java.awt.event.ActionEvent?) {
                if (!isTextEditingFocus()) toggleFrameStep()
            }
        })

        rebuildCards()
    }

    /** The video column on the left and the side column on the right, with a fixed width. */
    private fun buildMainArea(leftColumn: JComponent, side: JComponent): JComponent = JPanel(BorderLayout()).apply {
        isOpaque = false
        add(leftColumn, BorderLayout.CENTER)
        add(side, BorderLayout.EAST)
    }

    /**
     * The point bar under the video: the serve button, Point start, and the outcome buttons. A narrow bar shows the
     * compact Point start, so that the outcome buttons have space for the names (B-11 E4-T8). In advanced mode, a
     * second row has the ending buttons over the full width of the bar (B-68).
     */
    private fun buildPointBar(): JComponent = object : JPanel(BorderLayout(POINT_BAR_GAP, POINT_BAR_ROW_GAP)) {
        override fun doLayout() {
            val inner = width - insets.left - insets.right
            val fullStart = scoring.controls.serveButton.preferredSize.width + POINT_BAR_GAP + markPanel.fullWidth() + POINT_BAR_GAP
            markPanel.compact = inner - fullStart < scoring.controls.fullNamesWidth()
            super.doLayout()
        }
    }.apply {
        name = "points-point-bar"
        isOpaque = true
        background = Palette.OVERLAY
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(10, 16, 10, 16),
        )
        add(JPanel(BorderLayout(POINT_BAR_GAP, 0)).apply {
            isOpaque = false
            add(scoring.controls.serveButton, BorderLayout.WEST)
            add(markPanel, BorderLayout.CENTER)
        }, BorderLayout.WEST)
        add(scoring.controls, BorderLayout.CENTER)
        add(scoring.controls.endingsRow, BorderLayout.SOUTH)
    }

    /**
     * The side column: the current point with Previous and Next, the "Points & events" header, the points table,
     * the match end notice, and the Scoring settings and Scoreboard style buttons under the table.
     */
    private fun buildSideColumn(): JComponent {
        val top = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(scoring.controls.navigator)
            add(reviewIncompleteLine)
            add(eventsHeader)
        }
        return JPanel(BorderLayout()).apply {
            name = "points-side-column"
            isOpaque = true
            background = Palette.BG
            border = BorderFactory.createMatteBorder(0, 1, 0, 0, Palette.LINE)
            preferredSize = Dimension(SIDE_COLUMN_WIDTH, 0)
            minimumSize = Dimension(SIDE_COLUMN_WIDTH, 0)
            add(top, BorderLayout.NORTH)
            add(cardsView, BorderLayout.CENTER)
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                add(scoring.matchEndNotice, BorderLayout.NORTH)
                add(scoring.settingsButtons, BorderLayout.CENTER)
            }, BorderLayout.SOUTH)
        }
    }

    private fun nudge(deltaMs: Long) {
        val playing = player.status() == PlayerStatus.PLAYING
        // The seek stays in the trim (B-62).
        val newTime = insideTrim(max(0L, player.currentTimeMs() + relativeSeekDeltaMs(deltaMs, playing)))
        player.seek(newTime)
        EventQueue.invokeLater { refreshUiAtCurrentTime(); player.component.requestFocusInWindow() }
    }

    /**
     * The trim of the project on the loaded video (B-62). Null without a trim, and while the player does not know
     * the length of the video.
     */
    private fun trimRange(): TrimRange? {
        val total = player.totalDurationMs()
        if (total <= 0L) return null
        return adjustments.get().takeIf(TrimRange::isSet)?.let { TrimRange.of(it, total) }
    }

    /**
     * The first and the last time that a marked point can use: the trim, or else the full video. The end is null while
     * the player does not know the length of the video.
     */
    private fun markRange(): Pair<Long, Long?> {
        trimRange()?.let { return it.startMs to it.endMs }
        val total = player.totalDurationMs()
        return 0L to total.takeIf { it > 0L }
    }

    /** The time nearest to [ms] in the trim. Without a trim, it is [ms]. */
    private fun insideTrim(ms: Long): Long = trimRange()?.nearest(ms) ?: ms

    /**
     * Seeks into the trim when the playhead is outside it. The timeline shows only the trim, so the playhead must be
     * in it. A playhead before the trim goes to the trim start, and a playhead after the trim goes to the trim end.
     */
    /** Seeks to [ms] (in the trim, when the length is known; the ready event moves it in later). */
    private fun showPosition(ms: Long) {
        val target = insideTrim(ms)
        player.seek(target)
        updateTimeUI(target)
        timeline.repaint()
    }

    private fun moveIntoTrim() {
        val now = player.currentTimeMs()
        val target = insideTrim(now)
        if (target == now) return
        player.seek(target)
        updateTimeUI(target)
        timeline.repaint()
    }

    /** True when this PC has the automatic detection (the lab). */
    val hasDetection: Boolean get() = detect != null

    /** What the open project can do with the detection. The sport of a project never changes, so the open reads it once. */
    private var detectionUse = org.litvin.autodetect.DetectionUse.NONE

    /** True when a detection can run on the open project: this PC has the detection, and the project is tennis. */
    val canDetect: Boolean get() = hasDetection && detectionUse == org.litvin.autodetect.DetectionUse.RUN

    /** True when the open project has the Detect tab: for a run, or for the review of an old project of another sport. */
    val showsDetectTab: Boolean get() = detectTab != null && detectionUse != org.litvin.autodetect.DetectionUse.NONE

    /**
     * A150: the New project window started the detection of the new project, which this tab shows now. The Scoring
     * settings do not open by themselves (the wizard asks the names), and the Detect tab (S6) or the lab wizard opens.
     */
    fun startDetection() {
        if (detect == null || projectDir == null || !canDetect) return
        // A197 items 21-22: the lab and the release wizards both ask the names now, so the scoring settings do not open
        scoring.skipScoreSettingsPrompt()
        // The Detect tab of the release shows the wizard; the lab opens its own wizard window
        EventQueue.invokeLater { if (detectTab != null) onShowDetect() else detect.openWizard(this, detectHost) }
    }

    fun setProjectManifest(path: String) {
        // Write the pending changes to the current project before the project folder changes.
        autosave.flush()
        // Each open of a project can show the dialog for a review that is not complete again
        reviewIncompleteAsked = false
        // A pending Start belongs to the video of the previous project (B-38 T10).
        dispatcher.clearPending()
        // S6: the Detect tab closes the review and the wizard of the old project before the project folder changes
        val changed = manifestPath != null && manifestPath != path
        if (changed) detectTab?.projectChanged()
        manifestPath = path
        projectDir = File(path).parentFile.absolutePath
        detectionUse = org.litvin.autodetect.DetectionUse.of(File(projectDir!!))
        try {
            loadProject(path)
        } finally {
            if (changed) detectTab?.projectOpened()
        }
    }

    /** Reads the adjustments, the video, the points and the score of the project [path]. */
    private fun loadProject(path: String) {
        // Load adjustments for this project into the central store
        adjustments.load(projectDir!!)

        // Load manifest and media
        try {
            val manifest = ManifestIO.read(path)
            // A match of several files (B-49) plays its EDL file, and needs all its files.
            val src = ProjectSource.mediaPath(path, manifest)
            val source = src?.takeIf { it.isNotBlank() }?.let(SourceVideo::of)
            timelineFiles = source?.let(TimelineFile::of).orEmpty()
            mediaSource = source
            if (source == null || !source.filesExist()) {
                dialogs.showError(
                    this,
                    tr("points.error.videoMissing", "name" to manifest.name),
                    tr("points.error.videoMissing.title"),
                )
                return
            }
            // Load EDL if present
            loadEdl(EdlIO.readForProjectDir(projectDir!!))
            scoring.load(projectDir, ProjectVideoLanguage.read(manifestPath))
            // Defer the media load until the component becomes displayable
            pendingMediaFile = File(source.path)
            isMediaLoaded = false
            loadErrorShown = false
            ensurePlayerLoaded()
        } catch (t: Throwable) {
            dialogs.showError(this, ErrorTexts.of(t), tr("points.error.load"))
        }
    }


    // Build cards list based on dispatcher state (pending + completed)
    private fun rebuildCards() {
        // Delegated to leaf components now
        updateCountBadge(dispatcher.getCompletedPoints())
        pushCardsState()
    }

    private fun updateCountBadge(points: List<PointV1>) {
        scoring.setPoints(points)
        eventsHeader.setCounts(
            marked = points.size,
            favorites = points.count { it.favorite },
            comments = commentDispatcher.state().comments.size,
        )
        updateReviewIncompleteLine(points)
        showPendingStart()
        if (active) {
            // The rows are built again after this call, so the hint waits for the new rows.
            if (points.isNotEmpty()) EventQueue.invokeLater(::showPointRowHint)
        }
    }

    /** A long video: the timeline can zoom (a one-time hint at the zoom buttons). */
    private fun showTimelineZoomHint() {
        if (active) org.litvin.ui.tabs.points.ui.TimelineZoomHint.show(hints, timeline, player.totalDurationMs())
    }

    /** After the first point: a click on a row goes to the point start, and the actions of a row show only on hover. */
    private fun showPointRowHint() {
        if (!active) return
        val row = cardsView.firstPointRowInView() ?: return
        hints.show(HintId.POINT_ROW, row, POINT_ROW_HINT, HintBalloon.Placement.LEFT) {
            player.component.requestFocusInWindow()
        }
    }

    private fun refreshPointsFromProject() {
        val dir = projectDir ?: return
        val selectedKey = selectedEvent()?.stableKey
        val wasPendingSelected = dispatcher.getPendingStart() != null && selectedVisualIndex == buildEvents().size
        try {
            loadEdl(EdlIO.readForProjectDir(dir))
        } catch (t: Throwable) {
            dialogs.showError(this, ErrorTexts.of(t), tr("points.error.refresh"))
            return
        }

        val refreshedEvents = buildEvents()
        val restoredIndex = selectedKey?.let { key -> refreshedEvents.indexOfFirst { it.stableKey == key } } ?: -1
        when {
            restoredIndex >= 0 -> setSelectedVisualAndScroll(restoredIndex)
            wasPendingSelected && dispatcher.getPendingStart() != null -> setSelectedVisualAndScroll(refreshedEvents.size)
            selectedVisualIndex in refreshedEvents.indices -> setSelectedVisual(selectedVisualIndex)
            else -> setSelectedVisual(-1)
        }
        updateCountBadge(dispatcher.getCompletedPoints())
        pushCardsState()
        timeline.revalidate()
        timeline.repaint()
    }


    private fun setSelectedVisual(visualIndex: Int) {
        if (selectedVisualIndex != visualIndex) timeline.repaint()
        selectedVisualIndex = visualIndex
        cardsView.updateSelection(visualIndex)
        scoring.select((selectedEvent() as? PointEventDto)?.point?.id)
    }

    private fun setSelectedVisualAndScroll(visualIndex: Int) {
        val changed = visualIndex != selectedVisualIndex
        setSelectedVisual(visualIndex)
//        if (!changed) return
        // Defer scroll to ensure any pending layout updates don’t reset viewport
//        try {
//            EventQueue.invokeLater { scrollCardIntoView(visualIndex) }
//        } catch (_: Throwable) {
            scrollCardIntoView(visualIndex)
//        }
    }

    private fun scrollCardIntoView(visualIndex: Int) {
        cardsView.scrollToVisualIndex(visualIndex)
    }

    private fun selectedEvent(): TimelineEventDto? = buildEvents().getOrNull(selectedVisualIndex)

    private fun selectEventAndScroll(stableKey: String) {
        val index = buildEvents().indexOfFirst { it.stableKey == stableKey }
        if (index >= 0) setSelectedVisualAndScroll(index)
    }

    /** Brings an event card into view without giving it an active state. */
    private fun scrollToEvent(stableKey: String) {
        val index = buildEvents().indexOfFirst { it.stableKey == stableKey }
        if (index >= 0) scrollCardIntoView(index)
    }

    private fun loadEdl(edl: EdlV1) {
        reloadingProjectFromDisk = true
        try {
            dispatcher.setPoints(edl.points)
            commentDispatcher.load(CommentState(edl.comments, edl.commentDefaults, edl.nextCommentId))
        } finally {
            reloadingProjectFromDisk = false
        }
    }

    private fun onPointsChanged() {
        val skipAutosave = reloadingProjectFromDisk
        EventQueue.invokeLater {
            applyReplay(replays.setPoints(dispatcher.getCompletedPoints()))
            showComments(commentPreview.setComments(commentDispatcher.state().comments))
            updateCountBadge(dispatcher.getCompletedPoints())
            pushCardsState()
            detectReview?.pointsChanged()
            timeline.revalidate()
            timeline.repaint()
            if (!skipAutosave) scheduleAutosave()
        }
    }

    private fun addCommentAtPlayhead() {
        val look = commentStyles.load()
        CommentDialog.showCreate(
            parent = this,
            namePrefix = "points",
            initialStartMs = player.currentTimeMs(),
            defaultColor = commentDispatcher.state().defaults.colorHex,
            defaultStyle = look.style,
            defaultSizePercent = look.sizePercent,
            defaultOpacityPercent = look.opacityPercent,
            defaultAnimation = look.animation,
            onPreview = { previewComment(null, it) },
        ) { comment ->
            createComment(
                comment.startMs, comment.durationMs, comment.text, comment.colorHex, comment.style, comment.sizePercent,
                comment.opacityPercent, comment.rotationDeg, comment.animation,
            )
        }
    }

    private fun createComment(
        startMs: Long,
        durationMs: Long,
        text: String,
        colorHex: String,
        style: CommentStyle,
        sizePercent: Int = CommentV1.DEFAULT_SIZE_PERCENT,
        opacityPercent: Int = 100,
        rotationDeg: Int = 0,
        animation: CommentAnimation = CommentAnimation.NONE,
    ) {
        val comment = commentDispatcher.create(
            startMs = startMs.toCommentIntOrNull() ?: return showCommentRangeError(),
            durationMs = durationMs.toCommentIntOrNull() ?: return showCommentRangeError(),
            text = text,
            colorHex = colorHex,
            style = style,
            sizePercent = sizePercent,
            opacityPercent = opacityPercent,
            rotationDeg = rotationDeg,
            animation = animation,
        )
        maybeShowCommentHint()
        if (comment != null) {
            commentStyles.save(CommentLook(comment.style, comment.sizePercent, comment.opacityPercent, comment.animation))
            analytics.record(AnalyticsEvent.CommentAdded)
        }
        comment?.let { EventQueue.invokeLater { scrollToEvent("comment:${it.id}") } }
    }

    /**
     * Shows [input] on the video while the comment dialog is open. [id] is the changed comment, or null for a new one.
     * The comment shows also when the playhead is outside its duration. A null [input] stops the preview.
     */
    private fun previewComment(id: Int?, input: CommentInput?) {
        if (input == null) {
            // After Save, the saved comments come earlier in the event queue. Stop the preview after them,
            // so that the old comment does not show for a moment.
            EventQueue.invokeLater {
                dialogComment = null
                refreshOverlay()
            }
            return
        }
        val base = id?.let { changed -> commentDispatcher.state().comments.firstOrNull { it.id == changed } }
            ?: CommentV1(id = NEW_COMMENT_PREVIEW_ID, startMs = 0, durationMs = 0, text = "")
        dialogComment = base.copy(
            text = input.text,
            colorHex = input.colorHex,
            style = input.style,
            sizePercent = input.sizePercent,
            opacityPercent = input.opacityPercent,
            rotationDeg = input.rotationDeg,
            animation = input.animation,
        )
        refreshOverlay()
    }

    private fun editComment(id: Int, patch: CommentPatch) {
        val updated = commentDispatcher.update(
            id,
            DispatcherCommentPatch(
                startMs = patch.startMs?.toCommentIntOrNull() ?: patch.startMs?.let { return showCommentRangeError() },
                durationMs = patch.durationMs?.toCommentIntOrNull() ?: patch.durationMs?.let { return showCommentRangeError() },
                text = patch.text,
                colorHex = patch.colorHex,
                style = patch.style,
                sizePercent = patch.sizePercent,
                opacityPercent = patch.opacityPercent,
                rotationDeg = patch.rotationDeg,
                animation = patch.animation,
            ),
        )
        maybeShowCommentHint()
        if (updated) rememberLook(patch.style, patch.sizePercent, patch.opacityPercent)
        if (updated) rememberAnimation(patch.animation)
        if (updated) EventQueue.invokeLater { scrollToEvent("comment:$id") }
    }

    private fun placeComment(id: Int, position: CommentPosition, sizePercent: Int, rotationDeg: Int) {
        val oldSize = commentDispatcher.state().comments.firstOrNull { it.id == id }?.sizePercent
        val updated = commentDispatcher.update(
            id, DispatcherCommentPatch(position = position, sizePercent = sizePercent, rotationDeg = rotationDeg),
        )
        maybeShowCommentHint()
        // A corner drag is a size choice. A move or a rotation is not.
        if (updated && oldSize != sizePercent) rememberLook(sizePercent = sizePercent)
    }

    /** Remembers the parts of the look that the user changed, for the next new comment. Null parts do not change. */
    private fun rememberLook(style: CommentStyle? = null, sizePercent: Int? = null, opacityPercent: Int? = null) {
        if (style == null && sizePercent == null && opacityPercent == null) return
        val look = commentStyles.load()
        commentStyles.save(
            look.copy(style = style ?: look.style, sizePercent = sizePercent ?: look.sizePercent, opacityPercent = opacityPercent ?: look.opacityPercent),
        )
    }

    /** Remembers a new animation choice for the next new comment. A null [animation] does not change it. */
    private fun rememberAnimation(animation: CommentAnimation?) {
        if (animation == null) return
        commentStyles.save(commentStyles.load().copy(animation = animation))
    }

    /** Removes one replay of a point. While the replay editor is open, it owns the replays, so the editor comes to the front. */
    private fun deleteReplay(id: String, replayIndex: Int) {
        replayEditor?.let { it.toFront(); return }
        val point = dispatcher.getCompletedPoints().firstOrNull { it.id == id } ?: return
        if (replayIndex !in point.replays.indices) return
        dispatcher.setReplays(id, point.replays.filterIndexed { index, _ -> index != replayIndex })
    }

    /** Moves one replay of a point. The replays of a point play in the order of the list. */
    private fun moveReplay(id: String, replayIndex: Int, delta: Int) {
        replayEditor?.let { it.toFront(); return }
        val point = dispatcher.getCompletedPoints().firstOrNull { it.id == id } ?: return
        val target = replayIndex + delta
        if (replayIndex !in point.replays.indices || target !in point.replays.indices) return
        val list = point.replays.toMutableList()
        list.add(target, list.removeAt(replayIndex))
        dispatcher.setReplays(id, list)
    }

    private fun deleteComment(id: Int) {
        commentDispatcher.delete(id)
        maybeShowCommentHint()
    }

    private fun editPoint(id: String, patch: PointPatch) {
        val existing = dispatcher.getCompletedPoints().firstOrNull { it.id == id } ?: return
        val updated = dispatcher.updatePoint(
            id,
            patch.startMs ?: existing.startMs.toLong(),
            patch.endMs ?: existing.endMs.toLong(),
            patch.label ?: existing.label,
        )
        maybeShowDispatcherHint()
        hints.dismiss(HintId.POINT_ROW)
        if (!updated) return
        // An edit of an automatic clip ends its review.
        dispatcher.markChecked(listOf(id))
        // The Edit dialog of advanced mode can also change the outcome (B-68). The scoring needs the new times first.
        patch.outcome?.let { outcome ->
            scoring.setPoints(dispatcher.getCompletedPoints())
            scoring.editOutcome(id, outcome)
        }
        EventQueue.invokeLater { selectEventAndScroll("point:$id") }
    }

    /**
     * Deletes the point with [id] after the user confirms it (B-38 T1). The Delete key, the Delete button of a row,
     * and Delete in the Edit dialog all come here, so they ask the same question. The id is fixed before the question,
     * so a playhead that moves the selection during the question does not change the point to delete.
     */
    private fun deletePoint(id: String) {
        val point = dispatcher.getCompletedPoints().firstOrNull { it.id == id } ?: return
        val name = Timecode.format(point.startMs.toLong()) + " - " + Timecode.format(point.endMs.toLong())
        val confirmed = dialogs.confirm(
            this,
            tr("pointEdit.delete.question", "name" to name),
            tr("pointEdit.delete.title"),
            confirmLabel = tr("common.delete"),
            destructive = true,
            // The user deletes many points in sequence, for example wrong automatic points: Enter and Delete confirm.
            confirmKeys = true,
        )
        if (!confirmed) return
        hints.dismiss(HintId.POINT_ROW)
        if (dispatcher.deletePoint(id)) {
            analytics.record(AnalyticsEvent.PointDeleted)
            setSelectedVisual(-1)
        }
    }

    /** Deletes the selected point after a confirmation. Comments have no active state, so they are deleted from their card. */
    private fun deleteSelected() {
        (selectedEvent() as? PointEventDto)?.let { deletePoint(it.point.id) }
    }

    private fun Long.toCommentIntOrNull(): Int? = takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()

    private fun showCommentRangeError() {
        dialogs.showWarning(this, tr("points.error.commentRange"), tr("points.error.commentRange.title"))
    }

    private fun jumpToSelected() {
        val event = selectedEvent() ?: return
        player.seek(event.startMs)
        EventQueue.invokeLater { refreshUiAtCurrentTime(); player.component.requestFocusInWindow() }
    }

    private fun toggleFavoriteSelectedPoint() {
        val selected = selectedEvent() as? PointEventDto ?: return
        toggleFavorite(selected.point.id)
    }

    private fun toggleFavorite(id: String) {
        hints.dismiss(HintId.POINT_ROW)
        changeFavorite(id)
    }

    /** The favorite of the point changes: the star or A, in this tab or in the detection review. */
    private fun changeFavorite(id: String) {
        if (dispatcher.toggleFavorite(id)) {
            if (dispatcher.getCompletedPoints().any { it.id == id && it.favorite }) analytics.record(AnalyticsEvent.PointFavorited)
            scoring.setPoints(dispatcher.getCompletedPoints())
            pushCardsState()
            timeline.repaint()
            scheduleAutosave()
        }
    }

    /**
     * The point of the playhead: the point that contains [t] (half-open interval [start, end)).
     * Outside all points, the closest point within [NEAR_POINT_MS] of [t].
     */
    private fun pointNear(t: Long): PointV1? {
        val points = dispatcher.getCompletedPoints()
        points.firstOrNull { it.startMs <= t && t < it.endMs }?.let { return it }
        fun distance(point: PointV1): Long = if (t < point.startMs) point.startMs - t else t - point.endMs
        return points.filter { distance(it) <= NEAR_POINT_MS }.minByOrNull(::distance)
    }

    private fun autoActivatePoint(t: Long) {
        val hasPending = dispatcher.getPendingStart() != null
        val point = pointNear(t)
        // Keep the selected point while it stays the point of the playhead, to avoid a scroll on every tick.
        if (point != null && (selectedEvent() as? PointEventDto)?.point?.id == point.id) return
        if (point != null) {
            selectEventAndScroll("point:${point.id}")
            return
        }
        // Keep pending selected if present; otherwise clear selection
        if (hasPending) {
            val pendingIndex = buildEvents().size // pending is visually last
            setSelectedVisual(pendingIndex)
        } else {
            setSelectedVisual(-1)
        }
    }

    /** The Frame step setting is in SessionSettings. */
    private fun toggleFrameStep() {
        SessionSettings.frameStepWhenPaused = !SessionSettings.frameStepWhenPaused
        playbackBar.frameStep.on = SessionSettings.frameStepWhenPaused
        player.component.requestFocusInWindow()
    }

    private fun setSpeedIndex(index: Int) {
        speedIndex = SessionSettings.clampIndex(index)
        applySpeed()
    }

    private fun changeSpeedBy(delta: Int) {
        val next = SessionSettings.clampIndex(speedIndex + delta)
        if (next != speedIndex) setSpeedIndex(next)
    }

    /** Gives the speed of this tab to the player and to the speed list. */
    private fun applySpeed() {
        player.setRate(SessionSettings.toRate(speedIndex))
        playbackBar.speed.setSpeedIndex(speedIndex)
    }

    private fun updatePlayPauseButton() {
        playbackBar.setPlaying(player.status() == PlayerStatus.PLAYING)
    }

    private fun updateTimeUI(ms: Long) {
        // During a drag, keyframe seeks report times near the drag position. Show the drag position.
        val shown = max(0, timeline.scrubTimeMs ?: ms)
        playbackBar.setTime(shown, player.totalDurationMs())
        showPendingStart()
        scoring.moveTo(shown)
        commentTimeMs = shown
        val replayChanged = updateReplayComments(ms)
        showComments(commentPreview.moveTo(shown) || replayChanged || commentFramesChanged())
    }

    /**
     * Finds the replay comments on screen at [sourceMs], and whether the point comments hide (decision 24). Returns true
     * when the video must show a change.
     */
    private fun updateReplayComments(sourceMs: Long): Boolean {
        val play = replays.activePlay
        val now = play?.let { replayCommentClock.comments(it.replay, sourceMs, replays.isHolding) }.orEmpty()
        val hidden = play != null && !play.replay.showPointComments
        if (now == replayCommentsShown && hidden == pointCommentsHidden) return false
        replayCommentsShown = now
        pointCommentsHidden = hidden
        return true
    }

    /** The point comments on the video now. A replay with Show the point comments off hides them. */
    private fun visiblePointComments(): List<CommentV1> = if (pointCommentsHidden) emptyList() else commentPreview.shown

    /** Point start shows the start of the pending point, and the outcome buttons end a pending point. */
    private fun showPendingStart() {
        val pendingStart = dispatcher.getPendingStart()?.toLong()
        markPanel.setState(pendingStart)
        scoring.setPending(pendingStart, dispatcher.getPendingId())
    }

    /** Draws the comments at the playhead over the video, after [changed] comments on screen. */
    private fun showComments(changed: Boolean) {
        if (!changed) return
        refreshOverlay()
    }

    /** The scoreboard, the watermark and the comments at the playhead over the video. */
    private fun refreshOverlay() {
        val (shown, clocks) = overlayComments()
        commentFramesShown = CommentAnimations.previewFrames(shown, clocks)
        // The comments draw after the scoreboard, so they are on top of it. A replay hides the scoreboard (B-50).
        val showBoard = !replays.isActive
        val badgeText = activeBadgeText()
        badgeShown = badgeText
        player.setPreviewOverlay(VideoOverlay { area ->
            (if (showBoard) scoring.scoreboardEvents(area) else emptyList()) + scoring.watermark.events(area) +
                CommentAss.previewEvents(shown, area, clocks) +
                (badgeText?.let { org.litvin.export.ReplayBadgeAss.events(it, area.width, area.height, area.x, area.y) } ?: emptyList())
        })
        commentDrag.refresh()
    }

    /** The comments on the video, in drawing order, and their animation clocks in the same order. */
    private fun overlayComments(): Pair<List<CommentV1>, List<CommentClock?>> {
        // The replay comments draw over the point comments. Only the point comments can be dragged on this tab.
        val point = withDialogComment(commentDrag.displayed(visiblePointComments()))
        return (point + replayCommentsShown) to commentClocks(point, replayCommentsShown)
    }

    /** True when an animation of a comment on the video is at a new state, so the video must show it. */
    private fun commentFramesChanged(): Boolean {
        val (shown, clocks) = overlayComments()
        return CommentAnimations.previewFrames(shown, clocks) != commentFramesShown
    }

    /**
     * The animation clocks of [pointComments] and then [replayComments]. The comments animate only while the video plays
     * or a replay shows its still frame, with the times of the export. When the video is paused, the comments show
     * without animation, so that the user can see and edit them. The comment of the open dialog also shows without
     * animation.
     */
    private fun commentClocks(pointComments: List<CommentV1>, replayComments: List<CommentV1>): List<CommentClock?> {
        if (player.status() != PlayerStatus.PLAYING && !replays.isHolding) return emptyList()
        val play = replays.activePlay
        val playOffset = play?.let { replayCommentClock.playOffsetMs(it.replay, commentTimeMs, replays.isHolding) }
        val dialogId = dialogComment?.id
        val point = pointComments.map { comment ->
            when {
                comment.id == dialogId -> null
                play == null || playOffset == null -> CommentAnimations.sourceClock(comment, commentTimeMs)
                else -> CommentAnimations.replayPointClock(play.replay, comment, playOffset)
            }
        }
        val replay = replayComments.map { comment ->
            if (play == null || playOffset == null) null else CommentAnimations.replayCommentClock(play.replay, comment, playOffset)
        }
        return point + replay
    }

    /** The badge text of the replay that plays now, or null when no replay with a badge plays. */
    private fun activeBadgeText(): String? =
        replays.activePlay?.takeIf { it.replay.showBadge }?.let { Replays.badgeText(it.replay, it.replayIndex) }

    /** [comments] with the comment of the open comment dialog in place of its saved version, or added to the end. */
    private fun withDialogComment(comments: List<CommentV1>): List<CommentV1> {
        val changed = dialogComment ?: return comments
        return if (comments.any { it.id == changed.id }) {
            comments.map { if (it.id == changed.id) changed else it }
        } else {
            comments + changed
        }
    }

    private fun refreshUiAtCurrentTime() {
        val t = player.currentTimeMs()
        updateTimeUI(t)
        timeline.repaint()
        autoActivatePoint(t)
    }

    /**
     * Opens the review window of the automatic points (docs/auto-analysis/app-integration.md, decision 21). While
     * the window is open, it uses the video, and this player shows a note.
     */
    /** The count of the points of a detection that are not reviewed yet ([org.litvin.points.AutoMarkV1.checked]). */
    private fun notReviewed(points: List<PointV1>) = points.count { it.auto?.reviewed == false }

    /**
     * The dialog for a detection review that is not complete (the author, 2026-12-18): "Go to review" opens the review,
     * "Accept N points" marks the points that are not reviewed as reviewed, and "Dismiss" shows the line at the top of
     * the points list. The dialog shows once for each open of the project.
     */
    private fun askReviewIncomplete() {
        val points = dispatcher.getCompletedPoints()
        val open = notReviewed(points)
        if (!active || detectReview != null || replayEditor != null || reviewIncompleteAsked || open == 0) {
            updateReviewIncompleteLine(points)
            return
        }
        reviewIncompleteAsked = true
        when (reviewIncompleteAsk.ask(this, open, points.size)) {
            org.litvin.ui.commons.ReviewIncompleteChoice.REVIEW -> goToReview()
            org.litvin.ui.commons.ReviewIncompleteChoice.ACCEPT -> {
                dispatcher.markChecked(points.filter { it.auto?.reviewed == false }.map { it.id })
                saveNow()
            }
            org.litvin.ui.commons.ReviewIncompleteChoice.DISMISS -> Unit
        }
        updateReviewIncompleteLine()
    }

    /** Shows the line at the top of the points list after the dialog showed, while points are not reviewed. */
    private fun updateReviewIncompleteLine(points: List<PointV1> = dispatcher.getCompletedPoints()) {
        reviewIncompleteLine.show(if (reviewIncompleteAsked && detectReview == null) notReviewed(points) else 0)
    }

    /** Opens the detection review (the "Go to review" of the check before an export). */
    fun openReviewFromOutside() {
        reviewIncompleteAsked = true
        goToReview()
    }

    /**
     * "Go to review" of the dialog, of the line over the points list and of the check before an export. The review
     * shows in the Detect tab, so the app first shows that tab ([onShowDetect]); else the review is in a tab that does
     * not show (the author, 2026-12-18: the app stayed on the Points tab). With no Detect tab (the lab), the review
     * opens its own window.
     */
    private fun goToReview() {
        if (showsDetectTab) onShowDetect()
        openDetectReview()
    }

    /**
     * True when the detection review of the project is not complete (the rule of the dialog) and the Detect tab can
     * show it: the project then opens on the Detect tab (the author, 2026-12-18).
     */
    val opensOnDetect: Boolean get() = showsDetectTab && notReviewed(dispatcher.getCompletedPoints()) > 0

    /** For tests: the line at the top of the points list. */
    internal val reviewIncompleteLineForTest get() = reviewIncompleteLine

    /** The count of points that the user accepted in the open detection review. */
    private var reviewLooked = 0

    private fun openDetectReview(selectFirst: String? = null) {
        detectReview?.let { it.toFront(); return }
        if (replayEditor != null) return
        reviewLooked = 0
        val file = pendingMediaFile ?: return
        val dir = projectDir ?: return
        val playhead = player.currentTimeMs()
        val selected = (selectedEvent() as? PointEventDto)?.point?.id
        player.pause()
        applyReplay(replays.stop())
        player.deactivatePreview("detection review")
        // The text is English only, as all texts of the detection are.
        detectWarnings = org.litvin.autodetect.DetectImport.latestImportWarnings(File(dir))
        busyNote.text = org.litvin.ui.tabs.points.detect.DetectTexts.REVIEW_BUSY
        videoCards.show(videoArea, BUSY_CARD)
        val closed: () -> Unit = {
            detectReview = null
            updateReviewIncompleteLine()
            // The Points tab reads the project file again at its activation: it must have all changes of the review
            autosave.flush()
            detectTab?.reviewClosed()
            // B-87: no rating request for a run that showed the poor-detection window
            val run = org.litvin.autodetect.ReviewStatsRecord.newestImport(File(dir))?.first
            if (!org.litvin.ui.tabs.points.detect.PoorDetectionAsk.asked(File(dir), run)) onDetectReviewEnded(reviewLooked)
            videoCards.show(videoArea, VIDEO_CARD)
            if (active) {
                player.activatePreview("detection review closed")
                player.seek(playhead)
                EventQueue.invokeLater { player.component.requestFocusInWindow() }
            }
        }
        val selectId = selectFirst?.takeIf { id -> dispatcher.getCompletedPoints().any { it.id == id } }
            ?: org.litvin.ui.tabs.points.detect.reviewSelectId(selected, dispatcher.getCompletedPoints(), fromPoint = false)
        // Step 5 of the advanced plan (way B, the manager, 2026-12-30): each result opens the review of the release,
        // Basic and Advanced, with and without the lab. The lab switch adds only the Expert card. The old lab window
        // (DetectPanelLab.openReview) does not open from here any more.
        detectReview = org.litvin.ui.tabs.points.detect.RoughReview(
                player = replayPlayers(),
                videoFile = file,
                adjustments = adjustments.get(),
                host = reviewPoints,
                selectId = selectId,
                onClosed = closed,
                projectDir = File(dir),
                analytics = analytics,
                hints = hints,
                labTools = detectLab?.labTools == true,
                clipJudge = if (org.litvin.ui.tabs.points.detect.BoundsJudging.ON) detect?.clipJudge() else null,
            ).also { review -> detectTab?.showReview(review) }
    }

    /**
     * A136: the video of the match range step of the detection wizard. The step uses the video while it is open, as
     * the review window does. Returns null while the review window or the replay editor has the video.
     */
    private fun openDetectRangeVideo(): org.litvin.ui.tabs.points.detect.RangeVideo? {
        if (detectReview != null || replayEditor != null) return null
        val file = pendingMediaFile ?: return null
        val total = player.totalDurationMs().takeIf { it > 0L } ?: return null
        val playhead = player.currentTimeMs()
        player.pause()
        applyReplay(replays.stop())
        player.deactivatePreview("detection wizard")
        busyNote.text = org.litvin.ui.tabs.points.detect.BEFORE_DETECTION_BUSY
        videoCards.show(videoArea, BUSY_CARD)
        return org.litvin.ui.tabs.points.detect.RangeVideo(
            player = replayPlayers(),
            video = file,
            durationMs = total,
            initial = trimRange(),
            adjustments = adjustments.get(),
            points = dispatcher.getCompletedPoints().map { it.startMs.toLong() to it.endMs.toLong() },
        ) {
            videoCards.show(videoArea, VIDEO_CARD)
            if (active) {
                player.activatePreview("detection wizard video closed")
                player.seek(insideTrim(playhead))
            }
        }
    }

    /**
     * A81: the project trim becomes [range] (the snap rule of the Adjust tab: an end within 100 ms of the video start
     * or end is no trim at that end).
     */
    private fun applyDetectRange(range: TrimRange, total: Long) {
        adjustments.set {
            it.copy(
                trimStartMs = range.startMs.takeIf { ms -> ms >= TRIM_SNAP_MS },
                trimEndMs = range.endMs.takeIf { ms -> total - ms >= TRIM_SNAP_MS },
            )
        }
    }

    /**
     * Opens the replay editor for the point with [pointId], or for the point at the playhead (B-50 T4). With
     * [addNew], the editor adds a replay at the playhead. Else it selects the replay [replayIndex], or adds one when
     * the point has no replay. While the editor is open, it uses the video, and this player shows a note.
     */
    fun openReplayEditor(pointId: String? = null, replayIndex: Int? = null, addNew: Boolean = false) {
        replayEditor?.let { it.toFront(); return }
        detectReview?.let { it.toFront(); return }
        val playhead = player.currentTimeMs()
        val points = dispatcher.getCompletedPoints()
        // A fault clip of zero length has no video, so it has no replay (B-68).
        val near = pointId?.let { id -> points.firstOrNull { it.id == id } } ?: pointNear(playhead)
        val point = near?.takeUnless { it.endMs <= it.startMs } ?: run {
            dialogs.showHint(this, tr("points.replay.noPoint"))
            return
        }
        val file = pendingMediaFile ?: return
        player.pause()
        applyReplay(replays.stop())
        player.deactivatePreview("replay editor")
        busyNote.text = tr("replay.editor.busy")
        videoCards.show(videoArea, BUSY_CARD)
        val number = points.sortedBy { it.startMs }.indexOfFirst { it.id == point.id } + 1
        val select = when {
            addNew -> null
            point.replays.isEmpty() -> null
            else -> (replayIndex ?: 0).coerceIn(0, point.replays.lastIndex)
        }
        // A replay from a row or a block starts at the point end when the playhead is not near the point.
        val newAt = if (playhead in Replays.windowStartMs(point)..Replays.windowEndMs(point)) playhead else point.endMs.toLong()
        replayEditor = org.litvin.ui.tabs.points.replay.ReplayEditorWindow(
            owner = SwingUtilities.getWindowAncestor(this),
            player = replayPlayers(),
            videoFile = file,
            adjustments = adjustments.get(),
            point = point,
            pointTitle = tr("replay.editor.pointName", "number" to number),
            playheadMs = newAt,
            selectIndex = select,
            onSave = { list -> dispatcher.setReplays(point.id, list) },
            pointComments = commentDispatcher.state().comments,
            newCommentLook = commentStyles.load().let { look ->
                CommentInput(
                    0, commentStyles.loadReplayDurationMs(), "", commentDispatcher.state().defaults.colorHex,
                    look.style, look.sizePercent, look.opacityPercent,
                ).copy(animation = look.animation)
            },
            onCommentLook = { look -> commentStyles.save(look) },
            onCommentDuration = { durationMs -> commentStyles.saveReplayDurationMs(durationMs) },
            onClosed = {
                replayEditor = null
                videoCards.show(videoArea, VIDEO_CARD)
                if (active) {
                    player.activatePreview("replay editor closed")
                    player.seek(playhead)
                    // The busy card hid the video, so the main window gave the focus to another button (the
                    // Projects nav button). Space would press that button. Give the focus back to the video.
                    EventQueue.invokeLater { player.component.requestFocusInWindow() }
                }
                refreshUiAtCurrentTime()
            },
        ).also { it.isVisible = true }
    }

    private fun togglePlayPause() {
        // The replay editor uses the video (B-50 decision 5).
        if (replayEditor != null) return
        // Play during a still frame ends the still frame at once.
        if (replays.isHolding) {
            endReplayHold()
            return
        }
        val wasPlaying = player.status() == PlayerStatus.PLAYING
        if (wasPlaying) player.pause() else player.play()
        updatePlayPauseButton()
    }

    /** Sends the commands of the replay director to the player, and shows when a replay plays. */
    private fun applyReplay(commands: List<ReplayDirector.Command>) {
        for (command in commands) {
            when (command) {
                is ReplayDirector.Command.Seek -> player.seek(command.sourceMs)
                is ReplayDirector.Command.Look -> player.setReplayView(command.view)
                is ReplayDirector.Command.Sound -> player.setReplaySound(command.sound)
                is ReplayDirector.Command.Hold -> {
                    player.pause()
                    player.seek(FramePick.seekMs(command.frameFromMs))
                    replayHold.initialDelay = command.durationMs.toInt()
                    replayHold.restart()
                    replayCommentClock.holdStarted()
                    if (replays.activePlay?.replay?.comments?.isNotEmpty() == true) replayCommentTicker.restart()
                }
            }
        }
        // The next replay of the same point can have a different badge, so a change of the badge also redraws.
        val active = replays.isActive
        if (active == replayShown && activeBadgeText() == badgeShown) return
        if (active != replayShown) {
            replayShown = active
            playbackBar.setReplay(if (active) tr("replay.clock") else null)
        }
        refreshOverlay()
    }

    /** The still frame of a replay is over: the video plays on. After a seek or a stop, nothing happens. */
    private fun endReplayHold() {
        replayHold.stop()
        replayCommentTicker.stop()
        replayCommentClock.holdEnded()
        if (!replays.endHold()) return
        player.play()
        updatePlayPauseButton()
    }

    private fun onStartAtPlayhead() {
        // The marking keys do not work during a replay (B-50).
        if (replays.isActive) return
        // In advanced mode, Enter starts no point until the server is known (B-68).
        if (!scoring.allowsPointStart()) return
        // Table tennis moves the start back by a lead-in (TT-16).
        val playhead = player.currentTimeMs()
        val points = dispatcher.getCompletedPoints()
        dispatcher.onPointStart(PointPadding.start(playhead, PointPadding.leadInMs(scoring.sport), points, markRange().first))
        maybeShowDispatcherHint()
        // In advanced mode, the point bar can ask "Who serves?" for the new point (B-68).
        showPendingStart()
        scoring.onPointStart()
        // Refresh cards and select the pending visual row (0)
        EventQueue.invokeLater {
            rebuildCards()
            if (dispatcher.getPendingStart() != null) {
                val pendingIndex = buildEvents().size // pending is visually last
                setSelectedVisual(pendingIndex)
            }
        }
    }

    /**
     * Q, W, E, and the ending keys, X, and L of advanced mode (B-68). With a pending point, the key ends the point at the
     * playhead and gives the outcome to the new point. These keys are the only way to end a point. Without a pending
     * point, the key changes the active point. Between points, X adds a fault clip of zero length, and the other keys
     * show a hint (see [ScoreKeys]).
     */
    private fun endPoint(request: ScoreRequest) {
        if (replays.isActive) return
        val pendingStart = dispatcher.getPendingStart()
        val pendingId = dispatcher.getPendingId()
        val active = (selectedEvent() as? PointEventDto)?.point?.id
        val playhead = player.currentTimeMs()
        // X and L also work with no pending point: see ScoreKeys (B-68).
        val decision = ScoreKeys.decide(request, pendingStart != null, active != null) { scoring.packAtHasServeClip(playhead) }
        when (decision.action) {
            ScoreKeyAction.END_PENDING -> Unit
            ScoreKeyAction.CHANGE_ACTIVE -> active?.let { scoring.score(request, it) }
            ScoreKeyAction.ADD_ZERO_LENGTH_FAULT -> addZeroLengthFault(playhead)
            ScoreKeyAction.HINT -> decision.hint?.let(scoring::showKeyHint)
        }
        if (decision.action != ScoreKeyAction.END_PENDING) return
        // Table tennis moves the end forward by a tail (TT-16).
        val end = PointPadding.end(playhead, PointPadding.tailMs(scoring.sport), dispatcher.getCompletedPoints(), markRange().second)
        val created = dispatcher.onPointEnd(end)
        maybeShowDispatcherHint()
        if (!created) return
        analytics.record(AnalyticsEvent.PointAdded)
        val points = dispatcher.getCompletedPoints()
        val point = points.firstOrNull { it.id == pendingId } ?: points.firstOrNull { it.startMs == pendingStart } ?: return
        // The dispatcher tells the panel about the new point later, so the scoring gets the points now.
        scoring.setPoints(points)
        scoring.score(request, point.id)
        EventQueue.invokeLater { selectEventAndScroll("point:${point.id}") }
    }

    /**
     * X with no pending point and no active clip (B-68): a fault clip of zero length at [timeMs]. It has no video, but
     * it is in the points list, so that the user can select, edit, and delete it.
     */
    private fun addZeroLengthFault(timeMs: Long) {
        val id = dispatcher.addZeroLengthPoint(timeMs)
        maybeShowDispatcherHint()
        id ?: return
        analytics.record(AnalyticsEvent.PointAdded)
        scoring.setPoints(dispatcher.getCompletedPoints())
        scoring.score(ScoreRequest.Fault, id)
        EventQueue.invokeLater { selectEventAndScroll("point:$id") }
    }

    /**
     * R (+1) and Shift+R (-1) go to the start of the next or the previous point and play it.
     * Between points, the playhead decides which point is next.
     */
    private fun goToNeighborPoint(delta: Int) {
        val points = dispatcher.getCompletedPoints().sortedBy { it.startMs }
        val from = (selectedEvent() as? PointEventDto)?.point?.startMs ?: player.currentTimeMs()
        val target = if (delta > 0) points.firstOrNull { it.startMs > from } else points.lastOrNull { it.startMs < from }
        target ?: return
        selectPoint(target.id)
        player.play()
        updatePlayPauseButton()
    }

    private fun maybeShowDispatcherHint() {
        val m = dispatcher.consumeUserMessage() ?: return
        dialogs.showHint(this, m)
    }

    private fun maybeShowCommentHint() {
        val message = commentDispatcher.consumeUserMessage() ?: return
        dialogs.showHint(this, message)
    }

    private fun scheduleAutosave() {
        autosave.schedule()
    }

    private fun autosaveNow() {
        // Wait for the write: leaving the tab hands the project files to whichever view opens next.
        autosave.flush()
    }

    private fun isTextEditingFocus(): Boolean {
        val fo = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
        return (fo is javax.swing.text.JTextComponent) && fo.isEnabled && fo.isVisible && fo.isEditable
    }

    /** Up and Down change the speed only in the video area. */
    private fun isPlayerAreaFocus(): Boolean {
        val fo = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner ?: return false
        val comp = player.component
        return fo === comp || SwingUtilities.isDescendingFrom(fo, comp)
    }

    // Expose manual save for File -> Save All integration
    fun saveNow() {
        autosaveNow()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        replayEditor?.cancel()
        idleUiTimer.stop()
        detectTab?.close()
        detectReview?.close()
        keybindings?.uninstall()
        keybindings = null
        dispatcher.onPointsChanged = null
        commentDispatcher.onCommentsChanged = null
        commentDrag.dispose()
        replayCommentTicker.stop()
        unsubscribeAdjustments?.invoke()
        unsubscribeAdjustments = null
        autosave.flushAndClose()
        adjustments.flush()
        player.onTimeChanged = null
        player.onStatusChanged = null
        player.onReady = null
        player.onPlaybackRestart = null
        player.setPreviewOverlay(null)
        player.close()
    }

    /** The EDL to write and the project folder that it belongs to. */
    private class EdlSnapshot(val projectDir: String, val edl: EdlV1)

    private companion object {
        const val VIDEO_CARD = "video"
        const val BUSY_CARD = "busy"

        /** A81: as SNAP_MS of the Adjust tab, an end of the trim this close to the video start or end is no trim. */
        const val TRIM_SNAP_MS = 100L

        /** A point stays active while the playhead is this close to it. */
        const val NEAR_POINT_MS = 2_000L

        /** The id of a new comment in the dialog preview. Saved comments have positive ids. */
        const val NEW_COMMENT_PREVIEW_ID = -1

        /** How often the video shows the changes of the replay comments during a still frame. */
        const val REPLAY_COMMENT_TICK_MS = 40

        val POINT_ROW_HINT: String get() = tr("points.hint.pointRow")
    }
}
