package org.litvin.ui.flow.driver

import java.awt.Component
import java.awt.EventQueue
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.time.Duration
import java.util.concurrent.FutureTask
import javax.swing.AbstractButton
import javax.swing.JComboBox
import javax.swing.JSlider
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.text.JTextComponent

/**
 * A driver with no robot (B-88): it does not move the mouse and does not press keys of the system. The window is
 * real and has the real keyboard focus. A key press is a key event to the real focus owner, as from the keyboard. A
 * click is a mouse press, release and click on the component: the component gets the focus as from a real click.
 * The waits and the checks are the ones of [RobotSwingDriver].
 *
 * Use it where a test needs the real focus and the key bindings, but no real mouse. The window must get the focus
 * of the system: when another program keeps the focus, a key press fails with "no focus owner".
 */
class KeyEventSwingDriver private constructor(private val checks: RobotSwingDriver) : SwingUiDriver by checks {
    constructor() : this(RobotSwingDriver())

    override fun click(name: String) {
        val component = showing(name)
        check(onEdt { component.isEnabled }) { "component '$name' is not enabled" }
        activate(component)
        onEdt {
            (component as? javax.swing.JComponent)?.scrollRectToVisible(java.awt.Rectangle(0, 0, component.width, component.height))
        }
        mouseClick(component)
    }

    override fun setText(name: String, value: String) {
        val component = showing(name) as? JTextComponent ?: error("component '$name' is not a text component")
        click(name)
        waitUntil("component '$name' to gain focus") { onEdt { component.isFocusOwner } }
        // Select all, then type each character as the keyboard does
        onEdt { component.selectAll() }
        value.forEach { typeCharacter(it) }
        waitUntil("text component '$name' to contain '$value'") { onEdt { component.text } == value }
    }

    override fun setSlider(name: String, value: Int) {
        val slider = showing(name) as? JSlider ?: error("component '$name' is not a slider")
        activate(slider)
        onEdt {
            slider.requestFocusInWindow()
            slider.value = value
        }
        waitUntil("slider '$name' to have value $value") { onEdt { slider.value } == value }
    }

    override fun setSelected(name: String, selected: Boolean) {
        val button = showing(name) as? AbstractButton ?: error("component '$name' is not a button")
        if (onEdt { button.isSelected } != selected) click(name)
        waitUntil("component '$name' selected state to be $selected") { onEdt { button.isSelected } == selected }
    }

    override fun select(name: String, value: String) {
        val comboBox = showing(name) as? JComboBox<*> ?: error("component '$name' is not a combo box")
        activate(comboBox)
        onEdt {
            val index = (0 until comboBox.itemCount).firstOrNull { comboBox.getItemAt(it).toString() == value }
                ?: error("combo box '$name' has no item '$value'")
            comboBox.selectedIndex = index
        }
    }

    override fun press(keyStroke: KeyStroke) {
        val keyCode = keyStroke.keyCode.takeUnless { it == KeyEvent.VK_UNDEFINED }
            ?: KeyEvent.getExtendedKeyCodeForChar(keyStroke.keyChar.code)
        require(keyCode != KeyEvent.VK_UNDEFINED) { "KeyStroke must expose a key code: $keyStroke" }
        key(keyCode, keyStroke.modifiers, typedChar(keyCode, keyStroke.modifiers))
    }

    override fun dismissDialog(title: String, buttonText: String) {
        var button: AbstractButton? = null
        waitUntil("dialog '$title' with button '$buttonText' to be showing") {
            button = onEdt {
                Window.getWindows().filterIsInstance<java.awt.Dialog>().filter { it.isShowing && it.title == title }
                    .flatMap { descendants(it).toList() }.filterIsInstance<AbstractButton>().firstOrNull { it.text == buttonText && it.isShowing }
            }
            button != null
        }
        mouseClick(button!!)
    }

    /** The current focus owner of the system, or null when no window of this app has the focus. */
    fun focusOwner(): Component? = onEdt { KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner }

    /**
     * Posts the events of a key to the event queue, as the keyboard does. The focus manager sends each event to the
     * focus owner at the time of the event. A post does not wait: a key that opens a modal dialog does not stop the
     * test thread.
     */
    private fun key(keyCode: Int, modifiers: Int, typed: Char?) {
        val target = focusTarget()
        val time = System.currentTimeMillis()
        val char = typed ?: KeyEvent.CHAR_UNDEFINED
        post(KeyEvent(target, KeyEvent.KEY_PRESSED, time, modifiers, keyCode, char))
        if (typed != null) post(KeyEvent(target, KeyEvent.KEY_TYPED, time, modifiers, KeyEvent.VK_UNDEFINED, typed))
        post(KeyEvent(target, KeyEvent.KEY_RELEASED, time + 1, modifiers, keyCode, char))
        idle()
    }

    private fun post(event: java.awt.AWTEvent) = java.awt.Toolkit.getDefaultToolkit().systemEventQueue.postEvent(event)

    private fun typeCharacter(character: Char) {
        val shift = character.isUpperCase()
        val code = when (character) {
            ' ' -> KeyEvent.VK_SPACE
            '\n' -> KeyEvent.VK_ENTER
            else -> KeyEvent.getExtendedKeyCodeForChar(character.code).takeUnless { it == KeyEvent.VK_UNDEFINED } ?: KeyEvent.VK_UNDEFINED
        }
        key(code, if (shift) InputEvent.SHIFT_DOWN_MASK else 0, character)
    }

