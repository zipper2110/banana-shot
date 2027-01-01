package org.litvin.stats

import org.litvin.points.PointV1
import org.litvin.scoring.ErrorKind
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.Ratio
import org.litvin.scoring.ScoringEngine
import org.litvin.scoring.ServePacks
import kotlin.math.sqrt

/** An area of the game that a player can practice (B-74, "What to work on"). */
enum class WorkArea {
    /** The points on the second serve, against the points on the first serve. */
    SECOND_SERVE,
    /** The serve from the ad side, against the serve from the deuce side; and the other way. */
    SERVE_AD, SERVE_DEUCE,
    /** The return on the ad side, against the return on the deuce side; and the other way. */
    RETURN_AD, RETURN_DEUCE,
    /** One set, against the other sets of the match. */
    SET,
    /** The long rallies, against the short points. */
    LONG_RALLIES,
    /**
     * One kind of the errors of the player, as a part of all the errors of the player with a known kind. This is a plain
     * fact with a plain limit, not a loss against a reference: most of the own errors are of this kind.
     */
    NET_ERRORS, LONG_ERRORS, WIDE_ERRORS,
}

/**
 * One candidate for "What to work on": in [area], the player won [value], and [reference] in the compared part of the
 * same match. For an error kind, [value] is the count of the kind in all own errors with a known kind, and [reference]
 * is null. [strength] is the z value of the loss (0 for an error kind). [points] are the indexes of the points that
 * went wrong in the area.
 */
data class WorkCandidate(
    val area: WorkArea,
    val player: Int,
    val value: Ratio,
    val reference: Ratio?,
    val strength: Double,
    val points: List<Int>,
    /** The number of the set, for [WorkArea.SET]. */
    val set: Int = 0,
    /** The limits of the long and the short points in seconds, for [WorkArea.LONG_RALLIES]. */
    val longSeconds: Int = 0,
    val shortSeconds: Int = 0,
) {
    /** The loss in percent points: the reference minus the area. For an error kind: its part of the own errors. */
    val loss: Double
        get() = if (reference == null) share(value) else share(reference) - share(value)

    /**
     * True when the candidate can be a line. A comparison needs a clear loss with enough cases in each part. An error
     * kind needs [WorkAreas.MIN_CASES] own errors and a part of [WorkAreas.MIN_ERROR_PART] or more.
     */
    val passes: Boolean
        get() = if (reference == null) {
            value.total >= WorkAreas.MIN_CASES && share(value) >= WorkAreas.MIN_ERROR_PART
        } else {
            strength >= WorkAreas.MIN_STRENGTH && loss > 0 && value.total >= WorkAreas.MIN_CASES && reference.total >= WorkAreas.MIN_CASES
        }

    private fun share(r: Ratio) = if (r.total == 0) 0.0 else r.won * 100.0 / r.total
}

/**
 * The areas of "What to work on" (B-74, the manager 2027-01-01). Each area of a player is compared with the level of the
 * same player in the same match, not with the other player: so the winner of a match gets lines too, and a line does
 * not only say the score again. The return against the serve is not an area: in a match of two players, its loss is
 * the same for both players (the serve advantage of the match), so it says nothing about one player. A line needs [MIN_CASES] points in each part and a z value of [MIN_STRENGTH]: chance
 * alone gives such a loss in about 2 of 100 areas. The area with the largest loss that passes is the line. No line is
 * better than a weak line, so the limit stays the same when no area passes. An error kind is a second, plain line when
 * it is most of the own errors ([MIN_ERROR_PART]); it makes no claim that the part is unusual.
 *
 * With [serveCheck] (the detection sees the other player serving), the areas that need the server are not used.
 */
