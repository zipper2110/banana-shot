package org.litvin.analytics

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.prefs.Preferences

/**
 * Stores the level choice, the session count, the last week and month that counted this install as a user, and the
 * count of the days with use in the month (B-103). It stores no counters and no session ID. The crash marker of the app
 * (B-67), not this class, finds an unclean exit. [clock] gives the UTC day of a session start, and [zone] its local date.
 */
class AnalyticsPreferences(
    private val preferences: Preferences,
    private val clock: Clock = Clock.systemUTC(),
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    /**
     * The choice of the user. [level] is the level that the app sends, or null when the app sends nothing.
     * [UNDECIDED] sends the essential level, and the app asks at the next start.
     */
    enum class Choice(val level: AnalyticsLevel?) {
        UNDECIDED(AnalyticsLevel.ESSENTIAL),
        OFF(null),
        ESSENTIAL(AnalyticsLevel.ESSENTIAL),
        EXTENDED(AnalyticsLevel.EXTENDED),
    }

    data class ResolvedChoice(val choice: Choice, val needsChoice: Boolean) {
        val level: AnalyticsLevel? get() = choice.level
    }

    /**
     * The UTC week and month of a session start that did not count this install as a user yet. [week] is the Monday of
     * the week, for example `2026-12-21`. [month] is, for example, `2026-12`. A null period is already counted. The
     * values stay on the device: a summary has only the marks `user_week` and `user_month`.
     */
    data class UserPeriods(val week: String?, val month: String?) {
        val isEmpty: Boolean get() = week == null && month == null

        companion object {
            val NONE = UserPeriods(null, null)
        }
    }

    /**
     * The day of a session start for the count of the days with use (B-103). [month] is the UTC month, as for
     * `user_month`, for example `2026-12`. [date] is the local date, for example `2026-12-28`: an evening that goes past
     * midnight UTC is one day. The values stay on the device.
     */
    data class ActiveDay(val month: String, val date: String)

    /**
     * [number] is the number of this analytics session on this install, from 1. [crash] is the crash of the previous
     * app session, or null after a normal exit. It gives `unclean_exit` and the crash keys (B-67). [userPeriods] are the
     * periods that this session can count for the first time. [activeDay] is the day that this session can count when it
     * has 1 minute of active time, or null for no count.
     */
    data class SessionStart(
        val number: Int,
        val crash: AnalyticsCrash? = null,
        val userPeriods: UserPeriods = UserPeriods.NONE,
        val activeDay: ActiveDay? = null,
    ) {
        val uncleanExit: Boolean get() = crash != null
    }

    /** A choice for another notice version, or an unknown value, is [Choice.UNDECIDED]: the level is essential. */
    fun resolve(): ResolvedChoice {
        val storedChoice = runCatching { Choice.valueOf(preferences.get(CHOICE_KEY, Choice.UNDECIDED.name)) }
            .getOrDefault(Choice.UNDECIDED)
        val current = preferences.getInt(NOTICE_VERSION_KEY, 0) == AnalyticsSchema.NOTICE_VERSION
        val choice = if (current) storedChoice else Choice.UNDECIDED
        return ResolvedChoice(choice, needsChoice = choice == Choice.UNDECIDED)
    }

    fun record(choice: Choice) {
        require(choice != Choice.UNDECIDED)
        // With the statistics off, the app keeps no count of the days with use (B-103).
        if (choice == Choice.OFF) clearActiveDays()
        preferences.put(CHOICE_KEY, choice.name)
        preferences.putInt(NOTICE_VERSION_KEY, AnalyticsSchema.NOTICE_VERSION)
        preferences.put(DECIDED_AT_KEY, Instant.now().toString())
    }

    /** Starts an analytics session: increases the session count. [crash] is the crash of the previous app session. */
    fun startSession(crash: AnalyticsCrash? = null): SessionStart {
        val number = (preferences.getInt(SESSION_COUNT_KEY, 0).coerceAtLeast(0) + 1).coerceAtMost(MAX_SESSION_COUNT)
        preferences.putInt(SESSION_COUNT_KEY, number)
        // Versions before B-67 kept an open-session flag here. The crash marker replaces it.
        preferences.remove(LEGACY_OPEN_SESSION_KEY)
        flush()
        val now = clock.instant()
        val activeDay = ActiveDay(YearMonth.from(LocalDate.ofInstant(now, ZoneOffset.UTC)).toString(), LocalDate.ofInstant(now, zone).toString())
        return SessionStart(number, crash, uncountedPeriods(), activeDay)
    }

    /**
     * Counts [day] as a day with use of its month, once (B-103), and saves the count at once: a lost connection does not
     * count the day two times. A new month starts a new count, and the marks of the old month that the server did not
     * accept are lost: they must not go into the new month. Returns the milestones of [AnalyticsSchema.DAY_MILESTONES]
     * that the count reached and that the server did not accept yet, in their order. The exact count stays on the device.
     */
    fun countActiveDay(day: ActiveDay): List<Int> {
        if (preferences.get(DAYS_MONTH_KEY, null) != day.month) {
            clearActiveDays()
            preferences.put(DAYS_MONTH_KEY, day.month)
        }
        var count = preferences.getInt(DAYS_COUNT_KEY, 0).coerceIn(0, MAX_DAYS)
        if (preferences.get(LAST_DAY_KEY, null) != day.date) {
            count = (count + 1).coerceAtMost(MAX_DAYS)
            preferences.putInt(DAYS_COUNT_KEY, count)
            preferences.put(LAST_DAY_KEY, day.date)
            flush()
        }
        val accepted = preferences.getInt(DAYS_MARKED_KEY, 0)
        return AnalyticsSchema.DAY_MILESTONES.filter { it in (accepted + 1)..count }
    }

    /** The server has the marks up to [milestone] of the month of [day]. A mark of another month changes nothing. */
    fun recordDayMarks(day: ActiveDay, milestone: Int) {
        if (preferences.get(DAYS_MONTH_KEY, null) != day.month) return
        if (milestone <= preferences.getInt(DAYS_MARKED_KEY, 0)) return
        preferences.putInt(DAYS_MARKED_KEY, milestone)
        flush()
    }

    private fun clearActiveDays() {
        listOf(DAYS_MONTH_KEY, DAYS_COUNT_KEY, LAST_DAY_KEY, DAYS_MARKED_KEY).forEach(preferences::remove)
        flush()
    }

    /** The server has the marks of [periods]: later sessions of these periods do not send them again. */
    fun recordUserCounted(periods: UserPeriods) {
        periods.week?.let { preferences.put(COUNTED_WEEK_KEY, it) }
        periods.month?.let { preferences.put(COUNTED_MONTH_KEY, it) }
        flush()
    }

    /** A stored period that is not the current one is not counted, also a later one: the clock can go back after a fix. */
    private fun uncountedPeriods(): UserPeriods {
        val today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
        val week = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
        val month = YearMonth.from(today).toString()
        return UserPeriods(
            week.takeIf { it != preferences.get(COUNTED_WEEK_KEY, null) },
            month.takeIf { it != preferences.get(COUNTED_MONTH_KEY, null) },
        )
    }

    private fun flush() {
        runCatching { preferences.flush() }
    }

    private companion object {
        const val CHOICE_KEY = "analytics.choice"
        const val NOTICE_VERSION_KEY = "analytics.noticeVersion"
        const val DECIDED_AT_KEY = "analytics.decidedAt"
        const val SESSION_COUNT_KEY = "analytics.sessionCount"
        const val COUNTED_WEEK_KEY = "analytics.countedWeek"
        const val COUNTED_MONTH_KEY = "analytics.countedMonth"

        // The count of the days with use (B-103): the UTC month, the count, the last counted local date, and the highest
        // milestone that the server accepted.
        const val DAYS_MONTH_KEY = "analytics.daysMonth"
        const val DAYS_COUNT_KEY = "analytics.daysCount"
        const val LAST_DAY_KEY = "analytics.lastDay"
        const val DAYS_MARKED_KEY = "analytics.daysMarked"
        const val MAX_DAYS = 31
        const val LEGACY_OPEN_SESSION_KEY = "analytics.sessionOpen"
        const val MAX_SESSION_COUNT = 1_000_000
    }
}
