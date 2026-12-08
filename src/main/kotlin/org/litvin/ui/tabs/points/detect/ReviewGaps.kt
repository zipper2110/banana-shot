package org.litvin.ui.tabs.points.detect

import org.litvin.points.PointV1

/**
 * The time gaps between the points of the review (A57 step 1). A long gap is a clue to a missed point.
 *
 * The gap of a point is the time from the end of the point before it to its start. The rule of the audit
 * (`docs/auto-analysis/review-ui-audit.md`): a gap is long when it is more than [FACTOR] times the median of the gaps
 * of the [NEIGHBORS] points around it, and more than [MIN_LONG_MS]. A gap after a game end is a changeover: it gets
 * no mark, and it is not in the median of the other gaps.
 */
internal object ReviewGaps {
    const val FACTOR = 2.0
    const val NEIGHBORS = 10
    const val MIN_LONG_MS = 25_000L

    /** The gap of each point of [points] (in time order) to the point before it. The first point has no gap (null). */
    fun gaps(points: List<PointV1>): List<Long?> =
        points.mapIndexed { index, point -> points.getOrNull(index - 1)?.let { (point.startMs - it.endMs).toLong().coerceAtLeast(0) } }

    /**
     * The ids of the points of [points] (in time order) that have a long gap before them. [gameEnds] are the ids of
     * the points that end a game.
     */
    fun longGaps(points: List<PointV1>, gameEnds: Set<String>): Set<String> {
        val gaps = gaps(points)
        // A gap after a game end is not a gap of a game.
        val inGame = gaps.mapIndexed { index, gap -> gap?.takeIf { points[index - 1].id !in gameEnds } }
        val result = LinkedHashSet<String>()
        inGame.forEachIndexed { index, gap ->
            if (gap == null || gap <= MIN_LONG_MS) return@forEachIndexed
            val median = median(neighbors(inGame, index)) ?: return@forEachIndexed
            if (gap > FACTOR * median) result += points[index].id
        }
        return result
    }

    /** The gaps of the [NEIGHBORS] points nearest to [index] (half before, half after; more on one side at an end). */
    private fun neighbors(gaps: List<Long?>, index: Int): List<Long> {
        val known = gaps.withIndex().filter { it.index != index && it.value != null }
        return known.sortedWith(compareBy({ kotlin.math.abs(it.index - index) }, { it.index }))
            .take(NEIGHBORS)
            .map { it.value!! }
    }

    private fun median(values: List<Long>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle].toDouble() else (sorted[middle - 1] + sorted[middle]) / 2.0
    }

    /** The text of a gap in the list, for example "+38 s". */
    fun text(gapMs: Long): String = "+${(gapMs + 500) / 1000} s"

    /** A same-side gap needs this much time: a shorter gap is most probably a fault or a let before the point (A92). */
    const val SAME_SIDE_MIN_MS = 7_000L

    /**
     * A row of the review list between two points (A92): a place where a point can be missing. [long]: the gap is a
     * long gap ([longGaps]). [sameSide]: the two points have the same detected server and the same detected serve side
     * (A86); after a point the server changes the side, so a point between them was not detected. [afterIndex] is the
     * index of the point after the gap.
     */
    data class GapRow(
        val beforeId: String,
        val afterId: String,
        val afterIndex: Int,
        val gapMs: Long,
        val long: Boolean,
        val sameSide: Boolean,
    ) {
        /** The key of the row: "Nothing missing" keeps it closed while the points around it stay. */
        val key: String get() = "$beforeId|$afterId"

        /** The reasons of the row, one text for each (the texts of the user). */
        val reasons: List<String>
            get() = listOfNotNull(
                if (long) "Unusually long gap (${(gapMs + 500) / 1000} s): it can contain missed points" else null,
                if (sameSide) SAME_SIDE_TEXT else null,
            )
    }

    const val SAME_SIDE_TEXT = "A point might not be detected here"
    const val SAME_SIDE_HINT = "The points before and after it have the same detected server and the same serve side. " +
        "After a point, the server serves from the other side: a point between them can be missing."

    /**
     * The gap rows of [points] (in time order) that are not in [closed] (the keys of the rows that the user closed).
     * [gameEnds]: as for [longGaps]. [serverOf] and [sideOf]: the detected server (1 or 2) and the detected serve side
     * ("deuce" or "ad") of a point, or null when the detection does not know it.
     */
    fun gapRows(
        points: List<PointV1>,
        gameEnds: Set<String>,
        serverOf: (String) -> Int?,
        sideOf: (String) -> String?,
        closed: Set<String> = emptySet(),
    ): List<GapRow> {
        val gaps = gaps(points)
        val long = longGaps(points, gameEnds)
        return points.indices.drop(1).mapNotNull { index ->
            val before = points[index - 1]
            val after = points[index]
            val gap = gaps[index] ?: return@mapNotNull null
            val sameSide = gap >= SAME_SIDE_MIN_MS && sameServeSide(before.id, after.id, serverOf, sideOf)
            GapRow(before.id, after.id, index, gap, after.id in long, sameSide)
                .takeIf { (it.long || it.sameSide) && it.key !in closed }
        }
    }

    /**
     * The new point of "Add a point here" after a point that ends at [endMs] (A93, the rule of ReviewAdd.rangeAfter of
     * S2; a local copy until that file is in this branch): from [endMs] + [ADD_CUT_MS] to [nextStartMs] - [ADD_CUT_MS];
     * a gap of [ADD_FULL_MS] or less: the full gap; no next point: [ADD_ALONE_MS] from [endMs] + [ADD_CUT_MS], not past
     * [videoEndMs]. Null when there is no room.
     */
    fun addRange(endMs: Long, nextStartMs: Long?, videoEndMs: Long? = null): LongRange? {
        val range = when {
            nextStartMs == null -> (endMs + ADD_CUT_MS).let { it..minOf(it + ADD_ALONE_MS, videoEndMs ?: Long.MAX_VALUE) }
            nextStartMs - endMs <= ADD_FULL_MS -> endMs..nextStartMs
            else -> (endMs + ADD_CUT_MS)..(nextStartMs - ADD_CUT_MS)
        }
        return range.takeIf { it.last > it.first }
    }

    const val ADD_CUT_MS = 5_000L
    const val ADD_FULL_MS = 13_000L
    const val ADD_ALONE_MS = 15_000L

    /** True when the two points have the same known detected server and the same known detected serve side. */
    fun sameServeSide(firstId: String, secondId: String, serverOf: (String) -> Int?, sideOf: (String) -> String?): Boolean {
        val server = serverOf(firstId) ?: return false
        val side = sideOf(firstId) ?: return false
        return serverOf(secondId) == server && sideOf(secondId) == side
    }
}
