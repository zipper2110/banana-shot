package org.litvin.ui.flow

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.ui.flow.driver.WindowsKeyboard
import org.litvin.ui.flow.harness.SwingUiFlowExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.harness.UiFlowMedia
import org.litvin.ui.flow.hotkeys.HotkeySwing
import org.litvin.ui.flow.screens.ApplicationScreen
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.KeyEventPostProcessor
import java.awt.KeyboardFocusManager
import java.awt.Robot
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.util.concurrent.TimeUnit

/**
 * B-89, step 1: the letter keys of the Points tab with the real libmpv preview (a heavyweight canvas with a child
 * window of mpv), with the US and the Russian layout, before and after a click on the video. No check fails: the
 * output is the measurement.
 */
@EnabledOnOs(OS.WINDOWS)
class HotkeysLayoutNativeProbeUiFlowIT {
    @Test
    @Timeout(value = 6, unit = TimeUnit.MINUTES)
    fun `the letter keys of the Points tab with the real player and the Russian layout`(context: UiFlowContext) {
        assumeTrue(WindowsKeyboard.available, "only Windows can change the layout of a window here")
        val application = ApplicationScreen(context)
        application.projects.importMatch()
        application.points.assertReady()
        val swing = HotkeySwing(context)
        val frame = swing.onEdt { Window.getWindows().first { it.isShowing && it.name == "app-frame" } }
        var consumed: Boolean? = null
        var focus = ""
        val post = KeyEventPostProcessor { e ->
            if (e.id == KeyEvent.KEY_PRESSED && e.keyCode !in setOf(KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL)) {
                consumed = e.isConsumed
                focus = e.component?.let { "${it.name}(${it.javaClass.simpleName})" }.orEmpty()
            }
            false
        }
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventPostProcessor(post)
        val out = mutableListOf<String>()
        val robot = Robot()
        try {
            val canvas = swing.onEdt { canvases(frame).firstOrNull { it.isShowing } }
            out += "canvas: ${canvas?.let { "${it.name}(${it.javaClass.name}) ${it.width}x${it.height}" } ?: "none"}"
            for (state in listOf("after the open", "after a click on the video")) {
                if (state == "after a click on the video" && canvas != null) {
                    val p = swing.onEdt { canvas.locationOnScreen.let { java.awt.Point(it.x + canvas.width / 2, it.y + canvas.height / 2) } }
                    robot.mouseMove(p.x, p.y); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                    Thread.sleep(500)
                }
                val owner = swing.onEdt { KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner?.let { "${it.name}(${it.javaClass.simpleName})" } }
                out += "== $state: focus owner $owner, frame focused ${swing.onEdt { frame.isFocused }}"
                WindowsKeyboard.withLayout(frame, WindowsKeyboard.US) {
                    val differences = mutableListOf<String>()
                    for (letter in "QWEASZXLRNGIOF") for ((mods, ctrl) in listOf("" to false, "ctrl " to true)) {
                        val result = listOf(WindowsKeyboard.US, WindowsKeyboard.RUSSIAN).associateWith { layout ->
                            if (swing.windowNames() != listOf("app-frame")) {
                                WindowsKeyboard.press(WindowsKeyboard.scanCode(KeyEvent.VK_ESCAPE))
                                Thread.sleep(300)
                            }
                            WindowsKeyboard.activate(frame, layout)
                            consumed = null
                            focus = ""
                            WindowsKeyboard.press(WindowsKeyboard.scanCode(letter.code), ctrl = ctrl)
                            swing.waitFor(java.time.Duration.ofMillis(600)) { consumed != null }
                            Thread.sleep(100)
                            "${consumed?.let { if (it) "taken" else "free" } ?: "no Java event"} (to $focus)"
                        }
                        out += "$state $mods$letter: US ${result[WindowsKeyboard.US]}; RU ${result[WindowsKeyboard.RUSSIAN]}"
                        if (result[WindowsKeyboard.US]!!.substringBefore(" (") != result[WindowsKeyboard.RUSSIAN]!!.substringBefore(" (")) differences += "$mods$letter"
                    }
                    out += "$state: differences between US and RU: $differences"
                }
            }
        } finally {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventPostProcessor(post)
            println(out.joinToString("\n") { "LAYOUT-NATIVE $it" })
        }
    }

    private fun canvases(root: Component): List<Canvas> = when (root) {
        is Canvas -> listOf(root)
        is Container -> root.components.flatMap(::canvases)
        else -> emptyList()
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = SwingUiFlowExtension(media = UiFlowMedia.NATIVE)
    }
}
