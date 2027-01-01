package org.litvin.scoring

import org.litvin.points.PointV1
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A typed score after a point that puts back the game that the marked winners had ended (the user, 2027-01-01): points
 * other than 0–0, and games or sets that are not the ones of the engine after the game end. The game did not end: no
 * game flag, no set flag, and the server of the game stays. Before, the serve went to the other player one game too
 * early, on the scoreboard and in the statistics. Typed points alone after a game end are points of the next game.
 */
class TypedScoreServeTest {
    /** 0–0 in games and 40–40: the engine has 1–0 in games after the 4th point of Ann. */
    private val deuce = ScoreOverrideV1(games = ScorePairV1(0, 0), points = ScorePairV1(3, 3))

    /** Ann (player 1) wins 4 points, the user typed 0–0, 40–40 after the 4th, and Bea wins the next 2: the game of Bea. */
    private val gameWithTypedDeuce = "111122"

    @Test
    fun aTypedDeuceWithNoMarkEndsNoGame() {
        val line = timeline(gameWithTypedDeuce + "1111", mapOf(4 to deuce))

        assertNull(line.statesAfterPoint[3].lastGameWonBy)
        assertEquals(3, line.statesAfterPoint[3].p1Pts)
        assertEquals(3, line.statesAfterPoint[3].p2Pts)
        assertEquals(2, line.statesAfterPoint[5].lastGameWonBy, "Bea wins the game at point 6")
        assertEquals(1, line.statesAfterPoint[9].lastGameWonBy)
        // With no server mark, the score has no servers
        assertEquals(List(10) { null }, line.serverOfPoint)
    }

    @Test
    fun aMarkBeforeTheTypedScoreKeepsTheServerOfTheGame() {
        val line = timeline(gameWithTypedDeuce + "1111", mapOf(4 to deuce), marks = mapOf(1 to Outcome.P2))

        assertEquals(List(6) { 2 } + List(4) { 1 }, line.serverOfPoint)
    }

    @Test
    fun aMarkAfterTheTypedScoreGivesTheSameServers() {
        // The first mark is on the first point of the next game: Ann serves it
        val line = timeline(gameWithTypedDeuce + "1111", mapOf(4 to deuce), marks = mapOf(7 to Outcome.P1))

        assertEquals(List(6) { 2 } + List(4) { 1 }, line.serverOfPoint)
    }

    @Test
    fun aMarkOfTheUserWinsOverTheComputedServer() {
        // The user marked Ann as the server of point 5: the mark wins, also in the same game
        val line = timeline(gameWithTypedDeuce + "1111", mapOf(4 to deuce), marks = mapOf(1 to Outcome.P2, 5 to Outcome.P1))

        assertEquals(listOf(2, 2, 2, 2, 1, 1, 2, 2, 2, 2), line.serverOfPoint)
    }

    @Test
    fun aTypedFortyThirtyInTheSameGamesKeepsTheServer() {
        // The doubles case: the games of the game before the point and 40–30
        val line = timeline("1111" + "1111", mapOf(4 to ScoreOverrideV1(games = ScorePairV1(0, 0), points = ScorePairV1(3, 2))), marks = mapOf(1 to Outcome.P2))

        assertNull(line.statesAfterPoint[3].lastGameWonBy)
        assertEquals(1, line.statesAfterPoint[4].lastGameWonBy, "Ann wins the game at point 5")
        assertEquals(List(5) { 2 } + List(3) { 1 }, line.serverOfPoint)
    }

    @Test
    fun typedPointsAloneAfterAGameEndArePointsOfTheNextGame() {
        // The first point of the next game is not in the video: the user typed only 15–0 after point 4
        val line = timeline("1111" + "2222", mapOf(4 to ScoreOverrideV1(points = ScorePairV1(1, 0))), marks = mapOf(1 to Outcome.P2))

        assertEquals(1, line.statesAfterPoint[3].lastGameWonBy)
        assertEquals(1, line.statesAfterPoint[3].gamesP1)
        assertEquals(List(4) { 2 } + List(4) { 1 }, line.serverOfPoint)
    }

    @Test
    fun typedGamesOfTheEngineAndPointsAfterAGameEndKeepTheGameEnd() {
        // The engine has 1–0 in games after point 4, and the user typed 1–0 and 15–0
        val typed = ScoreOverrideV1(games = ScorePairV1(1, 0), points = ScorePairV1(1, 0))
        val line = timeline("1111" + "2222", mapOf(4 to typed), marks = mapOf(1 to Outcome.P2))

        assertEquals(1, line.statesAfterPoint[3].lastGameWonBy)
        assertEquals(List(4) { 2 } + List(4) { 1 }, line.serverOfPoint)
    }

    @Test
    fun aTypedZeroAfterAWonGameStaysAsBefore() {
        // 0–0 says that the game ended: the flag and the change of the server stay
        val line = timeline("1111" + "2222", mapOf(4 to ScoreOverrideV1(points = ScorePairV1(0, 0))), marks = mapOf(1 to Outcome.P2))

        assertEquals(1, line.statesAfterPoint[3].lastGameWonBy)
        assertEquals(List(4) { 2 } + List(4) { 1 }, line.serverOfPoint)
    }

    @Test
    fun aTypedScoreThatOnlySkipsGamesKeepsTheServeOrder() {
        // The user typed 3–1 in games after a won game: nobody knows who served the skipped games
        val skip = ScoreOverrideV1(games = ScorePairV1(3, 1), points = ScorePairV1(0, 0))
        val line = timeline("1111" + "2222", mapOf(4 to skip), marks = mapOf(1 to Outcome.P2))

        assertEquals(1, line.statesAfterPoint[3].lastGameWonBy)
        assertEquals(List(4) { 2 } + List(4) { 1 }, line.serverOfPoint)
    }

