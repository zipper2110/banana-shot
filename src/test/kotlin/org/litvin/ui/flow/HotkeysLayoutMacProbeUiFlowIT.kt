package org.litvin.ui.flow

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.litvin.ui.flow.driver.MacKeyboard
import java.awt.AWTEvent
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import java.awt.Robot
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.ActionEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.util.Collections
import java.util.concurrent.TimeUnit
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.KeyStroke

/**
 * B-89, step 1 on macOS: the key events of the letter keys with the Russian input source. java.awt.Robot presses
 * by the hardware key code, so macOS gives the characters of the selected source. It writes the key code, the
 * extended key code, the character and the window bindings that fire, alone and with Shift, Ctrl and Cmd. No check
 * fails: the output is the measurement.
 */
@Disabled(
    "Run 51610698768: the probe window did not get the focus, and after the probe no window of the later UI flow " +
        "tests got the focus on the macOS runner. The calls of HIToolbox from a test thread are the likely cause.",
)
class HotkeysLayoutMacProbeUiFlowIT {
    private val letters = ('A'..'Z').toList()
    private val prefixes = listOf("" to 0, "shift " to KeyEvent.VK_SHIFT, "ctrl " to KeyEvent.VK_CONTROL, "meta " to KeyEvent.VK_META)

    @Test
    @Timeout(value = 4, unit = TimeUnit.MINUTES)
    fun `the key events of the letter keys with the Russian input source`() {
        assumeTrue(MacKeyboard.available, "only macOS has the input sources of HIToolbox")
        val out = mutableListOf<String>()
        out += "current ${MacKeyboard.current()}; Russian installed: ${MacKeyboard.RUSSIAN in MacKeyboard.installed()}"
        val events = Collections.synchronizedList(mutableListOf<String>())
        val fired = Collections.synchronizedList(mutableListOf<String>())
        lateinit var frame: JFrame
        lateinit var panel: JPanel
        onEdt {
            panel = JPanel().apply { name = "probe-panel"; isFocusable = true }
            for (letter in letters) for ((prefix, _) in prefixes) {
                val stroke = "$prefix$letter"
                panel.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), stroke)
                panel.actionMap.put(stroke, object : AbstractAction() {
                    override fun actionPerformed(e: ActionEvent?) { fired += stroke }
                })
            }
            frame = JFrame("layout probe").apply {
                name = "layout-probe"
                contentPane.add(panel)
                setSize(600, 300)
                setLocationRelativeTo(null)
                isVisible = true
            }
        }
        val listener = AWTEventListener { event ->
            val key = event as? KeyEvent ?: return@AWTEventListener
            when (key.id) {
                KeyEvent.KEY_PRESSED -> if (key.keyCode !in prefixes.map { it.second }) {
                    events += "code=0x${Integer.toHexString(key.keyCode)} ext=0x${Integer.toHexString(key.extendedKeyCode)} char=${charText(key.keyChar)}"
                }
                KeyEvent.KEY_TYPED -> events += "T=${charText(key.keyChar)}"
            }
        }
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.KEY_EVENT_MASK)
        val robot = Robot()
        try {
            focusWindow(robot, frame)
            onEdt { panel.requestFocusInWindow() }
            Thread.sleep(200)
            fun measure(name: String) {
                out += "== $name: source ${MacKeyboard.current()}, focus ${onEdt { KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner?.name }}"
                for ((prefix, modifier) in prefixes) {
                    val row = letters.joinToString("; ") { letter ->
                        events.clear(); fired.clear()
                        if (modifier != 0) robot.keyPress(modifier)
                        robot.keyPress(letter.code); robot.keyRelease(letter.code)
                        if (modifier != 0) robot.keyRelease(modifier)
                        Thread.sleep(40); robot.waitForIdle(); onEdt { }
                        "$letter ${events.joinToString(" ")} bind=${fired.toList()}"
                    }
                    out += "$name ${prefix.ifEmpty { "none " }}: $row"
                }
            }
            measure("default source")
            val russian = MacKeyboard.withSource(MacKeyboard.RUSSIAN) { measure("Russian") }
            if (russian == null) out += "the runner has no source ${MacKeyboard.RUSSIAN}"
            out += "source after the test: ${MacKeyboard.current()}"
        } catch (failure: Throwable) {
            out += "failure: $failure"
        } finally {
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener)
            onEdt { frame.dispose() }
            println(out.joinToString("\n") { "LAYOUT-MAC $it" })
        }
    }

    private fun charText(c: Char) = if (c == KeyEvent.CHAR_UNDEFINED) "none" else if (c.code < 32) "^" + Integer.toHexString(c.code) else "'$c'(${Integer.toHexString(c.code)})"

    private fun focusWindow(robot: Robot, frame: JFrame) {
        val end = System.currentTimeMillis() + 8_000
        while (!onEdt { frame.isFocused }) {
            check(System.currentTimeMillis() < end) { "the probe window does not get the focus" }
            onEdt { frame.toFront(); frame.requestFocus() }
            val p = onEdt { frame.locationOnScreen.let { java.awt.Point(it.x + 300, it.y + 150) } }
            robot.mouseMove(p.x, p.y)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            Thread.sleep(300)
        }
    }

    private fun <T> onEdt(block: () -> T): T {
        if (EventQueue.isDispatchThread()) return block()
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }
}
