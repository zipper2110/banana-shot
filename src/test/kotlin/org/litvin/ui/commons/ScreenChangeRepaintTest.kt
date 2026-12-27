package org.litvin.ui.commons

import java.awt.EventQueue
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The user (2026-12-28): a window paints itself fully again one time after a change of its screen. */
class ScreenChangeRepaintTest {
    private val laptop = ScreenChangeRepaint.ScreenState(Rectangle(0, 0, 1536, 960), 1.25, 1.25)
    private val monitor = ScreenChangeRepaint.ScreenState(Rectangle(1536, 0, 3840, 2160), 1.5, 1.5)

    @Test
    fun `many changes of the screen give one repaint, with the screen before and after and the count`() {
        var screen = laptop
        val settled = mutableListOf<Triple<ScreenChangeRepaint.ScreenState?, ScreenChangeRepaint.ScreenState?, Int>>()
        EventQueue.invokeAndWait {
            val debounce = ScreenChangeRepaint.Debounce({ screen }) { before, now, changes -> settled += Triple(before, now, changes) }
            assertFalse(debounce.pending)
            // Windows sends several changes when a monitor comes or goes
            repeat(4) { debounce.changed() }
            screen = monitor
            debounce.changed()
            assertTrue(debounce.pending)
            assertEquals(emptyList(), settled)                                   // no repaint before the changes stop
            debounce.settle()                                                    // the timer: no change for 300 ms
            debounce.settle()
            assertFalse(debounce.pending)
            debounce.stop()
        }
        assertEquals<List<Any?>>(listOf(Triple(laptop, monitor, 5)), settled)
    }

    @Test
    fun `the next change compares with the screen of the last repaint`() {
        var screen = laptop
        val settled = mutableListOf<Pair<ScreenChangeRepaint.ScreenState?, ScreenChangeRepaint.ScreenState?>>()
        EventQueue.invokeAndWait {
            val debounce = ScreenChangeRepaint.Debounce({ screen }) { before, now, _ -> settled += before to now }
            screen = monitor
            debounce.changed()
            debounce.settle()
            screen = laptop
            debounce.changed()
            debounce.settle()
            debounce.stop()
        }
        assertEquals<List<Any?>>(listOf(laptop to monitor, monitor to laptop), settled)
    }

    @Test
    fun `the log text names the bounds and the scale`() {
        assertEquals("1536,0 3840x2160 at 150 %", monitor.toString())
        assertEquals("0,0 100x100 at 125 % / 150 %", ScreenChangeRepaint.ScreenState(Rectangle(0, 0, 100, 100), 1.25, 1.5).toString())
    }

    @Test
    fun `a window on the monitor that is gone moves to the middle of the laptop screen, and a window on a screen stays`() {
        val screens = listOf(Rectangle(0, 0, 1536, 960))
        val usable = Rectangle(0, 0, 1536, 912)
        // The window was on the external monitor at the right
        assertEquals(Rectangle(368, 156, 800, 600), ScreenChangeRepaint.placeOnScreen(Rectangle(2000, 100, 800, 600), screens, usable))
        // A window larger than the laptop screen gets the size of the usable area
        assertEquals(usable, ScreenChangeRepaint.placeOnScreen(Rectangle(2000, 0, 3840, 2100), screens, usable))
        // A title bar that shows 80 px or more stays where it is
        assertNull(ScreenChangeRepaint.placeOnScreen(Rectangle(1400, 100, 800, 600), screens, usable))
        // A maximized window has its top a few pixels above the screen: it stays
        assertNull(ScreenChangeRepaint.placeOnScreen(Rectangle(-8, -8, 1552, 928), screens, usable))
        // Only 20 px of the title bar on the screen: the user cannot take it, so it moves
        assertEquals(Rectangle(368, 156, 800, 600), ScreenChangeRepaint.placeOnScreen(Rectangle(1516, 100, 800, 600), screens, usable))
    }
}
