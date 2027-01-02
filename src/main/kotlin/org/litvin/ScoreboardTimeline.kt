package org.litvin

import org.litvin.narration.Narration
import org.litvin.narration.NarrationCue
import org.litvin.narration.cutTo
import org.litvin.points.CommentAnimation
import org.litvin.points.CommentPosition
import org.litvin.points.CommentStyle
import org.litvin.points.PointV1
import org.litvin.scoring.ManualScoreMarks
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoreboardEnd
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.ScoreboardStart
import org.litvin.scoring.ScoringEngine
import org.litvin.scoring.ScoringRules
import org.litvin.scoring.ServePacks
import org.litvin.scoring.Sport
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr

/**
 * Task 3.18 — Scoreboard overlay: timeline generation
 *
 * Produces an intermediate representation (IR) mapping output-time intervals to
 * a human-readable scoreboard text that can be burned into the video later (3.19).
 */

data class OverlaySpan(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val p1Name: String? = null,
    val p2Name: String? = null,
    // Optional per-player colors for name squares (HTML hex like #RRGGBB)
    val p1ColorHex: String? = null,
    val p2ColorHex: String? = null,
    // 3.21 — Tiebreak support fields (optional; fall back to parsing text when absent)
    val isTiebreak: Boolean = false,
    val tbP1: Int = 0,
    val tbP2: Int = 0,
    val p1Pts: Int = 0,
    val p2Pts: Int = 0,
    val gamesP1: Int = 0,
    val gamesP2: Int = 0,
    val setsP1: Int = 0,
    val setsP2: Int = 0,
    val completedSets: List<Pair<Int, Int>> = emptyList(),
    /** The tiebreak points of each completed set, in the order of [completedSets]. Null for a set without a tiebreak. */
    val completedSetTiebreaks: List<Pair<Int, Int>?> = emptyList(),
    /** The player (1 or 2) who serves, or null when the server is not known. */
    val server: Int? = null,
    /** The badge of a deciding point, for example "STAR POINT", or null for a normal point. */
    val badge: String? = null,
    /**
     * The mark of a 2nd serve in the video language, for example "2ND SERVE", or null (B-68). Only a project in advanced
     * mode has it, on the span of a clip on the 2nd serve: the 2nd-serve point clip, the double fault, or a let on the
     * 2nd serve.
     */
    val serveMark: String? = null,
    /** True when the match ended before this span. The scoreboard then shows the final score. */
    val matchEnded: Boolean = false,
    /** The length of the fade at the start of the span, in ms. 0 shows the board at once. */
    val fadeInMs: Long = 0,
    /** The length of the fade at the end of the span, in ms. 0 hides the board at once. */
    val fadeOutMs: Long = 0,
    /**
     * The sport of the project. A saved export job without this field is tennis. In table tennis, [completedSets] are
     * the finished games, [setsP1] and [setsP2] are the games won, and the points are plain numbers.
     */
    val sport: Sport = Sport.TENNIS,
    /** The lines of the narrator in this span (B-71), with their times. A saved export job without this field has no narrator. */
    val narration: List<NarrationCue> = emptyList(),
)

data class CommentOverlaySpan(
    val id: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val colorHex: String,
    val style: CommentStyle = CommentStyle.OUTLINE,
    val position: CommentPosition? = null,
    val sizePercent: Int = 100,
    val opacityPercent: Int = 100,
    val rotationDeg: Int = 0,
    /** The animation plays from [startMs] to [endMs]: when the comment comes on screen and goes away in the output. */
    val animation: CommentAnimation = CommentAnimation.NONE,
)

object ScoreboardTimelineBuilder {
    private const val PREVIEW_SUBTITLE_PREROLL_MS = 250L

    /** A full video fades the board in when it comes and out when it goes, but not at the video start or the video end. */
    const val FADE_MS = 500L

    private const val FINAL_SCORE_ID = "final-score"

    fun buildSourcePointSpans(
        points: List<PointV1>,
        outcomes: Map<String, Outcome>,
        player1Name: String = "Player 1",
        player2Name: String = "Player 2",
        player1ColorHex: String? = null,
        player2ColorHex: String? = null,
        rules: MatchRulesV1 = MatchRulesV1(),
        manualMarks: ManualScoreMarks = ManualScoreMarks(),
        serverMarks: Map<String, Outcome> = emptyMap(),
        sport: Sport = Sport.TENNIS,
        secondServeIds: Set<String> = emptySet(),
    ): List<OverlaySpan> {
        val ordered = points.sortedBy { it.startMs }
        val base = build(
            points = ordered,
            outcomes = outcomes,
            idleTrim = false,
            player1Name = player1Name,
            player2Name = player2Name,
            player1ColorHex = player1ColorHex,
            player2ColorHex = player2ColorHex,
            rules = rules,
            manualMarks = manualMarks,
            serverMarks = serverMarks,
            sport = sport,
            secondServeIds = secondServeIds,
        )
        return base.mapIndexedNotNull { index, span ->
            val point = ordered.getOrNull(index) ?: return@mapIndexedNotNull null
            if (point.endMs <= point.startMs) return@mapIndexedNotNull null
            span.copy(
                startMs = (point.startMs.toLong() - PREVIEW_SUBTITLE_PREROLL_MS).coerceAtLeast(0L),
                endMs = point.endMs.toLong(),
            )
        }
    }

