package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.ScoreboardComponent
import org.litvin.autodetect.ShirtColorCheck
import org.litvin.autodetect.ShirtColorSource
import org.litvin.scoring.FinalScoreV1
import org.litvin.scoring.FinalSetRule
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.SetResultV1
import org.litvin.ui.commons.SwatchButton
import org.litvin.ui.commons.WrapText
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JTextField
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A150: the "Players and score" step of the detection wizard. */
class PlayersScoreStepTest {
    private val blue = Color(ScoreboardComponent.DEFAULT_PLAYER1_RGB)
    private val red = Color(ScoreboardComponent.DEFAULT_PLAYER2_RGB)
    private val start = PlayersScore("Player 1", "Player 2", blue, red)

    /** A color source that gives [outcome] and counts its runs. */
    private class Source(private val outcome: ShirtColorCheck.Outcome) : ShirtColorSource {
        var runs = 0
        var cancels = 0
        val done = CountDownLatch(1)

        override fun run(video: File, rangeMs: LongRange?): ShirtColorCheck.Outcome {
            runs++
            done.countDown()
            return outcome
        }

        override fun cancel() {
            cancels++
        }
    }

    private fun <T> edt(block: () -> T): T {
        var out: T? = null
        SwingUtilities.invokeAndWait { out = block() }
        @Suppress("UNCHECKED_CAST")
        return out as T
    }

    private fun PlayersScoreStep.field(name: String) = component.find(name) as JTextField
    private fun PlayersScoreStep.swatch(name: String) = component.find(name) as SwatchButton
    private fun PlayersScoreStep.status(name: String) = (component.find(name) as WrapText).runs.joinToString("") { it.text }

    @Test
    fun `each block starts with a short instruction, and no text ties player 1 to an end of the court`() = edt {
        // The user (2026-12-11, "Players and score step").
        val page = PlayersScoreStep(start, MatchRulesV1(), null)
        assertEquals(org.litvin.i18n.tr("detect.players.guide"), page.status("detect-players-guide"))
        assertEquals(org.litvin.i18n.tr("detect.score.guide"), page.status("detect-score-guide"))
        fun texts(c: java.awt.Component): List<String> = when (c) {
            is WrapText -> listOf(c.runs.joinToString("") { it.text })
            is javax.swing.JLabel -> listOf(c.text.orEmpty())
            is java.awt.Container -> c.components.flatMap(::texts)
            else -> emptyList()
        }
        val all = texts(page.component)
        assertTrue(all.none { "near end" in it }, "$all")
        assertTrue(all.none { it.trim() == "optional" }, "$all")                  // no grey "optional" badge
    }

    @Test
    fun `the names, the colors and an empty score give the value`() = edt {
        val page = PlayersScoreStep(start, MatchRulesV1(), null)
        page.field("detect-player-1-name").text = "  Anna "
        page.field("detect-player-2-name").text = "Ben"
        val value = assertNotNull(page.value())
        assertEquals("Anna", value.p1Name)
        assertEquals("Ben", value.p2Name)
        assertEquals(blue, value.p1Color)
        assertNull(value.finalScore)
    }

    @Test
    fun `the score columns show the names`() = edt {
        val page = PlayersScoreStep(start, MatchRulesV1(), null)
        page.field("detect-player-1-name").text = "Anna"
        page.field("detect-player-2-name").text = " "
        assertEquals("Anna", (page.component.find("detect-score-head-1") as javax.swing.JLabel).text)
        assertEquals("Player 2", (page.component.find("detect-score-head-2") as javax.swing.JLabel).text)
    }

    @Test
    fun `a typed score with a tiebreak is the final score`() = edt {
        val page = PlayersScoreStep(start, MatchRulesV1(), null)
        assertFalse(page.component.find("detect-score-row-1-tb1")!!.parent.parent.isVisible)
        page.field("detect-score-row-1-p1").text = "7"
        page.field("detect-score-row-1-p2").text = "6"
        // 7-6 is a tiebreak set: the tiebreak fields show.
        assertTrue(page.component.find("detect-score-row-1-tb1")!!.parent.parent.isVisible)
        page.field("detect-score-row-1-tb1").text = "7"
        page.field("detect-score-row-1-tb2").text = "4"
        page.field("detect-score-row-2-p1").text = "6"
        page.field("detect-score-row-2-p2").text = "3"
        assertEquals(
            FinalScoreV1(listOf(SetResultV1(7, 6, 7, 4), SetResultV1(6, 3))),
            page.value()?.finalScore,
        )
    }

