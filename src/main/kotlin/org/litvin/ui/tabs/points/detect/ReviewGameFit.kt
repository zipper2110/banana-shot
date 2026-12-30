package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.PointDetection
import org.litvin.points.PointV1
import org.litvin.scoring.DeuceRule
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.MatchStructure
import kotlin.math.abs

/**
 * The server check of the Advanced review (the user, 2026-12-30; rule H of docs/auto-analysis/advanced-engine-note.md,
 * part 17). A new game starts where the detected server changes. In each game, the winners must end the game exactly at
 * its last point: 4 points or more, 2 ahead. The check only tells the user where to look: it changes no winner.
 *
 * No UI and no state: call [check] again after each change of the list. All players are players of the project (1 or 2).
 */
internal object ReviewGameFit {
    /**
     * One point of the list, in list order.
     * - [winner]: the winner in the score now, or null.
     * - [decided]: the user set or accepted the winner, or added the point. Such a winner counts as sure.
     * - [p1Wins]: the probability of the detection that player 1 wins ([probability]). Null: not known.
     * - [side]: the serve side that the detection read. Null: not read.
     * - [userServer]: the server that the user set for this point. It wins over [detectedServer].
     * - [noPoint]: the user marked it as no point. It stays in its game of the list, but it does not count.
     * - [scoreSet]: the user typed the score at the end of this point (a [org.litvin.scoring.ScoreOverrideV1] that is not empty).
     */
    data class Point(
        val id: String,
        val winner: Int?,
        val decided: Boolean,
        val p1Wins: Double?,
        val detectedServer: Int?,
        val side: ServeSide?,
        val userServer: Int? = null,
        val noPoint: Boolean = false,
        val scoreSet: Boolean = false,
    )

    enum class State { FITS, CHECK, NOT_CHECKED }

    enum class Reason {
        /** CHECK: a winner is most probably wrong or not known. See [Game.pointId] and [Game.newWinner]. */
        WINNER,

        /**
         * CHECK: the serve sides show one break, between [Game.afterId] and [Game.beforeId]. A point is missing there, or
         * one of the two is not a point: the serve sides look the same in both cases.
         */
        MISSING,

        /**
         * NOT_CHECKED: the match or the video ends in the last game, and nothing is wrong. No server change shows the end of
         * the last game ([Game.open]): it has FITS when the winners end it exactly at its last point, and CHECK with [WINNER]
         * when they end it earlier or when a point has no winner.
         */
        OPEN,

        /** NOT_CHECKED: a point with no server is in the game or beside it. */
        NO_SERVER,

        /** NOT_CHECKED: no game can have this number of points (also the runs of a tiebreak). */
        LENGTH,

        /** NOT_CHECKED: the read serve sides do not agree with the count, and they show no clear place. */
        SIDES,

        /** NOT_CHECKED: a run of less than [MIN_POINTS] points is beside the game, so its border is not sure. */
        BORDER,

        /** NOT_CHECKED: the user decided all points, and the game still does not fit. The user is right. */
        USER,

        /**
         * NOT_CHECKED: the user typed a score inside the game ([Point.scoreSet]), so the winners alone do not give its score.
         * Example: the players lost the score and played on after the end of the game. The sureness of the points is the one
         * of the detection. A typed score at the last point leaves a game that fits as it is.
         */
        SCORE_SET,
    }

