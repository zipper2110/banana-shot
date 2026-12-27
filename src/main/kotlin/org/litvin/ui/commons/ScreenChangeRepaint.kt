package org.litvin.ui.commons

import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.AWTEvent
import java.awt.Frame
import java.awt.GraphicsConfiguration
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.WindowEvent
import java.beans.PropertyChangeListener
import java.util.Locale
import java.util.WeakHashMap
import javax.swing.RepaintManager
import javax.swing.RootPaneContainer
import javax.swing.Timer

/**
 * The user (2026-12-28): after an external monitor was connected or disconnected, the main window showed an old
 * picture of itself, at the old scale, in its top left part, and the new picture only in the rest.
 *
 * The cause: Windows changes the size and the scale of the window, and asks the app to paint again only the part of
 * the window that is new. Nothing in the app painted the full window again, so the old part kept the old picture.
 *
 * The fix: each window gets a [Watcher]. Java tells a change of the screen of a window with the property
 * "graphicsConfiguration": when the window goes to another screen, and also when the scale or the bounds of its screen
 * change, because the device then makes a new configuration (Win32GraphicsDevice.displayChanged in JDK 25). Windows
 * sends several changes in a row, so the watcher waits until [DELAY_MS] pass with no change. Then it writes one log
 * line, brings the window back to a screen if it is outside all screens, and lays out and paints the full window
 * one time ([refresh]).
 *
 * A full paint is sufficient: the window buffer of Swing (BufferStrategyPaintManager) gets its back buffer from the
 * window at each paint, and that buffer makes itself again when the size of the window changes or when the image is
 * not compatible with the new configuration (Component.BltBufferStrategy.revalidate, D3DVolatileSurfaceManager). So no
 * size change of the window is necessary, and the window does not jump or lose its maximized state.
 */
internal object ScreenChangeRepaint {
    private val logger = KotlinLogging.logger {}

    /** The time with no new change after which the watcher paints the window (Windows sends several changes). */
    const val DELAY_MS = 300

    private val watchers = WeakHashMap<Window, Watcher>()

    /** Watches each window that opens from now on, and the windows that show now. Call it one time, on the UI thread. */
    fun installForAllWindows() {
        Toolkit.getDefaultToolkit().addAWTEventListener(
            AWTEventListener { event ->
                if (event.id == WindowEvent.WINDOW_OPENED) (event.source as? Window)?.let(::watch)
            },
            AWTEvent.WINDOW_EVENT_MASK,
        )
        Window.getWindows().filter { it.isShowing }.forEach(::watch)
    }

    /** Watches the screen of [window] (one watcher for each window). */
    fun watch(window: Window): Watcher = watchers.getOrPut(window) { Watcher(window) }

    /** The screen of a window: its bounds and its scale. */
    data class ScreenState(val bounds: Rectangle, val scaleX: Double, val scaleY: Double) {
        override fun toString(): String {
            val second = if (scaleY != scaleX) String.format(Locale.ROOT, " / %.0f %%", scaleY * 100) else ""
            val scale = String.format(Locale.ROOT, "%.0f %%", scaleX * 100)
            return "${bounds.x},${bounds.y} ${bounds.width}x${bounds.height} at $scale$second"
        }

        companion object {
            fun of(gc: GraphicsConfiguration?): ScreenState? = gc?.let {
                ScreenState(Rectangle(it.bounds), it.defaultTransform.scaleX, it.defaultTransform.scaleY)
            }
        }
    }

    /**
     * Counts the changes, and calls [onSettled] one time when [delayMs] pass with no new change: with the screen
     * before, the screen now ([screenOf]) and the count of the changes.
     */
    class Debounce(
        private val screenOf: () -> ScreenState?,
        delayMs: Int = DELAY_MS,
        private val onSettled: (before: ScreenState?, now: ScreenState?, changes: Int) -> Unit,
    ) {
        private var last: ScreenState? = screenOf()
        private var changes = 0
        private val timer = Timer(delayMs) { settle() }.apply { isRepeats = false }

        /** True while a change waits for [settle]. */
        val pending: Boolean get() = changes > 0

        /** A change came: the timer starts again. */
        fun changed() {
            changes++
            timer.restart()
        }

        /** The end of the changes (the timer calls it). */
        fun settle() {
            timer.stop()
            if (changes == 0) return
            val count = changes
            changes = 0
            val before = last
            val now = screenOf()
            last = now
            onSettled(before, now, count)
        }

        fun stop() {
            timer.stop()
            changes = 0
        }
    }

