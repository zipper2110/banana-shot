package org.litvin.scoring

import com.fasterxml.jackson.annotation.JsonEnumDefaultValue
import org.litvin.i18n.tr
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.I18n

/**
 * The sport of a project. Tennis, padel, and beach tennis use the same point, game, and set counting. Table tennis uses
 * rally scoring ([MatchStructure.RALLY_GAMES], docs/table-tennis.md).
 * The sport sets the match formats that the app shows, the default rules, and the names of the two sides.
 */
enum class Sport {
    @JsonEnumDefaultValue
    TENNIS,

    /** Padel is always doubles. Each side is a team of two players. */
    PADEL,

    /** Beach tennis is usually doubles. Each side is a team of two players. The ITF rules always use no-ad. */
    BEACH_TENNIS,

    /**
     * Table tennis is usually singles. A game is to 11 points, and a match is best of 3, 5, or 7 games, or has no end. The engine
     * stores each game as a set (docs/table-tennis.md).
     */
    TABLE_TENNIS,
    ;

    /** True for table tennis: the score has games of points (11–7), and no sets or tennis games. */
    val usesRallyScoring: Boolean get() = this == TABLE_TENNIS

    /** True when the project can use advanced mode (B-68). Only tennis has advanced mode. */
    val hasAdvancedMode: Boolean get() = this == TENNIS

    /**
     * True when the automatic detection can run on a project of this sport. Only tennis has it (the author, 2026-12-27,
     * B-87): the detection is made for tennis, and only tennis is tested.
     */
    val hasDetection: Boolean get() = this == TENNIS

    val title: String
        get() = when (this) {
            TENNIS -> tr("sport.tennis")
            PADEL -> tr("sport.padel")
            BEACH_TENNIS -> tr("sport.beachTennis")
            TABLE_TENNIS -> tr("sport.tableTennis")
        }

    companion object {
        /** The sports with the tennis point, game, and set counting. */
        val TENNIS_FAMILY: Set<Sport> = setOf(TENNIS, PADEL, BEACH_TENNIS)
    }

    /** The rules of a new project. */
    fun defaultRules(): MatchRulesV1 = when (this) {
        TENNIS -> MatchRulesV1()
        // The FIP rules use the star point since 2026.
        PADEL -> MatchRulesV1(deuce = DeuceRule.STAR_POINT)
        // The ITF rules: two tiebreak sets, a 10-point match tiebreak in place of the third set, and no-ad (beach-tennis.md).
        BEACH_TENNIS -> MatchRulesV1(finalSet = FinalSetRule.MATCH_TIEBREAK, deuce = DeuceRule.NO_AD)
        // Games to 11 points with no match end (the author's review of 2026-12-08, docs/table-tennis.md). The user
        // selects another format in the scoring rules.
        TABLE_TENNIS -> MatchRulesV1.rallyGames(bestOf = MatchRulesV1.NO_MATCH_END)
    }

    /**
     * The name of side 1 or 2 when the user did not type a name, for example "Team 1". It is one catalog text with
     * the number as a placeholder (B-11 plan, section 6).
     */
    fun defaultSideName(side: Int): String = when (this) {
        // Table tennis is usually singles: "Player 1".
        TENNIS, TABLE_TENNIS -> tr("sport.tennis.side", "number" to side)
        // Beach tennis also has teams of two. It uses the padel text, for example "Team 1".
        PADEL, BEACH_TENNIS -> tr("sport.padel.side", "number" to side)
    }

    /** [defaultSideName] in all app languages. A project keeps the default name of the language that made it. */
    fun defaultSideNames(side: Int): Set<String> = when (this) {
        TENNIS, TABLE_TENNIS -> I18n.inAllLanguages("sport.tennis.side", "number" to side)
        PADEL, BEACH_TENNIS -> I18n.inAllLanguages("sport.padel.side", "number" to side)
    }

    /**
     * The name of side [side] in the video: [name], or [defaultSideName] when [name] is blank or a default name of an
     * app language. Thus a project from a Spanish start shows "Player 1" in an English video (B-11 E5-T3).
     */
    fun videoSideName(name: String, side: Int): String {
        val trimmed = name.trim()
        return if (trimmed.isEmpty() || trimmed in defaultSideNames(side)) defaultSideName(side) else name
    }

    /** The deuce rules that the score settings offer. A [current] rule that the sport does not use stays in the list. */
    fun deuceRules(current: DeuceRule): List<DeuceRule> {
        val rules = when (this) {
            TENNIS, BEACH_TENNIS -> listOf(DeuceRule.ADVANTAGE, DeuceRule.NO_AD)
            // Table tennis has no deuce rule: a game always needs a two-point lead. The settings do not show the rule.
            TABLE_TENNIS -> listOf(DeuceRule.ADVANTAGE)
            PADEL -> listOf(DeuceRule.ADVANTAGE, DeuceRule.NO_AD, DeuceRule.STAR_POINT)
        }
        return if (current in rules) rules else rules + current
    }

    /** The name of [rule] in this sport. Padel calls the no-ad deciding point the "golden point". */
    fun deuceTitle(rule: DeuceRule): String = when (rule) {
        DeuceRule.ADVANTAGE -> tr("deuce.advantage")
        DeuceRule.NO_AD -> if (this == PADEL) tr("deuce.goldenPoint") else tr("deuce.noAd")
        DeuceRule.STAR_POINT -> tr("deuce.starPoint")
    }

    /** An explanation of [rule]. */
    fun deuceDescription(rule: DeuceRule): String = when (rule) {
        DeuceRule.ADVANTAGE -> tr("deuce.advantage.description")
        DeuceRule.NO_AD -> tr("deuce.noAd.description")
        DeuceRule.STAR_POINT -> tr("deuce.starPoint.description")
    }

    /**
     * The scoreboard badge of a deciding point under [rule], for example "STAR POINT".
     * Null for [DeuceRule.ADVANTAGE], which has no deciding point.
     */
    fun decidingPointBadge(rule: DeuceRule): String? = when (rule) {
        DeuceRule.ADVANTAGE -> null
        DeuceRule.NO_AD -> DisplayFormats.upper(if (this == PADEL) tr("video.badge.goldenPoint") else tr("video.badge.decidingPoint"))
        DeuceRule.STAR_POINT -> DisplayFormats.upper(tr("video.badge.starPoint"))
    }

    /** A shorter explanation of [rule], for a control with three rules side by side. */
    fun deuceShortDescription(rule: DeuceRule): String = when (rule) {
        DeuceRule.ADVANTAGE -> tr("deuce.advantage.description")
        DeuceRule.NO_AD -> tr("deuce.noAd.short")
        DeuceRule.STAR_POINT -> tr("deuce.starPoint.short")
    }
}
