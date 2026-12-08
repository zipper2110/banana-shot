package org.litvin.stats

import org.junit.jupiter.api.extension.ExtendWith
import org.litvin.i18n.tr
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.Ratio
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringMode
import org.litvin.scoring.Sport
import org.litvin.shared.util.PaidEdition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The statistics of a table tennis project (TT-9, TT-20, TT-21). The winners of the points are a string, for example
 * "1122" (player 1, 1, 2, 2).
 *
 * The main match is best of 3 games, and player 1 serves first:
 * - Game 1, 11–3: player 2 leads 3–0, then player 1 wins 11 points in a row.
 * - Game 2, 10–12: the score is equal up to 10–10, then player 2 wins two points.
 * - Game 3, 11–0: the deciding game.
 */
@ExtendWith(PaidEdition::class)
class TableTennisStatsTest {
    private val bestOf3 = MatchRulesV1.rallyGames(bestOf = 3)
    private val game1 = "222" + "1".repeat(11)
    private val game2 = "12".repeat(10) + "22"
    private val game3 = "1".repeat(11)
    private val match = game1 + game2 + game3

    @Test
    fun theGamesWonAreTheGamesOfTheMatchAndNotThePointsOfTheGames() {
        val stats = report(match).match

        assertEquals(PerPlayer(2, 1), stats.setsWon)
        assertEquals(PerPlayer(2, 1), stats.gamesWon, "A table tennis game is an engine set")
        assertEquals(PerPlayer(Ratio(0, 0), Ratio(0, 0)), stats.tiebreaksWon, "A table tennis game is not a tiebreak")
    }

    @Test
    fun aGameThatReached10AllIsADeuceGame() {
        val report = report(match)

        assertEquals(PerPlayer(Ratio(0, 1), Ratio(1, 1)), report.match.deuceGamesWon)
        assertEquals(PerPlayer(Ratio(0, 0), Ratio(0, 0)), report.sets[0].deuceGamesWon, "Game 1 did not reach 10–10")
        // The points that started at 10–10 and 10–11.
        assertEquals(PerPlayer(Ratio(0, 2), Ratio(2, 2)), report.match.rally!!.pointsFromDeuceWon)
    }

    @Test
    fun aTableTennisMatchHasNoServiceGamesAndNoBreakPoints() {
        val serve = report(match).match.serve!!

        assertEquals(PerPlayer(Ratio(0, 0), Ratio(0, 0)), serve.serviceGamesWon)
        assertEquals(PerPlayer(Ratio(0, 0), Ratio(0, 0)), serve.breakPointsWon)
    }

    @Test
    fun gamePointsWonAndSaved() {
        val stats = report(match).match

        // Player 1: 10–3 in game 1 (won), 10–9 in game 2 (lost), and 10–0 in game 3 (won). The last two are match
        // points, because player 1 won game 1. Player 2: 10–11 in game 2 (won).
        assertEquals(PerPlayer(Ratio(2, 3), Ratio(1, 1)), stats.setPointsWon)
        assertEquals(PerPlayer(Ratio(0, 1), Ratio(1, 3)), stats.setPointsSaved)
        assertEquals(PerPlayer(Ratio(1, 2), Ratio(0, 0)), stats.matchPointsWon)
    }

    @Test
    fun theLongestRunOfPointsContinuesIntoTheNextGame() {
        // The last 11 points of game 1 and the first point of game 2.
        assertEquals(PerPlayer(12, 3), report(match).match.longestRun)
        assertEquals(PerPlayer(11, 3), report(match).sets[0].longestRun, "The game scope has only the points of the game")
    }

    @Test
    fun gamesWonFromBehindAndTheDecidingGame() {
        val rally = report(match).match.rally!!

        // Player 1 trailed 0–3 in game 1 and won it. Player 2 trailed by 3 or more in games 1 and 3 and lost them.
        assertEquals(PerPlayer(Ratio(1, 1), Ratio(0, 2)), rally.gamesWonFromBehind)
        assertEquals(PerPlayer(Ratio(1, 1), Ratio(0, 1)), rally.decidingGameWon)
    }

    @Test
    fun aServeTurnIsWonWhenTheServerWinsBothPoints() {
        val rally = report(match).match.rally!!

        // Game 1 (player 1 serves first): player 1 won 3 of 4 turns 2–0, player 2 won 0 of 3 turns.
        // Game 2 (player 2 serves first): 10 turns before 10–10, each 1–1. The points from 10–10 are not turns.
        // Game 3 (player 1 serves first): player 1 won 3 of 3 turns, player 2 won 0 of 2 turns. The end of the game cuts
        // the last turn.
        assertEquals(PerPlayer(Ratio(6, 12), Ratio(0, 10)), rally.serveTurnsWonAll)
        assertEquals(2, rally.serveTurnPoints)
    }

    @Test
    fun withoutAServerMarkTheServeTurnsHaveNoValue() {
        val report = report(match, serverMarks = emptyMap())

        assertNull(report.match.rally!!.serveTurnsWonAll)
        assertEquals(StatRows.NEEDS_SERVER, rows(report).of(MatchStat.SERVE_TURNS_WON).unavailableReason)
    }

