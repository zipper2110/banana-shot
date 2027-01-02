package org.litvin.scoring

import org.litvin.points.PointV1
import org.litvin.scoring.ScoringEngine.Stake
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One value for each player. */
data class PerPlayer<T>(val p1: T, val p2: T) {
    operator fun get(player: Int): T = if (player == 1) p1 else p2
}

/** [won] of [total], for example 3 break points won of 7. */
data class Ratio(val won: Int, val total: Int) {
    /** The rounded percentage, or null when [total] is 0. */
    val percent: Int? get() = if (total == 0) null else (won * 100.0 / total).roundToInt()
}

/** Statistics that need the server of each point. */
data class ServeStats(
    /** The points that the player won on the player's own serve, of the points that the player served. */
    val servicePointsWon: PerPlayer<Ratio>,
    /** The points that the player won on the opponent's serve, of the points that the player received. */
    val returnPointsWon: PerPlayer<Ratio>,
    /** The service games that the player won (held), of the service games that the player completed. Tiebreaks are not service games. */
    val serviceGamesWon: PerPlayer<Ratio>,
    /** The break points that the player won, of the break points that the player had. */
    val breakPointsWon: PerPlayer<Ratio>,
) {
    /** The break points that the player saved, of the break points that the player faced. */
    val breakPointsSaved: PerPlayer<Ratio>
        get() = PerPlayer(lostBy(breakPointsWon.p2), lostBy(breakPointsWon.p1))

    /** The service games of the opponent that the player won (broke), of the service games that the opponent completed. */
    val returnGamesWon: PerPlayer<Ratio>
        get() = PerPlayer(lostBy(serviceGamesWon.p2), lostBy(serviceGamesWon.p1))

    /** The chances of the opponent that the opponent did not win. */
    private fun lostBy(opponent: Ratio) = Ratio(opponent.total - opponent.won, opponent.total)
}

/**
 * Statistics from the start and end times of the points.
 *
 * The point lengths (the average point, the average point won, the longest point, and the short and long points) use
 * only the point clips and the W clips. They skip the fault clips, the double faults, and the let clips (B-68). The
 * playing time includes all clips.
 */
data class TimeStats(
    /**
     * The match duration: from the start of the first point with a winner to the end of the last point with a winner.
     * It is not the length of the video. It is 0 when no point has a winner.
     */
    val durationMs: Long,
    /** The sum of the point durations. */
    val playingMs: Long,
    /** The average point duration, or null when there are no points. */
    val averagePointMs: Long?,
    /** The point with the longest duration, or null when there are no points. */
    val longestPoint: PointV1?,
    /** The average duration of the points that each player won, or null when the player won no points. */
    val averagePointMsWon: PerPlayer<Long?>,
    /** The duration and the winner of each point that has a winner. */
    val scoredDurations: List<ScoredDuration> = emptyList(),
)

/**
 * Statistics from the point details (B-68). Only a project in advanced mode has them.
 *
 * A pack counts in the range when its last clip (the point clip or the double fault) is in the range. A pack at the end
 * of the list with no point clip yet does not count. Each player is the player who made the ending (see
 * [PointDetails.playerOfEnding]): the double faults are the faults of the server.
 */
