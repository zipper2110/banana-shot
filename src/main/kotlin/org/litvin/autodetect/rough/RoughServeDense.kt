package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * E496 part 2, the second serve pass (S5, gap program "serve coverage", 2026-12-21): for a row with no sure serve of the
 * 3-picture read ([RoughServe.singles], [RoughServe.doubles]), the people at [RATE] pictures each second in
 * [FROM_S]..[TO_S] s around the row start, then the toss by the hysteresis rule ([toss]), the end and the side.
 * - The people ("crop" of the lab, ServeDenseLabMain): the full detector only on one anchor picture each second
 *   ([anchors]), there the near and the far player of [RoughServe.nearFar]; on each picture the pose only on the 2 player
 *   boxes, linear between the anchors and [GROW] larger ([boxAt]).
 * - Singles: the side by the diagonal rule (median of near x - far x up to the toss, [RoughServe.SIDE_DX]).
 * - Doubles: the side from the court x of the server box up to the toss ([RoughServe.SIDE_X], the E470 court rule).
 *   The players are those of [RoughServe.nearFar], as in the lab: the far player can be the far net player and not
 *   the server (lab gap m1001 #132).
 * Lab (ws/s5/a_cov, dense.py and labeval.py, rule "hystrun2"): rows with no 3-picture read, lab singles 30 of 34 read
 * (1 end wrong, 0 sides wrong), m1220 51 of 52 (the wrong ones only on unsure or wrong truth); lab doubles gap tosses
 * 6 of 6 sides right with the court rule. Cost about 25 s for each row with one reader thread (decode 11.7 s, detector
 * 6.7 s, pose 6.8 s; m1220 about 37 such rows in an hour of video).
 */
object RoughServeDense {
    /** The pictures each second (the lab: 10/s gives 51 of 52 reads on m1220, 5/s 48, 4/s 47). */
    const val RATE = 10.0
    /** The window around the row start (s). */
    const val FROM_S = -2.0
    const val TO_S = 5.0
    /** The hysteresis of the toss: an episode starts at a wrist of [ON], it stays while the wrist is at least [OFF]. */
    const val ON = 0.7
    const val OFF = 0.2
    /** An episode needs at least this many pictures ("hystrun2"). */
    const val MIN_PICTURES = 2
    /** Two ends with an episode start within this time (s): not known. */
    const val BOTH_S = 0.5
    /** The player box of a picture between the anchors is this much larger (the lab pose_dense.py). */
    const val GROW = 0.30
    /** Two arms ([twoArms]): each arm reaches this height (torso lengths above the shoulders) ... */
    const val ARM = 0.3
    /** ... within this time of the other arm (s; the user, 2026-12-25: players have different serve styles) ... */
    const val ARMS_S = 1.0
    /** ... the higher arm reaches this height ... */
    const val HIGH_ARM = 0.5
    /** ... and the event is not longer than this (s). */
    const val ARMS_MAX_S = 2.5
    /** Two pairs of raised arms less than this apart (s) are one event. */
    const val ARMS_JOIN_S = 0.35
    /** Doubles: the server x of an earlier picture counts within this distance (m) of its x at the toss. */
    const val SAME_SERVER_M = 1.2

    /** One picture: [t] = seconds from the row start; the near and the far player (null: none). */
    class Pic(val t: Double, val near: RoughPose.Person?, val far: RoughPose.Person?)

    /** The toss: the server end, the time of the highest wrist of the episode (seconds from the row start). */
    data class Toss(val near: Boolean, val t: Double)

    /** One point of the series: the near and the far wrist ([RoughServe.wristUp], NaN: not counted) and the arms of both ([RoughServe.arms]). */
    private class Up(val t: Double, val near: Double, val far: Double, val nearArms: Pair<Double, Double>, val farArms: Pair<Double, Double>)

    private val NO_ARMS = Double.NaN to Double.NaN

    /** The wrists of [pics]; the far wrist only near the median far player and from [RoughServe.FAR_MIN_PX] (as singles). */
    private fun series(pics: List<Pic>): List<Up> {
        val far = pics.mapNotNull { it.far }
        val fx = if (far.isEmpty()) 0.0 else RoughServe.median(far.map { it.cx.toDouble() })
        return pics.map { p ->
            val nu = p.near?.let { RoughServe.wristUp(it) } ?: Double.NaN
            val f = p.far?.takeIf { abs(it.cx - fx) <= RoughServe.FAR_TRACK_PX && it.height >= RoughServe.FAR_MIN_PX }
            Up(p.t, nu, f?.let { RoughServe.wristUp(it) } ?: Double.NaN, p.near?.let { RoughServe.arms(it) } ?: NO_ARMS, f?.let { RoughServe.arms(it) } ?: NO_ARMS)
        }
    }

    /**
     * The toss ("hystrun2" of the lab): for each end the episodes (from a wrist of [ON], while it stays at least [OFF],
     * at least [MIN_PICTURES] pictures); the first episode gives the end and the time of its highest wrist; null when
     * there is no episode, or when the other end has an episode that starts within [BOTH_S].
     */
    fun toss(pics: List<Pic>): Toss? {
        val eps = episodes(pics)
        val first = eps.minByOrNull { it.start } ?: return null
        if (eps.any { it.near != first.near && abs(it.start - first.start) < BOTH_S }) return null
        return Toss(first.near, first.peak)
    }

    /**
     * All tosses of [pics] (the lab of the quick look, S5 2026-12-26): each episode of [toss] in time order, except an
     * episode with an episode of the other end that starts within [BOTH_S]. The first one is [toss] (when [toss] has one).
     */
    fun tosses(pics: List<Pic>): List<Toss> = kept(pics).map { Toss(it.near, it.peak) }

    /**
     * All serves of [pics] (the lab): each toss of [tosses] with the serve of [rule] ([singles] or [doubles]) on the
     * pictures after the end of the episode of the toss before (the first toss: all pictures). The server end is that of
     * the toss; the side only when [rule] gives the same end.
     */
    fun serves(pics: List<Pic>, rule: (List<Pic>) -> RoughServe.Serve): List<Pair<Toss, RoughServe.Serve>> {
        val sorted = pics.sortedBy { it.t }
        val eps = kept(sorted)
        return eps.mapIndexed { i, e ->
            val sub = if (i == 0) sorted else sorted.filter { it.t > eps[i - 1].end + 1e-6 }
            val s = rule(sub)
            Toss(e.near, e.peak) to RoughServe.Serve(e.near, if (s.near == e.near) s.side else null, if (s.near == e.near) s.spotX else null)
        }
    }

    private class Ep(val start: Double, val near: Boolean, val peak: Double, val end: Double)

    /** The episodes of [tosses]: in time order, none with an episode of the other end that starts within [BOTH_S]. */
    private fun kept(pics: List<Pic>): List<Ep> = clear(episodes(pics).sortedBy { it.start })

    /** [eps] with no episode of the other end that starts within [BOTH_S]. */
    private fun clear(eps: List<Ep>): List<Ep> = eps.filter { e -> eps.none { it.near != e.near && abs(it.start - e.start) < BOTH_S } }

    /**
     * The two-arm events of [pics] in time order (the user, 2026-12-27). In a serve one arm throws the ball and the other
     * one hits it, so both arms go up, together or one shortly after the other. An event: each arm reaches [ARM], at most
     * [ARMS_S] apart; the higher arm reaches [HIGH_ARM]; not longer than [ARMS_MAX_S]. It also finds a serve whose arm stays
     * under [ON] in the pictures (a far server is small). As [toss], empty when the other end has an event within [BOTH_S] of the first one. The time is that
     * of the highest wrist. The limits were made on one match (Vika) before the check on 3 others.
     */
    fun twoArms(pics: List<Pic>): List<Toss> {
        val s = series(pics.sortedBy { it.t })
        val eps = ArrayList<Ep>()
        for (near in listOf(true, false)) {
            fun arms(u: Up) = if (near) u.nearArms else u.farArms
            fun high(u: Up) = if (near) u.near else u.far
            val left = s.filter { arms(it).first >= ARM }
            val right = s.filter { arms(it).second >= ARM }
            val spans = ArrayList<DoubleArray>()
            for ((a, b) in left.flatMap { l -> right.filter { abs(it.t - l.t) <= ARMS_S + 1e-6 }.map { minOf(l.t, it.t) to maxOf(l.t, it.t) } }
                .sortedWith(compareBy({ it.first }, { it.second }))) {
                val last = spans.lastOrNull()
                if (last != null && a <= last[1] + ARMS_JOIN_S) last[1] = maxOf(last[1], b) else spans.add(doubleArrayOf(a, b))
            }
            for ((a, b) in spans) {
                if (b - a > ARMS_MAX_S) continue
                val top = s.filter { it.t in a..b && !high(it).isNaN() }.maxByOrNull { high(it) } ?: continue
                if (high(top) >= HIGH_ARM) eps.add(Ep(a, near, top.t, b))
            }
        }
        val sorted = eps.sortedBy { it.start }
        val clear = clear(sorted)
        return if (sorted.firstOrNull() !== clear.firstOrNull()) emptyList() else clear.map { Toss(it.near, it.peak) }
    }

    /** The episodes of each end (see [toss]). */
    private fun episodes(pics: List<Pic>): List<Ep> {
        val s = series(pics.sortedBy { it.t })
        val eps = ArrayList<Ep>()
        for (near in listOf(true, false)) {
            fun v(u: Up) = if (near) u.near else u.far
            var on = -1
            for (i in 0..s.size) {
                val x = if (i < s.size) v(s[i]) else Double.NaN
                if (on < 0 && !x.isNaN() && x >= ON) on = i
                else if (on >= 0 && !(!x.isNaN() && x >= OFF)) {
                    val seg = s.subList(on, i)
                    if (seg.size >= MIN_PICTURES) eps.add(Ep(seg[0].t, near, seg.maxBy { v(it) }.t, seg.last().t))
                    on = -1
                }
            }
        }
        return eps
    }

    /** Singles: the toss, then the side by the diagonal rule over the pictures up to the toss. */
    fun singles(pics: List<Pic>, at: Toss? = toss(pics)): RoughServe.Serve {
        val toss = at ?: return RoughServe.Serve(null, null)
        val dx = pics.filter { it.t <= toss.t + 1e-6 && it.near != null && it.far != null }.map { (it.near!!.cx - it.far!!.cx).toDouble() }
        if (dx.isEmpty()) return RoughServe.Serve(toss.near, null)
        val d = RoughServe.median(dx)
        return RoughServe.Serve(toss.near, if (abs(d) < RoughServe.SIDE_DX) null else if (d > 0) "deuce" else "ad")
    }

    /**
     * Doubles: the toss, then the side from the court x ([toCourt]: pixels to court m) of the server box (the box of the
     * toss end) at the picture nearest the toss and in the pictures before it (within [SAME_SERVER_M]); the median at
     * least [RoughServe.SIDE_X] from the center line; deuce when the server is near and right, or far and left.
     */
    fun doubles(pics: List<Pic>, toCourt: (Double, Double) -> DoubleArray, server: Toss? = toss(pics)): RoughServe.Serve {
        val toss = server ?: return RoughServe.Serve(null, null)
        val at = pics.filter { it.t <= toss.t + 1e-6 }.mapNotNull { p ->
            (if (toss.near) p.near else p.far)?.let { b -> p.t to toCourt(b.cx.toDouble(), b.y2.toDouble())[0] }
        }
        if (at.isEmpty()) return RoughServe.Serve(toss.near, null)
        val x0 = at.minBy { abs(it.first - toss.t) }.second
        val x = RoughServe.median(at.map { it.second }.filter { abs(it - x0) < SAME_SERVER_M })
        val side = if (abs(x) < RoughServe.SIDE_X) null else if (toss.near == (x > 0)) "deuce" else "ad"
        return RoughServe.Serve(toss.near, side, x)
    }

    /**
     * The picture times of the window of a row that starts at [a] (seconds of the file): of the frame times [frames]
     * (sorted) in [a] + [FROM_S]..[a] + [TO_S], the one nearest to each step of 1 / [RATE]; no time twice.
     */
    fun times(frames: DoubleArray, a: Double): DoubleArray {
        val w0 = a + FROM_S
        val w1 = a + TO_S
        val inWin = frames.filter { it >= w0 && it <= w1 }
        if (inWin.isEmpty()) return DoubleArray(0)
        val out = LinkedHashSet<Double>()
        val steps = ((w1 - w0) * RATE + 1e-9).toLong()
        for (k in 0..steps) {
            val t = w0 + k / RATE
            out.add(inWin.minBy { abs(it - t) })
        }
        return out.toDoubleArray()
    }

    /** The anchor pictures of [times]: for each whole second, the picture nearest to it. */
    fun anchors(times: DoubleArray): List<Int> =
        times.indices.groupBy { times[it].roundToLong() }.values.map { g -> g.minBy { abs(times[it] - times[it].roundToLong()) } }.sorted()

    /**
     * The box (x1, y1, x2, y2) of a player at picture [i]: linear between the nearest anchors before and after it that
     * have the player ([found]: anchor index to the player), else the nearest anchor; [GROW] larger, inside the picture.
     */
    fun boxAt(i: Int, times: DoubleArray, found: Map<Int, RoughPose.Person>, w: Int, h: Int): FloatArray? {
        val ks = found.keys.sorted()
        if (ks.isEmpty()) return null
        val lo = ks.lastOrNull { it <= i } ?: ks.first()
        val hi = ks.firstOrNull { it >= i } ?: ks.last()
        val pl = found.getValue(lo)
        val ph = found.getValue(hi)
        val f = if (hi == lo) 0.0 else (times[i] - times[lo]) / (times[hi] - times[lo])
        fun mix(a: Float, b: Float) = (a + (b - a) * f).toFloat()
        val x1 = mix(pl.x1, ph.x1); val y1 = mix(pl.y1, ph.y1); val x2 = mix(pl.x2, ph.x2); val y2 = mix(pl.y2, ph.y2)
        val gx = (x2 - x1) * GROW.toFloat() / 2
        val gy = (y2 - y1) * GROW.toFloat() / 2
        return floatArrayOf(maxOf(0f, x1 - gx), maxOf(0f, y1 - gy), minOf(w - 1f, x2 + gx), minOf(h - 1f, y2 + gy))
    }
}