    /**
     * A game of the list. [pointIds]: all its points, also those that do not count; each point of the list is in exactly
     * one game. [winner]: only for [State.FITS].
     * - [Reason.WINNER]: [pointId] is the point to look at first. [newWinner] is its winner that makes the game fit, only
     *   when no other single change does it; it is a hint, not a fact. [scoreEndId] is the point where the winners of now end
     *   the game too early, or null when they do not end it. The server serves until the last point that counts.
     * - [Reason.MISSING]: [afterId] and [beforeId] are the points beside the break. A null [afterId] is the start of the list.
     *
     * [changes] (the user, 2026-12-30), only for [Reason.WINNER]: each single change of a winner that makes the game fit, the
     * most probable one first. A winner that the user decided is not changed. Empty: no single change is sufficient, so two
     * winners or more are wrong. On three matches, a really wrong winner was in the list in 25 of 28 games.
     *
     * [gameWinner]: the winner of the game when all [changes] lead to the same player, or when the user decided the last
     * point (its winner wins the game); right in 23 of 25 games. [lastPointFirst]: the changes lead to both players, so the
     * user must look at the last point first. The winner of a game that fits is in [winner].
     *
     * [open]: the last game with FITS or CHECK (the user, 2026-12-30). No server change shows its end, so FITS is a weaker proof
     * here. CHECK: a change "makes the game fit" when the game does not end before its last point. [gameWinner] is null. A
     * point with no winner that both players can win is the only suspect, with no change, because the score says nothing
     * about it.
     *
     * [suspects]: all points of [State.CHECK] that the list highlights at the same time (the user, 2026-12-30), the most
     * probable one first; empty for the other states. [Reason.WINNER] with [changes]: their points, and the points with no
     * winner. With no change: [pointId], and the other points with no winner or with a sureness that is not sure
     * ([AdvancedReview.checkWinner]). On three matches (37 games), these were 111 of 263 points, with 48 of the 58 wrong or
     * missing winners (part 20 of the note).
     * [Reason.MISSING]: the points beside the break; [afterId] is in the game before when the break is at the start of the game.
     *
     * [probable]: the part of [suspects] with the most probable faults (the warning sign), in the same order.
     * [Reason.WINNER] with [changes]: only [pointId], the last point ([lastPointFirst]) or the point of the most probable
     * change. With no change: [pointId], and the other points with no winner or with a sureness under [PROBABLE].
     * [Reason.MISSING]: the same points as [suspects].
     */
    data class Game(
        val pointIds: List<String>,
        val server: Int?,
        val state: State,
        val reason: Reason? = null,
        val winner: Int? = null,
        val pointId: String? = null,
        val newWinner: Int? = null,
        val scoreEndId: String? = null,
        val afterId: String? = null,
        val beforeId: String? = null,
        val suspects: List<String> = emptyList(),
        val probable: List<String> = emptyList(),
        val changes: List<Change> = emptyList(),
        val gameWinner: Int? = null,
        val lastPointFirst: Boolean = false,
        val open: Boolean = false,
    )

    /** The game fits when [newWinner] wins the point [pointId] and all other winners stay. */
    data class Change(val pointId: String, val newWinner: Int)

    /**
     * [games]: in list order. [sureness]: for each point, the probability of its winner with the score of its game; for a
     * game that is not checked, or with a break of the serve sides, the probability of the detection. A winner that the
     * user decided has 1. No entry: the point has no winner, no probability, or does not count.
     */
    data class Result(val games: List<Game>, val sureness: Map<String, Double>)

    /** The smallest number of points of a game. */
    const val MIN_POINTS = 4

    /** The probability of a winner that the user decided, and the limit for all others: no winner is impossible. */
    private const val SURE = 0.999

    /** Under this sureness, the other winner is more probable with the score of the game. */
    private const val PROBABLE = 0.5

    /** Two values of the sureness with a smaller distance are equal. */
    private const val TIE = 1e-9

    /** The read sides on each side of a break: one wrong read at the first or the last point is no clear break. */
    private const val MIN_READ = 2

    /** The probability that player 1 of the project wins [point], or null when the detection does not know it. */
    fun probability(point: PointV1, detection: PointDetection): Double? {
        val nearWins = detection.rally.pNearWins ?: return null
        val near = AdvancedReview.nearPlayer(point, detection) ?: return null
        return if (near == 1) nearWins else 1 - nearWins
    }

    /**
     * The games of [points] (in list order). Null when the match has no check, and the list stays as it is: doubles, a manual
     * score, no games with advantage (no-ad, star point, a tiebreak only, plain points), or no point with a server.
     */
    fun check(points: List<Point>, rules: MatchRulesV1, doubles: Boolean): Result? {
        val scored = !doubles && !rules.manualScoring && rules.deuce == DeuceRule.ADVANTAGE &&
            (rules.structure == MatchStructure.SETS || rules.structure == MatchStructure.GAMES_ONLY)
        if (!scored || points.none { !it.noPoint && (it.userServer ?: it.detectedServer) != null }) return null
        val runs = runs(points)
        val sureness = HashMap<String, Double>()
        points.filter { !it.noPoint }.forEach { point -> today(point)?.let { sureness[point.id] = it } }
        return Result(runs.indices.map { game(runs, it, sureness) }, sureness)
    }

    /**
     * A run of points with the same server. [counted]: the points that count. [unknown]: one of them has no server.
     * [endUnknown]: the last one has no server, so it can also be the first point of the next run.
     */
    private class Run(val server: Int?) {
        val all = ArrayList<Point>()
        val counted get() = all.filter { !it.noPoint }
        var unknown = false
        var endUnknown = false

        fun notChecked(reason: Reason) = Game(all.map { it.id }, server, State.NOT_CHECKED, reason)
    }

