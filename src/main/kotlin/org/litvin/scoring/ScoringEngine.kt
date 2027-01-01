package org.litvin.scoring

import org.litvin.points.PointV1
import kotlin.math.abs
import kotlin.math.max

/**
 * Pure scoring computation engine.
 *
 * Given the chronological list of points, the outcome of each point and the match rules, it computes:
 * - MatchState snapshot after each point
 * - History of completed sets up to each point
 * - The server of each point
 *
 * No side effects; suitable for reuse by different UIs.
 */
object ScoringEngine {
    // Computed match state snapshot for current selection/index
    data class MatchState(
        val p1Pts: Int, // internal tennis points counter (0..N) or tiebreak points when isTiebreak = true
        val p2Pts: Int,
        val gamesP1: Int,
        val gamesP2: Int,
        val setsP1: Int,
        val setsP2: Int,
        val lastGameWonBy: Int?, // 1,2 or null
        val lastSetWonBy: Int?,  // 1,2 or null
        val isTiebreak: Boolean,
        /** True after the last point of the match. Manual scoring does not end the match. */
        val matchEnded: Boolean = false,
    ) {
        companion object {
            val INITIAL = MatchState(0, 0, 0, 0, 0, 0, null, null, false)
        }
    }

    /**
     * The games of a completed set. In [MatchStructure.RALLY_GAMES], a set is a table tennis game, and [p1] and [p2]
     * are its points, for example 11–7. When [tiebreak] is true, [tiebreakP1] and [tiebreakP2] are the tiebreak points,
     * for example 8–6 for a 7–6 set. A set that the user marks as won in manual scoring has no tiebreak points.
     */
    data class SetScore(val p1: Int, val p2: Int, val tiebreak: Boolean, val tiebreakP1: Int = 0, val tiebreakP2: Int = 0)

    /** The largest unit that a player wins with a point. The order is from small to large. */
    enum class Stake { NONE, GAME, SET, MATCH }

    /** What each player wins if that player wins the point. For example, a break point gives the receiver [Stake.GAME]. */
    data class PointStakes(val p1: Stake, val p2: Stake) {
        fun of(player: Int): Stake = if (player == 1) p1 else p2

        companion object {
            val NONE = PointStakes(Stake.NONE, Stake.NONE)
        }
    }

    /**
     * The state before the first point, the state after each point, and the completed sets after each point.
     * [serverOfPoint] is the player (1 or 2) who serves each point, or null when the user did not mark a server.
     * [stakesOfPoint] tells what each player wins with each point. In manual scoring, no point has a stake.
     */
    data class Timeline(
        val initial: MatchState,
        val statesAfterPoint: List<MatchState>,
        val setsAfterPoint: List<List<SetScore>>,
        val serverOfPoint: List<Int?> = List(statesAfterPoint.size) { null },
        val stakesOfPoint: List<PointStakes> = List(statesAfterPoint.size) { PointStakes.NONE },
    ) {
        /** The state before the point at [index]. */
        fun stateBefore(index: Int): MatchState = if (index == 0) initial else statesAfterPoint[index - 1]
    }

    /**
     * Compute timeline snapshots for the whole match based on outcomes applied to points order.
     * Returns Pair(statesAfterPoint, setHistoryAfterPoint)
     */
    fun computeTimeline(
        points: List<PointV1>,
        outcomesByPointId: Map<String, Outcome>,
        rules: MatchRulesV1 = MatchRulesV1(),
        manualMarks: ManualScoreMarks = ManualScoreMarks(),
    ): Pair<MutableList<MatchState>, MutableList<List<SetScore>>> {
        val timeline = timeline(points, outcomesByPointId, rules, manualMarks)
        return Pair(timeline.statesAfterPoint.toMutableList(), timeline.setsAfterPoint.toMutableList())
    }

