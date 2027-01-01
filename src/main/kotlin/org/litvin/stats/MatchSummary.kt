package org.litvin.stats

import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.scoring.ErrorKind
import org.litvin.scoring.MatchStats
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.Ratio
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A topic of the match summary (B-74). Each topic compares the two players in one row of the Stats tab, with the same
 * numbers as that row. A fact needs [minStrength]: about one standard deviation of chance. A topic that [decides] the
 * score can be the first fact: what decided the match. A topic with [strong] can be a strong side of the better
 * player, and a topic with [weak] a weak side of the other player. There is no topic for the double faults and for the causes of
 * the points that the user did not mark: the detection does not know them well.
 */
enum class SummaryTopic(
    val stat: MatchStat,
    val decides: Boolean = false,
    val minStrength: Double = 1.0,
    val strong: Boolean = true,
    val weak: Boolean = true,
    /** True when the values depend on the server of each point in the score. */
    val server: Boolean = false,
) {
    /** The break points decide the games, so they are the first topic for what decided the match, also with fewer cases. */
    BREAK_POINTS(MatchStat.BREAK_POINTS_WON, decides = true, minStrength = 0.75, server = true),
    SERVICE_POINTS(MatchStat.SERVICE_POINTS_WON, decides = true, server = true),
    DEUCE_GAMES(MatchStat.DEUCE_GAMES_WON, decides = true),
    RETURN_GAMES(MatchStat.RETURN_GAMES_WON, server = true),
    SHORT_POINTS(MatchStat.SHORT_POINTS_WON),
    LONG_POINTS(MatchStat.LONG_POINTS_WON),
    SHORT_RALLIES(MatchStat.POINTS_WON_1_4_SHOTS),
    LONG_RALLIES(MatchStat.POINTS_WON_9_SHOTS),
    WINNERS(MatchStat.WINNERS),
    UNFORCED_ERRORS(MatchStat.UNFORCED_ERRORS),
    /** The balls into the net, long and wide, from the rows of the tab: fewer errors is not a strong side to tell. */
    NET_ERRORS(MatchStat.ERRORS_NET, strong = false),
    LONG_ERRORS(MatchStat.ERRORS_LONG, strong = false),
    WIDE_ERRORS(MatchStat.ERRORS_WIDE, strong = false),
    /**
     * A faster serve is a strong side, but it does not decide a match, and a slower serve is not a weak side. The hitter
     * of a serve comes from the detection, not from the server of the score.
     */
    SERVE_SPEED(MatchStat.AVERAGE_SERVE_SPEED, weak = false),
}

/**
 * One fact of the summary: in [topic], the [leader] has the better value. [leaderValue] and [otherValue] are the values
 * of the two players: a ratio, a count (in [Ratio.won]) or a rounded speed (in [Ratio.won]). [strength] is the size of
 * the difference in relation to the number of cases; the strongest facts go into the summary.
 */
data class SummaryFact(
    val topic: SummaryTopic,
    val leader: Int,
    val leaderValue: Ratio,
    val otherValue: Ratio,
    val strength: Double,
    /** The limit in seconds of the short or the long points. */
    val seconds: Int = 0,
)

/**
 * The match summary in words (B-74): the result, what decided it, and a strong side and a weak side of each player.
 * Fixed rules select the facts: each topic has a minimum number of cases and a minimum difference, and the strongest
 * facts win. A topic is used only once. No AI service is used, and the data stays on the PC.
 */
