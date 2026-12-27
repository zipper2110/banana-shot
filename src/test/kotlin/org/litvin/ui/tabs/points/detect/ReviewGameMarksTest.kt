package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoringEngine
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
        assertEquals(ReviewGameMarks.Place(1, gameInSet = 1), places["p4"])
        assertEquals(ReviewGameMarks.Place(11, gameInSet = 11), places["p47"])
        assertEquals(listOf(0, 1, 2), (48..50).map { places.getValue("p$it").tiebreakPoint })
        assertEquals(12, places.getValue("p48").game)
        assertEquals(0 to 12, places.getValue("p48").let { it.set to it.gameInSet })      // A197 item 33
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

    // ---- A197 item 32: the serve check of the score ----

    private val near = ReviewGameMarks.Seen(true, ServeSide.DEUCE)
    private val nearAd = ReviewGameMarks.Seen(true, ServeSide.AD)
    private val far = ReviewGameMarks.Seen(false, ServeSide.DEUCE)

    @Test
    fun `the serve check marks the odd server end of a game against the majority, and the end across games never`() {
        val ids = listOf("a", "b", "c", "d", "e", "f", "g")
        val places = mapOf(
            "a" to ReviewGameMarks.Place(0), "b" to ReviewGameMarks.Place(0), "c" to ReviewGameMarks.Place(0),
            "d" to ReviewGameMarks.Place(0), "e" to ReviewGameMarks.Place(1), "f" to ReviewGameMarks.Place(2),
            "g" to ReviewGameMarks.Place(2),
        )
        // Game 0: b is the odd one against all sure points of the game (a, c and d near); e: one point, no check;
        // game 2: f near and g far, a tie: no warning (the user, 2026-12-17)
        val seen = mapOf("a" to near, "b" to far, "c" to near, "d" to near, "e" to far, "f" to near, "g" to far)
        val end = listOf(ReviewGameMarks.ServeProblem.END)
        assertEquals(mapOf("b" to end), ReviewGameMarks.serveCheck(ids, seen, emptyMap(), places))
        // The user's match (2026-12-17): a wrong far end at the first point of the game and the right near end after it.
        // Only the first point gets the warning, not the right points after it.
        val first = mapOf("a" to far, "b" to near, "c" to near, "d" to near)
        assertEquals(mapOf("a" to end), ReviewGameMarks.serveCheck(ids.take(4), first, emptyMap(), places))
        // A 1-1 tie: no warning
        assertEquals(emptyMap(), ReviewGameMarks.serveCheck(ids.take(2), mapOf("a" to far, "b" to near), emptyMap(), places))
    }

    @Test
    fun `the serve check has no end check in a tie-break, and a side check only where the score side is known`() {
        val ids = listOf("a", "b", "c")
        val places = mapOf(
            "a" to ReviewGameMarks.Place(12, 0), "b" to ReviewGameMarks.Place(12, 1), "c" to ReviewGameMarks.Place(12, 2),
        )
        val seen = mapOf("a" to near, "b" to far, "c" to nearAd)
        val sides = mapOf("a" to ServeSide.DEUCE, "b" to null, "c" to ServeSide.DEUCE)
        // a agrees; b: the side of the score is not known; c: ad, but the score expects deuce
        assertEquals(mapOf("c" to listOf(ReviewGameMarks.ServeProblem.SIDE)), ReviewGameMarks.serveCheck(ids, seen, sides, places))
        assertEquals(emptyMap(), ReviewGameMarks.serveCheck(ids, emptyMap(), sides, places))
    }

    // ---- A197 item 33: the check across games ----

    /** One sure point for each game of one set: the ids g0, g1…, the server of the score alternates from player 1. */
    private fun gameIds(count: Int) = (0 until count).map { "g$it" }

    private fun places(ids: List<String>) = ids.mapIndexed { i, id -> id to ReviewGameMarks.Place(i, gameInSet = i) }.toMap()

    private fun servers(ids: List<String>) = ids.mapIndexed { i, id -> id to (if (i % 2 == 0) 1 else 2) }.toMap()

    private fun seenNear(vararg near: Boolean) = near.mapIndexed { i, n -> "g$i" to ReviewGameMarks.Seen(n, ServeSide.DEUCE) }.toMap()

    @Test
    fun `the check across games is quiet when the players change ends after games 1, 3 and 5`() {
        val ids = gameIds(6)
        // Player 1 near in game 1; the server ends by the rules: near, near, far, far, near, near
        val seen = seenNear(true, true, false, false, true, true)
        assertNull(ReviewGameMarks.endsCheck(ids, seen, servers(ids), places(ids), "g0", 1))
        // The same with player 2 as the first server at the far end
        val farFirst = seenNear(false, false, true, true, false, false)
        assertNull(ReviewGameMarks.endsCheck(ids, farFirst, servers(ids).mapValues { 3 - it.value }, places(ids), "g0", 2))
    }

    /** The score of the real games [real] (ids g0, g1…) without the games [missing]; [near]: the end of the server. */
    private fun scoreOf(near: List<Boolean>, vararg missing: Int): Triple<List<String>, Map<String, ReviewGameMarks.Seen>, Map<String, ReviewGameMarks.Place>> {
        val ids = near.indices.filter { it !in missing }.map { "g$it" }
        val seen = ids.associateWith { ReviewGameMarks.Seen(near[it.drop(1).toInt()], ServeSide.DEUCE) }
        return Triple(ids, seen, places(ids))
    }

    private fun stayedAt(id: String, game: Int) = ReviewGameMarks.Switch(id, game, changes = false)

    @Test
    fun `players that stop changing ends give one warning, then the check goes on with the ends kept (item 34)`() {
        // The m1001 type: the players change ends after game 1 and then never again. The server end alternates from game 3.
        val real = listOf(true, true, false, true, false, true, false, true)
        val (ids, seen, places) = scoreOf(real)
        assertEquals(ReviewGameMarks.EndsWarning("g3", standard = true, expectedChange = true), ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1))
        val stayed = listOf(stayedAt("g3", 3))
        assertNull(ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1, stayed))
        // A game that is missing in the score after the switch still gives a warning (the first game after it)
        val (gone, goneSeen, gonePlaces) = scoreOf(real, 5)
        assertEquals(
            ReviewGameMarks.EndsWarning("g6", standard = false),
            ReviewGameMarks.endsCheck(gone, goneSeen, servers(gone), gonePlaces, "g0", 1, stayed),
        )
    }

    @Test
    fun `players that change ends again after a switch get They changed ends here, and the rules again after it (item 34)`() {
        // One missed change after game 3, then the changes of the rules again (after game 5, game 7)
        val real = listOf(true, true, false, true, false, false, true, true)
        val (ids, seen, places) = scoreOf(real)
        val stayed = listOf(stayedAt("g3", 3))
        assertEquals(ReviewGameMarks.EndsWarning("g5", standard = false), ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1, stayed))
        val changed = stayed + ReviewGameMarks.Switch("g5", 5, changes = true)
        assertNull(ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1, changed))
        // A switch whose point is gone counts at its saved game
        assertNull(ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1, listOf(stayedAt("x", 3), ReviewGameMarks.Switch("g5", 5, true))))
    }

    @Test
    fun `the check across games uses the majority of the sure points of a game, so one wrong end gives no warning (Part B)`() {
        // Games 0 to 2 by the rules (server ends near, near, far); 3 sure points in game 2
        val ids = listOf("g0", "g1", "a", "b", "c")
        val places = mapOf(
            "g0" to ReviewGameMarks.Place(0, gameInSet = 0), "g1" to ReviewGameMarks.Place(1, gameInSet = 1),
            "a" to ReviewGameMarks.Place(2, gameInSet = 2), "b" to ReviewGameMarks.Place(2, gameInSet = 2), "c" to ReviewGameMarks.Place(2, gameInSet = 2),
        )
        val servers = mapOf("g0" to 1, "g1" to 2, "a" to 1, "b" to 1, "c" to 1)
        fun seen(a: Boolean, b: Boolean, c: Boolean) =
            mapOf("g0" to true, "g1" to true, "a" to a, "b" to b, "c" to c).mapValues { ReviewGameMarks.Seen(it.value, ServeSide.DEUCE) }
        // The first point of game 2 has a wrong end (the m1016 58:46 type): the other two agree with the rules
        assertNull(ReviewGameMarks.endsCheck(ids, seen(true, false, false), servers, places, "g0", 1))
        // Two of three points at the other end: the warning is at the first of them
        assertEquals("b", ReviewGameMarks.endsCheck(ids, seen(false, true, true), servers, places, "g0", 1)?.point)
        // A tie of two points: the first point decides
        val two = ids - "c"
        assertNull(ReviewGameMarks.endsCheck(two, seen(false, true, true), servers, places, "g0", 1))
        assertEquals("a", ReviewGameMarks.endsCheck(two, seen(true, false, true), servers, places, "g0", 1)?.point)
        // A switch follows the majority of its game, not a wrong end at its own point: the players changed ends after
        // game 2 (not by the rules), and the user answers at the point a, whose seen end is wrong
        val stayed = seen(false, true, true)
        assertEquals("b", ReviewGameMarks.endsCheck(ids, stayed, servers, places, "g0", 1)?.point)
        assertNull(ReviewGameMarks.endsCheck(ids, stayed, servers, places, "g0", 1, listOf(ReviewGameMarks.Switch("a", 2, changes = false))))
    }

    @Test
    fun `the end of the first server comes from the majority of its game, so a wrong end at the answered point gives no warning`() {
        // The user's match (2026-12-17): player 1 serves game 0 at the near end; the run saw the far end at the first
        // point a (wrong) and the near end at b and c. After game 0 the players change ends: player 2 serves near.
        val ids = listOf("a", "b", "c", "g1")
        val places = mapOf(
            "a" to ReviewGameMarks.Place(0, gameInSet = 0), "b" to ReviewGameMarks.Place(0, gameInSet = 0),
            "c" to ReviewGameMarks.Place(0, gameInSet = 0), "g1" to ReviewGameMarks.Place(1, gameInSet = 1),
        )
        val servers = mapOf("a" to 1, "b" to 1, "c" to 1, "g1" to 2)
        val seen = mapOf("a" to far, "b" to near, "c" to near, "g1" to near)
        assertNull(ReviewGameMarks.endsCheck(ids, seen, servers, places, "a", 1))
        // On a tie in the game of the answer, the end at the answered point decides, as before
        val tie = mapOf("a" to far, "b" to near, "g1" to far)
        assertNull(ReviewGameMarks.endsCheck(ids - "c", tie, servers, places, "a", 1))
    }

    /**
     * The server end in each game (g0, g1…) when the players change ends after the games (counted from 0) [changesAfter]:
     * player 1 serves g0 at the near end, and the server alternates each game.
     */
    private fun serverNear(count: Int, vararg changesAfter: Int): List<Boolean> {
        var p1Near = true
        return (0 until count).map { game ->
            val near = if (game % 2 == 0) p1Near else !p1Near
            if (game in changesAfter) p1Near = !p1Near
            near
        }
    }

    @Test
    fun `players that did not change ends after game 1 get the answer, and the normal change after game 3 gives no warning (2026-12-27)`() {
        // The user's doubles set: no change after game 1, then the changes of the rules after games 3 and 5
        val (ids, seen, places) = scoreOf(serverNear(7, 2, 4))
        val warning = ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1)
        assertEquals(ReviewGameMarks.EndsWarning("g1", standard = true, expectedChange = true), warning)
        // The answer "Players didn't change ends": a switch with the same rule at game 2
        assertNull(ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1, listOf(ReviewGameMarks.Switch("g1", 1, changes = true))))
    }

    @Test
    fun `a dismissed warning with no answer keeps the expected ends, so the next game that does not agree warns again (2026-12-27)`() {
        val (ids, seen, places) = scoreOf(serverNear(7, 2, 4))
        // Dismiss at game 2: game 3 still does not agree with the rules, and its warning still names the missed change
        assertEquals(
            ReviewGameMarks.EndsWarning("g2", standard = true, expectedChange = true),
            ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1, dismissed = setOf("g1")),
        )
        // All wrong games dismissed: no warning
        val all = setOf("g1", "g2", "g3", "g4", "g5", "g6")
        assertNull(ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1, dismissed = all))
        // An old record (2026-12-17 to 2026-12-26): Dismiss added a switch and the dismissed point; no warning, as before
        assertNull(ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1, listOf(ReviewGameMarks.Switch("g1", 1, changes = true)), setOf("g1")))
    }

    @Test
    fun `a change of ends that the rule does not expect gives the warning with no expected change (Players changed ends)`() {
        // The changes after game 1 (by the rules) and after game 2 (not by the rules)
        val (ids, seen, places) = scoreOf(serverNear(5, 0, 1))
        assertEquals(ReviewGameMarks.EndsWarning("g2", standard = true, expectedChange = false), ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1))
        // With the kept ends after a switch, each change is one that the rule does not expect
        val kept = listOf(true, true, false, true, false, false)
        val (keptIds, keptSeen, keptPlaces) = scoreOf(kept)
        assertEquals(
            ReviewGameMarks.EndsWarning("g5", standard = false, expectedChange = false),
            ReviewGameMarks.endsCheck(keptIds, keptSeen, servers(keptIds), keptPlaces, "g0", 1, listOf(stayedAt("g3", 3))),
        )
    }

    @Test
    fun `a game that is missing in the score gives a warning`() {
        // The real games 0 to 4 by the rules; the score has no point of the real game 1
        val (ids, seen, places) = scoreOf(listOf(true, true, false, false, true), 1)
        assertEquals("g2", ReviewGameMarks.endsCheck(ids, seen, servers(ids), places, "g0", 1)?.point)
    }
}
