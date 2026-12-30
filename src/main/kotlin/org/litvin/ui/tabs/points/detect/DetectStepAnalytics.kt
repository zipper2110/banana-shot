package org.litvin.ui.tabs.points.detect

import org.litvin.analytics.AnalyticsEvent

/**
 * Detection steps (the author, 2026-12-18; `docs/analytics/design.md`, "Detection steps"): the analytics values of the
 * wizard and the review. The hooks in [RoughWizard], [DetectTab] and [RoughReview] only record events with these.
 */
internal object DetectStepAnalytics {
    /** The analytics step of a wizard step. The two lists have the same names (`DetectStepAnalyticsTest`). */
    fun step(step: RoughWizard.Step): AnalyticsEvent.DetectStep = AnalyticsEvent.DetectStep.valueOf(step.name)

    /** The computer check at the run start: not known while it checks (or with no check), else below the minimum or OK. */
    fun checkLevel(check: ComputerCheckSlot?): AnalyticsEvent.DetectCheckLevel = when {
        check == null || check.checking -> AnalyticsEvent.DetectCheckLevel.UNKNOWN
        check.belowMinimum -> AnalyticsEvent.DetectCheckLevel.BAD
        else -> AnalyticsEvent.DetectCheckLevel.OK
    }

    /** The kind of a serve warning of the review. */
    fun warning(problem: ReviewGameMarks.ServeProblem): AnalyticsEvent.DetectReviewWarn = when (problem) {
        ReviewGameMarks.ServeProblem.END -> AnalyticsEvent.DetectReviewWarn.END
        ReviewGameMarks.ServeProblem.SIDE -> AnalyticsEvent.DetectReviewWarn.SIDE
    }

    /** The action of an undo step of the review, or null for the marks of the games that fit (they send no event). */
    fun reviewAction(step: RoughReview.UndoStep): AnalyticsEvent.DetectReviewAct? = when (step) {
        is RoughReview.UndoStep.Deleted -> AnalyticsEvent.DetectReviewAct.DELETED
        is RoughReview.UndoStep.Added -> AnalyticsEvent.DetectReviewAct.ADDED
        is RoughReview.UndoStep.BroughtBack -> AnalyticsEvent.DetectReviewAct.RESTORED_RULE
        is RoughReview.UndoStep.GapAdded -> AnalyticsEvent.DetectReviewAct.RESTORED_GAP
        is RoughReview.UndoStep.CandidateDone ->
            if (step.pointId != null) AnalyticsEvent.DetectReviewAct.RESTORED_DECLINED else AnalyticsEvent.DetectReviewAct.GAP_CLOSED
        is RoughReview.UndoStep.Kept -> AnalyticsEvent.DetectReviewAct.GAP_CLOSED
        is RoughReview.UndoStep.EndsDismissed -> AnalyticsEvent.DetectReviewAct.DISMISSED
        // The marks of the games that fit (2026-12-30) send no event: the sent data stays as it was
        is RoughReview.UndoStep.GameAccepted, is RoughReview.UndoStep.Unaccepted -> null
        // Step B: the move of a bound sends MOVED itself (RoughReview.commitBounds), as before
        is RoughReview.UndoStep.Moved -> null
    }

    /** The share of the detected points that the user looked at, in percent, or null with no detected point. */
    fun lookedPercent(looked: Int, detected: Int): Double? = if (detected <= 0) null else 100.0 * looked / detected
}
