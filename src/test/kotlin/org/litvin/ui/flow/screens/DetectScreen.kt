package org.litvin.ui.flow.screens

/** The Detect tab: the wizard of the in-app detection. */
internal class DetectScreen(application: ApplicationScreen) : UserFlowScreen(application) {
    /**
     * Step 0 shows the earlier run with "Continue review" (the author, 2026-12-18: a project with a review that is not
     * complete opens on this tab).
     */
    fun assertEarlierRun(): DetectScreen = apply {
        assertVisible("detect-earlier-card")
        assertVisible("detect-earlier-review-open")
    }

    /**
     * The review shows in the Detect tab, and the Points tab does not show (the author, 2026-12-18: after "Go to
     * review", the app stayed on the Points tab).
     */
    fun assertReview(): DetectScreen = apply {
        assertVisible("review-list")
        application.eventually("the Points tab to be hidden") { context.driver.requireShowing("points-point-start", false) }
    }
}