    @Test
    fun `a wrong score keeps the step, and says what is wrong`() = edt {
        val page = PlayersScoreStep(start, MatchRulesV1(), null)
        page.field("detect-score-row-1-p1").text = "6"
        page.field("detect-score-row-1-p2").text = "5"
        page.field("detect-score-row-2-p1").text = "6"
        page.field("detect-score-row-2-p2").text = "2"
        assertNull(page.value())
        assertTrue(page.status("detect-score-status").startsWith("Set 1:"), page.status("detect-score-status"))

        page.field("detect-score-row-1-p2").text = "4"
        assertNotNull(page.value())

        // A row with one number, and an empty row before a full row.
        page.field("detect-score-row-2-p2").text = ""
        assertNull(page.value())
        page.field("detect-score-row-2-p1").text = ""
        page.field("detect-score-row-3-p1").text = "6"
        page.field("detect-score-row-3-p2").text = "1"
        assertNull(page.value())
        assertTrue(page.status("detect-score-status").startsWith("Set 3:"))
    }

    @Test
    fun `an unfinished last set is good, with a note`() = edt {
        val page = PlayersScoreStep(start, MatchRulesV1(), null)
        page.field("detect-score-row-1-p1").text = "6"
        page.field("detect-score-row-1-p2").text = "4"
        page.field("detect-score-row-2-p1").text = "3"
        page.field("detect-score-row-2-p2").text = "2"
        assertNotNull(page.value())
        assertEquals(PlayersScoreTexts.unfinished("Set 2"), page.status("detect-score-status"))
    }

    @Test
    fun `the match tiebreak row and the fields take only 2 digits`() = edt {
        val page = PlayersScoreStep(start, MatchRulesV1(finalSet = FinalSetRule.MATCH_TIEBREAK), null)
        val field = page.field("detect-score-row-1-p1")
        field.text = "a1b23"
        assertEquals("12", field.text)
    }

    @Test
    fun `the shirt colors become the default colors`() {
        val source = Source(ShirtColorCheck.Outcome.Colors(Color.WHITE, Color(30, 80, 200), 90.0))
        val page = edt { PlayersScoreStep(start, MatchRulesV1(), source) }
        edt { page.startColorCheck(File("video.mp4"), 1000L..60_000L) }
        assertTrue(source.done.await(5, TimeUnit.SECONDS))
        // The result comes on the event thread after the run.
        repeat(50) { if (edt { page.checking }) Thread.sleep(20) }
        edt {
            assertEquals(Color.WHITE, page.swatch("detect-player-1-color").color)
            assertEquals(Color(30, 80, 200), page.swatch("detect-player-2-color").color)
            assertEquals(PlayersScoreTexts.COLORS_FOUND, page.status("detect-colors-status"))
        }
    }

    @Test
    fun `shirts that look alike, or no shirts, keep the default colors`() = edt {
        val page = PlayersScoreStep(start, MatchRulesV1(), null)
        page.onColors(ShirtColorCheck.Outcome.Colors(Color.WHITE, Color(235, 235, 235), 12.0))
        assertEquals(blue, page.swatch("detect-player-1-color").color)
        assertEquals(PlayersScoreTexts.COLORS_ALIKE, page.status("detect-colors-status"))
        page.onColors(ShirtColorCheck.Outcome.TooSlow)
        assertEquals(PlayersScoreTexts.COLORS_TOO_SLOW, page.status("detect-colors-status"))
        page.onColors(ShirtColorCheck.Outcome.NotFound)
        assertEquals(red, page.swatch("detect-player-2-color").color)
        assertEquals(PlayersScoreTexts.COLORS_NOT_FOUND, page.status("detect-colors-status"))
    }