class WorkAreas(
    private val points: List<PointV1>,
    private val outcomes: Map<String, Outcome>,
    private val details: Map<String, PointDetailV1>,
    private val timeline: ScoringEngine.Timeline,
    private val rules: MatchRulesV1,
    private val range: IntRange,
    private val setRanges: List<IntRange>,
    private val settings: StatsSettingsV1,
    private val detected: DetectedStats?,
    private val serveCheck: Boolean = false,
) {
    private val scored: List<Int> = range.filter { it in points.indices && winner(it) != null }
    private val packs by lazy { ServePacks.of(points, outcomes, details) }
    private val indexOf = points.withIndex().associate { (index, point) -> point.id to index }

    private fun winner(index: Int): Int? = when (outcomes[points[index].id]) {
        Outcome.P1 -> 1
        Outcome.P2 -> 2
        else -> null
    }

    private fun server(index: Int): Int? = timeline.serverOfPoint.getOrNull(index)

    /** The serve of the point: 1 or 2, from the serve faults that the user marked. */
    private fun serve(index: Int): Int? = packs.of(points[index].id)?.serve

    /** True for a point on the ad side: an odd number of points before it in the game or tiebreak. */
    private fun adSide(index: Int): Boolean = timeline.stateBefore(index).let { (it.p1Pts + it.p2Pts) % 2 == 1 }

    /** All candidates of [player], also those that do not pass, in the order of [WorkArea]. */
    fun candidates(player: Int): List<WorkCandidate> {
        val list = mutableListOf<WorkCandidate?>()
        val serves = !serveCheck && scored.any { server(it) != null }
        if (serves) {
            val onServe = scored.filter { server(it) == player }
            val onReturn = scored.filter { server(it) == 3 - player }
            list += split(WorkArea.SECOND_SERVE, player, onServe.filter { serve(it) == 2 }, onServe.filter { serve(it) == 1 })
            if (!rules.isRallyGames) {
                list += split(WorkArea.SERVE_AD, player, onServe.filter(::adSide), onServe.filterNot(::adSide))
                list += split(WorkArea.SERVE_DEUCE, player, onServe.filterNot(::adSide), onServe.filter(::adSide))
                list += split(WorkArea.RETURN_AD, player, onReturn.filter(::adSide), onReturn.filterNot(::adSide))
                list += split(WorkArea.RETURN_DEUCE, player, onReturn.filterNot(::adSide), onReturn.filter(::adSide))
            }
        }
        val sets = setRanges.filter { it.first <= range.last && it.last >= range.first }
        if (sets.size >= 2) {
            sets.forEach { set ->
                list += split(WorkArea.SET, player, scored.filter { it in set }, scored.filter { it !in set })?.copy(set = setRanges.indexOf(set) + 1)
            }
        }
        val normalized = settings.normalized()
        fun duration(index: Int) = (points[index].endMs - points[index].startMs).coerceAtLeast(0).toLong()
        list += split(
            WorkArea.LONG_RALLIES, player,
            scored.filter { duration(it) >= normalized.longPointMinSeconds * 1000L },
            scored.filter { duration(it) <= normalized.shortPointMaxSeconds * 1000L },
        )?.copy(longSeconds = normalized.longPointMinSeconds, shortSeconds = normalized.shortPointMaxSeconds)
        detected?.let { d ->
            val inScope = scored.toSet()
            val own = ErrorKind.entries.associateWith { kind ->
                d.errorPoints[kind].orEmpty().filter { it.second == player }.mapNotNull { indexOf[it.first] }.filter { it in inScope }.sorted()
            }
            val total = own.values.sumOf { it.size }
            list += errorKind(WorkArea.NET_ERRORS, player, own.getValue(ErrorKind.NET), total)
            list += errorKind(WorkArea.LONG_ERRORS, player, own.getValue(ErrorKind.LONG), total)
            list += errorKind(WorkArea.WIDE_ERRORS, player, own.getValue(ErrorKind.WIDE), total)
        }
        return list.filterNotNull()
    }

    /**
     * The lines of [player]: the passing comparison with the largest loss, then the error kind that is most of the own
     * errors. Each one can be missing.
     */
    fun lines(player: Int): List<WorkCandidate> {
        val passing = candidates(player).filter { it.passes }
        return listOfNotNull(
            passing.filter { it.reference != null }.maxByOrNull { it.loss },
            passing.filter { it.reference == null }.maxByOrNull { it.loss },
        )
    }

    /**
     * The points won by [player] in [area] against [reference]. The strength is the z value of the difference of the
     * two proportions; it is negative when the area is better than the reference.
     */
    private fun split(area: WorkArea, player: Int, inArea: List<Int>, reference: List<Int>): WorkCandidate? {
        if (inArea.isEmpty() || reference.isEmpty()) return null
        val a = Ratio(inArea.count { winner(it) == player }, inArea.size)
        val b = Ratio(reference.count { winner(it) == player }, reference.size)
        val pa = a.won.toDouble() / a.total
        val pb = b.won.toDouble() / b.total
        val pooled = (a.won + b.won).toDouble() / (a.total + b.total)
        val spread = sqrt(pooled * (1 - pooled) * (1.0 / a.total + 1.0 / b.total))
        val z = if (spread == 0.0) 0.0 else (pb - pa) / spread
        return WorkCandidate(area, player, a, b, z, inArea.filter { winner(it) != player })
    }

    /** The errors of one kind as a part of [total] own errors with a known kind. */
    private fun errorKind(area: WorkArea, player: Int, errors: List<Int>, total: Int): WorkCandidate? {
        if (total == 0) return null
        return WorkCandidate(area, player, Ratio(errors.size, total), null, 0.0, errors)
    }

    companion object {
        /** The fewest points in each part of a comparison, and the fewest own errors with a known kind for an error kind. */
        const val MIN_CASES = 10

        /** The z value of a clear loss: chance alone gives it in about 2 of 100 areas. */
        const val MIN_STRENGTH = 2.0

        /**
         * The smallest part of the own errors, in percent, for an error kind: a clear majority. The manager chose this
         * limit (2027-01-01); it is not measured, and more matches must confirm it (B-74).
         */
        const val MIN_ERROR_PART = 60.0
    }
}
