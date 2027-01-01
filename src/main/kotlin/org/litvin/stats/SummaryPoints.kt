package org.litvin.stats

import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.ErrorKind
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.PointDetails
import org.litvin.scoring.ScoringEngine

/**
 * The points behind each sentence of the match summary (B-74, part 2): a click on a sentence opens them. The points are
 * indexes of [points] in [range], in time order, and only points with a winner. They use the same rules as the numbers of
 * the tab, so that a sentence "won 4 of 9 break points" opens the 4 break points that the player won.
 *
 * A strong side opens the points that the player did well: won, or a free point from the other player. A weak side
 * opens the points that went wrong for the player: lost, or an error of the player. A game opens its last point.
 */
class SummaryPoints(
    private val points: List<PointV1>,
    private val outcomes: Map<String, Outcome>,
    private val details: Map<String, PointDetailV1>,
    private val timeline: ScoringEngine.Timeline,
    private val rules: MatchRulesV1,
    private val range: IntRange,
    private val settings: StatsSettingsV1,
    private val detected: DetectedStats?,
) {
    private val indexOf = points.withIndex().associate { (index, point) -> point.id to index }

    private val scored: List<Int> = range.filter { it in points.indices && winner(it) != null }

    private fun winner(index: Int): Int? = when (outcomes[points[index].id]) {
        Outcome.P1 -> 1
        Outcome.P2 -> 2
        else -> null
    }

    /** The points of [topic] for [player]: with [weak] the points that went wrong for the player. */
    fun of(topic: SummaryTopic, player: Int, weak: Boolean): List<Int> {
        val other = 3 - player
        // The points that the player won for a strong side, and lost for a weak side
        fun wonOrLost(filter: (Int) -> Boolean) = scored.filter { filter(it) && (winner(it) == player) != weak }
        return when (topic) {
            SummaryTopic.BREAK_POINTS -> wonOrLost { isBreakPointOf(it, player) }
            SummaryTopic.SERVICE_POINTS -> wonOrLost { timeline.serverOfPoint.getOrNull(it) == player }
            SummaryTopic.RETURN_GAMES -> gameEnds(weak, player) { it.server == other }
            SummaryTopic.DEUCE_GAMES -> gameEnds(weak, player) { it.deuce }
            SummaryTopic.SHORT_POINTS -> {
                val limit = settings.normalized().shortPointMaxSeconds * 1000L
                wonOrLost { duration(it) <= limit }
            }
            SummaryTopic.LONG_POINTS -> {
                val limit = settings.normalized().longPointMinSeconds * 1000L
                wonOrLost { duration(it) >= limit }
            }
            SummaryTopic.SHORT_RALLIES -> wonOrLost { length(it) in DetectedStats.LENGTH_GROUPS[0] }
            SummaryTopic.LONG_RALLIES -> wonOrLost { length(it) in DetectedStats.LENGTH_GROUPS[2] }
            // Fewer winners: the winners of the other player
            SummaryTopic.WINNERS -> endings(Ending.WINNER, if (weak) other else player)
            // Fewer errors: the free points from the other player; more errors: the errors of the player
            SummaryTopic.UNFORCED_ERRORS -> endings(Ending.UNFORCED_ERROR, if (weak) player else other)
            SummaryTopic.NET_ERRORS -> errors(ErrorKind.NET, if (weak) player else other)
            SummaryTopic.LONG_ERRORS -> errors(ErrorKind.LONG, if (weak) player else other)
            SummaryTopic.WIDE_ERRORS -> errors(ErrorKind.WIDE, if (weak) player else other)
            SummaryTopic.SERVE_SPEED -> emptyList()
        }
    }

    private fun isBreakPointOf(index: Int, receiver: Int): Boolean {
        if (rules.isRallyGames || timeline.stateBefore(index).isTiebreak) return false
        val server = timeline.serverOfPoint.getOrNull(index) ?: return false
        return server == 3 - receiver && timeline.stakesOfPoint[index].of(receiver) >= ScoringEngine.Stake.GAME
    }

    private fun duration(index: Int): Long = (points[index].endMs - points[index].startMs).coerceAtLeast(0).toLong()

    private fun length(index: Int): Int = detected?.pointLengths?.get(points[index].id) ?: -1

    private fun endings(ending: Ending, player: Int): List<Int> = scored.filter { index ->
        val id = points[index].id
        val detail = details[id]
        detail?.ending == ending && PointDetails.playerOfEnding(ending, outcomes[id] ?: Outcome.NONE) == player
    }

    private fun errors(kind: ErrorKind, player: Int): List<Int> {
        val inScope = scored.toSet()
        return detected?.errorPoints?.get(kind).orEmpty()
            .filter { it.second == player }
            .mapNotNull { indexOf[it.first] }
            .filter { it in inScope }
            .sorted()
    }

    /** A game of the scope: its last point, its server, its winner, and true when it reached deuce. */
    private data class Game(val last: Int, val server: Int?, val winner: Int, val deuce: Boolean)

    private val games: List<Game> by lazy {
        val list = mutableListOf<Game>()
        var deuce = false
        for (i in range) {
            if (i !in points.indices) continue
            val before = timeline.stateBefore(i)
            if (!rules.isRallyGames && !rules.manualScoring && !before.isTiebreak && before.p1Pts == before.p2Pts && before.p1Pts >= 3) {
                deuce = true
            }
            val gameWinner = timeline.statesAfterPoint[i].lastGameWonBy ?: continue
            if (!before.isTiebreak) list += Game(i, timeline.serverOfPoint.getOrNull(i), gameWinner, deuce)
            deuce = false
        }
        list
    }

    /** The last points of the games with [filter] that the player won, or with [weak] lost. */
    private fun gameEnds(weak: Boolean, player: Int, filter: (Game) -> Boolean): List<Int> =
        if (rules.isRallyGames) emptyList() else games.filter { filter(it) && (it.winner == player) != weak }.map { it.last }
}
