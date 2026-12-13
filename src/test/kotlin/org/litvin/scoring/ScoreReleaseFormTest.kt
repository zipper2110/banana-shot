package org.litvin.scoring

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A197 (the manager, 2026-12-13): the release ships the score fields of the lab ([ScoreV1.reasons],
 * [ScoreV1.finalScore]) unused. A score.json with no reasons and no final score must have the form of master's file:
 * no new keys, and the same bytes after a reason was set and removed.
 */
class ScoreReleaseFormTest {
    private val newKeys = setOf("reasons", "finalScore")

    private fun written(score: ScoreV1): String {
        val dir = Files.createTempDirectory("score-form").toFile()
        try {
            val file = File(dir, "score.json")
            ScoreIO.write(file.absolutePath, score)
            return file.readText()
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun keys(json: String): Set<String> = ObjectMapper().readTree(json).fieldNames().asSequence().toSet()

    private val score = ScoreV1(outcomes = linkedMapOf("A" to Outcome.P1, "B" to Outcome.NONE, "C" to Outcome.P2), version = 1)

    @Test
    fun `a score with no reasons and no final score has no new keys`() {
        listOf(ScoreV1(), score).forEach { s ->
            val json = written(s)
            assertTrue(keys(json).intersect(newKeys).isEmpty(), json)
            assertFalse(newKeys.any { "\"$it\"" in json }, json)
        }
    }

    @Test
    fun `a reason that is set and removed again leaves the same bytes`() {
        val plain = written(score)
        val again = written(score.withReason("A", ScoreReason.REPLAYED).withReason("A", null))
        assertEquals(plain, again)
        // The check sees the new keys when they have values
        assertTrue("reasons" in keys(written(score.withReason("A", ScoreReason.REPLAYED))))
        assertTrue("finalScore" in keys(written(score.copy(finalScore = FinalScoreV1()))))
    }
}
