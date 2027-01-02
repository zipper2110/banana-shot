package org.litvin.ui.tabs.points

import java.awt.Component
import org.litvin.ui.commons.ErrorTexts
import org.litvin.AssOverlayWriter
import org.litvin.OverlaySpan
import org.litvin.ScoreboardComponent
import org.litvin.ScoreboardTimelineBuilder
import org.litvin.ScoreboardTiming
import org.litvin.export.ExportPlanner
import org.litvin.export.narrator.MotionClock
import org.litvin.export.narrator.NarratorPopup
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardLayouts
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.export.watermark.WatermarkPlace
import org.litvin.export.watermark.WatermarkPreview
import org.litvin.narration.NarrationCue
import org.litvin.narration.NarrationPlace
import org.litvin.narration.Narrator
import org.litvin.narration.cueAt
import org.litvin.points.CommentV1
import org.litvin.points.PointV1
import org.litvin.scoring.ClipKind
import org.litvin.scoring.ClipOutcome
import org.litvin.scoring.ClipOutcomes
import org.litvin.scoring.Ending
import org.litvin.scoring.EndingChoice
import org.litvin.scoring.ErrorKind
import org.litvin.scoring.ServePacks
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetails
import org.litvin.scoring.PointEndings
import org.litvin.scoring.ScoringMode
import org.litvin.scoring.ServerChanges
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.DisabledAnalytics
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScorePairV1
import org.litvin.scoring.SetGamesV1
import org.litvin.scoring.Sport
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.tabs.points.ui.ComputedScore
import org.litvin.ui.tabs.points.ui.EndingButtons
import org.litvin.ui.tabs.points.ui.ErrorKindStrip
import org.litvin.ui.tabs.points.ui.ErrorKindSlot
import org.litvin.ui.tabs.points.ui.ErrorKindStripState
import org.litvin.ui.tabs.points.ui.MatchEndNotice
import org.litvin.ui.tabs.points.ui.OverrideScoreDialog
import org.litvin.ui.tabs.points.ui.OverrideScoreInput
import org.litvin.ui.tabs.points.ui.PointMarks
import org.litvin.ui.tabs.points.ui.PointRowInfo
import org.litvin.ui.commons.AppShortcuts
import org.litvin.ui.commons.Palette
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.ui.tabs.points.ui.ScoreSettings
import org.litvin.ui.tabs.points.ui.ScoreSettingsDialog
import org.litvin.ui.tabs.points.ui.ScoreSettingsEditor
import org.litvin.ui.tabs.points.ui.ScoreboardSettingsDialog
import org.litvin.ui.tabs.points.ui.TimingContext
import org.litvin.ui.tabs.points.ui.ScoringButton
import org.litvin.ui.tabs.points.ui.ScorePlayers
import org.litvin.ui.tabs.points.detect.ReviewRenderer
import org.litvin.ui.tabs.points.detect.ReviewScoring
import org.litvin.ui.tabs.points.detect.ServeSide
import org.litvin.ui.tabs.points.ui.ScoringUi
import java.awt.Color
import java.awt.EventQueue
import java.awt.image.BufferedImage
import javax.swing.BorderFactory
import java.awt.event.ActionEvent
import java.awt.geom.Rectangle2D
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.KeyStroke
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.tr
import org.litvin.i18n.DisplayFormats

/**
 * The scoring of the Points tab.
 *
 * - [controls] (under the video and at the top of the side column) show the active point of the Points tab. A playhead between points shows no point.
 * - Each change reads score.json, changes the outcomes or marks, and writes the file at once.
 * - [winnerColor] gives the color strip of a point row, and [pointMarks] its game, set and serve marks.
 * - [scoreboardEvents] draws the scoreboard over the video at the playhead (see [moveTo]).
 * - The Scoring rules dialog sets the scoring mode of a tennis project (B-68, B-73). In advanced mode, the point bar
 *   shows the ending buttons, and asks "Who serves?" when the project has no serve mark (see [ServeQuestion]).
 * - [errorStrip], under the point bar, asks the error kind after an error ending when the project option is on
 *   (B-68, see [ErrorKindQuestion]). The panel adds [errorStripSlot], which keeps the space of the strip (B-72).
 * - After each change of the score file, [PointDetails.resolve] writes the winners of the aces and the double faults
 *   into the outcomes, in all modes. Thus basic mode and the scoreboard show the same score.
 *
 * The file is longer than 500 lines. The scoring keeps one state (the score file, the points, the selected point, and
 * the pending point), and each action reads and writes it through [change]. The pure rules are in other files:
 * `scoring.PointEndings`, `scoring.ServerChanges`, `scoring.ClipOutcomes`, [ScoreKeys], [ServeQuestion], [ErrorKindQuestion], and
 * [ServerChangeText]. The next split can move
 * [pointMarks] and the dialogs (Override score, Scoring rules, Scoreboard style) into their own classes.
 */
