package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.points.EdlIO
import org.litvin.scoring.MatchFormatPreset
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoringEngine
import org.litvin.scoring.Sport
import org.litvin.ui.flow.harness.SwingUiFlowExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.screens.ApplicationScreen
import kotlin.test.assertEquals

/** B-79: a table tennis project from the New project dialog to the first points (docs/table-tennis.md). */
class TableTennisUiFlowIT {
    @Test
    fun `a table tennis match of best of 7 games gets its rules and scores the points that the keys mark`(context: UiFlowContext) {
        val application = ApplicationScreen(context)

        application.projects.importTableTennisMatch(projectName = "Club league", bestOf = 7) {
            // The Scoring rules open the first time. They show the table tennis format and rows, and no tennis rows.
            context.driver.requireText("score-settings-format", MatchFormatPreset.TT_BEST_OF_7.title(Sport.TABLE_TENNIS))
            context.driver.click("score-settings-custom-rules")
            context.driver.requireShowing("score-settings-tt-best-of")
            context.driver.requireShowing("score-settings-tt-game-points")
            listOf("score-settings-deuce", "score-settings-sets", "score-settings-set-tiebreak", "score-settings-manual")
                .forEach { context.driver.requireShowing(it, false) }
        }
        application.points.assertReady()

        val project = context.fixtures.onlyProject()
        val created = ScoreIO.readForProjectDir(project.directory.toString())
        assertEquals(Sport.TABLE_TENNIS, created.sport)
        assertEquals(MatchStructure.RALLY_GAMES, created.rules.structure)
        assertEquals(7, created.rules.bestOfSets)
        assertEquals(11, created.rules.tiebreakPoints)
        assertEquals(Sport.TABLE_TENNIS.defaultSideName(1), created.player1Name)

        // Q and E keep a fixed player. The start key puts the start 1.0 s before the playhead, and the end key puts the
        // end 0.5 s after it. A start does not go into the point before it.
        application.points.markScoredPoint(2_000, 3_500, Outcome.P1)
            .markScoredPoint(4_500, 6_000, Outcome.P2)
            .markScoredPoint(7_000, 8_500, Outcome.P1)
            .assertPointCount(3)

        application.eventually("the three table tennis points to be persisted with their lead-in and tail") {
            val points = EdlIO.readForProjectDir(project.directory.toString()).points.sortedBy { it.startMs }
            val ranges = points.map { it.startMs to it.endMs }
            if (ranges != listOf(1_000 to 4_000, 4_000 to 6_500, 6_500 to 9_000)) throw AssertionError("Persisted points were $ranges")
            val score = ScoreIO.readForProjectDir(project.directory.toString())
            val winners = points.map { score.outcomeOf(it.id) }
            if (winners != listOf(Outcome.P1, Outcome.P2, Outcome.P1)) throw AssertionError("Persisted winners were $winners")
            // The engine counts plain points in the first game: 2–1.
            val last = ScoringEngine.timeline(points, score.outcomes, score.rules, score.manualMarks(), score.serverMarks).statesAfterPoint.last()
            if (last.p1Pts to last.p2Pts != 2 to 1 || !last.isTiebreak || last.setsP1 + last.setsP2 != 0) {
                throw AssertionError("The score after 3 points was $last")
            }
        }
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = SwingUiFlowExtension()
    }
}
