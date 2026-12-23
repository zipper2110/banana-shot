package org.litvin.ui.flow.hotkeys

import org.litvin.media.MediaScreen
import org.litvin.ui.UiStyles
import org.litvin.ui.flow.fakes.MediaPlayerCall
import org.litvin.ui.flow.fixtures.UiFlowProject
import org.litvin.ui.tabs.points.ui.SwingTimelineComponent
import org.litvin.ui.flow.harness.UiFlowContext
import java.awt.Component
import java.awt.Container
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.time.Duration
import java.util.concurrent.FutureTask
import javax.swing.AbstractButton
import javax.swing.JLabel
import javax.swing.KeyStroke
import javax.swing.text.JTextComponent

/** The access of the hotkey suite to the Swing tree and to the fake players. All reads run on the event thread. */
internal class HotkeySwing(val context: UiFlowContext) {
    /** The project of the test. The arrivals use it. */
    var project: UiFlowProject? = null

    val projectDirectory: java.nio.file.Path get() = checkNotNull(project) { "the test has no project" }.directory

    fun <T> onEdt(action: () -> T): T {
        if (EventQueue.isDispatchThread()) return action()
        val task = FutureTask(action)
        EventQueue.invokeAndWait(task)
        return task.get()
    }

    /** The showing component with this name, or null. */
    fun find(name: String): Component? = onEdt { showingWindows().firstNotNullOfOrNull { findIn(it, name) } }

    fun isShowing(name: String): Boolean = find(name) != null

    /**
     * Waits until the keyboard focus is in the window of [name], as before a key press of a person. A new window
     * gets the focus of the system some milliseconds after it shows. Fails when the window does not get the focus.
     */
    fun requireFocusInWindowOf(name: String, timeout: Duration = Duration.ofSeconds(3)) {
        val focused = waitFor(timeout) {
            onEdt {
                // A window with no focusable component is itself the focus owner
                fun windowOf(c: java.awt.Component) = c as? java.awt.Window ?: javax.swing.SwingUtilities.getWindowAncestor(c)
                val window = find(name)?.let(::windowOf)
                val owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
                window != null && owner != null && windowOf(owner) === window
            }
        }
        check(focused) { "the window of $name does not get the keyboard focus; focus: ${focusOwner()}; windows ${windowNames()}" }
    }

    /** The text of a label, a button or a text component. */
    fun text(name: String): String? = onEdt {
        when (val component = showingWindows().firstNotNullOfOrNull { findIn(it, name) }) {
            is JLabel -> component.text
            is AbstractButton -> component.text
            is JTextComponent -> component.text
            else -> null
        }
    }

    fun isEnabled(name: String): Boolean = onEdt { showingWindows().firstNotNullOfOrNull { findIn(it, name) }?.isEnabled == true }

    fun tooltip(name: String): String? = onEdt { (showingWindows().firstNotNullOfOrNull { findIn(it, name) } as? javax.swing.JComponent)?.toolTipText }

    /** The names of the showing components that start with [prefix]. */
    fun namesStartingWith(prefix: String): List<String> = onEdt {
        showingWindows().flatMap { all(it).toList() }.filter { it.isShowing }.mapNotNull { it.name }.filter { it.startsWith(prefix) }
    }

    /** The texts of all showing labels under the component [name]: a change shows that the screen changed. */
    fun labelTexts(name: String): List<String> = onEdt {
        showingWindows().firstNotNullOfOrNull { findIn(it, name) }?.let { root ->
            all(root).filter { it.isShowing }.mapNotNull { (it as? JLabel)?.text ?: (it as? AbstractButton)?.text }.toList()
        }.orEmpty()
    }

    /** The view (start and end ms) of the showing timeline of the Points tab. */
    fun timelineView(): Pair<Long, Long>? = onEdt {
        showingWindows().flatMap { all(it).toList() }.filterIsInstance<SwingTimelineComponent>().firstOrNull { it.isShowing }?.viewForTest()
    }

    /** Clicks the component [name] when it shows and is enabled. Waits up to [timeout] for it. */
    fun click(name: String, timeout: Duration = Duration.ofSeconds(10)) {
        check(waitFor(timeout) { isShowing(name) && isEnabled(name) }) { "$name does not show or is not enabled; windows ${windowNames()}" }
        context.driver.click(name)
    }

