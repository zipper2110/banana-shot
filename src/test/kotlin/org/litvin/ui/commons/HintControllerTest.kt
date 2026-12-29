package org.litvin.ui.commons

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.awt.Component
import java.awt.Container
import java.awt.FlowLayout
import java.awt.GraphicsEnvironment
import java.util.prefs.AbstractPreferences
import javax.swing.AbstractButton
import javax.swing.JButton
import javax.swing.JDialog
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JWindow
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HintControllerTest {
    private var frame: JFrame? = null
    private lateinit var first: JButton
    private lateinit var second: JButton
    private val registry = MemoryRegistry()
    private val hints = HintController(registry)

    @BeforeEach
    fun setUp() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        SwingUtilities.invokeAndWait {
            first = JButton("First")
            second = JButton("Second")
            frame = JFrame().apply {
                contentPane.layout = FlowLayout()
                contentPane.add(first)
                contentPane.add(second)
                setSize(800, 400)
                isVisible = true
            }
        }
    }

    @AfterEach
    fun tearDown() {
        SwingUtilities.invokeAndWait { frame?.dispose() }
    }

    @Test
    fun anActionWhenFreeWaitsForTheHintAndTheModalDialog() {
        var ran = 0
        var dialog = false
        hints.dialogShowing = { dialog }
        onEdt {
            hints.show(HintId.HELP_BUTTON, first, "first")
            hints.whenFree(second) { ran++ }
        }
        assertEquals(0, ran, "A hint is on the screen")
        assertTrue(hints.freeActionWaits)
        dialog = true
        onEdt { hints.dismiss(HintId.HELP_BUTTON) }
        assertEquals(0, ran, "A modal dialog is on the screen")
        dialog = false
        onEdt { hints.show(HintId.POINT_ROW, first, "second") }
        assertEquals(0, ran, "The next hint shows first")
        onEdt { hints.dismiss(HintId.POINT_ROW) }
        assertEquals(1, ran)
        assertFalse(hints.freeActionWaits)
        onEdt { hints.show(HintId.HELP_BUTTON, first, "first") }
        assertEquals(1, ran, "The action runs once")
    }

    @Test
    fun aSecondHintWaitsUntilTheFirstCloses() {
        onEdt {
            hints.show(HintId.HELP_BUTTON, first, "first")
            hints.show(HintId.POINT_ROW, second, "second")
        }
        assertEquals(listOf("first"), balloonTexts())
        assertEquals(HintId.HELP_BUTTON, hints.shownHint)

        var closed = 0
        val balloon = balloons().single()
        onEdt { (find(balloon, "hint-balloon-close") as AbstractButton).doClick() }
        assertTrue(registry.isDismissed(HintId.HELP_BUTTON), "The close button closes the hint for good")
        assertEquals(listOf("second"), balloonTexts())

        onEdt { hints.show(HintId.HELP_BUTTON, first, "first") { closed++ } }
        assertEquals(listOf("second"), balloonTexts(), "A closed hint does not show again")
        assertEquals(0, closed)
    }

    @Test
    fun aHintThatWaitsForAnotherShowsOnlyAfterTheUserClosedIt() {
        onEdt { hints.show(HintId.REVIEW_GAP, second, "gap", after = HintId.REVIEW_ACCEPT) }
        assertEquals(emptyList(), balloonTexts(), "The first hint did not show yet")
        assertEquals(listOf(HintId.REVIEW_GAP), hints.waitingHints)

        onEdt { hints.show(HintId.REVIEW_ACCEPT, first, "accept") }
        assertEquals(listOf("accept"), balloonTexts())
        closeBalloon()
        assertEquals(listOf("gap"), balloonTexts(), "The waiting hint shows after the user closed the first one")

        // The action that the first hint teaches also lets the waiting hints show
        registry.resetAll()
        onEdt {
            hints.hide(HintId.REVIEW_GAP)
            hints.show(HintId.REVIEW_GAP, second, "gap", after = HintId.REVIEW_ACCEPT)
        }
        assertEquals(emptyList(), balloonTexts())
        onEdt { hints.dismiss(HintId.REVIEW_ACCEPT) }
        assertEquals(listOf("gap"), balloonTexts())
    }

    @Test
    fun aFirstHintGoesBeforeTheOtherHints() {
        onEdt { hints.show(HintId.POINT_ROW, second, "row") }
        onEdt { hints.show(HintId.DETECT_NEW, first, "new", first = true) }
        assertEquals(listOf("new"), balloonTexts(), "The first hint takes the place of the balloon on the screen")
        assertEquals(listOf(HintId.POINT_ROW), hints.waitingHints)

        // A hint that comes later waits too
        onEdt { hints.show(HintId.SERVE_MARK, second, "serve") }
        closeBalloon()
        assertEquals(listOf("row"), balloonTexts(), "The hint that was on the screen comes back first")
    }

    @Test
    fun aFirstHintInTheQueueShowsBeforeALaterHint() {
        val dialog = onEdtGet { JDialog(frame, "Score settings", true).apply { contentPane.add(JButton("OK")); pack() } }
        SwingUtilities.invokeLater { dialog.isVisible = true }
        waitFor { dialog.isShowing }
        onEdt { hints.show(HintId.DETECT_NEW, first, "new", first = true) }
        onEdt { dialog.dispose() }
        // The dialog closes, and the app asks for its own hint at once: the first hint still goes first
        onEdt { hints.show(HintId.SCORE_SETTINGS, second, "settings") }
        waitFor { balloonTexts().isNotEmpty() }
        assertEquals(listOf("new"), balloonTexts())
        closeBalloon()
        assertEquals(listOf("settings"), balloonTexts())
    }

    @Test
    fun noBalloonWhileAModalDialogShows() {
        onEdt { hints.show(HintId.HELP_BUTTON, first, "first") }
        assertEquals(listOf("first"), balloonTexts())

        val dialog = onEdtGet { JDialog(frame, "Incomplete review", true).apply { contentPane.add(JButton("Review")); pack() } }
        SwingUtilities.invokeLater { dialog.isVisible = true }
        waitFor { dialog.isShowing }
        assertEquals(emptyList(), balloonTexts(), "A dialog that opens takes the balloon off the screen")
        assertEquals(listOf(HintId.HELP_BUTTON), hints.waitingHints)

        onEdt { hints.show(HintId.POINT_ROW, second, "second") }
        assertEquals(emptyList(), balloonTexts(), "No hint shows while the dialog shows")

        onEdt { dialog.dispose() }
        waitFor { balloonTexts().isNotEmpty() }
        assertEquals(listOf("first"), balloonTexts(), "After the dialog closes, the first hint shows again, alone")
        closeBalloon()
        assertEquals(listOf("second"), balloonTexts())
    }

    @Test
    fun aHintCanPointAtAPartOfTheModalDialog() {
        lateinit var create: JButton
        val dialog = onEdtGet {
            create = JButton("Create and detect points")
            JDialog(frame, "New project", true).apply { contentPane.add(create); setSize(400, 200) }
        }
        SwingUtilities.invokeLater { dialog.isVisible = true }
        waitFor { create.isShowing }
        onEdt { hints.show(HintId.NEW_PROJECT_DETECT, create, "also finds the points", HintBalloon.Placement.ABOVE) }
        assertEquals(HintId.NEW_PROJECT_DETECT, hints.shownHint)
        assertEquals(1, balloons(dialog).size)

        onEdt { hints.show(HintId.HELP_BUTTON, first, "first") }
        assertEquals(listOf(HintId.HELP_BUTTON), hints.waitingHints, "A hint of the main window waits for the dialog")
        onEdt { dialog.dispose() }
        waitFor { balloonTexts().isNotEmpty() }
        assertEquals(listOf("first"), balloonTexts())
    }

    @Test
    fun aToastTakesTheBalloonOffTheScreenUntilItCloses() {
        onEdt { hints.show(HintId.HELP_BUTTON, first, "first") }
        onEdt { hints.toast(HintId.LET_WITHOUT_POINT, second, "let") }
        assertEquals(emptyList(), balloonTexts(), "One hint at a time: the toast or the balloon")
        assertEquals(1, toasts().size)
        onEdt { hints.hide(HintId.LET_WITHOUT_POINT) }
        assertEquals(listOf("first"), balloonTexts(), "The balloon shows again after the toast")
    }

    @Test
    fun theActionThatTheHintTeachesClosesItForGood() {
        onEdt {
            hints.show(HintId.SCORING_KEYS, first, "keys")
            hints.show(HintId.SERVE_MARK, second, "serve")
            hints.dismiss(HintId.SCORING_KEYS)
        }
        assertTrue(registry.isDismissed(HintId.SCORING_KEYS))
        assertEquals(listOf("serve"), balloonTexts(), "The next hint in the queue shows")
    }

    @Test
    fun aHiddenHintCanShowAgain() {
        onEdt {
            hints.show(HintId.EXPORT_QUEUE, first, "queue")
            hints.hide(HintId.EXPORT_QUEUE)
        }
        assertEquals(emptyList(), balloonTexts())
        assertFalse(registry.isDismissed(HintId.EXPORT_QUEUE))
        assertNull(hints.shownHint)

        onEdt { hints.show(HintId.EXPORT_QUEUE, first, "queue") }
        assertEquals(listOf("queue"), balloonTexts())
    }

    @Test
    fun theBalloonGoesWhenItsAnchorGoesOffTheScreen() {
        onEdt {
            hints.show(HintId.POINT_ROW, first, "row")
            hints.show(HintId.HELP_BUTTON, second, "scoring")
        }
        onEdt {
            frame!!.contentPane.remove(first)
            frame!!.contentPane.revalidate()
        }
        assertEquals(listOf("scoring"), balloonTexts())
        assertFalse(registry.isDismissed(HintId.POINT_ROW), "The hint shows again at its next trigger")
    }

    @Test
    fun theSameHintMovesToANewAnchor() {
        onEdt {
            hints.show(HintId.POINT_ROW, first, "row")
            hints.show(HintId.POINT_ROW, second, "row")
        }
        val balloons = balloons()
        assertEquals(1, balloons.size)
        var balloonX = 0
        var anchorX = 0
        onEdt {
            balloonX = balloons.single().locationOnScreen.x
            anchorX = second.locationOnScreen.x
        }
        assertTrue(balloonX > anchorX, "The balloon is to the right of the new anchor")
    }

    @Test
    fun aHintWithAnAnchorOffTheScreenDoesNotShow() {
        val hidden = JButton("Hidden")
        onEdt { hints.show(HintId.SERVE_MARK, hidden, "serve") }
        assertEquals(emptyList(), balloonTexts())
        assertNull(hints.shownHint)
    }

    @Test
    fun resetAllShowsTheClosedHintsAgain() {
        onEdt {
            hints.dismiss(HintId.HELP_BUTTON)
            hints.resetAll()
            hints.show(HintId.HELP_BUTTON, first, "help")
        }
        assertEquals(listOf("help"), balloonTexts())
    }

    @Test
    fun noneNeverShowsAHint() {
        onEdt { HintController.NONE.show(HintId.HELP_BUTTON, first, "help") }
        assertEquals(emptyList(), balloonTexts())
    }

    @Test
    fun preferencesKeepOneFlagForEachHint() {
        val preferences = MemoryPreferences()
        val stored = PreferencesHintRegistry(preferences)
        assertFalse(stored.isDismissed(HintId.SERVE_MARK))

        stored.dismiss(HintId.SERVE_MARK)

        assertTrue(PreferencesHintRegistry(preferences).isDismissed(HintId.SERVE_MARK))
        assertFalse(PreferencesHintRegistry(preferences).isDismissed(HintId.SCORING_KEYS))
        assertEquals(true, preferences.getBoolean("hint.serve-mark.dismissed", false))

        PreferencesHintRegistry(preferences).resetAll()

        assertFalse(PreferencesHintRegistry(preferences).isDismissed(HintId.SERVE_MARK))
        assertTrue(HintRegistry.NONE.isDismissed(HintId.SERVE_MARK))
    }

    @Test
    fun aToastDoesNotTakeTheFocusAndItsButtonClosesTheHintForGood() {
        onEdt { hints.toast(HintId.LET_WITHOUT_POINT, first, "let") }
        val toast = toasts().single()
        assertEquals(HintId.LET_WITHOUT_POINT, hints.shownToast)
        assertFalse((SwingUtilities.getWindowAncestor(toast) as JWindow).focusableWindowState)
        assertEquals(emptyList(), balloonTexts(), "A toast is not a balloon")

        // A new toast replaces the toast on the screen.
        onEdt { hints.toast(HintId.FAULT_IN_SERVE_PACK, second, "fault") }
        assertEquals(1, toasts().size)
        assertEquals(HintId.FAULT_IN_SERVE_PACK, hints.shownToast)

        val shown = toasts().single()
        onEdt { (find(shown, "hint-toast-dont-show") as AbstractButton).doClick() }
        assertTrue(registry.isDismissed(HintId.FAULT_IN_SERVE_PACK))
        assertFalse(registry.isDismissed(HintId.LET_WITHOUT_POINT))
        assertEquals(emptyList(), toasts())
        assertNull(hints.shownToast)

        onEdt { hints.toast(HintId.FAULT_IN_SERVE_PACK, second, "fault") }
        assertEquals(emptyList(), toasts(), "A closed hint does not show again")
    }

    @Test
    fun aNoticeHasNoDontShowAgainAndShowsEachTime() {
        onEdt { hints.notice(first, "server first") }
        val notice = toasts().single()
        assertTrue(hints.isNoticeShown)
        assertNull(hints.shownToast)
        assertNull(find(notice, "hint-toast-dont-show"), "A notice has no \"Don't show again\"")

        // A toast replaces the notice, and a notice replaces the toast.
        onEdt { hints.toast(HintId.LET_WITHOUT_POINT, second, "let") }
        assertEquals(1, toasts().size)
        assertFalse(hints.isNoticeShown)
        onEdt { hints.notice(first, "server first") }
        assertEquals(1, toasts().size)
        assertTrue(hints.isNoticeShown)
    }

    @Test
    fun aToastClosesByItselfAndHideTakesItOff() {
        onEdt { hints.toast(HintId.LET_WITHOUT_POINT, first, "let") }
        onEdt { hints.hide(HintId.LET_WITHOUT_POINT) }
        assertEquals(emptyList(), toasts())

        var shown = true
        onEdt {
            val toast = HintToast("short", durationMs = 50) {}
            toast.showAbove(first)
            shown = toast.isShown
        }
        assertTrue(shown)
        Thread.sleep(400)
        assertEquals(emptyList(), toasts(), "The toast closes after its time")
    }

    private fun toasts(): List<HintToast> {
        val found = mutableListOf<HintToast>()
        onEdt {
            found += frame!!.ownedWindows
                .filter { it.name == HintToast.HOST_NAME && it.isShowing }
                .mapNotNull { (it as? JWindow)?.contentPane as? HintToast }
        }
        return found
    }

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun <T> onEdtGet(block: () -> T): T {
        var value: T? = null
        SwingUtilities.invokeAndWait { value = block() }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    /** Clicks the close button of the one balloon on the screen. */
    private fun closeBalloon() {
        val balloon = balloons().single()
        onEdt { (find(balloon, "hint-balloon-close") as AbstractButton).doClick() }
    }

    /** Waits up to 5 s for [condition]. The condition goes to the EDT itself when it must. */
    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "The condition did not come true in 5 s" }
            Thread.sleep(20)
        }
        onEdt { }
    }

    private fun balloons(owner: java.awt.Window? = null): List<HintBalloon> {
        val found = mutableListOf<HintBalloon>()
        onEdt {
            found += (owner ?: frame!!).ownedWindows
                .filter { it.name == HintBalloon.HOST_NAME && it.isShowing }
                .mapNotNull { (it as? JWindow)?.contentPane as? HintBalloon }
        }
        return found
    }

    private fun balloonTexts(): List<String> = balloons().map { balloon ->
        val label = balloon.components.filterIsInstance<JLabel>().single()
        label.text.substringAfter("px'>").substringBefore("</div>")
    }

    private fun find(root: Container, name: String): Component? {
        for (child in root.components) {
            if (child.name == name) return child
            if (child is Container) find(child, name)?.let { return it }
        }
        return null
    }

    private class MemoryRegistry : HintRegistry {
        private val dismissed = mutableSetOf<HintId>()
        override fun isDismissed(hint: HintId) = hint in dismissed
        override fun dismiss(hint: HintId) {
            dismissed += hint
        }
        override fun resetAll() = dismissed.clear()
    }

    private class MemoryPreferences : AbstractPreferences(null, "") {
        private val values = mutableMapOf<String, String>()
        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String): String? = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun removeNodeSpi() = Unit
        override fun keysSpi(): Array<String> = values.keys.toTypedArray()
        override fun childrenNamesSpi(): Array<String> = emptyArray()
        override fun childSpi(name: String) = MemoryPreferences()
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }
}
