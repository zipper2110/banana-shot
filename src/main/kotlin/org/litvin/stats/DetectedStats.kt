package org.litvin.stats

import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.ErrorKind
import org.litvin.scoring.Outcome
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.Ratio
import kotlin.math.roundToInt
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr

/** A sum of values and their count. [mean] is null without values. */
data class Average(val sum: Double = 0.0, val count: Int = 0) {
    val mean: Double? get() = if (count == 0) null else sum / count

    operator fun plus(value: Double) = Average(sum + value, count + 1)
}

/** The serves in of one direction, and the points that the server won after them. */
data class ZoneServes(val serves: Int = 0, val won: Int = 0)

/** The serves in of a player by the third of the service box ([FactShot.dir]). */
data class ServeDirections(val wide: ZoneServes = ZoneServes(), val body: ZoneServes = ZoneServes(), val t: ZoneServes = ZoneServes()) {
    val total: Int get() = wide.serves + body.serves + t.serves

    fun of(stat: MatchStat): ZoneServes = when (stat) {
        MatchStat.SERVES_WIDE -> wide
        MatchStat.SERVES_BODY -> body
        MatchStat.SERVES_T -> t
        else -> error("Not a serve direction row: $stat")
    }
}

/**
 * The numbers from the detection for the points of the user, for the match or for one set. The sums follow the review
 * of the user at once: only the shots inside the bounds of a clip of the user count, the hitter comes from the near
 * player of that clip, and the winner is the winner of the user. Deleted clips are not in the project, so they do not
 * count. A serve fault clip is not a point: its serves count for the serve speed, but not for the points won.
 */
