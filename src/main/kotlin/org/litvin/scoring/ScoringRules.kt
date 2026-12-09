package org.litvin.scoring

import org.litvin.points.PointV1
import org.litvin.scoring.ScoringEngine.Stake

/**
 * Shared scoring rules engine snapshot generator (v0.1.0, task 3.21).
 * Computes per-point state including tiebreaks. [ScoringEngine] applies the match rules.
 */
object ScoringRules {
    data class Snapshot(
        val p1Pts: Int,
        val p2Pts: Int,
        val gamesP1: Int,
        val gamesP2: Int,
        val setsP1: Int,
        val setsP2: Int,
        val isTiebreak: Boolean,
        val tbP1: Int,
        val tbP2: Int,
        val completedSets: List<Pair<Int, Int>>,
        /** The tiebreak points of each completed set, in the order of [completedSets]. Null for a set without a tiebreak. */
        val completedSetTiebreaks: List<Pair<Int, Int>?> = emptyList(),
        /** The player (1 or 2) who serves this point, or null when the server is not known. */
        val server: Int? = null,
        /** True when this point wins the game for both players (golden point or star point). */
        val decidingPoint: Boolean = false,
        /** True when the match ended before this point. */
        val matchEnded: Boolean = false,
        /**
         * What each player wins with this point ([ScoringEngine.Timeline.stakesOfPoint]). In table tennis, [Stake.SET] is a
         * game point and [Stake.MATCH] is a match point.
         */
        val stakes: ScoringEngine.PointStakes = ScoringEngine.PointStakes.NONE,
    ) {
        /** The highest stake of the point for either player. */
        val topStake: Stake get() = maxOf(stakes.p1, stakes.p2)
    }

    /**
     * Returns a list of state snapshots BEFORE each point outcome is applied.
     * Length equals points.size. Outcomes can be missing or NONE → carry-forward.
     */
    fun computeSnapshotsBefore(
        points: List<PointV1>,
        outcomes: Map<String, Outcome>,
        rules: MatchRulesV1 = MatchRulesV1(),
        manualMarks: ManualScoreMarks = ManualScoreMarks(),
        serverMarks: Map<String, Outcome> = emptyMap(),
    ): List<Snapshot> {
        if (points.isEmpty()) return emptyList()
        val timeline = ScoringEngine.timeline(points, outcomes, rules, manualMarks, serverMarks)
        return points.indices.map { i ->
            val state = if (i == 0) timeline.initial else timeline.statesAfterPoint[i - 1]
            val sets = if (i == 0) emptyList() else timeline.setsAfterPoint[i - 1]
            Snapshot(
                p1Pts = state.p1Pts,
                p2Pts = state.p2Pts,
                gamesP1 = state.gamesP1,
                gamesP2 = state.gamesP2,
                setsP1 = state.setsP1,
                setsP2 = state.setsP2,
                isTiebreak = state.isTiebreak,
                tbP1 = if (state.isTiebreak) state.p1Pts else 0,
                tbP2 = if (state.isTiebreak) state.p2Pts else 0,
                completedSets = sets.map { it.p1 to it.p2 },
                completedSetTiebreaks = sets.map { if (it.tiebreak) it.tiebreakP1 to it.tiebreakP2 else null },
                server = timeline.serverOfPoint.getOrNull(i),
                decidingPoint = ScoringEngine.isDecidingPoint(state, rules),
                matchEnded = state.matchEnded,
                stakes = timeline.stakesOfPoint.getOrNull(i) ?: ScoringEngine.PointStakes.NONE,
            )
        }
    }
}
