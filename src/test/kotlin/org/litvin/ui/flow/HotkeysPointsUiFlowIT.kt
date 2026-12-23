package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.hotkeys.HotkeyRobotChecks
import org.litvin.ui.flow.hotkeys.HotkeySuite

/**
 * B-88 (the user, 2026-12-23: "a suite of tests that would exhaustively check all the hotkeys everywhere"): the Points
 * tab and the replay editor. Key events go to the real focus owner of the real window; the mouse does not move.
 * Run before each release (docs/release-checklist.md, section 5).
 */
class HotkeysPointsUiFlowIT {
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `Space and the seek keys work after each way to arrive and after each usual action`(context: UiFlowContext) {
        HotkeySuite.run(context, listOf(HotkeyRobotChecks.points, HotkeyRobotChecks.replayEditor.first()), basic = true) {
            it.project = context.fixtures.exportReadyProject()
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `all keys of the Points tab, its dialogs and the replay editor`(context: UiFlowContext) {
        val plans = listOf(HotkeyRobotChecks.points) + HotkeyRobotChecks.pointsDialogs + HotkeyRobotChecks.replayEditor
        HotkeySuite.run(context, plans, basic = false) {
            it.project = context.fixtures.exportReadyProject()
        }
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = HotkeySuite.extension()
    }
}
