package org.litvin.autodetect

import org.litvin.points.AutoKind
import org.litvin.scoring.Outcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step 4, part 7 of the advanced detection plan (auto-detect): the import of an Advanced result. Made-up results only. */
class DetectImportAdvancedTest {
    private val clip = DetectedRally(
        start = 10.0, end = 18.0, prob = 0.9, winner = "P1", confidence = 0.92, shots = 5, serveSpeedKmh = 150.0, p1Near = true,
        serverNear = true, serveSide = "deuce", fault = DetectedFault(t = 8.0, speed = 140.0),
    )
    private val possible = DetectedRally(id = DeepFinds.DEEP_ID + "30560", start = 30.0, end = 37.0, winner = "P2", confidence = 0.8, p1Near = false)

    private fun result(level: DetectLevel) = DetectResult(
        version = 2, settings = mapOf("level" to level.code), rallies = listOf(clip),
        possible = if (level == DetectLevel.ADVANCED) listOf(possible) else emptyList(),
    )

    @Test
    fun `the paid app reads the Advanced values, and the free app reads an Advanced result as Basic`() {
        val advanced = result(DetectLevel.ADVANCED)
        assertEquals(DetectLevel.ADVANCED, DetectImport.levelOf(advanced, paid = true))
        assertEquals(listOf(clip), DetectImport.importRallies(advanced, paid = true))
        assertEquals(DetectLevel.BASIC, DetectImport.levelOf(advanced, paid = false))
        val free = DetectImport.importRallies(advanced, paid = false).single()
        assertEquals(10.0, free.start)
        assertEquals(18.0, free.end)
        assertTrue(free.serverNear == true)
        assertNull(free.winner)
        assertNull(free.fault)
        assertNull(free.shots)
        // The result itself does not change
        assertEquals(listOf(clip), advanced.rallies)
    }

    @Test
    fun `the free app makes no fault clip and no winner from an Advanced result`() {
        val advanced = result(DetectLevel.ADVANCED)
        val settings = DetectSettings(level = DetectLevel.ADVANCED)
        var n = 0
        val paid = withPaid(true) { DetectImport.plan(advanced, emptyList(), advanced = true, settings = settings, newId = { "id${n++}" }) }
        assertEquals(2, paid.points.size, "the paid app in advanced scoring: the fault clip and the clip")
        assertEquals(AutoKind.FAULT, paid.points.first().auto?.kind)
        assertEquals(Outcome.P1, paid.outcomes[paid.points.last().id])
        val free = withPaid(false) { DetectImport.plan(advanced, emptyList(), advanced = true, settings = settings, newId = { "id${n++}" }) }
        assertEquals(1, free.points.size)
        assertTrue(free.outcomes.isEmpty())
    }

    @Test
    fun `a point of an Advanced result starts at its first hit when the hit is up to 1 s before the clip start`() {
        // The manager (2026-12-30): 14 points of the lab matches started after their serve
        fun chain(vararg t: Double) = ShotChain(shots = t.map { ChainShot(t = it) })
        val rallies = listOf(
            clip.copy(start = 10.0, end = 18.0, chain = chain(9.3, 11.0), fault = null),       // the serve 0.7 s before: the clip starts at it
            clip.copy(start = 30.0, end = 38.0, chain = chain(28.5, 31.0), fault = null),      // 1.5 s before: the start stays
            clip.copy(start = 50.0, end = 58.0, chain = chain(50.4), fault = null),            // after the start: the start stays
        )
        val settings = DetectSettings(level = DetectLevel.ADVANCED, padBeforeMs = 500)
        fun starts(level: DetectLevel) = withPaid(true) {
            var n = 0
            DetectImport.plan(DetectResult(version = 2, settings = mapOf("level" to level.code), rallies = rallies), emptyList(),
                advanced = true, settings = settings, newId = { "id${n++}" }).points.map { it.startMs }
        }
        assertEquals(listOf(8_800, 29_500, 49_500), starts(DetectLevel.ADVANCED))
        assertEquals(listOf(9_500, 29_500, 49_500), starts(DetectLevel.BASIC), "a Basic import does not change")
        // The match range: not before its start
        assertEquals(9_600L, DetectImport.clipStartMs(rallies[0], advanced = true, rangeStartMs = 9_600))
        // A start that the user did not move: no new judge of the point
        val d = PointDetection(rallies[0], swapped = false, rallyIndex = 0, padBeforeMs = 500)
        assertFalse(d.movedBounds(8_800, 18_000))
        assertFalse(d.movedBounds(9_500, 18_000), "a project of before")
        assertTrue(d.movedBounds(9_000, 18_000))
    }

