package org.litvin.stats

import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.Ratio
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DetectedMapsTest {
    /** Clip i is from i x 10 s to i x 10 s + 8 s. */
    private fun clip(i: Int, nearPlayer: Int = 1) =
        PointV1(id = "c$i", startMs = i * 10_000, endMs = i * 10_000 + 8_000, auto = AutoMarkV1(nearPlayer = nearPlayer))

    private fun serve(t: Double, near: Boolean) = FactShot(t = t, side = if (near) "near" else "far", serve = 1)

    private fun shot(t: Double, near: Boolean, x: Double, y: Double) =
        FactShot(t = t, side = if (near) "near" else "far", bounce = FactPlaceAt(t + 0.5, x, y))

    private fun close(expected: Double, actual: Double) = assertTrue(kotlin.math.abs(expected - actual) < 1e-9, "$expected != $actual")

    @Test
    fun `a bounce is seen from the hitter, and a ball on the own side is not on the map`() {
        val clips = listOf(clip(1, nearPlayer = 2))
        val facts = DetectionFacts(
            shots = listOf(
                shot(11.0, near = true, x = 2.0, y = 21.0),     // player 2 (near): in the far half, 2.885 m from the baseline
                shot(12.0, near = false, x = 3.0, y = 2.0),     // player 1 (far): in the near half
                shot(13.0, near = true, x = 5.0, y = 24.5),     // player 2: long
                shot(14.0, near = true, x = 5.0, y = 10.0),     // player 2: on the own side (the net): not on the map
                shot(15.0, near = false, x = 10.5, y = 5.0),    // player 1: wide (x 0.47 m from the left line of the hitter)
            ),
        )
        val maps = DetectedMaps.of(facts, clips, mapOf("c1" to Outcome.P1), emptyMap(), clips.indices)

        val p2 = maps.bounces.p2
        assertEquals(2, p2.bounces.size)
        close(2.0, p2.bounces[0].x)
        close(21.0 - Court.HALF, p2.bounces[0].fromNet)
        assertTrue(p2.bounces[0].inCourt && p2.bounces[1].long)
        assertEquals(Ratio(1, 1), p2.deep)
        val p1 = maps.bounces.p1
        close(Court.WIDTH - 3.0, p1.bounces[0].x)
        close(Court.HALF - 2.0, p1.bounces[0].fromNet)
        assertEquals(1, p1.inCount)
        assertEquals(1, p1.wide)
        close(2.0, p1.averageDepth!!)
    }

    @Test
    fun `the filter takes the points of the serve or of the return of each player`() {
        val clips = listOf(clip(1), clip(2))
        val facts = DetectionFacts(
            shots = listOf(
                serve(10.2, near = true),                         // clip 1: player 1 serves
                shot(11.0, near = true, x = 5.0, y = 20.0),
                shot(12.0, near = false, x = 5.0, y = 4.0),
                serve(20.2, near = false),                        // clip 2: player 2 serves
                shot(21.0, near = true, x = 5.0, y = 20.0),
            ),
        )
        val outcomes = mapOf("c1" to Outcome.P1, "c2" to Outcome.P2)
        fun counts(filter: MapFilter) = DetectedMaps.of(facts, clips, outcomes, emptyMap(), clips.indices, filter).bounces.let { it.p1.bounces.size to it.p2.bounces.size }

        assertEquals(2 to 1, counts(MapFilter.ALL))
        assertEquals(1 to 0, counts(MapFilter.ON_SERVE))
        assertEquals(1 to 1, counts(MapFilter.ON_RETURN))
    }

    @Test
    fun `with the servers of the score, serving plus returning gives all points, also with no detected serve`() {
        val clips = listOf(clip(1), clip(2))
        val facts = DetectionFacts(
            shots = listOf(
                // No serve is detected in the two points
                shot(11.0, near = true, x = 5.0, y = 20.0),
                shot(12.0, near = false, x = 5.0, y = 4.0),
                shot(21.0, near = true, x = 5.0, y = 20.0),
                shot(22.0, near = false, x = 6.0, y = 5.0),
            ),
        )
        val outcomes = mapOf("c1" to Outcome.P1, "c2" to Outcome.P2)
        fun counts(filter: MapFilter) = DetectedMaps.of(facts, clips, outcomes, emptyMap(), clips.indices, filter, listOf(1, 2))
            .bounces.let { it.p1.bounces.size to it.p2.bounces.size }

        val all = counts(MapFilter.ALL)
        val serving = counts(MapFilter.ON_SERVE)
        val returning = counts(MapFilter.ON_RETURN)
        assertEquals(2 to 2, all)
        assertEquals(1 to 1, serving)                                   // player 1 serves point 1, player 2 point 2
        assertEquals(all, (serving.first + returning.first) to (serving.second + returning.second))
    }

    @Test
    fun `a point with no serve in the facts has no places`() {
        val clips = listOf(clip(1))
        val facts = DetectionFacts(positions = listOf(FactPositions(10.5, near = CourtPlace(5.0, 1.0), far = CourtPlace(5.0, 23.0))))
        val maps = DetectedMaps.of(facts, clips, mapOf("c1" to Outcome.P1), emptyMap(), clips.indices)
        assertEquals(0, maps.places.p1.points)
        assertEquals(emptyList(), maps.places.p2.places)
    }

    @Test
    fun `positions are in the own half of each player, and a fault clip or a deleted clip has none`() {
        val clips = listOf(clip(1), clip(2))
        val facts = DetectionFacts(
            // Clip 1: a first-serve fault, then the serve of the point at 10.3 s: the places count from 10.3 s
            shots = listOf(FactShot(t = 10.05, side = "near", serve = 1, fault = true), FactShot(t = 10.3, side = "near", serve = 2)),
            positions = listOf(
                FactPositions(10.1, near = CourtPlace(5.0, -3.0), far = CourtPlace(2.0, 25.0)),  // between the serves: not counted
                FactPositions(10.5, near = CourtPlace(5.0, -1.0), far = CourtPlace(2.0, 20.0)),
                FactPositions(11.5, near = CourtPlace(5.0, 7.0), far = null),
                FactPositions(20.5, near = CourtPlace(5.0, 1.0), far = CourtPlace(5.0, 23.0)),   // the fault clip
                FactPositions(40.5, near = CourtPlace(5.0, 1.0), far = CourtPlace(5.0, 23.0)),   // no clip
            ),
        )
        val details = mapOf("c2" to PointDetailV1(Ending.SERVE_FAULT))
        val maps = DetectedMaps.of(facts, clips, mapOf("c1" to Outcome.P2), details, clips.indices)

        val p1 = maps.places.p1
        assertEquals(1, p1.points)
        assertEquals(listOf(MapPlace(5.0, -1.0), MapPlace(5.0, 7.0)), p1.places)
        assertEquals(Ratio(1, 2), p1.behind)
        assertEquals(Ratio(1, 2), p1.atNet)                     // 7 m from the baseline: nearer to the net than the service line
        val p2 = maps.places.p2.places.single()
        close(Court.WIDTH - 2.0, p2.x)
        close(Court.LENGTH - 20.0, p2.fromBaseline)
    }

    @Test
    fun `the serve placement links a fault to the next point, finds double faults, and counts a contradiction as without a place`() {
        val clips = listOf(clip(1), clip(2))                        // 10-18 s and 20-28 s; player 1 is near
        fun serve(t: Double, x: Double?, y: Double?, fault: Boolean = false, end: String? = null, near: Boolean = true) = FactShot(
            t = t, side = if (near) "near" else "far", serve = 1, fault = fault, end = end, serveSide = "deuce",
            bounce = if (x != null && y != null) FactPlaceAt(t + 0.5, x, y) else null,
        )
        val facts = DetectionFacts(
            shots = listOf(
                serve(8.0, 4.0, 19.0, fault = true, end = "long"),  // before point 1, same end: a fault with a ring
                serve(8.5, 4.0, 11.0, fault = true, end = "net"),   // into the net: counted, no dot
                serve(9.0, 4.0, 5.0, fault = true, near = false),   // from the other end: left out
                serve(10.1, 4.0, 15.0, end = "in"),                 // in, in the deuce box
                serve(10.3, 4.0, 25.8, end = "in"),                 // "in", but 13.9 m from the net: a contradiction
                serve(10.5, null, null),                            // in, no place
                serve(20.1, null, null, end = "wide"),              // no shot after it, and player 1 lost: a double fault
            ),
        )
        val outcomes = mapOf("c1" to Outcome.P1, "c2" to Outcome.P2)
        val serves = DetectedMaps.of(facts, clips, outcomes, emptyMap(), clips.indices).serves.p1

        assertEquals(listOf(ServeDot(4.0, 19.0 - Court.HALF, true), ServeDot(4.0, 15.0 - Court.HALF, false)), serves.dots)
        assertEquals(3, serves.inCount)
        assertEquals(2, serves.noPlace)
        assertEquals(1, serves.net)
        assertEquals(2, serves.out)
        assertEquals(0, serves.unknown)
        assertEquals(6, serves.total)
        assertEquals(0, DetectedMaps.of(facts, clips, outcomes, emptyMap(), clips.indices).serves.p2.total)
    }
}
