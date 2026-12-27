package org.litvin.ui.commons

import com.formdev.flatlaf.FlatDarkLaf
import com.sun.jna.Platform
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import javax.swing.JDialog
import javax.swing.JPanel
import javax.swing.JRootPane
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The maximize button in the title bar of a dialog. The dialog gets its native window, but it does not show. */
class DialogMaximizeTest {
    @Test
    fun `a resizable dialog has the maximize button before the close button`() = withDialog(resizable = true) { dialog ->
        val maximize = find(dialog.layeredPane, "dialog-maximize")
        assertTrue(maximize.isVisible, "the maximize button shows")
        assertFalse(find(dialog.layeredPane, "dialog-restore").isVisible, "the restore button shows on a normal window")
        val shown = maximize.parent.components.filter { it.isVisible }
        assertEquals(2, shown.size, "the title bar shows the maximize and close buttons")
        assertEquals(maximize, shown.first())
    }

    @Test
    fun `a dialog with a fixed size has no maximize button`() = withDialog(resizable = false) { dialog ->
        assertFalse(find(dialog.layeredPane, "dialog-maximize").isVisible)
        assertFalse(find(dialog.layeredPane, "dialog-restore").isVisible)
    }

    private fun withDialog(resizable: Boolean, check: (JDialog) -> Unit) {
        assumeTrue(Platform.isWindows(), "the system draws the title bar of a dialog")
        SwingUtilities.invokeAndWait {
            val look = UIManager.getLookAndFeel()
            UIManager.setLookAndFeel(FlatDarkLaf())
            val dialog = JDialog()
            try {
                dialog.isResizable = resizable
                dialog.contentPane = JPanel().apply { preferredSize = Dimension(400, 300) }
                DialogMaximize.install(dialog)
                dialog.rootPane.windowDecorationStyle = JRootPane.PLAIN_DIALOG
                dialog.pack()
                check(dialog)
            } finally {
                dialog.dispose()
                UIManager.setLookAndFeel(look)
            }
        }
    }

    private fun find(root: Container, name: String): Component =
        findOrNull(root, name) ?: error("No component $name")

    private fun findOrNull(root: Container, name: String): Component? = root.components.firstNotNullOfOrNull { child ->
        if (child.name == name) child else (child as? Container)?.let { findOrNull(it, name) }
    }
}