    /** The character of the KEY_TYPED event of a key, as the keyboard sends it. Null: the key types nothing. */
    private fun typedChar(keyCode: Int, modifiers: Int): Char? {
        if (modifiers and (InputEvent.CTRL_DOWN_MASK or InputEvent.META_DOWN_MASK or InputEvent.ALT_DOWN_MASK) != 0) return null
        val shift = modifiers and InputEvent.SHIFT_DOWN_MASK != 0
        return when (keyCode) {
            KeyEvent.VK_SPACE -> ' '
            KeyEvent.VK_ENTER -> '\n'
            KeyEvent.VK_BACK_SPACE -> '\b'
            KeyEvent.VK_ESCAPE -> 27.toChar()
            KeyEvent.VK_DELETE -> 127.toChar()
            in KeyEvent.VK_A..KeyEvent.VK_Z -> (if (shift) 'A' else 'a') + (keyCode - KeyEvent.VK_A)
            in KeyEvent.VK_0..KeyEvent.VK_9 -> if (shift) null else '0' + (keyCode - KeyEvent.VK_0)
            in KeyEvent.VK_NUMPAD0..KeyEvent.VK_NUMPAD9 -> '0' + (keyCode - KeyEvent.VK_NUMPAD0)
            KeyEvent.VK_EQUALS -> if (shift) '+' else '='
            KeyEvent.VK_MINUS -> if (shift) '_' else '-'
            else -> null
        }
    }

    private fun focusTarget(): Component {
        var owner: Component? = null
        waitUntil("a focus owner (the test window must have the focus of the system)", Duration.ofSeconds(3)) {
            owner = focusOwner()
            owner != null
        }
        return owner!!
    }

    private fun mouseClick(component: Component) {
        // Posted, not dispatched: a click that opens a modal dialog does not stop the test thread
        val (x, y) = onEdt { component.width / 2 to component.height / 2 }
        val time = System.currentTimeMillis()
        val button1 = InputEvent.BUTTON1_DOWN_MASK
        post(MouseEvent(component, MouseEvent.MOUSE_ENTERED, time, 0, x, y, 0, false, MouseEvent.NOBUTTON))
        post(MouseEvent(component, MouseEvent.MOUSE_PRESSED, time, button1, x, y, 1, false, MouseEvent.BUTTON1))
        post(MouseEvent(component, MouseEvent.MOUSE_RELEASED, time + 1, 0, x, y, 1, false, MouseEvent.BUTTON1))
        post(MouseEvent(component, MouseEvent.MOUSE_CLICKED, time + 1, 0, x, y, 1, false, MouseEvent.BUTTON1))
        idle()
    }

    /** Puts the window of [component] in front and waits for the focus of the system, as before a real click. */
    private fun activate(component: Component) {
        val window = onEdt {
            SwingUtilities.getWindowAncestor(component)?.also { owner ->
                (owner as? Frame)?.let { if (it.extendedState and Frame.ICONIFIED != 0) it.extendedState = it.extendedState and Frame.ICONIFIED.inv() }
                if (!owner.isFocused) {
                    owner.toFront()
                    owner.requestFocus()
                }
            } ?: error("component '${component.name}' has no window")
        }
        // Windows can refuse the focus to a window after a dialog or another window closed. The fallback brings it to
        // the front with the focus, as a click on the window does.
        if (!waitFor(Duration.ofSeconds(2)) { onEdt { window.isFocused } }) {
            // Windows gives the foreground only to the process of the last input. One press of Alt (no mouse) makes
            // this process that process.
            runCatching { java.awt.Robot().apply { keyPress(KeyEvent.VK_ALT); keyRelease(KeyEvent.VK_ALT); waitForIdle() } }
            onEdt {
                window.isAlwaysOnTop = true
                window.toFront()
                window.requestFocus()
                window.isAlwaysOnTop = false
            }
        }
        if (!waitFor(Duration.ofSeconds(2)) { onEdt { window.isFocused } }) {
            // The second fallback: minimize and restore the frame. Windows activates a restored window.
            onEdt { (window as? Frame)?.let { it.extendedState = Frame.ICONIFIED; it.extendedState = Frame.NORMAL; it.toFront() } }
        }
        if (!waitFor(Duration.ofSeconds(5)) { onEdt { window.isFocused } }) {
            val state = onEdt {
                val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
                "active window ${manager.activeWindow?.name}, focused window ${manager.focusedWindow?.name}, " +
                    "showing windows ${Window.getWindows().filter { it.isShowing }.map { it.name }}"
            }
            throw AssertionError("the window of '${component.name}' does not get the focus of the system; $state")
        }
    }

    private fun waitFor(timeout: Duration, condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + timeout.toNanos()
        while (System.nanoTime() < end) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    private fun showing(name: String): Component {
        var found: Component? = null
        waitUntil("component '$name' to be showing") {
            found = onEdt { Window.getWindows().filter { it.isShowing }.firstNotNullOfOrNull { w -> descendants(w).firstOrNull { it.name == name && it.isShowing } } }
            found != null
        }
        return found!!
    }

    private fun descendants(component: Component): Sequence<Component> = sequence {
        yield(component)
        if (component is java.awt.Container) component.components.forEach { yieldAll(descendants(it)) }
    }

    /** Waits until the event queue has done the events of the key or the click, and the events that they posted. */
    private fun idle() {
        repeat(3) { onEdt { } }
    }

    private fun <T> onEdt(action: () -> T): T {
        if (EventQueue.isDispatchThread()) return action()
        val task = FutureTask(action)
        EventQueue.invokeAndWait(task)
        return task.get()
    }
}
