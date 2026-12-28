package org.litvin.app

import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.AnalyticsEvent.DetectErrorKind
import org.litvin.analytics.AnalyticsEvent.DetectErrorStep
import org.litvin.analytics.AnalyticsEvent.DetectFailReason
import org.litvin.analytics.AnalyticsEvent.DetectLength
import org.litvin.analytics.AnalyticsEvent.DetectOutcome
import org.litvin.analytics.RecordingAnalytics
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A196: the detection runner states become analytics events with counts only. */
class DetectAnalyticsTest {
    private val analytics = RecordingAnalytics()
    private var clock = 0L
    private val listener = DetectAnalytics(analytics) { clock }
    private val dir = createTempDirectory("detect-analytics").toFile()
    private val project = File(dir, "project")

    private fun running(startedAtMs: Long = 1_000, videoSeconds: Double? = 5_400.0) =
        DetectState.Running(project, startedAtMs = startedAtMs, videoSeconds = videoSeconds)

    private fun result(json: String) = File(dir, "result.json").apply { writeText(json) }

    @Test
    fun `a run counts once at the first running state and ends with the rallies of the result`() {
        listener.onState(running())
        listener.onState(running().copy(progress = 0.5))
        clock = 601_000
        val rallies = (1..3).joinToString(",") { """{"start": $it, "end": ${it + 1}}""" }
        listener.onState(DetectState.Finished(project, result("""{"videoSeconds": 7200, "range": [100, 5500], "rallies": [$rallies]}""")))
        assertEquals(
            listOf<AnalyticsEvent>(
                AnalyticsEvent.DetectStarted(DetectLength.M90_150),
                AnalyticsEvent.DetectFinished(DetectOutcome.Completed(runMs = 600_000, videoS = 5_400, rallies = 3)),
            ),
            analytics.events.map { it.withoutFacts() },
        )
    }

    @Test
    fun `a result with no rallies counts 0 rallies, and an unreadable result has no rally count`() {
        listener.onState(running())
        listener.onState(DetectState.Finished(project, result("""{"rallies": []}""")))
        listener.onState(running(videoSeconds = null))
        listener.onState(DetectState.Finished(project, File(dir, "missing.json")))
        assertEquals(
            listOf<DetectOutcome>(
                // The clock is before the start: the run time is never under 0.
                DetectOutcome.Completed(runMs = 0, videoS = 5_400, rallies = 0),
                DetectOutcome.Completed(runMs = 0, videoS = 0, rallies = null),
            ),
            analytics.events.map { it.withoutFacts() }.filterIsInstance<AnalyticsEvent.DetectFinished>().map { it.outcome },
        )
    }

    @Test
    fun `a stop is a cancel, and an error has a reason from the fixed list`() {
        val log = File(dir, "run.log").apply { writeText("# start\n@stage ball\n@error  CUDA out of memory\n") }
        listener.onState(running())
        listener.onState(DetectState.Failed(project, null, null))
        listener.onState(running())
        listener.onState(DetectState.Failed(project, "CUDA out of memory", log))
        listener.onState(running())
        listener.onState(DetectState.Failed(project, "The detection stopped: no message from it for 30 min.", log))
        listener.onState(running())
        listener.onState(DetectState.Failed(project, "exit code 3", log))
        assertEquals(
            listOf(DetectOutcome.Cancelled, failed(DetectFailReason.SCRIPT), failed(DetectFailReason.NO_MESSAGE), failed(DetectFailReason.OTHER)),
            analytics.events.filterIsInstance<AnalyticsEvent.DetectFinished>().map { it.outcome },
        )
    }

    private fun failed(reason: DetectFailReason) = DetectOutcome.Failed(reason, DetectErrorKind.OTHER, DetectErrorStep.START)

    @Test
    fun `an error has a kind from the closed list, and no text goes out (B-87)`() {
        val file = File("/Users/anna/Anna vs Bea.mp4")
        val kinds = mapOf(
            DetectErrors.cppRuntime("14.29", File("msvcp140.dll")) to DetectErrorKind.CPP_RUNTIME,
            DetectErrors.ortLoad("a.dll") to DetectErrorKind.ORT_LOAD,
            DetectErrors.toolStart("ffmpeg", java.io.IOException("Exec failed, error: 2")) to DetectErrorKind.TOOL_START,
            DetectErrors.toolStart("ffprobe", java.io.IOException("CreateProcess error=4551, blocked")) to DetectErrorKind.TOOL_BLOCKED,
            DetectErrors.badVideo(file) to DetectErrorKind.BAD_VIDEO,
            DetectErrors.noPictures(file) to DetectErrorKind.NO_PICTURES,
            DetectErrors.noSound(file) to DetectErrorKind.NO_SOUND,
            DetectErrors.noSound(null) to DetectErrorKind.NO_SOUND,
            DetectErrors.noModels(file) to DetectErrorKind.NO_MODELS,
            DetectErrors.workFolder(file) to DetectErrorKind.WORK_FOLDER,
            DetectErrors.MEMORY to DetectErrorKind.MEMORY,
            DetectErrors.of(java.io.IOException("full"), file, "image") { 0 } to DetectErrorKind.DISK,
            "The match range 12.4 s to 20.5 s is shorter than 10 s (the video has 806 s)." to DetectErrorKind.RANGE,
            "memory of ${file.path}" to DetectErrorKind.OTHER,
            "" to DetectErrorKind.OTHER,
        )
        assertEquals(kinds, kinds.mapValues { DetectAnalytics.errorKind(it.key) })
        assertEquals(DetectErrorKind.entries.toSet(), kinds.values.toSet(), "each kind has a test")
    }

