package org.litvin.stats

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
        // Bea serves. Ann wins 4 points, but the user typed 40-40 after the 4th point. Then Bea wins 2 points.
        val report = report(ScoreOverrideV1(points = ScorePairV1(3, 3)))
        val serve = report.match.serve!!

        assertNull(report.timeline.statesAfterPoint[3].lastGameWonBy, "The typed score says that the game goes on")
        assertEquals(2, report.timeline.statesAfterPoint[5].lastGameWonBy)
        // The score of points 1 to 4 is not known: no break point
        assertEquals(PerPlayer(Ratio(0, 0), Ratio(0, 0)), serve.breakPointsWon)
        assertEquals(Ratio(1, 1), serve.serviceGamesWon.p2)
        assertEquals(PerPlayer(Ratio(0, 1), Ratio(1, 1)), report.match.deuceGamesWon)
    }

    @Test
    fun aTypedScoreThatAgreesChangesNothing() {
        // The typed score after the 4th point is the score of the engine: Ann broke the serve
        val report = report(ScoreOverrideV1(games = ScorePairV1(1, 0), points = ScorePairV1(0, 0)))

        assertEquals(1, report.timeline.statesAfterPoint[3].lastGameWonBy)
        assertEquals(Ratio(1, 1), report.match.serve!!.breakPointsWon.p1)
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
