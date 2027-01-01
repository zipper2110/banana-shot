package org.litvin.stats

import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.Ratio
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScorePairV1
import org.litvin.scoring.ScoreV1
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TypedScoreCheckTest {
    @Test
    fun aTypedDeuceEndsNoGameAndGivesNoBreak() {
        // Bea serves. Ann wins 4 points, but the user typed 0-0 and 40-40 after the 4th point. Then Bea wins 2 points.
        val report = report(ScoreOverrideV1(games = ScorePairV1(0, 0), points = ScorePairV1(3, 3)))
        val serve = report.match.serve!!

        assertNull(report.timeline.statesAfterPoint[3].lastGameWonBy, "The typed score says that the game goes on")
        assertEquals(2, report.timeline.statesAfterPoint[5].lastGameWonBy)
        // The score of points 1 to 4 is not known: no break point
        assertEquals(PerPlayer(Ratio(0, 0), Ratio(0, 0)), serve.breakPointsWon)
        assertEquals(Ratio(1, 1), serve.serviceGamesWon.p2)
        assertEquals(PerPlayer(Ratio(0, 1), Ratio(1, 1)), report.match.deuceGamesWon)
    }

    @Test
    fun typedPointsAloneAfterAGameEndKeepTheBreak() {
        // The user typed only 15-0 after the 4th point: a point of the next game is not in the video
        val report = report(ScoreOverrideV1(points = ScorePairV1(1, 0)))

        assertEquals(1, report.timeline.statesAfterPoint[3].lastGameWonBy)
        assertEquals(Ratio(1, 1), report.match.serve!!.breakPointsWon.p1)
    }

    @Test
    fun aTypedScoreThatAgreesChangesNothing() {
        // The typed score after the 4th point is the score of the engine: Ann broke the serve
        val report = report(ScoreOverrideV1(games = ScorePairV1(1, 0), points = ScorePairV1(0, 0)))

        assertEquals(1, report.timeline.statesAfterPoint[3].lastGameWonBy)
        assertEquals(Ratio(1, 1), report.match.serve!!.breakPointsWon.p1)
    }

    @Test
    fun aTypedDeuceGivesTheRightServerOnTheScoreboardAndInTheStatistics() {
        // Bea serves game 1. Ann wins 4 points, the user typed 0-0 and 40-40 after the 4th, and Bea wins the game. Then Ann, Bea
        // and Ann each hold. No server mark after point 1.
        val points = (0 until 18).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 8_000, auto = AutoMarkV1(nearPlayer = 1)) }
        val winners = "111122" + "1111" + "2222" + "1111"
        val score = ScoreV1(
            outcomes = points.zip(winners.toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 },
            serverMarks = mapOf("p0" to Outcome.P2),
            scoreOverrides = mapOf("p3" to ScoreOverrideV1(games = ScorePairV1(0, 0), points = ScorePairV1(3, 3))),
        )
        // The detection sees the real servers: Bea (far) in games 1 and 3, Ann (near) in games 2 and 4
        val real = List(6) { 2 } + List(4) { 1 } + List(4) { 2 } + List(4) { 1 }
        val facts = DetectionFacts(
            shots = real.mapIndexed { i, p -> FactShot(t = i * 10.0 + 0.1, side = if (p == 1) "near" else "far", serve = 1) },
        )
        val report = StatsReport.build(EdlV1(points = points), score)

        // Since B-116, the score keeps the server of the game at the typed deuce: the scoreboard and the statistics have
        // the real servers, with no click, and no note shows
        assertEquals(real, report.scoreTimeline.serverOfPoint)
        assertEquals(real, report.timeline.serverOfPoint)
        assertNull(DetectedServers.of(facts, points, report.scoreTimeline).swapFrom, "No note")
        assertNull(DetectedServers.of(facts, points, report.timeline).swapFrom, "The summary needs no check")
        val serve = report.match.serve!!
        assertEquals(PerPlayer(Ratio(0, 0), Ratio(0, 0)), serve.breakPointsWon)
        assertEquals(PerPlayer(Ratio(2, 2), Ratio(2, 2)), serve.serviceGamesWon)

        // A mark of Bea on point 5 is not necessary, and it changes nothing
        assertEquals(score, ServerMarkFix.withServer(points, score, 4, 2))
    }

    private fun report(override: ScoreOverrideV1): StatsReport {
        val points = (1..6).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000) }
        val outcomes = points.zip("111122".toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 }
        return StatsReport.build(
            EdlV1(points = points),
            ScoreV1(outcomes = outcomes, serverMarks = mapOf("p1" to Outcome.P2), scoreOverrides = mapOf("p4" to override)),
        )
    }
}