    /** The watcher of one window: see [ScreenChangeRepaint]. */
    class Watcher(private val window: Window) {
        val debounce = Debounce({ ScreenState.of(window.graphicsConfiguration) }) { before, now, changes ->
            logger.info { "The screen of the window \"${name(window)}\" changed ($changes events): $before -> $now" }
            bringToScreen(window)
            refresh(window)
        }
        private val listener = PropertyChangeListener { debounce.changed() }

        init {
            window.addPropertyChangeListener("graphicsConfiguration", listener)
            window.addWindowListener(object : java.awt.event.WindowAdapter() {
                override fun windowClosed(event: WindowEvent?) = debounce.stop()
            })
        }
    }

    private fun name(window: Window): String = when (window) {
        is Frame -> window.title
        is java.awt.Dialog -> window.title
        else -> window.name
    }.orEmpty()

    /**
     * Lays out and paints the full [window] one time. The heavy video canvas (mpv) gets its new size and place from the
     * layout; the video does not stop.
     */
    fun refresh(window: Window) {
        window.invalidate()
        window.validate()
        (window as? RootPaneContainer)?.rootPane?.let { root -> RepaintManager.currentManager(root).markCompletelyDirty(root) }
        window.repaint()
    }

    /** Moves [window] to the default screen when no screen shows the top of it (its screen is gone). */
    fun bringToScreen(window: Window) {
        val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val screens = environment.screenDevices.map { it.defaultConfiguration.bounds }
        val target = environment.defaultScreenDevice.defaultConfiguration
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(target)
        val usable = Rectangle(target.bounds).apply {
            x += insets.left
            y += insets.top
            width -= insets.left + insets.right
            height -= insets.top + insets.bottom
        }
        val place = placeOnScreen(window.bounds, screens, usable) ?: return
        logger.info { "The window \"${name(window)}\" is outside all screens: it moves to $place" }
        val frame = window as? Frame
        val maximized = frame != null && (frame.extendedState and Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH
        if (maximized) frame.extendedState = frame.extendedState and Frame.MAXIMIZED_BOTH.inv()
        window.setBounds(place.x, place.y, minOf(window.width, place.width), minOf(window.height, place.height))
        if (maximized) frame.extendedState = frame.extendedState or Frame.MAXIMIZED_BOTH
    }

    /**
     * The top [GRIP_HEIGHT] px of a window are its title bar. At least [GRIP_WIDTH] x [GRIP_SHOWN] px of it must be on a
     * screen, so that the user can take the window. A maximized window has its top 8 px above the screen, so it keeps 24.
     */
    private const val GRIP_HEIGHT = 32
    private const val GRIP_WIDTH = 80
    private const val GRIP_SHOWN = 16

    /**
     * The new bounds for a window at [bounds] when no screen in [screens] shows enough of its title bar
     * ([GRIP_WIDTH] x [GRIP_SHOWN] px), else null. The new bounds are in the middle of [usable] (the default screen
     * less the taskbar), with the size of the window, or the size of [usable] when that is smaller.
     */
    fun placeOnScreen(bounds: Rectangle, screens: List<Rectangle>, usable: Rectangle): Rectangle? {
        val grip = Rectangle(bounds.x, bounds.y, bounds.width, GRIP_HEIGHT)
        val reachable = screens.any { screen ->
            val shown = screen.intersection(grip)
            !shown.isEmpty && shown.width >= minOf(GRIP_WIDTH, bounds.width) && shown.height >= minOf(GRIP_SHOWN, bounds.height)
        }
        if (reachable || usable.isEmpty) return null
        val width = minOf(bounds.width, usable.width)
        val height = minOf(bounds.height, usable.height)
        val x = usable.x + (usable.width - width) / 2
        val y = usable.y + (usable.height - height) / 2
        return Rectangle(x, y, width, height)
    }
}
