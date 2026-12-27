package org.litvin.ui.feedback

import org.litvin.autodetect.DetectState
import org.litvin.ui.commons.HintController
import org.litvin.ui.tabs.points.detect.PoorDetection
import java.util.prefs.Preferences
import javax.swing.JComponent
import javax.swing.Timer

/**
 * B-87: what the app keeps of the poor-detection window over all projects. [missed]: the windows in a row that closed
 * with no message (both moments count together). [stopped]: "Don't show again" ended the window for good. "Show all
 * hints again" does not reset it. [failures]: the detections in a row that ended with an error, over all projects and all
 * starts of the app (a stop by the user does not count and does not reset). [failuresSeen]: the value of [failures] when
 * the window of a failed detection showed the last time.
 */
interface PoorDetectionMemory {
    val missed: Int
    val stopped: Boolean
    val failures: Int
    val failuresSeen: Int
    fun closedWithNoMessage()
    fun sent()
    fun stop()

    /** A detection ended with an error. */
    fun detectionFailed()

    /** A detection completed: the row of failures ends. */
    fun detectionCompleted()

    /** The window of a failed detection shows now. */
    fun failureShown()
}

class PreferencesPoorDetectionMemory(private val preferences: Preferences) : PoorDetectionMemory {
    override val missed: Int get() = preferences.getInt(MISSED, 0)
    override val stopped: Boolean get() = preferences.getBoolean(STOPPED, false)

    override val failures: Int get() = preferences.getInt(FAILURES, 0)
    override val failuresSeen: Int get() = preferences.getInt(FAILURES_SEEN, 0)

    override fun closedWithNoMessage() = preferences.putInt(MISSED, missed + 1)

    override fun sent() = preferences.putInt(MISSED, 0)

    override fun stop() = preferences.putBoolean(STOPPED, true)

    override fun detectionFailed() = preferences.putInt(FAILURES, failures + 1)

    override fun detectionCompleted() {
        preferences.putInt(FAILURES, 0)
        preferences.putInt(FAILURES_SEEN, 0)
    }

    override fun failureShown() = preferences.putInt(FAILURES_SEEN, failures)

    private companion object {
        const val MISSED = "poorDetection.missed"
        const val STOPPED = "poorDetection.stopped"
        const val FAILURES = "poorDetection.failures"
        const val FAILURES_SEEN = "poorDetection.failuresSeen"
    }
}

/**
 * What the window sends: the [message] to the author and the [email] ("" for none). [error] and [log]: only for a failed
 * detection with the switch on. [source]: the failure of the report ([PoorDetection.Failure.source]).
 */
internal data class PoorDetectionReport(val message: String, val email: String, val error: String? = null, val log: String? = null, val failed: Boolean = false,
                                        val source: Any? = null) {
    /** The request to the feedback form. The report of a failed detection is alone: the user saw its exact data. */
    fun request() = org.litvin.ui.feedback.presenter.FeedbackRequest(
        org.litvin.feedback.FeedbackTopic.PROBLEM, error = error, attachLog = log != null, message = message, log = log, alone = failed,
    )
}

/**
 * B-87: opens the poor-detection window. [ask] answers at once whether the window will show (so that the run keeps
 * "asked" and the rating request does not open for it). The window waits [delayMs], so that the user can see the step
 * under it first (the Result step, or step 0 after the review), and then as [RatingPrompt] does: while a hint, a toast
 * or a modal dialog is on the screen ([HintController.whenFree]), and while [canShow] is false (a detection run).
 *
 * After [STOP_AFTER] windows in a row with no message, the window also has "Don't show again". [open] shows the window
 * ([PoorDetectionDialog]) with that choice and gives back the outcome; Send goes to [send].
 *
 * The author, 2026-12-27: the window also shows after [FAILURES] failed detections in a row ([detectionFailed]), and then
 * after each [FAILURES] more. The "Send a report" button of the failed page opens it at once ([report]).
 */
