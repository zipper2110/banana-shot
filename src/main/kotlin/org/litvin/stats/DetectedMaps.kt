package org.litvin.stats

import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.Outcome
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.Ratio

/** The points of the bounce map and the court positions map: all points, or the points of the serve or of the return. */
enum class MapFilter { ALL, ON_SERVE, ON_RETURN }

/**
 * A bounce of a rally shot, seen from the hitter (the build spec of S7: the same view for both players). [x] is the
 * distance from the left doubles side line of the hitter (0 to [Court.WIDTH]). [fromNet] is the distance from the net
 * to the baseline of the receiver; more than [Court.HALF] is behind that baseline.
 */
data class MapBounce(val x: Double, val fromNet: Double) {
    val long: Boolean get() = fromNet > Court.HALF
    val wide: Boolean get() = !long && (x < Court.SINGLES_LEFT || x > Court.SINGLES_RIGHT)
    val inCourt: Boolean get() = !long && !wide

    /** The distance from the baseline of the receiver, for a bounce in. */
    val depth: Double get() = Court.HALF - fromNet
}

/**
 * A place of a player in the own half, seen by the player who looks at the net. [x] is the distance from the left
 * doubles side line; [fromBaseline] is the distance from the own baseline (below 0: behind it).
 */
data class MapPlace(val x: Double, val fromBaseline: Double)

/** The tennis court in metres: one half, the singles side lines, and the service line. */
object Court {
    const val WIDTH = 10.97
    const val HALF = 11.885
    const val LENGTH = 2 * HALF
    const val SINGLES_LEFT = 1.37
    const val SINGLES_RIGHT = WIDTH - SINGLES_LEFT
    const val SERVICE_FROM_NET = 6.40
}

/** The bounces of the rally shots of one player. */
data class PlayerBounces(val bounces: List<MapBounce> = emptyList()) {
    val inCount: Int get() = bounces.count { it.inCourt }
    val long: Int get() = bounces.count { it.long }
    val wide: Int get() = bounces.count { it.wide }

    /** The bounces in that are in the last [DetectedStats.DEEP_METRES] m before the baseline. */
    val deep: Ratio get() = Ratio(bounces.count { it.inCourt && it.depth <= DetectedStats.DEEP_METRES }, inCount)

    /** The average distance of the bounces in from the baseline, or null without one. */
    val averageDepth: Double? get() = bounces.filter { it.inCourt }.takeIf { it.isNotEmpty() }?.map { it.depth }?.average()
}

/**
 * The first bounce of a serve, seen from the server: [x] from the left doubles side line, [fromNet] from the net to the
 * baseline of the receiver. [fault]: a serve fault (from the user or from the next serve).
 */
data class ServeDot(val x: Double, val fromNet: Double, val fault: Boolean)

/**
 * The serves of one player for the serve placement map. [dots]: the serves in with a place in their box, and the faults
 * with a place (not into the net). [inCount]: all serves in; [noPlace] of them have no place, or a place more than
 * [ServePlaces.TOLERANCE] m outside their box (a contradiction). The faults by kind: [net], [out] (long or wide) and
 * [unknown] (the detection does not know the kind).
 */
data class PlayerServes(
    val dots: List<ServeDot> = emptyList(),
    val inCount: Int = 0,
    val noPlace: Int = 0,
    val net: Int = 0,
    val out: Int = 0,
    val unknown: Int = 0,
) {
    val faults: Int get() = net + out + unknown

    /** All found serves: in and faults. */
    val total: Int get() = inCount + faults
}

/** The service boxes and the zone lines of the serve placement map, seen from the server. */
object ServePlaces {
    /** A serve in may have its place this far outside its box (the manager: 0.3 m). */
    const val TOLERANCE = 0.3

    /** The center service line. */
    const val CENTER = Court.WIDTH / 2

    /** The zone lines of stats_facts.py: |x - center| under 1.37 m = T, under 2.74 m = body, else wide. */
    const val T_LIMIT = 1.37
    const val BODY_LIMIT = 2.74

    /** True when [x], [fromNet] is in the box of [side] ("deuce": the left box, "ad": the right box), with [tolerance]. */
    fun inBox(x: Double, fromNet: Double, side: String, tolerance: Double = TOLERANCE): Boolean {
        val (left, right) = if (side == "ad") CENTER to Court.SINGLES_RIGHT else Court.SINGLES_LEFT to CENTER
        return x >= left - tolerance && x <= right + tolerance && fromNet >= -tolerance && fromNet <= Court.SERVICE_FROM_NET + tolerance
    }
}

/** The places of one player (one each second in play, from the serve of the point) in [points] points. */
data class PlayerPlaces(val places: List<MapPlace> = emptyList(), val points: Int = 0) {
    /** The places behind the own baseline. */
    val behind: Ratio get() = Ratio(places.count { it.fromBaseline < 0 }, places.size)

    /** The places nearer to the net than the service line. */
    val atNet: Ratio get() = Ratio(places.count { it.fromBaseline > Court.HALF - Court.SERVICE_FROM_NET }, places.size)
}

