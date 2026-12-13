package org.litvin.ui.tabs.points

import org.junit.jupiter.api.extension.ExtendWith
import org.litvin.points.PointV1
import org.litvin.scoring.DeuceRule
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.shared.util.PaidEdition
import org.litvin.ui.tabs.points.detect.ServeSide
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

/** A87: the serve side that the score gives each clip. */
@ExtendWith(PaidEdition::class)
class PointsScoringServeSideTest {
    private val d = ServeSide.DEUCE
    private val a = ServeSide.AD

    @Test
    fun `the side alternates in a game, starts at deuce in the next game, and a fault clip has the side of its point`() {
        // Game 1: 4 points of P1. Game 2: a fault clip, then 40-40 (6 points), advantage, deuce again, and 2 points.
        val outcomes = listOf(1, 1, 1, 1, 0, 1, 2, 1, 2, 1, 2, 1, 2, 1, 1)
        assertEquals(
            listOf(d, a, d, a, d, d, a, d, a, d, a, d, a, d, a),
            sides(ScoreV1(serverMarks = mapOf("p0" to Outcome.P1)), outcomes),
        )
    }

    @Test
    fun `a deciding point gives no side, and a tie-break uses its own count`() {
        val noAd = ScoreV1(rules = MatchRulesV1(deuce = DeuceRule.NO_AD), serverMarks = mapOf("p0" to Outcome.P1))
        assertEquals(listOf(d, a, d, a, d, a, null), sides(noAd, listOf(1, 2, 1, 2, 1, 2, 1)))
        val tiebreak = ScoreV1(rules = MatchRulesV1(structure = MatchStructure.SINGLE_TIEBREAK), serverMarks = mapOf("p0" to Outcome.P1))
        assertEquals(listOf(d, a, d, a, d), sides(tiebreak, listOf(1, 2, 2, 1, 1)))
        assertEquals(List(3) { null }, sides(ScoreV1(rules = MatchRulesV1(manualScoring = true)), listOf(1, 2, 1)))
    }

    /** The sides of clips with [outcomes] (1, 2, or 0 for no winner) in [score]. */
    private fun sides(score: ScoreV1, outcomes: List<Int>): List<ServeSide?> {
        val dir = Files.createTempDirectory("a87-sides").toFile()
        try {
            val points = outcomes.indices.map { PointV1(id = "p$it", startMs = 10_000 * (it + 1), endMs = 10_000 * (it + 1) + 5_000) }
            val map = points.zip(outcomes).associate { (p, o) -> p.id to when (o) { 1 -> Outcome.P1; 2 -> Outcome.P2; else -> Outcome.NONE } }
            ScoreIO.writeForProjectDir(dir.path, score.copy(outcomes = map, scoreSettingsReviewed = true))
            lateinit var result: List<ServeSide?>
            SwingUtilities.invokeAndWait {
                val scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {},
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
                result = points.map { scoring.serveSideOf(it.id) }
            }
            return result
        } finally {
            dir.deleteRecursively()
        }
    }
}