    @Test
    fun aGameThatAlsoEndedASetEndsNoSet() {
        // Ann leads 5–0 and wins 4 points: the set. The user typed 5–0 and 40–40 after the 4th point.
        val start = ScoreOverrideV1(games = ScorePairV1(5, 0), points = ScorePairV1(1, 0))
        val typed = ScoreOverrideV1(games = ScorePairV1(5, 0), points = ScorePairV1(3, 3))
        val line = timeline("1111" + "22", mapOf(1 to start, 4 to typed), marks = mapOf(1 to Outcome.P2))

        assertNull(line.statesAfterPoint[3].lastGameWonBy)
        assertNull(line.statesAfterPoint[3].lastSetWonBy)
        assertEquals(List(6) { 2 }, line.serverOfPoint)
    }

    @Test
    fun aTiebreakThatTheTypedScoreContinuesKeepsItsServeTurns() {
        // 6–6 in games: a tiebreak. Ann serves its first point and wins 7 points. The user typed 6–6 and 6–6 after the 7th.
        val start = ScoreOverrideV1(games = ScorePairV1(6, 6))
        val tiebreak = ScoreOverrideV1(games = ScorePairV1(6, 6), points = ScorePairV1(6, 6))
        val plain = timeline("1".repeat(8), emptyMap(), marks = mapOf(1 to Outcome.P1), startAt = start)
        val line = timeline("1".repeat(8), mapOf(7 to tiebreak), marks = mapOf(1 to Outcome.P1), startAt = start)

        assertEquals(1, plain.statesAfterPoint[6].lastGameWonBy, "Without the typed score, point 7 wins the tiebreak")
        assertNull(line.statesAfterPoint[6].lastGameWonBy)
        assertNull(line.statesAfterPoint[6].lastSetWonBy)
        // The serve turns of the tiebreak before the typed score stay
        assertEquals(plain.serverOfPoint.take(7), line.serverOfPoint.take(7))
        // Point 8 is point 13 of the tiebreak (6–6): the first server serves it
        assertEquals(1, line.serverOfPoint[7])
    }

    @Test
    fun aTableTennisGameThatTheTypedScoreContinuesKeepsItsServer() {
        val rules = MatchRulesV1(structure = MatchStructure.RALLY_GAMES, tiebreakPoints = 11, serveTurnPoints = 2, bestOfSets = 5)
        // Ann wins 11 points: the game. The user typed 0–0 in games and 10–10 after the 11th point.
        val typed = ScoreOverrideV1(sets = emptyList(), points = ScorePairV1(10, 10))
        val line = timeline("1".repeat(12), mapOf(11 to typed), rules, mapOf(1 to Outcome.P1))
        // The same game that gets to 10–10 with no typed score
        val reference = timeline("12".repeat(10) + "1", emptyMap(), rules, mapOf(1 to Outcome.P1))

        assertNull(line.statesAfterPoint[10].lastSetWonBy)
        assertEquals(reference.serverOfPoint[20], line.serverOfPoint[11], "The serve at 10–10 is the same")
        // Typed points alone are points of the next game
        val next = timeline("1".repeat(12), mapOf(11 to ScoreOverrideV1(points = ScorePairV1(1, 0))), rules, mapOf(1 to Outcome.P1))
        assertEquals(1, next.statesAfterPoint[10].lastSetWonBy)
    }

    @Test
    fun padelWithTheStarPointKeepsTheServerOfTheGame() {
        val rules = MatchRulesV1(deuce = DeuceRule.STAR_POINT)
        val line = timeline(gameWithTypedDeuce + "1111", mapOf(4 to deuce), rules, mapOf(1 to Outcome.P2))

        assertNull(line.statesAfterPoint[3].lastGameWonBy)
        assertEquals(List(6) { 2 } + List(4) { 1 }, line.serverOfPoint)
    }

    /**
     * The timeline of [winners] ("1" or "2" for each point). [typed] and [marks] use point numbers from 1. [startAt] is
     * a typed score on a point 0 before the others, with no winner.
     */
    private fun timeline(
        winners: String,
        typed: Map<Int, ScoreOverrideV1>,
        rules: MatchRulesV1 = MatchRulesV1(),
        marks: Map<Int, Outcome> = emptyMap(),
        startAt: ScoreOverrideV1? = null,
    ): ScoringEngine.Timeline {
        val points = (1..winners.length).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000) }
        val outcomes = points.zip(winners.toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 }
        val overrides = typed.mapKeys { (n, _) -> "p$n" }
        val line = ScoringEngine.timeline(
            listOfNotNull(startAt?.let { PointV1(id = "p0", startMs = 0, endMs = 5_000) }) + points,
            outcomes, rules,
            ManualScoreMarks(overrides = overrides + listOfNotNull(startAt?.let { "p0" to it })),
            marks.mapKeys { (n, _) -> "p$n" } + listOfNotNull(startAt?.let { marks[1]?.let { m -> "p0" to m } }),
        )
        if (startAt == null) return line
        // Without the point 0
        return ScoringEngine.Timeline(
            line.statesAfterPoint[0], line.statesAfterPoint.drop(1), line.setsAfterPoint.drop(1),
            line.serverOfPoint.drop(1), line.stakesOfPoint.drop(1),
        )
    }
}
