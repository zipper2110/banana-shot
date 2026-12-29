package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.hotkeys.HotkeyRobotChecks
import org.litvin.ui.flow.hotkeys.HotkeySuite
import org.litvin.ui.flow.screens.ApplicationScreen

/**
 * B-88: the Detect tab. The fault that started B-88 was here: after Next on the match range step, Space opened the
 * Projects tab. Key events go to the real focus owner. The end of a detection run is not an arrival here: the UI flow
 * has empty model files, so no run can start.
 */
class HotkeysDetectUiFlowIT {
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `the match range step - Space and the seek keys work after each way to arrive`(context: UiFlowContext) {
        HotkeySuite.run(context, listOf(HotkeyRobotChecks.detectRange), basic = true) { swing ->
            swing.project = context.fixtures.emptyProject()
            // The range step needs the video of the Points tab
            HotkeySuite.openProject(swing)
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `the review - Space and the seek keys work after each way to arrive`(context: UiFlowContext) {
        HotkeySuite.run(context, listOf(HotkeyRobotChecks.review), basic = true) { swing ->
            swing.project = context.fixtures.detectedProject()
            ApplicationScreen(context).projects.open().openRecent(swing.project!!.manifest.id)
            ApplicationScreen(context).detect.assertEarlierRun()
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `the wizard - all keys`(context: UiFlowContext) {
        HotkeySuite.run(context, listOf(HotkeyRobotChecks.detectRange, HotkeyRobotChecks.detectOptions), basic = false) { swing ->
            swing.project = context.fixtures.emptyProject()
            HotkeySuite.openProject(swing)
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `the review - all keys, the edits and the end of the review`(context: UiFlowContext) {
        val plans = listOf(HotkeyRobotChecks.review, HotkeyRobotChecks.reviewEdits) + HotkeyRobotChecks.reviewEnd
        HotkeySuite.run(context, plans, basic = false) { swing ->
            swing.project = context.fixtures.detectedProject()
            ApplicationScreen(context).projects.open().openRecent(swing.project!!.manifest.id)
            ApplicationScreen(context).detect.assertEarlierRun()
        }
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = HotkeySuite.extension()
    }
}
