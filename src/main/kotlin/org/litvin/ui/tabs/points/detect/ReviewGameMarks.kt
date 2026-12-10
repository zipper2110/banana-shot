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
