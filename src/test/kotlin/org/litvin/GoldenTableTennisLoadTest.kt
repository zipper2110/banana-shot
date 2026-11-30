package org.litvin

import org.junit.jupiter.api.extension.ExtendWith
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.Outcome
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.PointDetails
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoreboardStyleId
import org.litvin.scoring.ScoringEngine
import org.litvin.scoring.ScoringEngine.Stake
import org.litvin.scoring.ServePacks
import org.litvin.scoring.ClipKind
import org.litvin.scoring.ScoringEngine.SetScore
import org.litvin.scoring.Sport
import org.litvin.shared.util.PaidEdition
import org.litvin.stats.MatchStat
import org.litvin.stats.StatRow
import org.litvin.stats.StatRows
import org.litvin.stats.StatValue
import org.litvin.stats.StatsReport
import org.litvin.stats.StatsSettingsV1
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * B-79: a table tennis project as the app writes it (`golden/table-tennis`). The match is best of 5 games to 11, and
 * Mia Hoffmann (player 1) wins 3–1:
 * - Game 1, 11–7. A server mark on the first point: player 1 serves.
 * - Game 2, 12–14. The game goes past 10–10, then the serve changes after each point.
 * - Game 3, 11–9, in advanced mode: an ace, winners, errors, a let ("g3let"), and a serve fault of player 2 ("g3p7").
 * - Game 4, 11–6. The video misses the start of the game: a score override sets 5–3 after the first point ("g4p1").
 *
 * The project also has 4 favorites, a note, and 2 comments.
 */
@ExtendWith(PaidEdition::class)
class GoldenTableTennisLoadTest {
    private val base = File(this::class.java.classLoader.getResource("golden/table-tennis/score.json")!!.toURI()).parentFile
    private val score: ScoreV1 = ScoreIO.read(File(base, "score.json").absolutePath)
    private val edl: EdlV1 = EdlIO.read(File(base, "edl.json").absolutePath)
    private val points = edl.points.sortedBy { it.startMs }
    private val timeline = ScoringEngine.timeline(points, score.outcomes, score.rules, score.manualMarks(), score.serverMarks)

    private fun index(id: String) = points.indexOfFirst { it.id == id }.also { assertTrue(it >= 0, "No point $id") }

    @Test
    fun theProjectLoadsWithItsSportRulesNamesAndExtras() {
        assertEquals(Sport.TABLE_TENNIS, score.sport)
        assertEquals(2, score.version)
        assertEquals(MatchStructure.RALLY_GAMES, score.rules.structure)
        assertEquals(5, score.rules.bestOfSets)
        assertEquals(11, score.rules.tiebreakPoints)
        assertEquals(2, score.rules.serveTurnPoints)
        assertFalse(score.rules.manualScoring)
        assertEquals("Mia Hoffmann", score.player1Name)
        assertEquals("Sara Lindqvist", score.player2Name)
        assertEquals(ScoreboardStyleId.TABLE_TENNIS, score.scoreboard.style)
        assertTrue(score.isAdvanced)
        assertEquals(mapOf("g1p1" to Outcome.P1), score.serverMarks)

        assertEquals(75, points.size, "74 points and one let")
        assertEquals(listOf("g1p9", "g2p26", "g3p20", "g4p10"), points.filter { it.favorite }.map { it.id })
        assertTrue(points.single { it.id == "g2p21" }.notes!!.contains("10-10"))
        assertEquals(listOf("10–10", "Match point!"), edl.comments.map { it.text })
    }

    @Test
    fun theStoredWinnersAreTheWinnersThatTheDetailsGive() {
        // The app stores the winners after PointDetails.resolve. A file that the app wrote does not change on a load.
        assertEquals(score.outcomes, PointDetails.resolveOutcomes(points, score))

        val packs = ServePacks.of(points, score.outcomes, score.details, score.sport.servesPerPoint)
        assertEquals(ClipKind.LET, packs.of("g3let")!!.kind)
        // One serve: the first serve fault ends the pack and gives the point to the receiver (player 1).
        assertEquals(ClipKind.DOUBLE_FAULT, packs.of("g3p7")!!.kind)
        assertEquals(2, timeline.serverOfPoint[index("g3p7")])
        assertEquals(Outcome.P1, score.outcomes["g3p7"])
        assertTrue(packs.clips.none { it.serve == 2 }, "Table tennis has no 2nd serve")
        // The ace and the unreturned serve go to the server.
        assertEquals(1, timeline.serverOfPoint[index("g3p1")])
        assertEquals(Outcome.P1, score.outcomes["g3p1"])
        assertEquals(2, timeline.serverOfPoint[index("g3p4")])
        assertEquals(Outcome.P2, score.outcomes["g3p4"])
    }