data class MatchSummary(
    /** The player who won the scope, or who won more points; 0 for a draw. */
    val winner: Int,
    /** The set scores from the view of the winner, for example "6-4 7-5", or null when no set is complete. */
    val score: String?,
    val forSet: Boolean,
    val pointsWon: PerPlayer<Int>,
    /** The strongest fact of the winner: what decided the match. */
    val decided: SummaryFact?,
    /** The strong side of each player ([SummaryFact.leader]), first of the winner. */
    val strong: List<SummaryFact>,
    /** The weak side of each player: the player is not the [SummaryFact.leader]. First of the winner. */
    val weak: List<SummaryFact>,
    /**
     * The index of the first point from which the detection sees the other player serving ([DetectedServers.swapFrom]),
     * or null. Then the summary has no topic that depends on the server, and a last line asks for a check.
     */
    val serveCheckFrom: Int? = null,
    /**
     * "What to work on": at most [MAX_WORK] clear weak sides of each player ([SummaryFact.leader] is the other player),
     * first of the winner. Each one has a strength of at least [WORK_MIN_STRENGTH]: no line is better than a weak line.
     */
    val work: List<SummaryFact> = emptyList(),
) {
    val facts: List<SummaryFact> get() = listOfNotNull(decided) + strong + weak

    /**
     * One sentence of the summary, the player that it is about (0 for both), and true for a weak side. [points] are the
     * indexes of the points behind the sentence, in time order: a click on the line opens the first ([pointIndex]).
     */
    data class Line(
        val text: String,
        val player: Int,
        val weak: Boolean = false,
        val points: List<Int> = emptyList(),
        /** True for the title of a part, for example "What to work on". */
        val heading: Boolean = false,
    ) {
        val pointIndex: Int? get() = points.firstOrNull()
    }

    /**
     * The sentences in the app language, with the player [names]: the result, what decided it, then each player. With
     * [pointsOf], each sentence about a player gets its points ([SummaryPoints]). The result and a speed get no points.
     */
    fun lines(names: PerPlayer<String>, pointsOf: SummaryPoints? = null): List<Line> {
        fun pointsFor(fact: SummaryFact, player: Int, weak: Boolean) = pointsOf?.of(fact.topic, player, weak).orEmpty()
        val result = when {
            winner == 0 -> null
            score != null -> tr(if (forSet) "stats.summary.wonSet" else "stats.summary.wonMatch", "name" to names[winner], "score" to score)
            else -> tr(
                "stats.summary.morePoints",
                "name" to names[winner], "won" to pointsWon[winner], "total" to pointsWon.p1 + pointsWon.p2,
            )
        }
        val first = if (winner == 2) 2 else 1
        val players = listOf(first, 3 - first).flatMap { player ->
            strong.filter { it.leader == player }.map { Line(sentence(it, player, names), player, points = pointsFor(it, player, false)) } +
                weak.filter { it.leader != player }.map {
                    Line(sentence(it, player, names, weak = true), player, weak = true, points = pointsFor(it, player, true))
                }
        }
        return listOfNotNull(result?.let { Line(it, winner) }) +
            listOfNotNull(decided?.let {
                Line(tr("stats.summary.decided", "text" to sentence(it, it.leader, names)), it.leader, points = pointsFor(it, it.leader, false))
            }) +
            players +
            workLines(names, ::pointsFor) +
            listOfNotNull(serveCheckFrom?.let { Line(tr("stats.summary.serveCheck", "point" to it + 1), 0, points = listOf(it)) })
    }

    /** The title "What to work on" and one line for each fact of [work], with the points that went wrong. */
    private fun workLines(names: PerPlayer<String>, pointsFor: (SummaryFact, Int, Boolean) -> List<Int>): List<Line> {
        if (work.isEmpty()) return emptyList()
        return listOf(Line(tr("stats.summary.work.title"), 0, heading = true)) + work.map { fact ->
            val player = 3 - fact.leader
            Line(workSentence(fact, player, names), player, weak = true, points = pointsFor(fact, player, true))
        }
    }

    companion object {
        /** Fewer scored points give no summary. */
        const val MIN_POINTS = 20

        /** The most lines "What to work on" of each player. */
        const val MAX_WORK = 2

        /**
         * The strength of a weak side for a line "What to work on": about 1.5 standard deviations of chance, more than
         * for a sentence of the summary. A line that can be chance gives wrong work to the player.
         */
        const val WORK_MIN_STRENGTH = 1.5

        /**
         * The summary of [stats] (the shown scope), or null when there is too little data for a fact. [rows] are the
         * rows of the tab: a topic is only used when its row is shown with a value, so that the summary and the tab
         * never disagree. [setScores] are the scores of the sets of the scope. With [serveCheckFrom] (the detection sees
         * the other player serving), the topics that depend on the server are not used: their numbers can be wrong.
         */
        fun of(
            stats: MatchStats,
            rows: List<StatRow>,
            setScores: List<String>,
            forSet: Boolean,
            settings: StatsSettingsV1,
            detected: DetectedStats?,
            serveCheckFrom: Int? = null,
        ): MatchSummary? {
            if (stats.scoredPoints < MIN_POINTS) return null
            val shown = rows.filter { it.available }.map { it.stat }.toSet()
            val facts = facts(stats, settings, detected)
                .filter { it.topic.stat in shown && it.strength >= it.topic.minStrength && !(serveCheckFrom != null && it.topic.server) }
                .sortedByDescending { it.strength }
            if (facts.isEmpty()) return null
            val sets = stats.setsWon
            val byScore = when {
                sets.p1 > sets.p2 -> 1
                sets.p2 > sets.p1 -> 2
                else -> 0
            }
            val winner = byScore.takeIf { it != 0 } ?: when {
                stats.pointsWon.p1 > stats.pointsWon.p2 -> 1
                stats.pointsWon.p2 > stats.pointsWon.p1 -> 2
                else -> 0
            }
            val score = if (byScore == 0) null else setScores.joinToString(" ") { if (byScore == 1) it else flip(it) }
            // What decided it: a topic of the score in the order of the topics, else the strongest fact of the winner
            val decided = facts.filter { it.leader == winner && it.topic.decides }.minByOrNull { it.topic.ordinal }
                ?: facts.firstOrNull { it.leader == winner && it.topic.strong && it.topic != SummaryTopic.SERVE_SPEED }
            val used = listOfNotNull(decided?.topic).toMutableSet()
            fun take(pick: (SummaryFact) -> Boolean): SummaryFact? =
                facts.firstOrNull { it.topic !in used && pick(it) }?.also { used += it.topic }
            val first = if (winner == 2) 2 else 1
            val players = listOf(first, 3 - first)
            val strong = players.mapNotNull { player -> take { it.leader == player && it.topic.strong } }
            val weak = players.mapNotNull { player -> take { it.leader != player && it.topic.weak } }
            val work = players.flatMap { player ->
                facts.filter { it.leader != player && it.topic.weak && it.strength >= WORK_MIN_STRENGTH }.take(MAX_WORK)
            }
            return MatchSummary(winner, score, forSet, stats.pointsWon, decided, strong, weak, serveCheckFrom, work)
        }

        /** "4-6" from the view of player 2 is "6-4"; "[7-10]" is "[10-7]". */
        fun flip(score: String): String {
            val open = score.startsWith("[")
            val inner = score.removePrefix("[").removeSuffix("]")
            val parts = inner.split("-")
            if (parts.size != 2) return score
            val flipped = "${parts[1]}-${parts[0]}"
            return if (open) "[$flipped]" else flipped
        }

        /** All facts of [stats] with enough cases, in no order. */
        fun facts(stats: MatchStats, settings: StatsSettingsV1, detected: DetectedStats?): List<SummaryFact> {
            val normalized = settings.normalized()
            val facts = mutableListOf<SummaryFact?>()
            stats.serve?.let { serve ->
                facts += twoSample(SummaryTopic.BREAK_POINTS, serve.breakPointsWon, minEach = 2, minTotal = 6, minPercent = 15)
                facts += twoSample(SummaryTopic.SERVICE_POINTS, serve.servicePointsWon, minEach = 15, minTotal = 30, minPercent = 10)
                facts += twoSample(SummaryTopic.RETURN_GAMES, serve.returnGamesWon, minEach = 4, minTotal = 8, minPercent = 20)
            }
            // With no-ad scoring, the tab does not show the deuce games, so the fact is not used
            facts += shared(SummaryTopic.DEUCE_GAMES, stats.deuceGamesWon.p1.won, stats.deuceGamesWon.p2.won, minTotal = 4, minPercent = 65)
            val durations = stats.time.scoredDurations
            fun lengthFact(topic: SummaryTopic, seconds: Int, inGroup: (Long) -> Boolean): SummaryFact? {
                val group = durations.filter { inGroup(it.durationMs) }
                return shared(topic, group.count { it.winner == 1 }, group.count { it.winner == 2 }, minTotal = 8, minPercent = 60)
                    ?.copy(seconds = seconds)
            }
            facts += lengthFact(SummaryTopic.SHORT_POINTS, normalized.shortPointMaxSeconds) { it <= normalized.shortPointMaxSeconds * 1000L }
            facts += lengthFact(SummaryTopic.LONG_POINTS, normalized.longPointMinSeconds) { it >= normalized.longPointMinSeconds * 1000L }
            detected?.let { d ->
                val short = d.lengthGroups[0]
                facts += shared(SummaryTopic.SHORT_RALLIES, short.p1.won, short.p2.won, minTotal = DetectedRules.MIN_POINTS_FOR_WIN, minPercent = 60)
                val long = d.lengthGroups[2]
                facts += shared(SummaryTopic.LONG_RALLIES, long.p1.won, long.p2.won, minTotal = 8, minPercent = 60)
                facts += serveSpeed(d)
                // The error kinds of the user, else the end of the last shot from the detection, as in the rows
                facts += counts(SummaryTopic.NET_ERRORS, d.errorKinds.getValue(ErrorKind.NET), lowerIsBetter = true)
                facts += counts(SummaryTopic.LONG_ERRORS, d.errorKinds.getValue(ErrorKind.LONG), lowerIsBetter = true)
                facts += counts(SummaryTopic.WIDE_ERRORS, d.errorKinds.getValue(ErrorKind.WIDE), lowerIsBetter = true)
            }
            // The winners and the errors only when the user marked the ending of each point: no guess about the cause
            stats.details?.takeIf { it.detailedPoints >= stats.scoredPoints }?.let { details ->
                facts += counts(SummaryTopic.WINNERS, details.winners, lowerIsBetter = false)
                facts += counts(SummaryTopic.UNFORCED_ERRORS, details.unforcedErrors, lowerIsBetter = true)
            }
            return facts.filterNotNull()
        }

        /**
         * Two ratios with different cases, for example the break points of each player. The strength is the z value of
         * the difference of two proportions.
         */
        private fun twoSample(topic: SummaryTopic, values: PerPlayer<Ratio>, minEach: Int, minTotal: Int, minPercent: Int): SummaryFact? {
            val (a, b) = values.p1 to values.p2
            if (a.total < minEach || b.total < minEach || a.total + b.total < minTotal) return null
            val pa = a.won.toDouble() / a.total
            val pb = b.won.toDouble() / b.total
            if (abs(pa - pb) * 100 < minPercent) return null
            val pooled = (a.won + b.won).toDouble() / (a.total + b.total)
            val spread = sqrt(pooled * (1 - pooled) * (1.0 / a.total + 1.0 / b.total))
            val z = if (spread == 0.0) 0.0 else abs(pa - pb) / spread
            val leader = if (pa > pb) 1 else 2
            return SummaryFact(topic, leader, values[leader], values[3 - leader], z)
        }

        /**
         * The points of one kind that each player won, for example the long points: [won1] + [won2] is the total. The
         * strength is the z value of the difference from a half.
         */
        private fun shared(topic: SummaryTopic, won1: Int, won2: Int, minTotal: Int, minPercent: Int): SummaryFact? {
            val total = won1 + won2
            if (total < minTotal || won1 == won2) return null
            val leader = if (won1 > won2) 1 else 2
            val won = maxOf(won1, won2)
            if (won * 100 < minPercent * total) return null
            val z = (won - total / 2.0) / sqrt(total / 4.0)
            return SummaryFact(topic, leader, Ratio(won, total), Ratio(total - won, total), z)
        }

        /** A count of each player, for example the winners. The larger count leads, or the smaller with [lowerIsBetter]. */
        private fun counts(topic: SummaryTopic, values: PerPlayer<Int>, lowerIsBetter: Boolean): SummaryFact? {
            val total = values.p1 + values.p2
            if (total < 10 || abs(values.p1 - values.p2) < 4) return null
            val leader = if ((values.p1 > values.p2) != lowerIsBetter) 1 else 2
            val big = maxOf(values.p1, values.p2)
            if (big * 100 < 60 * total) return null
            val z = (big - total / 2.0) / sqrt(total / 4.0)
            return SummaryFact(topic, leader, Ratio(values[leader], total), Ratio(values[3 - leader], total), z)
        }

        /**
         * The average serve speed, rounded as in the tab, from [DetectedRules.MIN_VALUES] serves of each player and a
         * difference of 10 km/h. The strength is the difference in steps of 10 km/h.
         */
        private fun serveSpeed(detected: DetectedStats): SummaryFact? {
            val speeds = detected.serveSpeed
            if (speeds.p1.count < DetectedRules.MIN_VALUES || speeds.p2.count < DetectedRules.MIN_VALUES) return null
            val a = DetectedRules.roundSpeed(speeds.p1.mean ?: return null)
            val b = DetectedRules.roundSpeed(speeds.p2.mean ?: return null)
            if (abs(a - b) < 10) return null
            val leader = if (a > b) 1 else 2
            val values = PerPlayer(a, b)
            return SummaryFact(SummaryTopic.SERVE_SPEED, leader, Ratio(values[leader], 0), Ratio(values[3 - leader], 0), abs(a - b) / 10.0)
        }

        private fun percent(ratio: Ratio) = DisplayFormats.percent(ratio.percent ?: 0)

        private fun kmh(value: Int) = tr("detect.event.kmh", "n" to value)

        /**
         * The sentence of [fact] about [player]: a strong side ("stats.summary.<key>"), or with [weak] a weak side
         * ("stats.summary.weak.<key>") that also says what the number means. The sentences are short patterns with the
         * names first, so that each language can keep its order. Each pattern gets the values from the view of
         * [player]: "won" of "total" (and "lost"), "percent", "count", "speed", and the same of the other player.
         */
        fun sentence(fact: SummaryFact, player: Int, names: PerPlayer<String>, weak: Boolean = false): String {
            val mine = if (player == fact.leader) fact.leaderValue else fact.otherValue
            val theirs = if (player == fact.leader) fact.otherValue else fact.leaderValue
            val key = if (weak) weakKey(fact.topic) else strongKey(fact.topic)
            return tr(
                key,
                "name" to names[player], "other" to names[3 - player],
                "won" to mine.won, "total" to mine.total, "lost" to mine.total - mine.won,
                "otherWon" to theirs.won, "otherTotal" to theirs.total,
                "percent" to percent(mine), "otherPercent" to percent(theirs),
                "count" to mine.won, "otherCount" to theirs.won,
                "speed" to kmh(mine.won), "otherSpeed" to kmh(theirs.won),
                "seconds" to fact.seconds,
            )
        }

        /**
         * The line "What to work on" of [fact] for [player]: the area and its number, no advice about the technique. The
         * values are from the view of [player], as in [sentence].
         */
        fun workSentence(fact: SummaryFact, player: Int, names: PerPlayer<String>): String {
            val mine = if (player == fact.leader) fact.leaderValue else fact.otherValue
            val theirs = if (player == fact.leader) fact.otherValue else fact.leaderValue
            return tr(
                workKey(fact.topic),
                "name" to names[player], "other" to names[3 - player],
                "won" to mine.won, "total" to mine.total, "lost" to mine.total - mine.won,
                "otherWon" to theirs.won, "otherTotal" to theirs.total,
                "percent" to percent(mine), "otherPercent" to percent(theirs),
                "count" to mine.won, "otherCount" to theirs.won,
                "seconds" to fact.seconds,
            )
        }

        /** The catalog key of the line "What to work on" of [topic]. */
        private fun workKey(topic: SummaryTopic): String = when (topic) {
            SummaryTopic.BREAK_POINTS -> "stats.summary.work.breakPoints"
            SummaryTopic.SERVICE_POINTS -> "stats.summary.work.servicePoints"
            SummaryTopic.DEUCE_GAMES -> "stats.summary.work.deuceGames"
            SummaryTopic.RETURN_GAMES -> "stats.summary.work.returnGames"
            SummaryTopic.SHORT_POINTS -> "stats.summary.work.shortPoints"
            SummaryTopic.LONG_POINTS -> "stats.summary.work.longPoints"
            SummaryTopic.SHORT_RALLIES -> "stats.summary.work.shortRallies"
            SummaryTopic.LONG_RALLIES -> "stats.summary.work.longRallies"
            SummaryTopic.WINNERS -> "stats.summary.work.winners"
            SummaryTopic.UNFORCED_ERRORS -> "stats.summary.work.unforcedErrors"
            SummaryTopic.NET_ERRORS -> "stats.summary.work.netErrors"
            SummaryTopic.LONG_ERRORS -> "stats.summary.work.longErrors"
            SummaryTopic.WIDE_ERRORS -> "stats.summary.work.wideErrors"
            SummaryTopic.SERVE_SPEED -> error("No work line: $topic")
        }

        /** The catalog key of the strong side of [topic]. The keys are written in full, so that the key scan finds them. */
        private fun strongKey(topic: SummaryTopic): String = when (topic) {
            SummaryTopic.BREAK_POINTS -> "stats.summary.breakPoints"
            SummaryTopic.SERVICE_POINTS -> "stats.summary.servicePoints"
            SummaryTopic.DEUCE_GAMES -> "stats.summary.deuceGames"
            SummaryTopic.RETURN_GAMES -> "stats.summary.returnGames"
            SummaryTopic.SHORT_POINTS -> "stats.summary.shortPoints"
            SummaryTopic.LONG_POINTS -> "stats.summary.longPoints"
            SummaryTopic.SHORT_RALLIES -> "stats.summary.shortRallies"
            SummaryTopic.LONG_RALLIES -> "stats.summary.longRallies"
            SummaryTopic.WINNERS -> "stats.summary.winners"
            SummaryTopic.UNFORCED_ERRORS -> "stats.summary.unforcedErrors"
            SummaryTopic.SERVE_SPEED -> "stats.summary.serveSpeed"
            SummaryTopic.NET_ERRORS, SummaryTopic.LONG_ERRORS, SummaryTopic.WIDE_ERRORS -> error("Not a strong side: $topic")
        }

        /** The catalog key of the weak side of [topic]. */
        private fun weakKey(topic: SummaryTopic): String = when (topic) {
            SummaryTopic.BREAK_POINTS -> "stats.summary.weak.breakPoints"
            SummaryTopic.SERVICE_POINTS -> "stats.summary.weak.servicePoints"
            SummaryTopic.DEUCE_GAMES -> "stats.summary.weak.deuceGames"
            SummaryTopic.RETURN_GAMES -> "stats.summary.weak.returnGames"
            SummaryTopic.SHORT_POINTS -> "stats.summary.weak.shortPoints"
            SummaryTopic.LONG_POINTS -> "stats.summary.weak.longPoints"
            SummaryTopic.SHORT_RALLIES -> "stats.summary.weak.shortRallies"
            SummaryTopic.LONG_RALLIES -> "stats.summary.weak.longRallies"
            SummaryTopic.WINNERS -> "stats.summary.weak.winners"
            SummaryTopic.UNFORCED_ERRORS -> "stats.summary.weak.unforcedErrors"
            SummaryTopic.NET_ERRORS -> "stats.summary.weak.netErrors"
            SummaryTopic.LONG_ERRORS -> "stats.summary.weak.longErrors"
            SummaryTopic.WIDE_ERRORS -> "stats.summary.weak.wideErrors"
            SummaryTopic.SERVE_SPEED -> error("Not a weak side: $topic")
        }
    }
}
