package org.litvin.ui.tabs.points.ui

import java.awt.event.ActionEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.KeyStroke

/**
 * The keyboard zoom of the Points timeline (user request, 2026-12-15). Ctrl (Cmd on macOS) with "+" zooms in, with "-"
 * zooms out, and with "0" shows the whole timeline. The keys do the same as the zoom buttons: the zoom is at the
 * playhead. The pointer does not need to be on the timeline.
 *
 * The keys are window keys of the Points tab. They work also when the point list has the focus. They do not work on
 * the other tabs, because Swing gives a window key only to a component that shows.
 *
 * The keys are key codes, not typed characters. "+" is VK_EQUALS (also with Shift) on a US keyboard, VK_PLUS on a
 * keyboard with its own "+" key, and VK_ADD on the numpad. Java on Windows gives the key codes of these keys from the
 * active layout: the key that types "-" gives VK_MINUS. KeyboardShortcutScanTest has an exception for this file only.
 */
internal object TimelineZoomKeys {
    enum class Action { IN, OUT, FIT }

    private val isMac: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

    /** Ctrl, or Cmd on macOS. */
    val MASK: Int = if (isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK

    /** The key strokes of each action. */
    val STROKES: Map<KeyStroke, Action> = buildMap {
        fun key(code: Int, action: Action, shift: Boolean = false) {
            put(KeyStroke.getKeyStroke(code, if (shift) MASK or InputEvent.SHIFT_DOWN_MASK else MASK), action)
        }
        key(KeyEvent.VK_EQUALS, Action.IN)
        key(KeyEvent.VK_EQUALS, Action.IN, shift = true)
        key(KeyEvent.VK_PLUS, Action.IN)
        key(KeyEvent.VK_PLUS, Action.IN, shift = true)
        key(KeyEvent.VK_ADD, Action.IN)
        key(KeyEvent.VK_MINUS, Action.OUT)
        key(KeyEvent.VK_SUBTRACT, Action.OUT)
        key(KeyEvent.VK_0, Action.FIT)
        key(KeyEvent.VK_NUMPAD0, Action.FIT)
    }

    /** Binds the keys on [root], the root of the Points tab, to the zoom of [timeline]. */
    fun install(root: JComponent, timeline: SwingTimelineComponent) {
        val inputs = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
        STROKES.forEach { (stroke, action) -> inputs.put(stroke, actionName(action)) }
        Action.entries.forEach { action ->
            root.actionMap.put(actionName(action), object : AbstractAction() {
                override fun actionPerformed(event: ActionEvent?) = when (action) {
                    Action.IN -> timeline.zoomIn()
                    Action.OUT -> timeline.zoomOut()
                    Action.FIT -> timeline.zoomToFit()
                }
            })
        }
    }

    private fun actionName(action: Action) = "points.timeline.zoom.${action.name.lowercase()}"
}
