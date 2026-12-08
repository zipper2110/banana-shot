package org.litvin.scoring

import com.fasterxml.jackson.annotation.JsonEnumDefaultValue
import com.fasterxml.jackson.annotation.JsonIgnore
import org.litvin.i18n.tr

/** The unit that the match is played in. */
enum class MatchStructure {
    /** Games make sets, and sets make the match. */
    @JsonEnumDefaultValue
    SETS,

    /** Games are counted without sets. The match has no end. Use it for practice games. */
    GAMES_ONLY,

    /** One tiebreak is the full match. */
    SINGLE_TIEBREAK,

    /** Points are counted 1, 2, 3 like in a tiebreak, without a points limit. The match has no end. */
    PLAIN_POINTS,

    /**
     * Points are counted 1, 2, 3 until the sum of both scores is [MatchRulesV1.totalPoints]. The side with more points wins.
     * Equal scores are a draw. Each side serves [MatchRulesV1.serveTurnPoints] points in a row. Padel Americano uses it.
     */
    TOTAL_POINTS,

    /**
     * Rally scoring of table tennis (docs/table-tennis.md). Each game is to [MatchRulesV1.tiebreakPoints] points with a
     * two-point lead. The match is best of [MatchRulesV1.bestOfSets] games. Each side serves
     * [MatchRulesV1.serveTurnPoints] points in a row. When both sides are one point from the game, the serve changes
     * after each point. The engine stores each game as a set: a [ScoringEngine.SetScore] with the points of the game.
     */
    RALLY_GAMES,
}

/** What happens when the game score is 40–40. */
enum class DeuceRule {
    /** A player must win two points in a row after deuce. */
    @JsonEnumDefaultValue
    ADVANTAGE,

    /** At 40–40, the next point wins the game (deciding point). Padel calls it the golden point. */
    NO_AD,

    /**
     * Padel (FIP rules since 2026): the first two deuces use advantage. At the third deuce, the next point wins the game.
     * In points, that deciding point is played at 5–5.
     */
    STAR_POINT,
}

/** How the deciding set is played when the sets are equal. */
enum class FinalSetRule {
    @JsonEnumDefaultValue
    FULL_SET,

    /** A tiebreak to [MatchRulesV1.MATCH_TIEBREAK_POINTS] points is played in place of the deciding set. */
    MATCH_TIEBREAK,
}

/**
 * Point counting rules of a match. They are stored in score.json.
 *
 * When [manualScoring] is true, the engine counts points only. The user marks each game and set win.
 */