    @Test
    fun aTableTennisProjectHidesTheRowsWithNoMeaningAndShowsItsOwnRows() {
        val basic = rows(report(match)).map { it.stat }

        for (hidden in StatRows.TABLE_TENNIS_HIDDEN) {
            assertFalse(hidden in basic, "$hidden is hidden")
        }
        val ownRows = MatchStat.entries.filter { it.tableTennisOnly }
        assertEquals(
            setOf(
                MatchStat.LONGEST_RUN, MatchStat.SERVE_TURNS_WON, MatchStat.GAME_POINTS_SAVED,
                MatchStat.GAMES_WON_FROM_BEHIND, MatchStat.DECIDING_GAME_WON,
            ),
            ownRows.toSet(),
        )
        assertTrue(basic.containsAll(ownRows))
        assertTrue(MatchStat.DEUCE_GAMES_WON in basic)
    }

    @Test
    fun theOtherSportsDoNotShowTheTableTennisRows() {
        val tennis = StatRows.build(report(match).match, MatchRulesV1(), sport = Sport.TENNIS).map { it.stat }

        assertTrue(tennis.none { it.tableTennisOnly })
        assertTrue(MatchStat.BREAK_POINTS_WON in tennis)
    }

    @Test
    fun theRowsHaveTheValuesOfTheTableTennisStatistics() {
        val rows = rows(report(match))

        assertEquals(PerPlayer(StatValue("2"), StatValue("1")), rows.of(MatchStat.SETS_WON).values)
        assertEquals(PerPlayer(StatValue("12"), StatValue("3")), rows.of(MatchStat.LONGEST_RUN).values)
        assertEquals(PerPlayer(StatValue("0/1", "0%"), StatValue("1/3", "33%")), rows.of(MatchStat.GAME_POINTS_SAVED).values)
        assertEquals(PerPlayer(StatValue("1/1", "100%"), StatValue("0/1", "0%")), rows.of(MatchStat.DECIDING_GAME_WON).values)
        assertEquals(PerPlayer(StatValue("0/1", "0%"), StatValue("1/1", "100%")), rows.of(MatchStat.DEUCE_GAMES_WON).values)
        assertEquals(PerPlayer(StatValue("50%", "6/12"), StatValue("0%", "0/10")), rows.of(MatchStat.SERVE_TURNS_WON).values)
    }

    @Test
    fun aGameScopeWithoutADecidingGameOrAGameFromBehindHasNoValueForTheseRows() {
        val report = report(match)
        val game2 = StatRows.build(report.sets[1], bestOf3, StatsSettingsV1(), Sport.TABLE_TENNIS)

        assertEquals(StatRows.NO_DECIDING_GAME, game2.of(MatchStat.DECIDING_GAME_WON).unavailableReason)
        assertEquals(StatRows.NO_GAME_FROM_BEHIND, game2.of(MatchStat.GAMES_WON_FROM_BEHIND).unavailableReason)
    }

    @Test
    fun aMatchWithoutAnEndHasNoDecidingGame() {
        val report = report(match, rules = MatchRulesV1.rallyGames(bestOf = MatchRulesV1.NO_MATCH_END))

        assertEquals(StatRows.NO_MATCH_END, rows(report).of(MatchStat.DECIDING_GAME_WON).unavailableReason)
    }

    @Test
    fun theRowsUseTheTableTennisWords() {
        val rows = rows(report(match))

        assertEquals(tr("stats.row.tt.gamesWon"), rows.of(MatchStat.SETS_WON).label)
        assertEquals(tr("stats.row.tt.gamePointsWon"), rows.of(MatchStat.SET_POINTS_WON).label)
        assertEquals(tr("stats.row.servicePointsWon"), rows.of(MatchStat.SERVICE_POINTS_WON).label)
        assertEquals(tr("stats.row.tt.receivePointsWon"), rows.of(MatchStat.RETURN_POINTS_WON).label)
        assertEquals(tr("stats.row.tt.gamesWonFromDeuce", "score" to "10–10"), rows.of(MatchStat.DEUCE_GAMES_WON).label)
        assertEquals(tr("stats.row.tt.serveTurnsWon", "count" to 2), rows.of(MatchStat.SERVE_TURNS_WON).label)
        // A game to 21 has turns of 5 serves and reaches deuce at 20–20.
        val to21 = MatchRulesV1.rallyGames(bestOf = 3, gamePoints = 21)
        assertEquals(tr("stats.row.tt.serveTurnsWon", "count" to 5), StatRows.label(MatchStat.SERVE_TURNS_WON, StatsSettingsV1(), to21, Sport.TABLE_TENNIS))
        assertEquals("20–20", StatRows.deuceScore(21))
    }

