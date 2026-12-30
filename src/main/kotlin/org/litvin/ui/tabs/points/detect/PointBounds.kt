package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectedRally
import org.litvin.ui.tabs.points.ui.ScorePlayers

/**
 * The bounds of a point decide which shots count (the user, 2026-12-30): "when I move the point boundaries, the shots
 * outside the point should be not considered for the point ... and should not be displayed anywhere". The timeline
 * marks, the court image and the ball on the video take the shots and the ball of the point from here, with the bounds
 * that the point has now (also during a drag of a bound).
 *
 * In the detected clip, the shots after the shot that decides ([org.litvin.autodetect.ShotChain.last]) do not count for
 * the winner (S5, 2026-12-30): the court image and its text do not show them ([shots]), and the marks under the bar show
 * them dimmed ([notCounting]; the manager, 2026-12-30: a user who makes a point longer sees each known hit inside the
 * bounds). A new judge of the point (ClipJudge) gives a new decided shot.
 *
 * The shots come from the shot chain of the detected rally ([DetectedRally.chain]). The chain can have shots after the
 * end of the detected clip: when the user makes the point longer, these shots are shots of the point. The bounce of
 * the last shot inside the point counts also after the end (the user: "for the bounce we might still track it beyond
 * the point end for the scoring purpose. No shots though"). The display shows nothing outside the bounds, also not this
 * bounce (the manager, 2026-12-30): the shot keeps its outcome text, but it has no end time and no end place.
 */
internal object PointBounds {
    /**
     * The shots of [rally] with the hit from [startMs] to [endMs] (the bounds of the point now), numbered from 1. A shot
     * with its end (bounce, net, out) after [endMs] keeps its outcome text, but not the time and the place of the end.
     * [judged]: [rally] has the new outcome of these bounds (ClipJudge), so no shot after its shot that decides shows. [near] is the player (1 or 2) at the near end, or null.
     */
    fun shots(rally: DetectedRally, near: Int?, players: ScorePlayers, startMs: Long, endMs: Long, judged: Boolean = false): List<ShotView> =
        split(rally, near, players, startMs, endMs, judged).first

    /**
     * The shots of [rally] with the hit from [startMs] to [endMs] that do not count for the winner: the shots after the
     * shot that decides. They are not numbered.
     */
    fun notCounting(rally: DetectedRally, near: Int?, players: ScorePlayers, startMs: Long, endMs: Long, judged: Boolean = false): List<ShotView> =
        split(rally, near, players, startMs, endMs, judged).second

    private fun split(rally: DetectedRally, near: Int?, players: ScorePlayers, startMs: Long, endMs: Long, judged: Boolean): Pair<List<ShotView>, List<ShotView>> {
        // The end of the point is the end of the rally: a shot inside the bounds is a shot of the point (not "after").
        val all = ShotViews.of(rally.copy(end = endMs / 1000.0), near, players)
        // S5 (2026-12-30): in the detected clip, the shots after the shot that decides are ball handling. A shot after the
        // end of the clip counts when the user made the point longer, until the new outcome of the longer point comes
        // ([judged]): its shot that decides is then the end, also in the added part.
        val last = rally.chain?.last
        val clipEndMs = Math.round(rally.end * 1000)
        fun handling(i: Int, shot: ShotView) = last != null && i > last && (judged || shot.startMs <= clipEndMs)
        val inBounds = all.withIndex().filter { inside(it.value.startMs, startMs, endMs) }
        val (counting, rest) = inBounds.partition { !handling(it.index, it.value) }
        return counting.map { it.value }.mapIndexed { index, shot -> clamp(shot, endMs).copy(number = index + 1) } to
            rest.map { clamp(it.value, endMs).copy(number = 0) }
    }

    private fun clamp(shot: ShotView, endMs: Long): ShotView {
        val endAfter = shot.endMs != null && shot.endMs > endMs
        return shot.copy(
            untilMs = minOf(shot.untilMs, endMs).coerceAtLeast(shot.startMs),
            trackedMs = minOf(shot.trackedMs, endMs).coerceAtLeast(shot.startMs),
            endMs = if (endAfter) null else shot.endMs,
            court = if (endAfter) null else shot.court,
            afterPoint = false,
        )
    }

    /** True when the video time [ms] is inside the bounds [startMs] to [endMs] of the point. */
    fun inside(ms: Long, startMs: Long, endMs: Long): Boolean = ms in startMs..endMs

    /** True when the video time [seconds] is inside [bounds] (null: no bounds, all times count). */
    fun inside(seconds: Double, bounds: LongRange?): Boolean = bounds == null || (seconds * 1000).toLong() in bounds
}