data class DetectedStats(
    /** The good serve speeds (km/h) of the serves of each player, without the outliers ([DetectedRules.withoutOutliers]). */
    val serveSpeed: PerPlayer<Average> = PerPlayer(Average(), Average()),
    /** The good speeds (km/h) of the rally shots of each player, without the outliers ([DetectedRules.withoutOutliers]). */
    val shotSpeed: PerPlayer<Average> = PerPlayer(Average(), Average()),
    /** The distance (m) of the first bounce from the end line, for the rally shots in of each player. */
    val depth: PerPlayer<Average> = PerPlayer(Average(), Average()),
    /** The rally shots in that bounced in the last [DEEP_METRES] m, of the rally shots in with a depth. */
    val deep: PerPlayer<Ratio> = PerPlayer(Ratio(0, 0), Ratio(0, 0)),
    val serveDirections: PerPlayer<ServeDirections> = PerPlayer(ServeDirections(), ServeDirections()),
    /** The rally length (shots, the serve included) of the points with a serve in the facts. */
    val rallyLength: Average = Average(),
    /** The longest rally, in shots. */
    val longestRally: Int = 0,
    /** The points won of each player for each length group of [LENGTH_GROUPS]: the points of that length. */
    val lengthGroups: List<PerPlayer<Ratio>> = LENGTH_GROUPS.map { PerPlayer(Ratio(0, 0), Ratio(0, 0)) },
    /**
     * The errors of each player by kind. The kind of the user comes first; else the end of the last shot of the point,
     * when its hitter lost the point (the manager, 2026-12-30: the end "in" of the chain is wrong in 4 of 18).
     */
    val errorKinds: Map<ErrorKind, PerPlayer<Int>> = ErrorKind.entries.associateWith { PerPlayer(0, 0) },
    /** The points whose last shot ended out or in the net, but whose hitter won the point: the ending is not clear. */
    val errorsNotClear: Int = 0,
    /** The rally length (shots) of each point with a known length, by point id: the points behind [lengthGroups]. */
    val pointLengths: Map<String, Int> = emptyMap(),
    /** The point id and the player of each error of [errorKinds]: the points behind the counts. */
    val errorPoints: Map<ErrorKind, List<Pair<String, Int>>> = emptyMap(),
) {
    companion object {
        /** The length groups of the points (the mockup): 1 to 4 shots, 5 to 8 shots, 9 shots or more. */
        val LENGTH_GROUPS: List<IntRange> = listOf(1..4, 5..8, 9..Int.MAX_VALUE)

        /** A ball is deep when it bounces this near to the end line or nearer (the mockup: the last 3 m). */
        const val DEEP_METRES = 3.0

        /**
         * The sums of [facts] for the clips [points] (in time order) in [range]: the clips of the match, or of one set.
         * [outcomes] are the winners of the user; [details] give the serve fault clips.
         */
        fun of(
            facts: DetectionFacts,
            points: List<PointV1>,
            outcomes: Map<String, Outcome>,
            details: Map<String, PointDetailV1>,
            range: IntRange,
        ): DetectedStats {
            val clips = range.mapNotNull { points.getOrNull(it) }.filter { clip ->
                val ending = details[clip.id]?.ending
                ending == Ending.SERVE_FAULT || outcomes[clip.id].let { it == Outcome.P1 || it == Outcome.P2 }
            }
            val serveSpeeds = Players { emptyList<Double>() }
            val shotSpeeds = Players { emptyList<Double>() }
            val depth = Players { Average() }
            val deep = Players { Ratio(0, 0) }
            val directions = Players { ServeDirections() }
            for (shot in facts.shots) {
                val ms = shot.t * 1000
                val clip = clips.firstOrNull { ms >= it.startMs && ms <= it.endMs } ?: continue
                val nearPlayer = clip.auto?.nearPlayer?.takeIf { it == 1 || it == 2 } ?: continue
                val hitter = if (shot.near) nearPlayer else 3 - nearPlayer
                val speed = shot.kmh?.takeIf { it.isFinite() && it > 0 }
                if (shot.isServe) {
                    if (speed != null) serveSpeeds.update(hitter) { it + speed }
                    val outcome = outcomes[clip.id]
                    val isPoint = details[clip.id]?.ending != Ending.SERVE_FAULT && (outcome == Outcome.P1 || outcome == Outcome.P2)
                    val dir = shot.dir
                    if (!shot.fault && isPoint && dir != null) {
                        val won = if ((outcome == Outcome.P1) == (hitter == 1)) 1 else 0
                        directions.update(hitter) { d ->
                            when (dir) {
                                DIR_WIDE -> d.copy(wide = d.wide.add(won))
                                DIR_BODY -> d.copy(body = d.body.add(won))
                                DIR_T -> d.copy(t = d.t.add(won))
                                else -> d
                            }
                        }
                    }
                } else {
                    if (speed != null) shotSpeeds.update(hitter) { it + speed }
                    val d = shot.depth?.takeIf { it.isFinite() && it >= 0 }
                    if (d != null) {
                        depth.update(hitter) { it + d }
                        deep.update(hitter) { Ratio(it.won + if (d <= DEEP_METRES) 1 else 0, it.total + 1) }
                    }
                }
            }
            val lengths = pointLengths(facts, clips, outcomes, details)
            val kinds = errorKinds(facts, clips, outcomes, details)
            return DetectedStats(
                serveSpeeds.result.let { PerPlayer(DetectedRules.speedAverage(it.p1), DetectedRules.speedAverage(it.p2)) },
                shotSpeeds.result.let { PerPlayer(DetectedRules.speedAverage(it.p1), DetectedRules.speedAverage(it.p2)) },
                depth.result, deep.result, directions.result,
                rallyLength = lengths.fold(Average()) { sum, (_, length, _) -> sum + length.toDouble() },
                longestRally = lengths.maxOfOrNull { it.second } ?: 0,
                lengthGroups = LENGTH_GROUPS.map { group ->
                    val inGroup = lengths.filter { it.second in group }
                    PerPlayer(Ratio(inGroup.count { it.third == 1 }, inGroup.size), Ratio(inGroup.count { it.third == 2 }, inGroup.size))
                },
                errorKinds = kinds.counts,
                errorsNotClear = kinds.notClear,
                pointLengths = lengths.associate { (id, length, _) -> id to length },
                errorPoints = kinds.points,
            )
        }

        /** The shots of each point clip of [clips] (no serve fault clip) in time order, without the serve faults. */
        private fun pointShots(
            facts: DetectionFacts,
            clips: List<PointV1>,
            outcomes: Map<String, Outcome>,
            details: Map<String, PointDetailV1>,
        ): List<Pair<PointV1, List<FactShot>>> = clips
            .filter { details[it.id]?.ending != Ending.SERVE_FAULT && outcomes[it.id].let { o -> o == Outcome.P1 || o == Outcome.P2 } }
            .filter { it.auto?.nearPlayer == 1 || it.auto?.nearPlayer == 2 }
            .map { clip ->
                clip to facts.shots.filter { !it.fault && it.t * 1000 >= clip.startMs && it.t * 1000 <= clip.endMs }.sortedBy { it.t }
            }

        /**
         * The point id, the length (shots from the serve that started the point) and the winner of each point with a serve
         * in the facts. A point with no serve in the facts has no known length.
         */
        private fun pointLengths(
            facts: DetectionFacts,
            clips: List<PointV1>,
            outcomes: Map<String, Outcome>,
            details: Map<String, PointDetailV1>,
        ): List<Triple<String, Int, Int>> = pointShots(facts, clips, outcomes, details).mapNotNull { (clip, shots) ->
            val serve = shots.indexOfLast { it.isServe }.takeIf { it >= 0 } ?: return@mapNotNull null
            Triple(clip.id, shots.size - serve, if (outcomes[clip.id] == Outcome.P1) 1 else 2)
        }

        /** The errors by kind and player, the count of the endings that are not clear, and the point of each error. */
        private class ErrorCounts(
            val counts: Map<ErrorKind, PerPlayer<Int>>,
            val notClear: Int,
            val points: Map<ErrorKind, List<Pair<String, Int>>>,
        )

        /** The errors by kind and player, and the count of the endings that are not clear. */
        private fun errorKinds(
            facts: DetectionFacts,
            clips: List<PointV1>,
            outcomes: Map<String, Outcome>,
            details: Map<String, PointDetailV1>,
        ): ErrorCounts {
            val counts = ErrorKind.entries.associateWith { intArrayOf(0, 0) }
            val points = ErrorKind.entries.associateWith { mutableListOf<Pair<String, Int>>() }
            var notClear = 0
            for ((clip, shots) in pointShots(facts, clips, outcomes, details)) {
                val winner = if (outcomes[clip.id] == Outcome.P1) 1 else 2
                val loser = 3 - winner
                val detail = details[clip.id]
                val ending = detail?.ending
                // The kind of the user is the truth; a winner, an ace or an unreturned serve of the user has no error.
                val userKind = detail?.errorKind
                if (userKind != null) {
                    counts.getValue(userKind)[loser - 1]++
                    points.getValue(userKind) += clip.id to loser
                    continue
                }
                if (ending != null && ending != Ending.FORCED_ERROR && ending != Ending.UNFORCED_ERROR) continue
                val last = shots.lastOrNull() ?: continue
                val kind = when (last.end) {
                    END_NET -> ErrorKind.NET
                    END_LONG -> ErrorKind.LONG
                    END_WIDE -> ErrorKind.WIDE
                    else -> continue
                }
                val nearPlayer = clip.auto?.nearPlayer ?: continue
                val hitter = if (last.near) nearPlayer else 3 - nearPlayer
                if (hitter == loser) {
                    counts.getValue(kind)[loser - 1]++
                    points.getValue(kind) += clip.id to loser
                } else {
                    notClear++
                }
            }
            return ErrorCounts(counts.mapValues { (_, c) -> PerPlayer(c[0], c[1]) }, notClear, points)
        }

        private const val END_NET = "net"
        private const val END_LONG = "long"
        private const val END_WIDE = "wide"

        private fun ZoneServes.add(won: Int) = ZoneServes(serves + 1, this.won + won)

        private const val DIR_WIDE = "wide"
        private const val DIR_BODY = "body"
        private const val DIR_T = "T"
    }

    /** A value for each player that a loop changes. */
    private class Players<T>(start: () -> T) {
        private var p1 = start()
        private var p2 = start()

        fun update(player: Int, change: (T) -> T) {
            if (player == 1) p1 = change(p1) else p2 = change(p2)
        }

        val result: PerPlayer<T> get() = PerPlayer(p1, p2)
    }
}

