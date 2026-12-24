package org.litvin.ui.flow

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.litvin.ui.flow.driver.WindowsKeyboard
import java.awt.AWTEvent
import java.awt.BorderLayout
import java.awt.Component
import java.awt.EventQueue
import java.awt.GridLayout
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
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTable
import javax.swing.JTextField
import javax.swing.KeyStroke

/**
 * B-89, step 1: measures the key events of the letter keys with the Russian layout of Windows, from real key presses
 * by scan code. It writes, for each key, the key code, the extended key code, the character, the location, and the
 * window bindings of Swing that the key starts. No check fails: the output is the measurement.
 */
class HotkeysLayoutProbeUiFlowIT {
    private val letters = ('A'..'Z').toList()

    @Test
    @Timeout(value = 4, unit = TimeUnit.MINUTES)
    fun `the key events of the letter keys with the Russian layout`() {
        assumeTrue(WindowsKeyboard.available, "only Windows can change the layout of a window here")
        val events = Collections.synchronizedList(mutableListOf<String>())
        val fired = Collections.synchronizedList(mutableListOf<String>())
        lateinit var frame: JFrame
        lateinit var panel: JPanel
        lateinit var table: JTable
        lateinit var list: JList<String>
        lateinit var field: JTextField
        onEdt {
            panel = JPanel().apply { name = "probe-panel"; isFocusable = true }
            for (letter in letters) for (prefix in listOf("", "shift ", "ctrl ")) {
                val stroke = "$prefix$letter"
                panel.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), stroke)
                panel.actionMap.put(stroke, object : AbstractAction() {
                    override fun actionPerformed(e: ActionEvent?) { fired += stroke }
                })
            }
            table = JTable(arrayOf(arrayOf<Any>("a", "b"), arrayOf<Any>("c", "d")), arrayOf<Any>("1", "2")).apply { name = "probe-table" }
            list = JList(arrayOf("alpha", "beta", "gamma")).apply { name = "probe-list" }
            field = JTextField(30).apply { name = "probe-field" }
            frame = JFrame("layout probe").apply {
                name = "layout-probe"
                layout = BorderLayout()
                add(panel, BorderLayout.CENTER)
                add(JPanel(GridLayout(1, 3)).apply { add(JScrollPane(table)); add(JScrollPane(list)); add(field) }, BorderLayout.SOUTH)
                setSize(700, 400)
                setLocationRelativeTo(null)
                isVisible = true
            }
        }
        val listener = AWTEventListener { event ->
            val key = event as? KeyEvent ?: return@AWTEventListener
            when (key.id) {
                KeyEvent.KEY_PRESSED -> events += "P code=${hex(key.keyCode)} ext=${hex(key.extendedKeyCode)} char=${charText(key.keyChar)} " +
                    "loc=${key.keyLocation} mods=${InputEvent.getModifiersExText(key.modifiersEx).ifEmpty { "-" }} to=${key.component?.name}"
                KeyEvent.KEY_TYPED -> events += "T char=${charText(key.keyChar)}"
            }
        }
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.KEY_EVENT_MASK)
        val robot = Robot()
        val out = mutableListOf<String>()
        try {
            focusWindow(robot, frame)
            for (layout in listOf(WindowsKeyboard.US, WindowsKeyboard.RUSSIAN)) {
                WindowsKeyboard.withLayout(frame, layout) {
                    out += "== layout $layout, active ${WindowsKeyboard.layoutOf(frame)}"
                    for (target in listOf<Component>(panel, table, list)) {
                        focus(target)
                        for ((mods, shift, ctrl) in listOf(Triple("none", false, false), Triple("shift", true, false), Triple("ctrl", false, true))) {
                            val row = letters.joinToString("; ") { letter ->
                                events.clear(); fired.clear()
                                WindowsKeyboard.press(WindowsKeyboard.scanCode(letter.code), shift = shift, ctrl = ctrl)
                                idle(robot)
                                val pressed = events.filter { it.startsWith("P") && "code=0x10 " !in it && "code=0x11 " !in it }
                                "$letter ${pressed.joinToString("|") { it.removePrefix("P ") }} ${events.filter { it.startsWith("T") }.joinToString("") } bind=${fired.toList()}"
                            }
                            out += "${layout} ${target.name} $mods: $row"
                        }
                    }
                    // The robot of the suite presses by virtual key
                    focus(panel)
                    val robotRow = letters.joinToString("; ") { letter ->
                        events.clear(); fired.clear()
                        robot.keyPress(letter.code); robot.keyRelease(letter.code)
                        idle(robot)
                        "$letter ${events.filter { it.startsWith("P") }.joinToString("|") { it.removePrefix("P ") }} bind=${fired.toList()}"
                    }
                    out += "$layout robot probe-panel none: $robotRow"
                    // Typing in a text field
                    onEdt { field.text = "" }
                    focus(field)
                    for (letter in "QWERTY") WindowsKeyboard.press(WindowsKeyboard.scanCode(letter.code))
                    idle(robot)
                    out += "$layout probe-field typed: '${onEdt { field.text }}'"
                }
            }
            out += "== the layout after the test: ${WindowsKeyboard.layoutOf(frame)}"
        } finally {
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener)
            onEdt { frame.dispose() }
            println(out.joinToString("\n") { "LAYOUT-PROBE $it" })
        }
    }

    private fun hex(value: Int) = "0x" + Integer.toHexString(value)

    private fun charText(c: Char) = if (c == KeyEvent.CHAR_UNDEFINED) "none" else if (c.code < 32) "^" + Integer.toHexString(c.code) else "'$c'"

    private fun focusWindow(robot: Robot, frame: JFrame) {
        val end = System.currentTimeMillis() + 5_000
        while (!onEdt { frame.isFocused }) {
            check(System.currentTimeMillis() < end) { "the probe window does not get the focus" }
            onEdt { frame.isAlwaysOnTop = true; frame.toFront(); frame.requestFocus(); frame.isAlwaysOnTop = false }
            val p = onEdt { frame.locationOnScreen.let { java.awt.Point(it.x + 350, it.y + 15) } }
            robot.mouseMove(p.x, p.y)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            Thread.sleep(200)
        }
    }

    private fun focus(target: Component) {
        val end = System.currentTimeMillis() + 3_000
        while (onEdt { KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner } !== target) {
            check(System.currentTimeMillis() < end) { "${target.name} does not get the focus" }
            onEdt { target.requestFocusInWindow() }
            Thread.sleep(50)
        }
    }

    private fun idle(robot: Robot) {
        Thread.sleep(60)
        robot.waitForIdle()
        onEdt { }
    }

    private fun <T> onEdt(block: () -> T): T {
        if (EventQueue.isDispatchThread()) return block()
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }
}