internal class PoorDetectionPrompt(
    private val memory: PoorDetectionMemory,
    private val hints: HintController,
    private val owner: () -> JComponent?,
    private val canShow: () -> Boolean,
    private val delayMs: Int = DELAY_MS,
    private val open: (facts: PoorDetection.Facts, showStop: Boolean, done: (PoorDetectionOutcome, PoorDetectionReport?) -> Unit) -> Unit,
    private val send: (PoorDetectionReport) -> Unit,
) {
    /** Asks for the window for [facts]. False when it never shows: "Don't show again", or the app cannot show it now. */
    fun ask(facts: PoorDetection.Facts): Boolean = askWhen({ true }) { facts }

    /** The last failed detection. */
    private var lastFailure: PoorDetection.Failure? = null

    /**
     * A detection ended with [failure]. The window shows when it is due. A failure can come while the window of the failure
     * before waits ([delayMs]): then the first window shows the last failure, and the second one is not due.
     */
    fun detectionFailed(failure: PoorDetection.Failure) {
        memory.detectionFailed()
        lastFailure = failure
        if (failureDue()) askWhen(::failureDue) { memory.failureShown(); failure().facts }
    }

    /** A detection completed: the count starts again. */
    fun detectionCompleted() = memory.detectionCompleted()

    private fun failureDue() = memory.failures - memory.failuresSeen >= FAILURES

    private fun failure() = lastFailure!!.copy(count = memory.failures)

    /**
     * "Send a report" of the failed page: the window for [failure] at once, also after "Don't show again". A close with no
     * message does not count, because the user opened the window.
     */
    fun report(failure: PoorDetection.Failure) {
        memory.failureShown()
        open(failure.copy(count = memory.failures.coerceAtLeast(1)).facts, false) { outcome, report ->
            if (outcome == PoorDetectionOutcome.SENT) done(outcome, report)
        }
    }

    /** Asks for the window. [due] and [facts] run when the window opens. */
    private fun askWhen(due: () -> Boolean, facts: () -> PoorDetection.Facts): Boolean {
        if (memory.stopped || !canShow()) return false
        val anchor = owner() ?: return false
        val show = {
            hints.whenFree(anchor) {
                if (!memory.stopped && canShow() && due()) open(facts(), showStop, ::done)
            }
        }
        if (delayMs <= 0) show() else Timer(delayMs) { show() }.apply { isRepeats = false }.start()
        return true
    }

    /** True when the next window has "Don't show again". */
    val showStop: Boolean get() = memory.missed >= STOP_AFTER

    /** The end of a window: a message sets the count to 0, a close adds one, "Don't show again" ends the window. */
    fun done(outcome: PoorDetectionOutcome, report: PoorDetectionReport?) {
        when (outcome) {
            PoorDetectionOutcome.SENT -> {
                memory.sent()
                report?.let(send)
            }
            PoorDetectionOutcome.CLOSED -> memory.closedWithNoMessage()
            PoorDetectionOutcome.STOPPED -> memory.stop()
        }
    }

    companion object {
        /** After this many windows in a row with no message, the next one has "Don't show again". */
        const val STOP_AFTER = 3

        /** The window shows after this many failed detections in a row. */
        const val FAILURES = 2

        /** The time to see the step under the window first. */
        const val DELAY_MS = 1_200
    }
}

/**
 * B-87: tells [prompt] how each detection ends: an error counts, a completed run ends the row, and a stop by the user (no
 * message) does nothing. It listens to the detection runner, so it counts the runs of all projects. It reads the log of
 * the failure at once, before a new run writes the log again. [ui] runs an action on the event thread.
 */
internal class DetectFailureWatch(
    private val prompt: PoorDetectionPrompt,
    private val labelMode: () -> Boolean = org.litvin.autodetect.LabelMode::isOn,
    private val ui: (() -> Unit) -> Unit = { java.awt.EventQueue.invokeLater(it) },
) {
    private var running = false

    @Synchronized
    fun onState(state: DetectState) {
        when (state) {
            is DetectState.Running -> running = true
            is DetectState.Finished -> end { ui { prompt.detectionCompleted() } }
            is DetectState.Failed -> end {
                PoorDetection.Failure.of(state)?.takeUnless { labelMode() }?.let { failure -> ui { prompt.detectionFailed(failure) } }
            }
            DetectState.Idle -> Unit
        }
    }

    /** Each run counts once: a state that comes again after the end does nothing. */
    private inline fun end(action: () -> Unit) {
        if (!running) return
        running = false
        action()
    }
}
