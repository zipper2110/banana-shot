package org.litvin.ui.tabs.points

import org.litvin.points.PointV1
import org.litvin.scoring.Sport

/**
 * The lead-in and the tail of a point that the user marks with the keys (TT-16 in docs/table-tennis.md).
 *
 * The user presses the start key (Enter) and an end key (Q, W, E, or an ending key) while the video plays. The reaction
 * delay of the user then cuts the start and the end of the point. A table tennis rally lasts only 2 to 6 s, so this cut
 * removes the serve toss and the last bounce. For table tennis, the start key thus puts the start [leadInMs] before the
 * playhead, and an end key puts the end [tailMs] after the playhead.
 *
 * Decided by the author on 2026-12-08: no lead-in and no tail for now, also for table tennis. All sports get 0 s, so
 * the points stay as the user marks them. The code stays for a later change of this decision.
 *
 * The start and the end stay in the video (or in the trim), and a point never goes into the previous or the next point.
 */
internal object PointPadding {
    /** The lead-in of table tennis: 0 s since 2026-12-08 (it was 1.0 s). */
    const val TABLE_TENNIS_LEAD_IN_MS = 0L

    /** The tail of table tennis: 0 s since 2026-12-08 (it was 0.5 s). */
    const val TABLE_TENNIS_TAIL_MS = 0L

    /** The time that the start key moves the start back for [sport]. */
    fun leadInMs(sport: Sport): Long = when (sport) {
        Sport.TABLE_TENNIS -> TABLE_TENNIS_LEAD_IN_MS
        Sport.TENNIS, Sport.PADEL, Sport.BEACH_TENNIS -> 0L
    }

    /** The time that an end key moves the end forward for [sport]. */
    fun tailMs(sport: Sport): Long = when (sport) {
        Sport.TABLE_TENNIS -> TABLE_TENNIS_TAIL_MS
        Sport.TENNIS, Sport.PADEL, Sport.BEACH_TENNIS -> 0L
    }

    /**
     * The start of a new point when the user presses the start key at [playheadMs]: [leadInMs] before the playhead.
     * The start does not go before [rangeStartMs] (the start of the video or of the trim), and not before the end of
     * the last point that ends at or before the playhead.
     * When the playhead is inside a point, the result is the playhead: the dispatcher then refuses the start.
     */
    fun start(playheadMs: Long, leadInMs: Long, points: List<PointV1>, rangeStartMs: Long = 0L): Long {
        if (leadInMs <= 0L || playheadMs <= rangeStartMs) return playheadMs
        if (points.any { playheadMs >= it.startMs && playheadMs < it.endMs }) return playheadMs
        val previousEnd = points.filter { it.endMs <= playheadMs }.maxOfOrNull { it.endMs.toLong() } ?: rangeStartMs
        return (playheadMs - leadInMs).coerceAtLeast(maxOf(rangeStartMs, previousEnd))
    }

    /**
     * The end of the pending point when the user presses an end key at [playheadMs]: [tailMs] after the playhead.
     * The end does not go after [rangeEndMs] (the end of the video or of the trim, or null when it is not known), and not
     * after the start of the next point that starts at or after the playhead.
     */
    fun end(playheadMs: Long, tailMs: Long, points: List<PointV1>, rangeEndMs: Long? = null): Long {
        if (tailMs <= 0L) return playheadMs
        val nextStart = points.filter { it.startMs >= playheadMs }.minOfOrNull { it.startMs.toLong() }
        var end = playheadMs + tailMs
        if (nextStart != null) end = minOf(end, nextStart)
        if (rangeEndMs != null) end = minOf(end, rangeEndMs)
        return end.coerceAtLeast(playheadMs)
    }
}
