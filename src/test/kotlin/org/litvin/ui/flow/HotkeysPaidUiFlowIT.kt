package org.litvin.ui.flow

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoringMode
import org.litvin.shared.util.Edition
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.hotkeys.HotkeyRobotChecks
import org.litvin.ui.flow.hotkeys.HotkeySuite

/** B-88: the keys of advanced scoring. Advanced scoring is a paid feature, so this class turns on the paid edition. */
class HotkeysPaidUiFlowIT {
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    fun `the keys of advanced scoring`(context: UiFlowContext) {
        HotkeySuite.run(context, listOf(HotkeyRobotChecks.advanced), basic = false) { swing ->
            val project = context.fixtures.exportReadyProject()
            val dir = project.directory.toString()
            ScoreIO.writeForProjectDir(dir, ScoreIO.readForProjectDir(dir).copy(
                // Advanced scoring starts no point until the server is known (B-68)
                scoringMode = ScoringMode.ADVANCED, serverMarks = mapOf("point-1" to org.litvin.scoring.Outcome.P1),
            ))
            swing.project = project
        }
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = HotkeySuite.extension(detection = false)

        private var previous: String? = null

        @JvmStatic
        @BeforeAll
        fun paidOn() {
            previous = System.getProperty(Edition.PROPERTY)
            System.setProperty(Edition.PROPERTY, "true")
        }

        @JvmStatic
        @AfterAll
        fun paidOff() {
            previous?.let { System.setProperty(Edition.PROPERTY, it) } ?: System.clearProperty(Edition.PROPERTY)
        }
    }
}
