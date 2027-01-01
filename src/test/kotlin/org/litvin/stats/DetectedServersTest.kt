package org.litvin.stats

import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DetectedServersTest {
    private fun clip(i: Int) = PointV1(id = "c$i", startMs = i * 10_000, endMs = i * 10_000 + 8_000, auto = AutoMarkV1(nearPlayer = 1))

    private fun state(games: Int) = ScoringEngine.MatchState(0, 0, games, 0, 0, 0, null, null, false)

    /** 3 games of 2 points: the score says [score], the detection sees [seen] serving at each point. */
    private fun servers(score: List<Int>, seen: List<Int?>): DetectedServers {
        val clips = (0 until 6).map(::clip)
        val timeline = ScoringEngine.Timeline(
            initial = state(0),
            statesAfterPoint = listOf(0, 1, 1, 2, 2, 3).map(::state),
            setsAfterPoint = List(6) { emptyList() },
            serverOfPoint = score,
        )
        val facts = DetectionFacts(
            shots = seen.mapIndexedNotNull { i, p -> p?.let { FactShot(t = i * 10.0 + 0.1, side = if (it == 1) "near" else "far", serve = 1) } },
        )
        return DetectedServers.of(facts, clips, timeline)
    }

    @Test
    fun `two games in a row with the other server change the servers and give the warning`() {
        val result = servers(listOf(1, 1, 2, 2, 1, 1), listOf(1, 1, 1, 1, 2, 2))
        assertEquals(listOf(1, 1, 1, 1, 2, 2), result.servers)
        assertEquals(2, result.swapFrom)
    }

    @Test
    fun `one detected serve does not decide a game, and one game does not give the warning`() {
        val result = servers(listOf(1, 1, 2, 2, 1, 1), listOf(1, 1, 1, null, 1, 1))
        assertEquals(listOf(1, 1, 2, 2, 1, 1), result.servers)       // game 2: 1 serve, the nearest games agree
        assertNull(result.swapFrom)
        val one = servers(listOf(1, 1, 2, 2, 1, 1), listOf(1, 1, 1, 1, 1, 1))
        assertEquals(listOf(1, 1, 1, 1, 1, 1), one.servers)
        assertNull(one.swapFrom)
    }

    @Test
    fun `the button of the note sets a normal server mark, and no mark when the score already has that server`() {
        // Player 1 wins 8 points: two games, player 1 serves the first game from the mark on the first point
        val clips = (0 until 8).map(::clip)
        val score = ScoreV1(outcomes = clips.associate { it.id to Outcome.P1 }, serverMarks = mapOf("c0" to Outcome.P1))

        // Player 1 serves the second game too: a mark on its first point
        val marked = ServerMarkFix.withServer(clips, score, 4, 1)
        assertEquals(mapOf("c0" to Outcome.P1, "c4" to Outcome.P1), marked.serverMarks)
        assertEquals(score.outcomes, marked.outcomes)

        // Player 2 already serves the second game: nothing changes
        assertEquals(score, ServerMarkFix.withServer(clips, score, 4, 2))
    }
}
