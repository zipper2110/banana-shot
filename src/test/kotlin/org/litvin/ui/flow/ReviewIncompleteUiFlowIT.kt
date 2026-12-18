package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.ui.flow.harness.SwingUiFlowExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.screens.ApplicationScreen

/**
 * The author (2026-12-18): a project with a detection review that is not complete opens on the Detect tab (step 0,
 * "Continue review"), with no dialog. The first visit to the Points tab shows the dialog. After "Dismiss", a line at
 * the top of the points list shows the points that are not reviewed.
 */
class ReviewIncompleteUiFlowIT {
    @Test
    fun `the project opens on the Detect tab, and the Points tab asks about the review`(context: UiFlowContext) {
        val project = context.fixtures.detectedProject()
        val application = ApplicationScreen(context)

        application.projects.open()
            .assertRecent(project.manifest.id)
            .openRecent(project.manifest.id)

        application.detect.assertEarlierRun()
        context.screenshots.capture("detect-earlier-card", "detect-tab-after-open")
        application.points.open()
        application.points.dismissReviewIncomplete()
        // "Go to review" of the line over the points list shows the Detect tab with the review
        context.driver.click("points-review-incomplete-review")
        application.detect.assertReview()
    }

    @Test
    fun `Go to review of the dialog shows the Detect tab with the review`(context: UiFlowContext) {
        val project = context.fixtures.detectedProject()
        val application = ApplicationScreen(context)

        application.projects.open()
            .assertRecent(project.manifest.id)
            .openRecent(project.manifest.id)

        application.detect.assertEarlierRun()
        application.points.open()
        application.points.goToReviewFromDialog()
        application.detect.assertReview()
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = SwingUiFlowExtension(detection = true)
    }
}