    /**
     * Computes the full [Timeline]. [Outcome.NONE] keeps the score. A point without an outcome is [Outcome.NONE].
     *
     * Serve: [serverMarks] holds the server that the user marked on a point. Without marks, no point has a server.
     * With marks, every point has a server:
     * - The server changes after each game. In a tiebreak, the first server serves one point,
     *   then the players serve two points each. The player who received first in a set tiebreak
     *   serves the first game of the next set.
     * - In a [MatchStructure.TOTAL_POINTS] match, each side serves [MatchRulesV1.serveTurnPoints] points in a row.
     * - In a [MatchStructure.RALLY_GAMES] match (table tennis), each side serves [MatchRulesV1.serveTurnPoints] points
     *   in a row, and from 10–10 one point each. The player who received first in a game serves first in the next game.
     * - A mark sets the server of its point. The next points of the same game (or tiebreak) continue from the mark.
     * - The points before the first mark get the servers that lead to the first mark.
     *
     * Overrides: [ManualScoreMarks.overrides] sets parts of the score after a point. The next points count from it.
     */
    fun timeline(
        points: List<PointV1>,
        outcomesByPointId: Map<String, Outcome>,
        rules: MatchRulesV1 = MatchRulesV1(),
        manualMarks: ManualScoreMarks = ManualScoreMarks(),
        serverMarks: Map<String, Outcome> = emptyMap(),
    ): Timeline {
        val match = Match(rules.normalized())
        val initial = match.snapshot()
        val states = ArrayList<MatchState>(points.size)
        val sets = ArrayList<List<SetScore>>(points.size)
        val servers = ArrayList<Int>(points.size)
        val stakes = ArrayList<PointStakes>(points.size)
        var marked = false
        for (point in points) {
            match.startPoint()
            serverMarks[point.id]?.playerNumber()?.let { server ->
                // Before the first mark, the servers are a guess that starts with player 1. Swap them when the guess is wrong.
                if (!marked && match.server() != server) servers.replaceAll(::otherPlayer)
                marked = true
                match.setServer(server)
            }
            servers += match.server()
            stakes += PointStakes(match.stakeIfWonBy(1), match.stakeIfWonBy(2))
            when (outcomesByPointId[point.id]) {
                Outcome.P1 -> match.pointWonBy(1)
                Outcome.P2 -> match.pointWonBy(2)
                Outcome.NONE, null -> Unit
            }
            if (match.rules.manualScoring) {
                manualMarks.gameWins[point.id]?.playerNumber()?.let(match::markGameWon)
                manualMarks.setWins[point.id]?.playerNumber()?.let(match::markSetWon)
            }
            manualMarks.overrides[point.id]?.let(match::applyOverride)
            states += match.snapshot()
            sets += match.completedSets.toList()
        }
        return Timeline(initial, states, sets, if (marked) servers else servers.map { null }, stakes)
    }

    /**
     * The tiebreak target of [MatchStructure.PLAIN_POINTS] and [MatchStructure.TOTAL_POINTS]. No score gets to it,
     * so the tiebreak does not end.
     */
    private const val ENDLESS_TIEBREAK_TARGET = Int.MAX_VALUE

    /** [DeuceRule.STAR_POINT]: the points of each side at the third deuce. The next point wins the game. */
    private const val STAR_POINT_SCORE = 5

    /**
     * True when the next point wins the game for both sides: the golden point ([DeuceRule.NO_AD]) or the star point
     * ([DeuceRule.STAR_POINT]). [before] is the score before the point.
     */
    fun isDecidingPoint(before: MatchState, rules: MatchRulesV1): Boolean {
        if (rules.manualScoring || before.isTiebreak || before.p1Pts != before.p2Pts) return false
        return when (rules.deuce) {
            DeuceRule.ADVANTAGE -> false
            DeuceRule.NO_AD -> before.p1Pts >= 3
            DeuceRule.STAR_POINT -> before.p1Pts >= STAR_POINT_SCORE
        }
    }

    private fun otherPlayer(player: Int): Int = 3 - player

    private fun Outcome.playerNumber(): Int? = when (this) {
        Outcome.P1 -> 1
        Outcome.P2 -> 2
        Outcome.NONE -> null
    }

    /** Mutable match score. It applies the point outcomes one by one. */
    private class Match(val rules: MatchRulesV1) {
        var p1Pts = 0
        var p2Pts = 0
        var gamesP1 = 0
        var gamesP2 = 0
        var setsP1 = 0
        var setsP2 = 0
        var isTiebreak = false

        /** The points that win the current tiebreak. */
        var tiebreakTarget = rules.tiebreakPoints

        /** True for a match tiebreak or a single tiebreak: its winner gets a 1–0 set, not a game. */
        var tiebreakReplacesSet = false

        /** The server of the current game, or the first server of the current tiebreak. */
        var gameServer = 1

        /** True after the last point of the match. A [MatchStructure.TOTAL_POINTS] match can end in a draw. */
        var ended = false
        var matchWonBy: Int? = null
        var gameWonBy: Int? = null
        var setWonBy: Int? = null
        val completedSets = mutableListOf<SetScore>()