data class MatchRulesV1(
    val manualScoring: Boolean = false,
    val structure: MatchStructure = MatchStructure.SETS,
    /**
     * 1, 3 or 5, or [NO_MATCH_END] for sets without a match end. [MatchStructure.RALLY_GAMES]: the games of the match,
     * 1, 3, 5 or 7, or [NO_MATCH_END].
     */
    val bestOfSets: Int = 3,
    /** The number of games that wins a set (with a two-game lead). */
    val gamesPerSet: Int = 6,
    /** True: a tiebreak is played when the games are equal at [gamesPerSet]. False: the set continues until a two-game lead. */
    val setTiebreak: Boolean = true,
    /**
     * True: the set tiebreak is at one game less, for example at 8–8 in a pro set to 9 games. Thus the set ends at
     * [gamesPerSet] games, for example 9–7 or 9–8 after the tiebreak. Only with [setTiebreak].
     */
    val earlyTiebreak: Boolean = false,
    /**
     * The points that win a set tiebreak or a [MatchStructure.SINGLE_TIEBREAK] (with a two-point lead).
     * [MatchStructure.RALLY_GAMES]: the points that win a game (11 or 21).
     */
    val tiebreakPoints: Int = 7,
    val finalSet: FinalSetRule = FinalSetRule.FULL_SET,
    val deuce: DeuceRule = DeuceRule.ADVANTAGE,
    /** [MatchStructure.TOTAL_POINTS]: the points that both sides play together. */
    val totalPoints: Int = 24,
    /** [MatchStructure.TOTAL_POINTS] and [MatchStructure.RALLY_GAMES]: the points that one side serves in a row. */
    val serveTurnPoints: Int = 4,
) {
    /** The number of sets that wins the match. Sets without a match end never reach it. */
    fun setsToWin(): Int = if (hasMatchEnd()) bestOfSets / 2 + 1 else Int.MAX_VALUE

    /** False for [MatchStructure.SETS] with [NO_MATCH_END]: the players play sets until they stop, for example in practice. */
    fun hasMatchEnd(): Boolean = bestOfSets != NO_MATCH_END

    /** The games of each side at which the set tiebreak starts. */
    fun setTiebreakGames(): Int = if (earlyTiebreak) gamesPerSet - 1 else gamesPerSet

    /** True when the deciding set is a match tiebreak. A one-set match has no deciding set. */
    fun hasMatchTiebreakDecider(): Boolean =
        structure == MatchStructure.SETS && finalSet == FinalSetRule.MATCH_TIEBREAK && bestOfSets > 1

    /**
     * Returns a copy with all values in their allowed ranges. [MatchStructure.RALLY_GAMES] has no manual scoring:
     * the user corrects a score with an override.
     */
    fun normalized(): MatchRulesV1 = copy(
        manualScoring = manualScoring && structure != MatchStructure.RALLY_GAMES,
        bestOfSets = bestOfSets.takeIf { it in bestOfOptions(structure) } ?: if (structure == MatchStructure.RALLY_GAMES) 5 else 3,
        gamesPerSet = gamesPerSet.coerceIn(MIN_GAMES_PER_SET, MAX_GAMES_PER_SET),
        // Only with a set tiebreak. A tiebreak at 0–0 is not possible.
        earlyTiebreak = earlyTiebreak && setTiebreak && gamesPerSet.coerceIn(MIN_GAMES_PER_SET, MAX_GAMES_PER_SET) > 1,
        tiebreakPoints = tiebreakPoints.coerceIn(MIN_TIEBREAK_POINTS, MAX_TIEBREAK_POINTS),
        totalPoints = totalPoints.coerceIn(MIN_TOTAL_POINTS, MAX_TOTAL_POINTS),
        serveTurnPoints = serveTurnPoints.coerceIn(MIN_SERVE_TURN_POINTS, MAX_SERVE_TURN_POINTS),
    )

    /**
     * Returns a copy where the values that [structure] does not use have their defaults.
     * Two rules with the same scoring behavior have the same canonical form.
     */
    fun canonical(): MatchRulesV1 {
        val rules = normalized()
        val defaults = MatchRulesV1()
        return when (rules.structure) {
            MatchStructure.SETS -> rules.copy(
                tiebreakPoints = if (rules.setTiebreak) rules.tiebreakPoints else defaults.tiebreakPoints,
                earlyTiebreak = rules.setTiebreak && rules.earlyTiebreak,
                finalSet = if (rules.bestOfSets > 1) rules.finalSet else defaults.finalSet,
                totalPoints = defaults.totalPoints,
                serveTurnPoints = defaults.serveTurnPoints,
            )
            MatchStructure.GAMES_ONLY -> defaults.copy(
                manualScoring = rules.manualScoring,
                structure = rules.structure,
                deuce = rules.deuce,
            )
            MatchStructure.SINGLE_TIEBREAK -> defaults.copy(
                manualScoring = rules.manualScoring,
                structure = rules.structure,
                tiebreakPoints = rules.tiebreakPoints,
            )
            MatchStructure.PLAIN_POINTS -> defaults.copy(
                manualScoring = rules.manualScoring,
                structure = rules.structure,
            )
            MatchStructure.TOTAL_POINTS -> defaults.copy(
                manualScoring = rules.manualScoring,
                structure = rules.structure,
                totalPoints = rules.totalPoints,
                serveTurnPoints = rules.serveTurnPoints,
            )
            MatchStructure.RALLY_GAMES -> defaults.copy(
                structure = rules.structure,
                bestOfSets = rules.bestOfSets,
                tiebreakPoints = rules.tiebreakPoints,
                serveTurnPoints = rules.serveTurnPoints,
            )
        }
    }

    /** True for [MatchStructure.RALLY_GAMES]: the points of a game are 1, 2, 3, and a game is a unit of the match. */
    @get:JsonIgnore
    val isRallyGames: Boolean get() = structure == MatchStructure.RALLY_GAMES

    companion object {
        const val MATCH_TIEBREAK_POINTS = 10
        /** The [bestOfSets] value of sets without a match end. An older app version reads it as best of 3. */
        const val NO_MATCH_END = 0
        val BEST_OF_OPTIONS = listOf(1, 3, 5, NO_MATCH_END)
        /** The match lengths of [MatchStructure.RALLY_GAMES]: best of 1, 3, 5, or 7 games, or games without a match end. */
        val RALLY_BEST_OF_OPTIONS = listOf(1, 3, 5, 7, NO_MATCH_END)
        /** The points of a table tennis game: 11 (ITTF since 2001), or 21 (the older rules). */
        val RALLY_GAME_POINTS_OPTIONS = listOf(11, 21)

        /** The allowed [bestOfSets] values of [structure]. */
        fun bestOfOptions(structure: MatchStructure): List<Int> =
            if (structure == MatchStructure.RALLY_GAMES) RALLY_BEST_OF_OPTIONS else BEST_OF_OPTIONS

        /** The serve turn of a table tennis game to [gamePoints]: 2 serves in a game to 11, 5 serves in a game to 21. */
        fun rallyServeTurn(gamePoints: Int): Int = if (gamePoints > 11) 5 else 2

        /** Table tennis rules: best of [bestOf] games to [gamePoints] points. */
        fun rallyGames(bestOf: Int = 5, gamePoints: Int = 11): MatchRulesV1 = MatchRulesV1(
            structure = MatchStructure.RALLY_GAMES,
            bestOfSets = bestOf,
            tiebreakPoints = gamePoints,
            serveTurnPoints = rallyServeTurn(gamePoints),
        )
        val GAMES_PER_SET_OPTIONS = listOf(4, 6, 8, 9)
        /** The games in a set that offer [earlyTiebreak]: the pro set to 9 games with a tiebreak at 8–8 (see padel.md). */
        val EARLY_TIEBREAK_GAMES = setOf(9)
        val TIEBREAK_POINTS_OPTIONS = listOf(7, 10)
        const val MIN_GAMES_PER_SET = 1
        const val MAX_GAMES_PER_SET = 12
        const val MIN_TIEBREAK_POINTS = 3
        const val MAX_TIEBREAK_POINTS = 21
        val TOTAL_POINTS_OPTIONS = listOf(16, 21, 24, 32)
        val SERVE_TURN_POINTS_OPTIONS = listOf(2, 4)
        const val MIN_TOTAL_POINTS = 2
        const val MAX_TOTAL_POINTS = 99
        const val MIN_SERVE_TURN_POINTS = 1
        const val MAX_SERVE_TURN_POINTS = 8
    }
}

