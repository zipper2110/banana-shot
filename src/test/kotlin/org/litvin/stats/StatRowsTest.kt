package org.litvin.stats

import org.junit.jupiter.api.extension.ExtendWith
import org.litvin.shared.util.PaidEdition
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.i18n.ScriptFonts
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.ErrorKind
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.Outcome
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScorePairV1
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringMode
import java.awt.Font
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(PaidEdition::class)
class StatRowsTest {
    @Test
    fun theRowsHaveTheCatalogOrder() {
        val rows = rows(report("1111"))

        // A project in basic mode has no rows of advanced mode. Advantage scoring has no deciding points row.
        // A tennis project has no table tennis rows.
        assertEquals(
            MatchStat.entries.filterNot { it.advanced || it.tableTennisOnly || it.detection || it == MatchStat.DECIDING_POINTS_WON },
            rows.map { it.stat },
        )
    }

    @Test
    fun valuesShowTheMainTextAndTheDetail() {
        // Player 1 holds to love. Then player 1 breaks from 40–15.
        val rows = rows(report("1111" + "112121", serverMarks = mapOf("p1" to Outcome.P1)))

        assertEquals(PerPlayer(StatValue("8", "80%"), StatValue("2", "20%")), rows.of(MatchStat.POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("100%", "4/4"), StatValue("33%", "2/6")), rows.of(MatchStat.SERVICE_POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("1/2", "50%"), StatValue("0/0")), rows.of(MatchStat.BREAK_POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("2", "100%"), StatValue("0", "0%")), rows.of(MatchStat.GAMES_WON).values)
        assertEquals(PerPlayer(StatValue("100%", "1/1"), StatValue("0%", "0/1")), rows.of(MatchStat.RETURN_GAMES_WON).values)
    }

    @Test
    fun shortAndLongPointsUseTheLimitsOfTheSettings() {
        // The points last 3 s, 7 s, 10 s and 20 s.
        val report = report("1122", durationsSeconds = listOf(3, 7, 10, 20))

        // By default, a short point lasts 10 s or less, and a long point lasts 13 s or more.
        val defaults = StatRows.build(report.match, report.score.rules)
        assertEquals(PerPlayer(StatValue("67%", "2/3"), StatValue("33%", "1/3")), defaults.of(MatchStat.SHORT_POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("0%", "0/1"), StatValue("100%", "1/1")), defaults.of(MatchStat.LONG_POINTS_WON).values)
        assertEquals("Short points won (\u2264 10\u00a0s)", defaults.of(MatchStat.SHORT_POINTS_WON).label)
        assertEquals("Long points won (\u2265 13\u00a0s)", defaults.of(MatchStat.LONG_POINTS_WON).label)

        val custom = StatRows.build(report.match, report.score.rules, StatsSettingsV1(shortPointMaxSeconds = 3, longPointMinSeconds = 10))
        assertEquals(PerPlayer(StatValue("100%", "1/1"), StatValue("0%", "0/1")), custom.of(MatchStat.SHORT_POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("0%", "0/2"), StatValue("100%", "2/2")), custom.of(MatchStat.LONG_POINTS_WON).values)
    }

    /**
     * B-11: the statistics card of the video draws a row name in the video font of the language. Microsoft JhengHei
     * has no "≤", so the Traditional Chinese card showed empty boxes. Each language must use signs that its font
     * shows.
     */
    @Test
    fun theVideoFontOfEachLanguageShowsTheRowsWithALimit() {
        try {
            for (language in AppLanguage.entries) {
                I18n.install(Messages.of(language))
                for (stat in listOf(MatchStat.SHORT_POINTS_WON, MatchStat.LONG_POINTS_WON)) {
                    val label = StatRows.label(stat, StatsSettingsV1())
                    val family = ScriptFonts.videoFamily(language, label) ?: continue
                    assertEquals(-1, Font(family, Font.PLAIN, 12).canDisplayUpTo(label), "$language, $family: $label")
                }
            }
        } finally {
            I18n.install(Messages.english())
        }
    }

