package org.litvin.ui.feedback

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.litvin.feedback.poorDetectionMessage
import org.litvin.i18n.tr
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.HintRegistry
import org.litvin.ui.tabs.points.detect.PoorDetection
import org.litvin.ui.tabs.points.detect.PoorDetection.Moment
import java.awt.GraphicsEnvironment
import java.util.prefs.Preferences
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** B-87: the poor-detection window (design option 2, version 2): the form rules, the message, and the count of 3. */
class PoorDetectionPromptTest {
    private class Memory : PoorDetectionMemory {
        override var missed = 0
        override var stopped = false
        override fun closedWithNoMessage() {
            missed++
        }
        override fun sent() {
            missed = 0
        }
        override fun stop() {
            stopped = true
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

    private val before = PoorDetection.Facts(Moment.DETECTED, 12, 95 * 60)
    private val reviewed = PoorDetection.Facts(Moment.REVIEWED, 90, 95 * 60, detected = 120, declined = 38, back = 2, added = 6, kept = 82, moved = 11)

    private var frame: JFrame? = null
    private lateinit var anchor: JButton
    private val memory = Memory()
    private val hints = HintController(Hints()).apply { dialogShowing = { false } }
    private var running = false
    private val opened = ArrayList<Pair<PoorDetection.Facts, Boolean>>()
    private var lastDone: ((PoorDetectionOutcome, String?, String?) -> Unit)? = null
    private val sent = ArrayList<Pair<String, String>>()
    private val prompt = PoorDetectionPrompt(
        memory, hints, owner = { anchor }, canShow = { !running }, delayMs = 0,
        open = { facts, stop, done ->
            opened += facts to stop
            lastDone = done
        },
        send = { m, e -> sent += m to e },
    )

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
    fun `after 3 windows in a row with no message the next one has Don't show again, and a sent message sets the count to 0`() {
        fun ask(facts: PoorDetection.Facts, outcome: PoorDetectionOutcome) {
            onEdt { assertTrue(prompt.ask(facts)) }
            onEdt { }
            onEdt { lastDone!!(outcome, if (outcome == PoorDetectionOutcome.SENT) "msg" else null, if (outcome == PoorDetectionOutcome.SENT) "a@b.cd" else null) }
        }
        // A and B count together; Not now, the close button and Esc all give CLOSED
        ask(before, PoorDetectionOutcome.CLOSED)
        ask(reviewed, PoorDetectionOutcome.CLOSED)
        ask(before, PoorDetectionOutcome.CLOSED)
        assertEquals(listOf(false, false, false), opened.map { it.second })
        ask(reviewed, PoorDetectionOutcome.SENT)
        assertEquals(true, opened.last().second, "The fourth window has Don't show again")
        assertEquals(listOf("msg" to "a@b.cd"), sent)
        assertEquals(0, memory.missed, "A sent message sets the count to 0")
        ask(before, PoorDetectionOutcome.CLOSED)
        assertEquals(false, opened.last().second)
    }

    @Test
    fun `Don't show again stops both windows for good`() {
        memory.missed = 3
        onEdt { assertTrue(prompt.ask(before)) }
        onEdt { }
        assertEquals(true, opened.single().second)
        onEdt { lastDone!!(PoorDetectionOutcome.STOPPED, null, null) }
        assertTrue(memory.stopped)
        onEdt {
            assertFalse(prompt.ask(reviewed), "Not after the review")
            assertFalse(prompt.ask(before), "Not before the review")
        }
        assertEquals(1, opened.size)
    }

    @Test
    fun `the window waits while a hint shows, and does not ask during a run`() {
        onEdt {
            hints.show(HintId.HELP_BUTTON, anchor, "a hint")
            assertTrue(prompt.ask(before))
        }
        onEdt { }
        assertEquals(0, opened.size, "A hint is on the screen")
        onEdt { hints.dismiss(HintId.HELP_BUTTON) }
        assertEquals(1, opened.size)
        running = true
        onEdt { assertFalse(prompt.ask(reviewed), "A detection run: the review asks again later") }
        assertEquals(1, opened.size)
    }

    @Test
    fun `the preferences keep the count and the stop over all projects`() {
        val node = Preferences.userRoot().node("org/litvin/test/poor-${System.nanoTime()}")
        try {
            val prefs = PreferencesPoorDetectionMemory(node)
            prefs.closedWithNoMessage()
            prefs.closedWithNoMessage()
            assertEquals(2, PreferencesPoorDetectionMemory(node).missed)
            prefs.sent()
            assertEquals(0, PreferencesPoorDetectionMemory(node).missed)
            prefs.stop()
            assertTrue(PreferencesPoorDetectionMemory(node).stopped)
        } finally {
            node.removeNode()
        }
    }

    @Test
    fun `the form - a message is necessary, unless the share switch is on with an email, and then the email is necessary`() = onEdt {
        val got = ArrayList<Pair<String, String>>()
        val panel = PoorDetectionPanel(before, savedEmail = "", showStop = false, onSend = { m, e -> got += m to e }, onClose = {})
        assertFalse(panel.share.isSelected, "The share switch starts off")
        assertTrue(panel.emailOptional)
        // Empty: the message is necessary
        panel.send.doClick()
        assertEquals(tr("detect.poor.error.text"), panel.textErrorText)
        assertTrue(panel.emailErrorText.isBlank())
        assertTrue(got.isEmpty())
        // The share switch on: the email is necessary ("optional" goes away), and the message can be empty
        panel.setShare(true)
        assertFalse(panel.emailOptional)
        assertTrue(panel.textErrorText.isBlank())
        assertEquals(tr("detect.poor.error.email"), panel.emailErrorText)
        panel.email.text = "not an address"
        assertEquals(tr("feedback.error.email"), panel.emailErrorText)
        panel.send.doClick()
        assertTrue(got.isEmpty())
        panel.email.text = " anna@example.com "
        assertTrue(panel.emailErrorText.isBlank())
        panel.send.doClick()
        assertEquals("anna@example.com", got.single().second)
        assertEquals(poorDetectionMessage(before, "", share = true), got.single().first)
        // The share switch off again: the message is necessary again; a wrong optional email still stops Send
        panel.setShare(false)
        assertTrue(panel.emailOptional)
        assertEquals(tr("detect.poor.error.text"), panel.textErrorText)
        panel.text.text = "An indoor court, the camera is high."
        panel.email.text = "wrong"
        assertFalse(panel.check())
        panel.email.text = ""
        assertTrue(panel.check())
    }

    @Test
    fun `Don't show again shows only when the prompt asks for it, and the two close buttons give their outcome`() = onEdt {
        val outcomes = ArrayList<PoorDetectionOutcome>()
        assertFalse(PoorDetectionPanel(before, "", showStop = false, onSend = { _, _ -> }, onClose = { outcomes += it }).stopShown)
        val panel = PoorDetectionPanel(reviewed, "", showStop = true, onSend = { _, _ -> }, onClose = { outcomes += it })
        assertTrue(panel.stopShown)
        panel.notNow()
        panel.stop()
        assertEquals(listOf(PoorDetectionOutcome.CLOSED, PoorDetectionOutcome.STOPPED), outcomes)
    }

    @Test
    fun `the message to the author is in English, with the user text, the share answer and the numbers`() {
        assertEquals(
            "Poor detection: before the review\n\nIndoor, singles.\n\nI could share this video: no\nDetection: 12 points in 1 h 35 min of video",
            poorDetectionMessage(before, "  Indoor, singles.  ", share = false),
        )
        assertEquals(
            "Poor detection: after the review\n\nI could share this video: yes\n" +
                "Review: 38 points deleted, 6 added by hand, 2 brought back, 11 starts or ends moved; 82 of the 120 found points kept; " +
                "90 final points; 1 h 35 min of video",
            poorDetectionMessage(reviewed, " ", share = true),
        )
        assertTrue(poorDetectionMessage(reviewed.copy(moment = Moment.LEFT), "x", false).startsWith("Poor detection: the user left the review"))
    }

    @Test
    fun `the line of the real points does not show when over 90 percent of the found points were real`() {
        assertEquals(tr("detect.poor.real", "kept" to 82, "found" to 120), PoorDetectionTexts.real(reviewed))
        assertEquals(tr("detect.poor.real.left", "kept" to 82, "found" to 120), PoorDetectionTexts.real(reviewed.copy(moment = Moment.LEFT)))
        assertEquals(tr("detect.poor.real", "kept" to 36, "found" to 40), PoorDetectionTexts.real(reviewed.copy(detected = 40, kept = 36)))
        assertEquals(null, PoorDetectionTexts.real(reviewed.copy(detected = 40, kept = 37)))
        assertEquals(null, PoorDetectionTexts.real(reviewed.copy(detected = 40, kept = 40)), "only missed points")
        assertEquals(null, PoorDetectionTexts.real(reviewed.copy(detected = 0, kept = 0)))
    }

    @Test
    fun `the usual count is 81 points for each hour, rounded down to a round number`() {
        assertEquals(100, PoorDetectionTexts.usualPoints(95 * 60), "1 h 35 min: 128")
        assertEquals(150, PoorDetectionTexts.usualPoints(2 * 3600), "2 h: 162")
        assertEquals(80, PoorDetectionTexts.usualPoints(3600), "1 h: 81")
        assertEquals(20, PoorDetectionTexts.usualPoints(20 * 60), "20 min: 27")
        assertEquals(tr("detect.poor.length.hm", "h" to 1, "m" to 35), PoorDetectionTexts.length(95 * 60))
        assertEquals(tr("detect.poor.length.m", "m" to 40), PoorDetectionTexts.length(40 * 60))
        assertEquals(tr("detect.poor.none", "length" to PoorDetectionTexts.length(95 * 60)), PoorDetectionTexts.seen(before.copy(points = 0)).first())
    }
}
