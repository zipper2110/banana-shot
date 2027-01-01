package org.litvin.stats

import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetails
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine

/**
 * The server of each point for the maps, checked against the detected serves (the manager, 2026-12-31). A wrong
 * winner and a typed score can give the score the wrong server for many games, while the detected serves are right.
 *
 * - A game with 2 or more points with a detected serve: the majority of them says if the server of the score is the
 *   other player. One detected serve is not enough (a single serve can be wrong).
 * - A game with fewer: the same as the nearest game that has them (at the same distance, the later one).
 *
 * [servers]: the server of each point of the project, or null when the score has none. [swapFrom]: the index of the
 * first point of the first run of 2 or more checked games in a row in which the detection sees the other player
 * serving, or null. The app only suggests: the score does not change.
 */
data class DetectedServers(val servers: List<Int?>, val swapFrom: Int?) {
    companion object {
        /** Each game needs this many points with a detected serve to decide. */
        const val MIN_SERVES = 2

        /** The games in a row that make the warning. */
        const val MIN_GAMES = 2

        fun of(facts: DetectionFacts, points: List<PointV1>, timeline: ScoringEngine.Timeline): DetectedServers {
            val score = timeline.serverOfPoint
            if (points.isEmpty() || score.all { it == null }) return DetectedServers(score, null)
            val serves = facts.shots.filter { it.isServe }.sortedBy { it.t }
            // The detected server of each point: the end of the first serve inside the clip
            val detected = points.map { clip ->
                val near = clip.auto?.nearPlayer?.takeIf { it == 1 || it == 2 } ?: return@map null
                val serve = serves.firstOrNull { it.t * 1000 >= clip.startMs && it.t * 1000 <= clip.endMs } ?: return@map null
                if (serve.near) near else 3 - near
            }
            // The game of each point: a new game when the sets or the games before the point change, or when the server
            // of the score changes (a typed score can set the games back while the server stays changed; a tiebreak
            // gives short parts)
            val games = IntArray(points.size)
            var game = 0
            var last: Triple<Int, Int, Int?>? = null
            for (i in points.indices) {
                val before = timeline.stateBefore(i)
                val key = Triple(before.setsP1 + before.setsP2, before.gamesP1 + before.gamesP2, score.getOrNull(i))
                if (last != null && key != last) game++
                last = key
                games[i] = game
            }
            val count = game + 1
            val agree = IntArray(count)
            val disagree = IntArray(count)
            for (i in points.indices) {
                val s = score.getOrNull(i) ?: continue
                val d = detected[i] ?: continue
                if (s == d) agree[games[i]]++ else disagree[games[i]]++
            }
            // The decision of each game: true = the other player serves, null = not decided
            val decided = Array(count) { g ->
                if (agree[g] + disagree[g] >= MIN_SERVES && agree[g] != disagree[g]) disagree[g] > agree[g] else null
            }
            val swap = BooleanArray(count) { g ->
                decided[g] ?: (1 until count).firstNotNullOfOrNull { step ->
                    // At the same distance the later game wins: the score is often wrong from a change of the server on
                    decided.getOrNull(g + step) ?: decided.getOrNull(g - step)
                } ?: false
            }
            val servers = score.mapIndexed { i, s -> s?.let { if (i < games.size && swap[games[i]]) 3 - it else it } }
            // The warning: 2 or more decided games in a row (games that are not decided do not break the row)
            var run = 0
            var runStart = -1
            var swapGame: Int? = null
            for (g in 0 until count) {
                val d = decided[g] ?: continue
                if (d) {
                    if (run == 0) runStart = g
                    run++
                    if (run >= MIN_GAMES) {
                        swapGame = runStart
                        break
                    }
                } else {
                    run = 0
                }
            }
            // The warning starts at the first game of the change: also the games before the row that are not decided
            val firstGame = swapGame?.let { g -> generateSequence(g) { it - 1 }.takeWhile { it >= 0 && swap[it] }.last() }
            val swapFrom = firstGame?.let { g -> games.indexOfFirst { it == g } }
            return DetectedServers(servers, swapFrom)
        }
    }
}

/**
 * The server mark that the note of [DetectedServers] suggests: [server] serves the point at [index] (the manager,
 * 2027-01-01). The same rule as the serve button of the Points tab: a normal server mark on the point, and no mark when
 * the score already gives that server without it. The scoring does not change.
 */
object ServerMarkFix {
    /** [score] with [server] (1 or 2) on the point at [index] of [points] (in time order), with the details resolved again. */
    fun withServer(points: List<PointV1>, score: ScoreV1, index: Int, server: Int): ScoreV1 {
        val point = points.getOrNull(index) ?: return score
        fun serverAt(s: ScoreV1) = ScoringEngine.timeline(points, s.outcomes, s.rules.normalized(), s.manualMarks(), s.serverMarks)
            .serverOfPoint.getOrNull(index)
        if (serverAt(score) == server) return score
        val without = score.serverMarks - point.id
        val marks = if (serverAt(score.copy(serverMarks = without)) != server) without + (point.id to if (server == 1) Outcome.P1 else Outcome.P2) else without
        return PointDetails.resolve(points, score.copy(serverMarks = marks))
    }
}