        init {
            if (!rules.manualScoring) {
                when (rules.structure) {
                    MatchStructure.SINGLE_TIEBREAK -> startTiebreak(rules.tiebreakPoints, replacesSet = true)
                    MatchStructure.PLAIN_POINTS, MatchStructure.TOTAL_POINTS ->
                        startTiebreak(ENDLESS_TIEBREAK_TARGET, replacesSet = true)
                    // Each table tennis game uses the tiebreak counter: the points are 1, 2, 3, with a two-point lead.
                    MatchStructure.RALLY_GAMES -> startTiebreak(rules.tiebreakPoints, replacesSet = true)
                    MatchStructure.SETS, MatchStructure.GAMES_ONLY -> Unit
                }
            }
        }

        fun startPoint() {
            gameWonBy = null
            setWonBy = null
        }

        fun pointWonBy(player: Int) {
            if (ended) return
            if (player == 1) p1Pts++ else p2Pts++
            if (rules.manualScoring) return
            when {
                rules.structure == MatchStructure.TOTAL_POINTS -> checkTotalPoints()
                isTiebreak -> checkTiebreak()
                else -> checkGame()
            }
        }

        /** Plays the next point on a copy of the match, and tells what [player] wins with it. */
        fun stakeIfWonBy(player: Int): Stake {
            if (rules.manualScoring || ended) return Stake.NONE
            val next = copy().apply { pointWonBy(player) }
            return when {
                next.matchWonBy != null -> Stake.MATCH
                next.setWonBy != null -> Stake.SET
                next.gameWonBy != null -> Stake.GAME
                else -> Stake.NONE
            }
        }

        /** Returns an independent copy. Copy each new field here too. */
        private fun copy(): Match = Match(rules).also { m ->
            m.p1Pts = p1Pts; m.p2Pts = p2Pts
            m.gamesP1 = gamesP1; m.gamesP2 = gamesP2
            m.setsP1 = setsP1; m.setsP2 = setsP2
            m.isTiebreak = isTiebreak
            m.tiebreakTarget = tiebreakTarget
            m.tiebreakReplacesSet = tiebreakReplacesSet
            m.gameServer = gameServer
            m.ended = ended
            m.matchWonBy = matchWonBy
            m.gameWonBy = gameWonBy
            m.setWonBy = setWonBy
            m.completedSets += completedSets
        }

        fun markGameWon(player: Int) {
            addGame(player)
            p1Pts = 0; p2Pts = 0
            gameWonBy = player
            changeServer()
        }

        /** The server of the next point. */
        fun server(): Int = if (receiverServes()) otherPlayer(gameServer) else gameServer

        /** Makes [player] the server of the next point. The rest of the game or tiebreak continues from it. */
        fun setServer(player: Int) {
            gameServer = if (receiverServes()) otherPlayer(player) else player
        }

        /** True when the next point is served by the player who did not serve the first point of the game or tiebreak. */
        private fun receiverServes(): Boolean = when {
            rules.structure == MatchStructure.TOTAL_POINTS && !rules.manualScoring -> otherSideServeTurn()
            rules.isRallyGames -> rallyReceiverServes()
            isTiebreak -> tiebreakReceiverServes()
            else -> false
        }

        /** [MatchStructure.TOTAL_POINTS]: each side serves [MatchRulesV1.serveTurnPoints] points in a row. */
        private fun otherSideServeTurn(): Boolean = ((p1Pts + p2Pts) / rules.serveTurnPoints) % 2 == 1

        /**
         * [MatchStructure.RALLY_GAMES]: each side serves [MatchRulesV1.serveTurnPoints] points in a row. When both sides
         * have one point less than the game (10–10 in a game to 11), the serve changes after each point.
         */
        private fun rallyReceiverServes(): Boolean {
            val deuce = tiebreakTarget - 1
            val played = p1Pts + p2Pts
            if (minOf(p1Pts, p2Pts) < deuce) return (played / rules.serveTurnPoints) % 2 == 1
            // The turn at the first deuce continues from the serve turns before it, then the serve alternates.
            val atDeuce = (2 * deuce / rules.serveTurnPoints) % 2 == 1
            return atDeuce != ((played - 2 * deuce) % 2 == 1)
        }

        /** Tiebreak: the first server serves point 1, then each player serves two points (2–3, 4–5, ...). */
        private fun tiebreakReceiverServes(): Boolean = ((p1Pts + p2Pts + 1) / 2) % 2 == 1

