package org.litvin.ui.commons

import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The user (2026-12-28): with a trim, the seek bar of the Colors and Transform sub-tabs shows only the trimmed part.
 * The change points outside the trim stay; "Previous" and "Next" skip them, and the card names an active change point
 * that the bar does not show.
 */
class ChangePointsTrimWindowTest {
    private val times = listOf(2_000L, 12_000L, 18_000L, 40_000L)
    private val trim = 10_000L..30_000L

    @Test
    fun `previous and next skip the change points outside the trim, and the active one can be before the trim`() {
        val atStart = ChangePointsState(times, 10_000L, trim)
        assertEquals(0, atStart.activeIndex)                     // 2 s, before the trim, sets the values at the start
        assertTrue(atStart.activeOutsideWindow)
        assertTrue(atStart.canRemove)
        assertNull(atStart.previousMs)                           // not 2 s: the playhead stays in the trim
        assertEquals(12_000L, atStart.nextMs)

        val atEnd = ChangePointsState(times, 30_000L, trim)
        assertEquals(18_000L, atEnd.previousMs)
        assertNull(atEnd.nextMs)                                 // not 40 s
        assertFalse(atEnd.activeOutsideWindow)
    }

    @Test
    fun `without a trim nothing changes`() {
        val state = ChangePointsState(times, 10_000L)
        assertEquals(2_000L, state.previousMs)
        assertEquals(12_000L, state.nextMs)
        assertFalse(state.activeOutsideWindow)
        assertEquals(40_000L, ChangePointsState(times, 30_000L).nextMs)
    }

    @Test
    fun `the card names an active change point outside the trim and counts all change points`() {
        SwingUtilities.invokeAndWait {
            val card = ChangePointsCard("test", "", {}, {}, {}, {})
            card.render(ChangePointsState(times, 10_000L, trim))
            assertEquals("Change point 1 of 4, at 00:00:02, outside the trim", card.statusLabel.text)
            assertTrue(card.removeButton.isEnabled)
            assertFalse(card.previousButton.isEnabled)
            card.render(ChangePointsState(times, 20_000L, trim))
            assertEquals("Change point 3 of 4, at 00:00:18", card.statusLabel.text)
        }
    }
}
