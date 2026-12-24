package org.litvin.ui.flow

import org.litvin.ui.flow.driver.WindowsKeyboard
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import java.awt.Robot
import java.awt.Window
import java.awt.event.ActionEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.util.Collections
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.KeyStroke
import kotlin.system.exitProcess

/**
 * B-89, step 1: a new JVM that makes the Russian layout active before AWT starts, as for a user with Russian as the
 * default layout. It presses the letter keys in a frame, in a second frame and in a dialog that open with Russian
 * active, and after the changes Russian -> US -> Russian. [HotkeysLayoutStartProbeUiFlowIT] starts it.
 */
object LayoutAtStartProbeMain {
    private val fired = Collections.synchronizedList(mutableListOf<String>())
    private val pressed = Collections.synchronizedList(mutableListOf<String>())

    @JvmStatic
    fun main(args: Array<String>) {
        val (old, loadedNow) = WindowsKeyboard.activateForProcess(WindowsKeyboard.RUSSIAN)
        val out = mutableListOf("before ${old}, now ${WindowsKeyboard.layoutOfThread()} (main thread, before AWT)")
        var code = 0
        try {
            java.awt.Toolkit.getDefaultToolkit().addAWTEventListener({ e ->
                val key = e as KeyEvent
                if (key.id == KeyEvent.KEY_PRESSED && key.keyCode !in setOf(KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL)) {
                    pressed += "code=0x${Integer.toHexString(key.keyCode)} ext=0x${Integer.toHexString(key.extendedKeyCode)} char=${key.keyChar.code}"
                }
            }, java.awt.AWTEvent.KEY_EVENT_MASK)
            val robot = Robot()
            val frame = onEdt { window(JFrame("start probe 1"), "frame-1") }
            out += probe(robot, frame, "frame-1 (opened with Russian)")
            val second = onEdt { window(JFrame("start probe 2"), "frame-2") }
            out += probe(robot, second, "frame-2 (opened later)")
            val dialog = onEdt { window(JDialog(frame, "start probe dialog", false), "dialog") }
            out += probe(robot, dialog, "dialog (opened later)")
            WindowsKeyboard.activate(frame, WindowsKeyboard.US)
            out += probe(robot, frame, "frame-1 after Russian -> US")
            WindowsKeyboard.activate(frame, WindowsKeyboard.RUSSIAN)
            out += probe(robot, frame, "frame-1 after US -> Russian")
            onEdt { listOf(frame, second, dialog).forEach { it.dispose() } }
        } catch (failure: Throwable) {
            out += "failure: $failure"
            code = 1
        } finally {
            WindowsKeyboard.activateForProcess(WindowsKeyboard.US)
            if (loadedNow) WindowsKeyboard.unload(WindowsKeyboard.RUSSIAN)
            out += "end: ${WindowsKeyboard.layoutOfThread()}"
            println(out.joinToString("\n") { "LAYOUT-START $it" })
        }
        exitProcess(code)
    }

    private fun <W : Window> window(window: W, name: String): W = window.apply {
        this.name = name
        val panel = JPanel().apply { this.name = "$name-panel"; isFocusable = true }
        for (letter in 'A'..'Z') for (prefix in listOf("", "ctrl ")) {
            val stroke = "$prefix$letter"
            panel.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), stroke)
            panel.actionMap.put(stroke, object : AbstractAction() {
                override fun actionPerformed(e: ActionEvent?) { fired += stroke }
            })
        }
        (this as javax.swing.RootPaneContainer).contentPane.add(panel)
        setSize(500, 300)
        setLocationRelativeTo(null)
        isVisible = true
    }

    private fun probe(robot: Robot, window: Window, what: String): String {
        val end = System.currentTimeMillis() + 5_000
        while (!onEdt { window.isFocused }) {
            check(System.currentTimeMillis() < end) { "$what does not get the focus" }
            onEdt { window.toFront(); window.requestFocus() }
            val p = onEdt { window.locationOnScreen.let { java.awt.Point(it.x + 250, it.y + 10) } }
            robot.mouseMove(p.x, p.y); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            Thread.sleep(200)
        }
        val panel = onEdt { (window as javax.swing.RootPaneContainer).contentPane.getComponent(0) }
        onEdt { panel.requestFocusInWindow() }
        Thread.sleep(150)
        val layout = WindowsKeyboard.layoutOf(window)
        val results = listOf(false, true).joinToString(" | ") { ctrl ->
            val missing = ('A'..'Z').filter { letter ->
                fired.clear(); pressed.clear()
                WindowsKeyboard.press(WindowsKeyboard.scanCode(letter.code), ctrl = ctrl)
                Thread.sleep(40); robot.waitForIdle(); onEdt { }
                fired.toList() != listOf((if (ctrl) "ctrl " else "") + letter)
            }
            "${if (ctrl) "ctrl" else "plain"}: missing $missing, last event ${pressed.lastOrNull()}"
        }
        val owner = onEdt { KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner?.name }
        return "$what: layout $layout, focus $owner; $results"
    }

    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }
}
