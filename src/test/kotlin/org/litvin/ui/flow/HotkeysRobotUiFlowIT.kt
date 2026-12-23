package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.ui.flow.harness.SwingUiFlowExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.hotkeys.HotkeyRobotChecks
import org.litvin.ui.flow.hotkeys.HotkeySuite

/**
 * B-88: the part of the hotkey suite that needs real clicks and real keys of the system (java.awt.Robot). It runs
 * the basic checks of the screens with the most arrivals by clicks, so that the result of the key events of the other
 * classes is the same as with a real mouse and keyboard. It takes the mouse and the keyboard: run it at a time when no
 * one works at the PC.
 */
class HotkeysRobotUiFlowIT {
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `real clicks and real keys - the match range step`(context: UiFlowContext) {
        HotkeySuite.run(context, listOf(HotkeyRobotChecks.detectRange), basic = true) { swing ->
            swing.project = context.fixtures.emptyProject()
            HotkeySuite.openProject(swing)
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `real clicks and real keys - the Points tab`(context: UiFlowContext) {
        // The robot cannot click the Frame step switch: its label covers the click point
        val points = HotkeyRobotChecks.points.let { plan -> plan.copy(actions = plan.actions.filterNot { "Frame step" in it.name }) }
        HotkeySuite.run(context, listOf(points), basic = true) {
            it.project = context.fixtures.exportReadyProject()
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `real clicks and real keys - Thumbnail and the Export preview`(context: UiFlowContext) {
        // The key events of HotkeysTabsUiFlowIT found the focus on a sidebar button and on a button of the Export preview
        HotkeySuite.run(context, listOf(HotkeyRobotChecks.thumbnail, HotkeyRobotChecks.exportPreview), basic = true) { swing ->
            swing.project = context.fixtures.exportReadyProject()
            HotkeySuite.openProject(swing)
        }
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = SwingUiFlowExtension(detection = true)
    }
}
