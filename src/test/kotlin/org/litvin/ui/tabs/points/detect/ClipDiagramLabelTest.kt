package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** S3 (2026-12-23): the time of a short part of the clip picture is never cut off. */
class ClipDiagramLabelTest {
    private val place = ClipDiagram.Companion::labelPlace

    @Test
    fun `a time that fits goes on its part`() {
        // 2 s of a 400 px bar: a part of 72 px, a time of 30 px
        assertEquals(ClipDiagram.LabelPlace(21f, true), place(0f, 72f, true, 180f, 220f, 30f))
        assertEquals(ClipDiagram.LabelPlace(349f, true), place(328f, 72f, false, 180f, 220f, 30f))
    }

    @Test
    fun `a time that does not fit goes on the rally next to its part`() {
        // 0.5 s of a 300 px bar: a part of 13.5 px, "0,5 с" of 26 px (the fault of the Russian UI)
        assertEquals(ClipDiagram.LabelPlace(17.5f, false), place(0f, 13.5f, true, 130f, 170f, 26f))
        assertEquals(ClipDiagram.LabelPlace(256.5f, false), place(286.5f, 13.5f, false, 130f, 170f, 26f))
    }

    @Test
    fun `a time that touches the rally text is not shown`() {
        assertNull(place(0f, 13.5f, true, 40f, 80f, 26f))
        assertNull(place(286.5f, 13.5f, false, 220f, 260f, 26f))
    }
}
