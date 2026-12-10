package org.litvin.ui.tabs.points.detect

/**
 * The places where the server of the score and the detected server do not agree (the user, 2026-12-10, gap-program.md
 * "Server markers" and the game 11 report). One rule for the list mark (a red row with a warning sign), the check panel
 * and its "Go" button, so the three show the same places:
 * - [Kind.MID_GAME]: the detected server changes inside a game of the score ([ReviewGameMarks.midGame]). A point is
 *   probably missing in the game, or a winner is wrong.
 * - [Kind.FLIPPED]: a run of points of a game where the detected server does not agree with the server of the score,
 *   with no change inside the game ([ReviewGameCheck]): a game end is probably missing or extra before it. A game that
 *   has a [Kind.MID_GAME] place gets no second place.
 * The review state does not count: these are errors of the score, not of one point. The user closes a place with "No
 * point is missing here".
 */
internal object ReviewServerPlaces {
    enum class Kind { MID_GAME, FLIPPED }

    /**
     * A place at the point [pointId] (list index [index]) in game [game] (1 is the first game). [from] and [to]: the
     * detected servers before and at the place, for [Kind.MID_GAME].
     */
    data class Place(val pointId: String, val index: Int, val kind: Kind, val game: Int, val from: Int? = null, val to: Int? = null)

    /**
     * The places of the points [ids] (list order). [decided]: the count of points from the start up to the first point
     * with no winner; a change after it is not checked. [detected]: the detected server of each point. [places]: the
     * game of each point in the score. [items]: the items of the game check. [closed]: the point ids that the user
     * closed.
     */
    fun of(
        ids: List<String>,
        decided: Int,
        detected: Map<String, Int?>,
        places: Map<String, ReviewGameMarks.Place>,
        items: List<ReviewGameCheck.Item>,
        closed: Set<String>,
    ): List<Place> {
        val out = ArrayList<Place>()
        val index = ids.withIndex().associate { (i, id) -> id to i }
        ReviewGameMarks.midGame(ids.take(decided), detected, places).forEach { id ->
            val at = index.getValue(id)
            val game = places.getValue(id).game
            val from = (at - 1 downTo 0).map { ids[it] }.firstOrNull { places[it]?.game == game && detected[it] != null }?.let { detected[it] }
            out += Place(id, at, Kind.MID_GAME, game + 1, from, detected[id])
        }
        val midGames = out.map { it.game }.toSet()
        items.forEach { item ->
            val id = ids.getOrNull(item.firstDisagree) ?: return@forEach
            val game = places[id]?.game?.plus(1) ?: item.firstGame
            if (game !in midGames && out.none { it.pointId == id }) out += Place(id, item.firstDisagree, Kind.FLIPPED, game)
        }
        return out.filter { it.pointId !in closed }.sortedBy { it.index }
    }
}
