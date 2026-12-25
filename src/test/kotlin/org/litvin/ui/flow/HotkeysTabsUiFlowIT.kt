package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.hotkeys.HotkeyRobotChecks
import org.litvin.ui.flow.hotkeys.HotkeySuite

/** B-88: Colors & Transform, Thumbnail and the Export preview. Key events go to the real focus owner. */
class HotkeysTabsUiFlowIT {
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `Space and the seek keys work after each way to arrive and after each usual action`(context: UiFlowContext) {
        val plans = listOf(HotkeyRobotChecks.adjust, HotkeyRobotChecks.thumbnail, HotkeyRobotChecks.exportPreview)
        HotkeySuite.run(context, plans, basic = true) { swing ->
            swing.project = context.fixtures.exportReadyProject()
            HotkeySuite.openProject(swing)
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `all keys of the other tabs, the value fields, the Export preview and the dialogs`(context: UiFlowContext) {
        var other = ""
        val plans = listOf(
            HotkeyRobotChecks.adjust, HotkeyRobotChecks.sliderField, HotkeyRobotChecks.thumbnail, HotkeyRobotChecks.statistics,
            HotkeyRobotChecks.exportPreview,
        ) + HotkeyRobotChecks.dialogs { other } + HotkeyRobotChecks.newDialogs
        HotkeySuite.run(context, plans, basic = false) { swing ->
            // A second project, for the Delete dialog (the open project has no Delete button)
            other = context.fixtures.emptyProject("Other Match").manifest.id
            swing.project = context.fixtures.exportReadyProject()
            HotkeySuite.openProject(swing)
        }
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = HotkeySuite.extension()
    }
}
