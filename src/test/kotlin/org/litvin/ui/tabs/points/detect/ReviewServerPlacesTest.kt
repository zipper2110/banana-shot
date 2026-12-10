package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.ui.tabs.points.detect.ReviewServerPlaces.Kind
import org.litvin.ui.tabs.points.detect.ReviewServerPlaces.Place
import kotlin.test.assertEquals

/** One rule for the server places of the list, the check panel and "Go" (the game 11 report, 2026-12-10). */
class ReviewServerPlacesTest {
    private val ids = listOf("a", "b", "c", "d", "e", "f")
    private val places = mapOf(
        "a" to ReviewGameMarks.Place(0), "b" to ReviewGameMarks.Place(0), "c" to ReviewGameMarks.Place(1),
        "d" to ReviewGameMarks.Place(1), "e" to ReviewGameMarks.Place(1), "f" to ReviewGameMarks.Place(2),
    )

    private fun item(firstDisagree: Int, game: Int) = ReviewGameCheck.Item(game, game, 2, firstDisagree, firstDisagree, ids[firstDisagree])

    @Test
    fun `a change inside a game and the check item of the same game are one place`() {
        val detected = mapOf("a" to 1, "b" to 1, "c" to 2, "d" to 1, "e" to 1, "f" to 2)
        val out = ReviewServerPlaces.of(ids, ids.size, detected, places, listOf(item(3, 2)), emptySet())
        assertEquals(listOf(Place("d", 3, Kind.MID_GAME, 2, from = 2, to = 1)), out)
    }

    @Test
    fun `a check item with no change inside a game is a flipped place, and a closed place goes away`() {
        val detected = mapOf("a" to 1, "b" to 1, "c" to 1, "d" to 1, "e" to 1, "f" to 2)
        val out = ReviewServerPlaces.of(ids, ids.size, detected, places, listOf(item(2, 2)), emptySet())
        assertEquals(listOf(Place("c", 2, Kind.FLIPPED, 2)), out)
        assertEquals(emptyList(), ReviewServerPlaces.of(ids, ids.size, detected, places, listOf(item(2, 2)), setOf("c")))
    }

    @Test
    fun `a server set by hand at the place is the truth, and an override in the game is named`() {
        val detected = mapOf("a" to 1, "b" to 1, "c" to 2, "d" to 1, "e" to 1, "f" to 2)
        assertEquals(emptyList(), ReviewServerPlaces.of(ids, ids.size, detected, places, emptyList(), emptySet(), handServers = setOf("d")))
        // An override after c (in game 2, the game of d) is named; an override after a (game 1) is not.
        assertEquals(2, ReviewServerPlaces.of(ids, ids.size, detected, places, emptyList(), emptySet(), overrides = setOf("c")).single().overrideAt)
        assertEquals(null, ReviewServerPlaces.of(ids, ids.size, detected, places, emptyList(), emptySet(), overrides = setOf("a")).single().overrideAt)
    }

    @Test
    fun `a change after the first point with no winner is not a place`() {
        val detected = mapOf("a" to 1, "b" to 1, "c" to 2, "d" to 1, "e" to 1, "f" to 2)
        assertEquals(emptyList(), ReviewServerPlaces.of(ids, 3, detected, places, emptyList(), emptySet()))
    }
}
