package org.litvin.ui.tabs.points.detect

import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.export.watermark.WatermarkPreview
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.ui.tabs.points.ui.ScorePlayers

/**
 * What a review window needs from the Points tab (A197): the points, their bounds, delete, add and review. The
 * release review ([RoughReview]) needs only this; the lab review needs [ReviewHost]. Each change goes into the
 * project at once.
 */
internal interface ReviewPoints {
    val players: ScorePlayers

    /** All clips of the project, in time order. */
    fun points(): List<PointV1>

    /** A197 F5: the match range of the project (its trim) in ms, or null for the whole video. Label mode uses only it. */
    val matchRangeMs: LongRange?
        get() = null

    fun winnerOf(pointId: String): Outcome

    /**
     * A197: the outcome that the user set for the clip (P1, P2, or [Outcome.NONE] for "No winner"), or null when the
     * clip has none. A Rough run sets none.
     */
    fun winnerSet(pointId: String): Outcome? = null

    /**
     * A197 item 17 (the user, 2026-12-13): the controls of the point bar of the Points tab for the review (the serve
     * button, the winner buttons with Q, W, E, and Override score), the same part as in the lab review. Null when no
     * project is open: the review then shows no markup. [onScoreChanged] runs after each change of the score, for
     * example after Override score, so that the review shows the new score at once.
     */
    fun markup(onScoreChanged: () -> Unit): ReviewMarkup? = null

    /** The review window closed: [markup] does not show any more. */
    fun markupClosed(markup: ReviewMarkup) {}

    /** The serve button or S: the other player serves the clip, as S in the Points tab. The next points follow. */
    fun switchServer(pointId: String) {}

    /** The star of a row or A: the clip becomes a favorite or stops being one, as in the Points tab. */
    fun toggleFavorite(pointId: String) {}

    /**
     * A197 window check: [player] (1 or 2) serves the clip, as the user answers the first-server question. The result
     * does not depend on the server that the score gives now (none before the first server mark). The next points follow.
     */
    fun setServer(pointId: String, player: Int) {}

    /**
     * A197 item 19 (the user, 2026-12-13): the game ends and the set ends of the project score ([ReviewGameMarks.of]), by
     * clip id: the user's winners, servers and overrides, as in the Points tab. Not the detection.
     */
    fun gameMarks(): Map<String, ReviewGameMarks.Mark> = emptyMap()

    /** A197 item 19: the server (1 or 2) of the clip in the project score, or null when the score has no server. */
    fun serverOf(pointId: String): Int? = null

    /**
     * Sets the mark "accepted with its game" of the clips [pointIds] that the user did not check
     * ([org.litvin.points.AutoMarkV1.gameAccepted]). Returns the ids of the changed clips.
     */
    fun setGameAccepted(pointIds: Collection<String>, accepted: Boolean): Set<String> = emptySet()

    /** The server marks of the project score: the server (1 or 2) of each clip with a mark, by clip id. */
    fun serverMarks(): Map<String, Int> = emptyMap()

    /** The ids of the clips after which the user typed the score ("Override score", an override that is not empty). */
    fun scoreSetIds(): Set<String> = emptySet()

    /** The manager (2026-12-18): true when the project score has a server mark (the user said who serves at a point). */
    fun hasServerMark(): Boolean = false

    /** A197 item 20: the game of each clip in the project score, and its point in a tie-break ([ReviewGameMarks.places]). */
    fun gamePlaces(): Map<String, ReviewGameMarks.Place> = emptyMap()

    /**
     * The rules of the match of the project score, or null when the host has no score. The review groups the list of an
     * Advanced result by games only for the rules that [ReviewGameFit] knows.
     */
    fun matchRules(): org.litvin.scoring.MatchRulesV1? = null

    /** A197 item 23: the serve side of the clip in the project score ([PointsScoring.serveSideOf]), or null. */
    fun serveSideOf(pointId: String): ServeSide? = null

    /**
     * A197 item 12 (the user, 2026-12-13): the scoreboard at [timeMs], with the scene and the style of the scoreboard of
     * the Points tab, so the score follows the winners. Null when no board shows at that time.
     */
    fun scoreboardAt(timeMs: Long): Pair<ScoreboardScene, ScoreboardSettingsV1>? = null

    /** The watermark of the Points tab (B-101). Null for a host with no project video. */
    val watermark: WatermarkPreview? get() = null

    /**
     * Moves the start and the end of the clip. Returns false when the project does not accept the new times. The clip
     * can go over another clip (the user, 2026-12-17).
     */
    fun setBounds(pointId: String, startMs: Long, endMs: Long): Boolean

    fun deletePoint(pointId: String)

    /** Deletes an automatic clip that the user declined (a false rally), and records it for the lab. */
    fun declinePoint(pointId: String) = deletePoint(pointId)

    /** A197 item 31: deletes the automatic clip with a delete reason of label mode ("fault" or "other"). */
    fun declinePoint(pointId: String, reason: String?) = declinePoint(pointId)

    /** Puts back a deleted clip with its id, its mark and [winner] (Undo). False when the project does not accept it. */
    fun restorePoint(point: PointV1, winner: Outcome): Boolean = false

    /** Adds a clip. Returns its id, or null when the project does not accept the clip. */
    fun addPoint(startMs: Long, endMs: Long): String?

    /** Marks the automatic clips as reviewed. */
    fun markChecked(pointIds: Collection<String>)

    /**
     * Step B: the detection judged the clip again after new bounds ([BoundsJudging]): [winner] and the winner percent
     * [percent] of its mark. This is not a change by the user: the clip stays not reviewed, and the analytics get no
     * event.
     */
    fun setDetectedWinner(pointId: String, winner: Outcome, percent: Int?) {}

    /**
     * Step 5, part 2: "Swap players" of the review of an Advanced result: gives the points of [pointIds] the other
     * winner (not a point with an ending) and the other player at the near end. [nearFallback] gives the near player of
     * a point whose mark does not have it.
     */
    fun swapPlayers(pointIds: Set<String>, nearFallback: Map<String, Int>) {}

    /** The note of the user about the detection of the clip (lab data: only the lab tools show it). */
    fun noteOf(pointId: String): String = ""

    fun setNote(pointId: String, text: String) {}

    /** The warnings of the newest detection result, for example "no court found". The window shows them at the top. */
    fun warnings(): List<String> = emptyList()

    /**
     * The kept choices of the review: the names of the overlay parts ([OverlayLayer]) that the user had on the last
     * time, and the marks of the other switches (for example Fast review).
     */
    fun overlayLayers(): Set<String> = emptySet()

    fun setOverlayLayers(layers: Set<String>) {}
}

/** An open review window, for the Points tab: the lab review ([ReviewWindow]) or the release review ([RoughReview]). */
internal interface ReviewView {
    /** The Points tab calls it after the clips of the project changed. */
    fun pointsChanged()

    fun close()

    fun toFront()
}
