package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.points.EdlIO
import org.litvin.scoring.MatchFormatPreset
import org.litvin.scoring.MatchRulesV1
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
    fun `a table tennis match gets games with no end and scores the points that the keys mark`(context: UiFlowContext) {
        val application = ApplicationScreen(context)

        application.projects.importTableTennisMatch(projectName = "Club league") {
            // The Scoring rules open the first time. They show the table tennis format and rows, and no tennis rows.
            context.driver.requireText("score-settings-format", MatchFormatPreset.TT_GAMES_NO_END.title(Sport.TABLE_TENNIS))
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
        assertEquals(MatchRulesV1.NO_MATCH_END, created.rules.bestOfSets)
        assertEquals(11, created.rules.tiebreakPoints)
        assertEquals(Sport.TABLE_TENNIS.defaultSideName(1), created.player1Name)

        // Q and E keep a fixed player. The keys add no lead-in and no tail (the author's review of 2026-12-08).
        application.points.markScoredPoint(2_000, 3_500, Outcome.P1)
            .markScoredPoint(4_500, 6_000, Outcome.P2)
            .markScoredPoint(7_000, 8_500, Outcome.P1)
            .assertPointCount(3)

        application.eventually("the three table tennis points to be persisted") {
            val points = EdlIO.readForProjectDir(project.directory.toString()).points.sortedBy { it.startMs }
            val ranges = points.map { it.startMs to it.endMs }
            if (ranges != listOf(2_000 to 3_500, 4_500 to 6_000, 7_000 to 8_500)) throw AssertionError("Persisted points were $ranges")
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