data class DetailStats(
    /**
     * The points with a known ending: an ace, a winner, an error, or a double fault. A point with a winner and no ending
     * (from basic mode, or from Q and E) is not a detailed point.
     */
    val detailedPoints: Int,
    val aces: PerPlayer<Int>,
    /** The aces and the [Ending.UNRETURNED_SERVE] endings of the player (B-76). */
    val unreturnedServes: PerPlayer<Int>,
    val doubleFaults: PerPlayer<Int>,
    /** The packs where the 1st serve was in, of the packs that the player served. Only packs with a known server count. */
    val firstServeIn: PerPlayer<Ratio>,
    /** The points that the server won on the 1st serve, of the points that the player played on the 1st serve. */
    val firstServePointsWon: PerPlayer<Ratio>,
    /** The points that the server won on the 2nd serve, of the points that the player played on the 2nd serve. */
    val secondServePointsWon: PerPlayer<Ratio>,
    /** The points that the player won on the 1st serve of the opponent, of the points that the opponent played on it (B-76). */
    val firstServeReturnPointsWon: PerPlayer<Ratio>,
    /** The points that the player won on the 2nd serve of the opponent, of the points that the opponent played on it (B-76). */
    val secondServeReturnPointsWon: PerPlayer<Ratio>,
    val winners: PerPlayer<Int>,
    val forcedErrors: PerPlayer<Int>,
    val unforcedErrors: PerPlayer<Int>,
    /** The forced and unforced errors. */
    val errors: Int,
    /** The errors of each player with each error kind. A kind with no error has the value 0 for both players. */
    val errorKinds: Map<ErrorKind, PerPlayer<Int>>,
    /** The points with an ending that ends the rally: an ace, a winner or an error. A double fault is not one. */
    val endingPoints: Int = detailedPoints,
    /** The points that started with a serve fault clip (a second serve or a double fault): the fault clips are marked. */
    val faultPoints: Int = 0,
) {
    /** The errors that have an error kind. */
    val errorsWithKind: Int get() = errorKinds.values.sumOf { it.p1 + it.p2 }

    /**
     * True when the points have endings that the user entered: [MIN_ENDING_POINTS] or more. Else an ace, a winner or an
     * error count of 0 is not known, and a "0" is a false fact (the manager, 2027-01-02).
     */
    val hasEndings: Boolean get() = endingPoints >= MIN_ENDING_POINTS

    /**
     * True when the serve numbers are known: the points have details, or serve fault clips (marked by the user, or from
     * the detection). The serve numbers count all service points, not only the points with an ending.
     */
    val hasServes: Boolean get() = detailedPoints > 0 || faultPoints > 0

    companion object {
        /** The points with an ending that the ace, winner and error rows need: one point is not enough. */
        const val MIN_ENDING_POINTS = 2
    }
}

/**
 * Statistics of a [MatchStructure.RALLY_GAMES] match (table tennis, TT-20 and TT-21). The engine stores each table
 * tennis game as an engine set (see [ScoringEngine.SetScore]).
 */
data class RallyStats(
    /**
     * The games where the player trailed by [FROM_BEHIND_LEAD] points or more, and that ended in the range. [Ratio.won]
     * is the games of these that the player won.
     */
    val gamesWonFromBehind: PerPlayer<Ratio>,
    /**
     * The deciding game (the last possible game of the match: game 3, 5, or 7) when it ended in the range. Both players
     * have the same total: 0 or 1. A match without an end has no deciding game.
     */
    val decidingGameWon: PerPlayer<Ratio>,
    /**
     * The points that started at 10–10 or at a later equal score (20–20 in a game to 21), and the player won.
     * Both players have the same total.
     */
    val pointsFromDeuceWon: PerPlayer<Ratio>,
    /**
     * The complete serve turns of the player (for example 2 serves in a row in a game to 11), and the turns where
     * the player won all points. The turns from 10–10 have one serve, so they do not count. Null without a server mark.
     */
    val serveTurnsWonAll: PerPlayer<Ratio>?,
    /** The serves in one turn: [MatchRulesV1.serveTurnPoints]. */
    val serveTurnPoints: Int,
    /** The points that win a game: [MatchRulesV1.tiebreakPoints], 11 or 21. */
    val gamePoints: Int,
) {
    companion object {
        /** A player who trailed by this number of points or more in a game played from behind. */
        const val FROM_BEHIND_LEAD = 3
    }
}

/** The duration of a point that has a winner. [winner] is 1 or 2. */
data class ScoredDuration(val durationMs: Long, val winner: Int)

/**
 * Match statistics for a range of points: the full match or one set.
 *
 * Only the points that have a winner count.
 */
