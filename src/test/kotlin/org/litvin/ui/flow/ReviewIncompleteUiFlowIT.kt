package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.ui.flow.harness.SwingUiFlowExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.screens.ApplicationScreen

/**
 * The author (2026-12-18): when a project with a detection review that is not complete opens, the Points tab shows a
 * dialog. After "Dismiss", a line at the top of the points list shows the points that are not reviewed.
 */
class ReviewIncompleteUiFlowIT {
    @Test
    fun `the Points tab asks about a review that is not complete, and Dismiss leaves a line over the points list`(context: UiFlowContext) {
        val project = context.fixtures.detectedProject()
        val application = ApplicationScreen(context)

        application.projects.open()
            .assertRecent(project.manifest.id)
            .openRecent(project.manifest.id)

        application.points.assertReady()
        application.points.dismissReviewIncomplete()
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = SwingUiFlowExtension()
    }
}
