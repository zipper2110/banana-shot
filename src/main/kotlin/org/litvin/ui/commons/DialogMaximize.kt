package org.litvin.ui.commons

import com.formdev.flatlaf.ui.FlatRootPaneUI
import com.formdev.flatlaf.ui.FlatTitlePane
import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import javax.swing.JDialog
import javax.swing.JRootPane

/**
 * The maximize button in the title bar of a dialog on Windows. Java and FlatLaf give this button only to a frame, but
 * only a dialog can be modal. Windows does the maximize itself, so a double-click on the title bar, Win+Up and the
 * drag of the title bar work as in the main window. On macOS and Linux, the system draws the title bar of a dialog.
 */
internal object DialogMaximize {
    /** Gives [dialog] the button. Call it before the dialog opens. The button shows only while the dialog is resizable. */
    fun install(dialog: JDialog) {
        if (!Platform.isWindows() || dialog.rootPane.ui !is FlatRootPaneUI) return
        dialog.rootPane.setUI(RootPaneUi())
    }

    private class RootPaneUi : FlatRootPaneUI() {
        override fun createTitlePane(): FlatTitlePane = TitlePane(rootPane)
    }

    /** The title bar of FlatLaf with the maximize and restore buttons, which FlatLaf makes but adds only for a frame. */
    private class TitlePane(root: JRootPane) : FlatTitlePane(root) {
        private val resizeListener = object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent?) = updateVisibility()
        }

        override fun createButtons() {
            super.createButtons()
            maximizeButton.name = "dialog-maximize"
            restoreButton.name = "dialog-restore"
            val close = buttonPanel.getComponentZOrder(closeButton)
            buttonPanel.add(maximizeButton, close)
            buttonPanel.add(restoreButton, close + 1)
        }

        override fun addNotify() {
            super.addNotify()
            window?.let(DialogWindows::allowMaximize)
        }

        override fun installWindowListeners() {
            super.installWindowListeners()
            window?.addComponentListener(resizeListener)
        }

        override fun uninstallWindowListeners() {
            super.uninstallWindowListeners()
            window?.removeComponentListener(resizeListener)
        }

        override fun updateVisibility() {
            super.updateVisibility()
            val resizable = (window as? JDialog)?.isResizable ?: false
            val maximized = isWindowMaximized
            maximizeButton.isVisible = resizable && !maximized
            restoreButton.isVisible = resizable && maximized
        }

        override fun isWindowMaximized(): Boolean = window?.let(DialogWindows::isMaximized) ?: false

        override fun maximize() {
            window?.let { DialogWindows.show(it, WinUser.SW_MAXIMIZE) }
        }

        override fun restore() {
            window?.let { DialogWindows.show(it, WinUser.SW_RESTORE) }
        }
    }
}

/** The window functions of Windows for [DialogMaximize]. */
private object DialogWindows {
    private val logger = KotlinLogging.logger {}

    /** Sets the style that lets Windows maximize the window, for example after a double-click on its title bar. */
    fun allowMaximize(window: Window) {
        call(window) { handle ->
            val style = User32.INSTANCE.GetWindowLong(handle, WinUser.GWL_STYLE)
            User32.INSTANCE.SetWindowLong(handle, WinUser.GWL_STYLE, style or WinUser.WS_MAXIMIZEBOX)
        }
    }

    fun isMaximized(window: Window): Boolean =
        call(window) { handle ->
            User32.INSTANCE.GetWindowLong(handle, WinUser.GWL_STYLE) and WinUser.WS_MAXIMIZE != 0
        } ?: false

    fun show(window: Window, command: Int) {
        call(window) { handle -> User32.INSTANCE.ShowWindow(handle, command) }
    }

    private fun <T> call(window: Window, block: (WinDef.HWND) -> T): T? {
        if (!window.isDisplayable) return null
        return runCatching { block(WinDef.HWND(Native.getWindowPointer(window))) }
            .onFailure { logger.warn(it) { "Cannot use the window functions of Windows for a dialog." } }
            .getOrNull()
    }
}