    /**
     * Builds overlay spans in OUTPUT time domain.
     *
     * [fullVideo] is for a video with all the time between the points (a full export and the Points tab preview,
     * with [idleTrim] false). [timing] then sets when the board comes in and goes out (B-63). Without a scored point,
     * the video has no board. See [fullVideoRange] for [preview] and [videoEndMs].
     *
     * [secondServeIds] are the clips on the 2nd serve (see [secondServeIds]). Their spans get the "2nd serve" mark. A
     * span goes from the end of the clip before it to the end of its clip, so in a full video the mark shows from the
     * end of the fault to the end of the 2nd-serve clip.
     *
     * [narration] has the lines of the narrator (B-71) for [points].
     */
    fun build(
        points: List<PointV1>,
        outcomes: Map<String, Outcome>,
        idleTrim: Boolean,
        player1Name: String = "Player 1",
        player2Name: String = "Player 2",
        player1ColorHex: String? = null,
        player2ColorHex: String? = null,
        exportedPointIds: Set<String>? = null,
        rules: MatchRulesV1 = MatchRulesV1(),
        manualMarks: ManualScoreMarks = ManualScoreMarks(),
        serverMarks: Map<String, Outcome> = emptyMap(),
        sport: Sport = Sport.TENNIS,
        fullVideo: Boolean = false,
        timing: ScoreboardTiming = ScoreboardTiming(),
        preview: Boolean = false,
        videoEndMs: Long? = null,
        secondServeIds: Set<String> = emptySet(),
        narration: Narration = Narration.NONE,
    ): List<OverlaySpan> {
        if (points.isEmpty()) return emptyList()
        if (fullVideo) {
            return buildFullVideo(
                points, outcomes, player1Name, player2Name, player1ColorHex, player2ColorHex, rules, manualMarks, serverMarks, sport,
                timing, preview, videoEndMs, secondServeIds, narration,
            )
        }
        val ordered = points.sortedBy { it.startMs }
        val shouldEmit = BooleanArray(ordered.size) { i ->
            exportedPointIds == null || ordered[i].id in exportedPointIds
        }

        // Precompute output-time mapping for each source point interval
        val startsOut = LongArray(ordered.size)
        val endsOut = LongArray(ordered.size)
        if (idleTrim) {
            var acc: Long = 0
            ordered.forEachIndexed { i, p ->
                val dur = (p.endMs - p.startMs).toLong().coerceAtLeast(0)
                if (shouldEmit[i]) {
                    startsOut[i] = acc
                    endsOut[i] = acc + dur
                    acc += dur
                } else {
                    startsOut[i] = acc
                    endsOut[i] = acc
                }
            }
        } else {
            ordered.forEachIndexed { i, p ->
                // For full render, overlay uses original source times but should initialize at export start (t=0)
                endsOut[i] = p.endMs.toLong()
                startsOut[i] = if (i == 0) 0L else endsOut[i - 1]
            }
        }

        // Produce unified scoring snapshots (Task 3.21 — includes tiebreak support)
        val snaps = ScoringRules.computeSnapshotsBefore(ordered, outcomes, rules, manualMarks, serverMarks)

        // Table tennis points are plain numbers (1, 2, 3 …), not 15, 30, 40.
        fun displayPoints(pMine: Int, pOther: Int): String = if (sport.usesRallyScoring) {
            pMine.toString()
        } else {
            ScoreboardComponent.pointsLabel(pMine, pOther)
        }

        val out = ArrayList<IndexedValue<OverlaySpan>>(ordered.size)
        // A blank name or a default name shows the default side name of the sport in the video language, for example "Team 1".
        val n1 = sport.videoSideName(player1Name, 1)
        val n2 = sport.videoSideName(player2Name, 2)
        val badge = sport.decidingPointBadge(rules.deuce)
        val serveMark = if (secondServeIds.isEmpty()) null else DisplayFormats.upper(tr("video.badge.secondServe"))
        for (i in ordered.indices) {
            if (!shouldEmit[i]) continue
            val start = startsOut[i]
            val end = endsOut[i]
            if (end <= start) continue
            val st = snaps.getOrNull(i)
            val completedSets = st?.completedSets ?: emptyList()
            val setsBrief = if (completedSets.isEmpty()) "" else completedSets.joinToString(prefix = " [", postfix = "]", separator = ",") { "${'$'}{it.first}-${'$'}{it.second}" }
            val text = buildString {
                append("Player 1: ")
                append("pts ")
                append(displayPoints(st?.p1Pts ?: 0, st?.p2Pts ?: 0))
                append(", games ")
                append(st?.gamesP1 ?: 0)
                append(", sets ")
                append(st?.setsP1 ?: 0)
                append("  |  ")
                append("Player 2: ")
                append("pts ")
                append(displayPoints(st?.p2Pts ?: 0, st?.p1Pts ?: 0))
                append(", games ")
                append(st?.gamesP2 ?: 0)
                append(", sets ")
                append(st?.setsP2 ?: 0)
                if (setsBrief.isNotEmpty()) append(setsBrief)
            }
            out += IndexedValue(i, OverlaySpan(
                startMs = start,
                endMs = end,
                text = text,
                p1Name = n1,
                p2Name = n2,
                p1ColorHex = player1ColorHex,
                p2ColorHex = player2ColorHex,
                isTiebreak = st?.isTiebreak ?: false,
                tbP1 = st?.tbP1 ?: 0,
                tbP2 = st?.tbP2 ?: 0,
                p1Pts = st?.p1Pts ?: 0,
                p2Pts = st?.p2Pts ?: 0,
                gamesP1 = st?.gamesP1 ?: 0,
                gamesP2 = st?.gamesP2 ?: 0,
                setsP1 = st?.setsP1 ?: 0,
                setsP2 = st?.setsP2 ?: 0,
                completedSets = completedSets,
                completedSetTiebreaks = st?.completedSetTiebreaks ?: emptyList(),
                server = st?.server,
                badge = when {
                    // The narrator shows the game points and the match points with their number, in place of the badge.
                    sport.usesRallyScoring -> if (narration.isEmpty) st?.let(::stakesBadge) else null
                    else -> badge?.takeIf { st?.decidingPoint == true }
                },
                serveMark = serveMark?.takeIf { ordered[i].id in secondServeIds },
                matchEnded = st?.matchEnded ?: false,
                sport = sport,
            ))
        }
        return narration.addTo(out, ordered)
    }

