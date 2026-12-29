package org.litvin.app

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.AppInfo
import org.litvin.autodetect.DetectState
import org.litvin.export.RenderRunResult
import org.litvin.i18n.tr
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import java.awt.SystemTray
import java.awt.Taskbar
import java.awt.TrayIcon
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.JFrame
import javax.swing.Timer

/**
 * Tells the user that a detection or an export ended while the user works in a different app. Both can take a long
 * time. It does nothing while a window of the app is active, because the app itself shows the result, and nothing for
 * a run that the user canceled. The text has no name of a project or a file, because other people can see the screen.
 */
internal class FinishNotice(
    private val appIsActive: () -> Boolean,
    private val show: (text: String, failed: Boolean) -> Unit,
) {
    /** True after a running state. A saved result that the app only opens is not the end of a run. */
    private var detecting = false

    fun onExport(result: RenderRunResult) = when (result) {
        is RenderRunResult.Completed -> tell(tr("notice.export.done"), failed = false)
        is RenderRunResult.Failed -> tell(tr("notice.export.failed"), failed = true)
        RenderRunResult.Canceled -> Unit
    }

    @Synchronized
    fun onDetect(state: DetectState) {
        if (state is DetectState.Running) {
            detecting = true
            return
        }
        if (!detecting) return
        detecting = false
        when (state) {
            is DetectState.Finished -> tell(tr("notice.detect.done"), failed = false)
            // A run that the user canceled has no message.
            is DetectState.Failed -> if (state.message != null) tell(tr("notice.detect.failed"), failed = true)
            else -> Unit
        }
    }

    private fun tell(text: String, failed: Boolean) = EventQueue.invokeLater { if (!appIsActive()) show(text, failed) }

    companion object {
        private val logger = KotlinLogging.logger {}

        /** Windows removes the message together with the tray icon, so the icon stays for this time. */
        private const val TRAY_ICON_MS = 30_000

        fun of(frame: JFrame) = FinishNotice(
            appIsActive = { KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow != null },
            show = { text, failed ->
                runCatching { requestAttention(frame) }.onFailure { logger.warn(it) { "Cannot request the attention of the user" } }
                runCatching { showMessage(frame, text, failed) }.onFailure { logger.warn(it) { "Cannot show the message" } }
            },
        )

        /** Windows: the taskbar button flashes. macOS: the Dock icon jumps one time. */
        private fun requestAttention(frame: JFrame) {
            if (!Taskbar.isTaskbarSupported()) return
            val taskbar = Taskbar.getTaskbar()
            if (taskbar.isSupported(Taskbar.Feature.USER_ATTENTION_WINDOW)) taskbar.requestWindowUserAttention(frame)
            else if (taskbar.isSupported(Taskbar.Feature.USER_ATTENTION)) taskbar.requestUserAttention(true, false)
        }

        /** Windows shows the message of a tray icon as a notification. On macOS, the Dock icon is the only sign. */
        private fun showMessage(frame: JFrame, text: String, failed: Boolean) {
            if (MacIntegration.isMac() || !SystemTray.isSupported()) return
            val image = frame.iconImages.firstOrNull() ?: return
            val tray = SystemTray.getSystemTray()
            val icon = TrayIcon(image, AppInfo.NAME).apply { isImageAutoSize = true }
            val timer = Timer(TRAY_ICON_MS, null).apply { isRepeats = false }
            val onActivated = object : WindowAdapter() {
                override fun windowActivated(event: WindowEvent) = remove()

                fun remove() {
                    timer.stop()
                    frame.removeWindowListener(this)
                    tray.remove(icon)
                }
            }
            icon.addActionListener { frame.toFront() }
            timer.addActionListener { onActivated.remove() }
            tray.add(icon)
            frame.addWindowListener(onActivated)
            timer.start()
            icon.displayMessage(AppInfo.NAME, text, if (failed) TrayIcon.MessageType.WARNING else TrayIcon.MessageType.INFO)
        }
    }
}
