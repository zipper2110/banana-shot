package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.hypot

/**
 * The place rule of the deep search (the user, 2026-12-26): a toss is a serve only when the player with the toss stands
 * where a server can stand. Singles only. The feet (the ankles) from [FROM_S] before the toss to the toss, on the court
 * lines: behind the baseline or up to [NEAR_INSIDE_M] / [FAR_INSIDE_M] inside it, and up to [WIDE_M] outside the singles
 * sideline. No limit behind the baseline. After the toss a server steps into the court, so these pictures do not count.
 *
 * The rule only says "outside" when it is sure. The toss stays when the feet are not visible, when there is no trusted
 * court near it, or when the camera moved between the clip before and the clip after it.
 *
 * The limits have a wide reserve: at 169 serves that the user marked in 4 singles matches (one more has no visible
 * feet) the server is 0.04 m or more behind the baseline and at most 3.1 m from the middle (2026-12-26).
 */
internal object RoughServePlace {
    /** The feet can be this much (m) inside the baseline. The far court is less exact, so it has a wider limit. */
    const val NEAR_INSIDE_M = 1.5
    const val FAR_INSIDE_M = 2.0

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

    /** With a clip on one side only: its court counts up to this long from the toss (s). */
    const val ONE_SIDE_S = 120.0

    private const val SINGLES_HALF_W = 8.23 / 2
    private const val LEFT_ANKLE = 15
    private const val RIGHT_ANKLE = 16

    /** A trusted court of a clip: the clip start (timeline s) and the 4 service-line corners ([CourtDetect.COURT4] order, px). */
    class CourtAt(val t: Double, val corners: DoubleArray)

    /** The court of the clip nearest in time to [t]; null: no trusted court. */
    fun nearest(courts: List<CourtAt>, t: Double): DoubleArray? = courts.minByOrNull { abs(it.t - t) }?.corners

    /**
     * The courts that must agree about a toss at [t]: that of the last clip before it and that of the first clip after
     * it. Empty when they differ (the camera moved), or when the only one is more than [ONE_SIDE_S] away. [w]: the
     * picture width.
     */
    fun around(courts: List<CourtAt>, t: Double, w: Int): List<DoubleArray> {
        val both = listOfNotNull(courts.filter { it.t <= t }.maxByOrNull { it.t }, courts.filter { it.t > t }.minByOrNull { it.t })
        return when {
            both.size == 1 && abs(both[0].t - t) > ONE_SIDE_S -> emptyList()
            both.size == 2 && moved(both[0].corners, both[1].corners) > MOVED_PX * w / 1920.0 -> emptyList()
            else -> both.map { it.corners }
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
     * time in the file; [h]: the picture height.
     */
    fun outside(pics: List<RoughServeDense.Pic>, near: Boolean, toss: Double, h: Int, courts: List<DoubleArray>): Boolean {
        val feet = pics.filter { it.t >= toss - FROM_S - 1e-6 && it.t <= toss + 1e-6 }
            .mapNotNull { pic -> (if (near) pic.near else pic.far)?.let { feet(it, h) } }
        if (courts.isEmpty() || feet.size < MIN_PICTURES) return false
        return courts.all { c ->
            val m = RoughServeStage.courtMap(c)
            val at = feet.map { m(it[0], it[1]) }
            outside(near, RoughServe.median(at.map { it[0] }), RoughServe.median(at.map { it[1] }))
        }
    }

    /** [outside] for the court point ([x], [y]) in m (y < 0 is the near half). */
    fun outside(near: Boolean, x: Double, y: Double): Boolean {
        // near the horizon of the court plane a few pixels are many metres (x too), and over it the map gives y < 0
        if (!near && y !in 0.0..FAR_SURE_M) return false
        val inside = RoughServe.DOUBLES_HALF_L - if (near) -y else y
        return inside > (if (near) NEAR_INSIDE_M else FAR_INSIDE_M) || abs(x) > SINGLES_HALF_W + WIDE_M
    }
}
