package org.litvin.ui.commons

import org.litvin.ui.UiStyles
import java.awt.Component
import java.awt.Container
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import javax.swing.AbstractButton
import javax.swing.JComponent
import javax.swing.SwingUtilities

/**
 * The focus after a mouse click (B-88, the manager, 2026-12-24): a mouse click on a control that is not a text field
 * must not leave the focus on the control where the page has hotkeys. A focused button takes Space, and a sidebar in a
 * scroll pane takes the arrow keys. Tab still goes to each button, and Space then presses the button that has the focus.
 */
internal object PageFocus {
    /**
     * After a tab opens: gives the focus to [page] when the focus is not in it, for example on the sidebar button that
     * the user clicked. A page that puts the focus on its own part (the video of the Points tab, the step of the Detect
     * tab) keeps it: the check runs after the focus requests of the page.
     */
    fun afterOpen(page: () -> JComponent?) {
        // Two turns of the event queue: the page can request the focus in its own invokeLater, and the focus events
        // of that request come after it
        EventQueue.invokeLater { EventQueue.invokeLater { page()?.let(::move) } }
    }

    /** True when the focus owner [owner] must go into [page] after the page opened. */
    fun needsMove(owner: Component?, page: Component): Boolean =
        owner == null || owner is UiStyles.SidebarButton || !SwingUtilities.isDescendingFrom(owner, page)

    /**
     * Makes each button under [root] keep the focus where it is on a mouse click. Tab still goes to the buttons. Use it
     * in a window where Space and the arrow keys control a video.
     */
    fun noFocusOnClick(root: Container) {
        descendants(root).filterIsInstance<AbstractButton>().forEach { it.isRequestFocusEnabled = false }
    }

    private fun move(page: JComponent) {
        if (!page.isShowing) return
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
        // The focus in another window, for example a dialog that the tab opened, stays there
        if (owner != null && SwingUtilities.getWindowAncestor(owner) !== SwingUtilities.getWindowAncestor(page)) return
        if (!needsMove(owner, page)) return
        page.isFocusable = true
        page.requestFocusInWindow()
    }

    private fun descendants(root: Component): Sequence<Component> = sequence {
        yield(root)
        if (root is Container) root.components.forEach { yieldAll(descendants(it)) }
    }
}