    @Test
    fun theMatchEndsAfterTheLastPointWithThreeGamesToOne() {
        val last = timeline.statesAfterPoint.last()

        assertTrue(last.matchEnded)
        assertFalse(last.isTiebreak)
        assertEquals(3 to 1, last.setsP1 to last.setsP2)
        assertEquals(0 to 0, last.gamesP1 to last.gamesP2)
        assertEquals(
            listOf(SetScore(11, 7, false), SetScore(12, 14, false), SetScore(11, 9, false), SetScore(11, 6, false)),
            timeline.setsAfterPoint.last(),
        )
        // The match ends with the last point, not before it.
        assertFalse(timeline.stateBefore(points.lastIndex).matchEnded)
        assertEquals(1, last.lastSetWonBy)
    }

    @Test
    fun theGamesEndAtTheirLastPoints() {
        assertEquals(1, timeline.statesAfterPoint[index("g1p18")].lastSetWonBy)
        assertEquals(2, timeline.statesAfterPoint[index("g2p26")].lastSetWonBy)
        assertEquals(1, timeline.statesAfterPoint[index("g3p20")].lastSetWonBy)
        // The let does not change the score.
        assertEquals(timeline.stateBefore(index("g3let")), timeline.statesAfterPoint[index("g3let")])
        // The override sets 5–3 after the first point of game 4. The next points count from it.
        val afterOverride = timeline.statesAfterPoint[index("g4p1")]
        assertEquals(5 to 3, afterOverride.p1Pts to afterOverride.p2Pts)
        assertEquals(2 to 1, afterOverride.setsP1 to afterOverride.setsP2)
    }

    @Test
    fun theServerChangesEveryTwoPointsAndEveryPointFrom10All() {
        val servers = timeline.serverOfPoint
        // Game 1: the server mark. Player 1 serves points 1–2, player 2 points 3–4.
        assertEquals(listOf(1, 1, 2, 2, 1), (1..5).map { servers[index("g1p$it")] })
        // Each game starts with the first receiver of the game before it.
        assertEquals(2, servers[index("g2p1")])
        assertEquals(1, servers[index("g3p1")])
        assertEquals(2, servers[index("g4p1")])
        // Game 2 reaches 10–10 before point 21. From there, the server changes after each point.
        val at10All = timeline.stateBefore(index("g2p21"))
        assertEquals(10 to 10, at10All.p1Pts to at10All.p2Pts)
        assertEquals(listOf(2, 1, 2, 1, 2, 1), (21..26).map { servers[index("g2p$it")] })
        // The let has the server of the point that is played again.
        assertEquals(2, servers[index("g3let")])
        // Game 3 at 10–9: player 2 serves.
        val at10to9 = timeline.stateBefore(index("g3p20"))
        assertEquals(10 to 9, at10to9.p1Pts to at10to9.p2Pts)
        assertEquals(2, servers[index("g3p20")])
        // After the override (5–3, 8 points played), player 2 serves 2 points, then player 1.
        assertEquals(listOf(2, 2, 1, 1), (2..5).map { servers[index("g4p$it")] })
    }

    @Test
    fun theStakesAreGamePointsAndMatchPoints() {
        val stakes = timeline.stakesOfPoint
        assertEquals(Stake.SET, stakes[index("g1p18")].p1, "10–7 in game 1")
        // Game 2: player 2 at 9–10, player 1 at 11–10 and 12–11, player 2 at 12–13.
        assertEquals(Stake.SET, stakes[index("g2p20")].p2)
        assertEquals(Stake.SET, stakes[index("g2p22")].p1)
        assertEquals(Stake.SET, stakes[index("g2p24")].p1)
        assertEquals(Stake.SET, stakes[index("g2p26")].p2)
        assertEquals(Stake.NONE, stakes[index("g2p21")].p1, "10–10 is not a game point")
        assertEquals(Stake.SET, stakes[index("g3p20")].p1, "10–9 in game 3")
        assertEquals(Stake.MATCH, stakes[index("g4p9")].p1, "10–5 in game 4")
        assertEquals(Stake.MATCH, stakes[index("g4p10")].p1, "10–6 in game 4")
        assertTrue(points.indices.none { ScoringEngine.isDecidingPoint(timeline.stateBefore(it), score.rules) })
    }

