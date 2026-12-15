package org.litvin.ui.tabs.points.detect

import org.litvin.points.PointV1

/**
 * The review accuracy (the user, 2026-12-15; `docs/analytics/design.md`): the counts of a finished review, from the
 * project at the finish. The counts come from the files, not from the undo steps, so a step that the user undid does
 * not count.
 * - detected: the rally points that the import of the run made ([detectedIds]: `ImportRow.pointId`, not the rows that
 *   filled an older point, not the fault clips).
 * - kept: the detected points that are in the list at the finish. A point that the user added by hand on top of a
 *   deleted detected point (an overlap of 50 % or more of the shorter point) counts as that detected point kept, with
 *   its new bounds: it never counts as deleted and as added.
 * - brought back: the points in the list that came from a row that a rule of the run removed, from a gap item or a
 *   possible point of the run, or from a gap row of the review ([backIds]).
 * - hand-added: the other points in the list that were not in the project before the import ([existingIds]).
 * - final: kept + brought back + hand-added. The points from before the import do not count.
 * - moved: the kept points whose start or end differs by more than 1 s from their bounds at the first open of the
 *   review ([firstBounds]). A kept point with no first bounds does not count as moved.
 * - serve: the sure serve reads of the final points where the score knows the serve side ([serveReads]), and the
 *   reads with no warning of the serve check of the review ([serveMatched]). This measures "the serve read agrees with
 *   the score", not "the read is the true server": the run reads the end of the server, not the player.
 */
internal data class ReviewTally(
    val detected: Int,
    val kept: Int,
    val back: Int,
    val added: Int,
    val moved: Int,
    val serveReads: Int,
    val serveMatched: Int,
) {
    val final: Int get() = kept + back + added

    companion object {
        /** More than this change of a start or an end is a moved bound. */
        const val MOVED_MS = 1_000

        fun of(
            detectedIds: List<String>,
            existingIds: Set<String>,
            backIds: Set<String>,
            firstBounds: Map<String, List<Int>>,
            points: List<PointV1>,
            serveReads: Int,
            serveMatched: Int,
        ): ReviewTally {
            val detected = detectedIds.toSet()
            val inList = points.associateBy { it.id }
            // Each kept detected point with its bounds of now
            val kept = LinkedHashMap<String, PointV1>()
            detected.forEach { id -> inList[id]?.let { kept[id] = it } }
            val back = points.count { it.id in backIds && it.id !in detected }
            val others = points.filter { it.id !in detected && it.id !in backIds && it.id !in existingIds }
            // A hand-added point on top of a deleted detected point is that point, kept (no double count)
            val deleted = detected.filter { it !in inList }.mapNotNull { id -> firstBounds[id]?.takeIf { it.size == 2 }?.let { id to it } }.toMutableList()
            var added = 0
            for (point in others) {
                val match = deleted.firstOrNull { (_, b) -> overlapsHalf(point.startMs, point.endMs, b[0], b[1]) }
                if (match != null) {
                    deleted.remove(match)
                    kept[match.first] = point
                } else {
                    added++
                }
            }
            val moved = kept.count { (id, point) ->
                val first = firstBounds[id]?.takeIf { it.size == 2 } ?: return@count false
                kotlin.math.abs(point.startMs - first[0]) > MOVED_MS || kotlin.math.abs(point.endMs - first[1]) > MOVED_MS
            }
            return ReviewTally(detected.size, kept.size, back, added, moved, serveReads, serveMatched)
        }

        /** True when [a1, a2) and [b1, b2) share 50 % or more of the shorter one. */
        private fun overlapsHalf(a1: Int, a2: Int, b1: Int, b2: Int): Boolean {
            val shared = minOf(a2, b2) - maxOf(a1, b1)
            val shorter = minOf(a2 - a1, b2 - b1)
            return shorter > 0 && shared * 2 >= shorter
        }
    }
}