    @Test
    fun aTableTennisProjectWithStoredDetailsShowsNoRowsOfAdvancedMode() {
        // Only tennis has advanced mode. A table tennis project that stores advanced mode and point details uses
        // basic mode.
        val details = mapOf(
            "p1" to PointDetailV1(Ending.SERVE_FAULT),
            "p2" to PointDetailV1(Ending.ACE),
            "p3" to PointDetailV1(Ending.UNRETURNED_SERVE),
            "p4" to PointDetailV1(Ending.WINNER),
        )
        val shown = rows(report("2122", details = details)).map { it.stat }

        assertEquals(rows(report("2122")).map { it.stat }, shown)
        assertTrue(shown.none { it.advanced }, "$shown")
    }

    @Test
    fun theScopesAreGamesWithTheirPoints() {
        val report = report(match + "1211")

        assertTrue(report.hasRallyGames)
        assertEquals(listOf("11-3", "10-12", "11-0"), report(match).setScores())
        assertEquals("2-1", report(match).gamesScore())
        // The match ends with game 3. Thus the points after it do not count.
        assertEquals(4, report.pointsAfterMatchEnd)
        // A game that is not complete shows its points.
        assertEquals(listOf("11-3", "3-1"), report(game1 + "1211").setScores())
    }

    @Test
    fun theCardOfATableTennisMatchShowsTheGamesWonAndTheGameScoresOnASecondLine() {
        val report = report(match)
        val matchCard = StatsCard.content(report, StatsSettingsV1.defaults(Sport.TABLE_TENNIS))
        val gameCard = StatsCard.content(report, StatsSettingsV1.defaults(Sport.TABLE_TENNIS), scope = 2)

        assertEquals("2-1", matchCard.score)
        assertEquals("11-3   10-12   11-0", matchCard.scoreDetail)
        assertTrue(matchCard.rallyGames)
        assertEquals(tr("stats.card.game", "number" to 2), gameCard.title)
        assertEquals("10-12", gameCard.score)
        assertNull(gameCard.scoreDetail)
        // The second line makes the header higher, and the pages still draw.
        assertTrue(StatsCard.pages(matchCard).isNotEmpty())
    }

    @Test
    fun aTennisCardHasNoSecondScoreLine() {
        val tennis = report("1111", rules = MatchRulesV1(), sport = Sport.TENNIS)
        val card = StatsCard.content(tennis, StatsSettingsV1())

        assertNull(card.scoreDetail)
        assertFalse(card.rallyGames)
        assertNull(tennis.gamesScore())
    }

    @Test
    fun tableTennisShowsNoPointLengthRowsAndNoRatings() {
        val shown = rows(report(match)).map { it.stat }

        assertTrue(MatchStat.SHORT_POINTS_WON !in shown && MatchStat.LONG_POINTS_WON !in shown, shown.toString())
        // The average length of the points won stays.
        assertTrue(MatchStat.AVERAGE_POINT_WON in shown)
        // The ratings of table tennis wait for a calibration with real matches (decision 18).
        assertTrue(shown.none { it.group == StatGroup.RATINGS }, shown.toString())
        assertTrue(MatchStat.LONGEST_RUN in shown)
    }

    @Test
    fun theDefaultVideoRowsOfTableTennisAreRowsThatTableTennisShows() {
        val defaults = StatsSettingsV1.defaults(Sport.TABLE_TENNIS)
        val keys = defaults.videoStats.map { assertNotNull(MatchStat.ofKey(it), it) }

        assertTrue(keys.none { it in StatRows.TABLE_TENNIS_HIDDEN })
        // The author's review of 2026-12-08: no point length rows (decision 19).
        assertEquals(
            listOf(MatchStat.POINTS_WON, MatchStat.LONGEST_RUN, MatchStat.SERVICE_POINTS_WON, MatchStat.SET_POINTS_WON, MatchStat.DURATION),
            keys,
        )
        // In basic mode, each default row has a value, and the rows fit one page of the card.
        val basicRows = rows(report(match)).filter { defaults.inVideo(it.stat) }
        assertEquals(keys, basicRows.map { it.stat })
        assertTrue(basicRows.size <= StatsCard.ROWS_PER_PAGE)
        // Tennis keeps its default rows.
        assertEquals(MatchStat.defaultVideoKeys, StatsSettingsV1.defaults(Sport.TENNIS).videoStats)
    }

    private fun rows(report: StatsReport): List<StatRow> =
        StatRows.build(report.match, report.score.rules.normalized(), StatsSettingsV1.defaults(report.score.sport), report.score.sport)

    private fun List<StatRow>.of(stat: MatchStat): StatRow = single { it.stat == stat }

    private fun report(
        winners: String,
        rules: MatchRulesV1 = bestOf3,
        sport: Sport = Sport.TABLE_TENNIS,
        serverMarks: Map<String, Outcome> = mapOf("p1" to Outcome.P1),
        /** The point details that the project stores with advanced mode, or null for no details. */
        details: Map<String, PointDetailV1>? = null,
    ): StatsReport {
        val points = (1..winners.length).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000) }
        val outcomes = points.zip(winners.toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 }
        val score = ScoreV1(sport = sport, outcomes = outcomes, rules = rules, serverMarks = serverMarks)
        val withDetails = if (details == null) score else score.copy(scoringMode = ScoringMode.ADVANCED, details = details)
        return StatsReport.build(EdlV1(points = points), withDetails)
    }
}