    @Test
    fun theStatisticsShowTheTableTennisRows() {
        val report = StatsReport.build(edl, score)
        val rows = StatRows.build(report.match, score.rules.normalized(), StatsSettingsV1.defaults(score.sport), score.sport)
        val shown = rows.map { it.stat }

        assertEquals(listOf("11-7", "12-14", "11-9", "11-6"), report.setScores())
        assertEquals("3-1", report.gamesScore())
        assertEquals(0, report.pointsAfterMatchEnd)
        assertTrue(shown.none { it in StatRows.TABLE_TENNIS_HIDDEN }, "$shown")
        assertTrue(
            shown.containsAll(
                listOf(
                    MatchStat.SETS_WON, MatchStat.LONGEST_RUN, MatchStat.UNRETURNED_SERVES, MatchStat.DOUBLE_FAULTS,
                    MatchStat.SERVICE_POINTS_WON, MatchStat.RETURN_POINTS_WON, MatchStat.SERVE_TURNS_WON,
                    MatchStat.SET_POINTS_WON, MatchStat.GAME_POINTS_SAVED, MatchStat.MATCH_POINTS_WON,
                    MatchStat.DEUCE_GAMES_WON, MatchStat.GAMES_WON_FROM_BEHIND, MatchStat.DECIDING_GAME_WON,
                    MatchStat.WINNERS, MatchStat.UNFORCED_ERRORS, MatchStat.FORCED_ERRORS,
                ),
            ),
            "$shown",
        )
        assertEquals(tr("stats.row.tt.gamesWon"), rows.of(MatchStat.SETS_WON).label)

        assertEquals(PerPlayer(StatValue("40", "54%"), StatValue("34", "46%")), rows.of(MatchStat.POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("3"), StatValue("1")), rows.of(MatchStat.SETS_WON).values)
        assertEquals(PerPlayer(StatValue("3"), StatValue("3")), rows.of(MatchStat.LONGEST_RUN).values)
        // Service winners: the ace of player 1 and the unreturned serve of player 2. The serve fault of player 2.
        assertEquals(PerPlayer(StatValue("1"), StatValue("1")), rows.of(MatchStat.UNRETURNED_SERVES).values)
        assertEquals(PerPlayer(StatValue("0"), StatValue("1")), rows.of(MatchStat.DOUBLE_FAULTS).values)
        // Each player serves 37 of the 74 points. The let is not a point.
        assertEquals(PerPlayer(StatValue("51%", "19/37"), StatValue("43%", "16/37")), rows.of(MatchStat.SERVICE_POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("57%", "21/37"), StatValue("49%", "18/37")), rows.of(MatchStat.RETURN_POINTS_WON).values)
        // Game points: player 1 at 10–7, 11–10, 12–11, 10–8, 10–9, 10–5, 10–6; player 2 at 9–10 and 12–13.
        assertEquals(PerPlayer(StatValue("3/7", "43%"), StatValue("1/2", "50%")), rows.of(MatchStat.SET_POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("1/2", "50%"), StatValue("4/7", "57%")), rows.of(MatchStat.GAME_POINTS_SAVED).values)
        assertEquals(PerPlayer(StatValue("1/2", "50%"), StatValue("0/0")), rows.of(MatchStat.MATCH_POINTS_WON).values)
        assertEquals(PerPlayer(StatValue("0/1", "0%"), StatValue("1/1", "100%")), rows.of(MatchStat.DEUCE_GAMES_WON).values)
        // Player 2 trailed by 3 or more in games 1 and 4, and lost them.
        assertEquals(PerPlayer(StatValue("0/0"), StatValue("0/2", "0%")), rows.of(MatchStat.GAMES_WON_FROM_BEHIND).values)
        // A 3–1 match in a best of 5 has no deciding game.
        assertEquals(StatRows.NO_DECIDING_GAME, rows.of(MatchStat.DECIDING_GAME_WON).unavailableReason)
        assertEquals(PerPlayer(StatValue("1"), StatValue("2")), rows.of(MatchStat.WINNERS).values)
        assertEquals(PerPlayer(StatValue("1"), StatValue("0")), rows.of(MatchStat.FORCED_ERRORS).values)
        assertEquals(PerPlayer(StatValue("1"), StatValue("2")), rows.of(MatchStat.UNFORCED_ERRORS).values)
    }

