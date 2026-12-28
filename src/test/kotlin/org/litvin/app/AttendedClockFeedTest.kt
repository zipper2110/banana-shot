package org.litvin.app

import org.litvin.shared.util.AppActivities
import org.litvin.shared.util.AppActivity
import org.litvin.shared.util.AttendedClock
import java.awt.Component
import java.awt.GraphicsEnvironment
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import javax.swing.JPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AttendedClockFeedTest {
    private var now = 0L
    private val clock = AttendedClock { now }
    private val source: Component = JPanel()

    @AfterTest
    fun tearDown() = AppActivities.reset()

    @Test
    fun `a key, a click, the wheel, and a mouse move are activities`() = withFeed { feed ->
        assertEquals(120, attendedAfter { feed.eventDispatched(KeyEvent(source, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_A, 'a')) })
        assertEquals(120, attendedAfter { feed.eventDispatched(mouse(MouseEvent.MOUSE_PRESSED, 10)) })
        assertEquals(120, attendedAfter { feed.eventDispatched(mouse(MouseEvent.MOUSE_MOVED, 11)) })
        assertEquals(
            120,
            attendedAfter { feed.eventDispatched(MouseWheelEvent(source, MouseEvent.MOUSE_WHEEL, 0, 0, 5, 5, 11, 5, 0, false, 0, 3, 1)) },
        )
    }

    @Test
    fun `a page that changes under a mouse that does not move is not an activity`() = withFeed { feed ->
        feed.eventDispatched(mouse(MouseEvent.MOUSE_PRESSED, 10))
        now += HOUR
        listOf(MouseEvent.MOUSE_EXITED, MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_MOVED).forEach { id ->
            assertEquals(0, attendedAfter { feed.eventDispatched(mouse(id, 10)) })
        }
    }

    @Test
    fun `a playback is an activity until the feed closes, and an export is not`() {
        withFeed {
            assertEquals(0, attendedAfter { AppActivities.set(AppActivity.EXPORT, "job", true) })
            assertEquals(3_600, attendedAfter { AppActivities.set(AppActivity.PLAYBACK, "player", true) })
        }
        now += HOUR
        assertEquals(0, attendedAfter { AppActivities.set(AppActivity.PLAYBACK, "other", true) })
    }

    /** The attended seconds in the hour after [action]. */
    private fun attendedAfter(action: () -> Unit): Long {
        val before = clock.nanoTime()
        action()
        now += HOUR
        return (clock.nanoTime() - before) / 1_000_000_000L
    }

    private fun mouse(id: Int, screenX: Int) = MouseEvent(source, id, 0, 0, 5, 5, screenX, 5, 1, false, MouseEvent.NOBUTTON)

    private fun withFeed(test: (AttendedClockFeed) -> Unit) {
        if (GraphicsEnvironment.isHeadless()) return
        AttendedClockFeed(clock).use(test)
    }

    private companion object {
        const val HOUR = 3_600_000_000_000L
    }
}
