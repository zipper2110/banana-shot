package org.litvin.stats

import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.Outcome
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.Ratio
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetectedStatsTest {
    /** Clip i is from i x 10 s to i x 10 s + 8 s; player 1 is at the near end. */
    private fun clip(i: Int, nearPlayer: Int? = 1) =
        PointV1(id = "c$i", startMs = i * 10_000, endMs = i * 10_000 + 8_000, auto = AutoMarkV1(nearPlayer = nearPlayer))

    private fun serve(t: Double, near: Boolean, kmh: Double? = 150.0, dir: String? = "T", fault: Boolean = false) =
        FactShot(t = t, side = if (near) "near" else "far", serve = 1, fault = fault, kmh = kmh, dir = dir)

    private fun shot(t: Double, near: Boolean, kmh: Double? = 100.0, depth: Double? = null) =
        FactShot(t = t, side = if (near) "near" else "far", kmh = kmh, depth = depth)

    @Test
    fun `the hitter comes from the near player of the clip and only shots inside a clip count`() {
        val clips = listOf(clip(1, nearPlayer = 1), clip(2, nearPlayer = 2))
        val facts = DetectionFacts(
            shots = listOf(
                serve(10.5, near = true, kmh = 160.0),      // clip 1: player 1 at the near end
                serve(20.5, near = true, kmh = 120.0),      // clip 2: player 2 at the near end
                serve(30.5, near = true, kmh = 200.0),      // no clip (the user deleted it): not counted
                serve(19.0, near = false, kmh = 90.0),      // between the clips: not counted
            ),
        )
        val stats = DetectedStats.of(facts, clips, mapOf("c1" to Outcome.P1, "c2" to Outcome.P2), emptyMap(), clips.indices)
        assertEquals(PerPlayer(Average(160.0, 1), Average(120.0, 1)), stats.serveSpeed)
    }

    @Test
    fun `a clip without a winner or without a near player gives no values`() {
        val clips = listOf(clip(1), clip(2, nearPlayer = null))
        val facts = DetectionFacts(shots = listOf(serve(10.5, near = true), serve(20.5, near = true)))
        val stats = DetectedStats.of(facts, clips, mapOf("c2" to Outcome.P1), emptyMap(), clips.indices)
        assertEquals(PerPlayer(Average(), Average()), stats.serveSpeed)
    }

    @Test
    fun `a serve fault clip counts for the speed but not for the direction`() {
        val clips = listOf(clip(1), clip(2))
        val facts = DetectionFacts(shots = listOf(serve(10.5, near = true, kmh = 170.0, dir = null, fault = true), serve(20.5, near = true, kmh = 150.0)))
        val details = mapOf("c1" to PointDetailV1(Ending.SERVE_FAULT))
        val stats = DetectedStats.of(facts, clips, mapOf("c2" to Outcome.P1), details, clips.indices)
        assertEquals(Average(320.0, 2), stats.serveSpeed.p1)
        assertEquals(ZoneServes(serves = 1, won = 1), stats.serveDirections.p1.t)
    }

    @Test
    fun `the winner of the user decides the points won after a serve direction`() {
        val clips = listOf(clip(1), clip(2))
        val facts = DetectionFacts(shots = listOf(serve(10.5, near = true, dir = "wide"), serve(20.5, near = false, dir = "wide")))
        // Clip 1: player 1 serves and wins. Clip 2: player 2 serves (far end) and loses.
        val stats = DetectedStats.of(facts, clips, mapOf("c1" to Outcome.P1, "c2" to Outcome.P1), emptyMap(), clips.indices)
        assertEquals(ZoneServes(1, 1), stats.serveDirections.p1.wide)
        assertEquals(ZoneServes(1, 0), stats.serveDirections.p2.wide)
        // The user changes the winner of clip 2: the sums follow at once.
        val changed = DetectedStats.of(facts, clips, mapOf("c1" to Outcome.P1, "c2" to Outcome.P2), emptyMap(), clips.indices)
        assertEquals(ZoneServes(1, 1), changed.serveDirections.p2.wide)
    }

    @Test
    fun `a shot without a speed still counts for the depth, and the depth gives the deep balls`() {
        val clips = listOf(clip(1))
        val facts = DetectionFacts(
            shots = listOf(
                shot(10.5, near = true, kmh = 100.0, depth = 2.0),
                shot(11.5, near = false, kmh = null, depth = 5.0),
                shot(12.5, near = true, kmh = null, depth = 3.0),            // the file has no bad speed: null
            ),
        )
        val stats = DetectedStats.of(facts, clips, mapOf("c1" to Outcome.P1), emptyMap(), clips.indices)
        assertEquals(PerPlayer(Average(100.0, 1), Average()), stats.shotSpeed)
        assertEquals(PerPlayer(Average(5.0, 2), Average(5.0, 1)), stats.depth)
        assertEquals(PerPlayer(Ratio(2, 2), Ratio(0, 1)), stats.deep)
    }

    @Test
    fun `a speed far from the other speeds of the player does not count from 8 speeds on, but the shot still counts`() {
        val clips = listOf(clip(1))
        val speeds = listOf(50.0, 52.0, 54.0, 56.0, 58.0, 60.0, 62.0)
        val far = shot(1.0 + 10.0, near = true, kmh = 262.0, depth = 2.0)
        val shots = speeds.mapIndexed { i, kmh -> shot(10.1 + i * 0.5, near = true, kmh = kmh) } + far
        val stats = DetectedStats.of(DetectionFacts(shots = shots), clips, mapOf("c1" to Outcome.P1), emptyMap(), clips.indices)
        // Q1 53.5, Q3 60.5, IQR 7: the limits are 43 to 71 km/h, so 262 km/h goes.
        assertEquals(Average(speeds.sum(), 7), stats.shotSpeed.p1)
        assertEquals(Ratio(1, 1), stats.deep.p1)
        // With 7 speeds (fewer than 8), all speeds count.
        val seven = DetectedStats.of(DetectionFacts(shots = speeds.drop(1).mapIndexed { i, kmh -> shot(10.1 + i * 0.5, near = true, kmh = kmh) } + far),
            clips, mapOf("c1" to Outcome.P1), emptyMap(), clips.indices)
        assertEquals(7, seven.shotSpeed.p1.count)
        assertEquals(listOf(40.0, 41.0), DetectedRules.withoutOutliers(listOf(40.0, 41.0)))
    }

    @Test
    fun `the range of a set takes only its clips`() {
        val clips = listOf(clip(1), clip(2))
        val facts = DetectionFacts(shots = listOf(serve(10.5, near = true, kmh = 150.0), serve(20.5, near = true, kmh = 130.0)))
        val stats = DetectedStats.of(facts, clips, mapOf("c1" to Outcome.P1, "c2" to Outcome.P1), emptyMap(), 1..1)
        assertEquals(Average(130.0, 1), stats.serveSpeed.p1)
    }

    @Test
    fun `a speed shows from 1 value rounded to 5 km per hour, with a note below 10 values`() {
        val ten = (1..10).fold(Average()) { a, _ -> a + 147.4 }
        val nine = (1..9).fold(Average()) { a, _ -> a + 120.0 }
        val row = DetectedRows.row(MatchStat.AVERAGE_SERVE_SPEED, DetectedStats(serveSpeed = PerPlayer(ten, nine)))
        val values = assertNotNull(row.values)
        assertTrue(values.p1.text.startsWith("145"), values.p1.text)
        assertTrue(values.p2.text.startsWith("120"), values.p2.text)
        assertNotNull(row.bar)
        assertEquals(StatCoverage(CoverageKind.FEW_VALUES, 9), row.coverage)    // "Only 9 values"
        val enough = DetectedRows.row(MatchStat.AVERAGE_SERVE_SPEED, DetectedStats(serveSpeed = PerPlayer(ten, ten)))
        assertNull(enough.coverage)
        val one = DetectedRows.row(MatchStat.AVERAGE_SERVE_SPEED, DetectedStats(serveSpeed = PerPlayer(Average(), Average(130.0, 1))))
        assertEquals("—", assertNotNull(one.values).p1.text)        // a dash only for no value
        assertNull(one.bar)
        val none = DetectedRows.row(MatchStat.AVERAGE_SERVE_SPEED, DetectedStats(serveSpeed = PerPlayer(Average(), Average())))
        assertNotNull(none.unavailableReason)
        assertEquals(150, DetectedRules.roundSpeed(147.5))
        assertEquals(145, DetectedRules.roundSpeed(147.4))
    }

    @Test
    fun `the points won after a serve direction show from 1 serve`() {
        val few = ServeDirections(wide = ZoneServes(12, 6), t = ZoneServes(8, 4))
        val many = ServeDirections(wide = ZoneServes(20, 15), t = ZoneServes(10, 5))
        val row = DetectedRows.row(MatchStat.SERVES_WIDE, DetectedStats(serveDirections = PerPlayer(few, many)))
        val values = assertNotNull(row.values)
        assertTrue(values.p1.text.startsWith("60"), values.p1.text)  // 12 of 20
        assertTrue("50" in values.p1.detail.orEmpty(), values.p1.detail)       // won 6 of 12
        assertTrue("75" in values.p2.detail.orEmpty(), values.p2.detail)  // won 15 of 20
    }

    @Test
    fun `the smaller depth leads`() {
        val near = (1..10).fold(Average()) { a, _ -> a + 3.0 }
        val far = (1..10).fold(Average()) { a, _ -> a + 5.0 }
        val row = DetectedRows.row(MatchStat.AVERAGE_DEPTH, DetectedStats(depth = PerPlayer(near, far)))
        assertTrue(row.lowerIsBetter)
        assertEquals(PerPlayer(3.0, 5.0), row.bar)
    }

    @Test
    fun `the facts file reads the format of stats_facts py and finds the file of the newest import`() {
        val dir = Files.createTempDirectory("facts").toFile()
        try {
            val folder = java.io.File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(java.io.File(folder, "result-20261230-035413.json"), org.litvin.autodetect.DetectResult())
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                java.io.File(folder, "import-20261230-115928.json"),
                org.litvin.autodetect.ImportRecord("1", "result-20261230-035413.json", org.litvin.autodetect.DetectSettings(), emptyList()),
            )
            assertNull(DetectionFacts.forProject(dir))
            java.io.File(folder, "facts-20261230-035413.json").writeText(
                """{"format":"stats-facts","version":1,"court":{"frame":"m"},"shots":[{"t":733.602,"side":"near","serve":1,"kmh":151.2,
                |"bounce":{"t":734.1,"x":3.1,"y":17.9},"end":"long","at":{"x":6.1,"y":-0.4},"fault":true,"speed":{"kmh":151.2,"good":true},
                |"depth":null,"bounceIndex":0,"other":null,"serveSide":"deuce","dir":null,"why":{"dir":"notIn"}}],
                |"bounces":[{"t":735.7,"x":4.9,"y":6.0,"in":true,"shot":0}],
                |"positions":[{"t":716.9,"near":{"x":7.9,"y":3.9},"far":null}],"missing":{"dir:notIn":1}}""".trimMargin(),
            )
            val facts = assertNotNull(DetectionFacts.forProject(dir))
            val shot = facts.shots.single()
            assertTrue(shot.isServe && shot.near && shot.fault)
            assertEquals(151.2, shot.kmh)
            assertEquals(17.9, shot.bounce?.y)
            assertEquals("long", shot.end)
            assertTrue(facts.bounces.single().inCourt)
            assertEquals(FactPositions(716.9, CourtPlace(7.9, 3.9), null), facts.positions?.single())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the rally length counts the shots from the serve of the point, without the serve fault`() {
        val clips = listOf(clip(1), clip(2), clip(3))
        val facts = DetectionFacts(
            shots = listOf(
                serve(10.2, near = true, fault = true), serve(10.9, near = true),       // clip 1: a fault, then 3 shots
                shot(11.5, near = false), shot(12.5, near = true),
                serve(20.2, near = false), shot(21.0, near = true),                       // clip 2: 2 shots
                shot(31.0, near = true), shot(32.0, near = false),                        // clip 3: no serve: no length
            ),
        )
        val outcomes = mapOf("c1" to Outcome.P1, "c2" to Outcome.P2, "c3" to Outcome.P1)
        val stats = DetectedStats.of(facts, clips, outcomes, emptyMap(), clips.indices)
        assertEquals(Average(5.0, 2), stats.rallyLength)
        assertEquals(3, stats.longestRally)
        assertEquals(PerPlayer(Ratio(1, 2), Ratio(1, 2)), stats.lengthGroups[0])
        assertEquals(PerPlayer(Ratio(0, 0), Ratio(0, 0)), stats.lengthGroups[1])
    }

    @Test
    fun `an error kind follows the winner of the user, and a contradiction is not clear`() {
        val clips = listOf(clip(1), clip(2), clip(3), clip(4))
        fun last(t: Double, near: Boolean, end: String) = FactShot(t = t, side = if (near) "near" else "far", end = end)
        val facts = DetectionFacts(
            shots = listOf(
                last(11.0, near = true, end = "net"),      // clip 1: player 1 hits into the net and loses: net error of player 1
                last(21.0, near = false, end = "long"),    // clip 2: player 2 hits long, but the user says player 2 won: not clear
                last(31.0, near = true, end = "wide"),     // clip 3: the user marked the kind LONG: the mark counts
                last(41.0, near = true, end = "in"),       // clip 4: in: no error kind
            ),
        )
        val outcomes = mapOf("c1" to Outcome.P2, "c2" to Outcome.P2, "c3" to Outcome.P2, "c4" to Outcome.P1)
        val details = mapOf("c3" to PointDetailV1(Ending.UNFORCED_ERROR, org.litvin.scoring.ErrorKind.LONG))
        val stats = DetectedStats.of(facts, clips, outcomes, details, clips.indices)
        assertEquals(PerPlayer(1, 0), stats.errorKinds.getValue(org.litvin.scoring.ErrorKind.NET))
        assertEquals(PerPlayer(1, 0), stats.errorKinds.getValue(org.litvin.scoring.ErrorKind.LONG))
        assertEquals(PerPlayer(0, 0), stats.errorKinds.getValue(org.litvin.scoring.ErrorKind.WIDE))
        assertEquals(1, stats.errorsNotClear)
        val row = DetectedRows.row(MatchStat.ERRORS_NET, stats)
        assertTrue(row.fromDetection && row.lowerIsBetter)
        assertEquals(1, row.coverage?.count)
    }

    @Test
    fun `a length group shows the points won from 1 point, with "Only N points" below 20`() {
        val few = DetectedRows.row(MatchStat.POINTS_WON_1_4_SHOTS, DetectedStats(lengthGroups = List(3) { PerPlayer(Ratio(10, 19), Ratio(9, 19)) }))
        assertEquals("10/19", assertNotNull(few.values).p1.detail)
        assertEquals(StatCoverage(CoverageKind.FEW_POINTS, 19), few.coverage)
        val enough = DetectedRows.row(MatchStat.POINTS_WON_5_8_SHOTS, DetectedStats(lengthGroups = List(3) { PerPlayer(Ratio(15, 20), Ratio(5, 20)) }))
        assertTrue(assertNotNull(enough.values).p1.text.startsWith("75"))
        assertNull(enough.coverage)
        val none = DetectedRows.row(MatchStat.POINTS_WON_9_SHOTS, DetectedStats(lengthGroups = List(3) { PerPlayer(Ratio(0, 0), Ratio(0, 0)) }))
        assertNotNull(none.unavailableReason)
    }
}
