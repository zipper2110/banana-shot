package org.litvin.scoring

import org.junit.jupiter.api.Test
import org.litvin.scoring.FinalScoreRules.Problem
import org.litvin.scoring.FinalScoreRules.Unit
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A150: the checks of the final score of the "Players and score" step against the rules of the project. */
class FinalScoreRulesTest {
    private val tennis = MatchRulesV1()
    private fun score(vararg sets: SetResultV1) = FinalScoreV1(sets.toList())
    private fun set(p1: Int, p2: Int, t1: Int? = null, t2: Int? = null) = SetResultV1(p1, p2, t1, t2)
    private fun problems(rules: MatchRulesV1, score: FinalScoreV1) = FinalScoreRules.problems(rules, score).map { it.row to it.problem }

    @Test
    fun `the rows and their units follow the rules`() {
        assertEquals(3, FinalScoreRules.maxRows(tennis))
        assertEquals(5, FinalScoreRules.maxRows(tennis.copy(bestOfSets = 5)))
        assertEquals(FinalScoreRules.OPEN_ROWS, FinalScoreRules.maxRows(tennis.copy(bestOfSets = MatchRulesV1.NO_MATCH_END)))
        val mtb = tennis.copy(finalSet = FinalSetRule.MATCH_TIEBREAK)
        assertEquals(listOf(Unit.SET, Unit.SET, Unit.MATCH_TIEBREAK), (0..2).map { FinalScoreRules.unit(mtb, it) })
        assertEquals(Unit.RALLY_GAME, FinalScoreRules.unit(MatchRulesV1.rallyGames(), 4))
        assertEquals(1, FinalScoreRules.maxRows(tennis.copy(structure = MatchStructure.SINGLE_TIEBREAK)))
        assertEquals(Unit.POINTS, FinalScoreRules.unit(tennis.copy(structure = MatchStructure.TOTAL_POINTS), 0))
    }

    @Test
    fun `usual tennis scores are good, and the match is complete`() {
        val s = score(set(6, 4), set(3, 6), set(7, 6, 7, 5))
        assertEquals(emptyList(), problems(tennis, s))
        assertTrue(FinalScoreRules.isComplete(tennis, s))
        assertEquals(emptyList(), problems(tennis, score(set(7, 5), set(6, 0))))
        assertTrue(FinalScoreRules.isComplete(tennis, score(set(7, 5), set(6, 0))))
    }

    @Test
    fun `a set score that is not an end is a problem, except an unfinished last set`() {
        assertEquals(listOf(0 to Problem.NOT_AN_END), problems(tennis, score(set(6, 5), set(6, 2))))
        assertEquals(listOf(0 to Problem.NOT_AN_END), problems(tennis, score(set(8, 6), set(6, 2))))  // a tiebreak at 6-6
        // The video stops in set 2: a score before the end is good, but the match is not complete.
        assertEquals(emptyList(), problems(tennis, score(set(6, 2), set(4, 3))))
        assertFalse(FinalScoreRules.isComplete(tennis, score(set(6, 2), set(4, 3))))
        assertEquals(emptyList(), problems(tennis, score(set(6, 6))))                              // in the tiebreak
        assertEquals(listOf(0 to Problem.NOT_AN_END), problems(tennis, score(set(9, 2))))
    }

    @Test
    fun `a set without a tiebreak goes on to a lead of two`() {
        val advantage = tennis.copy(setTiebreak = false)
        assertEquals(emptyList(), problems(advantage, score(set(8, 6), set(12, 10))))
        assertEquals(listOf(0 to Problem.NOT_AN_END), problems(advantage, score(set(7, 6), set(6, 1))))
        assertFalse(FinalScoreRules.isTiebreakSet(advantage, 7, 6))
    }

