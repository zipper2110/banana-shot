package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.hypot

/**
 * The serve map (the idea of the user, 2026-12-27): the feet of the servers of the sure clips form a line at each end of the
 * picture. It uses no court, so a wrong court cannot change it. Singles only. The deep search uses it for 2 things:
 * - a guard for the place rule ([outside]): a court alone can drop no toss;
 * - the choice of the far player ([farDistance]).
 *
 * Unit: the height of the player (the median box height of the servers of the map), so the limits fit each camera.
 * The limits and the tests: docs/auto-analysis/wrong-court-2026-12-27.md on the branch auto-detect (the lab code is guardtwo.py and
 * NoHarmReplay.kt). On 126 marked serves with visible feet no server was outside, for each of 55 wrong courts.
 */
object RoughServeMap {
    /** A server this near (s) to the time of the question does not count: it can be the same serve. */
    const val SAME_SERVE_S = 15.0

    /** [outside]: at most this many servers on each side of the toss (the nearest in time: the camera can move) ... */
    const val SIDE_SERVERS = 5

    /** ... and a side with fewer than this is absent ... */
    const val MIN_SIDE = 3

    /** ... With one side only, or for the far player: at least this many servers. */
    const val MIN_SERVERS = 5

    /** [farDistance]: at most this many servers (the nearest in time). */
    const val FAR_SERVERS = 9

    /** Outside: the feet are more than this from the line toward the net (heights); more when the servers are not on one line ([SPREADS]) ... */
    const val MIN_LIMIT = 0.2

    /** ... but servers that need more than this (heights) form no line: nothing is outside. */
    const val MAX_LIMIT = 0.6

    /** The limit is this many times the robust spread of the servers from their line. */
    const val SPREADS = 6.0

    /** Outside: the feet are more than this (heights) to the side of the servers. */
    const val WIDE = 2.0

    /** The largest slope of the line. */
    private const val MAX_SLOPE = 0.1

    /** From the median distance to the standard deviation. */
    private const val MAD = 1.4826

    /** The server of a sure clip: the clip start [t] (timeline s), the end, the feet ([x], [y]), the box [bottom] and the box [height] (px). */
    data class Server(val t: Double, val near: Boolean, val x: Double, val y: Double, val bottom: Double, val height: Double)

    /**
     * The server of a clip that starts at [t] with the read [serve] ([RoughServe.singles]) of the pictures [frames]: the feet from 1 s
     * before the highest arm to it. Null: the read is not sure, or no feet are visible. [w], [h]: the picture size.
     */
    internal fun server(t: Double, serve: RoughServe.Serve, frames: List<RoughServe.Frame>, w: Int, h: Int): Server? {
        val near = serve.near?.takeIf { serve.sure } ?: return null
        val seen = frames.sortedBy { it.ds }.mapNotNull { f -> RoughServe.nearFar(f.people, w, h).let { if (near) it.first else it.second }?.let { f.ds to it } }
        val top = seen.maxByOrNull { (_, p) -> RoughServe.wristUp(p).takeIf { it.isFinite() } ?: -9.0 }?.first ?: return null
        val at = seen.filter { (ds, p) -> ds in top - 1..top && !(near && p.y2 >= h - RoughServePlace.BOTTOM_PX) }
            .mapNotNull { (_, p) -> RoughServePlace.feet(p, h)?.let { p to it } }
        if (at.isEmpty()) return null
        fun mid(v: (Pair<RoughPose.Person, DoubleArray>) -> Double) = RoughServe.median(at.map(v))
        return Server(t, near, mid { it.second[0] }, mid { it.second[1] }, mid { it.first.y2.toDouble() }, at.minOf { it.first.height.toDouble() })
    }

    /** The line of [servers] of one end, through the points (x, [y]). */
    private class Line(servers: List<Server>, private val near: Boolean, y: (Server) -> Double) {
        private val unit = RoughServe.median(servers.map { it.height })
        private val xs = servers.map { it.x }.sorted()
        private val left = part(0.1)
        private val right = part(0.9)

