package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoringEngine
import kotlin.test.assertEquals

/** The game and set ends of the review list (the user, 2026-12-10, gap-program.md "Game markers"). */
class ReviewGameMarksTest {
    private fun marks(winners: List<Outcome>): Map<String, ReviewGameMarks.Mark> {
        val points = winners.indices.map { PointV1(id = "p$it", startMs = it * 20_000, endMs = it * 20_000 + 10_000) }
        val outcomes = points.zip(winners).associate { (point, winner) -> point.id to winner }
        return ReviewGameMarks.of(points.map { it.id }, ScoringEngine.timeline(points, outcomes))
    }

    private fun games(vararg winners: Outcome) = winners.flatMap { winner -> List(4) { winner } }

    @Test
    fun `a game end has the winner and the games of the set, the winner first`() {
        val marks = marks(games(Outcome.P1, Outcome.P2, Outcome.P2))
        assertEquals(
            mapOf(
                "p3" to ReviewGameMarks.Mark(1, 1, 0),
                "p7" to ReviewGameMarks.Mark(2, 1, 1),
                "p11" to ReviewGameMarks.Mark(2, 2, 1),
            ),
            marks,
        )
    }

    @Test
    fun `a set end has the set number and the games of the set`() {
        val marks = marks(games(*Array(5) { Outcome.P1 }, Outcome.P2, Outcome.P1, Outcome.P2))
        assertEquals(ReviewGameMarks.Mark(2, 1, 5), marks["p23"])
        assertEquals(ReviewGameMarks.Mark(1, 6, 1, set = 1), marks["p27"])
        // The next game is in set 2.
        assertEquals(ReviewGameMarks.Mark(2, 1, 0), marks["p31"])
    }

    @Test
    fun `the shown marks stop at the first point with no winner, and a serve fault does not stop them`() {
        val ids = listOf("a", "b", "c", "d")
        val marks = mapOf("a" to ReviewGameMarks.Mark(1, 1, 0), "c" to ReviewGameMarks.Mark(2, 1, 1), "d" to ReviewGameMarks.Mark(1, 2, 1))
        assertEquals(marks, ReviewGameMarks.shown(ids, listOf(true, true, true, true), marks))
        assertEquals(mapOf("a" to marks["a"]), ReviewGameMarks.shown(ids, listOf(true, false, true, true), marks))
        assertEquals(emptyMap(), ReviewGameMarks.shown(ids, listOf(false, true, true, true), marks))
    }
}
