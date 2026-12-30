package org.litvin.ui.tabs.points.detect

import org.litvin.ui.commons.EllipsisLabel
import org.litvin.ui.commons.UiKit
import javax.swing.JLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChipLineTest {
    @Test
    fun `a line with a flex label gives the label all free space, and shortens it only when there is none`() {
        // The manager (2026-12-30): the review at 2000 px showed "Detected: no win…" with free space at its right
        val label = EllipsisLabel().apply { font = UiKit.font(12.5f) }
        val line = ChipLine(flex = label)
        line.add(JLabel("Near end: Dima"))
        line.add(JLabel("Swap players"))
        line.add(label)
        line.add(JLabel("Court image"))
        line.add(JLabel("Ball"))
        val short = "Detected: no winner"
        val long = "Winner changed after the new bounds: Dima → Oksana. Check it. · counting again… · " +
            "The game fits if Dima won this point. · Winner changed after the new bounds: Dima → Oksana. Check it."
        listOf(2000, 1280, 600, 2000).forEach { width ->
            listOf(short, long, short).forEach { text ->
                label.text = text
                line.setSize(width, line.preferredSize.height)
                line.doLayout()
                val tops = line.components.map { it.y + it.height / 2 }
                assertTrue(tops.max() - tops.min() <= 1, "one row at $width px: $text $tops")
                if (label.fittedText() != text) {
                    val free = width - line.components.maxOf { it.x + it.width }
                    assertTrue(free <= 1, "cut with $free px free at $width px: $text")
                } else {
                    assertTrue(label.width >= label.preferredSize.width, "the full text at $width px: $text")
                }
            }
        }
        label.text = short
        line.setSize(1280, line.preferredSize.height)
        line.doLayout()
        assertEquals(short, label.fittedText())
    }
}