    /** Waits until the component [name] shows (or hides), else fails. */
    fun require(name: String, showing: Boolean = true, timeout: Duration = Duration.ofSeconds(10)) {
        check(waitFor(timeout) { isShowing(name) == showing }) { "$name showing is not $showing; windows ${windowNames()}" }
    }

    fun isSelected(name: String): Boolean? = onEdt { (showingWindows().firstNotNullOfOrNull { findIn(it, name) } as? AbstractButton)?.isSelected }

    /** The name of the sidebar button of the open tab. */
    fun openTab(): String? = onEdt {
        showingWindows().flatMap { all(it) }.filterIsInstance<UiStyles.SidebarButton>().firstOrNull { it.active }?.name
    }

    /** The name of the component with the keyboard focus, or its class when it has no name. */
    fun focusOwner(): String = onEdt {
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
        owner?.let { it.name ?: it.javaClass.simpleName } ?: "<no focus owner>"
    }

    fun focusIsOnSidebar(): Boolean = onEdt {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner is UiStyles.SidebarButton
    }

    /** The names of the showing windows (dialogs included). */
    /**
     * The components that can take [stroke] now, in the order of Swing: the focus owner, its ancestors, and the
     * showing components with a window binding. For the failure reports.
     */
    fun bindingsOf(stroke: String): String = onEdt {
        val key = KeyStroke.getKeyStroke(stroke)
        fun label(c: Component) = "${c.name ?: c.javaClass.simpleName}(${c.javaClass.simpleName})"
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
        val found = mutableListOf<String>()
        (owner as? javax.swing.JComponent)?.let { c ->
            c.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).get(key)?.let { found += "focused ${label(c)}=$it" }
        }
        var parent = owner?.parent
        while (parent != null) {
            (parent as? javax.swing.JComponent)?.getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                ?.get(key)?.let { found += "ancestor ${label(parent!!)}=$it" }
            parent = parent.parent
        }
        fun walk(c: Component) {
            if (!c.isShowing) return
            (c as? javax.swing.JComponent)?.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)?.get(key)
                ?.let { found += "window ${label(c)}=$it" }
            (c as? Container)?.components?.forEach(::walk)
        }
        (owner?.let { it as? Window ?: javax.swing.SwingUtilities.getWindowAncestor(it) })?.let(::walk)
        found.toString()
    }

    fun windowNames(): List<String> = onEdt { showingWindows().map { it.name ?: it.javaClass.simpleName } }

    val calls: List<MediaPlayerCall> get() = context.mediaPlayers.calls

    /** The calls on [screen] after the call with index [from]. */
    fun callsSince(from: Int, screen: MediaScreen): List<MediaPlayerCall> = calls.drop(from).filter { it.screen == screen }

    /** The last player of [screen]. The component of a fake player has the name of its screen. */
    fun player(screen: MediaScreen) = context.mediaPlayers.players
        .lastOrNull { it.component.name == "fake-media-${screen.name.lowercase()}" }

    /** The position of the last player of [screen]. */
    fun positionMs(screen: MediaScreen): Long = player(screen)?.currentTimeMs() ?: 0L

    /** Moves the playhead of the last player of [screen], as the video does when it plays. */
    fun seekPlayer(screen: MediaScreen, ms: Long) {
        (player(screen) ?: error("no player of $screen")).seek(ms)
    }

    fun press(stroke: String) {
        context.driver.press(requireNotNull(KeyStroke.getKeyStroke(stroke)) { "bad key stroke '$stroke'" })
    }

    /** Waits until [condition] is true. False when the time is over. */
    fun waitFor(timeout: Duration = Duration.ofSeconds(3), condition: () -> Boolean): Boolean = try {
        context.driver.waitUntil("hotkey effect", timeout) { runCatching(condition).getOrDefault(false) }
        true
    } catch (_: AssertionError) {
        false
    }

    private fun showingWindows(): List<Window> = Window.getWindows().filter { it.isShowing }

    private fun findIn(root: Component, name: String): Component? {
        if (root.name == name && root.isShowing) return root
        if (root is Container) for (child in root.components) findIn(child, name)?.let { return it }
        return null
    }

    private fun all(root: Component): Sequence<Component> = sequence {
        yield(root)
        if (root is Container) root.components.forEach { yieldAll(all(it)) }
    }
}