        /** The median slope of the pairs that are not near each other; 0 when all servers stand near each other. */
        private val slope = if (right - left < 2 * unit) 0.0 else servers.indices
            .flatMap { i -> (0 until i).map { servers[i] to servers[it] } }.filter { (a, b) -> abs(a.x - b.x) > 0.5 * unit }
            .map { (a, b) -> (y(a) - y(b)) / (a.x - b.x) }
            .let { if (it.isEmpty()) 0.0 else RoughServe.median(it).coerceIn(-MAX_SLOPE, MAX_SLOPE) }
        private val base = RoughServe.median(servers.map { y(it) - slope * it.x })
        private val limit = maxOf(MIN_LIMIT, SPREADS * MAD * RoughServe.median(servers.map { abs(y(it) - slope * it.x - base) }) / unit)

        /** The place of the part [f] of the servers from the left (px; linear between 2 servers). */
        private fun part(f: Double): Double {
            val i = f * (xs.size - 1)
            val j = i.toInt()
            return xs[j] + (xs[minOf(j + 1, xs.size - 1)] - xs[j]) * (i - j)
        }

        /** How far ([x], [y]) is from the line toward the net (heights; less than 0: behind the line). */
        fun inside(x: Double, y: Double): Double = (base + slope * x - y).let { if (near) it else -it } / unit

        /** How far [x] is to the side of the servers (heights). */
        fun side(x: Double): Double = maxOf(0.0, left - x, x - right) / unit

        fun outside(x: Double, y: Double): Boolean = limit <= MAX_LIMIT && (inside(x, y) > limit || side(x) > WIDE)
    }

    /** The [servers] of one end that can judge the time [t], the nearest in time first. */
    private fun around(servers: List<Server>, t: Double, near: Boolean): List<Server> =
        servers.filter { it.near == near && abs(it.t - t) > SAME_SERVE_S }.sortedBy { abs(it.t - t) }

    /**
     * The place rule of the search: true when the player of a toss at [t] (timeline s) surely does not stand where a server can
     * stand. All of these must say so: the servers before the toss, the servers after it, and the [court] ([RoughServePlace]; it
     * is asked last, because it can need a scan of the picture). So a wrong court alone, or a move of the camera on one side of
     * the toss, drops no toss. A side with fewer than [MIN_SIDE] servers has no vote; then the other side needs [MIN_SERVERS].
     * Too few servers: not outside. [feet]: the feet of the player before the toss ([RoughServePlace.feetBefore]); [servers]:
     * those of the file of the toss.
     */
    internal fun outside(servers: List<Server>, t: Double, near: Boolean, feet: List<DoubleArray>, court: () -> Boolean): Boolean {
        if (feet.size < RoughServePlace.MIN_PICTURES) return false
        val sides = around(servers, t, near).partition { it.t < t }.toList().map { it.take(SIDE_SERVERS) }.filter { it.size >= MIN_SIDE }
        if (sides.isEmpty() || (sides.size == 1 && sides[0].size < MIN_SERVERS)) return false
        val x = RoughServe.median(feet.map { it[0] })
        val y = RoughServe.median(feet.map { it[1] })
        return sides.all { Line(it, near) { s -> s.y }.outside(x, y) } && court()
    }

    /**
     * The far player of the search at the time [t]: the distance of a person (the middle and the bottom of the box, px) to the far
     * servers, for [RoughServe.nearFar]. Null: fewer than [MIN_SERVERS] far servers, so the rule of the middle.
     */
    internal fun farDistance(servers: List<Server>, t: Double): ((Double, Double) -> Double)? {
        val line = around(servers, t, false).take(FAR_SERVERS).takeIf { it.size >= MIN_SERVERS }?.let { Line(it, false) { s -> s.bottom } } ?: return null
        // 1 px along the length of the court is more metres than 1 px to the side
        return { x, y -> hypot(line.side(x), 3 * line.inside(x, y)) }
    }
}
