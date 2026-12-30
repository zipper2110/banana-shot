package org.litvin.stats

import org.litvin.points.PointV1
import org.litvin.scoring.Ending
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
    /** The good serve speeds (km/h) of the serves of each player. */
    val serveSpeed: PerPlayer<Average> = PerPlayer(Average(), Average()),
    /** The good speeds (km/h) of the rally shots of each player. */
    val shotSpeed: PerPlayer<Average> = PerPlayer(Average(), Average()),
    /** The distance (m) of the first bounce from the end line, for the rally shots in of each player. */
    val depth: PerPlayer<Average> = PerPlayer(Average(), Average()),
    /** The rally shots in that bounced in the last [DEEP_METRES] m, of the rally shots in with a depth. */
    val deep: PerPlayer<Ratio> = PerPlayer(Ratio(0, 0), Ratio(0, 0)),
    val serveDirections: PerPlayer<ServeDirections> = PerPlayer(ServeDirections(), ServeDirections()),
) {
    companion object {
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
            val serveSpeed = Players { Average() }
            val shotSpeed = Players { Average() }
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
                    if (speed != null) serveSpeed.update(hitter) { it + speed }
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
                    if (speed != null) shotSpeed.update(hitter) { it + speed }
                    val d = shot.depth?.takeIf { it.isFinite() && it >= 0 }
                    if (d != null) {
                        depth.update(hitter) { it + d }
                        deep.update(hitter) { Ratio(it.won + if (d <= DEEP_METRES) 1 else 0, it.total + 1) }
                    }
                }
            }
            return DetectedStats(serveSpeed.result, shotSpeed.result, depth.result, deep.result, directions.result)
        }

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
 * The show rules of the numbers from the detection (E507; gap-program.md): a speed is the average of at least
 * [MIN_VALUES] values, rounded to [SPEED_STEP] km/h; a win percentage needs [MIN_POINTS_FOR_WIN] points. With too few
 * values, the row shows a dash and the reason, never a guess.
 */
object DetectedRules {
    const val MIN_VALUES = 10
    const val SPEED_STEP = 5
    const val MIN_POINTS_FOR_WIN = 20

    /** [kmh] rounded to [SPEED_STEP] km/h. */
    fun roundSpeed(kmh: Double): Int = (kmh / SPEED_STEP).roundToInt() * SPEED_STEP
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
        else -> error("Not a row from the detection: $stat")
    }

    /**
     * A row with a value for each player that has at least [DetectedRules.MIN_VALUES] values ([counts]). A player with
     * fewer values gets a dash and the count, and the row has no bar. When both players have too few, the row has no
     * value and gives [reason].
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
        val enough = PerPlayer(counts.p1 >= DetectedRules.MIN_VALUES, counts.p2 >= DetectedRules.MIN_VALUES)
        if (!enough.p1 && !enough.p2) return StatRow(stat, unavailableReason = reason)
        fun side(player: Int) =
            if (enough[player]) value(player)
            else StatValue("—", tr("stats.detected.few", "count" to counts[player], "min" to DetectedRules.MIN_VALUES))
        val both = enough.p1 && enough.p2
        return StatRow(
            stat,
            values = PerPlayer(side(1), side(2)),
            bar = if (both) PerPlayer(bar(1), bar(2)) else null,
            barMax = barMax,
            lowerIsBetter = lowerIsBetter,
        )
    }

    private fun speedRow(stat: MatchStat, speeds: PerPlayer<Average>, serves: Boolean): StatRow {
        fun rounded(player: Int) = DetectedRules.roundSpeed(speeds[player].mean ?: 0.0)
        return rowOf(
            stat,
            PerPlayer(speeds.p1.count, speeds.p2.count),
            tr(if (serves) "stats.reason.fewServeSpeeds" else "stats.reason.fewShotSpeeds", "min" to DetectedRules.MIN_VALUES),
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
        tr("stats.reason.fewServeDirections", "min" to DetectedRules.MIN_VALUES),
        value = { player ->
            val all = directions[player]
            val zone = all.of(stat)
            val share = Ratio(zone.serves, all.total)
            val detail = if (zone.serves >= DetectedRules.MIN_POINTS_FOR_WIN) {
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
        tr("stats.reason.fewDepths", "min" to DetectedRules.MIN_VALUES),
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
        tr("stats.reason.fewDepths", "min" to DetectedRules.MIN_VALUES),
        value = { player -> StatValue(DisplayFormats.percent(deep[player].percent ?: 0), "${deep[player].won}/${deep[player].total}") },
        bar = { player -> (deep[player].percent ?: 0).toDouble() },
        barMax = 100.0,
    )
}