/**
 * The show rules of the numbers from the detection: a speed is rounded to [SPEED_STEP] km/h. A row shows each value
 * that it has, from 1 value on (the user, 2026-12-31: "here I suggest we still show the numbers"), with the count. Below
 * [MIN_VALUES] values (or [MIN_POINTS_FOR_WIN] points for a win percentage), a short note says "Only N", so the user
 * can judge the number. A dash is only for no value.
 */
object DetectedRules {
    const val MIN_VALUES = 10
    const val SPEED_STEP = 5
    const val MIN_POINTS_FOR_WIN = 20

    /** [kmh] rounded to [SPEED_STEP] km/h. */
    fun roundSpeed(kmh: Double): Int = (kmh / SPEED_STEP).roundToInt() * SPEED_STEP

    /** From this many speeds on, [withoutOutliers] removes the outliers; with fewer, all speeds count. */
    const val MIN_SPEEDS_FOR_OUTLIERS = 8

    /** The factor of the interquartile range of the outlier limits (the standard rule). */
    const val OUTLIER_IQR = 1.5

    /** The average of the speeds of one player, serves or shots apart, without the outliers ([withoutOutliers]). */
    fun speedAverage(kmh: List<Double>): Average = withoutOutliers(kmh).fold(Average()) { sum, v -> sum + v }

