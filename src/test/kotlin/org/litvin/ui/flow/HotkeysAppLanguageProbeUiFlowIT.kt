package org.litvin.ui.flow

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.i18n.LanguageSettings
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.screens.ApplicationScreen
import org.litvin.ui.flow.hotkeys.HotkeyRobotChecks
import org.litvin.ui.flow.hotkeys.HotkeySuite
import java.util.concurrent.TimeUnit

/**
 * B-89, step 1: the other meaning of "Russian language": the app language Russian (More tab), with the US keyboard.
 * The hotkey suite runs the Points tab and the review of the detection with the Russian texts of the app.
 */
class HotkeysAppLanguageProbeUiFlowIT {
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `the Points tab with the app language Russian`(context: UiFlowContext) {
        HotkeySuite.run(context, listOf(HotkeyRobotChecks.points), basic = false) {
            it.project = context.fixtures.exportReadyProject()
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `the review with the app language Russian`(context: UiFlowContext) {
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
        val uiFlow = HotkeySuite.extension(detection = true)

        private var previous: String? = null

        @JvmStatic
        @BeforeAll
        fun russian() {
            previous = System.getProperty(LanguageSettings.PROPERTY)
            System.setProperty(LanguageSettings.PROPERTY, "ru")
        }

        @JvmStatic
        @AfterAll
        fun restore() {
            previous?.let { System.setProperty(LanguageSettings.PROPERTY, it) } ?: System.clearProperty(LanguageSettings.PROPERTY)
        }
    }
}
