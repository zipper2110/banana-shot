package org.litvin.ui.tabs.points.detect

import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.awt.event.WindowEvent
import javax.swing.JFrame
import kotlin.test.Test
import kotlin.test.assertEquals

/** Detection steps: the active time of one open of the review. */
class ReviewActiveTimeTest {
    private var now = 0L

    @Test
    fun `counts only the time while the window is the active window`() {
        if (GraphicsEnvironment.isHeadless()) return
        EventQueue.invokeAndWait {
            val frame = JFrame()
            try {
                val time = ReviewActiveTime { now }
                time.start(frame)
                frame.dispatchEvent(WindowEvent(frame, WindowEvent.WINDOW_ACTIVATED))
                now += 90_000_000_000L
                frame.dispatchEvent(WindowEvent(frame, WindowEvent.WINDOW_DEACTIVATED))
                now += 600_000_000_000L
                frame.dispatchEvent(WindowEvent(frame, WindowEvent.WINDOW_ACTIVATED))
                now += 30_500_000_000L
                assertEquals(120, time.stop())
                // After the stop, the window events count nothing
                frame.dispatchEvent(WindowEvent(frame, WindowEvent.WINDOW_ACTIVATED))
                now += 10_000_000_000L
                assertEquals(120, time.stop())
            } finally {
                frame.dispose()
            }
        }
    }

    @Test
    fun `no window gives 0 seconds`() {
        assertEquals(0, ReviewActiveTime { now }.apply { start(null) }.stop())
    }
}
