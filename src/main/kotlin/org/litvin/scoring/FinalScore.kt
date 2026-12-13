package org.litvin.scoring

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonInclude

/**
 * A150: the final score of the match that the user types in the "Players and score" step of the detection wizard.
 * The project keeps it in score.json ([ScoreV1.finalScore]). The detection does not use it yet (its use as a constraint
 * of the score decoder is M3 work, gap-program.md decision (11)).
 *
 * [sets] has one row for each unit of the score, in play order. What a row is depends on the rules
 * ([FinalScoreRules.unit]): the games of a set, the points of a match tiebreak, the points of a table tennis game, or
 * the one row of a match that has no sets.
 */
data class FinalScoreV1(val sets: List<SetResultV1> = emptyList()) {
    @get:JsonIgnore
    val isEmpty: Boolean get() = sets.isEmpty()
}

/**
 * One row of a [FinalScoreV1]: [p1] and [p2] are the games (or the points, see [FinalScoreRules.unit]) of each side.
 * [tiebreakP1] and [tiebreakP2] are the points of the set tiebreak, only for a set that ended with a tiebreak, for
 * example 7–6 (7–5). They can be null: the user does not know them.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class SetResultV1(
    val p1: Int,
    val p2: Int,
    val tiebreakP1: Int? = null,
    val tiebreakP2: Int? = null,
)

/** The checks of a typed final score against the rules of the project (A150). */
object FinalScoreRules {
    /** What one row of the score counts. */
    enum class Unit {
        /** The games of a set ([MatchStructure.SETS]). */
        SET,

        /** The points of the match tiebreak in place of the deciding set. */
        MATCH_TIEBREAK,

        /** The points of a table tennis game ([MatchStructure.RALLY_GAMES]). */
        RALLY_GAME,

        /** The points of a [MatchStructure.SINGLE_TIEBREAK] match. */
        TIEBREAK_MATCH,

        /** The games of a [MatchStructure.GAMES_ONLY] match. */
        GAMES,

        /** The points of a [MatchStructure.PLAIN_POINTS] or [MatchStructure.TOTAL_POINTS] match. */
        POINTS,
    }

    /** What is wrong with a row. */
    enum class Problem {
        /** A number is below 0 or above [MAX_NUMBER]. */
        RANGE,

        /** The row is not a possible end score of its unit, for example 6–5 or 8–6 with a tiebreak at 6–6. */
        NOT_AN_END,

        /** The tiebreak points do not fit: not a tiebreak end score, or the other side won the tiebreak. */
        TIEBREAK,

        /** The tiebreak points are given for a set that did not end with a tiebreak. */
        NO_TIEBREAK,

        /** The match ended before this row: a side won enough sets (or games) before it. */
        AFTER_END,

        /** The row has more points than the total of a [MatchStructure.TOTAL_POINTS] match. */
        TOTAL,
    }

    /** A [Problem] of the row with index [row]. */
    data class RowProblem(val row: Int, val problem: Problem)

    /** The highest number that a field takes. */
    const val MAX_NUMBER = 99

    /** The rows of a match without a match end that the step offers. */
    const val OPEN_ROWS = 5

    /** The most rows that the score of a match with [rules] can have. */
    fun maxRows(rules: MatchRulesV1): Int {
        val r = rules.normalized()
        return when (r.structure) {
            MatchStructure.SETS, MatchStructure.RALLY_GAMES -> if (r.hasMatchEnd()) r.bestOfSets else OPEN_ROWS
            else -> 1
        }
    }

    /** What the row with index [row] counts in a match with [rules]. */
    fun unit(rules: MatchRulesV1, row: Int): Unit {
        val r = rules.normalized()
        return when (r.structure) {
            MatchStructure.SETS ->
                if (r.hasMatchTiebreakDecider() && row == r.bestOfSets - 1) Unit.MATCH_TIEBREAK else Unit.SET
            MatchStructure.RALLY_GAMES -> Unit.RALLY_GAME
            MatchStructure.SINGLE_TIEBREAK -> Unit.TIEBREAK_MATCH
            MatchStructure.GAMES_ONLY -> Unit.GAMES
            MatchStructure.PLAIN_POINTS, MatchStructure.TOTAL_POINTS -> Unit.POINTS
        }
    }

    /** True when a set of [rules] with the games [p1]–[p2] ended with a set tiebreak, for example 7–6. */
    fun isTiebreakSet(rules: MatchRulesV1, p1: Int, p2: Int): Boolean {
        val r = rules.normalized()
        if (r.structure != MatchStructure.SETS || !r.setTiebreak) return false
        val t = r.setTiebreakGames()
        return maxOf(p1, p2) == t + 1 && minOf(p1, p2) == t
    }

