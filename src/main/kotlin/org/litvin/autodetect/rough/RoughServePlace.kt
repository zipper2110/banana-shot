package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.hypot

/**
 * The place rule of the deep search (the user, 2026-12-26): a toss is a serve only when the player with the toss stands
 * where a server can stand. Singles only. The feet (the ankles) from [FROM_S] before the toss to the toss, on the court
 * lines: behind the baseline or up to [NEAR_INSIDE_M] / [FAR_INSIDE_M] inside it, and up to [WIDE_M] outside the singles
 * sideline. No limit behind the baseline. After the toss a server steps into the court, so these pictures do not count.
 *
 * The rule only says "outside" when it is sure. The court is the one of the picture of the toss ([withScan]). With no
 * clear court there, the toss stays when no clip near it has a trusted court, when the camera moved between the clip
 * before and the clip after it, or when one of these 2 courts has the player in the serve place ([around]). It always
 * stays when the feet are not visible. When most tosses of a match are outside, the courts are not right ([doubtful]).
 * The court can be wrong, so the search drops a toss only when the servers of the sure clips agree ([RoughServeMap.outside], 2026-12-27).
 *
 * Checked at 169 serves that the user marked in 4 singles matches (one more has no visible feet; 2026-12-26): on the
 * better of the 2 courts the server is always behind the baseline and at most 3.1 m from the middle. On the other court
 * a far server was up to 2.3 m inside it (a camera move of 20 px), so one clip court alone does not judge a far player.
 * The scans of 137 of these serves (2026-12-27; not the match with that move, its video was not there) were all trusted;
 * no server was outside at the 126 with visible feet.
 */
internal object RoughServePlace {
    /**
     * The feet can be this much (m) inside the baseline. The far court is less exact, so it has a wider limit: from a low
     * camera, with the net in front of the far baseline, a clear court was up to 2.0 m wrong (66 marked pictures, 2026-12-27).
     */
    const val NEAR_INSIDE_M = 1.5
    const val FAR_INSIDE_M = 3.0

    /** The feet can be this much (m) outside the singles sideline. */
    const val WIDE_M = 1.0

    /** A far player farther than this (m) from the net is behind the baseline, but the place is not exact: not outside. */
    const val FAR_SURE_M = 20.0

    /** The pictures of the feet start this long before the toss (s). */
    const val FROM_S = 1.0

    /** An ankle counts with this score or more. */
    const val ANKLE_CONF = 0.3f

    /** Fewer pictures with visible feet than this: not sure. */
    const val MIN_PICTURES = 2

    /** An ankle nearer than this (px) to the bottom of the picture is not visible: the player is cut off there. */
    const val BOTTOM_PX = 8

    /** The camera moved when a corner of the 2 courts moves more than this (px of a picture 1920 px wide). */
    const val MOVED_PX = 30.0

    /** With a clip on one side only: its court counts up to this long from the toss (s), and only for the near player. */
    const val ONE_SIDE_S = 120.0

    /** The place rule is not used when at least this many tosses, and more than half of them, are outside. */
    const val DOUBTFUL_TOSSES = 6

    private const val SINGLES_HALF_W = 8.23 / 2
    private const val LEFT_ANKLE = 15
    private const val RIGHT_ANKLE = 16

    /** A trusted court of a clip: the clip start (timeline s) and the 4 service-line corners ([CourtDetect.COURT4] order, px). */
    class CourtAt(val t: Double, val corners: DoubleArray)

    /** The court of the clip nearest in time to [t]; null: no trusted court. */
    fun nearest(courts: List<CourtAt>, t: Double): DoubleArray? = courts.minByOrNull { abs(it.t - t) }?.corners

    /**
     * The courts that must agree about a toss at [t]: that of the last clip before it and that of the first clip after
     * it. Empty when they differ (the camera moved). With one court only, nothing shows a move of the camera: empty for
     * the far player ([near] false; a few pixels are metres there), or when it is more than [ONE_SIDE_S] away. [w]: the
     * picture width.
     */
    fun around(courts: List<CourtAt>, t: Double, near: Boolean, w: Int): List<DoubleArray> {
        val both = listOfNotNull(courts.filter { it.t <= t }.maxByOrNull { it.t }, courts.filter { it.t > t }.minByOrNull { it.t })
        return when {
            both.size == 1 && (!near || abs(both[0].t - t) > ONE_SIDE_S) -> emptyList()
            both.size == 2 && moved(both[0].corners, both[1].corners) > MOVED_PX * w / 1920.0 -> emptyList()
            else -> both.map { it.corners }
        }
    }