    /** A new run at each change of the server. A point with no server stays in the run before it. */
    private fun runs(points: List<Point>): List<Run> {
        val servers = servers(points)
        val runs = ArrayList<Run>()
        points.forEachIndexed { index, point ->
            val server = servers[index]
            val last = runs.lastOrNull()
            val run = when {
                last == null -> Run(server ?: servers.firstOrNull { it != null }).also(runs::add)
                server == null || server == last.server -> last
                else -> Run(server).also(runs::add)
            }
            run.all += point
            if (!point.noPoint) {
                run.endUnknown = server == null
                run.unknown = run.unknown || run.endUnknown
            }
        }
        return runs
    }

    /**
     * The server of each point: the one of the user, else the detected one. A point that the user decided (also a point
     * that the user added) can have no server: it takes the server of the points beside it. Between two games, it belongs to
     * the next game only when the first point of that game was read on the ad side. A point that does not count, and a
     * detected point with no server, has null.
     */
    private fun servers(points: List<Point>): List<Int?> {
        val servers = points.map { if (it.noPoint) null else it.userServer ?: it.detectedServer }.toMutableList()
        points.forEachIndexed { index, point ->
            if (point.noPoint || !point.decided || servers[index] != null) return@forEachIndexed
            val before = (index - 1 downTo 0).firstOrNull { !points[it].noPoint }?.let { servers[it] }
            val next = (index + 1..points.lastIndex).firstOrNull { !points[it].noPoint && servers[it] != null }
            servers[index] = when {
                next == null -> before
                before == null && (0 until index).any { !points[it].noPoint } -> null
                before == null || servers[next] == before || points[next].side == ServeSide.AD -> servers[next]
                else -> before
            }
        }
        return servers
    }

    /** The check of the run [index], and the new sureness of its points in [sureness]. */
    private fun game(runs: List<Run>, index: Int, sureness: MutableMap<String, Double>): Game {
        val run = runs[index]
        if (run.all.none { it.scoreSet }) return winnersGame(runs, index, sureness)
        val last = run.all.indexOfLast { !it.noPoint }
        if (run.all.take(maxOf(last, 0)).none { it.scoreSet }) {
            val withScore = HashMap(sureness)
            val game = winnersGame(runs, index, withScore)
            if (game.state == State.FITS) return game.also { sureness.putAll(withScore) }
        }
        return run.notChecked(Reason.SCORE_SET)
    }

    /** The check of the run [index] when its winners alone give the score. */
    private fun winnersGame(runs: List<Run>, index: Int, sureness: MutableMap<String, Double>): Game {
        val run = runs[index]
        val points = run.counted
        val before = runs.getOrNull(index - 1)
        val next = runs.getOrNull(index + 1)
        if (next == null) return openGame(run, before, sureness)
        if (run.unknown || before?.endUnknown == true) return run.notChecked(Reason.NO_SERVER)
        // One wrong server in a game makes a short run, and the parts of the game beside it only look like games. The last run
        // is open, so it can be short.
        val beside = listOfNotNull(before, next.takeIf { index + 1 < runs.lastIndex })
        if (beside.any { it.counted.size < MIN_POINTS }) return run.notChecked(Reason.BORDER)

        val sides = sides(points)
        if (sides is Sides.Break && (possible(points.size + 1) || possible(points.size - 1))) {
            if (points.all { it.decided }) return run.notChecked(Reason.USER)
            val after = if (sides.place > 0) points[sides.place - 1] else before?.counted?.lastOrNull()
            val at = points[sides.place]
            val beside = listOfNotNull(after?.id, at.id)
            return Game(run.all.map { it.id }, run.server, State.CHECK, Reason.MISSING, afterId = after?.id, beforeId = at.id,
                suspects = beside, probable = beside)
        }
        if (!possible(points.size)) return run.notChecked(Reason.LENGTH)
        if (sides != Sides.Agree) return run.notChecked(Reason.SIDES)

        val winners = points.map { it.winner }
        val fits = endsAtLast(winners)
        if (!fits && points.all { it.decided }) return run.notChecked(Reason.USER)
        if (!fits) return winnerCheck(run, open = false, sureness)
        scoreSureness(points, open = false, sureness)
        return Game(run.all.map { it.id }, run.server, State.FITS, winner = winners.last())
    }

