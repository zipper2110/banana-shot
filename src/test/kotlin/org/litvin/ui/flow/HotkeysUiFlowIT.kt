package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.ui.flow.harness.SwingUiFlowExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.hotkeys.HotkeyRobotChecks
import org.litvin.ui.flow.hotkeys.HotkeyRunner
import org.litvin.ui.flow.hotkeys.HotkeySwing
import org.litvin.ui.flow.hotkeys.KnownFault
import org.litvin.ui.flow.hotkeys.ScreenPlan
import org.litvin.ui.flow.screens.ApplicationScreen

/**
 * B-88 (the user, 2026-12-23): all hotkeys on all screens, with real keys in the real window. Run it before each
 * release (docs/release-checklist.md, section 5). The plans are data (HotkeyRobotChecks); one runner presses the keys
 * after each way to arrive on a screen, and after the usual actions. It collects all failures of a test, and then fails.
 * The rows of the inventory (org.litvin.ui.hotkeys.HotkeyInventory) with no check here have a reason there.
 */
class HotkeysUiFlowIT {
    @Test
    fun `the keys of the Points tab, its dialogs and the replay editor`(context: UiFlowContext) {
        run(context, HotkeyRobotChecks.points, *HotkeyRobotChecks.pointsDialogs.toTypedArray(), *HotkeyRobotChecks.replayEditor.toTypedArray()) {
            it.project = context.fixtures.exportReadyProject()
        }
    }

    @Test
    fun `the keys of the other tabs, the Export preview and the dialogs`(context: UiFlowContext) {
        var other = ""
        run(
            context,
            HotkeyRobotChecks.adjust, HotkeyRobotChecks.sliderField, HotkeyRobotChecks.thumbnail, HotkeyRobotChecks.statistics,
            HotkeyRobotChecks.exportPreview, *HotkeyRobotChecks.dialogs { other }.toTypedArray(),
        ) { swing ->
            other = context.fixtures.emptyProject("Other Match").manifest.id
            swing.project = context.fixtures.exportReadyProject()
            openProject(swing)
        }
    }

    @Test
    fun `the keys of the Detect wizard`(context: UiFlowContext) {
        run(context, HotkeyRobotChecks.detectRange, HotkeyRobotChecks.detectOptions) { swing ->
            swing.project = context.fixtures.emptyProject()
            // The range step needs the video of the Points tab
            openProject(swing)
        }
    }

    @Test
    fun `the keys of the Detect review`(context: UiFlowContext) {
        run(context, HotkeyRobotChecks.review, HotkeyRobotChecks.reviewEdits, *HotkeyRobotChecks.reviewEnd.toTypedArray()) { swing ->
            swing.project = context.fixtures.detectedProject()
            ApplicationScreen(context).projects.open().openRecent(swing.project!!.manifest.id)
            ApplicationScreen(context).detect.assertEarlierRun()
        }
    }

    private fun openProject(swing: HotkeySwing) {
        ApplicationScreen(swing.context).projects.open().openRecent(swing.project!!.manifest.id)
        swing.require("points-point-start")
    }

    private fun run(context: UiFlowContext, vararg plans: ScreenPlan, setup: (HotkeySwing) -> Unit) {
        val swing = HotkeySwing(context)
        setup(swing)
        val runner = HotkeyRunner(swing, KNOWN_FAULTS)
        plans.forEach(runner::run)
        runner.finish()
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = SwingUiFlowExtension(detection = true)

        /** The app faults that the suite finds now. Each entry goes away with its fix. */
        internal val KNOWN_FAULTS = listOf(
            KnownFault(
                "Detect range step after Next from the notice step",
                "Next removes the page with the focus; Swing gives the focus to nav-projects, and Space opens the Projects tab",
            ),
            KnownFault(
                "Detect range step after a sidebar click from nav-stats",
                "after the return to the tab, the focus is on nav-detect, and Space does nothing",
            ),
        )
    }
}
