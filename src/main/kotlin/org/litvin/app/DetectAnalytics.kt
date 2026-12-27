package org.litvin.app

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.AnalyticsEvent.DetectErrorKind
import org.litvin.analytics.AnalyticsEvent.DetectErrorStep
import org.litvin.analytics.AnalyticsEvent.DetectOutcome
import org.litvin.analytics.AnalyticsEvent.DetectRunWarning
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.rough.OnnxRoughRunner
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

    private class Run(val startedAtMs: Long, val videoSeconds: Double?) {
        /** Detection steps: a state of the run had cached stages or a part done before (a continued run). */
        var resumed = false

        /** B-87: the last step that started, or null before the first step. */
        var stage: DetectStage? = null
    }

    /** The active run, or null. A run counts once: the first Running state starts it; Finished or Failed ends it. */
    private var run: Run? = null

    @Synchronized
    fun onState(state: DetectState) {
        when (state) {
            is DetectState.Running -> {
                if (run == null) {
                    run = Run(state.startedAtMs, state.videoSeconds)
                    analytics.record(AnalyticsEvent.DetectStarted(AnalyticsEvent.DetectLength.ofSeconds(state.videoSeconds)))
                }
                state.stage?.let { run?.stage = it }
                if (state.skipped.isNotEmpty() || (state.progressAtStart ?: 0.0) > 0) run?.resumed = true
            }
            is DetectState.Finished -> end { completed(it, state.resultFile) }
            is DetectState.Failed -> end {
                if (state.message == null) DetectOutcome.Cancelled
                else DetectOutcome.Failed(failReason(state.message, state.logFile), errorKind(state.message), errorStep(it.stage))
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
            facts = result?.let { runFacts(it, run.resumed, courtCounts(resultFile)) },
        )
    }

    /** Detection steps: the optional "court" counts of result.json ({"found": n, "rows": m}), or null. */
    private fun courtCounts(resultFile: File): Pair<Int, Int>? = runCatching {
        val court = org.litvin.autodetect.DetectJson.mapper.readTree(resultFile).get("court") ?: return null
        val found = court.get("found")?.takeIf { it.isInt }?.asInt() ?: return null
        val rows = court.get("rows")?.takeIf { it.isInt }?.asInt() ?: return null
        found to rows
    }.getOrNull()

    companion object {
        /**
         * Detection steps (the author, 2026-12-18): the facts of a completed run, only counts. [court]: the found and
         * the checked rows of the serve step, or null when the result does not tell it.
         */
        internal fun runFacts(result: DetectResult, resumed: Boolean, court: Pair<Int, Int>?) = AnalyticsEvent.DetectRunFacts(
            passSeconds = result.stageSeconds.mapNotNull { (key, seconds) ->
                AnalyticsEvent.DetectPass.ofKey(key)?.let { it to seconds }
            }.toMap(),
            rows = result.rallies.size,
            courtFound = court?.first,
            courtRows = court?.second,
            sureRows = result.rallies.count { it.serveSure == true },
            warnings = result.warnings.mapNotNull(::runWarning).toSet(),
            formatMismatch = result.format?.mismatch == true,
            resumed = resumed,
            files = result.parts.size.coerceAtLeast(1),
        )

        /** The kind of a warning text of the runner, or null for another warning (never the text itself). */
        internal fun runWarning(text: String): DetectRunWarning? = when {
            text.startsWith(OnnxRoughRunner.NO_SOUND_WARNING) -> DetectRunWarning.NO_SOUND
            text.startsWith(OnnxRoughRunner.NO_COURT_WARNING) -> DetectRunWarning.NO_COURT
            text.startsWith(OnnxRoughRunner.FEW_COURTS_WARNING) -> DetectRunWarning.FEW_COURTS
            text == DetectErrors.SERVE_FAILED -> DetectRunWarning.SERVE_FAILED
            else -> null
        }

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

        /**
         * B-87: the kind of the error text [message] of a run: its code ([DetectErrors]), the text of a match range that
         * is too short, or another error. Only the kind goes out, never the text.
         */
        internal fun errorKind(message: String): DetectErrorKind {
            val words = message.trim().split(' ')
            return when (words[0]) {
                DetectErrors.CPP_RUNTIME -> DetectErrorKind.CPP_RUNTIME
                DetectErrors.ORT_LOAD -> DetectErrorKind.ORT_LOAD
                DetectErrors.TOOL_START ->
                    if (words.getOrNull(2) == DetectErrors.APP_CONTROL_BLOCK.toString()) DetectErrorKind.TOOL_BLOCKED else DetectErrorKind.TOOL_START
                DetectErrors.BAD_VIDEO -> DetectErrorKind.BAD_VIDEO
                DetectErrors.NO_PICTURES -> DetectErrorKind.NO_PICTURES
                DetectErrors.NO_SOUND -> DetectErrorKind.NO_SOUND
                DetectErrors.NO_MODELS -> DetectErrorKind.NO_MODELS
                DetectErrors.WORK_FOLDER -> DetectErrorKind.WORK_FOLDER
                DetectErrors.MEMORY -> if (words.size == 1) DetectErrorKind.MEMORY else DetectErrorKind.OTHER
                DetectErrors.DISK -> if (words.size == 4) DetectErrorKind.DISK else DetectErrorKind.OTHER
                else -> if (message.startsWith(DetectErrors.RANGE_TEXT)) DetectErrorKind.RANGE else DetectErrorKind.OTHER
            }
        }

        /** B-87: the step key of the last step that started. A step that only the lab runner has gives null (no key). */
        internal fun errorStep(stage: DetectStage?): DetectErrorStep? = when (stage) {
            null -> DetectErrorStep.START
            DetectStage.MEDIA -> DetectErrorStep.MEDIA
            DetectStage.AUDIO -> DetectErrorStep.AUDIO
            DetectStage.IMAGE -> DetectErrorStep.IMAGE
            DetectStage.RALLIES -> DetectErrorStep.RALLIES
            DetectStage.SERVE -> DetectErrorStep.SERVE
            DetectStage.DEEP -> DetectErrorStep.DEEP
            else -> null
        }

        private fun scriptError(message: String, logFile: File?): Boolean = runCatching {
            // The same parse as the runner (ScriptLine): the text after the first word "@error"
            logFile?.takeIf { it.isFile }?.useLines { lines ->
                lines.map { it.trim() }.any { it.split(" ")[0] == "@error" && it.removePrefix("@error").trim() == message }
            } == true
        }.getOrDefault(false)
    }
}
