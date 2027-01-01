package org.litvin.analytics

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnabledAnalyticsTest {
    private val mapper = ObjectMapper()
    private val clock = FakeClock()
    private val executor = EnabledAnalytics.newDaemonExecutor()
    private val transport = RecordingTransport()
    private val sessions = mutableListOf<EnabledAnalytics>()
    private val counted = java.util.Collections.synchronizedList(mutableListOf<AnalyticsPreferences.UserPeriods>())
    /** B-103: the milestones that the fake device count gives, and the accepted milestones. */
    private var dayMilestones: List<Int> = emptyList()
    private val countedDays = java.util.Collections.synchronizedList(mutableListOf<AnalyticsPreferences.ActiveDay>())
    private val acceptedDays = java.util.Collections.synchronizedList(mutableListOf<Int>())

    @AfterTest
    fun tearDown() {
        sessions.forEach { it.close() }
        executor.shutdownNow()
    }

    @Test
    fun `sends the first summary at session start with the session bucket`() {
        start()
        val first = transport.next()
        assertEquals(contractFieldNames() + "attributes", first.fieldNames().asSequence().toSet())
        assertEquals(5, first["schema_version"].intValue())
        assertEquals(4, first["notice_version"].intValue())
        assertEquals("extended", first["level"].textValue())
        assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(first["session_id"].textValue()))
        assertEquals("1.2.3", first["app_version"].textValue())
        assertEquals("windows", first["os_family"].textValue())
        assertEquals(0, first["snapshot"].intValue())
        assertFalse(first["final"].booleanValue())
        assertEquals(0, first["duration_s"].intValue())
        assertEquals(0, first["active_s"].intValue())
        assertEquals(mapOf("session_n_1" to 1), counters(first))
    }

    @Test
    fun `counts an unclean exit of the previous session and uses the session bucket`() {
        start(AnalyticsPreferences.SessionStart(number = 7, crash = AnalyticsCrash(AnalyticsCrash.Kind.UNKNOWN, null, emptySet())))
        assertEquals(
            mapOf("session_n_6_20" to 1, "unclean_exit" to 1, "crash_unknown" to 1, "crash_at_idle" to 1),
            counters(transport.next()),
        )
    }

    @Test
    fun `counts the crash type, the library, and each activity of the previous session on the essential level`() {
        val crash = AnalyticsCrash(
            AnalyticsCrash.Kind.NATIVE,
            AnalyticsCrash.Library.COREVIDEO,
            setOf(AnalyticsCrash.Activity.SLEEP_WAKE, AnalyticsCrash.Activity.PLAYBACK),
        )
        start(AnalyticsPreferences.SessionStart(number = 1, crash = crash), level = AnalyticsLevel.ESSENTIAL)
        assertEquals(
            mapOf(
                "session_n_1" to 1, "unclean_exit" to 1, "crash_native" to 1, "crash_lib_corevideo" to 1,
                "crash_at_playback" to 1, "crash_at_sleep_wake" to 1,
            ),
            counters(transport.next()),
        )
    }

    @Test
    fun `an idle app does not send, also when duration_s changes`() {
        val session = start()
        transport.next()
        clock.advance(Duration.ofMinutes(10))
        session.sendIfChanged()
        assertNoSend()
    }

    @Test
    fun `sends after a counter change with the next snapshot and only once`() {
        val session = start()
        transport.next()
        clock.advance(Duration.ofSeconds(42))
        session.record(AnalyticsEvent.PointAdded)
        session.record(AnalyticsEvent.PointAdded)
        session.sendIfChanged()
        val second = transport.next()
        assertEquals(1, second["snapshot"].intValue())
        assertEquals(42, second["duration_s"].intValue())
        assertEquals(2, counters(second)["point_added"])
        session.sendIfChanged()
        assertNoSend()
    }

    @Test
    fun `active time and tab time count only while the window is active`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.POINTS, byUser = false))
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(90))
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.STATS, byUser = true))
        clock.advance(Duration.ofSeconds(30))
        session.record(AnalyticsEvent.WindowActive(false))
        clock.advance(Duration.ofSeconds(600))
        session.sendIfChanged()
        val summary = transport.next()
        assertEquals(120, summary["active_s"].intValue())
        assertEquals(720, summary["duration_s"].intValue())
        assertEquals(mapOf("session_n_1" to 1, "tab_s_points" to 90, "tab_s_stats" to 30, "tab_stats" to 1), counters(summary))

        clock.advance(Duration.ofSeconds(600))
        session.sendIfChanged()
        assertNoSend()
    }

    @Test
    fun `the time while nobody uses the app counts only in the session length, and an idle app does not send`() {
        val attended = FakeClock()
        val session = start(activeClock = attended)
        transport.next()
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.POINTS, byUser = false))
        session.record(AnalyticsEvent.WindowActive(true))
        session.record(AnalyticsEvent.DetectWizardStep(AnalyticsEvent.DetectStep.RANGE))
        clock.advance(Duration.ofSeconds(600))
        attended.advance(Duration.ofSeconds(120))
        session.sendIfChanged()
        val summary = transport.next()
        assertEquals(600, summary["duration_s"].intValue())
        assertEquals(120, summary["active_s"].intValue())
        assertEquals(120, counters(summary)["tab_s_points"])
        assertEquals(120, counters(summary)["detect_wiz_s_range"])

        // The window stays the active window, but nobody uses the app
        clock.advance(Duration.ofSeconds(3_600))
        session.sendIfChanged()
        assertNoSend()
    }

    @Test
    fun `adds the time of the current tab before each send`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.EXPORT, byUser = false))
        clock.advance(Duration.ofSeconds(5))
        session.sendIfChanged()
        assertEquals(5, counters(transport.next())["tab_s_export"])
        clock.advance(Duration.ofSeconds(5))
        session.sendIfChanged()
        assertEquals(10, counters(transport.next())["tab_s_export"])
    }

    @Test
    fun `counts only sidebar clicks as tab opens and never the Test tab`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.PROJECTS, byUser = false))
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.POINTS, byUser = true))
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.POINTS, byUser = true))
        session.record(AnalyticsEvent.TabShown(null, byUser = true))
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(3))
        session.sendIfChanged()
        assertEquals(mapOf("session_n_1" to 1, "tab_points" to 2), counters(transport.next()))
    }

    @Test
    fun `changes each feature event into its counter`() {
        val session = start()
        transport.next()
        val events = mapOf(
            AnalyticsEvent.UncaughtError to "uncaught_error",
            AnalyticsEvent.HelpOpened to "help_opened",
            AnalyticsEvent.ProjectCreated to "project_created",
            AnalyticsEvent.ProjectOpened to "project_opened",
            AnalyticsEvent.VideoOpenFailed to "video_open_failed",
            AnalyticsEvent.PointAdded to "point_added",
            AnalyticsEvent.PointDeleted to "point_deleted",
            AnalyticsEvent.PointFavorited to "point_favorited",
            AnalyticsEvent.CommentAdded to "comment_added",
            AnalyticsEvent.ScoreRecorded to "score_recorded",
            AnalyticsEvent.ColorChanged to "color_changed",
            AnalyticsEvent.CropRotateChanged to "crop_rotate_changed",
        )
        events.keys.forEach(session::record)
        session.sendIfChanged()
        assertEquals(events.values.associateWith { 1 } + ("session_n_1" to 1), counters(transport.next()))
    }

    @Test
    fun `changes export events into counters by encoder`() {
        val session = start()
        transport.next()
        val options = setOf(AnalyticsEvent.ExportOption.SCOREBOARD, AnalyticsEvent.ExportOption.IDLE_TRIM)
        session.record(AnalyticsEvent.ExportStarted(AnalyticsEvent.Encoder.NVENC, options, AnalyticsEvent.Resolution.P1080))
        session.record(AnalyticsEvent.ExportStarted(AnalyticsEvent.Encoder.NVENC, emptySet(), AnalyticsEvent.Resolution.OTHER))
        val nvenc = AnalyticsEvent.Encoder.NVENC
        session.record(AnalyticsEvent.ExportFinished(nvenc, AnalyticsEvent.ExportOutcome.Completed(runMs = 1_500, videoS = 60)))
        session.record(AnalyticsEvent.ExportFinished(nvenc, AnalyticsEvent.ExportOutcome.Completed(runMs = 1_600, videoS = 30)))
        session.record(AnalyticsEvent.ExportFinished(AnalyticsEvent.Encoder.QSV, AnalyticsEvent.ExportOutcome.Failed(AnalyticsEvent.FailReason.FFMPEG_EXIT, AnalyticsEvent.ExportErrorKind.DISK)))
        session.record(AnalyticsEvent.ExportFinished(AnalyticsEvent.Encoder.AMF, AnalyticsEvent.ExportOutcome.Cancelled))
        session.record(AnalyticsEvent.ExportFinished(AnalyticsEvent.Encoder.SOFTWARE, AnalyticsEvent.ExportOutcome.Interrupted))
        session.sendIfChanged()
        assertEquals(
            mapOf(
                "session_n_1" to 1,
                "export_started_nvenc" to 2, "export_opt_scoreboard" to 1, "export_opt_idle_trim" to 1,
                "export_res_1080" to 1, "export_res_other" to 1,
                "export_completed_nvenc" to 2, "export_run_s_nvenc" to 3, "export_video_s_nvenc" to 90,
                "export_failed_qsv" to 1, "export_fail_ffmpeg_exit" to 1, "export_err_disk" to 1,
                "export_cancelled_amf" to 1, "export_interrupted_software" to 1,
            ),
            counters(transport.next()),
        )
    }

    @Test
    fun `changes detection events into counters with no hardware class (A196, the author 2026-12-18)`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.DetectStarted(AnalyticsEvent.DetectLength.M90_150))
        session.record(AnalyticsEvent.DetectStarted(AnalyticsEvent.DetectLength.M90_150))
        session.record(AnalyticsEvent.DetectStarted(null))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Completed(runMs = 600_000, videoS = 6_000, rallies = 120)))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Completed(runMs = 1_500, videoS = 30, rallies = 0)))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Completed(runMs = 0, videoS = 0, rallies = null)))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Failed(AnalyticsEvent.DetectFailReason.NO_MESSAGE,
            AnalyticsEvent.DetectErrorKind.OTHER, AnalyticsEvent.DetectErrorStep.IMAGE)))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Cancelled))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Interrupted))
        session.sendIfChanged()
        assertEquals(
            mapOf(
                "session_n_1" to 1,
                "detect_err_other" to 1, "detect_err_at_image" to 1,
                "detect_started" to 3, "detect_len_90_150m" to 2,
                "detect_completed" to 3, "detect_run_s" to 601, "detect_video_s" to 6_030,
                "detect_rallies" to 120, "detect_found_none" to 1,
                "detect_failed" to 1, "detect_fail_no_message" to 1,
                "detect_cancelled" to 1, "detect_interrupted" to 1,
            ),
            counters(transport.next()),
        )
    }

    @Test
    fun `detection steps count the wizard steps that show, their time, Back, and the leaves`() {
        val session = start()
        transport.next()
        fun step(step: AnalyticsEvent.DetectStep?, left: Boolean = false) = session.record(AnalyticsEvent.DetectWizardStep(step, left))
        session.record(AnalyticsEvent.WindowActive(true))
        step(AnalyticsEvent.DetectStep.RANGE)
        clock.advance(Duration.ofSeconds(20))
        session.record(AnalyticsEvent.DetectWizardBack(AnalyticsEvent.DetectStep.RANGE))
        step(AnalyticsEvent.DetectStep.PLAYERS)
        clock.advance(Duration.ofSeconds(10))
        // Another tab leaves the step; its time is not step time
        step(null, left = true)
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.STATS, byUser = true))
        clock.advance(Duration.ofSeconds(5))
        // A return opens the step again
        session.record(AnalyticsEvent.TabShown(null, byUser = true))
        step(AnalyticsEvent.DetectStep.PLAYERS)
        clock.advance(Duration.ofSeconds(5))
        step(AnalyticsEvent.DetectStep.RESULT)
        session.record(AnalyticsEvent.DetectResultAction(AnalyticsEvent.DetectResultChoice.AGAIN))
        step(AnalyticsEvent.DetectStep.RANGE)
        // The same step again is not a new open
        step(AnalyticsEvent.DetectStep.RANGE)
        step(AnalyticsEvent.DetectStep.RESULT)
        // The author (2026-12-18): an app close counts as "left the wizard"
        session.beginFinalSend()
        session.close()
        assertEquals(
            mapOf(
                "session_n_1" to 1, "tab_stats" to 1, "tab_s_stats" to 5,
                "detect_wiz_in_range" to 2, "detect_wiz_s_range" to 20, "detect_wiz_back_range" to 1,
                "detect_wiz_in_setup" to 2, "detect_wiz_s_setup" to 15, "detect_wiz_out_setup" to 1,
                "detect_wiz_in_result" to 2, "detect_res_again" to 1, "detect_wiz_out_result" to 1, "detect_res_left" to 1,
            ),
            counters(transport.next()),
        )
    }

    @Test
    fun `detection steps count the review opens, actions, leaves, and the active minutes of a finished review`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        session.record(AnalyticsEvent.DetectWizardStep(AnalyticsEvent.DetectStep.RESULT))
        session.record(AnalyticsEvent.DetectResultAction(AnalyticsEvent.DetectResultChoice.REVIEW))
        // The review shows: no wizard step shows, and the Result page is not left
        session.record(AnalyticsEvent.DetectWizardStep(null))
        session.record(AnalyticsEvent.DetectReviewShown(true))
        repeat(3) { session.record(AnalyticsEvent.DetectReviewAction(AnalyticsEvent.DetectReviewAct.ACCEPT)) }
        session.record(AnalyticsEvent.DetectReviewAction(AnalyticsEvent.DetectReviewAct.RESTORED_RULE))
        session.record(AnalyticsEvent.DetectReviewWarning(AnalyticsEvent.DetectReviewWarn.SIDE))
        session.record(AnalyticsEvent.DetectReviewServer(answered = false))
        // Another tab closes the review after 30 % of the points
        session.record(AnalyticsEvent.DetectReviewLeft(30.0))
        session.record(AnalyticsEvent.DetectReviewShown(false))
        session.record(AnalyticsEvent.DetectWizardStep(null, left = true))
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.POINTS, byUser = true))
        // The return opens the review again; it finishes with 6 active minutes in all opens (the review counts them)
        session.record(AnalyticsEvent.TabShown(null, byUser = true))
        session.record(AnalyticsEvent.DetectReviewShown(true))
        session.record(AnalyticsEvent.DetectReviewDone(AnalyticsEvent.Sport.TENNIS, doubles = false, 100.0, null, 0.0, 0.0, 0.0, activeSeconds = 360))
        // A finished review with no time (an older review record) has no minutes key
        session.record(AnalyticsEvent.DetectReviewDone(AnalyticsEvent.Sport.TENNIS, doubles = false, 100.0, null, 0.0, 0.0, 0.0))
        session.record(AnalyticsEvent.DetectReviewShown(false))
        // No detected point: no share
        session.record(AnalyticsEvent.DetectReviewLeft(null))
        session.sendIfChanged()
        val steps = counters(transport.next()).filterKeys {
            it.startsWith("detect_res_") || it.startsWith("detect_wiz_") || it.startsWith("detect_rev_") && !it.startsWith("detect_rev_done") &&
                !it.startsWith("detect_rev_kept") && !it.startsWith("detect_rev_back") && !it.startsWith("detect_rev_added") &&
                !it.startsWith("detect_rev_bounds")
        }
        assertEquals(
            mapOf(
                "detect_wiz_in_result" to 1, "detect_res_review" to 1, "detect_rev_opened" to 2,
                "detect_rev_act_accept" to 3, "detect_rev_act_restored_rule" to 1, "detect_rev_warn_side" to 1,
                "detect_rev_server_skipped" to 1, "detect_rev_min_5_15" to 1, "detect_rev_left_25_50" to 1,
            ),
            steps,
        )
    }

    @Test
    fun `detection steps count the facts of a completed run as sums and ranges`() {
        val session = start()
        transport.next()
        val facts = AnalyticsEvent.DetectRunFacts(
            passSeconds = mapOf(AnalyticsEvent.DetectPass.IMAGE to 1200.0, AnalyticsEvent.DetectPass.SERVE to 300.0, AnalyticsEvent.DetectPass.AUDIO to 0.0),
            rows = 100, courtRows = 80, courtFound = 20, sureRows = 100,
            warnings = setOf(AnalyticsEvent.DetectRunWarning.NO_SOUND, AnalyticsEvent.DetectRunWarning.FEW_COURTS),
            formatMismatch = true, resumed = true, files = 2,
        )
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Completed(600_000, 7_200, 100, facts)))
        // No court counts, no row, and no video length: no range key
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Completed(1_000, 0, 0, AnalyticsEvent.DetectRunFacts())))
        session.sendIfChanged()
        assertEquals(
            mapOf(
                "session_n_1" to 1, "detect_completed" to 2, "detect_run_s" to 601, "detect_video_s" to 7_200,
                "detect_rallies" to 100, "detect_found_none" to 1,
                "detect_stage_s_image" to 1200, "detect_stage_s_serve" to 300,
                "detect_resumed" to 1, "detect_parts_multi" to 1, "detect_format_mismatch" to 1,
                "detect_warn_no_sound" to 1, "detect_warn_few_courts" to 1,
                "detect_court_25_50" to 1, "detect_sure_100" to 1, "detect_rows_h_40_60" to 1,
            ),
            counters(transport.next()),
        )
    }

    @Test
    fun `the essential level sends no detection step key`() {
        val session = start(level = AnalyticsLevel.ESSENTIAL)
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        session.record(AnalyticsEvent.DetectWizardStep(AnalyticsEvent.DetectStep.RANGE))
        clock.advance(Duration.ofSeconds(20))
        session.record(AnalyticsEvent.DetectRunCheck(AnalyticsEvent.DetectCheckLevel.BAD))
        session.record(AnalyticsEvent.DetectReviewAction(AnalyticsEvent.DetectReviewAct.ACCEPT))
        session.record(
            AnalyticsEvent.DetectFinished(
                AnalyticsEvent.DetectOutcome.Completed(600_000, 7_200, 100, AnalyticsEvent.DetectRunFacts(rows = 10, resumed = true)),
            ),
        )
        session.sendIfChanged()
        assertEquals(mapOf("session_n_1" to 1, "detect_completed" to 1), counters(transport.next()))
    }

    @Test
    fun `the detection step ranges put a lower limit into its range, and 0 and 100 are exact`() {
        assertEquals(listOf("0", "0_10", "0_10", "10_25", "25_50", "50_75", "75_100", "75_100", "100"),
            listOf(0.0, 0.1, 9.99, 10.0, 25.0, 50.0, 75.0, 99.9, 100.0).map(AnalyticsSchema::stepShare))
        assertEquals(null, AnalyticsSchema.rowsPerHour(10, 0))
        assertEquals(listOf("lt20", "20_40", "80p"), listOf(19, 20, 80).map { AnalyticsSchema.rowsPerHour(it, 3600) })
        assertEquals(listOf("lt5", "5_15", "15_30", "30_60", "60p"), listOf(4.9, 5.0, 15.0, 30.0, 60.0).map(AnalyticsSchema::reviewMinutes))
    }

    @Test
    fun `the detection length ranges put an upper limit into the range below it`() {
        assertEquals(null, AnalyticsEvent.DetectLength.ofSeconds(null))
        assertEquals(null, AnalyticsEvent.DetectLength.ofSeconds(-1.0))
        assertEquals(AnalyticsEvent.DetectLength.LT15M, AnalyticsEvent.DetectLength.ofSeconds(0.0))
        assertEquals(AnalyticsEvent.DetectLength.M15_45, AnalyticsEvent.DetectLength.ofSeconds(900.0))
        assertEquals(AnalyticsEvent.DetectLength.M45_90, AnalyticsEvent.DetectLength.ofSeconds(5_399.0))
        assertEquals(AnalyticsEvent.DetectLength.M90_150, AnalyticsEvent.DetectLength.ofSeconds(5_400.0))
        assertEquals(AnalyticsEvent.DetectLength.M150P, AnalyticsEvent.DetectLength.ofSeconds(9_000.0))
        assertEquals(AnalyticsEvent.DetectLength.M150P, AnalyticsEvent.DetectLength.ofSeconds(40_000.0))
    }

    @Test
    fun `the essential level sends only the essential keys, the session length, and the active time`() {
        val session = start(AnalyticsPreferences.SessionStart(number = 3, crash = AnalyticsCrash(AnalyticsCrash.Kind.UNKNOWN, null, emptySet())), level = AnalyticsLevel.ESSENTIAL)
        val first = transport.next()
        assertEquals("essential", first["level"].textValue())
        assertEquals(mapOf("session_n_2_5" to 1, "unclean_exit" to 1, "crash_unknown" to 1, "crash_at_idle" to 1), counters(first))

        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.POINTS, byUser = true))
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(30))
        session.record(AnalyticsEvent.PointAdded)
        session.record(AnalyticsEvent.ExportStarted(AnalyticsEvent.Encoder.NVENC, emptySet(), AnalyticsEvent.Resolution.P1080))
        session.record(AnalyticsEvent.ExportFinished(AnalyticsEvent.Encoder.NVENC, AnalyticsEvent.ExportOutcome.Completed(1_000, 60)))
        session.record(AnalyticsEvent.UncaughtError)
        // A196: the essential level counts the detection runs started, completed and failed, and nothing more of them
        session.record(AnalyticsEvent.DetectStarted(AnalyticsEvent.DetectLength.M90_150))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Completed(600_000, 6_000, 120)))
        session.record(AnalyticsEvent.DetectStarted(null))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Failed(AnalyticsEvent.DetectFailReason.SCRIPT)))
        session.record(AnalyticsEvent.DetectStarted(null))
        session.record(AnalyticsEvent.DetectFinished(AnalyticsEvent.DetectOutcome.Cancelled))
        session.sendIfChanged()

        val summary = transport.next()
        assertEquals(30, summary["active_s"].intValue())
        assertEquals(
            mapOf(
                "session_n_2_5" to 1, "unclean_exit" to 1, "crash_unknown" to 1, "crash_at_idle" to 1, "uncaught_error" to 1,
                "detect_started" to 3, "detect_completed" to 1, "detect_failed" to 1,
            ),
            counters(summary),
        )
    }

    @Test
    fun `a finished review sends its accuracy buckets on the essential level, and a missing value sends no key`() {
        // The extended level is off: the essential level sends the review keys
        run {
            val session = start(level = AnalyticsLevel.ESSENTIAL)
            transport.next()
            session.record(AnalyticsEvent.DetectReviewDone(AnalyticsEvent.Sport.PADEL, doubles = true, 92.5, 80.0, 0.0, 3.0, 100.0 / 3))
            session.record(AnalyticsEvent.DetectReviewDone(AnalyticsEvent.Sport.TENNIS, doubles = false, 100.0, null, 0.5, 0.0, 0.0))
            session.sendIfChanged()
            val review = counters(transport.next()).filterKeys { it.startsWith("detect_rev_") }
            assertEquals(
                mapOf(
                    "detect_rev_done_padel_doubles" to 1, "detect_rev_kept_92_94" to 1, "detect_rev_serve_80_82" to 1,
                    "detect_rev_back_0" to 1, "detect_rev_added_3_5" to 1, "detect_rev_bounds_30p" to 1,
                    "detect_rev_done_tennis_singles" to 1, "detect_rev_kept_100" to 1, "detect_rev_back_0_1" to 1,
                    "detect_rev_added_0" to 1, "detect_rev_bounds_0" to 1,
                ),
                review,
            )
        }
    }

    @Test
    fun `a change to the essential level deletes the extended counters and causes a send`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.STATS, byUser = true))
        session.record(AnalyticsEvent.PointAdded)
        session.record(AnalyticsEvent.UncaughtError)
        clock.advance(Duration.ofSeconds(10))
        session.sendIfChanged()
        transport.next()

        session.setLevel(AnalyticsLevel.ESSENTIAL)
        clock.advance(Duration.ofSeconds(10))
        session.record(AnalyticsEvent.PointAdded)
        session.sendIfChanged()

        val summary = transport.next()
        assertEquals("essential", summary["level"].textValue())
        assertEquals(20, summary["active_s"].intValue())
        assertEquals(mapOf("session_n_1" to 1, "uncaught_error" to 1), counters(summary))
    }

    @Test
    fun `a change to the extended level counts from the change and causes a send`() {
        val session = start(level = AnalyticsLevel.ESSENTIAL)
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        session.record(AnalyticsEvent.TabShown(AnalyticsEvent.Tab.STATS, byUser = false))
        session.record(AnalyticsEvent.PointAdded)
        clock.advance(Duration.ofSeconds(10))

        session.setLevel(AnalyticsLevel.EXTENDED)
        session.sendIfChanged()
        val changed = transport.next()
        assertEquals("extended", changed["level"].textValue())
        assertEquals(mapOf("session_n_1" to 1), counters(changed))

        clock.advance(Duration.ofSeconds(5))
        session.record(AnalyticsEvent.PointAdded)
        session.sendIfChanged()
        assertEquals(mapOf("session_n_1" to 1, "point_added" to 1, "tab_s_stats" to 5), counters(transport.next()))
    }

    @Test
    fun `an extended summary has the settings and the sports of the session`() {
        val session = start()
        assertEquals(mapOf("os_language" to "es", "sport" to emptyList<String>()), attributes(transport.next()))

        session.record(AnalyticsEvent.Settings(AnalyticsEvent.Theme.MID, AnalyticsEvent.Accent.CUSTOM, AnalyticsEvent.Language.EN))
        session.record(AnalyticsEvent.SportUsed(AnalyticsEvent.Sport.PADEL))
        session.record(AnalyticsEvent.SportUsed(AnalyticsEvent.Sport.TENNIS))
        session.record(AnalyticsEvent.SportUsed(AnalyticsEvent.Sport.PADEL))
        session.sendIfChanged()
        assertEquals(
            mapOf("theme" to "mid", "accent" to "custom", "language" to "en", "os_language" to "es", "sport" to listOf("tennis", "padel")),
            attributes(transport.next()),
        )
        // The same sport again is no change.
        session.record(AnalyticsEvent.SportUsed(AnalyticsEvent.Sport.TENNIS))
        session.sendIfChanged()
        assertNoSend()
    }

    @Test
    fun `a change of a setting causes a send with the new value`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.Settings(AnalyticsEvent.Theme.DARK, AnalyticsEvent.Accent.DEFAULT, AnalyticsEvent.Language.EN))
        session.sendIfChanged()
        assertEquals("dark", attributes(transport.next())["theme"])

        session.record(AnalyticsEvent.Settings(AnalyticsEvent.Theme.LIGHT, AnalyticsEvent.Accent.DEFAULT, AnalyticsEvent.Language.EN))
        session.sendIfChanged()
        assertEquals("light", attributes(transport.next())["theme"])
    }

    @Test
    fun `the essential level sends only the language attributes and does not keep the sports`() {
        val session = start(level = AnalyticsLevel.ESSENTIAL)
        assertEquals(mapOf("os_language" to "es"), attributes(transport.next()))
        session.record(AnalyticsEvent.Settings(AnalyticsEvent.Theme.LIGHT, AnalyticsEvent.Accent.CUSTOM, AnalyticsEvent.Language.EN))
        session.record(AnalyticsEvent.SportUsed(AnalyticsEvent.Sport.PADEL))
        session.sendIfChanged()
        assertEquals(mapOf("language" to "en", "os_language" to "es"), attributes(transport.next()))
        session.record(AnalyticsEvent.Settings(AnalyticsEvent.Theme.DARK, AnalyticsEvent.Accent.DEFAULT, AnalyticsEvent.Language.EN))
        session.sendIfChanged()
        assertNoSend()

        // The settings are the current values. The sports count only from the change to extended, as the counters.
        session.setLevel(AnalyticsLevel.EXTENDED)
        session.sendIfChanged()
        assertEquals(
            mapOf("theme" to "dark", "accent" to "default", "language" to "en", "os_language" to "es", "sport" to emptyList<String>()),
            attributes(transport.next()),
        )

        // A change to essential removes the other attributes and keeps the two language attributes.
        session.record(AnalyticsEvent.SportUsed(AnalyticsEvent.Sport.PADEL))
        session.setLevel(AnalyticsLevel.ESSENTIAL)
        session.sendIfChanged()
        assertEquals(mapOf("language" to "en", "os_language" to "es"), attributes(transport.next()))
        session.setLevel(AnalyticsLevel.EXTENDED)
        session.sendIfChanged()
        assertEquals(emptyList<String>(), attributes(transport.next())["sport"])
    }

    @Test
    fun `clamps duration_s and active_s to 7 days`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofDays(8))
        session.sendIfChanged()
        val summary = transport.next()
        assertEquals(604_800, summary["duration_s"].intValue())
        assertEquals(604_800, summary["active_s"].intValue())
    }

    @Test
    fun `the final summary has final true and close waits for it`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.HelpOpened)
        session.beginFinalSend()
        session.close()
        val last = transport.next()
        assertTrue(last["final"].booleanValue())
        assertEquals(1, last["snapshot"].intValue())
        assertEquals(1, counters(last)["help_opened"])
    }

    @Test
    fun `close waits for the final send only until the limit`() {
        val release = CountDownLatch(1)
        val session = start(finalSendLimit = Duration.ofMillis(200))
        transport.next()
        transport.block = release
        session.beginFinalSend()
        val started = System.nanoTime()
        session.close()
        val waitedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        release.countDown()
        assertTrue(waitedMs in 150..2_000, "close waited $waitedMs ms")
    }

    @Test
    fun `close without the final send sends nothing and later events are ignored`() {
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.PointAdded)
        session.close()
        session.beginFinalSend()
        session.record(AnalyticsEvent.PointAdded)
        session.sendIfChanged()
        assertNull(transport.bodies.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `a 410 response stops all sends of the session`() {
        transport.status = 410
        val session = start()
        transport.next()
        session.record(AnalyticsEvent.PointAdded)
        session.sendIfChanged()
        session.beginFinalSend()
        assertNoSend()
    }

    @Test
    fun `a failed send does not stop the next send`() {
        transport.failure = IOException("no network")
        val session = start()
        executor.submit {}.get(2, TimeUnit.SECONDS)
        assertNull(transport.bodies.poll())
        transport.failure = null
        session.record(AnalyticsEvent.PointAdded)
        session.sendIfChanged()
        assertEquals(1, transport.next()["snapshot"].intValue())
    }

    @Test
    fun `one minute of active time sends the marks of the user count at once, and only once`() {
        val session = start(AnalyticsPreferences.SessionStart(3, userPeriods = PERIODS), level = AnalyticsLevel.ESSENTIAL)
        assertEquals(mapOf("session_n_2_5" to 1), counters(transport.next()))
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(59))
        session.countUser()
        assertNoSend()

        clock.advance(Duration.ofSeconds(1))
        session.countUser()
        assertEquals(mapOf("session_n_2_5" to 1, "user_week" to 1, "user_month" to 1), counters(transport.next()))
        clock.advance(Duration.ofSeconds(60))
        session.countUser()
        assertNoSend()
        assertEquals(listOf(PERIODS), counted)

        // The next summary replaces the row, so it keeps the marks
        session.sendIfChanged()
        assertEquals(1, counters(transport.next())["user_month"])
        assertNoSend()
        assertEquals(listOf(PERIODS), counted)
    }

    @Test
    fun `a counted month sends only the mark of the week`() {
        val session = start(AnalyticsPreferences.SessionStart(3, userPeriods = PERIODS.copy(month = null)))
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(60))
        session.countUser()
        val marks = counters(transport.next())
        assertEquals(1, marks["user_week"])
        assertFalse("user_month" in marks)
    }

    @Test
    fun `the user counts only after the server accepts the marks`() {
        val session = start(AnalyticsPreferences.SessionStart(3, userPeriods = PERIODS))
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(60))
        transport.failure = IOException("no network")
        session.countUser()
        assertNoSend()
        transport.failure = null
        transport.status = 429
        clock.advance(Duration.ofSeconds(60))
        session.sendIfChanged()
        assertEquals(1, counters(transport.next())["user_week"])
        assertNoSend()
        assertEquals(emptyList(), counted)

        transport.status = 204
        clock.advance(Duration.ofSeconds(60))
        session.sendIfChanged()
        assertEquals(1, counters(transport.next())["user_week"])
        assertNoSend()
        assertEquals(listOf(PERIODS), counted)
    }

    @Test
    fun `the final summary has the marks when the check did not run after the minute`() {
        val session = start(AnalyticsPreferences.SessionStart(3, userPeriods = PERIODS))
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(61))
        session.beginFinalSend()
        session.close()
        assertEquals(1, counters(transport.next())["user_week"])
        assertEquals(listOf(PERIODS), counted)
    }

    @Test
    fun `B-103 one minute of active time counts the day once and sends its milestones with the user marks`() {
        dayMilestones = listOf(2, 4)
        val session = start(AnalyticsPreferences.SessionStart(3, userPeriods = PERIODS.copy(week = null), activeDay = DAY), level = AnalyticsLevel.ESSENTIAL)
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(59))
        session.countUser()
        assertNoSend()
        assertEquals(emptyList(), countedDays)                               // a short session does not count the day

        clock.advance(Duration.ofSeconds(1))
        session.countUser()
        assertEquals(
            mapOf("session_n_2_5" to 1, "user_month" to 1, "user_month_d2" to 1, "user_month_d4" to 1),
            counters(transport.next()),
        )
        clock.advance(Duration.ofSeconds(60))
        session.countUser()
        session.sendIfChanged()
        assertEquals(1, counters(transport.next())["user_month_d4"])        // the next summary keeps the marks
        assertNoSend()
        assertEquals(listOf(DAY), countedDays)
        assertEquals(listOf(4), acceptedDays)
    }

    @Test
    fun `B-103 a counted day with no milestone sends nothing at once, and a refused send keeps the milestone`() {
        val quiet = start(AnalyticsPreferences.SessionStart(3, activeDay = DAY))
        transport.next()
        quiet.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(60))
        quiet.countUser()
        assertNoSend()
        assertEquals(listOf(DAY), countedDays)

        dayMilestones = listOf(8)
        val session = start(AnalyticsPreferences.SessionStart(4, activeDay = DAY))
        transport.next()
        session.record(AnalyticsEvent.WindowActive(true))
        clock.advance(Duration.ofSeconds(60))
        transport.status = 429
        session.countUser()
        assertEquals(1, counters(transport.next())["user_month_d8"])
        assertNoSend()
        assertEquals(emptyList(), acceptedDays)
        transport.status = 204
        clock.advance(Duration.ofSeconds(60))
        session.sendIfChanged()
        assertEquals(1, counters(transport.next())["user_month_d8"])
        assertNoSend()
        assertEquals(listOf(8), acceptedDays)
    }

    @Test
    fun `sends on a daemon thread`() {
        start()
        transport.next()
        assertEquals(true, transport.daemon)
    }

    @Test
    fun `the production executor runs the timer on a daemon thread`() {
        val daemon = LinkedBlockingQueue<Boolean>()
        val production = EnabledAnalytics.newDaemonExecutor()
        try {
            production.submit { daemon.put(Thread.currentThread().isDaemon) }
            assertEquals(true, daemon.poll(2, TimeUnit.SECONDS))
        } finally {
            production.shutdownNow()
        }
    }

    private fun start(
        sessionStart: AnalyticsPreferences.SessionStart = AnalyticsPreferences.SessionStart(1),
        finalSendLimit: Duration = Duration.ofSeconds(2),
        level: AnalyticsLevel = AnalyticsLevel.EXTENDED,
        activeClock: AnalyticsClock = clock,
    ): EnabledAnalytics = EnabledAnalytics(
        transport, "1.2.3", "windows", AnalyticsEvent.Language.ofCode("es"), sessionStart, level, clock, activeClock, executor,
        sendInterval = Duration.ofDays(1), finalSendLimit = finalSendLimit,
        onUserCounted = { counted += it },
        onActiveDay = { countedDays += it; dayMilestones },
        onDayMarksAccepted = { _, milestone -> acceptedDays += milestone },
    ).also { sessions += it }

    /** Waits until the analytics thread has done all queued work, then checks that nothing was sent. */
    private fun assertNoSend() {
        executor.submit {}.get(2, TimeUnit.SECONDS)
        assertNull(transport.bodies.poll(), "no send expected")
    }

    private fun RecordingTransport.next(): JsonNode =
        mapper.readTree(bodies.poll(2, TimeUnit.SECONDS) ?: error("no send"))

    private fun counters(summary: JsonNode): Map<String, Int> =
        summary["counters"].fields().asSequence().associate { (key, value) -> key to value.intValue() }

    private fun attributes(summary: JsonNode): Map<String, Any> =
        summary["attributes"].fields().asSequence().associate { (key, value) ->
            key to if (value.isArray) value.map { it.textValue() } else value.textValue()
        }

    private fun contractFieldNames(): Set<String> =
        mapper.readTree(Path("analytics-contract/v1/smoke-summary.json").readText()).fieldNames().asSequence().toSet()

    private companion object {
        val PERIODS = AnalyticsPreferences.UserPeriods(week = "2026-12-21", month = "2026-12")
        val DAY = AnalyticsPreferences.ActiveDay(month = "2026-12", date = "2026-12-28")
    }

    private class FakeClock : AnalyticsClock {
        private var now = 1_000_000_000L
        @Synchronized override fun nanoTime(): Long = now
        @Synchronized fun advance(duration: Duration) { now += duration.toNanos() }
    }

    private class RecordingTransport : AnalyticsTransport {
        val bodies = LinkedBlockingQueue<String>()
        @Volatile var status = 204
        @Volatile var failure: IOException? = null
        @Volatile var block: CountDownLatch? = null
        @Volatile var daemon: Boolean? = null

        override fun post(body: String): Int {
            daemon = Thread.currentThread().isDaemon
            block?.await()
            failure?.let { throw it }
            bodies.put(body)
            return status
        }
    }
}
