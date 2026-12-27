package org.litvin.analytics

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.prefs.Preferences

/**
 * Stores the level choice, the session count, and the last week and month that counted this install as a user. It stores
 * no counters and no session ID. The crash marker of the app (B-67), not this class, finds an unclean exit. [clock]
 * gives the UTC day of a session start.
 */
class AnalyticsPreferences(private val preferences: Preferences, private val clock: Clock = Clock.systemUTC()) {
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
     * [number] is the number of this analytics session on this install, from 1. [crash] is the crash of the previous
     * app session, or null after a normal exit. It gives `unclean_exit` and the crash keys (B-67). [userPeriods] are the
     * periods that this session can count for the first time.
     */
    data class SessionStart(val number: Int, val crash: AnalyticsCrash? = null, val userPeriods: UserPeriods = UserPeriods.NONE) {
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
        return SessionStart(number, crash, uncountedPeriods())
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
        const val LEGACY_OPEN_SESSION_KEY = "analytics.sessionOpen"
        const val MAX_SESSION_COUNT = 1_000_000
    }
}