    @Test
    fun `basic scoring makes no serve fault clip, also from an Advanced result (A84)`() {
        val plan = withPaid(true) {
            DetectImport.plan(result(DetectLevel.ADVANCED), emptyList(), advanced = false, settings = DetectSettings(level = DetectLevel.ADVANCED))
        }
        assertEquals(1, plan.points.size)
    }

    @Test
    fun `an accepted possible point finds its Advanced values by its id, else by its start`() {
        val advanced = result(DetectLevel.ADVANCED)
        val byId = DeclinedPoint(pointId = "cand-x", candidateId = possible.id, addedId = "x", reason = DeclinedPoint.REASON_CANDIDATE,
            removedBy = DeclinedPoint.REMOVED_BY_RULE)
        assertEquals(possible, DetectImport.possibleOf(advanced, byId, paid = true))
        val old = byId.copy(candidateId = null, rallyStart = 30.02, source = DeclinedPoint.SOURCE_DEEP)
        assertEquals(possible, DetectImport.possibleOf(advanced, old, paid = true))
        assertNull(DetectImport.possibleOf(advanced, old.copy(rallyStart = 31.0), paid = true))
        assertNull(DetectImport.possibleOf(advanced, byId, paid = false))
        assertNull(DetectImport.possibleOf(result(DetectLevel.BASIC), byId, paid = true))
        val found = withPaid(true) { DetectImport.deepDetections(listOf(byId), advanced) }
        assertEquals(PointDetection(possible, swapped = false, level = DetectLevel.ADVANCED), found["x"])
    }

    @Test
    fun `accepting a possible point copies its winner and its near player`() {
        val (mark, winner) = DetectImport.acceptValues(possible, swapped = false, settings = DetectSettings())
        assertEquals(Outcome.P2, winner)
        assertEquals(80, mark.winnerPercent)
        assertEquals(2, mark.nearPlayer, "p1Near false and not swapped: player 2 is at the near end")
        assertTrue(mark.checked == true)
        val (_, swappedWinner) = DetectImport.acceptValues(possible, swapped = true, settings = DetectSettings())
        assertEquals(Outcome.P1, swappedWinner)
        val (low, none) = DetectImport.acceptValues(possible.copy(confidence = null), swapped = false, settings = DetectSettings())
        assertEquals(Outcome.NONE, none)
        assertNull(low.winnerPercent)
    }

