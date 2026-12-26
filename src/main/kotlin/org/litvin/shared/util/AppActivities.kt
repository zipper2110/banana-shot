package org.litvin.shared.util

/** An activity of the app that can be the cause of a crash (B-67). The key is a code, not a text for the user. */
enum class AppActivity(val key: String) {
    EXPORT("export"),
    PLAYBACK("playback"),
    SLEEP_WAKE("sleep_wake"),
}

/**
 * What the app does now (B-67). The export queue, the video players, and the sleep listener tell it. The crash marker
 * listens and keeps the activities in a file, so that the next start knows what the app did at a crash. The attended
 * time ([AttendedClock]) listens to the playback.
 *
 * Each activity has a set of owners (a job ID, a player). The activity is on while one owner or more has it.
 */
object AppActivities {
    private val owners = mutableMapOf<AppActivity, MutableSet<Any>>()
    private val listeners = mutableListOf<(Set<AppActivity>) -> Unit>()

    /** Turns [activity] on or off for [owner]. The listeners get the new set only when the set changes. */
    fun set(activity: AppActivity, owner: Any, active: Boolean) {
        synchronized(this) {
            val before = currentLocked()
            val set = owners.getOrPut(activity) { mutableSetOf() }
            if (active) set += owner else set -= owner
            val after = currentLocked()
            // The listeners run in the lock, so that the file always gets the newest set last.
            if (after != before) listeners.forEach { listener -> runCatching { listener(after) } }
        }
    }

    fun current(): Set<AppActivity> = synchronized(this) { currentLocked() }

    /** Adds a listener. The result removes it. */
    fun listen(listener: (Set<AppActivity>) -> Unit): () -> Unit {
        synchronized(this) { listeners += listener }
        return { synchronized(this) { listeners -= listener } }
    }

    /** For tests: removes all owners and all listeners. */
    fun reset() {
        synchronized(this) {
            owners.clear()
            listeners.clear()
        }
    }

    private fun currentLocked(): Set<AppActivity> =
        owners.filterValues { it.isNotEmpty() }.keys.toSortedSet()
}
