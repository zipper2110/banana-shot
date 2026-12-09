package org.litvin.ui.tabs.points

import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.Sport
import java.util.prefs.Preferences

/**
 * The user's default scoreboard style of each sport. Each saved scoreboard style change updates the default of the
 * sport of the project. A new project starts with the default of its sport, so the last used style of a sport carries
 * over to the next project of that sport (the author's review of 2026-12-08, decision 4 in docs/table-tennis.md).
 */
interface ScoreboardStyleDefaults {
    /**
     * Returns the default style of a new project of [sport], or null if the user did not save a style yet. The style
     * has no fixed start time and no fixed end time (B-63), because a fixed time belongs to the video of one project.
     */
    fun load(sport: Sport): ScoreboardSettingsV1?

    /** Keeps [settings] as the default style of [sport]. */
    fun save(sport: Sport, settings: ScoreboardSettingsV1)

    companion object {
        /** Keeps no default. Tests and the standalone panel use it. */
        val NONE: ScoreboardStyleDefaults = object : ScoreboardStyleDefaults {
            override fun load(sport: Sport): ScoreboardSettingsV1? = null
            override fun save(sport: Sport, settings: ScoreboardSettingsV1) = Unit
        }
    }
}

/**
 * Keeps the default scoreboard style of each sport as JSON in the user preferences.
 *
 * Before 2026-12-08, all sports had one default ([KEY_SHARED]). A sport with no default of its own starts from that
 * default, through [ScoreboardSettingsV1.forNewProject]: table tennis then gets its own style, and the other sports
 * do not get the table tennis style. The app does not write [KEY_SHARED] any more.
 */
class PreferencesScoreboardStyleDefaults(private val preferences: Preferences) : ScoreboardStyleDefaults {
    override fun load(sport: Sport): ScoreboardSettingsV1? {
        val own = preferences.get(key(sport), null)?.let(ScoreIO::scoreboardFromJson)
        if (own != null) return own.forDefault()
        return preferences.get(KEY_SHARED, null)?.let(ScoreIO::scoreboardFromJson)?.forDefault()?.forNewProject(sport)
    }

    override fun save(sport: Sport, settings: ScoreboardSettingsV1) {
        preferences.put(key(sport), ScoreIO.scoreboardToJson(settings.forDefault()))
    }

    private companion object {
        /** The one default of all sports before 2026-12-08. */
        const val KEY_SHARED = "default-scoreboard-style"

        fun key(sport: Sport): String = "$KEY_SHARED-${sport.name.lowercase()}"
    }
}
