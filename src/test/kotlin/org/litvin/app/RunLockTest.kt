package org.litvin.app

import org.junit.jupiter.api.Test
import org.litvin.i18n.tr
import org.litvin.ui.UiStyles
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The run lock (the user, 2026-12-17): the sidebar buttons of the other tabs do nothing while a detection runs. */
class RunLockTest {
    @Test
    fun `a locked button is grey, shows the lock tooltip and does nothing, and the end of the run opens it again`() = edt {
        var clicks = 0
        val points = UiStyles.sidebarButton("Points", UiStyles.moreIcon()) { clicks++ }.apply { toolTipText = "Points tip" }
        val openIcon = points.icon
        val lock = RunLock("detect") { listOf(points) }

        lock.set(true)
        assertTrue(lock.on)
        assertTrue(points.locked)
        assertEquals(tr("nav.locked.tooltip"), points.toolTipText)
        assertNotSame(openIcon, points.icon)
        points.doClick()
        assertEquals(0, clicks)

        lock.set(false)
        assertFalse(points.locked)
        assertEquals("Points tip", points.toolTipText)
        assertSame(openIcon, points.icon)
        points.doClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `while a detection runs, the app shows only the open tab and the tab that shows now`() {
        val lock = RunLock("detect") { emptyList() }
        assertTrue(lock.allows("points", "detect"))
        edt { lock.set(true) }
        assertFalse(lock.allows("points", "detect"))
        assertFalse(lock.allows("projects", "detect"))
        assertTrue(lock.allows("detect", "points"))
        // The tab that showed when the run started stays
        assertTrue(lock.allows("points", "points"))
        edt { lock.set(false) }
        assertTrue(lock.allows("export", "detect"))
    }

    private fun edt(action: () -> Unit) = SwingUtilities.invokeAndWait(action)
}