    @Test
    fun `an early tiebreak ends a pro set at 9-8`() {
        val pro = tennis.copy(bestOfSets = 1, gamesPerSet = 9, earlyTiebreak = true)
        assertTrue(FinalScoreRules.isTiebreakSet(pro, 9, 8))
        assertEquals(emptyList(), problems(pro, score(set(9, 8, 7, 3))))
        assertEquals(listOf(0 to Problem.NOT_AN_END), problems(pro, score(set(10, 8))))
    }

    @Test
    fun `the tiebreak points must fit the set`() {
        assertEquals(listOf(0 to Problem.TIEBREAK), problems(tennis, score(set(7, 6, 5, 7), set(6, 0))))   // other side
        assertEquals(listOf(0 to Problem.TIEBREAK), problems(tennis, score(set(7, 6, 7, 6), set(6, 0))))   // no lead of 2
        assertEquals(emptyList(), problems(tennis, score(set(7, 6, 12, 10), set(6, 0))))
        assertEquals(listOf(0 to Problem.NO_TIEBREAK), problems(tennis, score(set(6, 4, 7, 5), set(6, 0))))
        assertEquals(emptyList(), problems(tennis, score(set(7, 6), set(6, 0))))                          // not known
    }

    @Test
    fun `a match tiebreak in place of the third set goes to 10`() {
        val mtb = tennis.copy(finalSet = FinalSetRule.MATCH_TIEBREAK)
        val s = score(set(6, 4), set(4, 6), set(10, 8))
        assertEquals(emptyList(), problems(mtb, s))
        assertTrue(FinalScoreRules.isComplete(mtb, s))
        assertEquals(listOf(2 to Problem.NOT_AN_END), problems(mtb, score(set(6, 4), set(4, 6), set(12, 9))))
        assertEquals(emptyList(), problems(mtb, score(set(6, 4), set(4, 6), set(9, 8))))       // the video stops in it
    }

    @Test
    fun `a row after the end of the match is a problem`() {
        assertEquals(listOf(2 to Problem.AFTER_END), problems(tennis, score(set(6, 1), set(6, 2), set(6, 3))))
    }

    @Test
    fun `table tennis games and the other structures`() {
        val tt = MatchRulesV1.rallyGames(bestOf = 5)
        assertEquals(emptyList(), problems(tt, score(set(11, 7), set(9, 11), set(13, 11), set(11, 2))))
        assertTrue(FinalScoreRules.isComplete(tt, score(set(11, 7), set(9, 11), set(13, 11), set(11, 2))))
        assertEquals(listOf(0 to Problem.NOT_AN_END), problems(tt, score(set(12, 7), set(11, 0))))

        val total = tennis.copy(structure = MatchStructure.TOTAL_POINTS, totalPoints = 24)
        assertEquals(emptyList(), problems(total, score(set(14, 10))))
        assertEquals(listOf(0 to Problem.TOTAL), problems(total, score(set(14, 11))))
        assertEquals(emptyList(), problems(tennis.copy(structure = MatchStructure.GAMES_ONLY), score(set(5, 3))))
        assertFalse(FinalScoreRules.isComplete(tennis.copy(structure = MatchStructure.GAMES_ONLY), score(set(5, 3))))
        assertEquals(listOf(0 to Problem.RANGE), problems(tennis, score(set(100, 3))))
    }

    @Test
    fun `the score file keeps the final score, and a file without it reads null`() {
        val dir = Files.createTempDirectory("final-score").toFile()
        try {
            val path = ScoreIO.scoreFilePath(dir.path)
            ScoreIO.write(path, ScoreV1(finalScore = score(set(6, 4), set(7, 6, 7, 3))))
            assertEquals(score(set(6, 4), set(7, 6, 7, 3)), ScoreIO.read(path).finalScore)
            val text = java.io.File(path).readText()
            assertFalse("tiebreakP1\" : null" in text)
            ScoreIO.write(path, ScoreV1())
            assertNull(ScoreIO.read(path).finalScore)
            assertFalse("finalScore" in java.io.File(path).readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
