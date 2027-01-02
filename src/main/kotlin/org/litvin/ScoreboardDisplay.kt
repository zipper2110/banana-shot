package org.litvin

import org.litvin.shared.util.DrawnText
import org.litvin.narration.NarrationLine
import org.litvin.scoring.Sport
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.MachineFormats
import org.litvin.i18n.TextFit

/** The values that a scoreboard shows for one score state. All scoreboard styles use this model. */
data class ScoreboardDisplay(
    val player1Name: String,
    val player2Name: String,
    val player1Rgb: Int,
    val player2Rgb: Int,
    val player1PointText: String,
    val player2PointText: String,
    val player1Games: Int,
    val player2Games: Int,
    /**
     * All the finished sets of the match, in order. A scoreboard always shows every finished set:
     * the model and the styles never select or drop sets.
     */
    val completedSets: List<Pair<Int, Int>>,
    /** 1 or 2 when that player leads the current game, 0 when the points are equal. */
    val pointLeader: Int,
    /** 1 or 2 for the player who serves, 0 when the server is not known. */
    val server: Int = 0,
    /** The badge of a deciding point, for example "STAR POINT", or null. All styles show it in the same way. */
    val badge: String? = null,
    /** The "2ND SERVE" mark of a 2nd serve (B-68), or null. All styles show it next to the board, as the badge. */
    val serveMark: String? = null,
    /**
     * The tiebreak points of each completed set, in the order of [completedSets]. Null for a set without a tiebreak.
     * The list can be shorter than [completedSets].
     */
    val completedSetTiebreaks: List<Pair<Int, Int>?> = emptyList(),
    /**
     * False after the end of the match. The board then has no point column, and the games column is the last set.
     * In table tennis, the games column then has the games won.
     */
    val showsPoints: Boolean = true,
    /** The sport of the project. The "Table Tennis" style and the scoreboard settings use it. */
    val sport: Sport = Sport.TENNIS,
    /**
     * Table tennis: the points of each finished game, in order, for example 11–7 and 9–11. Empty for the other sports.
     * The usual styles do not show them. Only the "Table Tennis" style shows them small, before the games won.
     */
    val gameScores: List<Pair<Int, Int>> = emptyList(),
    /** The tag of the narrator (B-71), for example the 2nd break point, or null. */
    val tag: NarrationLine? = null,
) {
    val player1Leading: Boolean
        get() = pointLeader == 1
}

object ScoreboardComponent {
    const val DEFAULT_PLAYER1_RGB = 0x4DA3FF
    const val DEFAULT_PLAYER2_RGB = 0xFF6B6B
    val DEFAULT_PLAYER1_HEX = MachineFormats.format("#%06X", DEFAULT_PLAYER1_RGB)
    val DEFAULT_PLAYER2_HEX = MachineFormats.format("#%06X", DEFAULT_PLAYER2_RGB)
    /** The scoring settings accept names of this length. The scoreboard shortens longer names, for example from an old file. */
    const val PLAYER_NAME_MAX_CHARS = 24

    fun display(span: OverlaySpan): ScoreboardDisplay = when {
        span.sport.usesRallyScoring -> rallyDisplay(span)
        span.matchEnded && span.completedSets.isNotEmpty() -> finalDisplay(span)
        else -> liveDisplay(span)
    }

    /**
     * Table tennis (docs/table-tennis.md). The engine keeps each game as a set. The board shows the points of the
     * current game as plain numbers, and the games won in the games column. The usual styles have no columns for the
     * finished games: [ScoreboardDisplay.gameScores] has them for the "Table Tennis" style. After the end of the match,
     * the board shows the games won (for example 3–1) and no points.
     */
    private fun rallyDisplay(span: OverlaySpan): ScoreboardDisplay {
        val p1 = if (span.isTiebreak) span.tbP1 else span.p1Pts
        val p2 = if (span.isTiebreak) span.tbP2 else span.p2Pts
        val live = liveDisplay(span).copy(
            player1PointText = p1.toString(),
            player2PointText = p2.toString(),
            player1Games = span.setsP1,
            player2Games = span.setsP2,
            completedSets = emptyList(),
            completedSetTiebreaks = emptyList(),
            pointLeader = leaderOf(compareValues(p1, p2)),
            gameScores = span.completedSets,
        )
        if (!span.matchEnded || span.completedSets.isEmpty()) return live
        return live.copy(
            player1PointText = "",
            player2PointText = "",
            pointLeader = 0,
            server = 0,
            badge = null,
            serveMark = null,
            showsPoints = false,
        )
    }

