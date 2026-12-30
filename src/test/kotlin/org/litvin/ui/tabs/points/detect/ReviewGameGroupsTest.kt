package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.ui.tabs.points.detect.ReviewGameFit.State
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewGameGroupsTest {
    private fun game(state: State, vararg ids: String, winner: Int? = null) =
        ReviewGameFit.Game(ids.toList(), 1, state, winner = winner)

    @Test
    fun `each point goes into its game, and a point of no game goes into the game before it`() {
        val layout = ReviewGameGroups.layout(
            listOf("a", "b", "x", "c", "d"),
            listOf(game(State.FITS, "a", "b"), game(State.CHECK, "c", "d"), game(State.CHECK, "gone")),
        )
        // The third game has no point of the list: it does not show
        assertEquals(listOf(1, 2), layout.groups.map { it.number })
        assertEquals(listOf("a", "c"), layout.groups.map { it.key })
        assertEquals(1, layout.groupOf("x")?.number)
        assertEquals(listOf("a", "b", "x"), layout.idsOf(layout.groups[0]))
        assertNull(layout.groupOf("nothing"))
        // A row to check goes into the game of the point after it; after the last point, into the last game
        val starts = listOf(0L to "a", 10L to "b", 20L to "x", 30L to "c", 40L to "d")
        assertEquals(2, ReviewGameGroups.groupAt(25, starts, layout)?.number)
        assertEquals(1, ReviewGameGroups.groupAt(20, starts, layout)?.number)
        assertEquals(2, ReviewGameGroups.groupAt(99, starts, layout)?.number)
    }

    @Test
    fun `a game that fits is closed, a choice of the user stays while the state stays, and a game that starts to fit closes`() {
        val check = ReviewGameGroups.layout(listOf("a", "b"), listOf(game(State.CHECK, "a", "b")))
        val fits = ReviewGameGroups.layout(listOf("a", "b"), listOf(game(State.FITS, "a", "b", winner = 1)))
        val opened = ReviewGameGroups.Opened()
        assertTrue(opened.isOpen(check.groups.single()))
        assertFalse(opened.isOpen(fits.groups.single()))
        opened.set(fits.groups.single(), true)
        assertTrue(opened.isOpen(fits.groups.single()))
        // The user closes the game to check; it starts to fit: it stays closed. It does not fit again: it opens.
        opened.set(check.groups.single(), false)
        assertFalse(opened.isOpen(check.groups.single()))
        val other = ReviewGameGroups.Opened()
        other.set(check.groups.single(), true)
        assertFalse(other.isOpen(fits.groups.single()), "a game that starts to fit closes")
        assertEquals(setOf("a"), ReviewGameGroups.nowFitting(check, fits))
        assertEquals(emptySet(), ReviewGameGroups.nowFitting(fits, fits))
        assertEquals(emptySet(), ReviewGameGroups.nowFitting(null, fits))
    }

    @Test
    fun `the header names the game, the winner and the games of the set, the server and the count, and the state`() {
        val names = mapOf(1 to "Oksana", 2 to "Dima")
        val layout = ReviewGameGroups.layout(
            listOf("a", "b", "c"),
            listOf(game(State.FITS, "a", winner = 2), game(State.FITS, "b", winner = 1), game(State.CHECK, "c")),
        )
        val (first, second, third) = layout.groups
        // The games come from the game end of the project score, when it has the same winner
        assertEquals("Game 1 · Dima 2–1", ReviewGameGroups.title(first, names::getValue, ReviewGameMarks.Mark(2, 2, 1)))
        assertEquals("Game 1 · Dima", ReviewGameGroups.title(first, names::getValue, ReviewGameMarks.Mark(1, 2, 1)))
        assertEquals("Game 2 · Oksana", ReviewGameGroups.title(second, names::getValue))
        assertEquals("Game 3", ReviewGameGroups.title(third, names::getValue))
        assertEquals("Oksana serves · 6 points", ReviewGameGroups.detail(first, 6, names::getValue))
        assertEquals("1 point", ReviewGameGroups.detail(first.copy(game = first.game.copy(server = null)), 1, names::getValue))
        assertEquals("Score fits", ReviewGameGroups.stateText(first, fitsNow = false))
        assertEquals("Score fits now", ReviewGameGroups.stateText(first, fitsNow = true))
        assertEquals("Check", ReviewGameGroups.stateText(third, fitsNow = false))
        assertEquals("Game 3 · Oksana serves · 4 points · Check · open", ReviewGameGroups.accessibleText(
            ReviewGameGroups.title(third, names::getValue), ReviewGameGroups.detail(third, 4, names::getValue), "Check", open = true,
        ))
    }

    @Test
    fun `the end of the review accepts the open points of the games that fit, and a game that stops to fit loses the marks`() {
        fun point(id: String, mark: AutoMarkV1?) = PointV1(id = id, startMs = 0, endMs = 1, auto = mark)
        val ids = listOf("a", "b", "c", "d")
        val fits = ReviewGameGroups.layout(ids, listOf(game(State.FITS, "a", "b", winner = 1), game(State.CHECK, "c", "d")))
        val points = listOf(point("a", AutoMarkV1()), point("b", AutoMarkV1(checked = true)), point("c", AutoMarkV1()), point("d", null))
        // Only the open automatic point of the game that fits; the checked point and the game to check stay as they are
        assertEquals(setOf("a"), ReviewGameGroups.toAccept(fits, points))
        assertEquals(setOf("a"), ReviewGameGroups.toAccept(fits, points, fits.groups[0]))
        assertEquals(emptySet(), ReviewGameGroups.toAccept(fits, points, fits.groups[1]))
        // A point with the mark already is not accepted again
        val marked = listOf(point("a", AutoMarkV1(gameAccepted = true))) + points.drop(1)
        assertEquals(emptySet(), ReviewGameGroups.toAccept(fits, marked))
        // The game does not fit any more: its marks go. A game that did not fit before keeps its marks.
        val check = ReviewGameGroups.layout(ids, listOf(game(State.CHECK, "a", "b"), game(State.CHECK, "c", "d")))
        assertEquals(setOf("a"), ReviewGameGroups.toUnaccept(fits, check, marked))
        assertEquals(emptySet(), ReviewGameGroups.toUnaccept(check, check, marked))
        assertEquals(emptySet(), ReviewGameGroups.toUnaccept(null, check, marked))
        assertEquals(emptySet(), ReviewGameGroups.toUnaccept(fits, fits, marked))
    }
}
