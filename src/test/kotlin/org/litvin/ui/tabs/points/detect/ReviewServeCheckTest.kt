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
        assertTrue(server.serverOff)
        assertFalse(server.sideOff)
        assertEquals(1 to 2, server.scoreServer to server.detectedServer)
        val side = ReviewServeCheck.check(1, 1, ServeSide.DEUCE, ServeSide.AD)
        assertEquals(ServeSide.DEUCE to ServeSide.AD, side.scoreSide to side.detectedSide)
        assertEquals("Server", ReviewServeCheck.tag(server))
        assertEquals("Side", ReviewServeCheck.tag(side))
        assertEquals("Server, side", ReviewServeCheck.tag(ReviewServeCheck.check(1, 2, ServeSide.DEUCE, ServeSide.AD)))
        assertNull(ReviewServeCheck.tag(ReviewServeCheck.Result()))
    }

    @Test
    fun `the header gives the counts, and the side line says what the detection saw`() {
        val results = listOf(
            ReviewServeCheck.check(1, 2, ServeSide.DEUCE, ServeSide.AD),
            ReviewServeCheck.check(1, 1, ServeSide.DEUCE, ServeSide.AD),
            ReviewServeCheck.check(1, 1, ServeSide.DEUCE, ServeSide.DEUCE),
        )
        assertEquals(" · 1 server · 2 side", ReviewServeCheck.headerText(results))
        assertEquals("", ReviewServeCheck.headerText(results.drop(2)))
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