    @Test
    fun aLengthWithoutPointsHasNoValue() {
        val rows = StatRows.build(
            report("1122", durationsSeconds = listOf(3, 7, 10, 20)).match,
            MatchRulesV1(),
            StatsSettingsV1(shortPointMaxSeconds = 1),
        )

        assertEquals(StatRows.NO_POINTS_OF_LENGTH, rows.of(MatchStat.SHORT_POINTS_WON).unavailableReason)
    }

    @Test
    fun aLongPointIsAlwaysLongerThanAShortPoint() {
        val settings = StatsSettingsV1(shortPointMaxSeconds = 20, longPointMinSeconds = 10).normalized()

        assertEquals(20, settings.shortPointMaxSeconds)
        assertEquals(21, settings.longPointMinSeconds)
    }

    @Test
    fun serveRowsNeedAServerMark() {
        val row = rows(report("11112222")).of(MatchStat.SERVICE_POINTS_WON)

        assertFalse(row.available)
        assertEquals(StatRows.NEEDS_SERVER, row.unavailableReason)
    }

    @Test
    fun manualScoringHasNoBreakPointsButKeepsTheServeShare() {
        val rules = MatchRulesV1(manualScoring = true)
        val rows = rows(report("11112222", rules, serverMarks = mapOf("p1" to Outcome.P1)))

        assertEquals(StatRows.MANUAL_SCORING, rows.of(MatchStat.BREAK_POINTS_WON).unavailableReason)
        assertTrue(rows.of(MatchStat.SERVICE_POINTS_WON).available)
    }

    @Test
    fun formatsWithoutGamesHideTheGameRows() {
        val rows = rows(report("1212", MatchRulesV1(structure = MatchStructure.PLAIN_POINTS)))

        assertEquals(StatRows.NO_GAMES, rows.of(MatchStat.GAMES_WON).unavailableReason)
        assertEquals(StatRows.NO_MATCH_END, rows.of(MatchStat.MATCH_POINTS_WON).unavailableReason)
        assertTrue(rows.of(MatchStat.POINTS_WON).available)
    }

    @Test
    fun timeRowsHaveOneValueForBothPlayers() {
        // The test points start every 10 s and last 5 s.
        val rows = rows(report("12"))

        assertEquals(StatValue("0:15"), rows.of(MatchStat.DURATION).shared)
        assertEquals(StatValue("5.0\u00A0s"), rows.of(MatchStat.AVERAGE_POINT).shared)
        assertNull(rows.of(MatchStat.DURATION).values)
    }

    @Test
    fun clockShowsHoursOnlyWhenNecessary() {
        assertEquals("42:07", StatRows.clock(42 * 60_000L + 7_000))
        assertEquals("1:02:07", StatRows.clock(3_600_000L + 2 * 60_000 + 7_000))
    }

    @Test
    fun setScoresShowCompletedSetsTheMatchTiebreakAndTheCurrentSet() {
        // Sets to 1 game, match tiebreak at one set all.
        val rules = MatchRulesV1(gamesPerSet = 1, setTiebreak = false, finalSet = org.litvin.scoring.FinalSetRule.MATCH_TIEBREAK)
        val setOne = "1111" + "1111"
        val setTwo = "2222" + "2222"
        val matchTiebreak = "1".repeat(10)
        val report = report(setOne + setTwo + matchTiebreak, rules)

        assertEquals(listOf("2-0", "0-2", "[10-0]"), report.setScores())
    }

    @Test
    fun thePointsAfterTheEndOfTheMatchDoNotCount() {
        // One tiebreak to 3 points: player 1 wins 3–0. Then the user scored two more points.
        val report = report("111" + "22", MatchRulesV1(structure = MatchStructure.SINGLE_TIEBREAK, tiebreakPoints = 3))

        assertEquals(2, report.pointsAfterMatchEnd)
        assertEquals(PerPlayer(3, 0), report.match.pointsWon)
        assertEquals(listOf(0..2), report.setRanges)
    }

