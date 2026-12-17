package org.litvin.ui.tabs.points.detect

import org.litvin.ui.commons.UiKit
import java.awt.Container
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A199 (S2): the fit faults of the Detect tab on small screens. */
class FocusCardFitTest {
    @Test
    fun `a part of the card that changes its height revalidates up to the page, so the page picks the density again`() {
        SwingUtilities.invokeAndWait {
            val main = JPanel()
            val card = FocusCard(null, main, null, "test-card")
            val page = FocusPage(null, card)
            // The computer check of step 1 shows its result later, and the part gets higher: main.revalidate()
            val root = generateSequence<Container>(main) { it.parent }.firstOrNull { it.isValidateRoot }
            assertFalse(root != null && SwingUtilities.isDescendingFrom(root, card), "the validate root of a part is in the card: ${root?.javaClass}")
            assertTrue(SwingUtilities.isDescendingFrom(card, page))
        }
    }

    @Test
    fun `a link of a card is as wide as its painted semibold text`() {
        SwingUtilities.invokeAndWait {
            for (text in listOf("Send feedback", "Feedback senden", "Enviar feedback", "Отправить отзыв")) {
                val link = focusLink(text, null, "test-link") {}
                val need = ceil(UiKit.textWidth(text, link.font)).toInt() + link.insets.left + link.insets.right
                assertTrue(link.preferredSize.width >= need, "\"$text\": ${link.preferredSize.width} < $need px")
            }
            val icon = focusLink("Send feedback", org.kordamp.ikonli.material2.Material2OutlinedAL.FEEDBACK, "test-link") {}
            assertNotNull(icon.icon)
            val need = ceil(UiKit.textWidth("Send feedback", icon.font)).toInt() + icon.icon.iconWidth + icon.iconTextGap
            assertTrue(icon.preferredSize.width >= need, "with the icon: ${icon.preferredSize.width} < $need px")
        }
    }
}
