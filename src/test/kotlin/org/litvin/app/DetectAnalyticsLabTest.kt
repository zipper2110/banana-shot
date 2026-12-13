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
/** A197: the lab part of DetectAnalyticsTest (lab files only; the release tree has no such file). */
class DetectAnalyticsLabTest {
    private val analytics = RecordingAnalytics()
    private var clock = 0L
    private val listener = DetectAnalytics(analytics, { Hardware.GPU }, { clock })
    private val dir = createTempDirectory("detect-analytics").toFile()
    private val project = File(dir, "project")

    private fun running(startedAtMs: Long = 1_000, videoSeconds: Double? = 5_400.0) =
        DetectState.Running(project, startedAtMs = startedAtMs, videoSeconds = videoSeconds)

    private fun result(json: String) = File(dir, "result.json").apply { writeText(json) }

    @Test
    fun `the watchdog text of the runner starts with the text that gives the no-message reason`() {
        val source = File("src/main/kotlin/org/litvin/autodetect/DetectRunner.kt").readText()
        assertTrue("\"${DetectAnalytics.NO_MESSAGE_TEXT} from it" in source, "DetectRunner changed its watchdog text")
    }

}
