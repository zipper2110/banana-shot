package org.litvin.ui.commons

import java.awt.Font
import javax.swing.JLabel
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FullTextLabelTest {
    @Test
    fun `the preferred width holds the painted text width, also with an icon`() {
        // 2026-12-28: the dock of the review cut the last letter of "30 из 38 розыгрышей"
        val font = Font(Font.SANS_SERIF, Font.PLAIN, 12)
        listOf("Осталось проверить: 30 из 38 розыгрышей", "Noch durchzusehen: 30 von 38 Punkten", "1").forEach { text ->
            val label = FullTextLabel(text).apply { this.font = font }
            val plain = JLabel(text).apply { this.font = font }
            assertTrue(label.preferredSize.width >= ceil(UiKit.textWidth(text, font)).toInt(), text)
            assertTrue(label.preferredSize.width >= plain.preferredSize.width, text)
            assertEquals(plain.preferredSize.height, label.preferredSize.height, text)
        }
    }

    @Test
    fun `an empty label and an HTML label keep the width of JLabel`() {
        val font = Font(Font.SANS_SERIF, Font.PLAIN, 12)
        listOf("", "<html>a <b>b</b></html>").forEach { text ->
            assertEquals(JLabel(text).apply { this.font = font }.preferredSize, FullTextLabel(text).apply { this.font = font }.preferredSize)
        }
    }

    @Test
    fun `an ellipsis label ends a long text with an ellipsis inside the label and keeps the full text`() {
        // 2026-12-28: the warning of the run showed "...points of this dou" with no ellipsis
        val font = Font(Font.SANS_SERIF, Font.PLAIN, 12)
        val long = "The court was found on only 5 of 49 points of this doubles match. Most points have no server and no serve side."
        val label = EllipsisLabel(long).apply {
            this.font = font
            iconTextGap = 6
            setSize(300, 16)
        }
        val shown = label.fittedText()
        assertTrue(shown.endsWith("\u2026"), shown)
        assertTrue(long.startsWith(shown.dropLast(1).trimEnd()), shown)
        assertTrue(ceil(UiKit.textWidth(shown, font)) < 300, shown)
        assertEquals(long, label.text)
        label.setSize(2000, 16)
        assertEquals(long, label.fittedText())
    }

    @Test
    fun `an ellipsis label at its preferred width shows its full text, also after a new text`() {
        // 2026-12-30: the review at 2000 px showed "Detected: no win…" with free space at its right
        val label = EllipsisLabel().apply { this.font = UiKit.font(12.5f) }
        listOf(
            "Detected: no winner",
            "Winner changed after the new bounds: Dima → Oksana. Check it. · counting again… · The game fits if Dima won this point.",
            "Detected: Oksana · likely",
        ).forEach { text ->
            label.text = text
            label.size = label.preferredSize
            assertEquals(text, label.fittedText(), text)
        }
    }
}
