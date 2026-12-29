package org.litvin.shared.util

import java.time.Duration

/**
 * A monotonic clock that stops while nobody uses the app. The analytics and the review of the detection take the
 * active time from it, so the time of a user who left the computer does not count (`docs/analytics/design.md`,
 * "Session").
 *
 * The clock runs while a video plays, and until [IDLE_LIMIT] after the last activity. An activity is an input
 * ([input]) or the end of a playback ([playing]). It needs no timer: each call adds only the correct part of the time
 * since the last call, also when the computer slept between the two calls.
 */
class AttendedClock(private val systemNanoTime: () -> Long = System::nanoTime) {
    private val origin = systemNanoTime()
    /** The times below are nanoseconds since [origin]. The clock runs until [runsUntil], or longer during a playback. */
    private var countedTo = 0L
    private var runsUntil = 0L
    private var isPlaying = false
    private var attended = 0L

    /** The attended time in nanoseconds. Only the difference of two values has a meaning. */
    fun nanoTime(): Long = synchronized(this) {
        advance()
        attended
    }

    /** The user did something: a key, a click, a mouse move, or a return to the app. */
    fun input() {
        synchronized(this) { runsUntil = advance() + LIMIT_NANOS }
    }

    /** A video plays ([on]), or no video plays. */
    fun playing(on: Boolean) {
        synchronized(this) {
            val now = advance()
            if (isPlaying && !on) runsUntil = now + LIMIT_NANOS
            isPlaying = on
        }
    }

    /** Adds the attended part of the time since the last call. Gives the time now. */
    private fun advance(): Long {
        val now = (systemNanoTime() - origin).coerceAtLeast(countedTo)
        val end = if (isPlaying) now else minOf(now, runsUntil)
        attended += (end - countedTo).coerceAtLeast(0)
        countedTo = now
        return now
    }

    companion object {
        /** The clock stops this long after the last activity. */
        val IDLE_LIMIT: Duration = Duration.ofMinutes(2)
        private val LIMIT_NANOS = IDLE_LIMIT.toNanos()

        /** The clock of the app. The `app` package tells it the inputs and the playback (`AttendedClockFeed`). */
        val app = AttendedClock()
    }
}
