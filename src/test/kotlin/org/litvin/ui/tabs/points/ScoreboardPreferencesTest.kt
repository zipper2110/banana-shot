package org.litvin.ui.tabs.points

import org.junit.jupiter.api.Test
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.ScoreboardStyleId
import org.litvin.scoring.Sport
import java.util.prefs.AbstractPreferences
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScoreboardPreferencesTest {
    @Test
    fun preferencesKeepTheDefaultStyleOfEachSport() {
        val defaults = PreferencesScoreboardStyleDefaults(MemoryPreferences())
        Sport.entries.forEach { assertNull(defaults.load(it), "$it") }

        val led = ScoreboardSettingsV1(style = ScoreboardStyleId.LED_BOARD, showAppCredit = false, sizePercent = 120)
        val broadcast = ScoreboardSettingsV1(style = ScoreboardStyleId.BROADCAST, sizePercent = 90)
        defaults.save(Sport.TENNIS, led)
        defaults.save(Sport.TABLE_TENNIS, broadcast)

        assertEquals(led, defaults.load(Sport.TENNIS))
        // A table tennis default can be another style than the table tennis style.
        assertEquals(broadcast, defaults.load(Sport.TABLE_TENNIS))
        assertNull(defaults.load(Sport.PADEL))
    }

    @Test
    fun aSportWithNoDefaultStartsFromTheSharedDefaultOfAnOlderVersion() {
        val preferences = MemoryPreferences()
        val shared = ScoreboardSettingsV1(style = ScoreboardStyleId.LED_BOARD, sizePercent = 120)
        preferences.put("default-scoreboard-style", ScoreIO.scoreboardToJson(shared))
        val defaults = PreferencesScoreboardStyleDefaults(preferences)

        assertEquals(shared, defaults.load(Sport.PADEL))
        // Table tennis gets its own style, and keeps the other values.
        assertEquals(shared.copy(style = ScoreboardStyleId.TABLE_TENNIS), defaults.load(Sport.TABLE_TENNIS))

        // A saved default of a sport has priority.
        val clay = ScoreboardSettingsV1(style = ScoreboardStyleId.CLAY_COURT)
        defaults.save(Sport.PADEL, clay)
        assertEquals(clay, defaults.load(Sport.PADEL))
        assertEquals(shared, defaults.load(Sport.TENNIS))
    }

    @Test
    fun theAppCreditRequestIsShownOnlyOnce() {
        val preferences = MemoryPreferences()
        val request = PreferencesAppCreditRequest(preferences)
        assertTrue(request.shouldAsk())

        request.markAsked()

        assertFalse(request.shouldAsk())
        // The flag stays after a restart of the app.
        assertFalse(PreferencesAppCreditRequest(preferences).shouldAsk())
    }

    private class MemoryPreferences : AbstractPreferences(null, "") {
        private val values = mutableMapOf<String, String>()
        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String): String? = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun removeNodeSpi() = Unit
        override fun keysSpi(): Array<String> = values.keys.toTypedArray()
        override fun childrenNamesSpi(): Array<String> = emptyArray()
        override fun childSpi(name: String) = MemoryPreferences()
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }
}
