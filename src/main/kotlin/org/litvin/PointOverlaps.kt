package org.litvin.points

/**
 * Points that overlap (the user, 2026-12-17): the review can save a point that goes over another point, because the
 * detection sometimes splits one point into two. The user then deletes the other point, or leaves the overlap.
 *
 * Two points overlap when each one starts before the other one ends. The ranges are half-open, so two adjacent
 * points do not overlap. A point of zero length does not overlap.
 */
object PointOverlaps {
    /** The pairs of indexes of [sorted] (in start order) whose points overlap. The first index is less than the second. */
    fun pairs(sorted: List<PointV1>): List<Pair<Int, Int>> {
        val result = ArrayList<Pair<Int, Int>>()
        for (i in sorted.indices) {
            val a = sorted[i]
            if (a.endMs <= a.startMs) continue
            for (j in i + 1 until sorted.size) {
                val b = sorted[j]
                if (b.startMs >= a.endMs) break
                if (b.endMs > b.startMs) result += i to j
            }
        }
        return result
    }

    /** For each index of [sorted] (in start order) with an overlap: the indexes of the other points, in order. */
    fun byIndex(sorted: List<PointV1>): Map<Int, List<Int>> {
        val result = sortedMapOf<Int, MutableList<Int>>()
        pairs(sorted).forEach { (a, b) ->
            result.getOrPut(a) { ArrayList() } += b
            result.getOrPut(b) { ArrayList() } += a
        }
        return result.mapValues { it.value.sorted() }
    }
}
