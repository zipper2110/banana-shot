package org.litvin.ui.commons

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The user, 2026-12-16: the Points tab and the Colors & Transform tab share the last video position. */
class SharedPlayheadTest {
    @Test
    fun `the last tab that the user leaves gives the position, and a project change resets it`() {
        val playhead = SharedPlayhead()
        assertNull(playhead.position)
        playhead.leave(12_000L)
        assertEquals(12_000L, playhead.position)
        playhead.leave(4_000L)
        assertEquals(4_000L, playhead.position)
        playhead.leave(-5L)
        assertEquals(0L, playhead.position)
        playhead.reset()
        assertNull(playhead.position)
    }

    @Test
    fun `a position outside the range of a tab goes to the nearest end`() {
        assertEquals(5_000L, SharedPlayhead.clamp(5_000L, 3_000L, 8_000L))
        assertEquals(3_000L, SharedPlayhead.clamp(1_000L, 3_000L, 8_000L))
        assertEquals(8_000L, SharedPlayhead.clamp(9_000L, 3_000L, 8_000L))
        assertEquals(90_000L, SharedPlayhead.clamp(90_000L, 0L, null))       // the length is not known yet
        assertEquals(3_000L, SharedPlayhead.clamp(1_000L, 3_000L, 2_000L))   // no range: only the start counts
    }
}