/**
 * The maps of the tab with the Advanced numbers for the points of the user ([DetectedStats] has the same rules): only
 * the facts inside the bounds of a point count, and the near player of the point gives the player of an end. A serve
 * fault clip is not a point, so it has no place on these maps. The server of a point is the hitter of its serve.
 */
data class DetectedMaps(
    val bounces: PerPlayer<PlayerBounces> = PerPlayer(PlayerBounces(), PlayerBounces()),
    val places: PerPlayer<PlayerPlaces> = PerPlayer(PlayerPlaces(), PlayerPlaces()),
    /** The serves of each player for the serve placement map (no filter). */
    val serves: PerPlayer<PlayerServes> = PerPlayer(PlayerServes(), PlayerServes()),
) {
    companion object {
        /** The bounce map needs this many bounces in of a player (the build spec). */
        const val MIN_BOUNCES = 20

        /** The positions map needs the places of this many points of a player (the build spec). */
        const val MIN_POINTS = 15

        fun of(
            facts: DetectionFacts,
            points: List<PointV1>,
            outcomes: Map<String, Outcome>,
            details: Map<String, PointDetailV1>,
            range: IntRange,
            filter: MapFilter = MapFilter.ALL,
            /** The server of each point of [points] from the score ([ScoringEngine.Timeline.serverOfPoint]), or null. */
            scoreServers: List<Int?> = emptyList(),
        ): DetectedMaps {
            val clips = range.mapNotNull { points.getOrNull(it) }.filter { clip ->
                details[clip.id]?.ending != Ending.SERVE_FAULT && outcomes[clip.id].let { it == Outcome.P1 || it == Outcome.P2 }
            }.filter { it.auto?.nearPlayer == 1 || it.auto?.nearPlayer == 2 }
            // The serve placement map also has the serve fault clips: a fault is a serve of its player
            val serveClips = range.mapNotNull { points.getOrNull(it) }.filter { it.auto?.nearPlayer == 1 || it.auto?.nearPlayer == 2 }
            fun clipAt(seconds: Double): PointV1? {
                val ms = seconds * 1000
                return clips.firstOrNull { ms >= it.startMs && ms <= it.endMs }
            }
            // The server of each point: the server of the score first, else the hitter of a detected serve inside it
            // (the manager: a point with no detected serve fell out of both filters). The play starts at the serve
            // that is not a fault.
            val servers = HashMap<String, Int>()
            for (index in range) {
                val clip = points.getOrNull(index) ?: continue
                scoreServers.getOrNull(index)?.let { servers[clip.id] = it }
            }
            val playStart = HashMap<String, Double>()
            for (shot in facts.shots) {
                if (!shot.isServe) continue
                val clip = clipAt(shot.t) ?: continue
                servers.putIfAbsent(clip.id, playerOf(clip, shot.near))
                if (!shot.fault) playStart.merge(clip.id, shot.t, ::maxOf)
            }
            fun counts(clip: PointV1, player: Int): Boolean = when (filter) {
                MapFilter.ALL -> true
                MapFilter.ON_SERVE -> servers[clip.id] == player
                MapFilter.ON_RETURN -> servers[clip.id] == 3 - player
            }

            val bounces = PerPlayer(mutableListOf<MapBounce>(), mutableListOf())
            for (shot in facts.shots) {
                if (shot.isServe) continue
                val bounce = shot.bounce ?: continue
                val clip = clipAt(shot.t) ?: continue
                val hitter = playerOf(clip, shot.near)
                if (!counts(clip, hitter)) continue
                // The view of the hitter: a near hitter looks at the far half, a far hitter at the near half
                val fromNet = if (shot.near) bounce.y - Court.HALF else Court.HALF - bounce.y
                if (fromNet < 0) continue                       // a ball on the own side: into the net, not on the map
                val x = if (shot.near) bounce.x else Court.WIDTH - bounce.x
                bounces[hitter].add(MapBounce(x, fromNet))
            }

            val places = PerPlayer(mutableListOf<MapPlace>(), mutableListOf())
            val placePoints = PerPlayer(HashSet<String>(), HashSet())
            for (at in facts.positions.orEmpty()) {
                val clip = clipAt(at.t) ?: continue
                // Only the places in play (S2's review): from the serve of the point, not before it or between the serves
                val start = playStart[clip.id] ?: continue
                if (at.t < start) continue
                for (near in listOf(true, false)) {
                    val place = (if (near) at.near else at.far) ?: continue
                    val player = playerOf(clip, near)
                    if (!counts(clip, player)) continue
                    places[player].add(if (near) MapPlace(place.x, place.y) else MapPlace(Court.WIDTH - place.x, Court.LENGTH - place.y))
                    placePoints[player].add(clip.id)
                }
            }
            return DetectedMaps(
                PerPlayer(PlayerBounces(bounces.p1), PlayerBounces(bounces.p2)),
                PerPlayer(PlayerPlaces(places.p1, placePoints.p1.size), PlayerPlaces(places.p2, placePoints.p2.size)),
                servesOf(facts, serveClips, outcomes, details, scoreServers.let { list -> range.associate { (points.getOrNull(it)?.id ?: "") to list.getOrNull(it) } }),
            )
        }

        /** A fault before a point belongs to that point when the point starts this many ms later (the manager). */
        const val FAULT_LINK_MS = 25_000

        /**
         * The serves for the serve placement map, seen from the server. A clip starts at the good serve, so a fault
         * before it belongs to the NEXT point of [clips] when that point starts within [FAULT_LINK_MS] and its serve
         * comes from the same end; else the fault is left out. A serve with no fault flag that ends in the net, long
         * or wide, with no shot after it in the point that its server lost, is a double fault. A serve in with a place
         * more than [ServePlaces.TOLERANCE] m outside its box is a contradiction: no dot, it counts as "no place". A
         * fault with a place, not into the net, is a ring. A serve in a serve fault clip of the user is a fault.
         */
        private fun servesOf(
            facts: DetectionFacts,
            clips: List<PointV1>,
            outcomes: Map<String, Outcome>,
            details: Map<String, PointDetailV1>,
            scoreServers: Map<String, Int?>,
        ): PerPlayer<PlayerServes> {
            fun inside(clip: PointV1, ms: Double) = ms >= clip.startMs && ms <= clip.endMs
            val shotsOf = facts.shots.groupBy { shot -> clips.firstOrNull { inside(it, shot.t * 1000) }?.id }
            // The end of the server of each clip: the first detected serve, else the server of the score
            fun serverNear(clip: PointV1): Boolean? =
                shotsOf[clip.id]?.firstOrNull { it.isServe }?.near
                    ?: scoreServers[clip.id]?.let { it == (clip.auto?.nearPlayer ?: 1) }

            val dots = PerPlayer(mutableListOf<ServeDot>(), mutableListOf())
            val inCount = IntArray(2)
            val noPlace = IntArray(2)
            val net = IntArray(2)
            val out = IntArray(2)
            val unknown = IntArray(2)
            fun addFault(shot: FactShot, server: Int) {
                when (shot.end) {
                    "net" -> net[server - 1]++
                    "long", "wide" -> out[server - 1]++
                    else -> unknown[server - 1]++
                }
                val bounce = shot.bounce ?: return
                if (shot.end == "net") return                        // into the net: no place to show
                val (x, fromNet) = view(shot, bounce)
                if (fromNet < -ServePlaces.TOLERANCE) return         // on the side of the server: not believable
                dots[server].add(ServeDot(x, fromNet, fault = true))
            }
            for (shot in facts.shots) {
                if (!shot.isServe) continue
                val ms = shot.t * 1000
                val clip = clips.firstOrNull { inside(it, ms) }
                if (clip == null) {
                    if (!shot.fault) continue
                    val next = clips.filter { it.startMs > ms && it.startMs - ms <= FAULT_LINK_MS }.minByOrNull { it.startMs } ?: continue
                    if (serverNear(next) != shot.near) continue
                    addFault(shot, playerOf(next, shot.near))
                    continue
                }
                val server = playerOf(clip, shot.near)
                val lost = outcomes[clip.id].let { (it == Outcome.P1 && server == 2) || (it == Outcome.P2 && server == 1) }
                val last = shotsOf[clip.id].orEmpty().none { it.t > shot.t }
                val doubleFault = !shot.fault && shot.end in setOf("net", "long", "wide") && last && lost
                val faultClip = details[clip.id]?.ending == Ending.SERVE_FAULT     // the user marked a serve fault
                if (shot.fault || doubleFault || faultClip) {
                    addFault(shot, server)
                    continue
                }
                inCount[server - 1]++
                val bounce = shot.bounce
                if (bounce == null) {
                    noPlace[server - 1]++
                    continue
                }
                val (x, fromNet) = view(shot, bounce)
                val side = shot.serveSide ?: if (x < ServePlaces.CENTER) "deuce" else "ad"
                if (!ServePlaces.inBox(x, fromNet, side)) {
                    noPlace[server - 1]++
                    continue
                }
                dots[server].add(ServeDot(x, fromNet, fault = false))
            }
            fun of(i: Int) = PlayerServes(if (i == 0) dots.p1 else dots.p2, inCount[i], noPlace[i], net[i], out[i], unknown[i])
            return PerPlayer(of(0), of(1))
        }

        /** The first bounce of [shot] seen from its hitter: the x from the left doubles side line, the distance from the net. */
        private fun view(shot: FactShot, bounce: FactPlaceAt): Pair<Double, Double> {
            val fromNet = if (shot.near) bounce.y - Court.HALF else Court.HALF - bounce.y
            val x = if (shot.near) bounce.x else Court.WIDTH - bounce.x
            return x to fromNet
        }

        /** The player at the near end ([near]) or at the far end of [clip]. */
        private fun playerOf(clip: PointV1, near: Boolean): Int {
            val nearPlayer = clip.auto?.nearPlayer ?: 1
            return if (near) nearPlayer else 3 - nearPlayer
        }
    }
}
