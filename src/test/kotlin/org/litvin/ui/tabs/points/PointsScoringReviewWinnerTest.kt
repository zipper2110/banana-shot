package org.litvin.ui.tabs.points

import java.awt.Container
import javax.swing.AbstractButton
import org.litvin.ui.tabs.points.detect.ReviewMarkup
import org.litvin.scoring.ScorePairV1
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine
import org.litvin.ui.tabs.points.ui.ScoreSettingsEditor
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A197 (the user, 2026-12-13): the release review sets the winners by hand ([PointsScoring.setWinner], through the
 * review host of the Points tab). The same winners give the same project file and the same score as the winner buttons
 * and keys of the Points tab ([PointsScoring.score] with [ScoreRequest.Winner]).
 */
class PointsScoringReviewWinnerTest {
    private val points = (0 until 12).map { PointV1(id = "p$it", startMs = 10_000 + it * 20_000, endMs = 20_000 + it * 20_000) }

    // A game for player 1 (4 points), a game for player 2 with a deuce, one clip with "No winner", and points with none
    private val winners = listOf(
        Outcome.P1, Outcome.P1, Outcome.P1, Outcome.P1,
        Outcome.P2, Outcome.P1, Outcome.P2, Outcome.NONE, Outcome.P2, Outcome.P2,
    ).mapIndexed { i, o -> "p$i" to o }

    @Test
    fun `winners set in the review give the same file and score as winners set in the Points tab`() {
        val tab = scored { scoring -> winners.forEach { (id, o) -> scoring.score(ScoreRequest.Winner(o), id) } }
        val review = scored { scoring -> winners.forEach { (id, o) -> scoring.setWinner(id, o) } }
        assertEquals(tab, review)
        assertEquals(winners.toMap(), review.outcomes)
        assertNull(review.outcomes["p10"])                    // the winner is optional
        val states = ScoringEngine.timeline(points, review.outcomes, review.rules).statesAfterPoint
        val tabStates = ScoringEngine.timeline(points, tab.outcomes, tab.rules).statesAfterPoint
        assertEquals(tabStates, states)
        assertEquals(points.size, states.size)
    }

    @Test
    fun `a serve and an override set in the review give the same file and score as in the Points tab (A197 item 17)`() {
        val override = ScoreOverrideV1(games = ScorePairV1(2, 1))
        // The Points tab: select the point, then its serve button and its Override score button
        val tab = scored { scoring ->
            winners.forEach { (id, o) -> scoring.score(ScoreRequest.Winner(o), id) }
            scoring.select("p2")
            scoring.controls.serveButton.doClick()
            scoring.select("p5")
            scoring.controls.overrideButton.doClick()
        }
        // The review: the same controls in the review markup, for the point that the review selects
        val review = scored { scoring ->
            val markup = ReviewMarkup(scoring.reviewScoring {})
            markup.onSwitchServer = { markup.pointId?.let(scoring::switchServerOf) }
            winners.forEach { (id, o) ->
                markup.pointId = id
                when (o) {
                    Outcome.P1 -> markup.controls.button("points-player-1-point").doClick()
                    Outcome.P2 -> markup.controls.button("points-player-2-point").doClick()
                    Outcome.NONE -> markup.controls.button("points-no-point").doClick()
                }
            }
            markup.pointId = "p2"
            markup.controls.serveButton.doClick()
            markup.pointId = "p5"
            markup.controls.overrideButton.doClick()
        }
        assertTrue(tab.serverMarks.isNotEmpty())
        assertEquals(override, tab.scoreOverrides["p5"])
        assertEquals(tab, review)
        val states = ScoringEngine.timeline(points, review.outcomes, review.rules, review.manualMarks(), review.serverMarks)
        val tabStates = ScoringEngine.timeline(points, tab.outcomes, tab.rules, tab.manualMarks(), tab.serverMarks)
        assertEquals(tabStates.statesAfterPoint, states.statesAfterPoint)
        assertEquals(tabStates.serverOfPoint, states.serverOfPoint)
    }

    @Test
    fun `the Points tab tells the review which outcome was set, and whether it keeps winners`() {
        val dir = Files.createTempDirectory("a197-winner").toFile()
        try {
            ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
            SwingUtilities.invokeAndWait {
                val scoring = scoring()
                assertFalse(scoring.canRecordWinners)        // no project yet
                scoring.load(dir.path)
                scoring.setPoints(points)
                assertTrue(scoring.canRecordWinners)
                assertNull(scoring.outcomeSet("p0"))
                assertEquals(Outcome.NONE, scoring.winnerOf("p0"))
                scoring.setWinner("p0", Outcome.NONE)
                assertEquals(Outcome.NONE, scoring.outcomeSet("p0"))
                scoring.setWinner("p0", Outcome.P2)
                assertEquals(Outcome.P2, scoring.outcomeSet("p0"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** The score file after [mark] on a new project with [points]. */
    /**
     * The user (2026-12-27): in the review only an accept reviews a point. A winner of the Points tab ends the review of a
     * clip ([PointsScoring.onPointJudged]); a winner of the review window does not, while the window shows.
     */
    @Test
    fun `a winner reviews a clip on the Points tab, and not while the review window shows`() {
        val judged = mutableListOf<String>()
        scored { scoring ->
            scoring.onPointJudged = { judged += it }
            scoring.setWinner("p0", Outcome.P1)
            assertEquals(listOf("p0"), judged)
            val renderer = org.litvin.ui.tabs.points.detect.ReviewRenderer {}
            scoring.reviewShown(renderer)
            scoring.setWinner("p1", Outcome.P2)
            val markup = ReviewMarkup(scoring.reviewScoring {})
            markup.pointId = "p2"
            markup.controls.button("points-player-1-point").doClick()
            assertEquals(listOf("p0"), judged)
            scoring.reviewClosed(renderer)
            scoring.setWinner("p3", Outcome.P1)
            assertEquals(listOf("p0", "p3"), judged)
        }
    }

    private fun scored(mark: (PointsScoring) -> Unit): ScoreV1 {
        val dir = Files.createTempDirectory("a197-winner").toFile()
        try {
            ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
            SwingUtilities.invokeAndWait {
                val scoring = scoring()
                scoring.load(dir.path)
                scoring.setPoints(points)
                mark(scoring)
            }
            return ScoreIO.readForProjectDir(dir.path)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun scoring() = PointsScoring(
        onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
        onScoreRequest = {}, loadFrame = {},
        // Override score gives 2-1 in games, with no window
        overrideEditor = { _, _ -> ScoreOverrideV1(games = ScorePairV1(2, 1)) },
        // No window: the settings are already reviewed, and a question must not open a dialog
        scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
    )
}

/** The button with [name] in this container, or an error. */
private fun Container.button(name: String): AbstractButton {
    fun find(c: Container): AbstractButton? {
        for (child in c.components) {
            if (child is AbstractButton && child.name == name) return child
            if (child is Container) find(child)?.let { return it }
        }
        return null
    }
    return find(this) ?: error("no button $name")
}
