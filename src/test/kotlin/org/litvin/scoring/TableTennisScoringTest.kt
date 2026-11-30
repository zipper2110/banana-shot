package org.litvin.scoring

import org.litvin.points.PointV1
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * B-79: the table tennis rules (docs/table-tennis.md). The winners of the points are a string, for example "1122"
 * (player 1, 1, 2, 2).
 */
class TableTennisScoringTest {
    private val bestOf5 = Sport.TABLE_TENNIS.defaultRules()

    @Test
    fun theDefaultRulesAreBestOf5GamesTo11() {
        assertEquals(MatchStructure.RALLY_GAMES, bestOf5.structure)
        assertEquals(5, bestOf5.bestOfSets)
        assertEquals(11, bestOf5.tiebreakPoints)
        assertEquals(2, bestOf5.serveTurnPoints)
        assertEquals(MatchFormatPreset.TT_BEST_OF_5, MatchFormatPreset.of(bestOf5, Sport.TABLE_TENNIS))
    }

    @Test
    fun aGameIsWonAt11WithATwoPointLead() {
        val states = timeline("1".repeat(11), bestOf5).statesAfterPoint
        assertEquals(10, states[9].p1Pts, "The points are 1, 2, 3, not 15, 30, 40")
        assertTrue(states[9].isTiebreak)
        assertEquals(1, states[10].setsP1, "11–0 wins the game")
        assertEquals(1, states[10].lastSetWonBy)
        assertEquals(0, states[10].p1Pts)
        assertEquals(0, states[10].gamesP1, "Table tennis has no tennis games")
    }

    @Test
    fun at10All_aGameNeedsATwoPointLead() {
        val tenAll = "12".repeat(10)
        val states = timeline(tenAll + "1" + "2" + "1" + "1", bestOf5).statesAfterPoint
        assertNull(states[20].lastSetWonBy, "11–10 does not win the game")
        assertNull(states[22].lastSetWonBy, "12–11 does not win the game")
        assertEquals(1, states[23].lastSetWonBy, "13–11 wins the game")
        val sets = timeline(tenAll + "1211", bestOf5).setsAfterPoint.last()
        assertEquals(listOf(ScoringEngine.SetScore(13, 11, false)), sets, "The engine stores the points of the game")
    }

    @Test
    fun aBestOf5MatchEndsAfterThreeGames() {
        val game1 = "1".repeat(11)
        val game2 = "2".repeat(11)
        val timeline = timeline(game1 + game2 + game1 + game1 + "1", bestOf5)
        val end = timeline.statesAfterPoint[43]
        assertTrue(end.matchEnded)
        assertEquals(3, end.setsP1)
        assertEquals(1, end.setsP2)
        assertEquals(end.copy(lastSetWonBy = null), timeline.statesAfterPoint[44], "The points after the match point do not count")
        assertEquals(43, MatchStats.matchEndIndex(timeline, bestOf5))
    }

    @Test
    fun aBestOf7MatchNeedsFourGames() {
        val rules = MatchRulesV1.rallyGames(bestOf = 7)
        assertEquals(7, rules.normalized().bestOfSets, "Best of 7 stays 7")
        val game = "1".repeat(11)
        val states = timeline(game.repeat(4), rules).statesAfterPoint
        assertFalse(states[32].matchEnded)
        assertTrue(states[43].matchEnded)
    }

    @Test
    fun theServerChangesEveryTwoPointsAndEveryPointFrom10All() {
        val tenAll = "12".repeat(10)
        val servers = timeline(tenAll + "12" + "1", bestOf5, mapOf("p1" to Outcome.P1)).serverOfPoint
        assertEquals(listOf(1, 1, 2, 2, 1, 1, 2, 2), servers.take(8))
        // 20 points before 10–10: ten turns of two, thus player 1 serves at 10–10.
        assertEquals(1, servers[20], "10–10")
        assertEquals(2, servers[21], "11–10")
        assertEquals(1, servers[22], "11–11")
    }

    @Test
    fun theFirstReceiverOfAGameServesFirstInTheNextGame() {
        val servers = timeline("1".repeat(11) + "1", bestOf5, mapOf("p1" to Outcome.P1)).serverOfPoint
        assertEquals(1, servers[0])
        assertEquals(2, servers[11], "Player 2 received first in game 1")
    }

