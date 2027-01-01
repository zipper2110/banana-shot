package org.litvin.analytics

import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * One analytics session (`docs/analytics/design.md`, "Session", "Levels", and "When the app sends").
 *
 * - The session counts only the keys of its [AnalyticsLevel]. A change to [AnalyticsLevel.ESSENTIAL] deletes the
 *   other counters. The next summary then replaces the extended counters on the server.
 * - The active time comes from [activeClock], which stops while nobody uses the app. It counts only while the window is
 *   the active window. The session length comes from [clock].
 * - The constructor sends the first summary. Then the timer sends a summary every [sendInterval], but only if a
 *   counter or `active_s` changed. Thus an idle app does not send.
 * - [beginFinalSend] starts the last summary (`final = true`). [close] waits for it until [finalSendLimit] after
 *   [beginFinalSend], and then stops. Without [beginFinalSend], [close] sends nothing.
 * - The session attributes (`docs/analytics/design.md`, "Attributes"): both levels send the app language and the
 *   Windows display language ([osLanguage]). Only an extended summary has the other attributes. The sports count only
 *   while the level is extended, as the counters. The settings are the values at the time of the send.
 * - The user count: when the active time reaches [USER_ACTIVE_LIMIT], the session adds the marks of the week and the
 *   month that did not count this install yet, and sends a summary at once. [onUserCounted] runs only after the server
 *   accepts a summary with the marks. Thus a later session sends them when all sends of this session fail.
 * - The days with use (B-103): at the same moment, [onActiveDay] counts the day of the session start once and saves the
 *   count at once. It gives the milestones that the server did not accept yet, and the session adds their marks
 *   (`user_month_d2`, `_d4`, `_d8`). [onDayMarksAccepted] runs only after the server accepts a summary with them.
 * - A 410 response stops all sends of this session. There is no retry: the next summary replaces a lost one.
 * - All work runs on one daemon thread. [record] never waits for the network.
 * - The log contains only the count of sends and the status classes, not the body or the session ID.
 */
