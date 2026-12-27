package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.litvin.ui.commons.UiKit
import java.awt.Color
import java.awt.image.BufferedImage

class WarningSignTest {
    @Test
    fun `the tip, the base and the exclamation mark have the same axis at each screen scale`() {
        for (scale in listOf(1.0, 1.25, 1.5, 2.0, 2.5)) {
            val image = BufferedImage((25 * scale).toInt(), (24 * scale).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics().apply { scale(scale, scale) }
            val g2 = UiKit.smooth(g)
            WarningSign.paint(g2, 4.0, 12.0, Color.RED, Color.GREEN)
            g2.dispose()
            g.dispose()
            fun value(x: Int, y: Int, shift: Int) = (image.getRGB(x, y) shr shift) and 255

            /** The middle of the color in the rows [ys], in pixels of the sign. */
            fun middle(shift: Int, ys: IntRange): Double {
                var sum = 0.0
                var weight = 0.0
                for (y in ys) for (x in 0 until image.width) value(x, y, shift).let { sum += it * (x + 0.5); weight += it }
                return sum / weight / scale - 4.0
            }
            val rows = 0 until image.height
            val first = rows.first { y -> (0 until image.width).any { value(it, y, 16) > 0 } }
            val axis = WarningSign.WIDTH / 2.0
            assertEquals(axis, middle(8, rows), 0.1, "the exclamation mark, scale $scale")
            assertEquals(axis, middle(16, first..first + 1), 0.1, "the tip, scale $scale")
            assertEquals(axis, middle(16, rows), 0.1, "the triangle, scale $scale")
        }
    }
}
