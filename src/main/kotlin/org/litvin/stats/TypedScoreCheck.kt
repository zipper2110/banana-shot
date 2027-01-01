package org.litvin.stats

import org.litvin.points.PointV1
import org.litvin.scoring.ManualScoreMarks
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScoringEngine

/**
 * The stakes at a typed score (Override score). Since B-116, ScoringEngine ends no game that a typed score puts back,
 * and keeps the server of that game. But the marked winners and the typed score still do not agree in that game, so
 * the score of its points is not known: they have no break point, no set point and no match point in the statistics
 * (the manager, 2027-01-01: point 76 of a match of the user was typed as 40-40, and the Stats tab counted a break
 * there). This check changes only the stakes of the timeline of the statistics, at a typed score that is not the
 * score that the engine counts without it. When the point still ends a game (for example, only 15-0 is typed after a
 * game end), the typed score is for the next game, and the stakes of the ended game stay.
 */
object TypedScoreCheck {
    fun correct(
        points: List<PointV1>,
        outcomes: Map<String, Outcome>,
        rules: MatchRulesV1,
        marks: ManualScoreMarks,
        serverMarks: Map<String, Outcome>,
        timeline: ScoringEngine.Timeline,
    ): ScoringEngine.Timeline {
        val typed = points.withIndex().mapNotNull { (index, point) ->
            marks.overrides[point.id]?.takeIf { !it.isEmpty() }?.let { index to it }
        }
        if (typed.isEmpty() || rules.manualScoring) return timeline
        val states = timeline.statesAfterPoint
        val stakes = timeline.stakesOfPoint.toMutableList()
        // A game ends with a game flag; a table tennis game is an engine set, and a tiebreak can end a set
        fun endsGame(state: ScoringEngine.MatchState) = state.lastGameWonBy != null || state.lastSetWonBy != null
        for ((index, override) in typed) {
            // The score after the point without its typed score: the earlier typed scores still count
            val plain = ScoringEngine.timeline(
                points.subList(0, index + 1), outcomes, rules,
                marks.copy(overrides = marks.overrides - points[index].id), serverMarks,
            ).statesAfterPoint[index]
            if (agrees(plain, override) || endsGame(states[index])) continue
            val gameStart = (index - 1 downTo 0).firstOrNull { endsGame(states[it]) }?.plus(1) ?: 0
            for (i in gameStart..index) stakes[i] = ScoringEngine.PointStakes.NONE
        }
        return timeline.copy(stakesOfPoint = stakes)
    }

    /** True when each part of [override] is the same as in [plain], the score that the engine counts without it. */
    private fun agrees(plain: ScoringEngine.MatchState, override: ScoreOverrideV1): Boolean {
        override.points?.let { if (it.p1 != plain.p1Pts || it.p2 != plain.p2Pts) return false }
        override.games?.let { if (it.p1 != plain.gamesP1 || it.p2 != plain.gamesP2) return false }
        override.sets?.let { sets ->
            if (sets.count { it.p1 > it.p2 } != plain.setsP1 || sets.count { it.p2 > it.p1 } != plain.setsP2) return false
        }
        return true
    }
}
