package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewServeCheckTest {
    @Test
    fun `the side is deuce after an even count of points in the game and ad after an odd count`() {
        assertEquals(listOf(ServeSide.DEUCE, ServeSide.AD, ServeSide.DEUCE, ServeSide.AD, ServeSide.DEUCE), (0..4).map(ServeSide::afterPoints))
        // 40-40 is 6 points: deuce; advantage is 7: ad.
        assertEquals(ServeSide.DEUCE, ServeSide.afterPoints(6))
        assertEquals(ServeSide.AD, ServeSide.afterPoints(7))
        assertEquals(ServeSide.DEUCE, ServeSide.of("deuce"))
        assertEquals(ServeSide.AD, ServeSide.of("ad"))
        assertNull(ServeSide.of(null))
        assertNull(ServeSide.of("left"))
    }

    @Test
    fun `a point does not agree only when both values are known and are not the same`() {
        assertFalse(ReviewServeCheck.check(1, 1, ServeSide.AD, ServeSide.AD).any)
        assertFalse(ReviewServeCheck.check(null, 2, null, ServeSide.AD).any)
        assertFalse(ReviewServeCheck.check(1, null, ServeSide.AD, null).any)
        val server = ReviewServeCheck.check(1, 2, ServeSide.AD, null)
        assertTrue(server.serverOff && server.serverKnown)
        assertFalse(server.sideOff)
        assertEquals(1 to 2, server.scoreServer to server.detectedServer)
        val side = ReviewServeCheck.check(1, 1, ServeSide.DEUCE, ServeSide.AD)
        assertEquals(ServeSide.DEUCE to ServeSide.AD, side.scoreSide to side.detectedSide)
        // A check alone has no place in a run, and a side that does not agree never gets a mark in the list.
        assertNull(ReviewServeCheck.tag(side))
        assertFalse(ReviewServeCheck.places(listOf("s"), mapOf("s" to side)).getValue("s").marked)
    }

    @Test
    fun `only the first point of a run of points with another server has a mark`() {
        // Game 1: a b (server 1); a wrong game end; games 2 and 3: c d e f, all with the other server; then g agrees.
        val ids = listOf("a", "b", "c", "d", "e", "f", "g", "h")
        val checks = mapOf(
            "a" to ReviewServeCheck.check(1, 1, null, null),
            "b" to ReviewServeCheck.check(1, 1, null, null),
            "c" to ReviewServeCheck.check(2, 1, null, null),
            "d" to ReviewServeCheck.check(2, null, null, null),
            "e" to ReviewServeCheck.check(1, 2, null, null),
            "f" to ReviewServeCheck.check(1, 2, null, null),
            "g" to ReviewServeCheck.check(2, 2, null, null),
            // A single point with another server in a game that agrees.
            "h" to ReviewServeCheck.check(2, 1, null, null),
        )
        val placed = ReviewServeCheck.places(ids, checks)
        // d has no detected server: it does not end the run of c. The run goes on over the game end.
        assertEquals(listOf(null, null, "Server from here", null, null, null, null, "Server"), ids.map { ReviewServeCheck.tag(placed.getValue(it)) })
        assertEquals("Server", ReviewServeCheck.tag(placed.getValue("c"), short = true))
        assertEquals(" · 2 server", ReviewServeCheck.headerText(placed.values))
        assertEquals("", ReviewServeCheck.headerText(listOf(placed.getValue("a"))))
        val number = { id: String -> ids.indexOf(id) + 1 }
        assertEquals("Server order breaks here: a game may be missing or extra before.", ReviewServeCheck.noteText("c", placed.getValue("c"), number))
        assertEquals("The server order broke at point 3.", ReviewServeCheck.noteText("f", placed.getValue("f"), number))
        assertEquals("Only this point has another server: check this point.", ReviewServeCheck.noteText("h", placed.getValue("h"), number))
        assertEquals(" ", ReviewServeCheck.noteText("a", placed.getValue("a"), number))
    }

    @Test
    fun `a reviewed one-off server error does not hide the next run`() {
        // b is a one-off detection error that the user reviewed; c and d start a new run (a missed game end).
        val ids = listOf("a", "b", "c", "d", "e")
        val checks = mapOf(
            "a" to ReviewServeCheck.check(1, 1, null, null),
            "b" to ReviewServeCheck.check(1, 2, null, null),
            "c" to ReviewServeCheck.check(2, 1, null, null),
            "d" to ReviewServeCheck.check(2, 1, null, null),
            "e" to ReviewServeCheck.check(2, 2, null, null),
        )
        // Not reviewed: b starts the run, so c has no mark of its own.
        assertEquals(listOf(null, "Server from here", null, null, null), ids.map { ReviewServeCheck.tag(ReviewServeCheck.places(ids, checks).getValue(it)) })
        // Reviewed: b has no mark, and the run of c shows.
        val placed = ReviewServeCheck.places(ids, checks, reviewed = setOf("a", "b"))
        assertEquals(listOf(null, null, "Server from here", null, null), ids.map { ReviewServeCheck.tag(placed.getValue(it)) })
        assertEquals("The server order broke at point 3.", ReviewServeCheck.noteText("d", placed.getValue("d")) { ids.indexOf(it) + 1 })
        // The selected point b still says what the detection saw.
        assertTrue(placed.getValue("b").serverOff)
        // A reviewed point inside a run ends it: the next point that does not agree gets its own mark.
        val moved = ReviewServeCheck.places(ids, checks, reviewed = setOf("c"))
        assertEquals(listOf(null, "Server", null, "Server", null), ids.map { ReviewServeCheck.tag(moved.getValue(it)) })
    }

    @Test
    fun `the side line says what the detection saw`() {
        assertEquals("Serve side: deuce", ReviewServeCheck.sideText(ServeSide.DEUCE, null))
        assertEquals("Serve side: deuce", ReviewServeCheck.sideText(ServeSide.DEUCE, ServeSide.DEUCE))
        assertEquals("Serve side: deuce · the detection saw ad", ReviewServeCheck.sideText(ServeSide.DEUCE, ServeSide.AD))
        assertEquals("Serve side: not known in the score · the detection saw ad", ReviewServeCheck.sideText(null, ServeSide.AD))
        assertEquals(" ", ReviewServeCheck.sideText(null, null))
    }

    @Test
    fun `the review host reads the detected side from the serveSide of a result row`() {
        val rows = org.litvin.autodetect.DetectJson.mapper.readValue(
            """{"rallies": [{"start": 1.0, "end": 9.0, "serveSide": "ad"}, {"start": 20.0, "end": 29.0, "serveSide": null}, {"start": 40.0, "end": 49.0}]}""",
            org.litvin.autodetect.DetectResult::class.java,
        ).rallies
        val host = object : ReviewHost {
            override val players = org.litvin.ui.tabs.points.ui.ScorePlayers("A", "B")
            override fun points() = emptyList<org.litvin.points.PointV1>()
            override fun winnerOf(pointId: String) = org.litvin.scoring.Outcome.NONE
            override fun nearPlayerOf(pointId: String): Int? = null
            override fun setWinner(pointId: String, winner: org.litvin.scoring.Outcome) = Unit
            override fun setBounds(pointId: String, startMs: Long, endMs: Long) = false
            override fun deletePoint(pointId: String) = Unit
            override fun addPoint(startMs: Long, endMs: Long): String? = null
            override fun markChecked(pointIds: Collection<String>) = Unit
            override fun swapWinners(pointIds: Set<String>) = Unit
            override fun detectionOf(pointId: String) = rows[pointId.toInt()]
        }
        assertEquals(listOf(ServeSide.AD, null, null), (0..2).map { host.detectedServeSideOf(it.toString()) })
    }
}