    @Test
    fun theReportTellsWhenThePointsHaveATypedScore() {
        val base = report("1111")
        val typed = mapOf("p2" to ScoreOverrideV1(games = ScorePairV1(3, 0)))

        assertFalse(base.hasScoreOverrides)
        assertTrue(base.copy(score = base.score.copy(scoreOverrides = typed)).hasScoreOverrides)
        // An empty override changes nothing, and an override of a removed point does not apply.
        assertFalse(base.copy(score = base.score.copy(scoreOverrides = mapOf("p2" to ScoreOverrideV1()))).hasScoreOverrides)
        assertFalse(base.copy(score = base.score.copy(scoreOverrides = mapOf("gone" to typed.getValue("p2")))).hasScoreOverrides)
    }

    @Test
    fun formatsWithoutAnEndUseAllPoints() {
        val report = report("1111" + "2222", MatchRulesV1(structure = MatchStructure.GAMES_ONLY))

        assertEquals(0, report.pointsAfterMatchEnd)
        assertEquals(8, report.match.points)
    }

    @Test
    fun anIncompleteSetShowsItsCurrentGames() {
        assertEquals(listOf("2-1"), report("1111" + "2222" + "1111", MatchRulesV1(gamesPerSet = 4)).setScores())
    }

    @Test
    fun settingsKeepTheCatalogOrder() {
        val settings = StatsSettingsV1(videoStats = listOf(MatchStat.DURATION.key))
            .withInVideo(MatchStat.POINTS_WON, true)
            .withInVideo(MatchStat.DURATION, false)
            .withInVideo(MatchStat.GAMES_WON, true)

        assertEquals(listOf(MatchStat.POINTS_WON.key, MatchStat.GAMES_WON.key), settings.videoStats)
    }

