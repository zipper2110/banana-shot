package org.litvin.ui.tabs.points.detect

import org.litvin.shared.util.AttendedClock
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent

/**
 * Detection steps (the author, 2026-12-18): the active time of one open of the review, that is the time while the
 * window of the review is the active window and somebody uses the app ([AttendedClock], the same rule as the tab time of
 * the analytics). The review adds it to `review-stats.json`, so the time of a review counts across app sessions.
 */
internal class ReviewActiveTime(private val nanoTime: () -> Long = AttendedClock.app::nanoTime) {
    private var window: Window? = null
    private var since: Long? = null
    private var nanos = 0L
    private val listener = object : WindowAdapter() {
        override fun windowActivated(e: WindowEvent) {
            if (since == null) since = nanoTime()
        }

        override fun windowDeactivated(e: WindowEvent) = add()
    }

    /** The review shows in [owner]. A second call does nothing. */
    fun start(owner: Window?) {
        if (window != null || owner == null) return
        window = owner
        owner.addWindowListener(listener)
        if (owner.isActive) since = nanoTime()
    }

    /** The review closes: stops the count and gives the whole active seconds of the open. */
    fun stop(): Long {
        add()
        window?.removeWindowListener(listener)
        window = null
        return nanos / 1_000_000_000L
    }

    private fun add() {
        since?.let { nanos += (nanoTime() - it).coerceAtLeast(0) }
        since = null
    }
}