    /**
     * The speeds of one player inside Q1 - [OUTLIER_IQR] x IQR to Q3 + [OUTLIER_IQR] x IQR (the quartiles with a linear
     * step between two values, as numpy). The user (2026-12-30): "we find the outliers and remove them from the count".
     * A removed speed does not count for the speed only: the shot still counts. The rule needs no fit data, so it works
     * in each project. Measured (S4, 2027-01-02): on two matches of the user, 0 to 10 % of the speeds of a player go,
     * and the false values of 151 to 262 km/h (a weak bounce soon after the hit, or a hit time from the start of the seen
     * flight) go too.
     * The known cost (E507): a true fast serve can go too.
     */
    fun withoutOutliers(kmh: List<Double>): List<Double> {
        if (kmh.size < MIN_SPEEDS_FOR_OUTLIERS) return kmh
        val sorted = kmh.sorted()
        val q1 = quantile(sorted, 0.25)
        val q3 = quantile(sorted, 0.75)
        val margin = OUTLIER_IQR * (q3 - q1)
        return kmh.filter { it >= q1 - margin && it <= q3 + margin }
    }

    /** The quantile [q] of [sorted] with a linear step between two values (numpy "linear"). */
    private fun quantile(sorted: List<Double>, q: Double): Double {
        val at = q * (sorted.size - 1)
        val low = at.toInt()
        val high = minOf(low + 1, sorted.size - 1)
        return sorted[low] + (at - low) * (sorted[high] - sorted[low])
    }
}

/** The table rows of the numbers from the detection ([MatchStat.detection]), with the show rules of [DetectedRules]. */
object DetectedRows {
    /** The scale of the bars of the depth (the build spec of S7): 0 to 8 m. */
    const val DEPTH_BAR_METRES = 8.0

