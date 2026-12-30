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
            )
        }

        /** The player at the near end ([near]) or at the far end of [clip]. */
        private fun playerOf(clip: PointV1, near: Boolean): Int {
            val nearPlayer = clip.auto?.nearPlayer ?: 1
            return if (near) nearPlayer else 3 - nearPlayer
        }
    }
}
