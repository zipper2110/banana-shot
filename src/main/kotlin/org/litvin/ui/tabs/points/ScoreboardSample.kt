package org.litvin.ui.tabs.points

import org.litvin.OverlaySpan
import org.litvin.scoring.Sport

/**
 * The score of the scoreboard sample in the style settings, when the playhead is not on a point. The sample shows a
 * score of the sport of the project.
 */
internal object ScoreboardSample {
    /**
     * A span with a sample score.
     * - Tennis, padel, and beach tennis: 6–4, 4–3, 40–15.
     * - Table tennis: games 2–1 (11–7, 9–11, 11–6), and 7–5 in the current game. The span has the form that the
     *   engine gives for table tennis: the current game is a tiebreak, and each finished game is a set of points.
     */
    fun of(sport: Sport, p1Name: String, p2Name: String, p1ColorHex: String?, p2ColorHex: String?): OverlaySpan {
        val base = OverlaySpan(
            startMs = 0L, endMs = 1L, text = "",
            p1Name = p1Name, p2Name = p2Name,
            p1ColorHex = p1ColorHex, p2ColorHex = p2ColorHex,
            sport = sport,
        )
        if (!sport.usesRallyScoring) {
            return base.copy(p1Pts = 3, p2Pts = 1, gamesP1 = 4, gamesP2 = 3, completedSets = listOf(6 to 4))
        }
        val finished = listOf(11 to 7, 9 to 11, 11 to 6)
        return base.copy(
            isTiebreak = true,
            tbP1 = 7, tbP2 = 5,
            p1Pts = 7, p2Pts = 5,
            setsP1 = finished.count { it.first > it.second },
            setsP2 = finished.count { it.second > it.first },
            completedSets = finished,
            completedSetTiebreaks = finished.map { null },
        )
    }
}
