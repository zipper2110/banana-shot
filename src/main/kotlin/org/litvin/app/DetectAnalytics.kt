package org.litvin.app

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.AnalyticsEvent.DetectOutcome
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectState
import java.io.File

/**
 * A196: changes the states of the detection runner into analytics events (`docs/analytics/design.md`, "Detection").
 * Only counts go out: never a file name, a video name, or the text of an error. The detection runs on the CPU on all
 * computers, so the events have no hardware class (the author, 2026-12-18). [now] is the wall clock in ms.
 */
internal class DetectAnalytics(
    private val analytics: Analytics,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val logger = KotlinLogging.logger {}

    private class Run(val startedAtMs: Long, val videoSeconds: Double?)

    /** The active run, or null. A run counts once: the first Running state starts it; Finished or Failed ends it. */
    private var run: Run? = null

    @Synchronized
    fun onState(state: DetectState) {
        when (state) {
            is DetectState.Running -> if (run == null) {
                run = Run(state.startedAtMs, state.videoSeconds)
                analytics.record(AnalyticsEvent.DetectStarted(AnalyticsEvent.DetectLength.ofSeconds(state.videoSeconds)))
            }
            is DetectState.Finished -> end { completed(it, state.resultFile) }
            is DetectState.Failed -> end {
                if (state.message == null) DetectOutcome.Cancelled else DetectOutcome.Failed(failReason(state.message, state.logFile))
            }
            DetectState.Idle -> Unit
        }
    }

    /** The app closes: an active run counts as interrupted. Call before the runner stops, so the stop is no cancel. */
    @Synchronized
    fun interrupted() = end { DetectOutcome.Interrupted }

    private inline fun end(outcome: (Run) -> DetectOutcome) {
        val ended = run ?: return
        run = null
        analytics.record(AnalyticsEvent.DetectFinished(outcome(ended)))
    }

    private fun completed(run: Run, resultFile: File): DetectOutcome.Completed {
        val result = runCatching { DetectResult.read(resultFile) }.onFailure { logger.warn(it) { "Detection result not read for the analytics" } }.getOrNull()
        val seconds = result?.rangeMs()?.let { (it.last - it.first) / 1000.0 } ?: run.videoSeconds ?: result?.videoSeconds?.toDouble()
        val videoS = seconds?.toLong()?.coerceAtLeast(0) ?: 0
        return DetectOutcome.Completed(
            // The speed is video seconds for each run second: without the video length, the run time also does not count.
            runMs = if (videoS > 0) (now() - run.startedAtMs).coerceAtLeast(0) else 0,
            videoS = videoS,
            rallies = result?.rallies?.size,
        )
    }

    companion object {
        /** The start of the error text of the runner for a run with no message for the time limit (A134). */
        internal const val NO_MESSAGE_TEXT = "The detection stopped: no message"

        /** Listens to [runner]. */
        fun attach(runner: DetectEngine, analytics: Analytics): DetectAnalytics {
            val detectAnalytics = DetectAnalytics(analytics)
            runner.listen(detectAnalytics::onState)
            return detectAnalytics
        }

        /**
         * The reason of a failed run from the runner's error [message]: the watchdog text, an "@error" line of the
         * script (its text is in [logFile]), or another error (an exit code, a start or copy error).
         */
        fun failReason(message: String, logFile: File?): AnalyticsEvent.DetectFailReason = when {
            message.startsWith(NO_MESSAGE_TEXT) -> AnalyticsEvent.DetectFailReason.NO_MESSAGE
            scriptError(message, logFile) -> AnalyticsEvent.DetectFailReason.SCRIPT
            else -> AnalyticsEvent.DetectFailReason.OTHER
        }

        private fun scriptError(message: String, logFile: File?): Boolean = runCatching {
            // The same parse as the runner (ScriptLine): the text after the first word "@error"
            logFile?.takeIf { it.isFile }?.useLines { lines ->
                lines.map { it.trim() }.any { it.split(" ")[0] == "@error" && it.removePrefix("@error").trim() == message }
            } == true
        }.getOrDefault(false)
    }
}
