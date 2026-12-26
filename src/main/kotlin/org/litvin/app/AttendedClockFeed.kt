package org.litvin.app

import org.litvin.shared.util.AppActivities
import org.litvin.shared.util.AppActivity
import org.litvin.shared.util.AttendedClock
import java.awt.AWTEvent
import java.awt.Point
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.InputEvent
import java.awt.event.MouseEvent

/**
 * Tells [clock] when the user uses the app: the keyboard and mouse inputs of all windows of the app, and the playback
 * of a video ([AppActivity.PLAYBACK]). It keeps no key, no button, and no history of the inputs.
 */
internal class AttendedClockFeed(private val clock: AttendedClock = AttendedClock.app) : AutoCloseable {
    private var lastMouse: Point? = null
    private val inputListener = AWTEventListener(::eventDispatched)
    private val stopActivities = AppActivities.listen(::activitiesChanged)

    init {
        activitiesChanged(AppActivities.current())
        Toolkit.getDefaultToolkit().addAWTEventListener(
            inputListener,
            AWTEvent.KEY_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK,
        )
    }

    private fun activitiesChanged(activities: Set<AppActivity>) = clock.playing(AppActivity.PLAYBACK in activities)

    internal fun eventDispatched(event: AWTEvent) {
        if (event is InputEvent && isUserInput(event)) clock.input()
    }

    /**
     * A change of the page under a mouse that does not move also gives "entered", "exited", and "moved" events. Thus
     * a mouse move counts only with a new position on the screen.
     */
    private fun isUserInput(event: InputEvent): Boolean {
        if (event !is MouseEvent) return true
        val position = event.locationOnScreen
        val moved = lastMouse.let { it != null && it != position }
        lastMouse = position
        return when (event.id) {
            MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_EXITED, MouseEvent.MOUSE_MOVED -> moved
            else -> true
        }
    }

    override fun close() {
        Toolkit.getDefaultToolkit().removeAWTEventListener(inputListener)
        stopActivities()
        clock.playing(false)
    }
}
