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
import org.litvin.ui.flow.hotkeys.HotkeySuite
import org.litvin.ui.flow.hotkeys.HotkeySwing
import java.awt.KeyEventPostProcessor
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.awt.event.KeyEvent
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/**
 * B-89, step 1: the same measurement as [HotkeysLayoutProbeUiFlowIT], in the app on the Points tab. For each letter
 * key it writes if a binding of the app took the key (the key event is consumed), with the US and with the Russian
 * layout. The two layouts must give the same result. No check fails: the output is the measurement.
 */
@EnabledOnOs(OS.WINDOWS)
class HotkeysLayoutAppProbeUiFlowIT {
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `the letter keys of the Points tab with the Russian layout`(context: UiFlowContext) {
        assumeTrue(WindowsKeyboard.available, "only Windows can change the layout of a window here")
        val swing = HotkeySwing(context)
        swing.project = context.fixtures.exportReadyProject()
        HotkeySuite.openProject(swing)
        context.driver.click("fake-media-points")
        val frame = swing.onEdt { SwingUtilities.getWindowAncestor(swing.find("fake-media-points")) } as Window
        var consumed: Boolean? = null
        var focus = ""
        val post = KeyEventPostProcessor { e ->
            if (e.id == KeyEvent.KEY_PRESSED && e.keyCode !in setOf(KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL)) {
                consumed = e.isConsumed
                focus = e.component?.name ?: e.component?.javaClass?.simpleName.orEmpty()
            }
            false
        }
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventPostProcessor(post)
        val out = mutableListOf<String>()
        val differences = mutableListOf<String>()
        try {
            WindowsKeyboard.withLayout(frame, WindowsKeyboard.US) {
                for (letter in 'A'..'Z') for ((mods, shift, ctrl) in listOf(Triple("", false, false), Triple("shift ", true, false), Triple("ctrl ", false, true))) {
                    val result = listOf(WindowsKeyboard.US, WindowsKeyboard.RUSSIAN).associateWith { layout ->
                        // A key can open a dialog: Esc closes it, and a click gives the focus back to the video
                        if (swing.windowNames() != listOf("app-frame")) {
                            WindowsKeyboard.press(WindowsKeyboard.scanCode(KeyEvent.VK_ESCAPE))
                            Thread.sleep(300)
                        }
                        WindowsKeyboard.activate(frame, layout)
                        consumed = null
                        WindowsKeyboard.press(WindowsKeyboard.scanCode(letter.code), shift = shift, ctrl = ctrl)
                        swing.waitFor(java.time.Duration.ofMillis(400)) { consumed != null }
                        Thread.sleep(80)
                        "${consumed?.let { if (it) "taken" else "free" } ?: "no event"} (focus $focus, windows ${swing.windowNames()})"
                    }
                    out += "$mods$letter: US ${result[WindowsKeyboard.US]}; RU ${result[WindowsKeyboard.RUSSIAN]}"
                    if (result[WindowsKeyboard.US]!!.substringBefore(" ") != result[WindowsKeyboard.RUSSIAN]!!.substringBefore(" ")) differences += "$mods$letter"
                }
            }
        } finally {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventPostProcessor(post)
            println(out.joinToString("\n") { "LAYOUT-APP $it" })
            println("LAYOUT-APP differences between US and RU: $differences")
        }
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = SwingUiFlowExtension()
    }
}
