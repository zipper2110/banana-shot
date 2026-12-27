package org.litvin.ui.tabs.points.detect

import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.DisabledAnalytics
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectState
import org.litvin.ui.commons.Palette
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.EventQueue
import javax.swing.JPanel
import javax.swing.Timer

/**
 * S6 (the user, 2026-12-15): the Detect tab, above the Points tab in the sidebar. It holds the whole detection in the
 * main window, with no popup: the wizard steps ([RoughWizard]) and then the review ([RoughReview]).
 *
 * - The Points tab makes this tab, because the detection uses the project, the video and the points of that tab
 *   ([DetectHost]). The app puts it into the sidebar, so no tab package imports another tab package.
 * - A run continues when the user goes to another tab. The wizard listens to the runner all the time, so the result
 *   goes into the project at the end of the run, also when the tab does not show.
 * - The review uses a video player of its own. When the user leaves the tab, the review closes (the project keeps the
 *   checks), and it opens again at the same point when the user comes back. The new review continues the undo steps
 *   and the closed gap rows of the old one ([RoughReview.Session]) while the project stays open.
 * - S2 (option B, the user, 2026-12-16): the review has no step row above it (its head says "Step 6 of 6 · Review").
 *   When the review is done (the last open item, "Finish review", or Accept all), the tab shows step 0 of the wizard ("Reviewed"), not
 *   the Points tab. "Go back to review" there opens the review again with the same undo steps.
 * - [onRun] gives the done part of a run (or null) to the sidebar button, so the button shows the progress.
 *
 * [wizards] makes a wizard for the open project. [openReview] asks the Points tab for the review of the project, at
 * a point or at the first point to review (null); the Points tab then calls [showReview].
 */
