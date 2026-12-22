package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.rough.RoughServe
import kotlin.math.abs

/**
 * The fault check of the review (the user, 2026-12-22): a "please check" mark, no removal. Two points in a row with the
 * same sure server end and serve side (doubles: also the same server spot) are a fault (the first serve) or a missed
 * point between them. The fault rule of the run removes the first point only when the next point starts at most
 * [RoughServe.FAULT_NEXT_S] after it and it is at most [RoughServe.FAULT_MAX_LEN_S] long. The review marks the pairs
 * that the rule keeps:
 * - the next point starts more than [RoughServe.FAULT_NEXT_S] and at most [MARK_NEXT_S] after the end (m1220: 4 false
 *   rows and 7 real rows, and in 4 of the 7 the app missed the point between);
 * - the next point starts at most [RoughServe.FAULT_NEXT_S] after the end, and the point is longer than
 *   [RoughServe.FAULT_MAX_LEN_S].
 * No mark when the review shows a possible point (or a row that a rule removed) between the two points: that explains
 * the same side. The times are those of the run rows (timeline s, the whole-second end), as the fault rule.
 */
object ReviewFaultCheck {
    /** The longest time from the end of a point to the start of the next point for a mark (s). */
    const val MARK_NEXT_S = 30.0

    /**
     * A point of the review in list order with the run row that made it: [start] and [wholeEnd] (the whole-second end,
     * [org.litvin.autodetect.rough.RoughRows.wholeEnd]), the sure server end [near] and [side] (null: no sure read),
     * the server spot [spotX] (doubles; null: not known, for example in a result of before).
     */
    data class Point(val id: String, val start: Double, val wholeEnd: Double, val near: Boolean?, val side: String?, val spotX: Double? = null) {
        val sure: Boolean get() = near != null && side != null
    }

    /**
     * The marks: the id of the first point of each marked pair to the id of the next point. [points]: all points of the
     * review in list order; null for a point with no run row (a point that the user added, or a possible point that the
     * user made a point with no sure read): it breaks the pair. [shown]: the stretches (s) of the possible points and
     * of the rows that a rule removed. [doubles]: the spot check, only when both spots are known.
     */
    fun marks(points: List<Point?>, shown: List<ClosedFloatingPointRange<Double>>, doubles: Boolean): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (k in 0 until points.size - 1) {
            val a = points[k] ?: continue
            val b = points[k + 1] ?: continue
            if (!a.sure || !b.sure || a.near != b.near || a.side != b.side) continue
            if (doubles && a.spotX != null && b.spotX != null && abs(a.spotX - b.spotX) > RoughServe.SAME_SPOT_M) continue
            val gap = b.start - a.wholeEnd
            val long = a.wholeEnd - a.start > RoughServe.FAULT_MAX_LEN_S
            val marked = (gap > RoughServe.FAULT_NEXT_S && gap <= MARK_NEXT_S) || (gap <= RoughServe.FAULT_NEXT_S && long)
            if (!marked) continue
            if (shown.any { it.start < b.start && it.endInclusive > a.wholeEnd }) continue
            out[a.id] = b.id
        }
        return out
    }
}
