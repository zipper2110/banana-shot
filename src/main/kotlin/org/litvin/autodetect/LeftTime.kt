package org.litvin.autodetect

import kotlin.math.exp

/**
 * The time left of a run as the user sees it. The estimate of [DetectProgress] changes with each progress line of a
 * stage, two times a second in the serve step. The user (2026-12-27): make it smooth, and change it once in 5 seconds.
 * - The end time of the run is a moving mean of the estimates ([SMOOTH_S]).
 * - The shown value changes at most once in [UPDATE_MS].
 * - A small rise does not show: the value waits until the time passes it ([RISE_S], [RISE_SHARE]). A large rise shows.
 *
 * One object for each place that shows runs; a new run starts again. Not thread-safe: use it on the UI thread.
 */
class LeftTime {
    private var run: Any? = null
    private var endMs = 0.0
    private var seenAtMs = 0L
    private var shown: Long? = null
    private var shownAtMs = 0L

    /** The seconds to show for the run [state] at [nowMs], or null when there is no estimate yet. */
    fun of(state: DetectState.Running, nowMs: Long = System.currentTimeMillis()): Long? =
        next(state.projectDir to state.startedAtMs, DetectProgress.of(state, nowMs).leftSeconds, nowMs)

    /** [of] with the estimate [left] (seconds) of the run [key]. */
    internal fun next(key: Any, left: Long?, nowMs: Long): Long? {
        if (key != run) {
            run = key
            shown = null
        }
        if (left == null) return shown
        val end = nowMs + left * 1000.0
        val before = shown
        if (before == null) {
            endMs = end
            shown = left
            shownAtMs = nowMs
        } else {
            endMs += (end - endMs) * (1 - exp(-(nowMs - seenAtMs).coerceAtLeast(0) / (SMOOTH_S * 1000)))
            if (nowMs - shownAtMs >= UPDATE_MS) {
                val value = ((endMs - nowMs) / 1000).toLong().coerceAtLeast(0)
                if (value <= before || value - before >= maxOf(RISE_S, before * RISE_SHARE)) shown = value
                shownAtMs = nowMs
            }
        }
        seenAtMs = nowMs
        return shown
    }

    internal companion object {
        const val UPDATE_MS = 5_000L
        const val SMOOTH_S = 20.0
        const val RISE_S = 60.0
        const val RISE_SHARE = 0.05
    }
}
