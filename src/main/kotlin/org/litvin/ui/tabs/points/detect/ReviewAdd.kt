package org.litvin.ui.tabs.points.detect

/**
 * The time range of a point that the review adds after a point (A93, the user 2026-12-08): "Add point after this
 * one" and the gap rows of A92 ("Add a point here") use it.
 */
internal object ReviewAdd {
    /** The new point keeps this distance from the point before it and from the point after it. */
    const val MARGIN_MS = 5_000L

    /** A gap of this length or less: the new point takes the full gap (less than 3 s stays after the two margins). */
    const val FULL_GAP_MS = 13_000L

    /** The length of the new point when no point comes after it. */
    const val ALONE_MS = 15_000L

    /** A new point must have at least this length. */
    const val MIN_MS = 500L

    /**
     * The range in ms of a new point after a point that ends at [prevEnd]. [nextStart] is the start of the next point,
     * or null when no point comes after it. [videoEnd] is the end of the video (0 or less: not known).
     * - A gap of more than [FULL_GAP_MS]: from [prevEnd] + [MARGIN_MS] to [nextStart] - [MARGIN_MS].
     * - A gap of [FULL_GAP_MS] or less: the full gap.
     * - No next point: [ALONE_MS] from [prevEnd] + [MARGIN_MS], not past [videoEnd].
     * Returns null when the range is shorter than [MIN_MS].
     */
    fun rangeAfter(prevEnd: Long, nextStart: Long?, videoEnd: Long): LongRange? {
        val limit = if (videoEnd > 0) videoEnd else Long.MAX_VALUE
        val (start, end) = when {
            nextStart == null -> (prevEnd + MARGIN_MS).let { it to minOf(it + ALONE_MS, limit) }
            nextStart - prevEnd <= FULL_GAP_MS -> prevEnd to minOf(nextStart, limit)
            else -> (prevEnd + MARGIN_MS) to minOf(nextStart - MARGIN_MS, limit)
        }
        return if (end - start >= MIN_MS) start..end else null
    }
}