    @Test
    fun aGameTo21HasTurnsOfFiveServes() {
        val rules = MatchRulesV1.rallyGames(bestOf = 3, gamePoints = 21)
        assertEquals(5, rules.serveTurnPoints)
        val servers = timeline("12".repeat(5) + "1", rules, mapOf("p1" to Outcome.P1)).serverOfPoint
        assertEquals(listOf(1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 1), servers)
    }

    @Test
    fun aGameIsAGameStakeOfTheSetKindAndTheLastGameIsAMatchStake() {
        val timeline = timeline("1".repeat(11 * 3), bestOf5)
        assertEquals(ScoringEngine.Stake.NONE, timeline.stakesOfPoint[9].p1, "9–0")
        assertEquals(ScoringEngine.Stake.SET, timeline.stakesOfPoint[10].p1, "Game point at 10–0")
        assertEquals(ScoringEngine.Stake.MATCH, timeline.stakesOfPoint[32].p1, "Match point at 2–0 in games, 10–0")
    }

    @Test
    fun tableTennisHasNoDecidingPointAndNoManualScoring() {
        val tenAll = ScoringEngine.MatchState(10, 10, 0, 0, 0, 0, null, null, true)
        assertFalse(ScoringEngine.isDecidingPoint(tenAll, bestOf5))
        assertFalse(bestOf5.copy(manualScoring = true).normalized().manualScoring)
    }

    @Test
    fun anOverrideOfTheGamesSetsThePhaseOfTheMatch() {
        val points = points(2)
        val override = ScoreOverrideV1(
            sets = listOf(SetGamesV1(11, 5), SetGamesV1(11, 9)),
            points = ScorePairV1(4, 3),
        )
        val timeline = ScoringEngine.timeline(
            points, outcomes(points, "11"), bestOf5, ManualScoreMarks(overrides = mapOf("p1" to override)),
        )
        val after = timeline.statesAfterPoint[0]
        assertEquals(2, after.setsP1)
        assertEquals(4, after.p1Pts)
        assertTrue(after.isTiebreak)
        assertFalse(after.matchEnded)
        assertEquals(5, timeline.statesAfterPoint[1].p1Pts)
    }

    @Test
    fun oneServe_aServeFaultGivesThePointToTheReceiver() {
        val points = points(1)
        val score = ScoreV1(
            sport = Sport.TABLE_TENNIS,
            rules = bestOf5,
            serverMarks = mapOf("p1" to Outcome.P1),
            details = mapOf("p1" to PointDetailV1(Ending.SERVE_FAULT)),
        )
        val packs = ServePacks.of(points, score.outcomes, score.details, Sport.TABLE_TENNIS.servesPerPoint)
        assertEquals(ClipKind.DOUBLE_FAULT, packs.of("p1")?.kind)
        assertEquals(Outcome.P2, PointDetails.resolveOutcomes(points, score)["p1"])
        assertEquals(1, packs.serveAt(points[0].endMs + 1L), "No second serve")
    }

    @Test
    fun aTableTennisScoreFileHasVersion2() {
        val dir = Files.createTempDirectory("tt-score").toFile()
        val path = ScoreIO.scoreFilePath(dir.absolutePath)
        ScoreIO.write(path, ScoreV1.newProject(Sport.TABLE_TENNIS, bestOf5))
        val read = ScoreIO.read(path)
        assertEquals(2, read.version)
        assertEquals(Sport.TABLE_TENNIS, read.sport)
        assertEquals(bestOf5, read.rules)
        ScoreIO.write(path, ScoreV1())
        assertEquals(1, ScoreIO.read(path).version, "A tennis file stays version 1")
    }

    @Test
    fun aScoreFileOfANewerVersionDoesNotOpen() {
        val dir = Files.createTempDirectory("tt-newer").toFile()
        val file = java.io.File(dir, "score.json")
        file.writeText("""{"version": 3, "outcomes": {}}""")
        val failure = assertFailsWith<NewerScoreFileException> { ScoreIO.read(file.absolutePath) }
        assertEquals(3, failure.fileVersion)
    }

    private fun timeline(
        winners: String,
        rules: MatchRulesV1,
        serverMarks: Map<String, Outcome> = emptyMap(),
    ): ScoringEngine.Timeline {
        val points = points(winners.length)
        return ScoringEngine.timeline(points, outcomes(points, winners), rules, serverMarks = serverMarks)
    }

    private fun points(count: Int) = (1..count).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000) }

    private fun outcomes(points: List<PointV1>, winners: String) =
        points.zip(winners.toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 }
}