internal class DetectTab(
    private val engine: DetectEngine,
    private val wizards: () -> RoughWizard,
    private val openReview: (selectId: String?) -> Unit,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : JPanel(CardLayout()) {
    /** The wizard of the open project, or null before the user opens the tab (or after a project change). */
    internal var wizard: RoughWizard? = null
        private set

    /** The review that shows, or null. */
    internal var review: RoughReview? = null
        private set

    private val wizardCard = JPanel(BorderLayout()).apply {
        name = "detect-tab-wizard"
        background = Palette.OVERLAY
    }
    private val reviewCard = JPanel(BorderLayout()).apply {
        name = "detect-tab-review"
        background = Palette.OVERLAY
    }

    /** True while the tab shows. */
    internal var active = false
        private set

    /** The point of the review when the user left the tab with the review open, or null: the review opens again there. */
    private var reviewAgainAt: String? = null
    private var reviewAgain = false

    /** The undo steps and closed gap rows of the review that closed when the user left the tab, or null. */
    private var reviewSession: RoughReview.Session? = null

    /** True while the tab closes the review itself (the user left the tab): the tab then does not leave the review. */
    private var leaving = false

    /** The user closed the review with Later, or chose "Open the Points tab" on step 0: the app shows the Points tab. */
    var onReviewDone: () -> Unit = {}

    /** The done part of a run (0 to 1), or null with no run; and the text of the run, for the sidebar button. */
    var onRun: (part: Double?, text: String?) -> Unit = { _, _ -> }

    /** Detection steps (the author, 2026-12-18): the analytics of the tab and its wizard. */
    var analytics: Analytics = DisabledAnalytics

    /**
     * True while an export runs or waits in the queue (the user, 2026-12-17): no detection can start then. The app sets
     * it from the export queue, and the tab gives it to the wizard.
     */
    var exportsBusy: Boolean = false
        set(value) {
            field = value
            wizard?.exportsBusy = value
        }

    /** "Open Export" next to a start button that waits for the exports: the app shows the Export tab. */
    var onOpenExport: () -> Unit = {}

    /** The name of the step now, for the window title of the app. */
    var onCaption: (String) -> Unit = {}

    private val ticker = Timer(1000) { renderRun() }
    private val unlisten: () -> Unit

    init {
        name = "detect-tab"
        background = Palette.OVERLAY
        add(wizardCard, WIZARD)
        add(reviewCard, REVIEW)
        unlisten = engine.listen { EventQueue.invokeLater(::renderRun) }
        renderRun()
    }

    /** The user opened the tab: the wizard (made at the first open), or the review again. */
    fun activated() {
        active = true
        if (reviewAgain) {
            reviewAgain = false
            openReview(reviewAgainAt)
            if (review != null) return
        }
        if (review != null) return
        val now = wizard ?: makeWizard()
        now.shown()
        showCard(WIZARD)
        onCaption(now.caption)
        reportStep()
    }

    /** The user left the tab: the wizard gives the video back, and the review closes (it opens again on return). */
    fun deactivated() {
        if (active) analytics.record(AnalyticsEvent.DetectWizardStep(null, left = true))
        active = false
        wizard?.hidden()
        review?.let { open ->
            reviewAgain = true
            reviewAgainAt = open.selectedPointId
            reviewSession = open.session()
            leaving = true
            try {
                open.close()
            } finally {
                leaving = false
            }
        }
    }

    /** The open project changed: the wizard and the review of the old project go. */
    fun projectChanged() {
        if (active) analytics.record(AnalyticsEvent.DetectWizardStep(null, left = true))
        reviewAgain = false
        reviewAgainAt = null
        reviewSession = null
        leaving = true
        try {
            review?.close()
        } finally {
            leaving = false
        }
        wizard?.dispose()
        wizard = null
        wizardCard.removeAll()
        if (active) activated()
    }

    /**
     * The new project is open. When the tab shows during the change, [projectChanged] made the new wizard before the
     * project folder changed, so this makes it again for the new project.
     */
    fun projectOpened() {
        if (active) projectChanged()
    }

    /** The Points tab made the review: the tab shows it. Its head names the step: the last step of the wizard row. */
    fun showReview(next: RoughReview) {
        review = next
        reviewSession?.let(next::continueSession)
        reviewSession = null
        val row = wizard?.steps
        val labels = row?.labels?.takeIf { it.isNotEmpty() } ?: listOf(WizardTexts.ROW_REVIEW)
        val number = (row?.firstNumber ?: 1) + labels.lastIndex
        next.stepLabel = org.litvin.i18n.tr("detect.review.step", "n" to number, "of" to number, "step" to WizardTexts.ROW_REVIEW)
        reviewCard.add(next, BorderLayout.CENTER)
        showCard(REVIEW)
        onCaption(org.litvin.i18n.tr("detect.wiz.windowTitle", "title" to WizardTexts.TITLE, "step" to WizardTexts.ROW_REVIEW))
        reportStep()
    }

    /**
     * The review closed, and the wizard starts again at the step of the state (the Result step, or step 0). After Later,
     * the app shows the Points tab. After a done review (the last open item, "Finish review", or Accept all), the tab shows step 0
     * ("Reviewed"). The tab keeps the undo steps and the closed gap rows of the review ([RoughReview.Session]) while the
     * project stays open, so the review continues them when it opens again ("Go back to review").
     */
    fun reviewClosed() {
        val closed = review ?: return
        review = null
        reviewCard.remove(closed)
        if (!leaving) {
            reviewSession = closed.session()
            reviewAgainAt = closed.selectedPointId
        }
        wizard?.restart()
        showCard(WIZARD)
        wizard?.let { onCaption(it.caption) }
        reportStep()
        if (!leaving && !closed.closedDone) onReviewDone()
    }

    /** The app closes. */
    fun close() {
        ticker.stop()
        unlisten()
        leaving = true
        try {
            review?.close()
        } finally {
            leaving = false
        }
        wizard?.dispose()
        wizard = null
    }

    /**
     * Detection steps: tells the analytics the wizard step that shows on the screen, or none (the review shows, or the
     * tab does not show). Not while the tab closes the review itself: the leave is already told.
     */
    private fun reportStep() {
        if (leaving) return
        analytics.record(AnalyticsEvent.DetectWizardStep(if (active && review == null) wizard?.step?.let(DetectStepAnalytics::step) else null))
    }

    private fun makeWizard(): RoughWizard {
        val made = wizards()
        // "Go back to review" of step 0: the review opens again at the point where it closed
        made.onReview = { openReview(reviewAgainAt.also { reviewAgainAt = null }) }
        // Step 0 "Reviewed": "Open the Points tab" is the main button
        made.onPointsTab = { onReviewDone() }
        made.onCaption = { text -> if (active && review == null) onCaption(text) }
        made.exportsBusy = exportsBusy
        made.onOpenExport = { onOpenExport() }
        made.analytics = analytics
        made.onStep = ::reportStep
        wizard = made
        wizardCard.removeAll()
        wizardCard.add(made.build(), BorderLayout.CENTER)
        wizardCard.revalidate()
        return made
    }

    private fun showCard(card: String) {
        (layout as CardLayout).show(this, card)
        revalidate()
        repaint()
    }

    /** The progress of a run for the sidebar button. One run at a time in the app: also a run of another project. */
    private fun renderRun() {
        val state = engine.state
        if (state is DetectState.Running) {
            ticker.start()
            val part = DetectProgress.of(state, nowMs()).totalPart
            onRun(part, DetectTexts.runButton(part))
        } else {
            ticker.stop()
            onRun(null, null)
        }
    }

    internal companion object {
        const val WIZARD = "wizard"
        const val REVIEW = "review"
    }
}