    fun row(stat: MatchStat, detected: DetectedStats): StatRow = when (stat) {
        MatchStat.AVERAGE_SERVE_SPEED -> speedRow(stat, detected.serveSpeed, serves = true)
        MatchStat.AVERAGE_SHOT_SPEED -> speedRow(stat, detected.shotSpeed, serves = false)
        MatchStat.SERVES_WIDE, MatchStat.SERVES_BODY, MatchStat.SERVES_T -> directionRow(stat, detected.serveDirections)
        MatchStat.AVERAGE_DEPTH -> depthRow(stat, detected.depth)
        MatchStat.DEEP_BALLS -> deepRow(stat, detected.deep)
        MatchStat.AVERAGE_RALLY_LENGTH -> rallyRow(stat, detected)
        MatchStat.POINTS_WON_1_4_SHOTS -> lengthRow(stat, detected.lengthGroups[0])
        MatchStat.POINTS_WON_5_8_SHOTS -> lengthRow(stat, detected.lengthGroups[1])
        MatchStat.POINTS_WON_9_SHOTS -> lengthRow(stat, detected.lengthGroups[2])
        MatchStat.ERRORS_NET -> errorRow(stat, detected, ErrorKind.NET)
        MatchStat.ERRORS_LONG -> errorRow(stat, detected, ErrorKind.LONG)
        MatchStat.ERRORS_WIDE -> errorRow(stat, detected, ErrorKind.WIDE)
        else -> error("Not a row from the detection: $stat")
    }

    /** The rows of the error kinds: the kinds of the user, and the kinds from the detection for the other errors. */
    val ERROR_ROWS = setOf(MatchStat.ERRORS_NET, MatchStat.ERRORS_LONG, MatchStat.ERRORS_WIDE)

    /** One value for both players: the average shots in a point, from 1 point on. */
    private fun rallyRow(stat: MatchStat, detected: DetectedStats): StatRow {
        val length = detected.rallyLength
        if (length.count == 0) return StatRow(stat, unavailableReason = tr("stats.reason.noRallies"))
        // The shared value has no note line: "Only N points" is in its detail line (the count is there already)
        val detail = tr("stats.detected.rally", "count" to length.count, "longest" to detected.longestRally)
        return StatRow(stat, shared = StatValue(tr("stats.detected.shots", "value" to DisplayFormats.decimal(length.mean ?: 0.0, 1)), detail))
    }

    /** "Only N points" under a row with fewer than [min] points, or null. */
    private fun fewPoints(count: Int, min: Int): StatCoverage? =
        StatCoverage(CoverageKind.FEW_POINTS, count).takeIf { count in 1 until min }

    /** The points won of a length group, from 1 point of that length on. */
    private fun lengthRow(stat: MatchStat, won: PerPlayer<Ratio>): StatRow {
        val total = won.p1.total
        if (total == 0) return StatRow(stat, unavailableReason = tr("stats.reason.noLengthPoints"))
        fun value(player: Int) = StatValue(DisplayFormats.percent(won[player].percent ?: 0), "${won[player].won}/${won[player].total}")
        return StatRow(
            stat,
            values = PerPlayer(value(1), value(2)),
            bar = PerPlayer((won.p1.percent ?: 0).toDouble(), (won.p2.percent ?: 0).toDouble()),
            barMax = 100.0,
            coverage = fewPoints(total, DetectedRules.MIN_POINTS_FOR_WIN),
        )
    }

    /**
     * The errors of a kind: the kind of the user, else the end of the last shot from the detection, when the hitter of
     * that shot lost the point. A contradiction counts as not clear (the coverage line).
     */
    private fun errorRow(stat: MatchStat, detected: DetectedStats, kind: ErrorKind): StatRow {
        val counts = detected.errorKinds.getValue(kind)
        return StatRow(
            stat,
            values = PerPlayer(StatValue(counts.p1.toString()), StatValue(counts.p2.toString())),
            bar = PerPlayer(counts.p1.toDouble(), counts.p2.toDouble()),
            lowerIsBetter = true,
            fromDetection = true,
            // The note only once, on the first error row (S7): it is the same for the three rows
            coverage = StatCoverage(CoverageKind.ERRORS_NOT_CLEAR, detected.errorsNotClear)
                .takeIf { it.count > 0 && kind == ErrorKind.NET },
        )
    }

