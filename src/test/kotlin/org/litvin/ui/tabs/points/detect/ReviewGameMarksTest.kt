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
    fun `the places count the games, and the points of a tie-break`() {
        // 12 games to 6-6 (each player wins a game in turn), then 3 points of the tie-break.
        val winners = (0 until 12).flatMap { game -> List(4) { if (game % 2 == 0) Outcome.P1 else Outcome.P2 } } +
            listOf(Outcome.P1, Outcome.P2, Outcome.P1)
        val points = winners.indices.map { PointV1(id = "p$it", startMs = it * 20_000, endMs = it * 20_000 + 10_000) }
        val outcomes = points.zip(winners).associate { (point, winner) -> point.id to winner }
        val places = ReviewGameMarks.places(points.map { it.id }, ScoringEngine.timeline(points, outcomes))
        assertEquals(ReviewGameMarks.Place(0), places["p0"])
        assertEquals(ReviewGameMarks.Place(1), places["p4"])
        assertEquals(ReviewGameMarks.Place(11), places["p47"])
        assertEquals(listOf(0, 1, 2), (48..50).map { places.getValue("p$it").tiebreakPoint })
        assertEquals(12, places.getValue("p48").game)
    }

    @Test
    fun `a detected server change inside a game is a mid-game change, and a change at a game end is not`() {
        val ids = listOf("a", "b", "c", "d", "e")
        val places = mapOf(
            "a" to ReviewGameMarks.Place(0), "b" to ReviewGameMarks.Place(0), "c" to ReviewGameMarks.Place(0),
            "d" to ReviewGameMarks.Place(1), "e" to ReviewGameMarks.Place(1),
        )
        assertEquals(emptySet(), ReviewGameMarks.midGame(ids, mapOf("a" to 1, "b" to 1, "c" to 1, "d" to 2, "e" to 2), places))
        assertEquals(setOf("b"), ReviewGameMarks.midGame(ids, mapOf("a" to 1, "b" to 2, "c" to 2, "d" to 2, "e" to 2), places))
        // One wrong detected server (b), then the server of the game again (c): one mark, at the first change.
        assertEquals(setOf("b"), ReviewGameMarks.midGame(ids, mapOf("a" to 1, "b" to 2, "c" to 1, "d" to 2, "e" to 2), places))
        // A point with no detected server is skipped: c is compared with a.
        assertEquals(setOf("c"), ReviewGameMarks.midGame(ids, mapOf("a" to 1, "b" to null, "c" to 2, "d" to 1, "e" to 1), places))
    }

    @Test
    fun `in a tie-break the server changes after the first point and then after each 2 points`() {
        val ids = (0 until 6).map { "t$it" }
        val places = ids.withIndex().associate { (k, id) -> id to ReviewGameMarks.Place(12, tiebreakPoint = k) }
        // The right order: A, B, B, A, A, B.
        val right = listOf(1, 2, 2, 1, 1, 2)
        assertEquals(emptySet(), ReviewGameMarks.midGame(ids, ids.zip(right).toMap(), places))
        // t2 changes back to A after one point: a change at a wrong place. t3 has no change where one is due: only a change counts.
        val wrong = listOf(1, 2, 1, 1, 1, 2)
        assertEquals(setOf("t2"), ReviewGameMarks.midGame(ids, ids.zip(wrong).toMap(), places))
        // With t1 not known, t2 (B) is compared with t0 (A): the server changed between them, which is right.
        assertEquals(emptySet(), ReviewGameMarks.midGame(ids, mapOf("t0" to 1, "t2" to 2, "t3" to 1), places))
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
