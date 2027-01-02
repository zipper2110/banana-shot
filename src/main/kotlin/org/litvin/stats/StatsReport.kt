package org.litvin.stats

import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.MatchStats
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine
import org.litvin.scoring.ServePacks

/** The statistics of a project: for the full match, and for each set. */
data class StatsReport(
    val score: ScoreV1,
    /** The points in time order, as the scoring uses them. */
    val points: List<PointV1>,
    /** The timeline of the statistics: the timeline of the score, corrected at the typed scores ([TypedScoreCheck]). */
    val timeline: ScoringEngine.Timeline,
    val match: MatchStats,
    /** The point range of each set. See [MatchStats.setRanges]. */
    val setRanges: List<IntRange>,
    val sets: List<MatchStats>,
    /** The points after the point that wins the match. The statistics do not use them. */
    val pointsAfterMatchEnd: Int = 0,
    /**
     * The timeline of the score as ScoringEngine counts it: the scoreboard of the video and of the export uses it. At a
     * typed score, its servers can be wrong where [timeline] has them right.
     */
    val scoreTimeline: ScoringEngine.Timeline = timeline,
) {
    val hasScoredPoints: Boolean get() = match.scoredPoints > 0

    /**
     * The number of each point as the Points tab shows it. In advanced mode, the fault clips and the let clips of a
     * point have the number of that point (its pack), as in [PointEndings]. In basic mode, each clip has its own number.
     */
    private val numbers: List<Int> by lazy {
        val packs = if (score.isAdvanced) ServePacks.of(points, score.outcomes, score.details) else null
        points.mapIndexed { index, point -> packs?.of(point.id)?.number ?: (index + 1) }
    }

    /** The number that the Points tab shows for the point at [index] of [points]. */
    fun pointNumber(index: Int): Int = numbers.getOrNull(index) ?: (index + 1)

    /** The points in [range] as the Points tab counts them: a fault clip and its point count one time. */
    fun pointCount(range: IntRange): Int = range.filter { it in points.indices }.map { numbers[it] }.distinct().size

    /**
     * True when a point has a typed score (Override score). Then the score and the marked points can disagree,
     * so some statistics can be wrong.
     */
    val hasScoreOverrides: Boolean
        get() = points.any { point -> score.scoreOverrides[point.id]?.isEmpty() == false }

    /**
     * The score of each set, for example "6-4", "7-6" or "[10-7]" for a tiebreak that replaces a set.
     * A set that is not complete shows its current games. A match of points without games shows the points, for
     * example "13-11" in an Americano match. A table tennis game is an engine set: it shows its points, for example
     * "11-9", also when it is not complete.
     */
    fun setScores(): List<String> = setRanges.mapIndexed { index, range ->
        val completed = timeline.setsAfterPoint[range.last].getOrNull(index)
        val structure = score.rules.structure
        val pointsOnly = structure == MatchStructure.TOTAL_POINTS || structure == MatchStructure.PLAIN_POINTS ||
            structure == MatchStructure.RALLY_GAMES
        when {
            completed == null && pointsOnly -> timeline.statesAfterPoint[range.last].let { "${it.p1Pts}-${it.p2Pts}" }
            completed == null -> timeline.statesAfterPoint[range.last].let { "${it.gamesP1}-${it.gamesP2}" }
            completed.tiebreak && completed.p1 + completed.p2 == 1 -> sets[index].pointsWon.let { "[${it.p1}-${it.p2}]" }
            else -> "${completed.p1}-${completed.p2}"
        }
    }

    /**
     * True when the score engine ended the scope: the match for [scope] 0, else set [scope]. Sets with no match end
     * ([MatchRulesV1.hasMatchEnd]) never end the match. A format with no sets ([MatchStructure.GAMES_ONLY],
     * [MatchStructure.PLAIN_POINTS]) and manual scoring have no end of the engine: true, as before.
     */
    fun scopeEnded(scope: Int): Boolean {
        val rules = score.rules.normalized()
        val noEnd = rules.manualScoring || rules.structure == MatchStructure.GAMES_ONLY || rules.structure == MatchStructure.PLAIN_POINTS
        if (noEnd) return true
        if (scope == 0) return MatchStats.matchEndIndex(timeline, rules) != null
        return setWinners().getOrNull(scope - 1) != null
    }

    /**
     * True while the ratings (B-77) of the points of [range] wait for a check of the user: the detection sees the other
     * player serving (the serve note of the tab), or a point has a detected winner that is not sure and that the user
     * did not check ([SummaryPoints.isUnsure]). The manager, 2027-01-02: on a detected match the ratings were up to
     * 3.6 from the true ones, also after the server clicks. This is the only condition: to show the numbers again,
     * change it here.
     */
    fun ratingsWait(range: IntRange, facts: DetectionFacts?): Boolean {
        if (range.isEmpty()) return false
        val serveCheck = facts?.let { DetectedServers.of(it, points, timeline).swapFrom }
        if (serveCheck != null && serveCheck <= range.last) return true
        return range.any { SummaryPoints.isUnsure(points[it], score.outcomes[points[it].id]) }
    }

    /** The winner (1 or 2) of each set of [setRanges], or null for a set that the score engine did not end. */
    fun setWinners(): List<Int?> = setRanges.mapIndexed { index, range ->
        timeline.setsAfterPoint[range.last].getOrNull(index)?.let { if (it.p1 > it.p2) 1 else 2 }
    }

    /** True when the units of the scope are table tennis games, not sets ([MatchStructure.RALLY_GAMES]). */
    val hasRallyGames: Boolean get() = score.rules.isRallyGames

    /**
     * The games won in the match, for example "3-2", or null when the match is not [MatchStructure.RALLY_GAMES] or has
     * no points. The games come from the score after the last point of the match.
     */
    fun gamesScore(): String? {
        if (!hasRallyGames || setRanges.isEmpty()) return null
        val state = timeline.statesAfterPoint[setRanges.last().last]
        return "${state.setsP1}-${state.setsP2}"
    }

    companion object {
        fun build(edl: EdlV1, score: ScoreV1): StatsReport {
            val points = edl.points.sortedBy { it.startMs }
            val rules = score.rules.normalized()
            val serverMarks = score.serverMarks.filterValues { it != Outcome.NONE }
            val marks = score.manualMarks()
            // A typed score ends no game that it says goes on, and its game has no break points (TypedScoreCheck)
            val scoreTimeline = ScoringEngine.timeline(points, score.outcomes, rules, marks, serverMarks)
            val timeline = TypedScoreCheck.correct(points, score.outcomes, rules, marks, serverMarks, scoreTimeline)
            val matchRange = 0..(MatchStats.matchEndIndex(timeline, rules) ?: points.lastIndex)
            val setRanges = MatchStats.setRanges(timeline, matchRange)
            fun compute(range: IntRange) =
                MatchStats.compute(points, score.outcomes, timeline, rules, range, score.details, score.isAdvanced)
            return StatsReport(
                score = score,
                points = points,
                timeline = timeline,
                match = compute(matchRange),
                setRanges = setRanges,
                sets = setRanges.map(::compute),
                pointsAfterMatchEnd = points.size - (matchRange.last + 1),
                scoreTimeline = scoreTimeline,
            )
        }

        fun load(projectDir: String): StatsReport =
            build(EdlIO.readForProjectDir(projectDir), ScoreIO.readForProjectDir(projectDir))
    }
}