    /**
     * The badge of a table tennis point: "MATCH POINT" when a player can win the match with the point, "GAME POINT"
     * when a player can win the game, else null. Tennis, padel, and beach tennis show only the deciding point badge.
     */
    internal fun stakesBadge(snapshot: ScoringRules.Snapshot): String? = when (snapshot.topStake) {
        ScoringEngine.Stake.MATCH -> DisplayFormats.upper(tr("video.badge.matchPoint"))
        ScoringEngine.Stake.SET -> DisplayFormats.upper(tr("video.badge.gamePoint"))
        ScoringEngine.Stake.GAME, ScoringEngine.Stake.NONE -> null
    }

    /**
     * The ids of the clips on the 2nd serve in a project in advanced mode (B-68): the 2nd-serve point clip, the double
     * fault, and a let on the 2nd serve. The serve numbers come from the packs of all [points], so give all clips of
     * the project, also the clips of zero length that the export skips. A project in basic mode has no 2nd serves.
     */
    fun secondServeIds(points: List<PointV1>, score: ScoreV1): Set<String> {
        if (!score.isAdvanced || score.details.isEmpty()) return emptySet()
        return ServePacks.of(points, score.outcomes, score.details).clips.filter { it.serve == 2 }.mapTo(HashSet()) { it.pointId }
    }