    /**
     * The last game: no server change shows its end. It fits when it ends at its last point, and it must not end earlier. With
     * no server change before it, or with a doubt about its start, it is not checked.
     */
    private fun openGame(run: Run, before: Run?, sureness: MutableMap<String, Double>): Game {
        val points = run.counted
        val sure = before != null && !run.unknown && !before.endUnknown && before.counted.size >= MIN_POINTS && sides(points) == Sides.Agree
        val winners = points.map { it.winner }
        return when {
            !sure -> run.notChecked(Reason.OPEN)
            endsAtLast(winners) -> {
                scoreSureness(points, open = true, sureness)
                Game(run.all.map { it.id }, run.server, State.FITS, winner = winners.last(), open = true)
            }
            notEndedEarly(winners) -> run.notChecked(Reason.OPEN)
            points.all { it.decided } -> run.notChecked(Reason.USER)
            else -> winnerCheck(run, open = true, sureness)
        }
    }

    /** The new [sureness] of [points], with the score of their game. */
    private fun scoreSureness(points: List<Point>, open: Boolean, sureness: MutableMap<String, Double>) {
        withScore(points.map(::p1Of), open).forEachIndexed { i, p ->
            val point = points[i]
            if (!point.decided && point.p1Wins != null) of(point.winner, p)?.let { sureness[point.id] = it }
        }
    }

    /** [State.CHECK] with [Reason.WINNER] for the game [run], which does not fit. [open]: it is the last game. */
    private fun winnerCheck(run: Run, open: Boolean, sureness: MutableMap<String, Double>): Game {
        val points = run.counted
        val winners = points.map { it.winner }
        val p1 = points.map(::p1Of)
        scoreSureness(points, open, sureness)

        // The changes of one winner that make the game fit, the most probable one first, then in list order. A new winner is
        // named only when no other change fits: in three matches it was right in 10 of 12 such games, and in 7 of 13 of the
        // other games where all changes lead to the same game winner.
        val fitting = points.indices.filter { !points[it].decided }.flatMap { i ->
            listOf(1, 2).filter { winner ->
                val changed = winners.toMutableList().also { it[i] = winner }
                winner != winners[i] && if (open) notEndedEarly(changed) else endsAtLast(changed)
            }.map { i to it }
        }
        // Only in the last game: both players can win the one point with no winner.
        val either = fitting.firstOrNull { (i, _) -> fitting.count { it.first == i } > 1 }?.let { points[it.first] }
        val changes = if (either != null) emptyList() else fitting.sortedByDescending { (i, winner) -> Math.round(of(winner, p1[i])!! / TIE) }
        // The winner of the last point wins the game.
        val last = points.last()
        val gameWinners = if (open) emptySet() else changes.map { (i, winner) -> if (i == points.lastIndex) winner else last.winner }.toSet()
        val lastPointFirst = gameWinners.size > 1
        val point = when {
            lastPointFirst -> last
            changes.isNotEmpty() -> points[changes.first().first]
            else -> leastSure(points.filter { !it.decided }, sureness)
        }
        val suspects = when {
            either != null -> listOf(either)
            changes.isEmpty() -> suspects(points, point, sureness)
            else -> (listOf(point) + changes.map { points[it.first] } + points.filter { it.winner == null }).distinct()
        }
        val probable = if (changes.isEmpty()) suspects.filter { it.id == point.id || sure(it, sureness) < PROBABLE } else listOf(point)
        return Game(run.all.map { it.id }, run.server, State.CHECK, Reason.WINNER, pointId = point.id, newWinner = changes.singleOrNull()?.second,
            scoreEndId = (MIN_POINTS until points.size).firstOrNull { endsAtLast(winners.take(it)) }?.let { points[it - 1].id },
            suspects = suspects.map { it.id }, probable = probable.map { it.id }, changes = changes.map { (i, winner) -> Change(points[i].id, winner) },
            gameWinner = gameWinners.singleOrNull() ?: last.winner.takeIf { last.decided && !open }, lastPointFirst = lastPointFirst, open = open)
    }

    /**
     * [first], then the points with no winner and the points that are not sure: the lowest sureness first, then in list
     * order. A winner with no known sureness is no suspect: else a result with no probabilities marks each row.
     */
    private fun suspects(points: List<Point>, first: Point, sureness: Map<String, Double>): List<Point> {
        val others = points.filter { point ->
            point.id != first.id && (point.winner == null || sureness[point.id]?.let(AdvancedReview::checkWinner) == true)
        }
        return listOf(first) + others.sortedBy { Math.round(sure(it, sureness) / TIE) }
    }

    /** The sureness of [point] for the order: 0 with no winner, 0.5 when it is not known. */
    private fun sure(point: Point, sureness: Map<String, Double>): Double =
        if (point.winner == null) 0.0 else sureness[point.id] ?: 0.5

