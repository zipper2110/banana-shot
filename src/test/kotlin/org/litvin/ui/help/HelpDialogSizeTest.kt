package org.litvin.ui.help

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.awt.Dimension
import java.awt.Rectangle

/** S3 (2026-12-17): the Help window opens at most at the size of the work area. */
class HelpDialogSizeTest {
    @Test
    fun aLargeScreenGetsTheNormalSize() {
        assertEquals(Dimension(900, 650), HelpDialog.fittedSize(Rectangle(0, 0, 1536, 912)))
    }

    @Test
    fun aSmallScreenGetsTheWorkArea() {
        // 1280x700 at 125 %: the work area is about 1024 x 560 logical px
        assertEquals(Dimension(900, 560), HelpDialog.fittedSize(Rectangle(0, 0, 1024, 560)))
        assertEquals(Dimension(800, 500), HelpDialog.fittedSize(Rectangle(0, 0, 800, 500)))
    }

    @Test
    fun noScreenGetsTheNormalSize() {
        assertEquals(Dimension(900, 650), HelpDialog.fittedSize(null))
    }
}