    /**
     * The source time range of the board in a full video, or null when the video has no board.
     *
     * [videoEndMs] is the end of the source video, or null when it is not known: then the board of the video end has no
     * end. A fixed end at or after [videoEndMs] is the video end. The [preview] of the Points tab keeps the board until
     * the video ends while the match has not ended by the score, also when [timing] has a time after the last point.
     */
    internal fun fullVideoRange(
        ordered: List<PointV1>,
        matchEnded: Boolean,
        timing: ScoreboardTiming,
        preview: Boolean,
        videoEndMs: Long?,
    ): BoardRange? {
        // Each point has an outcome (a missing outcome is "No winner"), so the board starts at the first point.
        val firstPoint = ordered.firstOrNull() ?: return null
        val lastEnd = ordered.maxOf { it.endMs }.toLong()
        val start = when (timing.start) {
            ScoreboardStart.FIRST_POINT -> firstPoint.startMs.toLong()
            ScoreboardStart.VIDEO_START -> 0L
            ScoreboardStart.FIXED_TIME -> timing.startMs ?: firstPoint.startMs.toLong()
        }
        // The board has no fade at the video start, also for a fixed start at 0.
        val untilVideoEnd = BoardRange(start, videoEndMs, fadeIn = start > 0L, fadeOut = false)
        val range = when (val end = timing.end) {
            ScoreboardEnd.VIDEO_END -> untilVideoEnd
            ScoreboardEnd.FIXED_TIME -> {
                val endMs = timing.endMs
                if (endMs == null || (videoEndMs != null && endMs >= videoEndMs)) untilVideoEnd
                else untilVideoEnd.copy(endMs = endMs, fadeOut = true)
            }
            else -> {
                // While the user marks the points of a match that has not ended, the board stays in the preview.
                if (preview && !matchEnded) {
                    untilVideoEnd
                } else {
                    val endMs = lastEnd + end.afterLastPointMs!!
                    if (videoEndMs != null && endMs >= videoEndMs) untilVideoEnd else untilVideoEnd.copy(endMs = endMs, fadeOut = true)
                }
            }
        }
        val rangeEnd = range.endMs
        if (rangeEnd != null && rangeEnd <= range.startMs) return null
        if (videoEndMs != null && range.startMs >= videoEndMs) return null
        return range
    }

    private fun buildFullVideo(
        points: List<PointV1>,
        outcomes: Map<String, Outcome>,
        player1Name: String,
        player2Name: String,
        player1ColorHex: String?,
        player2ColorHex: String?,
        rules: MatchRulesV1,
        manualMarks: ManualScoreMarks,
        serverMarks: Map<String, Outcome>,
        sport: Sport,
        timing: ScoreboardTiming,
        preview: Boolean,
        videoEndMs: Long?,
        secondServeIds: Set<String>,
        narration: Narration,
    ): List<OverlaySpan> {
        val ordered = points.sortedBy { it.startMs }
        if (ordered.isEmpty()) return emptyList()
        val last = ordered.last()
        // A point after the last point gives the span with the final score. It goes on to the end of the board.
        val finalScore = PointV1(id = FINAL_SCORE_ID, startMs = last.endMs, endMs = Int.MAX_VALUE)
        val spans = build(
            points = ordered + finalScore,
            outcomes = outcomes,
            idleTrim = false,
            player1Name = player1Name,
            player2Name = player2Name,
            player1ColorHex = player1ColorHex,
            player2ColorHex = player2ColorHex,
            rules = rules,
            manualMarks = manualMarks,
            serverMarks = serverMarks,
            sport = sport,
            secondServeIds = secondServeIds,
            narration = narration,
        )
        val matchEnded = spans.lastOrNull()?.matchEnded ?: false
        val range = fullVideoRange(ordered, matchEnded, timing, preview, videoEndMs) ?: return emptyList()
        val rangeEnd = range.endMs ?: Long.MAX_VALUE
        val shown = spans
            .filter { it.endMs > range.startMs && it.startMs < rangeEnd }
            .map { it.cutTo(maxOf(it.startMs, range.startMs), minOf(it.endMs, rangeEnd)) }
            .filter { it.endMs > it.startMs }
        if (shown.isEmpty()) return emptyList()
        // A fade is at most half of its span, so that a short span still shows the board.
        fun fade(span: OverlaySpan) = minOf(FADE_MS, (span.endMs - span.startMs) / 2)
        return shown.mapIndexed { index, span ->
            span.copy(
                fadeInMs = if (index == 0 && range.fadeIn) fade(span) else 0L,
                fadeOutMs = if (index == shown.lastIndex && range.fadeOut) fade(span) else 0L,
            )
        }
    }
}

/** The start and the end settings of the board in a full video (B-63). */
data class ScoreboardTiming(
    val start: ScoreboardStart = ScoreboardStart.FIRST_POINT,
    val startMs: Long? = null,
    val end: ScoreboardEnd = ScoreboardEnd.AFTER_20_S,
    val endMs: Long? = null,
) {
    companion object {
        fun of(settings: ScoreboardSettingsV1): ScoreboardTiming =
            settings.normalized().let { ScoreboardTiming(it.start, it.startMs, it.end, it.endMs) }
    }
}

/** The source time range of the board. A null [endMs] goes on to the video end. */
data class BoardRange(val startMs: Long, val endMs: Long?, val fadeIn: Boolean, val fadeOut: Boolean)