internal class PointsScoring(
    /** Previous (-1) or Next (+1): the Points tab goes to the start of that point and plays it. */
    private val onStep: (delta: Int) -> Unit,
    private val onToggleFavorite: (pointId: String) -> Unit,
    /** The score changed: the point rows paint their color strips again. */
    private val onScoreChanged: () -> Unit,
    private val onError: (String) -> Unit,
    /** The scoreboard over the video changed. */
    private val onOverlayChanged: () -> Unit,
    /** Q, W, E, an ending key, or a button. The Points tab ends a pending point first, then calls [score]. */
    private val onScoreRequest: (ScoreRequest) -> Unit,
    /** Loads the video frame at the playhead for the preview of the scoreboard style dialog. */
    private val loadFrame: ((BufferedImage?) -> Unit) -> Unit,
    private val hints: HintController = HintController.NONE,
    private val analytics: Analytics = DisabledAnalytics,
    /** The user's default scoreboard style: a new project starts with it, and each saved style updates it. */
    private val styleDefaults: ScoreboardStyleDefaults = ScoreboardStyleDefaults.NONE,
    private val appCreditRequest: AppCreditRequest = AppCreditRequest.NONE,
    /** True while the Points tab is on the screen. The hints show only then. */
    private val isActive: () -> Boolean = { true },
    /** Selects the point with this id and seeks to its start. */
    private val onGoToPoint: (pointId: String) -> Unit = {},
    /** Selects the point with this id, seeks to its start, and plays it: Ctrl+R and Ctrl+Shift+R (B-68). */
    private val onPlayPoint: (pointId: String) -> Unit = onGoToPoint,
    /** The user's default scoring mode: a new project starts with it (B-68). */
    private val modeDefaults: ScoringModeDefaults = ScoringModeDefaults.NONE,
    /** Asks the user to confirm a server change with this title and message. Returns true for "Change server". */
    private val confirmServerChange: (title: String, message: String) -> Boolean = { _, _ -> true },
    /** The serve number (1 or 2) of the start button in advanced mode, or null in basic mode (B-68). */
    private val onServeNumber: (Int?) -> Unit = {},
    /** Opens the Scoring rules dialog. Tests give a fake. */
    private val scoreSettingsEditor: ScoreSettingsEditor = ScoreSettingsDialog,
    /** Before the first Scoring rules of a project: the popup of an experimental sport, once for each sport. */
    private val onFirstScoreSettings: (Sport) -> Unit = {},
    /** Override score: the dialog gives the new score, or null on Cancel. Tests give their own answer. */
    private val overrideEditor: (Component, OverrideScoreInput) -> ScoreOverrideV1? = { parent, input -> OverrideScoreDialog.show(parent, input) },
    /** The comments of the project. The watermark keeps away from a comment that stays in its corner (B-101). */
    private val comments: () -> List<CommentV1> = { emptyList() },
    /** The length of the source video, or null when it is not known. */
    private val videoMs: () -> Long? = { null },
) {
    /**
     * The serve button and the outcome buttons, in the point bar under the video.
     * Its navigator shows the current point with Previous and Next at the top of the side column.
     */
    val controls = PointsScoringControls(
        onPrevious = { onStep(-1) },
        onNext = { onStep(+1) },
        onToggleFavorite = { selectedId?.let(onToggleFavorite) },
        onOutcome = {
            hints.dismiss(HintId.POINTS_NO_WINNER)
            onScoreRequest(ScoreRequest.Winner(it))
            showScoringKeysHint()
        },
        onSwitchServe = { switchServer() },
        onOverrideScore = { openOverride() },
        onEnding = {
            requestEnding(it, fromKey = false)
            showScoringKeysHint()
        },
        onServeAnswer = { answerServer(it) },
        onFault = { requestServeEnding(ScoreRequest.Fault) },
        onLet = { requestServeEnding(ScoreRequest.Let) },
    )

    private val serveQuestion = ServeQuestion()
    private val errorQuestion = ErrorKindQuestion()

    /**
     * The error kind strip under the point bar (B-68, "Follow-up questions"). It shows in advanced mode with the option
     * "Ask error kind" on, for the open question and for the active clip with an error ending.
     */
    val errorStrip = ErrorKindStrip(
        answers = ErrorKindQuestion.ANSWERS,
        keyOf = { ErrorKindQuestion.keyOf(it).display },
        closeKeys = Triple(AppShortcuts.POINT_START.display, AppShortcuts.NEXT_POINT.display, AppShortcuts.CANCEL_PENDING.display),
        onAnswer = { answerErrorKind(it) },
        onOpen = { openErrorQuestion() },
    )

    /**
     * The space for [errorStrip] under the point bar (B-72). It keeps the height of the strip while the project asks the
     * error kind, so that the video does not move when the strip shows or hides.
     */
    val errorStripSlot = ErrorKindSlot(errorStrip)

    private val scoreSettingsButton = ScoringButton(tr("points.scoringRules"), Material2MZ.TUNE, alignLeft = true).apply {
        name = "points-score-settings"
        toolTipText = tr("points.scoringRules.tooltip")
        addActionListener { openScoreSettings() }
    }

    /** The Scoring settings and Scoreboard style buttons, under the points list. */
    val settingsButtons: JComponent = SettingsButtonRows().apply {
        isOpaque = true
        background = Palette.BG
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(10, 12, 10, 12),
        )
        add(scoreSettingsButton)
        add(ScoringButton(tr("points.scoreboardSettings"), alignLeft = true, glyph = ScoringUi::scoreboardIcon).apply {
            name = "points-scoreboard-style"
            toolTipText = tr("points.scoreboardSettings.tooltip")
            addActionListener { openScoreboardStyle() }
        })
    }

    // The id of the point that ends the match, or null when the match did not end.
    private var matchPointId: String? = null

    /** The notice under the points list when points after the end of the match have a winner. */
    val matchEndNotice = MatchEndNotice(
        onChangeFormat = { openScoreSettings() },
        onGoToMatchPoint = { matchPointId?.let(onGoToPoint) },
    )

    // The style that the open Scoreboard style dialog shows on the video before the user saves it.
    private var previewStyle: ScoreboardSettingsV1? = null
    private fun style(): ScoreboardSettingsV1 = previewStyle ?: score.scoreboard

    /**
     * The watermark on the video of this tab and of the review (B-101). A video has it when the detection made one of its
     * points and the switch in the scoreboard settings is on.
     */
    val watermark = WatermarkPreview(::watermarkContent)

    private fun watermarkContent(): WatermarkPreview.Content? {
        if (!style().showWatermark || !WatermarkPlace.hasDetectedPoint(points)) return null
        return WatermarkPreview.Content(
            boards = spans,
            settings = style(),
            videoMs = videoMs(),
            hasReplayBadge = points.any { point -> point.replays.any { it.showBadge } },
            comments = { ExportPlanner.buildCommentOverlayTimeline(comments(), emptyList(), idleTrim = false) },
        )
    }

    private var projectDir: String? = null

    // The language of the texts in the video. The scoreboard on the video shows it (B-11 E5-T4).
    private var videoLanguage: AppLanguage = I18n.language
    private var score = ScoreV1()

    /** The sport of the project. */
    val sport: Sport get() = score.sport
    private var points: List<PointV1> = emptyList()
    private var selectedId: String? = null
    private var pending = false

    // The start and the id of the pending point. The id is the id of the point that the pending point becomes.
    private var pendingStart: Long? = null
    private var pendingId: String? = null

    // The score after each point, in the order of [points], and the server of each point.
    private var timeline: ScoringEngine.Timeline? = null

    // The packs of the clips (B-68): the serve number of each clip and of a new clip.
    private var packs: ServePacks = ServePacks.EMPTY

    // The pack rows of the points list and the navigator numbers (B-68).
    private val packRows = PointPacksCache()
    private val states: List<ScoringEngine.MatchState> get() = timeline?.statesAfterPoint.orEmpty()
    private var scene: ScoreboardScene? = null

    // The scoreboard spans in source time, the same as in a full export: each span goes from the end of the previous
    // point to the end of its point and shows the score before its point. The start and the end settings of the
    // board apply (B-63). While the match has not ended, the board stays until the video ends.
    private var spans: List<OverlaySpan> = emptyList()
    private var shownSpan: OverlaySpan? = null

    // The tag and the pop-up of the narrator at the playhead (B-71).
    private var shownTag: NarrationCue? = null
    private var shownPopup: NarrationCue? = null
    private var popupScene: NarratorPopup? = null
    private var playheadMs: Long = 0L

    /**
     * Shows the scoreboard of the playhead, as the full export shows it. The preview shows no fade: the board comes
     * and goes at the start and the end of the fades.
     */
    fun moveTo(timeMs: Long) {
        showScoreboardAt(timeMs, redraw = false)
        // The serve labels come from the pack at the playhead (B-68).
        if (score.isAdvanced && serveLabels() != shownServeLabels) render()
    }

    /**
     * Shows the scoreboard at [timeMs]. Without [redraw], the overlay does not change when the span stays the same.
     * A [redraw] always sends [onOverlayChanged], because a change of the spans or the style can remove the board
     * that the video shows now.
     */
    private fun showScoreboardAt(timeMs: Long, redraw: Boolean) {
        playheadMs = timeMs
        val span = spans.lastOrNull { it.startMs <= timeMs && timeMs < it.endMs }
        val cue = span?.cueAt(NarrationPlace.TAG, timeMs)
        val popup = span?.cueAt(NarrationPlace.POPUP, timeMs)
        if (!redraw && span == shownSpan && cue == shownTag && popup == shownPopup && (span == null) == (scene == null)) return
        shownSpan = span
        shownTag = cue
        shownPopup = popup
        scene = span?.let {
            runCatching {
                I18n.inVideo(videoLanguage) { ScoreboardLayouts.scene(ScoreboardComponent.display(it).copy(tag = cue?.line), style()) }
            }.getOrNull()
        }
        popupScene = popup?.let { cue -> runCatching { AssOverlayWriter.popup(span, cue, style()) }.getOrNull() }
        onOverlayChanged()
    }

    // The scoreboard of the review window (A82): the span and the scene that it showed last.
    private var reviewSpan: OverlaySpan? = null
    private var reviewTag: NarrationCue? = null
    private var reviewStyle: ScoreboardSettingsV1? = null
    private var reviewScene: ScoreboardScene? = null

    /**
     * The scoreboard at [timeMs] for the review window of the automatic points (A82): the same spans and the same
     * style as the board on the video of this tab, so the score follows the winners of the review. Null when no
     * board shows at that time.
     */
    fun scoreboardAt(timeMs: Long): Pair<ScoreboardScene, ScoreboardSettingsV1>? {
        val span = spans.lastOrNull { it.startMs <= timeMs && timeMs < it.endMs } ?: return null
        val style = style()
        val cue = span.cueAt(NarrationPlace.TAG, timeMs)
        if (span != reviewSpan || cue != reviewTag || style != reviewStyle) {
            reviewSpan = span
            reviewTag = cue
            reviewStyle = style
            reviewScene = runCatching {
                I18n.inVideo(videoLanguage) { ScoreboardLayouts.scene(ScoreboardComponent.display(span).copy(tag = cue?.line), style) }
            }.getOrNull()
        }
        return reviewScene?.let { it to style }
    }

    /**
     * The ASS events of the scoreboard in [area], or nothing when no point is selected. With [animated], the narrator tag
     * shows its state at the playhead. Without it, the tag shows at its place, for a paused video.
     */
    fun scoreboardEvents(area: Rectangle2D.Double, animated: Boolean = false): List<String> {
        val current = scene ?: return emptyList()
        return try {
            val clock = if (animated) clockOf(shownTag) else null
            ScoreboardAss.events(current, ScoreboardAss.place(current, style(), area.x, area.y, area.width, area.height), clock)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** The ASS events of the narrator pop-up at the playhead (B-71), as [scoreboardEvents]. */
    fun popupEvents(area: Rectangle2D.Double, animated: Boolean): List<String> {
        val popup = popupScene ?: return emptyList()
        return runCatching {
            popup.events(popup.place(style().position, area.x, area.y, area.width, area.height), if (animated) clockOf(shownPopup) else null)
        }.getOrDefault(emptyList())
    }

    private fun clockOf(cue: NarrationCue?): MotionClock? = shownSpan?.let { span -> cue?.clockAt(playheadMs - span.startMs) }

    /** True when the narrator has a tag or a pop-up at the playhead. */
    val hasNarrator: Boolean get() = shownTag != null || shownPopup != null

    /** True when a tag or a pop-up of the narrator moves at the playhead, so the video must show each step. */
    fun isNarratorMoving(): Boolean {
        val tag = clockOf(shownTag)?.let { scene?.part?.motion?.isMoving(it) } ?: false
        return tag || clockOf(shownPopup)?.let { popupScene?.isMoving(it) } ?: false
    }

    /**
     * Reads score.json of the project again, for example when the tab opens. A new project gets the scoreboard style
     * that the user saved last for the sport of the project. The scoreboard on the video shows the texts in [videoLanguage].
     */
    fun load(dir: String?, videoLanguage: AppLanguage = I18n.language) {
        projectDir = dir
        this.videoLanguage = videoLanguage
        val exists = dir != null && ScoreIO.existsForProjectDir(dir)
        serveQuestion.close()
        errorQuestion.close()
        score = readScore() ?: ScoreV1()
        refresh()
        if (dir != null && (!exists || score.useDefaultScoreboard)) {
            val style = runCatching { styleDefaults.load(score.sport) }.getOrNull()
            // The free version gives a new project basic mode, also when the default of the paid version is advanced.
            val mode = runCatching { modeDefaults.load() }.getOrDefault(ScoringMode.BASIC).orAvailable()
            val askErrorKind = runCatching { modeDefaults.loadAskErrorKind() }.getOrDefault(false)
            change {
                it.copy(
                    // Each sport has its own default style. Without a default, a new table tennis project gets the
                    // table tennis style (TT-24).
                    scoreboard = style ?: it.scoreboard.forNewProject(it.sport), scoringMode = mode, askErrorKind = askErrorKind,
                    useDefaultScoreboard = false,
                )
            }
        }
    }

    /**
     * The tab is on the screen: the serve hint can show. The first time the tab opens for a project,
     * the Scoring settings open, so that the user sets the names and the format.
     */
    fun onActivated() {
        showServeMarkHint()
        EventQueue.invokeLater(::showNoWinnerHint)
        // Open the dialog after the tab is on the screen.
        EventQueue.invokeLater { if (isActive()) promptScoreSettings() }
    }

    /** Removes the hints of the scoring controls from the screen. They show again at their next trigger. */
    fun onDeactivated() {
        hints.hide(HintId.SCORE_SETTINGS)
        hints.hide(HintId.SCORING_KEYS)
        hints.hide(HintId.SERVE_MARK)
        hints.hide(HintId.POINTS_NO_WINNER)
        KeyHint.entries.forEach { hints.hide(it.id) }
    }

    fun setPoints(newPoints: List<PointV1>) {
        // A clip of zero length comes before a clip that starts at the same time, as in the packs (B-68).
        points = newPoints.sortedWith(compareBy({ it.startMs }, { it.endMs }))
        if (points.none { it.id == selectedId }) selectedId = null
        refresh()
        // A deleted or a moved point can move the server, and thus the winner of an ace or a double fault (B-68).
        if (projectDir != null && PointDetails.resolveOutcomes(points, score) != score.outcomes) change { it }
    }

    /** A null id shows no point. */
    fun select(pointId: String?) {
        if (pointId == selectedId) return
        selectedId = pointId
        syncErrorQuestion()
        render()
    }

    /**
     * A point waits for its end while [start] is not null: the outcome buttons then end the point. [id] is the id of
     * the point that the pending point becomes. When the user cancels the pending point, its serve mark goes away.
     */
    fun setPending(start: Long?, id: String?) {
        if ((start != null) == pending && start == pendingStart && id == pendingId) return
        val old = pendingId
        pending = start != null
        pendingStart = start
        pendingId = id
        if (old != null && old != id && points.none { it.id == old } && old in score.serverMarks) {
            change { it.copy(serverMarks = it.serverMarks - old) }
        } else {
            render()
        }
    }

    /**
     * Enter (or the old key C) or the start button tries to start a point (B-68). Advanced mode needs the server.
     * While the server is not known, no point starts: the point bar asks "Who serves?", and a toast tells the user to
     * answer first. Returns false when no point must start.
     */
    fun allowsPointStart(): Boolean {
        if (serveQuestion.allowsPointStart(score.isAdvanced, serverKnown())) return true
        render()
        if (isActive()) hints.notice(controls, tr("points.notice.serverFirst"))
        return false
    }

    /** C started the pending point (B-68). In advanced mode with no known server, the point bar asks "Who serves?". */
    fun onPointStart() {
        // C closes the error kind question without an answer (B-68).
        errorQuestion.close()
        val id = pendingId ?: return
        val answer = serveQuestion.onPointStart(score.isAdvanced, serverKnown())
        if (answer != null) markNewServer(id, answer) else render()
    }

    fun winnerColor(pointId: String): Color = when (score.outcomeOf(pointId)) {
        Outcome.P1 -> players().p1Color
        Outcome.P2 -> players().p2Color
        Outcome.NONE -> Palette.NEUTRAL_LIGHT
    }

    /** The pack number, the pack position, and the label of a point row in advanced mode (B-68), or null. */
    fun pointRowInfo(pointId: String): PointRowInfo? = packRows.of(points, score).row(pointId)

    /** True for a fault clip and a let clip in advanced mode. The timeline shows them dimmed (B-68). */
    fun isDimmedClip(pointId: String): Boolean = packRows.of(points, score).isDimmed(pointId)

    /**
     * The MATCH badge, the serve mark and the after-match state of a point. The user (2026-12-15, "Game rows on the
     * Points tab"): the end of a game and the end of a set are game rows between the points ([listGameMarks]), as in the
     * review window, so the row has no GAME or SET badge. The match point keeps its trophy: the game row after it is a
     * set row and does not tell the end of the match.
     */
    fun pointMarks(pointId: String): PointMarks? {
        val index = points.indexOfFirst { it.id == pointId }
        if (index < 0) return null
        val players = players()
        val state = states.getOrNull(index)
        val afterMatch = timeline?.stateBefore(index)?.matchEnded == true
        val matchPoint = state?.matchEnded == true && !afterMatch
        val milestone = if (matchPoint) Milestone.MATCH to matchWinner(state) else null
        val server = when (score.serverMarks[pointId]) {
            Outcome.P1 -> 1
            Outcome.P2 -> 2
            else -> null
        }
        val overridden = score.scoreOverrides[pointId]?.isEmpty() == false
        if (milestone == null && server == null && !overridden && !afterMatch) return null
        // A match that ends in a draw (a total points match) has no winner color.
        val milestoneColor = milestone?.second?.let(players::color) ?: Palette.FG
        return PointMarks(
            milestone = milestone?.let { DisplayFormats.upper(tr("points.badge.match")) },
            milestoneIsSet = milestone != null,
            milestoneColor = milestoneColor,
            milestoneOnColor = if (milestone != null) ScoringUi.onPlayer(milestoneColor) else Palette.BG,
            milestoneTip = milestone?.let { (_, player) ->
                if (player == null) tr("points.badge.match.draw.tooltip") else tr("points.badge.match.tooltip", "name" to players.name(player))
            }.orEmpty(),
            serveColor = server?.let(players::color),
            serveOnBadge = server?.let { ScoringUi.needsBadge(players.color(it)) } ?: false,
            serveTip = server?.let { tr("points.serveMark.tooltip", "name" to players.name(it)) }.orEmpty(),
            overridden = overridden,
            afterMatch = afterMatch,
            matchPoint = matchPoint,
        )
    }

    /** The badge at the right end of a point row: only the match point has one. */
    private enum class Milestone { MATCH }

    /** The side that won the match, or null for a draw. The sets decide; without sets, the points decide. */
    private fun matchWinner(state: ScoringEngine.MatchState): Int? = when {
        state.setsP1 != state.setsP2 -> if (state.setsP1 > state.setsP2) 1 else 2
        state.p1Pts != state.p2Pts -> if (state.p1Pts > state.p2Pts) 1 else 2
        else -> null
    }

    /** Q, W, E and the ending keys give the score. R and Shift+R go to the next and the previous point and play it. S switches the server. */
    fun installKeys(target: JComponent, isTextEditingFocus: () -> Boolean) {
        fun bind(key: String, name: String, action: () -> Unit) {
            val stroke = KeyStroke.getKeyStroke(key)
            listOf(JComponent.WHEN_IN_FOCUSED_WINDOW, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .forEach { target.getInputMap(it).put(stroke, name) }
            target.actionMap.put(name, object : AbstractAction() {
                override fun actionPerformed(e: ActionEvent?) {
                    if (!isTextEditingFocus()) action()
                }
            })
        }
        // Q, W, E, the ending keys, X, and L: the same keys as in the review window (A85). Z has two buttons, one in
        // each group (B-76): the key selects the button that the server can use.
        ScoringKeys.of(
            onWinner = { onScoreRequest(ScoreRequest.Winner(it)) },
            onEnding = { choices -> requestEnding(choiceFor(choices, endingServer()), fromKey = true) },
            onFault = { requestServeEnding(ScoreRequest.Fault) },
            onLet = { requestServeEnding(ScoreRequest.Let) },
        ).forEach { bind(it.stroke, it.name, it.action) }
        bind(AppShortcuts.NEXT_POINT.keyStroke, "points.nextPoint") {
            // R closes the error kind question without an answer (B-68).
            closeErrorQuestion()
            onStep(+1)
            hints.dismiss(HintId.SCORING_KEYS)
        }
        bind(AppShortcuts.PREVIOUS_POINT.keyStroke, "points.previousPoint") {
            closeErrorQuestion()
            onStep(-1)
            hints.dismiss(HintId.SCORING_KEYS)
        }
        bind(AppShortcuts.SWITCH_SERVE.keyStroke, "points.switchServe") { switchServer() }
        bind(AppShortcuts.NEXT_PACK.keyStroke, "points.nextPack") { goToPack(+1) }
        bind(AppShortcuts.PREVIOUS_PACK.keyStroke, "points.previousPack") { goToPack(-1) }
    }

    /** Ctrl+R and Ctrl+Shift+R (B-68): the first clip of the next or the previous pack. Basic mode does as R and Shift+R. */
    private fun goToPack(delta: Int) {
        hints.dismiss(HintId.SCORING_KEYS)
        closeErrorQuestion()
        val current = packRows.of(points, score)
        if (!current.advanced) return onStep(delta)
        current.packTarget(selectedId, playheadMs, delta)?.let(onPlayPoint)
    }

    /**
     * Gives [outcome] to the point with [pointId]. The point becomes the selected point.
     * When the user did not see the Scoring settings of the project yet, they open before the score.
     */
    fun score(request: ScoreRequest, pointId: String) {
        if (points.none { it.id == pointId }) return
        selectedId = pointId
        promptScoreSettings()
        when (request) {
            is ScoreRequest.Winner -> setOutcome(request.outcome)
            is ScoreRequest.WithEnding -> setEnding(request.choice)
            ScoreRequest.Fault -> setServeEnding(Ending.SERVE_FAULT)
            ScoreRequest.Let -> setServeEnding(Ending.LET)
        }
        // An error ending opens the error kind question when the option is on (B-68, "Follow-up questions").
        if (request is ScoreRequest.WithEnding) {
            errorQuestion.onEnding(asksErrorKind(), pointId, score.detailOf(pointId).ending)
            render()
        }
        showServeMarkHint()
    }

    /**
     * X or L (B-68). They work only in advanced mode. X does not work while the point bar asks "Who serves?", because
     * the double fault needs the server.
     */
    private fun requestServeEnding(request: ScoreRequest) {
        if (!score.isAdvanced) return
        if (request == ScoreRequest.Fault && serveQuestion.isOpen) return
        onScoreRequest(request)
    }

    /** True when the pack at [timeMs] already has a fault clip or a let clip. Then X with no point adds no clip (B-68). */
    fun packAtHasServeClip(timeMs: Long): Boolean = packs.packAtHasServeClip(timeMs)

    /** Shows the toast of a key that did nothing (B-68, "Hints"), above the point bar. */
    fun showKeyHint(hint: KeyHint) {
        if (!isActive()) return
        hints.toast(hint.id, controls, hint.message)
    }

    /**
     * The outcome of the clip with [pointId] for the Edit dialog, or null in basic mode: then the dialog shows no
     * outcome (B-68, "Corrections").
     */
    fun outcomeForm(pointId: String): PointOutcomeForm? {
        if (!score.isAdvanced) return null
        val index = points.indexOfFirst { it.id == pointId }
        val point = points.getOrNull(index) ?: return null
        val clip = packs.of(pointId)
        return PointOutcomeForm(
            current = ClipOutcomes.current(score, pointId),
            serve = clip?.serve,
            doubleFault = clip?.kind == ClipKind.DOUBLE_FAULT,
            server = timeline?.serverOfPoint?.getOrNull(index),
            p1Name = players().p1Name,
            p2Name = players().p2Name,
            zeroLength = PointEndings.isZeroLength(point),
        )
    }

    /** The Edit dialog of advanced mode gave the clip with [pointId] a new outcome (B-68). */
    fun editOutcome(pointId: String, outcome: ClipOutcome) {
        val point = points.firstOrNull { it.id == pointId } ?: return
        if (!score.isAdvanced || !ClipOutcomes.allows(point, outcome)) return
        if (ClipOutcomes.current(score, pointId) == ClipOutcomes.normalized(outcome)) return
        change { ClipOutcomes.apply(it, pointId, outcome) }
        judged(pointId)
    }

    /**
     * An ending key or button (B-68). It works only in advanced mode and after the answer to "Who serves?". The ace and
     * the unreturned serve work only for the server of the pending point or of the selected point.
     * While the error kind question is open, a digit key ([fromKey]) answers the question and selects no ending. A
     * click on an ending button closes the question and selects the ending.
     */
    private fun requestEnding(choice: EndingChoice, fromKey: Boolean) {
        if (errorQuestion.isOpen) {
            if (fromKey) {
                when (val result = errorQuestion.onKey(EndingButtons.keyOf(choice))) {
                    is ErrorKindKey.Answer -> setErrorKind(result.pointId, result.kind)
                    ErrorKindKey.Ignored -> Unit
                    ErrorKindKey.SelectsEnding -> Unit
                }
                return
            }
            closeErrorQuestion()
        }
        if (!score.isAdvanced || serveQuestion.isOpen) return
        if (!PointEndings.isAvailable(choice, endingServer())) return
        onScoreRequest(ScoreRequest.WithEnding(choice))
    }

    /** The server of the clip that an ending key changes: the pending point, or else the selected point. */
    private fun endingServer(): Int? = if (pending) pendingServer() else timeline?.serverOfPoint?.getOrNull(selectedIndex())

    /** The server of the pending point: the engine computes it with a point at the pending start. */
    private fun pendingServer(): Int? {
        val id = pendingId ?: return null
        val start = pendingStart?.toInt() ?: return null
        val virtual = PointV1(id = id, startMs = start, endMs = start + 1)
        val all = (points + virtual).sortedBy { it.startMs }
        return runCatching { timelineOf(score, all).serverOfPoint.getOrNull(all.indexOf(virtual)) }.getOrNull()
    }

    /** True when a point or the pending point has a serve mark. Then the engine knows the server of each point. */
    private fun serverKnown(): Boolean = score.serverMarks.keys.any { id -> id == pendingId || points.any { it.id == id } }

    /** True when advanced mode asks the error kind after an error ending: the project option is on (B-68). */
    private fun asksErrorKind(): Boolean = score.isAdvanced && score.askErrorKind

    /** True when the clip with [pointId] has an error ending: a forced or an unforced error. */
    private fun isErrorClip(pointId: String?): Boolean =
        pointId != null && points.any { it.id == pointId } && score.detailOf(pointId).ending?.isError == true

    /** Closes the error kind question when it does not apply any more. See [ErrorKindQuestion.sync]. */
    private fun syncErrorQuestion() = errorQuestion.sync(asksErrorKind(), isErrorClip(errorQuestion.target), selectedId)

    /**
     * Esc (B-68): closes the open error kind question. Returns true when Esc closed it. Then Esc does nothing more, and
     * the pending point stays.
     */
    fun onEscape(): Boolean {
        if (!errorQuestion.onEscape()) return false
        render()
        return true
    }

    /** C, R, Shift+R, Ctrl+R, or a click on an ending button closes the question without an answer. */
    private fun closeErrorQuestion() {
        if (!errorQuestion.isOpen) return
        errorQuestion.close()
        render()
    }

    /** A click on the strip: the question opens again for the clip of the strip. Then the digit keys answer it. */
    private fun openErrorQuestion() {
        val pointId = errorStripClip() ?: return
        errorQuestion.open(pointId)
        render()
    }

    /** A click on an answer of the strip: sets or changes the error kind of the clip of the strip. */
    private fun answerErrorKind(kind: ErrorKind) {
        val pointId = errorStripClip() ?: return
        errorQuestion.close()
        setErrorKind(pointId, kind)
    }

    /** Gives [kind] to the error of the clip with [pointId]. The question is closed. */
    private fun setErrorKind(pointId: String, kind: ErrorKind) {
        if (!isErrorClip(pointId)) return render()
        val detail = score.detailOf(pointId)
        if (detail.errorKind == kind) return render()
        change { it.withDetail(pointId, it.detailOf(pointId).copy(errorKind = kind)) }
    }

    /** The clip of the error kind strip, or null when the strip does not show. */
    private fun errorStripClip(): String? = errorQuestion.stripClip(asksErrorKind(), selectedId, isErrorClip(selectedId))


    /** The answer to "Who serves?": the serve mark of the pending point, or of the selected point. */
    private fun answerServer(player: Int) {
        val mark = serveQuestion.answer(player, pendingId ?: selectedId)
        if (mark != null) markNewServer(mark.first, mark.second) else render()
    }

    private fun markNewServer(pointId: String, player: Int) {
        change { it.copy(serverMarks = it.serverMarks + (pointId to if (player == 1) Outcome.P1 else Outcome.P2)) }
        hints.dismiss(HintId.SERVE_MARK)
    }

    /**
     * Opens the Scoring settings one time for each project: when the tab first opens, or before the first score.
     * When the dialog closes, a balloon points at the Scoring settings button.
     */
    private fun promptScoreSettings() {
        if (projectDir == null || score.scoreSettingsReviewed) return
        // Set the flag first, so that a Cancel does not open the dialog again.
        change { it.copy(scoreSettingsReviewed = true) }
        onFirstScoreSettings(score.sport)
        openScoreSettings()
        if (isActive()) hints.show(HintId.SCORE_SETTINGS, scoreSettingsButton, SCORE_SETTINGS_HINT, HintBalloon.Placement.ABOVE)
    }

    /** After a click on a winner button: R and Shift+R move to the next and the previous point. */
    private fun showScoringKeysHint() {
        if (!isActive()) return
        hints.show(HintId.SCORING_KEYS, controls.navigator, SCORING_KEYS_HINT, HintBalloon.Placement.LEFT)
    }

    /**
     * The author (2026-12-18): after a review of the detection, points have no winner yet. The balloon is under the
     * winner buttons, so it does not cover the video.
     */
    private fun showNoWinnerHint() {
        if (!isActive()) return
        val reviewed = points.any { it.auto?.checked == true }
        if (!reviewed || points.none { score.outcomes[it.id] == null }) return
        hints.show(HintId.POINTS_NO_WINNER, controls.player1Button, tr("points.hint.noWinner"), HintBalloon.Placement.BELOW)
    }

    /** When 3 points have a winner and no point has a serve mark: one mark gives the serve statistics. */
    private fun showServeMarkHint() {
        if (!isActive() || score.serverMarks.isNotEmpty()) return
        val won = points.count { score.outcomes[it.id] == Outcome.P1 || score.outcomes[it.id] == Outcome.P2 }
        if (won < SERVE_HINT_POINTS) return
        hints.show(HintId.SERVE_MARK, controls.serveButton, SERVE_MARK_HINT, HintBalloon.Placement.ABOVE)
    }

    /**
     * S or the serve button: the other side serves the selected point. Without a known server, side 1 serves.
     * When the change gives a new winner to an ace or a double fault, the user confirms it first (B-68).
     */
    private fun switchServer() = switchServerAt(selectedIndex())

    /** S in the review window: the other side serves the clip with [pointId], as [switchServer] does. */
    fun switchServerOf(pointId: String) = switchServerAt(points.indexOfFirst { it.id == pointId })

    /**
     * A197 window check: [player] (1 or 2) serves the clip with [pointId] (the first-server question of the review).
     * Unlike [switchServerOf], it does not toggle: before the first server mark the score has no server, and a toggle
     * then always gave player 1. Nothing changes when the score already gives [player].
     */
    fun setServerOf(pointId: String, player: Int) {
        val index = points.indexOfFirst { it.id == pointId }
        if (index < 0 || timeline?.serverOfPoint?.getOrNull(index) == player) return
        setServerAt(index, if (player == 2) Outcome.P2 else Outcome.P1)
    }

    /**
     * Before the clip with [pointId] is deleted: its server mark goes to the next clip, with the server that the
     * score gives that clip now. Thus the score keeps its servers when the user declines the clip with the server
     * mark of the import.
     */
    fun moveServerMarkFrom(pointId: String) {
        if (pointId !in score.serverMarks) return
        val index = points.indexOfFirst { it.id == pointId }
        val next = points.getOrNull(index + 1)
        val server = timeline?.serverOfPoint?.getOrNull(index + 1)
        change { current ->
            val without = current.serverMarks - pointId
            if (next == null || server == null || next.id in without) current.copy(serverMarks = without)
            else current.copy(serverMarks = without + (next.id to if (server == 1) Outcome.P1 else Outcome.P2))
        }
    }

    /** The server (1 or 2) of the clip with [pointId] in the score, or null when the score has no server mark. */
    fun serverOf(pointId: String): Int? = timeline?.serverOfPoint?.getOrNull(points.indexOfFirst { it.id == pointId })

    /**
     * The serve side of the clip with [pointId] in the score (A87): deuce after an even count of points in its game, ad
     * after an odd count; a tie-break uses its own count. Null when the score gives no side: manual scoring, a deciding
     * point (the receiver chooses the side), or a clip after the end of the match.
     */
    fun serveSideOf(pointId: String): ServeSide? {
        val index = points.indexOfFirst { it.id == pointId }
        val line = timeline ?: return null
        val rules = score.rules.normalized()
        if (index < 0 || rules.manualScoring) return null
        val before = line.stateBefore(index)
        if (before.matchEnded || ScoringEngine.isDecidingPoint(before, rules)) return null
        return ServeSide.afterPoints(before.p1Pts + before.p2Pts)
    }

    private fun switchServerAt(index: Int) =
        setServerAt(index, if (timeline?.serverOfPoint?.getOrNull(index) == 1) Outcome.P2 else Outcome.P1)

    /** [next] serves the clip at [index]; the user confirms when the change gives other points new winners. */
    private fun setServerAt(index: Int, next: Outcome) {
        val point = points.getOrNull(index) ?: return
        if (!PointEndings.canScore(point, score)) return
        val preview = runCatching { ServerChanges.preview(points, score, withServer(score, index, point, next)) }.getOrNull()
        if (preview != null) {
            val message = ServerChangeText.message(preview, players(), score.sport)
            if (!confirmServerChange(tr("points.serverChange.title"), message)) return
        }
        change { withServer(it, index, point, next) }
        if (score.serverMarks.isNotEmpty()) hints.dismiss(HintId.SERVE_MARK)
    }

    /** [current] with [server] on the point at [index]. A mark that only repeats the computed server is not kept. */
    private fun withServer(current: ScoreV1, index: Int, point: PointV1, server: Outcome): ScoreV1 {
        val serverNumber = if (server == Outcome.P1) 1 else 2
        return when {
            current.serverMarks[point.id] == server -> current.copy(serverMarks = current.serverMarks - point.id)
            timelineOf(current).serverOfPoint.getOrNull(index) == serverNumber -> current
            else -> {
                val without = current.serverMarks - point.id
                val computed = timelineOf(current.copy(serverMarks = without)).serverOfPoint.getOrNull(index)
                current.copy(serverMarks = if (computed != serverNumber) without + (point.id to server) else without)
            }
        }
    }

    /**
     * Opens Override score for the selected point. The dialog shows the score after the point without its override.
     * Save keeps the typed parts; an empty override removes the override of the point.
     */
    private fun openOverride(pointId: String? = selectedId, parent: JComponent = controls) {
        val index = points.indexOfFirst { it.id == pointId }
        val point = points.getOrNull(index) ?: return
        val current = score.scoreOverrides[point.id] ?: ScoreOverrideV1()
        val withoutThis = score.copy(scoreOverrides = score.scoreOverrides - point.id)
        val computedLine = runCatching { timelineOf(withoutThis) }.getOrNull() ?: return
        val state = computedLine.statesAfterPoint.getOrNull(index) ?: return
        val sets = computedLine.setsAfterPoint.getOrNull(index).orEmpty().map { set ->
            if (set.tiebreak) SetGamesV1(set.p1, set.p2, set.tiebreakP1, set.tiebreakP2) else SetGamesV1(set.p1, set.p2)
        }
        val rules = score.rules.normalized()
        val players = players()
        val input = OverrideScoreInput(
            pointNumber = index + 1,
            computed = ComputedScore(sets, ScorePairV1(state.gamesP1, state.gamesP2), ScorePairV1(state.p1Pts, state.p2Pts)),
            current = current,
            p1Name = players.p1Name,
            p2Name = players.p2Name,
            p1Color = players.p1Color,
            p2Color = players.p2Color,
            // Table tennis: the "sets" are the finished games with their points. A game has no games inside it.
            showSets = rules.manualScoring || rules.structure == MatchStructure.SETS || rules.isRallyGames,
            showGames = rules.manualScoring || rules.structure == MatchStructure.SETS || rules.structure == MatchStructure.GAMES_ONLY,
            maxSets = when {
                rules.isRallyGames -> if (rules.hasMatchEnd()) rules.bestOfSets else MAX_GAMES
                rules.manualScoring || !rules.hasMatchEnd() -> MAX_SETS
                else -> rules.bestOfSets
            },
            rallyGames = rules.isRallyGames,
            tiebreakOf = { candidate ->
                val trial = withoutThis.copy(scoreOverrides = withoutThis.scoreOverrides + (point.id to candidate))
                runCatching { timelineOf(trial).statesAfterPoint.getOrNull(index)?.isTiebreak }.getOrNull() ?: state.isTiebreak
            },
        )
        val result = overrideEditor(parent, input) ?: return
        change {
            val overrides = if (result.isEmpty()) it.scoreOverrides - point.id else it.scoreOverrides + (point.id to result)
            it.copy(scoreOverrides = overrides)
        }
    }

    private fun timelineOf(s: ScoreV1, of: List<PointV1> = points) =
        ScoringEngine.timeline(of, s.outcomes, s.rules.normalized(), s.manualMarks(), s.serverMarks)

    private fun openScoreSettings() {
        val current = ScoreSettings(
            player1Name = score.player1Name,
            player2Name = score.player2Name,
            player1ColorHex = score.player1ColorHex,
            player2ColorHex = score.player2ColorHex,
            rules = score.rules,
            sport = score.sport,
            scoringMode = score.scoringMode,
            askErrorKind = score.askErrorKind,
        )
        val result = scoreSettingsEditor.edit(controls, current) ?: return
        val wasAdvanced = score.isAdvanced
        if (result.sport != score.sport) analytics.record(AnalyticsEvent.SportUsed(result.sport.analyticsSport()))
        change {
            it.copy(
                player1Name = result.player1Name,
                player2Name = result.player2Name,
                player1ColorHex = result.player1ColorHex,
                player2ColorHex = result.player2ColorHex,
                rules = result.rules.normalized(),
                sport = result.sport,
                // A mode change deletes no data (B-68). "Ask error kind" off closes the question.
                scoringMode = result.scoringMode,
                askErrorKind = result.askErrorKind,
                scoreSettingsReviewed = true,
            )
        }
        if (score.isAdvanced != wasAdvanced) {
            serveQuestion.onModeSelected(score.isAdvanced, serverKnown())
            render()
        }
    }

    /**
     * The video shows each change of the dialog at once; Cancel shows the saved style again.
     * A saved style also becomes the user's default style for new projects.
     */
    private fun openScoreboardStyle() {
        val sample = I18n.inVideo(videoLanguage) {
            ScoreboardComponent.display(
                shownSpan ?: ScoreboardSample.of(
                    sport = score.sport,
                    p1Name = score.sport.videoSideName(score.player1Name, 1),
                    p2Name = score.sport.videoSideName(score.player2Name, 2),
                    p1ColorHex = score.player1ColorHex,
                    p2ColorHex = score.player2ColorHex,
                ),
            )
        }
        val takeCreditRequest = { appCreditRequest.shouldAsk().also { ask -> if (ask) appCreditRequest.markAsked() } }
        val result = try {
            val timing = TimingContext(
                positionMs = playheadMs,
                firstPointStartMs = points.minOfOrNull { it.startMs }?.toLong(),
                lastPointEndMs = points.maxOfOrNull { it.endMs }?.toLong(),
            )
            ScoreboardSettingsDialog.show(
                controls, score.scoreboard, sample, loadFrame, takeCreditRequest, videoLanguage = videoLanguage, timing = timing,
                sport = score.sport, watermarkCorner = watermark::corner,
            ) { preview ->
                previewStyle = preview
                // The start and the end settings change the spans, so the preview builds them again.
                rebuildSpans()
            }
        } finally {
            previewStyle = null
        }
        if (result == null) {
            rebuildSpans()
            return
        }
        change { it.copy(scoreboard = result) }
        try {
            styleDefaults.save(score.sport, result)
        } catch (_: Throwable) {
            // The default style is a convenience; the project keeps its own style.
        }
    }

    private fun redrawScoreboard() = showScoreboardAt(playheadMs, redraw = true)

    private fun selectedIndex(): Int = points.indexOfFirst { it.id == selectedId }

    private fun players() = ScorePlayers(
        p1Name = score.player1Name.ifBlank { score.sport.defaultSideName(1) },
        p2Name = score.player2Name.ifBlank { score.sport.defaultSideName(2) },
        p1Color = ScoringUi.parseColor(score.player1ColorHex, Color(ScoreboardComponent.DEFAULT_PLAYER1_RGB)),
        p2Color = ScoringUi.parseColor(score.player2ColorHex, Color(ScoreboardComponent.DEFAULT_PLAYER2_RGB)),
    )

    private fun pointOf(pointId: String?): PointV1? = points.firstOrNull { it.id == pointId }

    private fun setOutcome(outcome: Outcome, pointId: String? = selectedId) {
        val point = pointOf(pointId) ?: return
        if (point.endMs <= point.startMs) return
        if (score.outcomes[point.id] != outcome) analytics.record(AnalyticsEvent.ScoreRecorded)
        change { PointEndings.withWinnerOnly(it, point.id, outcome) }
        judged(point.id)
    }

    /** An ending key of advanced mode: the new winner and the new ending of the selected point (B-68). */
    private fun setEnding(choice: EndingChoice, pointId: String? = selectedId) {
        val point = pointOf(pointId) ?: return
        if (point.endMs <= point.startMs) return
        if (score.outcomes[point.id] != choice.outcome) analytics.record(AnalyticsEvent.ScoreRecorded)
        change { PointEndings.withEnding(it, point.id, choice) }
        judged(point.id)
    }

    /** The choice of an ending key that [server] can use: Z has one choice for each server (B-76). */
    private fun choiceFor(choices: List<EndingChoice>, server: Int?): EndingChoice =
        choices.firstOrNull { PointEndings.isAvailable(it, server) } ?: choices.first()

    /**
     * X or L on the selected point (B-68): the clip becomes a fault clip or a let clip. Only a fault clip can have zero
     * length, so L does nothing on a clip of zero length.
     */
    private fun setServeEnding(ending: Ending, pointId: String? = selectedId) {
        val point = pointOf(pointId) ?: return
        if (PointEndings.isZeroLength(point) && !PointEndings.allowsZeroLength(ending)) return
        change { PointEndings.withServeEnding(it, point.id, ending) }
        judged(point.id)
    }

    /**
     * Reads score.json, applies [update], and writes the file, so that the other fields stay as they are. The winners
     * of the aces and the double faults then come from the details (B-68).
     */
    /**
     * Called after the user gave the clip with this id a winner or an ending on the Points tab: it ends the review of an
     * automatic clip. Not while the review window shows ([reviewShown]): there only an accept reviews a point (the user,
     * 2026-12-27).
     */
    var onPointJudged: ((String) -> Unit)? = null

    private fun judged(pointId: String) {
        if (review == null) onPointJudged?.invoke(pointId)
    }

    /** The names and the colors of the players now. */
    val scorePlayers: ScorePlayers get() = players()

    /** The scoring rules of the project. */
    val matchRules: org.litvin.scoring.MatchRulesV1 get() = score.rules

    /** A150: the final score that the user typed in the detection wizard, or null. */
    val finalScore: org.litvin.scoring.FinalScoreV1? get() = score.finalScore

    /**
     * A150: the names, the colors and the final score of the "Players and score" step of the detection wizard. A blank
     * name is the default name of the side. The step asked the names, so the Scoring settings do not open by themselves
     * for this project after it.
     */
    fun savePlayersScore(p1Name: String, p2Name: String, p1Color: Color, p2Color: Color, finalScore: org.litvin.scoring.FinalScoreV1?) {
        change {
            it.copy(
                player1Name = p1Name.trim().ifBlank { it.sport.defaultSideName(1) },
                player2Name = p2Name.trim().ifBlank { it.sport.defaultSideName(2) },
                player1ColorHex = org.litvin.ui.commons.ColorPickerDialog.hex(p1Color),
                player2ColorHex = org.litvin.ui.commons.ColorPickerDialog.hex(p2Color),
                finalScore = finalScore?.takeUnless { score -> score.isEmpty },
                scoreSettingsReviewed = true,
            )
        }
    }

    /**
     * A150: the New project window started the detection. The wizard asks the names, so the Scoring settings do not
     * open by themselves for this project.
     */
    fun skipScoreSettingsPrompt() {
        if (projectDir == null || score.scoreSettingsReviewed) return
        change { it.copy(scoreSettingsReviewed = true) }
        // The notice of an experimental sport shows as at the first Scoring settings.
        onFirstScoreSettings(score.sport)
    }

    val isAdvanced: Boolean get() = score.isAdvanced

    /** The winner of the clip with [pointId] in the score file. */
    fun winnerOf(pointId: String): Outcome = score.outcomeOf(pointId)

    /** A197: the outcome that the user set for the point, or null when it has none ([winnerOf] gives NONE then). */
    fun outcomeSet(pointId: String): Outcome? = score.outcomes[pointId]

    /** A197: true when a project is open, so that [setWinner] keeps the winner. */
    val canRecordWinners: Boolean get() = projectDir != null

    /** The ids of the clips after which the score has one game more (or a new set). */
    fun gameEndIds(): Set<String> {
        val states = timeline ?: return emptySet()
        val ids = LinkedHashSet<String>()
        states.statesAfterPoint.forEachIndexed { index, after ->
            val before = states.stateBefore(index)
            val games = { s: ScoringEngine.MatchState -> s.gamesP1 + s.gamesP2 + 100 * (s.setsP1 + s.setsP2) }
            if (games(after) != games(before)) points.getOrNull(index)?.let { ids += it.id }
        }
        return ids
    }

    /** The game ends and the set ends of the score, by clip id, for the points list of the review window ("Game markers"). */
    fun gameMarks(): Map<String, org.litvin.ui.tabs.points.detect.ReviewGameMarks.Mark> =
        timeline?.let { org.litvin.ui.tabs.points.detect.ReviewGameMarks.of(points.map { point -> point.id }, it) }.orEmpty()

    /**
     * The game rows of the points list of the Points tab (the user, 2026-12-15, "Game rows on the Points tab"): the
     * same rows as the review window ([gameMarks]). A table tennis game is an engine set with plain points, so its row is
     * a game row ("Game · Dima 11–7"), not a set row.
     */
    fun listGameMarks(): Map<String, org.litvin.ui.tabs.points.detect.ReviewGameMarks.Mark> {
        val marks = gameMarks()
        return if (score.rules.structure == org.litvin.scoring.MatchStructure.RALLY_GAMES) marks.mapValues { it.value.copy(set = null) } else marks
    }

    /** The name and the color of side 1 or 2, for the game rows of the points list. */
    fun sideName(side: Int): String = players().name(side)
    fun sideColor(side: Int): Color = players().color(side)

    /** The ids of the clips with a server that the user set (S), for the server check of the review window. */
    fun serverMarkIds(): Set<String> = score.serverMarks.keys

    /** The ids of the clips after which the user changed the score by hand, for the server check of the review window. */
    fun scoreOverrideIds(): Set<String> = score.scoreOverrides.keys

    /** The game of each clip and its point in a tie-break, for the server markers of the review window. */
    fun gamePlaces(): Map<String, org.litvin.ui.tabs.points.detect.ReviewGameMarks.Place> =
        timeline?.let { org.litvin.ui.tabs.points.detect.ReviewGameMarks.places(points.map { point -> point.id }, it) }.orEmpty()

    /** Gives the clip with [pointId] the winner [outcome] with no ending kind, as Q, W, and E do (the review window). */
    fun setWinner(pointId: String, outcome: Outcome) {
        val point = points.firstOrNull { it.id == pointId } ?: return
        if (point.endMs <= point.startMs || projectDir == null) return
        if (score.outcomeOf(pointId) != outcome) analytics.record(AnalyticsEvent.ScoreRecorded)
        change { PointEndings.withWinnerOnly(it, pointId, outcome) }
        judged(pointId)
    }

    /**
     * Gives each clip of [pointIds] that has a winner and no ending kind the other winner. This corrects a wrong
     * answer to "Who is at the near end?" of the automatic detection.
     */
    fun swapWinners(pointIds: Set<String>) = change { current ->
        current.copy(outcomes = current.outcomes.mapValues { (id, outcome) ->
            if (id !in pointIds || current.details[id]?.ending != null) outcome
            else when (outcome) {
                Outcome.P1 -> Outcome.P2
                Outcome.P2 -> Outcome.P1
                else -> outcome
            }
        })
    }

    /** Why the players counted the point with [pointId] differently from the video, or null. */
    fun reasonOf(pointId: String): org.litvin.scoring.ScoreReason? = score.reasons[pointId]

    fun setReason(pointId: String, reason: org.litvin.scoring.ScoreReason?) = change { it.withReason(pointId, reason) }

    private fun change(update: (ScoreV1) -> ScoreV1) {
        val dir = projectDir ?: return
        val current = readScore() ?: return
        val updated = PointDetails.resolve(points, update(current))
        if (updated != current) {
            try {
                ScoreIO.writeForProjectDir(dir, updated)
            } catch (t: Throwable) {
                onError(ErrorTexts.of(t))
                return
            }
        }
        score = updated
        refresh()
        onScoreChanged()
    }

    private fun readScore(): ScoreV1? {
        val dir = projectDir ?: return null
        return try {
            ScoreIO.readForProjectDir(dir)
        } catch (t: Throwable) {
            onError(ErrorTexts.of(t))
            null
        }
    }

    private fun refresh() {
        timeline = runCatching { timelineOf(score) }.getOrNull()
        packs = ServePacks.of(points, score.outcomes, score.details)
        serveQuestion.sync(score.isAdvanced, serverKnown())
        syncErrorQuestion()
        controls.setPlayers(players())
        render()
        rebuildSpans()
        refreshMatchEndNotice()
    }

    /** Shows the notice when points after the match point have a winner, and hides it when none have. */
    private fun refreshMatchEndNotice() {
        val matchIndex = timeline?.statesAfterPoint?.indexOfFirst { it.matchEnded } ?: -1
        matchPointId = points.getOrNull(matchIndex)?.id
        val scoredAfter = if (matchIndex < 0) {
            0
        } else {
            points.drop(matchIndex + 1).count { score.outcomes[it.id] == Outcome.P1 || score.outcomes[it.id] == Outcome.P2 }
        }
        matchEndNotice.show(matchIndex + 1, scoredAfter)
    }

    private fun render() = renderPanel()

    /** Builds [spans] again after a change of the points or the score, and shows the scoreboard of the playhead again. */
    private fun rebuildSpans() {
        spans = runCatching {
            val players = players()
            I18n.inVideo(videoLanguage) {
                ScoreboardTimelineBuilder.build(
                    points = points,
                    outcomes = score.outcomes,
                    idleTrim = false,
                    player1Name = players.p1Name,
                    player2Name = players.p2Name,
                    player1ColorHex = score.player1ColorHex,
                    player2ColorHex = score.player2ColorHex,
                    rules = score.rules.normalized(),
                    manualMarks = score.manualMarks(),
                    serverMarks = score.serverMarks,
                    sport = score.sport,
                    fullVideo = true,
                    timing = ScoreboardTiming.of(style()),
                    preview = true,
                    secondServeIds = ScoreboardTimelineBuilder.secondServeIds(points, score),
                    narration = Narrator.narrate(points, score, style().narratorLevel),
                )
            }
        }.getOrDefault(emptyList())
        redrawScoreboard()
    }

    /**
     * The serve labels (B-68): the serve number of the start button (null in basic mode), and the serve number of the
     * clip that X changes or ends.
     * - The start button uses the pack at the pending start or at the playhead.
     * - X uses the pending point, else the selected clip, else the playhead.
     */
    private fun serveLabels(): Pair<Int?, Int> {
        if (!score.isAdvanced) return null to 1
        val start = packs.serveAt(pendingStart ?: playheadMs)
        val point = points.getOrNull(selectedIndex())
        val fault = when {
            pending -> start
            point != null -> packs.of(point.id)?.serve ?: packs.serveAt(point.startMs.toLong())
            else -> start
        }
        return start to fault
    }

    // The serve labels that the point bar shows now.
    private var shownServeLabels: Pair<Int?, Int>? = null

    private fun renderPanel() {
        renderErrorStrip()
        val labels = serveLabels()
        shownServeLabels = labels
        onServeNumber(labels.first)
        val index = selectedIndex()
        val point = points.getOrNull(index)
        val advanced = score.isAdvanced
        val asking = serveQuestion.isOpen
        if (point == null) {
            controls.render(
                PointControlsState(
                    total = points.size, pending = pending, advanced = advanced, askServer = asking, endingServer = endingServer(),
                    serve = labels.second,
                ),
            )
            review?.render()
            return
        }
        controls.render(pointState(index, point, pending, endingServer(), labels.second))
        review?.render()
    }

    /** The state of the point controls for the clip [point] at [index] of [points]. */
    private fun pointState(index: Int, point: PointV1, pending: Boolean, endingServer: Int?, serve: Int) = PointControlsState(
        index = index,
        total = points.size,
        number = packRows.of(points, score).number(point.id),
        favorite = point.favorite,
        hasPrevious = index > 0,
        hasNext = index + 1 < points.size,
        outcome = score.outcomeOf(point.id),
        canScore = PointEndings.canScore(point, score),
        pending = pending,
        server = timeline?.serverOfPoint?.getOrNull(index),
        serverMarked = point.id in score.serverMarks,
        overridden = score.scoreOverrides[point.id]?.isEmpty() == false,
        advanced = score.isAdvanced,
        askServer = serveQuestion.isOpen,
        endingServer = endingServer,
        ending = EndingChoice.of(score.outcomeOf(point.id), score.detailOf(point.id).ending),
        serve = serve,
        serveEnding = score.detailOf(point.id).ending?.takeIf { it == Ending.SERVE_FAULT || it == Ending.LET },
        zeroLength = PointEndings.isZeroLength(point),
    )

    // ---- The outcome markup of the review window (A85) ----------------------------------------------------------

    // The markup of the open review window, or null. It renders again after each change of the score.
    private var review: ReviewRenderer? = null

    /**
     * The scoring of the outcome markup of the review window (A85): the same controls as the point bar, for the clip
     * that the review selects. [sync] runs before each change, so that the scoring knows the clips of the project as
     * they are now. The lab makes the markup with it ([reviewMarkup]) and gives it to [reviewShown].
     */
    fun reviewScoring(sync: () -> Unit): ReviewScoring =
        object : ReviewScoring {
            override val players: ScorePlayers get() = players()
            override val isAdvanced: Boolean get() = score.isAdvanced
            override fun stateOf(pointId: String?): PointControlsState = reviewState(pointId)
            override fun apply(request: ScoreRequest, pointId: String) {
                sync()
                reviewScore(request, pointId)
            }
            override fun answerServer(pointId: String, player: Int) {
                sync()
                if (score.isAdvanced && serveQuestion.isOpen && points.any { it.id == pointId }) markNewServer(pointId, player)
            }
            override fun overrideScore(pointId: String, parent: JComponent) {
                sync()
                openOverride(pointId, parent)
            }
            override fun endingOf(pointId: String): Ending? = score.detailOf(pointId).ending
            override fun choiceOf(choices: List<EndingChoice>, pointId: String): EndingChoice =
                choiceFor(choices, timeline?.serverOfPoint?.getOrNull(points.indexOfFirst { it.id == pointId }))
        }

    /** The markup of the review window that opened: it renders again after each change of the score. */
    fun reviewShown(markup: ReviewRenderer) {
        review = markup
    }

    /** The review window closed: its markup does not render any more. */
    fun reviewClosed(markup: ReviewRenderer) {
        if (review === markup) review = null
    }

    /** The state of the point controls for the clip with [pointId] of the review. The review has no pending point. */
    private fun reviewState(pointId: String?): PointControlsState {
        val index = points.indexOfFirst { it.id == pointId }
        val point = points.getOrNull(index)
            ?: return PointControlsState(total = points.size, advanced = score.isAdvanced, askServer = serveQuestion.isOpen)
        val server = timeline?.serverOfPoint?.getOrNull(index)
        val serve = if (score.isAdvanced) packs.of(point.id)?.serve ?: packs.serveAt(point.startMs.toLong()) else 1
        return pointState(index, point, pending = false, endingServer = server, serve = serve)
    }

    /**
     * A markup key or button of the review window on the clip with [pointId] (A85). It does as the same key in the
     * Points tab on the selected point, but the Points tab selection does not change, and the error kind question does
     * not open.
     */
    private fun reviewScore(request: ScoreRequest, pointId: String) {
        val index = points.indexOfFirst { it.id == pointId }
        if (index < 0) return
        promptScoreSettings()
        when (request) {
            is ScoreRequest.Winner -> setOutcome(request.outcome, pointId)
            is ScoreRequest.WithEnding -> {
                if (!score.isAdvanced || serveQuestion.isOpen) return
                if (!PointEndings.isAvailable(request.choice, timeline?.serverOfPoint?.getOrNull(index))) return
                setEnding(request.choice, pointId)
            }
            ScoreRequest.Fault -> if (score.isAdvanced && !serveQuestion.isOpen) setServeEnding(Ending.SERVE_FAULT, pointId)
            ScoreRequest.Let -> if (score.isAdvanced) setServeEnding(Ending.LET, pointId)
        }
    }


    /** The error kind strip: the open question, or the active clip with an error ending (B-68). */
    private fun renderErrorStrip() {
        errorStripSlot.reserved = asksErrorKind()
        val pointId = errorStripClip()
        val choice = pointId?.let { EndingChoice.of(score.outcomeOf(it), score.detailOf(it).ending) }
        errorStrip.render(
            ErrorKindStripState(
                visible = pointId != null && choice != null,
                open = errorQuestion.isOpen,
                answer = pointId?.let { score.detailOf(it).errorKind },
                ending = choice?.let(controls::endingLabel).orEmpty(),
            ),
        )
    }

    private companion object {
        /** The most sets that Override score offers in manual scoring. */
        const val MAX_SETS = 5

        /**
         * The most finished table tennis games that Override score offers in a match without an end. A practice with
         * no match end is the default since 2026-12-08, and it can have many games. The dialog then scrolls.
         */
        const val MAX_GAMES = 99

        val SCORE_SETTINGS_HINT: String get() = tr("points.hint.scoreSettings")
        val SCORING_KEYS_HINT: String get() = tr("points.hint.scoringKeys")
        val SERVE_MARK_HINT: String get() = tr("points.hint.serveMark")

        /** The serve hint shows when this number of points has a winner. */
        const val SERVE_HINT_POINTS = 3
    }
}

/** The sport for the analytics. */
internal fun Sport.analyticsSport(): AnalyticsEvent.Sport = when (this) {
    Sport.TENNIS -> AnalyticsEvent.Sport.TENNIS
    Sport.PADEL -> AnalyticsEvent.Sport.PADEL
    Sport.BEACH_TENNIS -> AnalyticsEvent.Sport.BEACH_TENNIS
    Sport.TABLE_TENNIS -> AnalyticsEvent.Sport.TABLE_TENNIS
}

/** A scoring key or button (B-68). */
internal sealed interface ScoreRequest {
    /** Q, W, or E: the winner only, with no ending. */
    data class Winner(val outcome: Outcome) : ScoreRequest

    /** An ending key of advanced mode: the winner and the ending. */
    data class WithEnding(val choice: EndingChoice) : ScoreRequest

    /** X in advanced mode: a serve fault. The second fault of a pack is the double fault. */
    data object Fault : ScoreRequest

    /** L in advanced mode: a let. */
    data object Let : ScoreRequest
}