    private fun leaderOf(comparison: Int): Int = when {
        comparison > 0 -> 1
        comparison < 0 -> 2
        else -> 0
    }

    /**
     * The final score after the last point. The board shows all the sets. The last set is in the games column,
     * so no empty new set shows. The points and the serve are not shown.
     */
    private fun finalDisplay(span: OverlaySpan): ScoreboardDisplay {
        val earlierSets = span.completedSets.dropLast(1)
        val lastSet = span.completedSets.last()
        return liveDisplay(span).copy(
            player1PointText = "",
            player2PointText = "",
            player1Games = lastSet.first,
            player2Games = lastSet.second,
            completedSets = earlierSets,
            completedSetTiebreaks = earlierSets.indices.map { span.completedSetTiebreaks.getOrNull(it) },
            pointLeader = 0,
            server = 0,
            badge = null,
            serveMark = null,
            showsPoints = false,
        )
    }

    private fun liveDisplay(span: OverlaySpan): ScoreboardDisplay {
        val rawP1 = span.p1Name.orEmpty().ifBlank { Sport.TENNIS.defaultSideName(1) }
        val rawP2 = span.p2Name.orEmpty().ifBlank { Sport.TENNIS.defaultSideName(2) }
        val leader = if (span.isTiebreak) {
            compareValues(span.tbP1, span.tbP2)
        } else {
            // Raw points also order the deuce states: 5-4 is advantage for player 1.
            compareValues(span.p1Pts, span.p2Pts)
        }

        return ScoreboardDisplay(
            // The composed form: the length limit counts letters, and the fonts without combining marks show them.
            player1Name = TextFit.cutToChars(DrawnText.composed(rawP1.trim()).let(DisplayFormats::upper), PLAYER_NAME_MAX_CHARS),
            player2Name = TextFit.cutToChars(DrawnText.composed(rawP2.trim()).let(DisplayFormats::upper), PLAYER_NAME_MAX_CHARS),
            player1Rgb = parseHexRgbOrDefault(span.p1ColorHex, DEFAULT_PLAYER1_RGB),
            player2Rgb = parseHexRgbOrDefault(span.p2ColorHex, DEFAULT_PLAYER2_RGB),
            player1PointText = if (span.isTiebreak) span.tbP1.toString() else pointsLabel(span.p1Pts, span.p2Pts),
            player2PointText = if (span.isTiebreak) span.tbP2.toString() else pointsLabel(span.p2Pts, span.p1Pts),
            // A set tiebreak keeps the games (for example 6–6). A match tiebreak starts at 0–0.
            player1Games = span.gamesP1,
            player2Games = span.gamesP2,
            // All the finished sets. The board never hides a set (user reports: a 3-set match with no match end).
            completedSets = span.completedSets,
            completedSetTiebreaks = span.completedSets.indices.map { span.completedSetTiebreaks.getOrNull(it) },
            pointLeader = leaderOf(leader),
            server = span.server?.takeIf { it == 1 || it == 2 } ?: 0,
            badge = span.badge?.takeIf { it.isNotBlank() },
            serveMark = span.serveMark?.takeIf { it.isNotBlank() },
            sport = span.sport,
        )
    }

    fun parseHexRgbOrDefault(hex: String?, defaultRgb: Int): Int {
        val clean = hex?.trim()?.removePrefix("#") ?: return defaultRgb
        return if (clean.length == 6) clean.toIntOrNull(16) ?: defaultRgb else defaultRgb
    }

    fun pointsLabel(mine: Int, other: Int): String {
        val base = arrayOf("0", "15", "30", "40")
        if (mine < 4 && other < 4) return base[mine.coerceIn(0, 3)]
        if (mine == other) return "40"
        return if (mine > other) "Ad" else "40"
    }
}
