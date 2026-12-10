package org.litvin.ui.tabs.points.detect

import org.litvin.scoring.ScoringEngine

/**
 * The game ends and the set ends of the points list of the review window (the user, 2026-12-10, gap-program.md "Game
 * markers"). They come from the score of the project (the same score as the scoreboard), so they move at once when the
 * user changes a winner, deletes a point, or adds a point.
 */
internal object ReviewGameMarks {
    /**
     * The end of a game after a point. [winner]: player 1 or 2. [won] and [lost]: the games of the winner and of the
     * other player in the set after this game. [set]: the number of the set that this game ends, or null when the set
     * continues. Then [won] and [lost] are the games of the set.
     */
    data class Mark(val winner: Int, val won: Int, val lost: Int, val set: Int? = null)

    /**
     * The place of a point in the score ("Server markers"): [game] counts the games of the match from 0. [tiebreakPoint]
     * is the count of the points of the tie-break before this point, or null when the point is not in a tie-break.
     */
    data class Place(val game: Int, val tiebreakPoint: Int? = null)

    /** The places of the points of [timeline], by point id. [ids] are the ids of the points in the order of the timeline. */
    fun places(ids: List<String>, timeline: ScoringEngine.Timeline): Map<String, Place> {
        val places = LinkedHashMap<String, Place>()
        var game = 0
        timeline.statesAfterPoint.forEachIndexed { index, after ->
            val id = ids.getOrNull(index) ?: return@forEachIndexed
            val before = timeline.stateBefore(index)
            places[id] = Place(game, (before.p1Pts + before.p2Pts).takeIf { before.isTiebreak })
            val games = { s: ScoringEngine.MatchState -> s.gamesP1 + s.gamesP2 + 100 * (s.setsP1 + s.setsP2) }
            if (games(after) != games(before)) game++
        }
        return places
    }

    /**
     * The points where the detected server changes inside a game ("Server markers"): the server of a game does not
     * change, so the score is not correct there or points are missing. [ids] in list order; [servers]: the detected
     * server of each point (a point with no detected server is skipped). Each point is compared with the point before
     * it that has a detected server, when the two are in the same game. In a tie-break the server changes after the
     * first point and then after each 2 points: only a change at another place counts. A game has one mark at most, at
     * its first change: one wrong detected server (a change and a change back) gives one red row, not two.
     */
    fun midGame(ids: List<String>, servers: Map<String, Int?>, places: Map<String, Place>): Set<String> {
        val out = LinkedHashSet<String>()
        val marked = HashSet<Int>()
        var last: Pair<Int, Place>? = null
        for (id in ids) {
            val server = servers[id] ?: continue
            val place = places[id] ?: continue
            last?.let { (lastServer, lastPlace) ->
                if (lastPlace.game == place.game && server != lastServer) {
                    val a = lastPlace.tiebreakPoint
                    val b = place.tiebreakPoint
                    // The tie-break point k is served by the first server when (k + 1) / 2 is even.
                    val expected = a != null && b != null && ((a + 1) / 2) % 2 != ((b + 1) / 2) % 2
                    if (!expected && marked.add(place.game)) out += id
                }
            }
            last = server to place
        }
        return out
    }

    /** The marks of the points of [timeline], by point id. [ids] are the ids of the points in the order of the timeline. */
    fun of(ids: List<String>, timeline: ScoringEngine.Timeline): Map<String, Mark> {
        val marks = LinkedHashMap<String, Mark>()
        timeline.statesAfterPoint.forEachIndexed { index, after ->
            val id = ids.getOrNull(index) ?: return@forEachIndexed
            val before = timeline.stateBefore(index)
            val sets = after.setsP1 + after.setsP2
            if (sets > before.setsP1 + before.setsP2) {
                val winner = if (after.setsP1 > before.setsP1) 1 else 2
                val score = timeline.setsAfterPoint.getOrNull(index)?.lastOrNull() ?: return@forEachIndexed
                val (mine, other) = if (winner == 1) score.p1 to score.p2 else score.p2 to score.p1
                marks[id] = Mark(winner, mine, other, sets)
            } else if (after.gamesP1 + after.gamesP2 > before.gamesP1 + before.gamesP2) {
                val winner = if (after.gamesP1 > before.gamesP1) 1 else 2
                val (mine, other) = if (winner == 1) after.gamesP1 to after.gamesP2 else after.gamesP2 to after.gamesP1
                marks[id] = Mark(winner, mine, other)
            }
        }
        return marks
    }

    /**
     * The marks that the list shows. The score after a point with no winner is not known, so the marks stop at the first
     * point of [ids] (the list order) that has no winner. [decided] tells for each point of [ids] if it has a winner or
     * needs none (a serve fault).
     */
    fun shown(ids: List<String>, decided: List<Boolean>, marks: Map<String, Mark>): Map<String, Mark> {
        val stop = decided.indexOfFirst { !it }.takeIf { it >= 0 } ?: ids.size
        return ids.take(stop).mapNotNull { id -> marks[id]?.let { id to it } }.toMap()
    }
}
