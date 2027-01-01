package org.litvin.stats

import org.litvin.points.PointV1
import org.litvin.scoring.ManualScoreMarks
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScoringEngine

/**
 * The statistics at a typed score (Override score). ScoringEngine applies a typed score after the point, but it keeps
 * the flags of the point: a game that the point won stays won, also when the typed score says that the game goes on. The
 * statistics then count a game end, and a won break point, that did not occur (the manager, 2027-01-01: point 76 of a
 * match of the user was typed as 40-40, and the Stats tab counted a break of Dima there).
 *
 * This check changes only the timeline of the statistics. ScoringEngine stays as it is. At a typed score that is not
 * the score that the engine counts without it:
 * - When the typed points say that the game goes on, the point ends no game and no set.
 * - The points of the game up to the typed score have no stakes: no break point, no set point and no match point. The
 *   marked winners and the typed score do not agree there, so their score is not known.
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
        val states = timeline.statesAfterPoint.toMutableList()
        val stakes = timeline.stakesOfPoint.toMutableList()
        for ((index, override) in typed) {
            // The score after the point without its typed score: the earlier typed scores still count
            val plain = ScoringEngine.timeline(
                points.subList(0, index + 1), outcomes, rules,
                marks.copy(overrides = marks.overrides - points[index].id), serverMarks,
            ).statesAfterPoint[index]
            if (agrees(plain, override)) continue
            val gameStart = (index - 1 downTo 0).firstOrNull { states[it].lastGameWonBy != null }?.plus(1) ?: 0
            for (i in gameStart..index) stakes[i] = ScoringEngine.PointStakes.NONE
            val typedPoints = override.points
            if (typedPoints != null && (typedPoints.p1 != 0 || typedPoints.p2 != 0)) {
                states[index] = states[index].copy(lastGameWonBy = null, lastSetWonBy = null)
            }
        }
        return timeline.copy(statesAfterPoint = states, stakesOfPoint = stakes)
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