    @Test
    fun settingsRoundTripAndMissingFileGivesDefaults() {
        val dir = Files.createTempDirectory("stats-io").toFile()
        try {
            assertEquals(MatchStat.defaultVideoKeys, StatsIO.readForProjectDir(dir.path).videoStats)

            val settings = StatsSettingsV1(videoStats = listOf("games_won", "unknown_future_stat"))
            StatsIO.writeForProjectDir(dir.path, settings)

            assertEquals(settings, StatsIO.readForProjectDir(dir.path))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aSavedAverageGapKeyHasNoEffect() {
        // B-68 removed the average time between points. An old stats.json can keep its key.
        assertNull(MatchStat.ofKey("average_gap"))
        val settings = StatsSettingsV1(videoStats = listOf("average_gap", MatchStat.DURATION.key))

        assertEquals(listOf(MatchStat.DURATION), MatchStat.entries.filter(settings::inVideo))
        assertEquals(listOf(MatchStat.GAMES_WON.key, MatchStat.DURATION.key), settings.withInVideo(MatchStat.GAMES_WON, true).videoStats)
    }

    @Test
    fun advancedModeShowsTheRowsOfTheEndingsWithTheirCoverage() {
        // p1: a winner of player 1. p2: an unforced error of player 2. p3: no ending. p4: a forced error of player 1.
        val details = mapOf(
            "p1" to PointDetailV1(Ending.WINNER),
            "p2" to PointDetailV1(Ending.UNFORCED_ERROR),
            "p4" to PointDetailV1(Ending.FORCED_ERROR),
        )
        val rows = rows(report("1122", serverMarks = mapOf("p1" to Outcome.P1), details = details))

        assertEquals(MatchStat.entries.filterNot { it.tableTennisOnly || it.detection || it == MatchStat.DECIDING_POINTS_WON }, rows.map { it.stat })
        val winners = rows.of(MatchStat.WINNERS)
        assertEquals(PerPlayer(StatValue("1"), StatValue("0")), winners.values)
        assertEquals(StatCoverage(CoverageKind.DETAILED_POINTS, 3), winners.coverage)
        assertEquals(PerPlayer(StatValue("0"), StatValue("1")), rows.of(MatchStat.UNFORCED_ERRORS).values)
        assertEquals(PerPlayer(StatValue("1"), StatValue("0")), rows.of(MatchStat.FORCED_ERRORS).values)
        assertEquals(
            PerPlayer(StatValue("—", "1/0"), StatValue("0.00", "0/1")),
            rows.of(MatchStat.WINNERS_TO_UNFORCED_ERRORS).values,
        )
        assertEquals(StatRows.NO_ERROR_KIND, rows.of(MatchStat.ERRORS_NET).unavailableReason)
        // Player 1 served all points. All 1st serves were in.
        assertEquals(PerPlayer(StatValue("100%", "4/4"), StatValue("—", "0/0")), rows.of(MatchStat.FIRST_SERVE_IN).values)
    }

    @Test
    fun theRowsOfTheErrorKindsCountOnlyTheErrorsWithAKind() {
        val details = mapOf(
            "p1" to PointDetailV1(Ending.UNFORCED_ERROR, ErrorKind.LONG),
            "p2" to PointDetailV1(Ending.UNFORCED_ERROR),
        )
        val rows = rows(report("11", details = details))

        val long = rows.of(MatchStat.ERRORS_LONG)
        assertEquals(PerPlayer(StatValue("0"), StatValue("1")), long.values)
        assertEquals(StatCoverage(CoverageKind.ERRORS_WITH_KIND, 1), long.coverage)
        // All points have an ending, so the other rows count all points.
        assertNull(rows.of(MatchStat.UNFORCED_ERRORS).coverage)
        // No server mark.
        assertEquals(StatRows.NEEDS_SERVER, rows.of(MatchStat.FIRST_SERVE_IN).unavailableReason)
    }

    @Test
    fun advancedModeWithoutDetailsHasNoValues() {
        val rows = rows(report("1122", details = emptyMap()))

        assertEquals(StatRows.NO_DETAILS, rows.of(MatchStat.ACES).unavailableReason)
        assertEquals(StatRows.NO_DETAILS, rows.of(MatchStat.WINNERS).unavailableReason)
    }

    @Test
    fun faultClipsGiveTheServeRowsButNoZeroAces() {
        // A detected project: fault clips and one double fault, but no ending from the user
        val points = listOf(
            PointV1(id = "f1", startMs = 0, endMs = 2_000),
            PointV1(id = "p1", startMs = 3_000, endMs = 10_000),
            PointV1(id = "f2", startMs = 12_000, endMs = 14_000),
            PointV1(id = "d", startMs = 15_000, endMs = 17_000),
        )
        val outcomes = mapOf("f1" to Outcome.NONE, "p1" to Outcome.P1, "f2" to Outcome.NONE, "d" to Outcome.P2)
        val details = mapOf(
            "f1" to PointDetailV1(Ending.SERVE_FAULT),
            "f2" to PointDetailV1(Ending.SERVE_FAULT),
            "d" to PointDetailV1(Ending.SERVE_FAULT),
        )
        val score = ScoreV1(outcomes = outcomes, serverMarks = mapOf("p1" to Outcome.P1), scoringMode = ScoringMode.ADVANCED, details = details)
        val rows = rows(StatsReport.build(EdlV1(points = points), score))

        // The zeros of the endings are not known
        for (stat in listOf(MatchStat.ACES, MatchStat.UNRETURNED_SERVES, MatchStat.WINNERS, MatchStat.UNFORCED_ERRORS)) {
            assertEquals(StatRows.NO_DETAILS, rows.of(stat).unavailableReason, stat.name)
        }
        // The serve rows come from the fault clips of all service points: no note "In 1 point with details"
        val firstIn = rows.of(MatchStat.FIRST_SERVE_IN)
        assertEquals(PerPlayer(StatValue("0%", "0/2"), StatValue("—", "0/0")), firstIn.values)
        assertNull(firstIn.coverage)
        assertEquals(PerPlayer(StatValue("1"), StatValue("0")), rows.of(MatchStat.DOUBLE_FAULTS).values)
        assertNull(rows.of(MatchStat.DOUBLE_FAULTS).coverage)
    }

    @Test
    fun oneEndingIsNotEnoughForTheRowsOfTheEndings() {
        val rows = rows(report("1122", serverMarks = mapOf("p1" to Outcome.P1), details = mapOf("p1" to PointDetailV1(Ending.WINNER))))

        assertEquals(StatRows.NO_DETAILS, rows.of(MatchStat.WINNERS).unavailableReason)
        assertEquals(StatRows.NO_DETAILS, rows.of(MatchStat.ACES).unavailableReason)
        // The serves are known: the user marks the fault clips in advanced mode
        assertEquals(PerPlayer(StatValue("100%", "4/4"), StatValue("—", "0/0")), rows.of(MatchStat.FIRST_SERVE_IN).values)
    }

    @Test
    fun theUnreturnedServesAndTheReturnRowsOfTheServes() {
        // Player 1 serves all points: an ace, an unreturned serve, and two points that player 2 won on the 1st serve.
        val details = mapOf("p1" to PointDetailV1(Ending.ACE), "p2" to PointDetailV1(Ending.UNRETURNED_SERVE))
        val rows = rows(report("1122", serverMarks = mapOf("p1" to Outcome.P1), details = details))

        assertEquals(PerPlayer(StatValue("2"), StatValue("0")), rows.of(MatchStat.UNRETURNED_SERVES).values)
        assertEquals(PerPlayer(StatValue("1"), StatValue("0")), rows.of(MatchStat.ACES).values)
        assertEquals(
            PerPlayer(StatValue("—", "0/0"), StatValue("50%", "2/4")),
            rows.of(MatchStat.FIRST_SERVE_RETURN_POINTS_WON).values,
        )
        assertEquals(
            PerPlayer(StatValue("—", "0/0"), StatValue("—", "0/0")),
            rows.of(MatchStat.SECOND_SERVE_RETURN_POINTS_WON).values,
        )
    }

    @Test
    fun theTiebreaksWonRowNeedsATiebreak() {
        val tiebreak = ("1111" + "2222").repeat(6) + "1".repeat(7)

        assertEquals(PerPlayer(StatValue("1/1", "100%"), StatValue("0/1", "0%")), rows(report(tiebreak)).of(MatchStat.TIEBREAKS_WON).values)
        assertEquals(StatRows.NO_TIEBREAKS, rows(report("1111")).of(MatchStat.TIEBREAKS_WON).unavailableReason)
        assertEquals(
            StatRows.MANUAL_SCORING,
            rows(report(tiebreak, MatchRulesV1(manualScoring = true))).of(MatchStat.TIEBREAKS_WON).unavailableReason,
        )
        assertEquals(
            StatRows.NO_SETS,
            rows(report("1212", MatchRulesV1(structure = MatchStructure.PLAIN_POINTS))).of(MatchStat.TIEBREAKS_WON).unavailableReason,
        )
    }

    private fun rows(report: StatsReport): List<StatRow> = StatRows.build(report.match, report.score.rules)

    private fun List<StatRow>.of(stat: MatchStat): StatRow = single { it.stat == stat }

    private fun report(
        winners: String,
        rules: MatchRulesV1 = MatchRulesV1(),
        serverMarks: Map<String, Outcome> = emptyMap(),
        durationsSeconds: List<Int>? = null,
        /** The point details of a project in advanced mode, or null for a project in basic mode. */
        details: Map<String, PointDetailV1>? = null,
    ): StatsReport {
        // Points of 5 s every 10 s. Points with a set duration start every 100 s, so that they do not overlap.
        val spacingMs = if (durationsSeconds == null) 10_000 else 100_000
        val points = (1..winners.length).map {
            val durationMs = durationsSeconds?.get(it - 1)?.times(1_000) ?: 5_000
            PointV1(id = "p$it", startMs = it * spacingMs, endMs = it * spacingMs + durationMs)
        }
        val outcomes = points.zip(winners.toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 }
        val score = ScoreV1(outcomes = outcomes, rules = rules, serverMarks = serverMarks)
        val withDetails = if (details == null) score else score.copy(scoringMode = ScoringMode.ADVANCED, details = details)
        return StatsReport.build(EdlV1(points = points), withDetails)
    }
}
