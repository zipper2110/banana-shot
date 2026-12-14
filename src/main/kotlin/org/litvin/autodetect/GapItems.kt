package org.litvin.autodetect

/**
 * The gap items of the release review (the user, 2026-12-14: 2.5 x the median; S3 E482). A missed point is hard to find
 * and a false row is easy to close, so the review shows each long gap between the rows of the run as a row: the user
 * plays it, adds a point there, or closes it.
 *
 * The rule: a gap is an item when it is longer than [FACTOR] x the median gap between the rows and longer than [MIN_MS].
 * The time from the start of a span to its first row and from its last row to the end of the span is a gap too (an edge
 * gap). The edge gaps are not in the median. With fewer than two rows (no median), a gap needs only [MIN_MS]. A span
 * is a video file of the run, cut to the match range. Thus a gap does not cross a file boundary, and with a match range
 * the range edges are the edges.
 *
 * The import takes the gaps on the rows of the run, before the user deletes a row, and records them
 * ([DeclinedPoint.REASON_GAP]). This object is the only place of the rule: a new rule changes [items] and [RULE] here.
 */
object GapItems {
    /**
     * The switch of the gap items. Off (the user, 2026-12-14, "Gap items off (user)"): with the r2 rows the gap items
     * cost more than they give. When it is off, the import makes no gap records and the review shows no long-gap rows
     * (also not the gap records of old imports). The code stays; the tests turn it on.
     */
    @Volatile
    var enabled: Boolean = false

    const val FACTOR = 2.5
    const val MIN_MS = 20_000L

    /** The name of the rule in the import record. */
    const val RULE = "gap2.5xmedian>20s+edges"

    /**
     * The gap items of the rows [rows] (start to end in ms, any order) in the spans [spans] (start to end in ms, in
     * time order). A row belongs to each span that it overlaps. A span with no row is one edge gap. In time order.
     */
    fun items(rows: List<LongRange>, spans: List<LongRange>): List<LongRange> {
        val inner = ArrayList<LongRange>()
        val edges = ArrayList<LongRange>()
        spans.filter { it.last > it.first }.forEach { span ->
            val inSpan = rows.filter { it.last > span.first && it.first < span.last }.sortedBy { it.first }
            if (inSpan.isEmpty()) {
                edges += span
                return@forEach
            }
            edges += span.first..maxOf(span.first, inSpan.first().first)
            inSpan.zipWithNext { a, b -> inner += a.last..b.first }
            edges += minOf(inSpan.maxOf { it.last }, span.last)..span.last
        }
        val median = median(inner.map { (it.last - it.first).coerceAtLeast(0) })
        return (inner + edges)
            .filter { gap -> val length = gap.last - gap.first; length > MIN_MS && (median == null || length > FACTOR * median) }
            .sortedBy { it.first }
    }

    private fun median(values: List<Long>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle].toDouble() else (sorted[middle - 1] + sorted[middle]) / 2.0
    }
}
