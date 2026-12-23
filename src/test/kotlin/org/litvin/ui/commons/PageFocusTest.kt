package org.litvin.ui.commons

import org.litvin.ui.UiStyles
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** B-88: the focus after a mouse click. The UI flow suite (HotkeysTabsUiFlowIT) checks it in the real window. */
class PageFocusTest {
    @Test
    fun `the focus goes into the page from a sidebar button, from outside the page, and from no owner`() = onEdt {
        val page = JPanel()
        val inside = JButton("Save").also(page::add)
        val sidebar = UiStyles.SidebarButton("Thumbnail", UiStyles.thumbnailIcon())
        val outside = JButton("Other")
        assertTrue(PageFocus.needsMove(sidebar, page), "a sidebar button")
        assertTrue(PageFocus.needsMove(outside, page), "a control outside the page")
        assertTrue(PageFocus.needsMove(null, page), "no focus owner")
        assertFalse(PageFocus.needsMove(inside, page), "a part of the page keeps the focus that the page gave it")
        assertFalse(PageFocus.needsMove(page, page), "the page itself")
    }

    @Test
    fun `a click on a button keeps the focus where it is, and Tab still goes to the button`() = onEdt {
        val root = JPanel()
        val button = JButton("Previous")
        val field = JTextField()
        root.add(JPanel().apply { add(button) })
        root.add(field)
        PageFocus.noFocusOnClick(root)
        assertFalse(button.isRequestFocusEnabled, "a click does not take the focus")
        assertTrue(button.isFocusable, "Tab goes to the button")
        assertTrue(field.isRequestFocusEnabled, "a click in a text field gives it the focus")
    }

    private fun onEdt(block: () -> Unit) {
        var failure: Throwable? = null
        SwingUtilities.invokeAndWait { try { block() } catch (t: Throwable) { failure = t } }
        failure?.let { throw it }
    }
}
