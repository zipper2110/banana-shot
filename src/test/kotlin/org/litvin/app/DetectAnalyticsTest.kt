package org.litvin.app

import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.AnalyticsEvent.DetectFailReason
import org.litvin.analytics.AnalyticsEvent.DetectLength
import org.litvin.analytics.AnalyticsEvent.DetectOutcome
import org.litvin.analytics.AnalyticsEvent.Hardware
import org.litvin.analytics.RecordingAnalytics
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.GpuKind
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A196: the detection runner states become analytics events with counts only. */
class DetectAnalyticsTest {
    private val analytics = RecordingAnalytics()
    private var clock = 0L
    private val listener = DetectAnalytics(analytics, { Hardware.GPU }, { clock })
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
                AnalyticsEvent.DetectStarted(Hardware.GPU, DetectLength.M90_150),
                AnalyticsEvent.DetectFinished(Hardware.GPU, DetectOutcome.Completed(runMs = 600_000, videoS = 5_400, rallies = 3, cpuFallback = false)),
            ),
            analytics.events.toList(),
        )
    }

    @Test
    fun `a result with stages on the CPU counts the fallback, and an unreadable result has no rally count`() {
        listener.onState(running())
        listener.onState(DetectState.Finished(project, result("""{"rallies": [], "recovery": {"level": 2, "cpuStages": ["ball"]}}""")))
        listener.onState(running(videoSeconds = null))
        listener.onState(DetectState.Finished(project, File(dir, "missing.json")))
        assertEquals(
            listOf<DetectOutcome>(
                // The clock is before the start: the run time is never under 0.
                DetectOutcome.Completed(runMs = 0, videoS = 5_400, rallies = 0, cpuFallback = true),
                DetectOutcome.Completed(runMs = 0, videoS = 0, rallies = null, cpuFallback = false),
            ),
            analytics.events.filterIsInstance<AnalyticsEvent.DetectFinished>().map { it.outcome },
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
            listOf(DetectOutcome.Cancelled, DetectOutcome.Failed(DetectFailReason.SCRIPT), DetectOutcome.Failed(DetectFailReason.NO_MESSAGE), DetectOutcome.Failed(DetectFailReason.OTHER)),
            analytics.events.filterIsInstance<AnalyticsEvent.DetectFinished>().map { it.outcome },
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
                AnalyticsEvent.DetectStarted(Hardware.GPU, DetectLength.M90_150),
                AnalyticsEvent.DetectFinished(Hardware.GPU, DetectOutcome.Interrupted),
            ),
            analytics.events.toList(),
        )
    }

    @Test
    fun `the watchdog text of the runner starts with the text that gives the no-message reason`() {
        val source = File("src/main/kotlin/org/litvin/autodetect/DetectRunner.kt").readText()
        assertTrue("\"${DetectAnalytics.NO_MESSAGE_TEXT} from it" in source, "DetectRunner changed its watchdog text")
    }

    @Test
    fun `only NVIDIA and Apple are the GPU class`() {
        assertEquals(
            listOf(Hardware.GPU, Hardware.GPU, Hardware.CPU, Hardware.CPU),
            listOf(GpuKind.NVIDIA, GpuKind.APPLE, GpuKind.OTHER, GpuKind.NONE).map(DetectAnalytics::hardwareOf),
        )
    }
}