        /** After a game, the other player serves. After a tiebreak, the player who received first serves. */
        private fun changeServer() {
            gameServer = otherPlayer(gameServer)
        }

        /**
         * Sets the parts of the score that [override] has. The sets and the games also set the phase of the match:
         * a set tiebreak, a match tiebreak, or the end of the match.
         *
         * A typed score can put back a game that the point had ended (or a table tennis game, which is a set here): the
         * typed points are not 0–0, and the typed games or sets are not the ones that the engine has after the game end.
         * Then that game did not end: the point gets no "game won" and no "set won" flag, and the server of the game
         * stays (the user, 2027-01-01). Before, the serve went to the other player one game too early. When only points
         * are typed (for example 15–0, because the first point of the next game is not in the video), or the typed games
         * and sets are the ones of the engine, the game end and the change of the server stay. A typed score that only
         * skips games does not change the serve order: nobody knows who served the skipped games. The typed score itself
         * stays as the user typed it, and server marks still win over the computed server.
         */
        fun applyOverride(override: ScoreOverrideV1) {
            val putsGameBack = !rules.manualScoring && (gameWonBy != null || setWonBy != null) &&
                override.points.let { it != null && (it.p1 > 0 || it.p2 > 0) } &&
                (override.games.let { it != null && (it.p1 != gamesP1 || it.p2 != gamesP2) } ||
                    override.sets.let { sets ->
                        sets != null && (sets.count { it.p1 > it.p2 } != setsP1 || sets.count { it.p2 > it.p1 } != setsP2)
                    })
            override.sets?.let { sets ->
                completedSets.clear()
                sets.forEach { set ->
                    val tiebreak = set.tiebreakP1 != null && set.tiebreakP2 != null
                    completedSets += SetScore(set.p1, set.p2, tiebreak, set.tiebreakP1 ?: 0, set.tiebreakP2 ?: 0)
                }
                setsP1 = sets.count { it.p1 > it.p2 }
                setsP2 = sets.count { it.p2 > it.p1 }
            }
            override.games?.let { games ->
                gamesP1 = games.p1.coerceAtLeast(0)
                gamesP2 = games.p2.coerceAtLeast(0)
            }
            if (override.sets != null || override.games != null) refreshPhase()
            override.points?.let { points ->
                if (putsGameBack) {
                    // Each game end (and each set end of a table tennis game) gave the serve to the other player once
                    gameWonBy = null
                    setWonBy = null
                    changeServer()
                }
                p1Pts = points.p1.coerceAtLeast(0)
                p2Pts = points.p2.coerceAtLeast(0)
                if (rules.structure == MatchStructure.TOTAL_POINTS && !rules.manualScoring) refreshTotalPoints()
            }
        }

        /** After a change of the sets or the games: the match ends, a tiebreak starts, or the match goes on. */
        private fun refreshPhase() {
            if (rules.manualScoring) return
            if (rules.isRallyGames) return refreshRallyPhase()
            if (rules.structure != MatchStructure.SETS) return
            val setsToWin = rules.setsToWin()
            ended = max(setsP1, setsP2) >= setsToWin
            matchWonBy = if (!ended) null else if (setsP1 > setsP2) 1 else 2
            when {
                ended -> isTiebreak = false
                rules.hasMatchTiebreakDecider() && setsP1 == setsToWin - 1 && setsP2 == setsToWin - 1 -> {
                    isTiebreak = true
                    tiebreakTarget = MatchRulesV1.MATCH_TIEBREAK_POINTS
                    tiebreakReplacesSet = true
                }
                rules.setTiebreak && gamesP1 == rules.setTiebreakGames() && gamesP2 == rules.setTiebreakGames() -> {
                    isTiebreak = true
                    tiebreakTarget = rules.tiebreakPoints
                    tiebreakReplacesSet = false
                }
                else -> isTiebreak = false
            }
        }

        /** [MatchStructure.RALLY_GAMES]: after a change of the games, the match ends, or the next game starts. */
        private fun refreshRallyPhase() {
            val setsToWin = rules.setsToWin()
            ended = max(setsP1, setsP2) >= setsToWin
            matchWonBy = if (!ended) null else if (setsP1 > setsP2) 1 else 2
            isTiebreak = !ended
            tiebreakTarget = rules.tiebreakPoints
            tiebreakReplacesSet = true
            gamesP1 = 0; gamesP2 = 0
        }

        /** [MatchStructure.TOTAL_POINTS]: after a change of the points, the match ends at the total points or goes on. */
        private fun refreshTotalPoints() {
            ended = false
            matchWonBy = null
            checkTotalPoints()
        }