/**
 * Popular match formats. Each preset sets the match structure. The deuce rule, manual scoring, and the points of a
 * [MatchStructure.TOTAL_POINTS] match are separate choices, so a preset keeps them.
 *
 * [sports] are the sports that show the preset. In padel, [title] and [description] use the padel words,
 * for example "super tiebreak" for "match tiebreak".
 */
enum class MatchFormatPreset(
    private val rules: MatchRulesV1?,
    private val sports: Set<Sport> = Sport.TENNIS_FAMILY,
) {
    /** The default of table tennis, thus the first table tennis format. */
    TT_GAMES_NO_END(MatchRulesV1.rallyGames(bestOf = MatchRulesV1.NO_MATCH_END), sports = setOf(Sport.TABLE_TENNIS)),
    TT_BEST_OF_5(MatchRulesV1.rallyGames(bestOf = 5), sports = setOf(Sport.TABLE_TENNIS)),
    TT_BEST_OF_7(MatchRulesV1.rallyGames(bestOf = 7), sports = setOf(Sport.TABLE_TENNIS)),
    TT_BEST_OF_3(MatchRulesV1.rallyGames(bestOf = 3), sports = setOf(Sport.TABLE_TENNIS)),
    TT_ONE_GAME(MatchRulesV1.rallyGames(bestOf = 1), sports = setOf(Sport.TABLE_TENNIS)),
    BEST_OF_3(MatchRulesV1()),
    BEST_OF_3_MATCH_TIEBREAK(MatchRulesV1(finalSet = FinalSetRule.MATCH_TIEBREAK)),
    BEST_OF_5(MatchRulesV1(bestOfSets = 5), sports = setOf(Sport.TENNIS)),
    SETS_NO_END(MatchRulesV1(bestOfSets = MatchRulesV1.NO_MATCH_END)),
    ONE_SET(MatchRulesV1(bestOfSets = 1)),
    PRO_SET(MatchRulesV1(bestOfSets = 1, gamesPerSet = 8)),
    PRO_SET_9(MatchRulesV1(bestOfSets = 1, gamesPerSet = 9, earlyTiebreak = true), sports = setOf(Sport.PADEL)),
    SHORT_SETS(MatchRulesV1(gamesPerSet = 4)),
    GAMES_ONLY(MatchRulesV1(structure = MatchStructure.GAMES_ONLY)),
    AMERICANO(MatchRulesV1(structure = MatchStructure.TOTAL_POINTS), sports = setOf(Sport.PADEL)),
    TIEBREAK(MatchRulesV1(structure = MatchStructure.SINGLE_TIEBREAK, tiebreakPoints = 7)),
    MATCH_TIEBREAK(MatchRulesV1(structure = MatchStructure.SINGLE_TIEBREAK, tiebreakPoints = 10)),
    PLAIN_POINTS(MatchRulesV1(structure = MatchStructure.PLAIN_POINTS), sports = Sport.entries.toSet()),
    CUSTOM(null, sports = Sport.entries.toSet()),
    ;

    /** The tennis title. */
    val title: String get() = title(Sport.TENNIS)

    /** The tennis description. */
    val description: String get() = description(Sport.TENNIS)

    fun title(sport: Sport): String = when (this) {
        TT_BEST_OF_5 -> tr("format.tt.bestOf5")
        TT_BEST_OF_7 -> tr("format.tt.bestOf7")
        TT_BEST_OF_3 -> tr("format.tt.bestOf3")
        TT_ONE_GAME -> tr("format.tt.oneGame")
        TT_GAMES_NO_END -> tr("format.tt.gamesNoEnd")
        BEST_OF_3 -> tr("format.bestOf3")
        BEST_OF_3_MATCH_TIEBREAK -> if (sport == Sport.PADEL) tr("format.bestOf3SuperTiebreak") else tr("format.bestOf3MatchTiebreak")
        BEST_OF_5 -> tr("format.bestOf5")
        ONE_SET -> tr("format.oneSet")
        PRO_SET -> tr("format.proSet8")
        PRO_SET_9 -> tr("format.proSet9")
        SHORT_SETS -> tr("format.shortSets")
        SETS_NO_END -> tr("format.setsNoEnd")
        GAMES_ONLY -> tr("format.gamesOnly")
        AMERICANO -> tr("format.americano")
        TIEBREAK -> tr("format.tiebreak")
        MATCH_TIEBREAK -> if (sport == Sport.PADEL) tr("format.superTiebreak") else tr("format.matchTiebreak")
        // Table tennis has no tiebreak: its title does not say "endless tiebreak".
        PLAIN_POINTS -> if (sport == Sport.TABLE_TENNIS) tr("format.tt.plainPoints") else tr("format.plainPoints")
        CUSTOM -> tr("format.custom")
    }

    fun description(sport: Sport): String = when (this) {
        TT_BEST_OF_5 -> tr("format.tt.bestOf5.description")
        TT_BEST_OF_7 -> tr("format.tt.bestOf7.description")
        TT_BEST_OF_3 -> tr("format.tt.bestOf3.description")
        TT_ONE_GAME -> tr("format.tt.oneGame.description")
        TT_GAMES_NO_END -> tr("format.tt.gamesNoEnd.description")
        BEST_OF_3 -> tr("format.bestOf3.description")
        BEST_OF_3_MATCH_TIEBREAK ->
            if (sport == Sport.PADEL) tr("format.bestOf3SuperTiebreak.description") else tr("format.bestOf3MatchTiebreak.description")
        BEST_OF_5 -> tr("format.bestOf5.description")
        ONE_SET -> tr("format.oneSet.description")
        PRO_SET -> tr("format.proSet8.description")
        PRO_SET_9 -> tr("format.proSet9.description")
        SHORT_SETS -> tr("format.shortSets.description")
        SETS_NO_END -> tr("format.setsNoEnd.description")
        GAMES_ONLY -> tr("format.gamesOnly.description")
        AMERICANO -> tr("format.americano.description")
        TIEBREAK -> tr("format.tiebreak.description")
        MATCH_TIEBREAK -> tr("format.matchTiebreak.description")
        PLAIN_POINTS -> if (sport == Sport.TABLE_TENNIS) tr("format.tt.plainPoints.description") else tr("format.plainPoints.description")
        CUSTOM -> tr("format.custom.description")
    }

    /**
     * Applies this preset to [current]. The deuce rule, manual scoring, and the total points settings of [current]
     * stay. A table tennis preset sets all its rules. [CUSTOM] returns [current].
     */
    fun applyTo(current: MatchRulesV1): MatchRulesV1 =
        if (rules?.isRallyGames == true) rules.copy(manualScoring = false)
        else rules?.copy(
            manualScoring = current.manualScoring,
            deuce = current.deuce,
            totalPoints = current.totalPoints,
            serveTurnPoints = current.serveTurnPoints,
        ) ?: current

    companion object {
        /** The presets that [sport] shows, in display order. [CUSTOM] is the last one. */
        fun forSport(sport: Sport): List<MatchFormatPreset> = entries.filter { sport in it.sports }

        /** Returns the preset of [sport] that has the same structure as [rules], or [CUSTOM]. */
        fun of(rules: MatchRulesV1, sport: Sport = Sport.TENNIS): MatchFormatPreset {
            val target = rules.canonical()
            return forSport(sport).firstOrNull { preset ->
                preset.rules != null && preset.applyTo(target).canonical() == target
            } ?: CUSTOM
        }
    }
}

/**
 * Game and set wins that the user marked by hand in manual scoring, and the scores that the user typed for the end of
 * a point. The maps use point ids as keys. The engine uses [overrides] in all scoring modes.
 */
data class ManualScoreMarks(
    val gameWins: Map<String, Outcome> = emptyMap(),
    val setWins: Map<String, Outcome> = emptyMap(),
    val overrides: Map<String, ScoreOverrideV1> = emptyMap(),
)