data class MatchStats(
    /** The points in the range. */
    val points: Int,
    /** The points in the range that have a winner. */
    val scoredPoints: Int,
    val pointsWon: PerPlayer<Int>,
    /**
     * The games that the player won in the range. They come from the score, not from the points: the statistics are
     * for the match, so a game that the user sets with a score override counts, also when no marked point wins it.
     */
    val gamesWon: PerPlayer<Int>,
    /**
     * The sets that the player won in the range. They come from the score, as [gamesWon]. In a
     * [MatchStructure.RALLY_GAMES] match, these are the table tennis games, and [gamesWon] has the same values.
     */
    val setsWon: PerPlayer<Int>,
    /** Null when the user did not mark a server. */
    val serve: ServeStats?,
    /** The points that win a set (match points too) that the player won, of the set points that the player had. */
    val setPointsWon: PerPlayer<Ratio>,
    /** The match points that the player won, of the match points that the player had. */
    val matchPointsWon: PerPlayer<Ratio>,
    /**
     * The games that reached deuce (40–40) and that the player won, of the deuce games that ended in the range. Both
     * players have the same total. Tiebreaks and manual scoring have no deuce games.
     */
    val deuceGamesWon: PerPlayer<Ratio>,
    /**
     * The deciding points (golden points or star points, see [ScoringEngine.isDecidingPoint]) that the player won,
     * of the deciding points in the range. Both players have the same total.
     */
    val decidingPointsWon: PerPlayer<Ratio> = PerPlayer(Ratio(0, 0), Ratio(0, 0)),
    /**
     * The tiebreaks that the player won, of the tiebreaks that ended in the range (B-76): the set tiebreaks, the match
     * tiebreaks, and the single tiebreak of a tiebreak match. Both players have the same total. They come from the
     * points, so a tiebreak that the user sets with a score override does not count. Manual scoring has no tiebreaks.
     */
    val tiebreaksWon: PerPlayer<Ratio> = PerPlayer(Ratio(0, 0), Ratio(0, 0)),
    val time: TimeStats,
    /** The statistics from the point details, or null for a project in basic mode (B-68). */
    val details: DetailStats? = null,
    /** The most points in a row that the player won in the range. Points without a winner do not stop a run. */
    val longestRun: PerPlayer<Int> = PerPlayer(0, 0),
    /** The table tennis statistics, or null when the match structure is not [MatchStructure.RALLY_GAMES]. */
    val rally: RallyStats? = null,
) {
    /**
     * The set points (in table tennis, the game points) of the opponent that the player saved: the player won the
     * point. Match points count too.
     */
    val setPointsSaved: PerPlayer<Ratio>
        get() = PerPlayer(
            Ratio(setPointsWon.p2.total - setPointsWon.p2.won, setPointsWon.p2.total),
            Ratio(setPointsWon.p1.total - setPointsWon.p1.won, setPointsWon.p1.total),
        )

    companion object {
        /**
         * Calculates the statistics for the points in [range].
         * [timeline] must come from [ScoringEngine.timeline] with the same [points] and [outcomes].
         *
         * [details] are the point details of the project (B-68). The time statistics use them in all modes to find the
         * fault clips and the let clips. [advanced] is true for a project in advanced mode: only then the result has
         * [MatchStats.details].
         */
        fun compute(
            points: List<PointV1>,
            outcomes: Map<String, Outcome>,
            timeline: ScoringEngine.Timeline,
            rules: MatchRulesV1,
            range: IntRange = points.indices,
            details: Map<String, PointDetailV1> = emptyMap(),
            advanced: Boolean = false,
        ): MatchStats {
            val indices = range.filter { it in points.indices }
            val winners = points.map { winner(outcomes[it.id]) }
            val scored = indices.filter { winners[it] != null }
            val packs = ServePacks.of(points, outcomes, details)
            val kinds = points.map { packs.of(it.id)?.kind }
            val rally = rules.isRallyGames
            val setsWon = scoreChange(indices, timeline) { state, _ -> PerPlayer(state.setsP1, state.setsP2) }

            return MatchStats(
                points = indices.size,
                scoredPoints = scored.size,
                pointsWon = count(scored) { winners[it] },
                // A table tennis game is an engine set. Its SetScore has the points of the game, not games.
                gamesWon = if (rally) setsWon else scoreChange(indices, timeline, ::gamesInScore),
                setsWon = setsWon,
                serve = serveStats(indices, scored, winners, timeline, hasServiceGames = !rally),
                setPointsWon = chances(scored, winners, timeline, Stake.SET),
                matchPointsWon = chances(scored, winners, timeline, Stake.MATCH),
                deuceGamesWon = deuceGames(indices, timeline, rules),
                decidingPointsWon = scored.filter { ScoringEngine.isDecidingPoint(timeline.stateBefore(it), rules) }
                    .let { deciding ->
                        fun wonBy(player: Int) = Ratio(deciding.count { winners[it] == player }, deciding.size)
                        PerPlayer(wonBy(1), wonBy(2))
                    },
                // Each table tennis game uses the tiebreak counter of the engine, but it is not a tiebreak.
                tiebreaksWon = if (rally) PerPlayer(Ratio(0, 0), Ratio(0, 0)) else tiebreaks(indices, timeline),
                time = timeStats(indices.map { points[it] }, indices.map { winners[it] }, indices.map { kinds[it] }),
                details = if (advanced) detailStats(points, outcomes, details, packs, indices, timeline) else null,
                longestRun = longestRun(scored, winners),
                rally = if (rally) rallyStats(indices, scored, winners, timeline, rules.normalized()) else null,
            )
        }

        /**
         * The index of the point that wins the match, or null when nobody has won the match yet.
         * The engine ignores the points after this point. Formats without an end and manual scoring return null.
         */
        fun matchEndIndex(timeline: ScoringEngine.Timeline, rules: MatchRulesV1): Int? {
            if (rules.manualScoring) return null
            val normalized = rules.normalized()
            val setsToWin = when (rules.structure) {
                MatchStructure.SETS, MatchStructure.RALLY_GAMES -> normalized.setsToWin()
                MatchStructure.SINGLE_TIEBREAK -> 1
                MatchStructure.TOTAL_POINTS -> return timeline.statesAfterPoint
                    .indexOfFirst { it.p1Pts + it.p2Pts >= normalized.totalPoints }
                    .takeIf { it >= 0 }
                MatchStructure.GAMES_ONLY, MatchStructure.PLAIN_POINTS -> return null
            }
            return timeline.statesAfterPoint.indexOfFirst { maxOf(it.setsP1, it.setsP2) >= setsToWin }.takeIf { it >= 0 }
        }

        /**
         * The point ranges of the sets in [points]. A set ends at the point that wins it.
         * The points after the last completed set make one more range. Without completed sets, all points are one range.
         */
        fun setRanges(
            timeline: ScoringEngine.Timeline,
            points: IntRange = timeline.statesAfterPoint.indices,
        ): List<IntRange> {
            val ranges = mutableListOf<IntRange>()
            var start = points.first
            for (index in points) {
                if (timeline.statesAfterPoint[index].lastSetWonBy != null) {
                    ranges += start..index
                    start = index + 1
                }
            }
            if (start <= points.last) ranges += start..points.last
            return ranges
        }

        private fun winner(outcome: Outcome?): Int? = when (outcome) {
            Outcome.P1 -> 1
            Outcome.P2 -> 2
            Outcome.NONE, null -> null
        }

        /**
         * The games of each player in the score: the games of the completed sets and of the current set.
         * A match tiebreak (a 1–0 tiebreak set) is not a game.
         */
        private fun gamesInScore(state: ScoringEngine.MatchState, sets: List<ScoringEngine.SetScore>): PerPlayer<Int> {
            val gameSets = sets.filterNot { it.tiebreak && it.p1 + it.p2 == 1 }
            return PerPlayer(gameSets.sumOf { it.p1 } + state.gamesP1, gameSets.sumOf { it.p2 } + state.gamesP2)
        }

        private fun setsBefore(timeline: ScoringEngine.Timeline, index: Int): List<ScoringEngine.SetScore> =
            if (index == 0) emptyList() else timeline.setsAfterPoint[index - 1]

        /**
         * How much [value] grows from the score before the first point of [indices] to the score after the last point.
         * The score includes the score overrides, so a game that the user sets in the score counts,
         * also when no marked point wins it.
         */
        private fun scoreChange(
            indices: List<Int>,
            timeline: ScoringEngine.Timeline,
            value: (ScoringEngine.MatchState, List<ScoringEngine.SetScore>) -> PerPlayer<Int>,
        ): PerPlayer<Int> {
            if (indices.isEmpty()) return PerPlayer(0, 0)
            val before = value(timeline.stateBefore(indices.first()), setsBefore(timeline, indices.first()))
            val after = value(timeline.statesAfterPoint[indices.last()], timeline.setsAfterPoint[indices.last()])
            return PerPlayer((after.p1 - before.p1).coerceAtLeast(0), (after.p2 - before.p2).coerceAtLeast(0))
        }

        private fun count(indices: List<Int>, playerOf: (Int) -> Int?): PerPlayer<Int> {
            val players = indices.mapNotNull(playerOf)
            return PerPlayer(players.count { it == 1 }, players.count { it == 2 })
        }

        private fun serveStats(
            indices: List<Int>,
            scored: List<Int>,
            winners: List<Int?>,
            timeline: ScoringEngine.Timeline,
            hasServiceGames: Boolean,
        ): ServeStats? {
            if (indices.none { timeline.serverOfPoint[it] != null }) return null
            val served = IntArray(3)
            val servedWon = IntArray(3)
            val breakChances = IntArray(3)
            val breaksWon = IntArray(3)
            for (i in scored) {
                val server = timeline.serverOfPoint[i] ?: continue
                val receiver = 3 - server
                val winner = winners[i]!!
                served[server]++
                if (winner == server) servedWon[server]++
                // A table tennis game has no service games, thus no break points.
                val isBreakPoint = hasServiceGames && !timeline.stateBefore(i).isTiebreak && timeline.stakesOfPoint[i].of(receiver) >= Stake.GAME
                if (isBreakPoint) {
                    breakChances[receiver]++
                    if (winner == receiver) breaksWon[receiver]++
                }
            }
            val serviceGames = IntArray(3)
            val holds = IntArray(3)
            for (i in indices) {
                if (!hasServiceGames) break
                val gameWinner = timeline.statesAfterPoint[i].lastGameWonBy ?: continue
                val server = timeline.serverOfPoint[i] ?: continue
                if (timeline.stateBefore(i).isTiebreak) continue
                serviceGames[server]++
                if (gameWinner == server) holds[server]++
            }
            return ServeStats(
                servicePointsWon = PerPlayer(Ratio(servedWon[1], served[1]), Ratio(servedWon[2], served[2])),
                returnPointsWon = PerPlayer(
                    Ratio(served[2] - servedWon[2], served[2]),
                    Ratio(served[1] - servedWon[1], served[1]),
                ),
                serviceGamesWon = PerPlayer(Ratio(holds[1], serviceGames[1]), Ratio(holds[2], serviceGames[2])),
                breakPointsWon = PerPlayer(Ratio(breaksWon[1], breakChances[1]), Ratio(breaksWon[2], breakChances[2])),
            )
        }

        /** The points where a player could win at least [stake], and how many of them the player won. */
        private fun chances(
            scored: List<Int>,
            winners: List<Int?>,
            timeline: ScoringEngine.Timeline,
            stake: Stake,
        ): PerPlayer<Ratio> {
            fun forPlayer(player: Int): Ratio {
                val chances = scored.filter { timeline.stakesOfPoint[it].of(player) >= stake }
                return Ratio(chances.count { winners[it] == player }, chances.size)
            }
            return PerPlayer(forPlayer(1), forPlayer(2))
        }

        /** The tiebreaks that ended in [indices], and the winner of each. See [MatchStats.tiebreaksWon]. */
        private fun tiebreaks(indices: List<Int>, timeline: ScoringEngine.Timeline): PerPlayer<Ratio> {
            val won = IntArray(3)
            var total = 0
            for (i in indices) {
                if (!timeline.stateBefore(i).isTiebreak) continue
                val after = timeline.statesAfterPoint[i]
                val winner = after.lastSetWonBy ?: after.lastGameWonBy ?: continue
                total++
                won[winner]++
            }
            return PerPlayer(Ratio(won[1], total), Ratio(won[2], total))
        }

        /**
         * True when the point starts at deuce: 40–40 or a later equal score in a tennis game. In a table tennis game,
         * 10–10 or a later equal score (20–20 in a game to 21).
         */
        private fun isDeucePoint(before: ScoringEngine.MatchState, rules: MatchRulesV1): Boolean {
            if (rules.manualScoring || before.p1Pts != before.p2Pts) return false
            if (rules.isRallyGames) return before.isTiebreak && before.p1Pts >= rules.normalized().tiebreakPoints - 1
            return !before.isTiebreak && before.p1Pts >= 3
        }

        /** The player who won a game with the point at [index], or null. A table tennis game is an engine set. */
        private fun gameWinner(timeline: ScoringEngine.Timeline, index: Int, rules: MatchRulesV1): Int? {
            val after = timeline.statesAfterPoint[index]
            return if (rules.isRallyGames) after.lastSetWonBy else after.lastGameWonBy
        }

        /**
         * The games that reached deuce and ended in [indices], and the winner of each. A game reaches deuce when a point
         * starts at 40–40 or at a later equal score. A table tennis game reaches deuce at 10–10.
         */
        private fun deuceGames(indices: List<Int>, timeline: ScoringEngine.Timeline, rules: MatchRulesV1): PerPlayer<Ratio> {
            val won = IntArray(3)
            var total = 0
            var reachedDeuce = false
            for (i in indices) {
                if (isDeucePoint(timeline.stateBefore(i), rules)) reachedDeuce = true
                val gameWinner = gameWinner(timeline, i, rules) ?: continue
                if (reachedDeuce) {
                    total++
                    won[gameWinner]++
                }
                reachedDeuce = false
            }
            return PerPlayer(Ratio(won[1], total), Ratio(won[2], total))
        }

        /** The most points in a row that each player won. [scored] has only points with a winner. */
        private fun longestRun(scored: List<Int>, winners: List<Int?>): PerPlayer<Int> {
            val longest = IntArray(3)
            var player = 0
            var run = 0
            for (i in scored) {
                val winner = winners[i]!!
                run = if (winner == player) run + 1 else 1
                player = winner
                if (run > longest[player]) longest[player] = run
            }
            return PerPlayer(longest[1], longest[2])
        }

        /** The statistics of a table tennis match in [indices]. See [RallyStats]. [rules] are normalized. */
        private fun rallyStats(
            indices: List<Int>,
            scored: List<Int>,
            winners: List<Int?>,
            timeline: ScoringEngine.Timeline,
            rules: MatchRulesV1,
        ): RallyStats {
            val deuce = rules.tiebreakPoints - 1
            val fromBehind = IntArray(3)
            val fromBehindWon = IntArray(3)
            val deciding = IntArray(3)
            var decidingTotal = 0
            // The largest deficit of each player in the current game.
            val deficit = IntArray(3)
            for (i in indices) {
                val before = timeline.stateBefore(i)
                if (before.isTiebreak) {
                    deficit[1] = maxOf(deficit[1], before.p2Pts - before.p1Pts)
                    deficit[2] = maxOf(deficit[2], before.p1Pts - before.p2Pts)
                }
                val winner = timeline.statesAfterPoint[i].lastSetWonBy ?: continue
                for (player in 1..2) {
                    if (deficit[player] >= RallyStats.FROM_BEHIND_LEAD) {
                        fromBehind[player]++
                        if (winner == player) fromBehindWon[player]++
                    }
                }
                deficit.fill(0)
                if (rules.hasMatchEnd() && before.setsP1 + before.setsP2 == rules.bestOfSets - 1) {
                    decidingTotal++
                    deciding[winner]++
                }
            }
            val fromDeuce = scored.filter { i ->
                val before = timeline.stateBefore(i)
                before.isTiebreak && minOf(before.p1Pts, before.p2Pts) >= deuce
            }
            fun ratios(won: IntArray, total: IntArray) = PerPlayer(Ratio(won[1], total[1]), Ratio(won[2], total[2]))
            fun shared(won: IntArray, total: Int) = PerPlayer(Ratio(won[1], total), Ratio(won[2], total))
            return RallyStats(
                gamesWonFromBehind = ratios(fromBehindWon, fromBehind),
                decidingGameWon = shared(deciding, decidingTotal),
                pointsFromDeuceWon = PerPlayer(
                    Ratio(fromDeuce.count { winners[it] == 1 }, fromDeuce.size),
                    Ratio(fromDeuce.count { winners[it] == 2 }, fromDeuce.size),
                ),
                serveTurnsWonAll = serveTurns(scored, winners, timeline, rules),
                serveTurnPoints = rules.serveTurnPoints,
                gamePoints = rules.tiebreakPoints,
            )
        }

        /**
         * The complete serve turns of each player in [scored], and the turns where the server won all points. A turn is
         * a sequence of points in one game with the same server, before 10–10. A turn that the end of the game or of the
         * range cuts is not complete. Returns null without a server mark.
         */
        private fun serveTurns(
            scored: List<Int>,
            winners: List<Int?>,
            timeline: ScoringEngine.Timeline,
            rules: MatchRulesV1,
        ): PerPlayer<Ratio>? {
            if (scored.none { timeline.serverOfPoint[it] != null }) return null
            val deuce = rules.tiebreakPoints - 1
            val turns = IntArray(3)
            val wonAll = IntArray(3)
            // The game, the server, the points, and the points that the server won of the current turn.
            var game = -1
            var server = 0
            var played = 0
            var won = 0
            fun close() {
                if (played == rules.serveTurnPoints) {
                    turns[server]++
                    if (won == played) wonAll[server]++
                }
                server = 0
                played = 0
                won = 0
            }
            for (i in scored) {
                val before = timeline.stateBefore(i)
                val pointServer = timeline.serverOfPoint[i]
                val pointGame = before.setsP1 + before.setsP2
                if (pointServer == null || !before.isTiebreak || minOf(before.p1Pts, before.p2Pts) >= deuce) {
                    close()
                    continue
                }
                if (pointGame != game || pointServer != server) {
                    close()
                    game = pointGame
                    server = pointServer
                }
                played++
                if (winners[i] == pointServer) won++
                // A turn ends after its serves, also when the next turn has the same server (after a server mark).
                if (played == rules.serveTurnPoints) close()
            }
            // A turn that is not complete at the end of the range does not count.
            return PerPlayer(Ratio(wonAll[1], turns[1]), Ratio(wonAll[2], turns[2]))
        }

        /**
         * The time statistics of [points]. [kinds] gives the kind of each clip in the packs. A fault clip, a double
         * fault, or a let clip is not a point for the point lengths, but it is playing time. Without details, all clips
         * are point clips or W clips, as before B-68.
         */
        private fun timeStats(points: List<PointV1>, winners: List<Int?>, kinds: List<ClipKind?>): TimeStats {
            val durations = points.map { (it.endMs - it.startMs).coerceAtLeast(0).toLong() }
            val isPoint = kinds.map { it != ClipKind.FAULT && it != ClipKind.DOUBLE_FAULT && it != ClipKind.LET }
            val pointIndices = points.indices.filter { isPoint[it] }
            // The match starts with the first clip of the first pack, also when it is a fault clip.
            val inPack = points.indices.filter { winners[it] != null || !isPoint[it] }
            val first = inPack.firstOrNull()?.let(points::get)
            val last = inPack.lastOrNull()?.let(points::get)
            fun averageWonBy(player: Int): Long? = pointIndices.filter { winners[it] == player }.map { durations[it] }.averageOrNull()
            return TimeStats(
                durationMs = if (first == null || last == null) 0 else (last.endMs - first.startMs).coerceAtLeast(0).toLong(),
                playingMs = durations.sum(),
                averagePointMs = pointIndices.map { durations[it] }.averageOrNull(),
                longestPoint = pointIndices.maxByOrNull { durations[it] }?.let(points::get),
                averagePointMsWon = PerPlayer(averageWonBy(1), averageWonBy(2)),
                scoredDurations = pointIndices.mapNotNull { index ->
                    winners[index]?.let { ScoredDuration(durations[index], it) }
                },
            )
        }

        /** The statistics from the point details of the packs that end in [indices]. See [DetailStats]. */
        private fun detailStats(
            points: List<PointV1>,
            outcomes: Map<String, Outcome>,
            details: Map<String, PointDetailV1>,
            packs: ServePacks,
            indices: List<Int>,
            timeline: ScoringEngine.Timeline,
        ): DetailStats {
            val indexOf = points.withIndex().associate { (index, point) -> point.id to index }
            val inRange = indices.toSet()
            var detailed = 0
            var endings = 0
            var faultPoints = 0
            var errors = 0
            val aces = IntArray(3)
            val unreturned = IntArray(3)
            val doubleFaults = IntArray(3)
            val winners = IntArray(3)
            val forced = IntArray(3)
            val unforced = IntArray(3)
            val kinds = ErrorKind.entries.associateWith { IntArray(3) }
            val served = IntArray(3)
            val firstIn = IntArray(3)
            val firstPlayed = IntArray(3)
            val firstWon = IntArray(3)
            val secondPlayed = IntArray(3)
            val secondWon = IntArray(3)
            for (pack in packs.packs) {
                if (!pack.complete) continue
                val id = pack.clipIds.last()
                val index = indexOf[id]?.takeIf { it in inRange } ?: continue
                val clip = packs.of(id) ?: continue
                val outcome = outcomes[id] ?: Outcome.NONE
                val winner = winner(outcome)
                val server = timeline.serverOfPoint.getOrNull(index)
                val detail = details[id]
                if (clip.kind == ClipKind.DOUBLE_FAULT) {
                    detailed++
                    (server ?: winner?.let { 3 - it })?.let { doubleFaults[it]++ }
                } else if (detail?.ending?.endsRally == true) {
                    detailed++
                    endings++
                    val player = PointDetails.playerOfEnding(detail.ending, outcome)
                    if (player != null) {
                        when (detail.ending) {
                            Ending.ACE -> aces[player]++
                            Ending.UNRETURNED_SERVE -> unreturned[player]++
                            Ending.WINNER -> winners[player]++
                            Ending.FORCED_ERROR -> forced[player]++
                            Ending.UNFORCED_ERROR -> unforced[player]++
                            else -> Unit
                        }
                        if (detail.ending.isError) {
                            errors++
                            detail.errorKind?.let { kinds.getValue(it)[player]++ }
                        }
                    }
                }
                if (clip.serve == 2) faultPoints++
                if (server == null || winner == null) continue
                served[server]++
                if (clip.serve == 1) {
                    firstIn[server]++
                    firstPlayed[server]++
                    if (winner == server) firstWon[server]++
                } else {
                    secondPlayed[server]++
                    if (winner == server) secondWon[server]++
                }
            }
            fun perPlayer(values: IntArray) = PerPlayer(values[1], values[2])
            fun ratios(won: IntArray, total: IntArray) = PerPlayer(Ratio(won[1], total[1]), Ratio(won[2], total[2]))
            /** The points that each player won on the serves of the opponent: the points that the opponent lost. */
            fun returnRatios(serverWon: IntArray, played: IntArray) = PerPlayer(
                Ratio(played[2] - serverWon[2], played[2]),
                Ratio(played[1] - serverWon[1], played[1]),
            )
            return DetailStats(
                detailedPoints = detailed,
                aces = perPlayer(aces),
                unreturnedServes = PerPlayer(aces[1] + unreturned[1], aces[2] + unreturned[2]),
                doubleFaults = perPlayer(doubleFaults),
                firstServeIn = ratios(firstIn, served),
                firstServePointsWon = ratios(firstWon, firstPlayed),
                secondServePointsWon = ratios(secondWon, secondPlayed),
                firstServeReturnPointsWon = returnRatios(firstWon, firstPlayed),
                secondServeReturnPointsWon = returnRatios(secondWon, secondPlayed),
                winners = perPlayer(winners),
                forcedErrors = perPlayer(forced),
                unforcedErrors = perPlayer(unforced),
                errors = errors,
                errorKinds = kinds.mapValues { perPlayer(it.value) },
                endingPoints = endings,
                faultPoints = faultPoints,
            )
        }

        private fun List<Long>.averageOrNull(): Long? = if (isEmpty()) null else average().roundToLong()
    }
}