        fun markSetWon(player: Int) {
            completeSet(player, SetScore(gamesP1, gamesP2, false))
        }

        fun snapshot() = MatchState(
            p1Pts = p1Pts,
            p2Pts = p2Pts,
            gamesP1 = gamesP1,
            gamesP2 = gamesP2,
            setsP1 = setsP1,
            setsP2 = setsP2,
            lastGameWonBy = gameWonBy,
            lastSetWonBy = setWonBy,
            isTiebreak = isTiebreak,
            matchEnded = ended,
        )

        private fun checkGame() {
            val lead = abs(p1Pts - p2Pts)
            val top = max(p1Pts, p2Pts)
            val won = when (rules.deuce) {
                DeuceRule.ADVANTAGE -> top >= 4 && lead >= 2
                DeuceRule.NO_AD -> top >= 4
                // After two lost advantages, the point at 5–5 decides the game.
                DeuceRule.STAR_POINT -> top >= 4 && (lead >= 2 || (lead == 1 && minOf(p1Pts, p2Pts) >= STAR_POINT_SCORE))
            }
            if (won) winGame(if (p1Pts > p2Pts) 1 else 2)
        }

        /** [MatchStructure.TOTAL_POINTS]: the match ends after the total points. The score stays on the scoreboard. */
        private fun checkTotalPoints() {
            if (p1Pts + p2Pts < rules.totalPoints) return
            ended = true
            matchWonBy = when {
                p1Pts > p2Pts -> 1
                p2Pts > p1Pts -> 2
                else -> null
            }
        }

        private fun winGame(player: Int) {
            markGameWon(player)
            if (rules.structure != MatchStructure.SETS) return
            val lead = abs(gamesP1 - gamesP2)
            val top = max(gamesP1, gamesP2)
            if (top >= rules.gamesPerSet && lead >= 2) {
                completeSet(player, SetScore(gamesP1, gamesP2, false))
            } else if (rules.setTiebreak && gamesP1 == rules.setTiebreakGames() && gamesP2 == rules.setTiebreakGames()) {
                startTiebreak(rules.tiebreakPoints, replacesSet = false)
            }
        }

        private fun checkTiebreak() {
            val lead = abs(p1Pts - p2Pts)
            if (max(p1Pts, p2Pts) < tiebreakTarget || lead < 2) return
            val player = if (p1Pts > p2Pts) 1 else 2
            // Keep the tiebreak points before the game and the set reset them.
            val tiebreakP1 = p1Pts
            val tiebreakP2 = p2Pts
            if (rules.isRallyGames) {
                // The player who received first in this game serves first in the next game.
                changeServer()
                completeSet(player, SetScore(tiebreakP1, tiebreakP2, false))
            } else if (tiebreakReplacesSet) {
                changeServer()
                val games = if (player == 1) 1 to 0 else 0 to 1
                completeSet(player, SetScore(games.first, games.second, true, tiebreakP1, tiebreakP2))
            } else {
                // The tiebreak winner wins the last game of the set, for example 7–6.
                markGameWon(player)
                completeSet(player, SetScore(gamesP1, gamesP2, true, tiebreakP1, tiebreakP2))
            }
        }

        private fun addGame(player: Int) {
            if (player == 1) gamesP1++ else gamesP2++
        }

        private fun completeSet(player: Int, score: SetScore) {
            completedSets += score
            if (player == 1) setsP1++ else setsP2++
            gamesP1 = 0; gamesP2 = 0
            p1Pts = 0; p2Pts = 0
            isTiebreak = false
            setWonBy = player
            if (rules.manualScoring) return
            val setsToWin = if (rules.structure == MatchStructure.SINGLE_TIEBREAK) 1 else rules.setsToWin()
            if (max(setsP1, setsP2) >= setsToWin) {
                matchWonBy = player
                ended = true
            } else if (rules.isRallyGames) {
                startTiebreak(rules.tiebreakPoints, replacesSet = true)
            } else if (rules.hasMatchTiebreakDecider() && setsP1 == setsToWin - 1 && setsP2 == setsToWin - 1) {
                startTiebreak(MatchRulesV1.MATCH_TIEBREAK_POINTS, replacesSet = true)
            }
        }

        private fun startTiebreak(target: Int, replacesSet: Boolean) {
            isTiebreak = true
            tiebreakTarget = target
            tiebreakReplacesSet = replacesSet
            p1Pts = 0; p2Pts = 0
        }
    }
}