    @Test
    fun `the range error of the runner has the kind range`() {
        val text = runCatching { org.litvin.autodetect.rough.OnnxRoughRunner.matchRange(12_433L..20_542L, 806) }.exceptionOrNull()!!.message!!
        assertEquals(DetectErrorKind.RANGE, DetectAnalytics.errorKind(text))
    }

    @Test
    fun `an error counts at the last step that started, and a new run starts again (B-87)`() {
        fun fail(vararg stages: DetectStage) {
            listener.onState(running())
            stages.forEach { listener.onState(running().copy(stage = it)) }
            listener.onState(DetectState.Failed(project, "memory", null))
        }
        fail(DetectStage.MEDIA, DetectStage.IMAGE)
        fail()
        fail(DetectStage.DEEP)
        fail(DetectStage.WINNERS)                                             // only the lab runner has it: no key
        assertEquals(
            listOf(DetectErrorStep.IMAGE, DetectErrorStep.START, DetectErrorStep.DEEP, null),
            analytics.events.filterIsInstance<AnalyticsEvent.DetectFinished>().map { (it.outcome as DetectOutcome.Failed).step },
        )
    }

    @Test
    fun `the exit counts an active run as interrupted, and the stop after it does not count again`() {
        listener.interrupted()
        listener.onState(running())
        listener.interrupted()
        listener.onState(DetectState.Failed(project, null, null))
        listener.onState(DetectState.Idle)
        assertEquals(
            listOf<AnalyticsEvent>(
                AnalyticsEvent.DetectStarted(DetectLength.M90_150),
                AnalyticsEvent.DetectFinished(DetectOutcome.Interrupted),
            ),
            analytics.events.toList(),
        )
    }

    @Test
    fun `a completed run sends the facts of the detection steps, with only counts and no text`() {
        listener.onState(running())
        listener.onState(running().copy(skipped = setOf("audio")))
        val rallies = listOf("true", "false", "null", "true").joinToString(",") { """{"start": 1, "end": 2, "serveSure": $it}""" }
        listener.onState(DetectState.Finished(project, result("""{"rallies": [$rallies],
            "stageSeconds": {"image": 1200.5, "serve": 30, "other": 9},
            "warnings": ["no sound in b.mp4", "no sound in c.mp4", "doubles: the court was found at few rows: 2 of 10", "a new warning"],
            "format": {"chosen": "doubles", "seen": "singles"},
            "parts": [{"path": "a.mp4"}, {"path": "b.mp4"}],
            "court": {"found": 2, "rows": 10}}""")))
        assertEquals(
            AnalyticsEvent.DetectRunFacts(
                passSeconds = mapOf(AnalyticsEvent.DetectPass.IMAGE to 1200.5, AnalyticsEvent.DetectPass.SERVE to 30.0),
                rows = 4, courtRows = 10, courtFound = 2, sureRows = 2,
                warnings = setOf(AnalyticsEvent.DetectRunWarning.NO_SOUND, AnalyticsEvent.DetectRunWarning.FEW_COURTS),
                formatMismatch = true, resumed = true, files = 2,
            ),
            lastFacts(),
        )
    }

    @Test
    fun `a result without valid court counts has no court facts, and a new run is not resumed`() {
        listener.onState(running())
        listener.onState(DetectState.Finished(project, result("""{"rallies": [], "court": {"found": "x", "rows": 3}}""")))
        assertEquals(AnalyticsEvent.DetectRunFacts(), lastFacts())
    }

    @Test
    fun `the warning kinds come only from the fixed texts of the runner`() {
        assertEquals(AnalyticsEvent.DetectRunWarning.NO_COURT, DetectAnalytics.runWarning("doubles: the court was not found: no server and serve side"))
        assertEquals(AnalyticsEvent.DetectRunWarning.SERVE_FAILED, DetectAnalytics.runWarning("serve-failed"))
        assertEquals(null, DetectAnalytics.runWarning("serve-failed: other"))
        assertEquals(null, DetectAnalytics.runWarning("the court model is not plausible"))
    }

    private fun lastFacts(): AnalyticsEvent.DetectRunFacts? =
        ((analytics.events.last() as AnalyticsEvent.DetectFinished).outcome as DetectOutcome.Completed).facts

    private fun AnalyticsEvent.withoutFacts(): AnalyticsEvent {
        val outcome = (this as? AnalyticsEvent.DetectFinished)?.outcome as? DetectOutcome.Completed ?: return this
        return AnalyticsEvent.DetectFinished(outcome.copy(facts = null))
    }
}