    /**
     * The courts that must agree about a toss at [t] when the court of its own picture is known ([scan], [CourtTrack.scan];
     * the user, 2026-12-27). A clear scan near the court of the clip before or after it (at most [MOVED_PX]) is the only
     * court: it shows the camera at the moment of the toss, so it also judges when the camera moved between the 2 clips, or
     * with a clip on one side only. A scan far from both, or one that is not [CourtTrack.Scan.clear], can be a wrong fit: it
     * does not decide alone, the courts of [around] must agree with it. No scan (null): [around].
     */
    fun withScan(courts: List<CourtAt>, t: Double, near: Boolean, w: Int, scan: CourtTrack.Scan?): List<DoubleArray> {
        val around = around(courts, t, near, w)
        if (scan == null) return around
        val clips = listOfNotNull(courts.filter { it.t <= t }.maxByOrNull { it.t }, courts.filter { it.t > t }.minByOrNull { it.t })
        return when {
            scan.clear && clips.any { moved(it.corners, scan.corners) <= MOVED_PX * w / 1920.0 } -> listOf(scan.corners)
            around.isEmpty() -> emptyList()
            else -> around + scan.corners
        }
    }

    /** The largest move of a corner between 2 courts (px). */
    private fun moved(a: DoubleArray, b: DoubleArray): Double = (0 until 4).maxOf { hypot(a[2 * it] - b[2 * it], a[2 * it + 1] - b[2 * it + 1]) }

    /** The place of the feet in the picture (px): the middle of the visible ankles; null: no visible ankle. [h]: the picture height. */
    fun feet(p: RoughPose.Person, h: Int): DoubleArray? {
        val seen = listOf(LEFT_ANKLE, RIGHT_ANKLE).filter { p.kp[3 * it + 2] >= ANKLE_CONF && p.kp[3 * it + 1] < h - BOTTOM_PX }
        if (seen.isEmpty()) return null
        return doubleArrayOf(seen.map { p.kp[3 * it].toDouble() }.average(), seen.map { p.kp[3 * it + 1].toDouble() }.average())
    }

    /**
     * True when the player of the toss surely does not stand where a server can stand: outside on each of [courts]
     * ([around]). [pics]: the pictures of the close look (seconds of the file); [near]: the end of the toss; [toss]: its
     * time in the file; [h]: the picture height. A near player whose box touches the bottom of the picture can be cut off,
     * and the pose model then puts the ankles too high: these pictures do not count.
     */
    fun outside(pics: List<RoughServeDense.Pic>, near: Boolean, toss: Double, h: Int, courts: List<DoubleArray>): Boolean {
        val feet = feetBefore(pics, near, toss, h)
        if (courts.isEmpty() || feet.size < MIN_PICTURES) return false
        return courts.all { c ->
            val m = RoughServeStage.courtMap(c)
            val at = feet.map { m(it[0], it[1]) }
            outside(near, RoughServe.median(at.map { it[0] }), RoughServe.median(at.map { it[1] }))
        }
    }

    /** The visible feet (px) of the player of the toss in the pictures of [FROM_S] before it (see [outside]). */
    fun feetBefore(pics: List<RoughServeDense.Pic>, near: Boolean, toss: Double, h: Int): List<DoubleArray> =
        pics.filter { it.t >= toss - FROM_S - 1e-6 && it.t <= toss + 1e-6 }
            .mapNotNull { pic -> (if (near) pic.near?.takeIf { it.y2 < h - BOTTOM_PX } else pic.far)?.let { feet(it, h) } }

    /** [outside] for the court point ([x], [y]) in m (y < 0 is the near half). */
    fun outside(near: Boolean, x: Double, y: Double): Boolean {
        // no near player in the picture: a large far player can be in the near slot, so the half decides the limits
        val nearHalf = near && y < 0
        // near the horizon of the court plane a few pixels are many metres (x too), and over it the map gives y < 0
        if (!nearHalf && y !in 0.0..FAR_SURE_M) return false
        val inside = RoughServe.DOUBLES_HALF_L - abs(y)
        return inside > (if (nearHalf) NEAR_INSIDE_M else FAR_INSIDE_M) || abs(x) > SINGLES_HALF_W + WIDE_M
    }

    /**
     * True when the courts of a match are not right: at least [DOUBTFUL_TOSSES] tosses, and more than half of [outside]
     * (one value for each toss that the search found) are outside. Each clip starts its court from the court of the clip
     * before it, so all courts of a match can have the same error.
     */
    fun doubtful(outside: List<Boolean>): Boolean = outside.count { it } >= DOUBTFUL_TOSSES && outside.count { it } * 2 > outside.size
}