    /**
     * A row with a value for each player that has a value ([counts] above 0). A player with no value gets a dash, and
     * the row has no bar. When no player has a value, the row gives [reason]. Below [DetectedRules.MIN_VALUES] values,
     * a note under the bar says "Only N".
     */
    private fun rowOf(
        stat: MatchStat,
        counts: PerPlayer<Int>,
        reason: String,
        value: (Int) -> StatValue,
        bar: (Int) -> Double,
        barMax: Double? = null,
        lowerIsBetter: Boolean = false,
    ): StatRow {
        val has = PerPlayer(counts.p1 > 0, counts.p2 > 0)
        if (!has.p1 && !has.p2) return StatRow(stat, unavailableReason = reason)
        fun side(player: Int) = if (has[player]) value(player) else StatValue("—")
        val few = listOf(counts.p1, counts.p2).filter { it in 1 until DetectedRules.MIN_VALUES }.minOrNull()
        return StatRow(
            stat,
            values = PerPlayer(side(1), side(2)),
            bar = if (has.p1 && has.p2) PerPlayer(bar(1), bar(2)) else null,
            barMax = barMax,
            lowerIsBetter = lowerIsBetter,
            coverage = few?.let { StatCoverage(CoverageKind.FEW_VALUES, it) },
        )
    }

    private fun speedRow(stat: MatchStat, speeds: PerPlayer<Average>, serves: Boolean): StatRow {
        fun rounded(player: Int) = DetectedRules.roundSpeed(speeds[player].mean ?: 0.0)
        return rowOf(
            stat,
            PerPlayer(speeds.p1.count, speeds.p2.count),
            tr(if (serves) "stats.reason.noServeSpeeds" else "stats.reason.noShotSpeeds"),
            value = { player ->
                val count = speeds[player].count
                StatValue(
                    tr("detect.event.kmh", "n" to rounded(player)),
                    tr(if (serves) "stats.detected.fromServes" else "stats.detected.fromShots", "count" to count),
                )
            },
            bar = { player -> rounded(player).toDouble() },
        )
    }

    private fun directionRow(stat: MatchStat, directions: PerPlayer<ServeDirections>): StatRow = rowOf(
        stat,
        PerPlayer(directions.p1.total, directions.p2.total),
        tr("stats.reason.noServeDirections"),
        value = { player ->
            val all = directions[player]
            val zone = all.of(stat)
            val share = Ratio(zone.serves, all.total)
            val detail = if (zone.serves > 0) {
                tr("stats.detected.zoneWon", "percent" to DisplayFormats.percent(Ratio(zone.won, zone.serves).percent ?: 0), "count" to zone.serves)
            } else {
                tr("stats.detected.serves", "count" to zone.serves)
            }
            StatValue(DisplayFormats.percent(share.percent ?: 0), detail)
        },
        bar = { player -> (Ratio(directions[player].of(stat).serves, directions[player].total).percent ?: 0).toDouble() },
        barMax = 100.0,
    ).copy(neutral = true)

    private fun depthRow(stat: MatchStat, depth: PerPlayer<Average>): StatRow = rowOf(
        stat,
        PerPlayer(depth.p1.count, depth.p2.count),
        tr("stats.reason.noDepths"),
        value = { player ->
            StatValue(
                tr("unit.metres", "value" to DisplayFormats.decimal(depth[player].mean ?: 0.0, 1)),
                tr("stats.detected.fromBounces", "count" to depth[player].count),
            )
        },
        bar = { player -> depth[player].mean ?: 0.0 },
        barMax = DEPTH_BAR_METRES,
        lowerIsBetter = true,
    )

    private fun deepRow(stat: MatchStat, deep: PerPlayer<Ratio>): StatRow = rowOf(
        stat,
        PerPlayer(deep.p1.total, deep.p2.total),
        tr("stats.reason.noDepths"),
        value = { player -> StatValue(DisplayFormats.percent(deep[player].percent ?: 0), "${deep[player].won}/${deep[player].total}") },
        bar = { player -> (deep[player].percent ?: 0).toDouble() },
        barMax = 100.0,
    )
}