    @Test
    fun `the result file keeps possible and rowsFrom, and a Basic result writes no possible key`() {
        val root = Files.createTempDirectory("advanced-import").toFile()
        try {
            val file = File(root, "result.json")
            file.writeText("""{"version": 2, "settings": {"level": "advanced"}, "rallies": [], "possible": [{"id": "cand:deep:1000", "start": 0.44,
                |"end": 5.0, "winner": "P1", "shots": 3}], "rowsFrom": {"clips": 0, "possible": 1}}""".trimMargin())
            val read = DetectResult.read(file)
            assertEquals("cand:deep:1000", read.possible.single().id)
            assertEquals(3, read.possible.single().shots)
            assertEquals(1, read.rowsFrom?.get("possible"))
            assertFalse(DetectJson.mapper.writeValueAsString(result(DetectLevel.BASIC)).contains("\"possible\""))
            assertFalse(DetectJson.mapper.writeValueAsString(clip).contains("\"id\""))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `player 1 at the far end - the answer swaps the winner, the near player and the server of each clip`() {
        val advanced = result(DetectLevel.ADVANCED)
        val ids = generateSequence(1) { it + 1 }.map { "p$it" }.iterator()
        val plain = withPaid(true) { DetectImport.plan(advanced, emptyList(), advanced = true, DetectSettings(), { ids.next() }) }
        val swapped = withPaid(true) { DetectImport.plan(advanced, emptyList(), advanced = true, DetectSettings(), { ids.next() }, swapped = true) }
        val a = plain.points.single { it.id == plain.rows[0].pointId }
        val b = swapped.points.single { it.id == swapped.rows[0].pointId }
        assertEquals(Outcome.P1 to Outcome.P2, plain.outcomes[a.id] to swapped.outcomes[b.id])
        assertEquals(1 to 2, a.auto?.nearPlayer to b.auto?.nearPlayer)
        assertEquals(1 to 2, plain.detectedServers[a.id] to swapped.detectedServers[b.id])
    }

    @Test
    fun `a possible point uses the answer of its look, else the look of the nearest clip before it`() {
        val looks = listOf(LookSegment(0.0, 100.0), LookSegment(100.0, 200.0))
        val clips = listOf(DetectedRally(start = 10.0, end = 20.0, look = 0), DetectedRally(start = 110.0, end = 120.0, look = 1))
        val result = DetectResult(settings = mapOf("level" to "advanced"), rallies = clips, looks = looks)
        val record = ImportRecord("2026-12-30T10:00:00", "result-1.json", DetectSettings(), emptyList(), swapped = false, lookSwaps = listOf(false, true))
        // its own look
        assertTrue(DetectImport.possibleSwapped(result, record, possible.copy(start = 30.0, look = 1)))
        // no look: the clip before it at 110 s (look 1), and the clip before it at 10 s (look 0)
        assertTrue(DetectImport.possibleSwapped(result, record, possible.copy(start = 150.0)))
        assertFalse(DetectImport.possibleSwapped(result, record, possible.copy(start = 50.0)))
        // no clip before it: the first answer
        assertFalse(DetectImport.possibleSwapped(result, record, possible.copy(start = 5.0)))
        assertTrue(DetectImport.possibleSwapped(result, record.copy(swapped = true), possible.copy(start = 5.0)))
        // The detection of an accepted possible point after a swap: the review shows the other player
        val accepted = DeclinedPoint(pointId = "cand-x", pointStartMs = 150_000, pointEndMs = 157_000, candidateId = possible.id, addedId = "made", kept = true,
            reason = DeclinedPoint.REASON_CANDIDATE, removedBy = DeclinedPoint.REMOVED_BY_RULE)
        val withPossible = result.copy(possible = listOf(possible.copy(start = 150.0, end = 157.0)))
        val found = withPaid(true) { DetectImport.deepDetections(listOf(accepted), withPossible, record) }.getValue("made")
        assertTrue(found.swapped)
        assertEquals(1, DetectImport.nearPlayer(found.rally, found.swapped))        // p1Near = false and swapped: player 1 of the project
        val values = withPaid(true) { DetectImport.acceptValues(found.rally, found.swapped, DetectSettings()) }
        assertEquals(Outcome.P1, values.outcome)                                    // P2 of the detection is player 1 of the project
    }

    private fun <T> withPaid(paid: Boolean, block: () -> T): T {
        val before = System.getProperty(org.litvin.shared.util.Edition.PROPERTY)
        System.setProperty(org.litvin.shared.util.Edition.PROPERTY, paid.toString())
        try {
            return block()
        } finally {
            if (before == null) System.clearProperty(org.litvin.shared.util.Edition.PROPERTY) else System.setProperty(org.litvin.shared.util.Edition.PROPERTY, before)
        }
    }
}
