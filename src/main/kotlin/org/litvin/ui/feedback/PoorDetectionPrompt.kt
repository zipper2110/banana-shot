package org.litvin.ui.feedback

import org.litvin.ui.commons.HintController
import org.litvin.ui.tabs.points.detect.PoorDetection
import java.util.prefs.Preferences
import javax.swing.JComponent
import javax.swing.Timer

/**
 * B-87: what the app keeps of the poor-detection window over all projects. [missed]: the windows in a row that closed
 * with no message (both moments count together). [stopped]: "Don't show again" ended the window for good. "Show all
 * hints again" does not reset it.
 */
interface PoorDetectionMemory {
    val missed: Int
    val stopped: Boolean
    fun closedWithNoMessage()
    fun sent()
    fun stop()
}

class PreferencesPoorDetectionMemory(private val preferences: Preferences) : PoorDetectionMemory {
    override val missed: Int get() = preferences.getInt(MISSED, 0)
    override val stopped: Boolean get() = preferences.getBoolean(STOPPED, false)

    override fun closedWithNoMessage() = preferences.putInt(MISSED, missed + 1)

    override fun sent() = preferences.putInt(MISSED, 0)

    override fun stop() = preferences.putBoolean(STOPPED, true)

    private companion object {
        const val MISSED = "poorDetection.missed"
        const val STOPPED = "poorDetection.stopped"
    }
}

/**
 * B-87: opens the poor-detection window. [ask] answers at once whether the window will show (so that the run keeps
 * "asked" and the rating request does not open for it). The window waits [delayMs], so that the user can see the step
 * under it first (the Result step, or step 0 after the review), and then as [RatingPrompt] does: while a hint, a toast
 * or a modal dialog is on the screen ([HintController.whenFree]), and while [canShow] is false (a detection run).
 *
 * After [STOP_AFTER] windows in a row with no message, the window also has "Don't show again". [open] shows the window
 * ([PoorDetectionDialog]) with that choice and gives back the outcome; Send goes to [send].
 */
internal class PoorDetectionPrompt(
    private val memory: PoorDetectionMemory,
    private val hints: HintController,
    private val owner: () -> JComponent?,
    private val canShow: () -> Boolean,
    private val delayMs: Int = DELAY_MS,
    private val open: (facts: PoorDetection.Facts, showStop: Boolean, done: (PoorDetectionOutcome, String?, String?) -> Unit) -> Unit,
    private val send: (message: String, email: String) -> Unit,
) {
    /** Asks for the window for [facts]. False when it never shows: "Don't show again", or the app cannot show it now. */
    fun ask(facts: PoorDetection.Facts): Boolean {
        if (memory.stopped || !canShow()) return false
        val anchor = owner() ?: return false
        val show = {
            hints.whenFree(anchor) {
                if (!memory.stopped && canShow()) open(facts, showStop) { outcome, message, email -> done(outcome, message, email) }
            }
        }
        if (delayMs <= 0) show() else Timer(delayMs) { show() }.apply { isRepeats = false }.start()
        return true
    }

    /** True when the next window has "Don't show again". */
    val showStop: Boolean get() = memory.missed >= STOP_AFTER

    /** The end of a window: a message sets the count to 0, a close adds one, "Don't show again" ends the window. */
    fun done(outcome: PoorDetectionOutcome, message: String?, email: String?) {
        when (outcome) {
            PoorDetectionOutcome.SENT -> {
                memory.sent()
                if (message != null) send(message, email.orEmpty())
            }
            PoorDetectionOutcome.CLOSED -> memory.closedWithNoMessage()
            PoorDetectionOutcome.STOPPED -> memory.stop()
        }
    }

    companion object {
        /** After this many windows in a row with no message, the next one has "Don't show again". */
        const val STOP_AFTER = 3

        /** The time to see the step under the window first. */
        const val DELAY_MS = 1_200
    }
}
