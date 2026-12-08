package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.ShotChain
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PointConfidenceTest {
    private fun rally(
        level: Int?,
        p: Double? = 0.85,
        case: String? = null,
        chainWins: Boolean? = null,
        oldWins: Boolean? = null,
        doubt: String? = null,
    ) =
        DetectedRally(
            start = 10.0, end = 20.0, pNearWins = p, confidentLevel = level,
            chain = (case ?: chainWins)?.let { ShotChain(case = case, nearWins = chainWins, doubt = doubt) },
            lastShot = oldWins?.let { org.litvin.autodetect.LastShot(nearWins = it) },
        )

    @Test
    fun `level 0 is Not sure, a higher level and an old result with no level are not`() {
        assertTrue(PointConfidence.notSure(rally(0)))
        assertFalse(PointConfidence.notSure(rally(1)))
        assertFalse(PointConfidence.notSure(rally(3)))
        assertFalse(PointConfidence.notSure(rally(4)), "level 4 (top) has no mark in the User tab")
        assertFalse(PointConfidence.notSure(rally(null)), "an old project has no level: no mark")
        assertFalse(PointConfidence.notSure(null))
    }

    @Test
    fun `the Expert text gives the level and the reason`() {
        assertEquals(
            "Confidence: level 0 of 4 (no seen end: the chain case is \"none\") · \"Not sure\" in the review",
            PointConfidence.text(rally(0, case = "none")),
        )
        assertEquals("Confidence: level 1 of 4 (winner margin 0.72, under 0.8)", PointConfidence.text(rally(1, p = 0.28)))
        assertEquals("Confidence: level 1 of 4 (no serve at the start; winner margin 0.85)", PointConfidence.text(rally(1)))
        assertEquals("Confidence: level 2 of 4 (winner margin 0.85, under 0.9)", PointConfidence.text(rally(2)))
        assertEquals(
            "Confidence: level 3 of 4 (winner margin 0.95; not top: the old ball rule gives the other winner)",
            PointConfidence.text(rally(3, p = 0.95, chainWins = true, oldWins = false)),
        )
        assertEquals(
            "Confidence: level 3 of 4 (winner margin 0.95; not top: the serve is not 1.1 to 1.7 s after the start)",
            PointConfidence.text(rally(3, p = 0.95, chainWins = true, oldWins = true)),
        )
        assertEquals(
            "Confidence: level 3 of 4 (winner margin 0.95; not top: the old ball rule gives no winner)",
            PointConfidence.text(rally(3, p = 0.95, chainWins = true)),
        )
        assertEquals(
            "Confidence: level 4 of 4, top (a seen end, a serve 1.1 to 1.7 s after the start, winner margin 0.95, " +
                "the old ball rule agrees)",
            PointConfidence.text(rally(4, p = 0.95, chainWins = true, oldWins = true)),
        )
        assertNull(PointConfidence.text(rally(null)))
    }

    @Test
    fun `a doubt row of the chain gives its own reason, not no seen end`() {
        assertEquals(
            "Confidence: level 0 of 4 (the ball is not tracked after the bounce) · \"Not sure\" in the review",
            PointConfidence.text(rally(0, p = 0.88, case = "in", chainWins = true, doubt = "a")),
        )
        assertEquals(
            "Confidence: level 0 of 4 (the rally goes on after the serve bounce) · \"Not sure\" in the review",
            PointConfidence.text(rally(0, p = 0.12, case = "in", chainWins = false, doubt = "b")),
        )
        assertEquals(
            "Confidence: level 0 of 4 (the bounce is not seen; the flight lands near a line) · \"Not sure\" in the review",
            PointConfidence.text(rally(0, p = 0.78, case = "pred_line", chainWins = true, doubt = "c")),
        )
    }

    @Test
    fun `the app reads the doubt of the chain`() {
        val file = Files.createTempFile("result", ".json").toFile()
        try {
            file.writeText(
                """{"version": 2, "videoSeconds": 100, "rallies": [
                  {"start": 1.0, "end": 9.0, "confidentLevel": 0, "chain": {"case": "in", "nearWins": true, "doubt": "a"}},
                  {"start": 20.0, "end": 29.0, "chain": {"case": "out", "nearWins": false}}]}""",
            )
            assertEquals(listOf("a", null), DetectResult.read(file).rallies.map { it.chain?.doubt })
        } finally {
            file.delete()
        }
    }

    @Test
    fun `the app reads the level of a result row of confidence py`() {
        val file = Files.createTempFile("result", ".json").toFile()
        try {
            file.writeText(
                """{"version": 2, "videoSeconds": 100, "rallies": [
                  {"start": 1.0, "end": 9.0, "confidentLevel": 0, "confident": false},
                  {"start": 20.0, "end": 29.0, "confidentLevel": 3, "confident": true},
                  {"start": 40.0, "end": 49.0}]}""",
            )
            val rallies = DetectResult.read(file).rallies
            assertEquals(listOf(0, 3, null), rallies.map { it.confidentLevel })
            assertEquals(listOf(false, true, null), rallies.map { it.confident })
        } finally {
            file.delete()
        }
    }
}
