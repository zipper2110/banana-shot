package org.litvin.analytics

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AnalyticsPreferencesTest {
    @Test
    fun `no choice is essential, and a choice for another notice version needs a new choice`() = withPreferences { node ->
        val preferences = AnalyticsPreferences(node)
        assertTrue(preferences.resolve().needsChoice)
        assertEquals(AnalyticsLevel.ESSENTIAL, preferences.resolve().level)

        preferences.record(AnalyticsPreferences.Choice.EXTENDED)
        assertEquals(AnalyticsPreferences.Choice.EXTENDED, preferences.resolve().choice)
        assertEquals(AnalyticsLevel.EXTENDED, preferences.resolve().level)
        assertFalse(preferences.resolve().needsChoice)

        listOf(0, 99).forEach { version ->
            node.putInt("analytics.noticeVersion", version)
            assertEquals(AnalyticsPreferences.Choice.UNDECIDED, preferences.resolve().choice)
            assertEquals(AnalyticsLevel.ESSENTIAL, preferences.resolve().level)
            assertTrue(preferences.resolve().needsChoice)
        }
    }

    @Test
    fun `the essential and the off choices need no new question, and an unknown stored value is undecided`() = withPreferences { node ->
        val preferences = AnalyticsPreferences(node)
        preferences.record(AnalyticsPreferences.Choice.ESSENTIAL)
        assertEquals(AnalyticsPreferences.Choice.ESSENTIAL, preferences.resolve().choice)
        assertFalse(preferences.resolve().needsChoice)

        preferences.record(AnalyticsPreferences.Choice.OFF)
        assertEquals(AnalyticsPreferences.Choice.OFF, preferences.resolve().choice)
        assertEquals(null, preferences.resolve().level)
        assertFalse(preferences.resolve().needsChoice)

        node.put("analytics.choice", "ENABLED")
        assertEquals(AnalyticsPreferences.Choice.UNDECIDED, preferences.resolve().choice)
        assertEquals(AnalyticsLevel.ESSENTIAL, preferences.resolve().level)
        assertTrue(preferences.resolve().needsChoice)
    }

    @Test
    fun `each session start increases the count and keeps the crash of the previous app session`() = withPreferences { node ->
        val preferences = AnalyticsPreferences(node)
        val crash = AnalyticsCrash(AnalyticsCrash.Kind.NATIVE, AnalyticsCrash.Library.MPV, emptySet())
        assertEquals(AnalyticsPreferences.SessionStart(1), preferences.startSession().withoutPeriods())
        assertEquals(AnalyticsPreferences.SessionStart(2, crash), preferences.startSession(crash).withoutPeriods())
        assertEquals(AnalyticsPreferences.SessionStart(3), preferences.startSession().withoutPeriods())
    }

    @Test
    fun `stores only the choice and the count, and removes the old open-session flag`() = withPreferences { node ->
        val preferences = AnalyticsPreferences(node)
        node.putBoolean("analytics.sessionOpen", true)
        preferences.record(AnalyticsPreferences.Choice.EXTENDED)
        preferences.startSession()
        assertEquals(
            setOf("analytics.choice", "analytics.noticeVersion", "analytics.decidedAt", "analytics.sessionCount"),
            node.keys().toSet(),
        )
    }

    @Test
    fun `a week and a month stay uncounted until the server has the marks`() = withPreferences { node ->
        val preferences = at(node, "2026-12-26T10:00:00Z")
        val periods = AnalyticsPreferences.UserPeriods(week = "2026-12-21", month = "2026-12")
        assertEquals(periods, preferences.startSession().userPeriods)
        assertEquals(periods, preferences.startSession().userPeriods, "a session with no accepted mark does not count")

        preferences.recordUserCounted(periods)
        assertEquals(AnalyticsPreferences.UserPeriods.NONE, preferences.startSession().userPeriods)
    }

    @Test
    fun `a new UTC week and a new UTC month count again, each on its own`() = withPreferences { node ->
        at(node, "2026-12-27T23:59:00Z").apply { recordUserCounted(startSession().userPeriods) }
        val monday = at(node, "2026-12-28T00:00:00Z").startSession().userPeriods
        assertEquals(AnalyticsPreferences.UserPeriods(week = "2026-12-28", month = null), monday)
        at(node, "2026-12-28T00:00:00Z").recordUserCounted(monday)

        // The week of 28 December goes on in January
        assertEquals(
            AnalyticsPreferences.UserPeriods(week = null, month = "2027-01"),
            at(node, "2027-01-01T00:00:00Z").startSession().userPeriods,
        )
    }

    @Test
    fun `a period counted with a wrong clock in the future does not stop the count`() = withPreferences { node ->
        at(node, "2031-05-05T10:00:00Z").apply { recordUserCounted(startSession().userPeriods) }
        assertFalse(at(node, "2026-12-26T10:00:00Z").startSession().userPeriods.isEmpty)
    }

    private fun at(node: Preferences, time: String) = AnalyticsPreferences(node, Clock.fixed(Instant.parse(time), ZoneOffset.UTC))

    private fun AnalyticsPreferences.SessionStart.withoutPeriods() = copy(userPeriods = AnalyticsPreferences.UserPeriods.NONE)

    private fun withPreferences(block: (Preferences) -> Unit) {
        val node = Preferences.userRoot().node("/org/litvin/test/analytics/${UUID.randomUUID()}")
        try {
            block(node)
        } finally {
            node.removeNode()
        }
    }
}
