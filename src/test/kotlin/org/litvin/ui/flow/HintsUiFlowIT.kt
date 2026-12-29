package org.litvin.ui.flow

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.litvin.i18n.tr
import org.litvin.scoring.Sport
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintId
import org.litvin.ui.flow.harness.SwingUiFlowExtension
import org.litvin.ui.flow.harness.UiFlowContext
import org.litvin.ui.flow.screens.ApplicationScreen
import java.awt.Window
import javax.swing.JLabel
import javax.swing.JWindow
import javax.swing.SwingUtilities
import kotlin.test.assertTrue

/**
 * The hints of the detection (the author, 2026-12-18): one hint on the screen at a time in the whole app. A project
 * that opens on the Detect tab shows the Detect hint at the sidebar; the review shows "Accept, next" only after it closes.
 * The New project window shows its hint at "Create and detect points".
 */
class HintsUiFlowIT {
    @Test
    fun `the review hint waits until the hint at Detect in the sidebar closes`(context: UiFlowContext) {
        val project = context.fixtures.detectedProject()
        val application = ApplicationScreen(context)
        application.projects.open().openRecent(project.manifest.id)
        application.detect.assertEarlierRun()
        application.eventually("the hint at Detect in the sidebar") { assertBalloons(listOf(tr("detect.hint.new"))) }
        context.screenshots.capture("detect-earlier-card", "hint-detect-new")

        context.driver.click("detect-earlier-review-open")
        application.detect.assertReview()
        application.eventually("the review hint waits") { assertBalloons(listOf(tr("detect.hint.new"))) }
        // The balloon window never takes the focus, so the robot driver cannot click in it: the test clicks the button
        closeBalloon()
        application.eventually("the review hint shows after the first one closed") {
            assertBalloons(listOf(tr("detect.hint.reviewPlay")))
        }
        context.screenshots.capture("review-list", "hint-review-play")
        // The author, 2026-12-19: "Accept, next" waits for the hint under the video
        closeBalloon()
        application.eventually("the accept hint shows after the hint under the video closed") {
            assertBalloons(listOf(tr("detect.hint.reviewAccept", "key" to "R")))
        }
        context.screenshots.capture("review-list", "hint-review-accept")
    }

    @Test
    fun `the hint at Detect shows on the Points tab that opens, and a click on Detect closes it`(context: UiFlowContext) {
        val project = context.fixtures.exportReadyProject()
        val application = ApplicationScreen(context)
        application.projects.open().openRecent(project.manifest.id)
        // The first open of the Points tab asks for the scoring settings: the hint waits for the dialog
        runCatching { application.eventually("the scoring settings") { context.driver.requireShowing("score-settings-cancel") } }
            .onSuccess { context.driver.click("score-settings-cancel") }
        application.points.assertReady()
        application.eventually("the hint at Detect in the sidebar") { assertBalloons(listOf(tr("detect.hint.new"))) }
        context.screenshots.capture("points-point-start", "hint-detect-new-points")
        context.driver.click("nav-detect")
        application.eventually("no hint after the click on Detect") { assertBalloons(emptyList()) }
    }

    @Test
    fun `the New project window shows the hint at Create and detect points`(context: UiFlowContext) {
        val application = ApplicationScreen(context)
        application.projects.open().openNewProjectDialog()
        application.eventually("the hint at Create and detect points") { assertBalloons(listOf(tr("projects.hint.createDetect"))) }
        context.screenshots.capture("new-project-create-detect", "hint-new-project-detect")
        // The detection is only for tennis (the author, 2026-12-27): the button and its hint go with another sport
        context.driver.click("new-project-sport-${Sport.PADEL.ordinal}")
        application.eventually("no hint for padel") { assertBalloons(emptyList()) }
        context.driver.requireShowing("new-project-create-detect", false)
        context.driver.click("new-project-sport-${Sport.TENNIS.ordinal}")
        application.eventually("the hint again for tennis") { assertBalloons(listOf(tr("projects.hint.createDetect"))) }
        context.driver.click("new-project-cancel")
    }

    /** Clicks the close button of the one balloon on the screen. */
    private fun closeBalloon() = SwingUtilities.invokeAndWait {
        val balloon = Window.getWindows().single { it.isShowing && it.name == HintBalloon.HOST_NAME }
        fun find(c: java.awt.Component): javax.swing.AbstractButton? =
            (c as? javax.swing.AbstractButton)?.takeIf { it.name == "hint-balloon-close" }
                ?: (c as? java.awt.Container)?.components?.firstNotNullOfOrNull(::find)
        checkNotNull(find(balloon)).doClick()
    }

    /** The texts of the hint balloons on the screen, in any window. */
    private fun assertBalloons(expected: List<String>) {
        var texts = emptyList<String>()
        SwingUtilities.invokeAndWait {
            texts = Window.getWindows()
                .filter { it.isShowing && it.name == HintBalloon.HOST_NAME }
                .mapNotNull { ((it as? JWindow)?.contentPane as? HintBalloon)?.components?.filterIsInstance<JLabel>()?.firstOrNull()?.text }
        }
        assertTrue(
            texts.size == expected.size && texts.zip(expected).all { (html, text) -> html.contains(text.substringBefore('.')) },
            "The balloons on the screen: $texts, expected: $expected",
        )
    }

    companion object {
        @JvmField
        @RegisterExtension
        val uiFlow = SwingUiFlowExtension(
            detection = true,
            hintsShown = setOf(HintId.DETECT_NEW, HintId.REVIEW_PLAY, HintId.REVIEW_ACCEPT, HintId.NEW_PROJECT_DETECT),
        )
    }
}
