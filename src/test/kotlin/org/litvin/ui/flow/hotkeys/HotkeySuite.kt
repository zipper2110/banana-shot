package org.litvin.ui.flow.hotkeys

import org.litvin.ui.flow.driver.KeyEventSwingDriver
import org.litvin.ui.flow.harness.SwingUiFlowExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.screens.ApplicationScreen

/** The shared parts of the Hotkeys*UiFlowIT classes (B-88). */
internal object HotkeySuite {
    /** The app faults that the suite finds now. Each entry goes away with its fix. */
    val KNOWN_FAULTS: List<KnownFault> = listOf(
        KnownFault(
            "Points with the Comment dialog open after a third click on Add comment: ENTER (dialog-color-picker-keys)",
            "the color picker gives the focus to its Swatches/Custom switch, and Enter does not press OK",
        ),
    )

    /** The UI flow with key events to the real focus owner: no robot, the mouse does not move. */
    fun extension(detection: Boolean = true) = SwingUiFlowExtension(driverFactory = ::KeyEventSwingDriver, detection = detection)

    /** Runs [plans]. With [basic], only Space and the seek keys after each arrival and each usual action. */
    fun run(context: UiFlowContext, plans: List<ScreenPlan>, basic: Boolean, setup: (HotkeySwing) -> Unit) {
        val swing = HotkeySwing(context)
        setup(swing)
        val runner = HotkeyRunner(swing, KNOWN_FAULTS, basic)
        plans.forEach(runner::run)
        runner.finish()
    }

    /** Opens the project of [swing] on the Projects tab. The app shows the Points tab, which loads the video. */
    fun openProject(swing: HotkeySwing) {
        ApplicationScreen(swing.context).projects.open().openRecent(swing.project!!.manifest.id)
        swing.require("points-point-start")
    }
}
