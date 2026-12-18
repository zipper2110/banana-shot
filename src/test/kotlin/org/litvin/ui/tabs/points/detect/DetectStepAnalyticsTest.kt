package org.litvin.ui.tabs.points.detect

import org.litvin.analytics.AnalyticsEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** Detection steps: the analytics values of the wizard and the review. */
class DetectStepAnalyticsTest {
    @Test
    fun `each wizard step has the analytics step of the same name`() {
        assertEquals(RoughWizard.Step.entries.map { it.name }, RoughWizard.Step.entries.map { DetectStepAnalytics.step(it).name })
        assertEquals(RoughWizard.Step.entries.size, AnalyticsEvent.DetectStep.entries.size)
    }

    @Test
    fun `the computer check level is not known while it checks, and BAD below the minimum`() {
        fun slot(checking: Boolean, below: Boolean) = object : ComputerCheckSlot {
            override val component = javax.swing.JPanel()
            override val belowMinimum = below
            override val checking = checking
            override fun setVideoSeconds(seconds: Double?) = Unit
            override fun whenChanged(action: () -> Unit) = Unit
        }
        assertEquals(AnalyticsEvent.DetectCheckLevel.UNKNOWN, DetectStepAnalytics.checkLevel(null))
        assertEquals(AnalyticsEvent.DetectCheckLevel.UNKNOWN, DetectStepAnalytics.checkLevel(slot(checking = true, below = false)))
        assertEquals(AnalyticsEvent.DetectCheckLevel.BAD, DetectStepAnalytics.checkLevel(slot(checking = false, below = true)))
        assertEquals(AnalyticsEvent.DetectCheckLevel.OK, DetectStepAnalytics.checkLevel(slot(checking = false, below = false)))
    }

    @Test
    fun `the looked share needs detected points`() {
        assertEquals(null, DetectStepAnalytics.lookedPercent(0, 0))
        assertEquals(25.0, DetectStepAnalytics.lookedPercent(1, 4))
    }
}
