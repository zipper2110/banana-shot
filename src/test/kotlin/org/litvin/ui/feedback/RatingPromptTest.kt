package org.litvin.ui.feedback

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.litvin.i18n.tr
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.HintRegistry
import java.awt.GraphicsEnvironment
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The rating request of the detection (release 2.0.0): once, after the first review, and never over a hint. */
class RatingPromptTest {
    private class Memory : RatingMemory {
        var asked = false
        override fun isAsked() = asked
        override fun asked() {
            asked = true
        }
    }

    private class Hints : HintRegistry {
        val closed = HashSet<HintId>()
        override fun isDismissed(hint: HintId) = hint in closed
        override fun dismiss(hint: HintId) {
            closed += hint
        }
        override fun resetAll() = closed.clear()
    }

    private var frame: JFrame? = null
    private lateinit var anchor: JButton
    private val memory = Memory()
    private val registry = Hints()
    private val hints = HintController(registry).apply { dialogShowing = { false } }
    private var running = false
    private var opened = 0
    private val prompt = RatingPrompt(memory, hints, canShow = { !running }) { opened++ }

    @BeforeEach
    fun setUp() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        SwingUtilities.invokeAndWait {
            anchor = JButton("Detect")
            frame = JFrame().apply {
                contentPane.add(anchor)
                setSize(400, 300)
                isVisible = true
            }
        }
    }

    @AfterEach
    fun tearDown() {
        SwingUtilities.invokeAndWait {
            hints.close()
            frame?.dispose()
        }
    }

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    @Test
    fun `it opens once after a review with a point looked at, and never again`() {
        onEdt { prompt.reviewEnded(0, anchor) }
        assertEquals(0, opened, "No point looked at")
        onEdt { prompt.reviewEnded(3, anchor) }
        assertEquals(1, opened)
        assertTrue(memory.asked, "Send, Not now and the close button all end it: the memory keeps the first open")
        onEdt { prompt.reviewEnded(5, anchor) }
        assertEquals(1, opened, "Never again")
        // "Show all hints again" does not reset it
        onEdt { hints.resetAll() }
        onEdt { prompt.reviewEnded(5, anchor) }
        assertEquals(1, opened)
    }

    @Test
    fun `it waits while a hint is on the screen, and does not open during a run`() {
        onEdt {
            hints.show(HintId.HELP_BUTTON, anchor, "a hint")
            prompt.reviewEnded(2, anchor)
        }
        assertEquals(0, opened)
        running = true
        onEdt { hints.dismiss(HintId.HELP_BUTTON) }
        assertEquals(0, opened, "A detection run")
        assertEquals(false, memory.asked, "It asks at the next review")
        running = false
        onEdt { prompt.reviewEnded(1, anchor) }
        assertEquals(1, opened)
    }

    @Test
    fun `the message has the rating on its first line, and the email check is the one of the feedback form`() {
        var sent: Pair<String, String>? = null
        onEdt {
            val panel = RatingPanel("contact@example.com", "2.0.0", savedEmail = "", onSend = { m, e -> sent = m to e }, onClose = {})
            panel.rate(4)
            panel.text.text = "  Some short points were missing.  "
            panel.email.text = "not an address"
            assertEquals(false, panel.checkEmail())
            assertEquals(tr("feedback.error.email"), panel.emailErrorText)
            (findSend(panel)).doClick()
            assertEquals(null, sent, "No send with a wrong address")
            panel.email.text = " anna@example.com "
            assertTrue(panel.checkEmail())
            findSend(panel).doClick()
        }
        assertEquals("Detection rating: 4/5\n\nSome short points were missing." to "anna@example.com", sent)
        assertEquals("Detection rating: 2/5", ratingMessage(2, "   "))
    }

    @Test
    fun `the rest of the form shows after the first rating, and the saved email is filled in`() = onEdt {
        val panel = RatingPanel("contact@example.com", "2.0.0", savedEmail = "anna@example.com", onSend = { _, _ -> }, onClose = {})
        assertEquals(false, panel.expanded)
        assertEquals(false, findSend(panel).isVisible)
        panel.rate(5)
        assertTrue(panel.expanded)
        assertTrue(findSend(panel).isVisible)
        assertEquals(5, panel.rating)
        assertEquals("anna@example.com", panel.email.text)
        panel.rate(3)
        assertEquals(3, panel.rating, "The stars can change")
    }

    private fun findSend(root: java.awt.Container): JButton {
        fun all(c: java.awt.Component): List<java.awt.Component> = listOf(c) + ((c as? java.awt.Container)?.components?.flatMap(::all) ?: emptyList())
        return all(root).first { it.name == "rating-send" } as JButton
    }
}
