package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectState
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Palette
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.EventQueue
import javax.swing.BorderFactory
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

    /** The step row above the review: the review is the last step of the row. */
    private val reviewSteps = StepRow(emptyList()).apply { name = "detect-review-steps" }

    private val wizardCard = JPanel(BorderLayout()).apply {
        name = "detect-tab-wizard"
        background = Palette.OVERLAY
    }
    private val reviewCard = JPanel(BorderLayout()).apply {
        name = "detect-tab-review"
        background = Palette.OVERLAY
        add(JPanel(BorderLayout()).apply {
            background = Palette.OVERLAY
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Palette.LINE),
                BorderFactory.createEmptyBorder(12, DialogKit.PAD_X, 8, DialogKit.PAD_X),
            )
            add(reviewSteps, BorderLayout.CENTER)
        }, BorderLayout.NORTH)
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

    /** The user closed the review (Accept all, Later): the app shows the Points tab. */
    var onReviewDone: () -> Unit = {}

    /** The done part of a run (0 to 1), or null with no run; and the text of the run, for the sidebar button. */
    var onRun: (part: Double?, text: String?) -> Unit = { _, _ -> }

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
    }

    /** The user left the tab: the wizard gives the video back, and the review closes (it opens again on return). */
    fun deactivated() {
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

    /** The Points tab made the review: the tab shows it, with the step row of the wizard above it. */
    fun showReview(next: RoughReview) {
        review = next
        reviewSession?.let(next::continueSession)
        reviewSession = null
        val row = wizard?.steps
        reviewSteps.labels = row?.labels?.takeIf { it.isNotEmpty() } ?: listOf(WizardTexts.ROW_REVIEW)
        reviewSteps.firstNumber = row?.firstNumber ?: 1
        reviewSteps.crossed = null
        reviewSteps.failedEnd = false
        reviewSteps.current = reviewSteps.labels.lastIndex
        reviewCard.add(next, BorderLayout.CENTER)
        showCard(REVIEW)
        onCaption(org.litvin.i18n.tr("detect.wiz.windowTitle", "title" to WizardTexts.TITLE, "step" to WizardTexts.ROW_REVIEW))
    }

    /**
     * The review closed. After Accept all or Later, the app shows the Points tab, and the wizard starts again at the step
     * of the state (the Result step, or step 0 with "Continue review").
     */
    fun reviewClosed() {
        val closed = review ?: return
        review = null
        reviewCard.remove(closed)
        wizard?.restart()
        showCard(WIZARD)
        wizard?.let { onCaption(it.caption) }
        if (!leaving) onReviewDone()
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

    private fun makeWizard(): RoughWizard {
        val made = wizards()
        made.onReview = { openReview(null) }
        made.onCaption = { text -> if (active && review == null) onCaption(text) }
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
