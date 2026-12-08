package org.litvin.ui.tabs.points

import org.junit.jupiter.api.extension.ExtendWith
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.EndingChoice
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringMode
import org.litvin.shared.util.PaidEdition
import org.litvin.ui.tabs.points.detect.ReviewMarkup
import java.awt.Component
import java.awt.Container
import java.io.File
import java.nio.file.Files
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A85: the outcome markup of the review window uses the scoring of the Points tab for the clip of the review. */
@ExtendWith(PaidEdition::class)
class ReviewMarkupScoringTest {
    private val a = PointV1(id = "A", startMs = 10_000, endMs = 15_000)
    private val b = PointV1(id = "B", startMs = 20_000, endMs = 25_000)

    @Test
    fun `advanced mode - X gives the clip of the review the serve fault, W removes it, and the Points tab selection stays`() = withMarkup(
        ScoreV1(scoringMode = ScoringMode.ADVANCED, serverMarks = mapOf("A" to Outcome.P1)),
    ) { dir, scoring, markup ->
        val label = scoring.controls.pointLabel.text
        markup.pointId = "B"
        markup.press("X")
        assertEquals(PointDetailV1(Ending.SERVE_FAULT), ScoreIO.readForProjectDir(dir.path).detailOf("B"))
        assertTrue(markup.isServeFault("B"))
        assertTrue(markup.button("points-serve-fault").isVisible)
        // The Points tab keeps its selected point "A".
        assertEquals(label, scoring.controls.pointLabel.text)
        assertNull(ScoreIO.readForProjectDir(dir.path).details["A"]?.ending)

        markup.press("W")
        assertNull(ScoreIO.readForProjectDir(dir.path).detailOf("B").ending)
        assertFalse(markup.isServeFault("B"))
    }

    @Test
    fun `advanced mode - the markup shows the ending buttons, and an ending key gives the winner and the ending`() = withMarkup(
        ScoreV1(scoringMode = ScoringMode.ADVANCED, serverMarks = mapOf("A" to Outcome.P1)),
    ) { dir, _, markup ->
        markup.pointId = "B"
        assertTrue(markup.controls.endingsRow.isVisible)
        assertFalse(markup.button("points-player-1-point").isVisible)
        assertFalse(markup.basicFaultButton.parent.isVisible)
        markup.press("3")
        val score = ScoreIO.readForProjectDir(dir.path)
        assertEquals(EndingChoice.P2_UNFORCED_ERROR.outcome, score.outcomeOf("B"))
        assertEquals(Ending.UNFORCED_ERROR, score.detailOf("B").ending)
        // Z selects the unreturned serve of the server of the clip.
        markup.press("Z")
        assertEquals(Ending.UNRETURNED_SERVE, ScoreIO.readForProjectDir(dir.path).detailOf("B").ending)
    }

    @Test
    fun `basic mode - Q, W, E, and the X mark, with no ending in the score`() = withMarkup(ScoreV1()) { dir, _, markup ->
        val marks = mutableSetOf<String>()
        markup.faults = object : ReviewMarkup.Faults {
            override fun isMarked(pointId: String) = pointId in marks
            override fun setMarked(pointId: String, marked: Boolean) {
                if (marked) marks += pointId else marks -= pointId
            }
        }
        markup.pointId = "B"
        assertTrue(markup.button("points-player-1-point").isVisible)
        assertFalse(markup.controls.endingsRow.isVisible)
        assertTrue(markup.basicFaultButton.parent.isVisible)
        markup.press("E")
        assertEquals(Outcome.P2, ScoreIO.readForProjectDir(dir.path).outcomeOf("B"))

        markup.press("X")
        assertEquals(setOf("B"), marks)
        assertTrue(markup.isServeFault("B"))
        val score = ScoreIO.readForProjectDir(dir.path)
        // A basic serve fault is a clip with no winner and no ending: the score makes no double fault of it.
        assertEquals(Outcome.NONE, score.outcomeOf("B"))
        assertNull(score.detailOf("B").ending)
        // The ending keys do nothing in basic mode.
        markup.press("1")
        assertEquals(Outcome.NONE, ScoreIO.readForProjectDir(dir.path).outcomeOf("B"))

        markup.press("X")
        assertEquals(emptySet<String>(), marks)
    }

    private fun ReviewMarkup.press(stroke: String) = keys().single { it.stroke == stroke }.action()

    private fun ReviewMarkup.button(name: String): JButton = find(panel, name) as JButton

    private fun find(root: Component, name: String): Component? {
        if (root.name == name) return root
        if (root is Container) root.components.forEach { child -> find(child, name)?.let { return it } }
        return null
    }

    private fun withMarkup(initial: ScoreV1, block: (File, PointsScoring, ReviewMarkup) -> Unit) {
        val dir = Files.createTempDirectory("a85-markup").toFile()
        try {
            ScoreIO.writeForProjectDir(dir.path, initial.copy(scoreSettingsReviewed = true))
            SwingUtilities.invokeAndWait {
                val scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {},
                )
                scoring.load(dir.path)
                scoring.setPoints(listOf(a, b))
                scoring.select("A")
                scoring.installKeys(JPanel()) { false }
                val markup = scoring.reviewMarkup {}
                block(dir, scoring, markup)
                scoring.reviewClosed(markup)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