    @Test
    fun theExportSpansShowTheGamesWonThePointsAndTheBadges() {
        val spans = exportSpans()
        val byId = points.map { it.id }.zip(spans).toMap()
        val gamePoint = DisplayFormats.upper(tr("video.badge.gamePoint"))
        val matchPoint = DisplayFormats.upper(tr("video.badge.matchPoint"))

        assertEquals(points.size, spans.size)
        assertTrue(spans.all { it.sport == Sport.TABLE_TENNIS && it.serveMark == null })
        assertEquals("Mia Hoffmann" to "Sara Lindqvist", spans[0].p1Name to spans[0].p2Name)

        // Game 3 at 10–9: player 1 leads 1–1 in games, player 2 serves, game point.
        val at10to9 = byId.getValue("g3p20")
        val display = ScoreboardComponent.display(at10to9)
        assertEquals("10" to "9", display.player1PointText to display.player2PointText)
        assertEquals(1 to 1, display.player1Games to display.player2Games)
        assertEquals(listOf(11 to 7, 12 to 14), display.gameScores)
        assertEquals(2, display.server)
        assertEquals(gamePoint, at10to9.badge)
        assertEquals(gamePoint, display.badge)

        // 10–10 in game 2: no badge (no deuce), and player 2 serves.
        val at10All = ScoreboardComponent.display(byId.getValue("g2p21"))
        assertEquals("10" to "10", at10All.player1PointText to at10All.player2PointText)
        assertNull(at10All.badge)
        assertEquals(2, at10All.server)
        assertEquals(gamePoint, byId.getValue("g2p22").badge, "11–10")
        assertEquals(gamePoint, byId.getValue("g2p26").badge, "12–13")

        // The let shows the score before it (1–2).
        val let = ScoreboardComponent.display(byId.getValue("g3let"))
        assertEquals("1" to "2", let.player1PointText to let.player2PointText)

        // The override: the point after it starts at 5–3.
        val afterOverride = ScoreboardComponent.display(byId.getValue("g4p2"))
        assertEquals("5" to "3", afterOverride.player1PointText to afterOverride.player2PointText)
        assertEquals(2 to 1, afterOverride.player1Games to afterOverride.player2Games)

        // Match points at 10–5 and 10–6.
        assertEquals(matchPoint, byId.getValue("g4p9").badge)
        assertEquals(matchPoint, byId.getValue("g4p10").badge)
        assertNull(byId.getValue("g4p8").badge, "9–5")
        assertEquals(setOf(gamePoint, matchPoint), spans.mapNotNull { it.badge }.toSet())
    }

    @Test
    fun theFinalBoardOfAFullVideoShowsTheGamesWon() {
        val spans = ScoreboardTimelineBuilder.build(
            points = points, outcomes = score.outcomes, idleTrim = false, player1Name = score.player1Name,
            player2Name = score.player2Name, rules = score.rules, manualMarks = score.manualMarks(),
            serverMarks = score.serverMarks, sport = score.sport, fullVideo = true,
        )
        val final = ScoreboardComponent.display(spans.last())

        assertTrue(spans.last().matchEnded)
        assertEquals(3 to 1, final.player1Games to final.player2Games)
        assertFalse(final.showsPoints)
        assertEquals(listOf(11 to 7, 12 to 14, 11 to 9, 11 to 6), final.gameScores)
        assertNull(final.badge)
    }

    @Test
    fun theProjectKeepsItsDataAfterSaveAndLoad() {
        val copy = Files.createTempFile("table-tennis-score-", ".json").toFile()
        val edlCopy = Files.createTempFile("table-tennis-edl-", ".json").toFile()
        try {
            ScoreIO.write(copy.absolutePath, score)
            assertEquals(score, ScoreIO.read(copy.absolutePath))
            EdlIO.write(edlCopy.absolutePath, edl)
            assertEquals(edl, EdlIO.read(edlCopy.absolutePath))
        } finally {
            copy.delete()
            edlCopy.delete()
        }
    }

    /** The spans of an export of all points with the scoreboard, as the export planner makes them. */
    private fun exportSpans(): List<OverlaySpan> = ScoreboardTimelineBuilder.build(
        points = points,
        outcomes = score.outcomes,
        idleTrim = true,
        player1Name = score.player1Name,
        player2Name = score.player2Name,
        rules = score.rules,
        manualMarks = score.manualMarks(),
        serverMarks = score.serverMarks,
        sport = score.sport,
        secondServeIds = ScoreboardTimelineBuilder.secondServeIds(points, score),
    )

    private fun List<StatRow>.of(stat: MatchStat): StatRow = single { it.stat == stat }
}
