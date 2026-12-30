package org.litvin.ui.tabs.points.detect

import org.litvin.points.PointV1
import org.litvin.points.reviewed

/** The point that the review window selects when it opens: [selectId], else the first point not reviewed, else the first point. */
internal fun reviewStartPoint(points: List<PointV1>, selectId: String?): PointV1? =
    points.firstOrNull { it.id == selectId } ?: points.firstOrNull { it.auto?.reviewed == false } ?: points.firstOrNull()

/**
 * The selectId of the review window. [selected]: the point selected in the Points tab; [points]: the points of the
 * project. [fromPoint]: the user opened the review from that selected point. A button of the detection wizard ("Start
 * review", "Continue review", "Back to review") gives null: the window opens on the first point not yet reviewed, not
 * on the point that the Points tab selected (user bug, 2026-12-10: the last point after a run).
 */
internal fun reviewSelectId(selected: String?, points: List<PointV1>, fromPoint: Boolean): String? =
    if (!fromPoint) null else selected?.takeIf { id -> points.any { it.id == id && it.auto?.reviewed == false } }