    /**
     * The side (1 or 2) that won the row, or null when the row is not a finished unit. The last row of a score can be
     * unfinished: the video stops before the end of the match. The other rows must be finished.
     */
    fun winner(rules: MatchRulesV1, row: Int, set: SetResultV1): Int? {
        val r = rules.normalized()
        val w = maxOf(set.p1, set.p2)
        val l = minOf(set.p1, set.p2)
        val side = if (set.p1 > set.p2) 1 else 2
        val ended = when (unit(r, row)) {
            Unit.SET -> setEnded(r, w, l)
            Unit.MATCH_TIEBREAK -> raceEnded(MatchRulesV1.MATCH_TIEBREAK_POINTS, w, l)
            Unit.RALLY_GAME, Unit.TIEBREAK_MATCH -> raceEnded(r.tiebreakPoints, w, l)
            Unit.GAMES, Unit.POINTS -> false
        }
        return if (ended) side else null
    }

    /**
     * The problems of [score] for a match with [rules], or an empty list when the score is possible. The last row can
     * be unfinished. A finished match has no row after its end.
     */
    fun problems(rules: MatchRulesV1, score: FinalScoreV1): List<RowProblem> {
        val r = rules.normalized()
        val out = ArrayList<RowProblem>()
        val wins = intArrayOf(0, 0)
        score.sets.forEachIndexed { i, set ->
            val numbers = listOfNotNull(set.p1, set.p2, set.tiebreakP1, set.tiebreakP2)
            if (numbers.any { it !in 0..MAX_NUMBER }) {
                out += RowProblem(i, Problem.RANGE)
                return@forEachIndexed
            }
            if (r.hasMatchEnd() && (wins[0] >= r.setsToWin() || wins[1] >= r.setsToWin()) && maxRows(r) > 1) {
                out += RowProblem(i, Problem.AFTER_END)
                return@forEachIndexed
            }
            val last = i == score.sets.lastIndex
            val unit = unit(r, i)
            val winner = winner(r, i, set)
            when {
                unit == Unit.POINTS && r.structure == MatchStructure.TOTAL_POINTS && set.p1 + set.p2 > r.totalPoints ->
                    out += RowProblem(i, Problem.TOTAL)
                unit == Unit.GAMES || unit == Unit.POINTS -> {}
                winner == null && (!last || !possibleBeforeEnd(r, unit, set)) -> out += RowProblem(i, Problem.NOT_AN_END)
            }
            val hasTiebreak = set.tiebreakP1 != null || set.tiebreakP2 != null
            if (hasTiebreak) {
                if (unit != Unit.SET || !isTiebreakSet(r, set.p1, set.p2)) {
                    out += RowProblem(i, Problem.NO_TIEBREAK)
                } else if (set.tiebreakP1 != null && set.tiebreakP2 != null) {
                    val tw = maxOf(set.tiebreakP1, set.tiebreakP2)
                    val tl = minOf(set.tiebreakP1, set.tiebreakP2)
                    val tieSide = if (set.tiebreakP1 > set.tiebreakP2) 1 else 2
                    if (!raceEnded(r.tiebreakPoints, tw, tl) || tieSide != winner) out += RowProblem(i, Problem.TIEBREAK)
                }
            }
            if (winner != null && maxRows(r) > 1) wins[winner - 1]++
        }
        return out
    }

    /** True when the score is complete: a match with a match end that a side won. */
    fun isComplete(rules: MatchRulesV1, score: FinalScoreV1): Boolean {
        val r = rules.normalized()
        if (score.isEmpty || problems(r, score).isNotEmpty()) return false
        val wins = score.sets.mapIndexedNotNull { i, set -> winner(r, i, set) }
        return when (unit(r, 0)) {
            Unit.GAMES, Unit.POINTS -> false
            Unit.TIEBREAK_MATCH -> wins.isNotEmpty()
            else -> r.hasMatchEnd() && (wins.count { it == 1 } >= r.setsToWin() || wins.count { it == 2 } >= r.setsToWin())
        }
    }

    /** True when a set to [rules] ended at [w]–[l] games (the winner first). */
    private fun setEnded(r: MatchRulesV1, w: Int, l: Int): Boolean {
        val n = r.gamesPerSet
        if (!r.setTiebreak) return w >= n && w - l >= 2 && (w == n || w - l == 2)
        val t = r.setTiebreakGames()
        if (w == t + 1 && l == t) return true
        return w >= n && w - l >= 2 && (w == n || w - l == 2) && l < t
    }

    /** True when a race to [target] points with a two-point lead ended at [w]–[l] (the winner first). */
    private fun raceEnded(target: Int, w: Int, l: Int): Boolean = w >= target && w - l >= 2 && (w == target || w - l == 2)

    /** True when [set] is a score that the unit can have before its end, for the last row of a score. */
    private fun possibleBeforeEnd(r: MatchRulesV1, unit: Unit, set: SetResultV1): Boolean {
        val w = maxOf(set.p1, set.p2)
        val l = minOf(set.p1, set.p2)
        return when (unit) {
            Unit.SET -> if (r.setTiebreak) w <= r.setTiebreakGames() && (w < r.gamesPerSet || w - l < 2)
            else w < r.gamesPerSet || w - l < 2
            Unit.MATCH_TIEBREAK -> w < MatchRulesV1.MATCH_TIEBREAK_POINTS || w - l < 2
            Unit.RALLY_GAME, Unit.TIEBREAK_MATCH -> w < r.tiebreakPoints || w - l < 2
            Unit.GAMES, Unit.POINTS -> true
        }
    }
}
