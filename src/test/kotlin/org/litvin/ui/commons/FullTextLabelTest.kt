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
}
