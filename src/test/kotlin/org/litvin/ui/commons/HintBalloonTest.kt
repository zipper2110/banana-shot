package org.litvin.ui.commons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.Rectangle

class HintBalloonTest {
    private val balloon = HintBalloon("text", HintBalloon.Placement.BELOW) {}
    private val window = Rectangle(400, 200, 540, 500)
    private val screen = Rectangle(0, 0, 1536, 864)

    @Test
    fun `a balloon under a button at the foot of a dialog goes below the dialog and does not cover the button`() {
        val y = balloon.belowY(anchorBottom = 690, height = 70, window = window, screen = screen)
        assertTrue(y >= 690, "$y")
        assertTrue(y + 70 > window.y + window.height, "$y")
    }

    @Test
    fun `a balloon stays above the taskbar`() {
        assertEquals(864 - 70, balloon.belowY(anchorBottom = 850, height = 70, window = window, screen = screen))
    }

    @Test
    fun `a balloon in the main window stays inside that window`() {
        assertEquals(700 - 70, balloon.belowY(anchorBottom = 690, height = 70, window = window, screen = null))
    }
}