    /**
     * The point with the lowest sureness. In a game of 4 points, all points of one winner have the same sureness: then the
     * detection decides, and not the last digit of the calculation.
     */
    private fun leastSure(points: List<Point>, sureness: Map<String, Double>): Point {
        val lowest = points.minOf { sure(it, sureness) }
        return points.filter { sure(it, sureness) <= lowest + TIE }.minBy { today(it) ?: 0.0 }
    }

    /** The probability of player 1 for the count: sure for a winner of the user, 0.5 when it is not known. */
    private fun p1Of(point: Point): Double = when {
        point.decided && point.winner != null -> if (point.winner == 1) SURE else 1 - SURE
        else -> (point.p1Wins ?: 0.5).coerceIn(1 - SURE, SURE)
    }

    /** The sureness of today: 1 for a winner of the user, else the probability of the detection for the winner. */
    private fun today(point: Point): Double? = when {
        point.winner == null -> null
        point.decided -> 1.0
        else -> point.p1Wins?.let { of(point.winner, it) }
    }

    private fun of(winner: Int?, p1: Double): Double? = when (winner) {
        1 -> p1
        2 -> 1 - p1
        else -> null
    }

    /** The read serve sides of a run against the order deuce, ad, deuce, ad. */
    private sealed interface Sides {
        data object Agree : Sides

        /** One clear break: from the point [place] on, all sides are the other ones (0: the run starts on the ad side). */
        data class Break(val place: Int) : Sides

        data object Unclear : Sides
    }

    private fun sides(points: List<Point>): Sides {
        // True: the side agrees with the count from the first point.
        val read = points.indices.mapNotNull { i -> points[i].side?.let { i to ((it == ServeSide.DEUCE) == (i % 2 == 0)) } }
        val (agree, other) = read.partition { it.second }
        if (other.isEmpty()) return Sides.Agree
        val place = other.first().first
        val clear = agree.all { it.first < place } && other.size >= MIN_READ && (agree.isEmpty() || agree.size >= MIN_READ)
        // With no side read before it, the break is at the start of the run.
        return if (clear) Sides.Break(if (agree.isEmpty()) 0 else place) else Sides.Unclear
    }

    /** True when a game with advantage can have [size] points: 4, 5, 6, 8, 10, ... */
    private fun possible(size: Int): Boolean = size in MIN_POINTS..6 || size > 6 && size % 2 == 0

    private fun ended(p1: Int, p2: Int): Boolean = maxOf(p1, p2) >= MIN_POINTS && abs(p1 - p2) >= 2

    /** True when the game with [winners] ends at its last point, and not earlier. */
    private fun endsAtLast(winners: List<Int?>): Boolean {
        var p1 = 0
        var p2 = 0
        winners.forEachIndexed { index, winner ->
            when (winner) {
                1 -> p1++
                2 -> p2++
                else -> return false
            }
            if (ended(p1, p2) != (index == winners.lastIndex)) return false
        }
        return true
    }

    /** True when each point has a winner and the game does not end before its last point. */
    private fun notEndedEarly(winners: List<Int?>): Boolean {
        var p1 = 0
        var p2 = 0
        winners.forEachIndexed { index, winner ->
            when (winner) {
                1 -> p1++
                2 -> p2++
                else -> return false
            }
            if (index < winners.lastIndex && ended(p1, p2)) return false
        }
        return true
    }

    /**
     * The probability that player 1 wins each point, over all courses of a game that ends exactly at the last point, or with
     * [open] not before it. [p1]: the same probabilities without the score. Not [open]: the number of points must be [possible].
     */
    private fun withScore(p1: List<Double>, open: Boolean): List<Double> {
        val n = p1.size
        // from[i][a], to[i][a]: the probability to come to, and to go on from, a points of player 1 after i points.
        val from = Array(n + 1) { DoubleArray(it + 1) }
        val to = Array(n + 1) { DoubleArray(it + 1) }
        from[0][0] = 1.0
        for (i in 0 until n) for (a in 0..i) {
            if (ended(a, i - a)) continue
            from[i + 1][a + 1] += from[i][a] * p1[i]
            from[i + 1][a] += from[i][a] * (1 - p1[i])
        }
        for (a in 0..n) if (open || ended(a, n - a)) to[n][a] = 1.0
        for (i in n - 1 downTo 0) for (a in 0..i) {
            if (!ended(a, i - a)) to[i][a] = p1[i] * to[i + 1][a + 1] + (1 - p1[i]) * to[i + 1][a]
        }
        return p1.indices.map { i ->
            (0..i).sumOf { a -> if (ended(a, i - a)) 0.0 else from[i][a] * p1[i] * to[i + 1][a + 1] } / to[0][0]
        }
    }
}