internal class EnabledAnalytics(
    private val transport: AnalyticsTransport,
    private val appVersion: String,
    private val osFamily: String,
    private val osLanguage: AnalyticsEvent.Language,
    start: AnalyticsPreferences.SessionStart,
    private var level: AnalyticsLevel,
    private val clock: AnalyticsClock = SystemAnalyticsClock,
    private val activeClock: AnalyticsClock = clock,
    private val executor: ScheduledExecutorService = newDaemonExecutor(),
    sendInterval: Duration = SEND_INTERVAL,
    private val finalSendLimit: Duration = FINAL_SEND_LIMIT,
    private val onUserCounted: (AnalyticsPreferences.UserPeriods) -> Unit = {},
    private val onActiveDay: (AnalyticsPreferences.ActiveDay) -> List<Int> = { emptyList() },
    private val onDayMarksAccepted: (AnalyticsPreferences.ActiveDay, Int) -> Unit = { _, _ -> },
) : ManagedAnalytics {
    private val sessionId = UUID.randomUUID().toString()
    private val counters = SessionCounters()
    private val lock = Any()
    private val startedAt = clock.nanoTime()
    private var activeSince: Long? = null
    private var activeNanos = 0L
    private var currentTab: AnalyticsEvent.Tab? = null
    /** Detection steps: the wizard step that shows, and the review shows. */
    private var wizardStep: AnalyticsEvent.DetectStep? = null
    private var reviewShown = false
    private var settings: AnalyticsEvent.Settings? = null
    private val sports = sortedSetOf<AnalyticsEvent.Sport>()
    private val userPeriods = start.userPeriods
    private val activeDay = start.activeDay
    /** The session reached [USER_ACTIVE_LIMIT] and has its marks, or there is nothing to count. */
    private var userMarked = userPeriods.isEmpty && activeDay == null
    /** The milestones of the days with use that this session sends. */
    private var dayMarks: List<Int> = emptyList()
    /** Only the analytics thread uses it. */
    private var dayMarksStored = false
    private var userCheck: Future<*>? = null
    /** Only the analytics thread uses it. */
    private var userCountStored = false
    private var snapshot = 0
    private var lastSent: SentState? = null
    private var finalSend: Future<*>? = null
    private var finalSendStartedAt = 0L
    private var closed = false
    @Volatile private var stopped = false
    private val statusCounts = sortedMapOf<String, Int>()

    init {
        count(AnalyticsSchema.sessionBucket(start.number))
        if (start.uncleanExit) count(AnalyticsSchema.UNCLEAN_EXIT)
        start.crash?.let { crash -> AnalyticsSchema.crashKeys(crash).forEach { count(it) } }
        sendSummary(final = false)
        val intervalMs = sendInterval.toMillis()
        executor.scheduleWithFixedDelay({ runCatching { sendIfChanged() } }, intervalMs, intervalMs, TimeUnit.MILLISECONDS)
        if (!userMarked) {
            val checkMs = USER_CHECK_INTERVAL.toMillis()
            userCheck = executor.scheduleWithFixedDelay({ runCatching { countUser() } }, checkMs, checkMs, TimeUnit.MILLISECONDS)
        }
    }

    override fun record(event: AnalyticsEvent) {
        synchronized(lock) {
            if (!closed) apply(event)
        }
    }

    override fun setLevel(level: AnalyticsLevel) {
        synchronized(lock) {
            if (closed || level == this.level) return
            addActiveTime()
            this.level = level
            counters.retainOnly(level.counterKeys)
            if (level != AnalyticsLevel.EXTENDED) sports.clear()
        }
    }

    /** Adds to the counter [key] only if the current level has the key. Call only while holding [lock]. */
    private fun count(key: String, value: Long = 1) {
        if (key in level.counterKeys) counters.add(key, value)
    }

    /** As [count], for a time in nanoseconds. Call only while holding [lock]. */
    private fun countNanos(key: String, value: Long) {
        if (key in level.counterKeys) counters.addNanos(key, value)
    }

    /** Call only while holding [lock]. */
    private fun apply(event: AnalyticsEvent) {
        AnalyticsSchema.simpleKey(event)?.let { count(it) }
        when (event) {
            is AnalyticsEvent.TabShown -> {
                addActiveTime()
                currentTab = event.tab
                if (event.byUser && event.tab != null) count(AnalyticsSchema.tabOpened(event.tab))
            }
            is AnalyticsEvent.WindowActive -> {
                addActiveTime()
                activeSince = if (event.active) activeClock.nanoTime() else null
            }
            is AnalyticsEvent.ExportStarted -> {
                count("export_started_${event.encoder.key}")
                event.options.forEach { count("export_opt_${it.key}") }
                count("export_res_${event.resolution.key}")
            }
            is AnalyticsEvent.ExportFinished -> recordExportResult(event.encoder.key, event.outcome)
            is AnalyticsEvent.DetectStarted -> {
                count("detect_started")
                event.length?.let { count("detect_len_${it.key}") }
            }
            is AnalyticsEvent.DetectFinished -> recordDetectResult(event.outcome)
            is AnalyticsEvent.DetectReviewDone -> {
                recordReviewDone(event)
                event.activeSeconds?.let { count("detect_rev_min_${AnalyticsSchema.reviewMinutes(it / 60.0)}") }
            }
            is AnalyticsEvent.DetectWizardStep -> {
                addActiveTime()
                if (event.left) leaveWizard() else if (event.step != wizardStep) event.step?.let { count("detect_wiz_in_${it.key}") }
                wizardStep = event.step
            }
            is AnalyticsEvent.DetectReviewShown -> {
                if (event.shown && !reviewShown) count("detect_rev_opened")
                reviewShown = event.shown
            }
            is AnalyticsEvent.DetectReviewLeft -> {
                event.lookedPercent?.let { count("detect_rev_left_${AnalyticsSchema.stepShare(it)}") }
            }
            is AnalyticsEvent.Settings -> settings = event
            is AnalyticsEvent.SportUsed -> if (level == AnalyticsLevel.EXTENDED) sports += event.sport
            else -> Unit
        }
    }

    private fun recordExportResult(encoder: String, outcome: AnalyticsEvent.ExportOutcome) = when (outcome) {
        is AnalyticsEvent.ExportOutcome.Completed -> {
            count("export_completed_$encoder")
            countNanos("export_run_s_$encoder", TimeUnit.MILLISECONDS.toNanos(outcome.runMs.coerceAtLeast(0)))
            count("export_video_s_$encoder", outcome.videoS)
        }
        is AnalyticsEvent.ExportOutcome.Failed -> {
            count("export_failed_$encoder")
            count("export_fail_${outcome.reason.key}")
            outcome.kind?.let { count("export_err_${it.key}") }
        }
        AnalyticsEvent.ExportOutcome.Cancelled -> count("export_cancelled_$encoder")
        AnalyticsEvent.ExportOutcome.Interrupted -> count("export_interrupted_$encoder")
    }

    /** A196: the "Detection" counters. Call only while holding [lock]. */
    private fun recordDetectResult(outcome: AnalyticsEvent.DetectOutcome) {
        when (outcome) {
            is AnalyticsEvent.DetectOutcome.Completed -> {
                count("detect_completed")
                if (outcome.runMs > 0) countNanos("detect_run_s", TimeUnit.MILLISECONDS.toNanos(outcome.runMs))
                if (outcome.videoS > 0) count("detect_video_s", outcome.videoS)
                outcome.rallies?.let { rallies ->
                    if (rallies > 0) count("detect_rallies", rallies.toLong()) else count("detect_found_none")
                }
                outcome.facts?.let { recordRunFacts(it, outcome.videoS) }
            }
            is AnalyticsEvent.DetectOutcome.Failed -> {
                count("detect_failed")
                count("detect_fail_${outcome.reason.key}")
                outcome.kind?.let { count("detect_err_${it.key}") }
                outcome.step?.let { count("detect_err_at_${it.key}") }
            }
            AnalyticsEvent.DetectOutcome.Cancelled -> count("detect_cancelled")
            AnalyticsEvent.DetectOutcome.Interrupted -> count("detect_interrupted")
        }
    }

    /** Detection steps: the facts of a completed run. Call only while holding [lock]. */
    private fun recordRunFacts(facts: AnalyticsEvent.DetectRunFacts, videoS: Long) {
        facts.passSeconds.forEach { (pass, seconds) ->
            if (seconds > 0) countNanos("detect_stage_s_${pass.key}", (seconds * SessionCounters.NANOS_PER_SECOND).toLong())
        }
        if (facts.resumed) count("detect_resumed")
        if (facts.files > 1) count("detect_parts_multi")
        if (facts.formatMismatch) count("detect_format_mismatch")
        facts.warnings.forEach { count("detect_warn_${it.key}") }
        val courtRows = facts.courtRows
        val courtFound = facts.courtFound
        if (courtRows != null && courtFound != null && courtRows > 0) {
            count("detect_court_${AnalyticsSchema.stepShare(100.0 * courtFound / courtRows)}")
        }
        if (facts.rows > 0) count("detect_sure_${AnalyticsSchema.stepShare(100.0 * facts.sureRows / facts.rows)}")
        AnalyticsSchema.rowsPerHour(facts.rows, videoS)?.let { count("detect_rows_h_$it") }
    }

    /** Detection steps: the user left the wizard on the step that shows. Call only while holding [lock]. */
    private fun leaveWizard() {
        val step = wizardStep ?: return
        count("detect_wiz_out_${step.key}")
        if (step == AnalyticsEvent.DetectStep.RESULT) count("detect_res_left")
        wizardStep = null
    }

    /** The review accuracy: one count in each bucket of the finished review. Call only while holding [lock]. */
    private fun recordReviewDone(event: AnalyticsEvent.DetectReviewDone) {
        count("detect_rev_done_${event.sport.key}_${if (event.doubles) "doubles" else "singles"}")
        event.keptPercent?.let { count("detect_rev_kept_${ReviewAccuracy.percentBucket(it)}") }
        event.servePercent?.let { count("detect_rev_serve_${ReviewAccuracy.percentBucket(it)}") }
        event.backPercent?.let { count("detect_rev_back_${ReviewAccuracy.shareBucket(it)}") }
        event.addedPercent?.let { count("detect_rev_added_${ReviewAccuracy.shareBucket(it)}") }
        event.boundsPercent?.let { count("detect_rev_bounds_${ReviewAccuracy.shareBucket(it)}") }
    }

    override fun beginFinalSend() {
        synchronized(lock) {
            if (closed || finalSend != null) return
            // The app closes: the wizard that shows counts as left (the author, 2026-12-18).
            addActiveTime()
            leaveWizard()
            finalSendStartedAt = System.nanoTime()
            finalSend = sendSummary(final = true)
        }
    }

    override fun close() {
        val pending = synchronized(lock) {
            if (closed) return
            closed = true
            finalSend
        }
        if (pending != null) {
            val left = finalSendLimit.toNanos() - (System.nanoTime() - finalSendStartedAt)
            try {
                pending.get(left.coerceAtLeast(0), TimeUnit.NANOSECONDS)
            } catch (_: TimeoutException) {
                logger.info { "Analytics: the last summary did not complete in ${finalSendLimit.toMillis()} ms" }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                // The send logs its own failure.
            }
        }
        executor.shutdownNow()
        logger.info { "Analytics: session closed. Summaries sent: ${synchronized(statusCounts) { statusCounts.toString() }}" }
    }

    /** The timer task. Sends a summary only if the level, a counter, or `active_s` changed since the last send. */
    internal fun sendIfChanged() {
        synchronized(lock) {
            if (closed || stopped) return
            val (summary, state) = summaryNow(final = false)
            if (state == lastSent) return
            send(summary, state)
        }
    }

    /** The check of the user count. Sends a summary at once when the active time is enough for the marks. */
    internal fun countUser() {
        synchronized(lock) {
            if (closed || stopped || userMarked || finalSend != null) return
            addActiveTime()
            // A send only when there is a new mark: a day that is counted already and has no milestone sends nothing new
            if (addUserMarks()) sendSummary(final = false)
        }
    }

    /**
     * Adds the marks of the user count and of the days with use once, when the active time is enough. Returns true when it
     * added a mark. Call only while holding [lock].
     */
    private fun addUserMarks(): Boolean {
        if (userMarked || activeNanos < USER_ACTIVE_LIMIT.toNanos()) return false
        userMarked = true
        userCheck?.cancel(false)
        if (userPeriods.week != null) count(AnalyticsSchema.USER_WEEK)
        if (userPeriods.month != null) count(AnalyticsSchema.USER_MONTH)
        activeDay?.let { day ->
            dayMarks = runCatching { onActiveDay(day) }.getOrDefault(emptyList())
            dayMarks.forEach { count(AnalyticsSchema.dayMark(it)) }
        }
        return !userPeriods.isEmpty || dayMarks.isNotEmpty()
    }

    private fun sendSummary(final: Boolean): Future<*>? {
        val (summary, state) = summaryNow(final)
        return send(summary, state)
    }

    /** Call only while holding [lock]. */
    private fun send(summary: SessionSummary, state: SentState): Future<*>? {
        if (stopped || snapshot > AnalyticsSchema.MAX_SNAPSHOT) return null
        snapshot++
        lastSent = state
        val body = summary.toJson()
        val countsUser = userMarked && !userPeriods.isEmpty
        val days = dayMarks
        return runCatching { executor.submit { deliver(body, countsUser, days) } }.getOrNull()
    }

    /** Call only while holding [lock]. */
    private fun summaryNow(final: Boolean): Pair<SessionSummary, SentState> {
        addActiveTime()
        addUserMarks()
        val now = clock.nanoTime()
        val activeS = seconds(activeNanos)
        val values = counters.values()
        val attributes = attributesNow()
        val summary = SessionSummary(
            sessionId = sessionId,
            level = level,
            appVersion = appVersion,
            osFamily = osFamily,
            snapshot = snapshot,
            final = final,
            durationS = seconds(now - startedAt),
            activeS = activeS,
            counters = values,
            attributes = attributes,
        )
        return summary to SentState(level, activeS, values, attributes)
    }

    /** The session attributes of the current level. Call only while holding [lock]. */
    private fun attributesNow(): Map<String, Any> {
        val extended = level == AnalyticsLevel.EXTENDED
        return buildMap {
            settings?.let {
                if (extended) {
                    put(AnalyticsSchema.THEME, it.theme.key)
                    put(AnalyticsSchema.ACCENT, it.accent.key)
                }
                put(AnalyticsSchema.LANGUAGE, it.language.key)
            }
            put(AnalyticsSchema.OS_LANGUAGE, osLanguage.key)
            if (extended) put(AnalyticsSchema.SPORT, sports.map { it.key })
        }
    }

    /** Adds the active time since the last call to `active_s` and to the time of the current tab. */
    private fun addActiveTime() {
        val since = activeSince ?: return
        val now = activeClock.nanoTime()
        val delta = (now - since).coerceAtLeast(0)
        activeNanos += delta
        currentTab?.let { countNanos(AnalyticsSchema.tabSeconds(it), delta) }
        wizardStep?.let { countNanos("detect_wiz_s_${it.key}", delta) }
        activeSince = now
    }

    /** [countsUser]: the summary has the marks of the user count. [days]: the milestones of the days with use in it. */
    private fun deliver(body: String, countsUser: Boolean, days: List<Int>) {
        if (stopped) return
        val statusClass = try {
            val status = transport.post(body)
            if (status == 410) {
                stopped = true
                logger.info { "Analytics: the server returned 410. No more summaries in this process." }
            }
            if (countsUser && !userCountStored && status / 100 == 2) {
                userCountStored = true
                runCatching { onUserCounted(userPeriods) }
            }
            val day = activeDay
            if (day != null && days.isNotEmpty() && !dayMarksStored && status / 100 == 2) {
                dayMarksStored = true
                runCatching { onDayMarksAccepted(day, days.max()) }
            }
            "${status / 100}xx"
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            "interrupted"
        } catch (failure: Exception) {
            "no response (${failure.javaClass.simpleName})"
        }
        val count = synchronized(statusCounts) { statusCounts.merge(statusClass, 1, Int::plus) }
        logger.debug { "Analytics: summary sent, $statusClass ($count with this result)" }
    }

    private fun seconds(nanos: Long): Int =
        (nanos.coerceAtLeast(0) / SessionCounters.NANOS_PER_SECOND).coerceAtMost(AnalyticsSchema.MAX_SECONDS.toLong()).toInt()

    /** The values that decide if the timer sends. `duration_s` is not one of them. */
    private data class SentState(
        val level: AnalyticsLevel,
        val activeS: Int,
        val counters: Map<String, Int>,
        val attributes: Map<String, Any>,
    )

    companion object {
        private val logger = KotlinLogging.logger {}
        val SEND_INTERVAL: Duration = Duration.ofMinutes(5)
        val FINAL_SEND_LIMIT: Duration = Duration.ofMillis(500)
        /** The active time that makes an install a user of the week and the month. The cockpit calls less a short session. */
        val USER_ACTIVE_LIMIT: Duration = Duration.ofMinutes(1)
        val USER_CHECK_INTERVAL: Duration = Duration.ofSeconds(15)

        fun newDaemonExecutor(): ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "analytics").apply { isDaemon = true }
        }
    }
}