    @Test
    fun `a project with its own colors does not run the shirt check`() {
        val source = Source(ShirtColorCheck.Outcome.Colors(Color.WHITE, Color.BLACK, 200.0))
        val page = edt { PlayersScoreStep(start.copy(p1Color = Color.GREEN), MatchRulesV1(), source) }
        edt { page.startColorCheck(File("video.mp4"), null) }
        assertFalse(source.done.await(300, TimeUnit.MILLISECONDS))
        assertEquals(0, source.runs)
        edt { assertEquals(Color.GREEN, page.swatch("detect-player-1-color").color) }
    }

    @Test
    fun `the parse of the script line and the alike limit`() {
        val colors = ShirtColorCheck.parse("""{"ok": true, "near": [237, 223, 231], "far": [79, 142, 202], "distance": 90.6, "pictures": 7}""")
        assertEquals(ShirtColorCheck.Outcome.Colors(Color(237, 223, 231), Color(79, 142, 202), 90.6), colors)
        assertEquals(Color(237, 223, 231) to Color(79, 142, 202), ShirtColorCheck.playerColors(colors!!))
        assertEquals(ShirtColorCheck.Outcome.NotFound, ShirtColorCheck.parse("""{"ok": false, "reason": "players"}"""))
        assertEquals(ShirtColorCheck.Outcome.NotFound, ShirtColorCheck.parse("""{"ok": true, "near": [1, 2], "far": [1, 2, 3]}"""))
        assertNull(ShirtColorCheck.parse("load model.onnx"))
        assertNull(ShirtColorCheck.playerColors(ShirtColorCheck.Outcome.Colors(Color.WHITE, Color.WHITE, 10.0)))
    }

    @Test
    fun `snapshot of the step`() {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        edt {
            val page = PlayersScoreStep(start.copy(p1Name = "Anna", p2Name = "Ben"), MatchRulesV1(), null)
            page.onColors(ShirtColorCheck.Outcome.Colors(Color(237, 223, 231), Color(79, 142, 202), 90.6))
            page.field("detect-score-row-1-p1").text = "6"
            page.field("detect-score-row-1-p2").text = "4"
            page.field("detect-score-row-2-p1").text = "6"
            page.field("detect-score-row-2-p2").text = "7"
            page.field("detect-score-row-2-tb1").text = "5"
            page.field("detect-score-row-2-tb2").text = "7"
            page.field("detect-score-row-3-p1").text = "3"
            page.field("detect-score-row-3-p2").text = "2"
            snapshot(page.component, File(folder, "players-score.png"))
            val wrong = PlayersScoreStep(start, MatchRulesV1(finalSet = FinalSetRule.MATCH_TIEBREAK), null)
            wrong.field("detect-score-row-1-p1").text = "6"
            wrong.field("detect-score-row-1-p2").text = "5"
            wrong.field("detect-score-row-2-p1").text = "6"
            wrong.field("detect-score-row-2-p2").text = "2"
            snapshot(wrong.component, File(folder, "players-score-wrong.png"))
        }
    }

    /** Paints [component] in a frame that is never shown, at the screen scale (see DetectWizardTest.snapshot). */
    private fun snapshot(component: Component, file: File) {
        val frame = JFrame()
        frame.contentPane.add(component)
        frame.addNotify()
        frame.setSize(DetectWizard.BODY_WIDTH + 40, component.preferredSize.height + 60)
        frame.validate()
        val scale = component.graphicsConfiguration?.defaultTransform ?: java.awt.geom.AffineTransform()
        val image = BufferedImage(
            kotlin.math.ceil(component.width * scale.scaleX).toInt().coerceAtLeast(1),
            kotlin.math.ceil(component.height * scale.scaleY).toInt().coerceAtLeast(1),
            BufferedImage.TYPE_INT_RGB,
        )
        val g = image.createGraphics()
        g.transform(java.awt.geom.AffineTransform.getScaleInstance(scale.scaleX, scale.scaleY))
        component.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
        frame.dispose()
    }

    private fun Container.find(name: String): Component? {
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }
}
