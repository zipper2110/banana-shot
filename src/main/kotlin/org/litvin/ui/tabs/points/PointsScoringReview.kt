package org.litvin.ui.tabs.points

import org.litvin.ui.tabs.points.detect.ReviewMarkup

/**
 * The outcome markup of the lab review window (A85): the controls of the point bar for the clip that the review
 * selects. A197: a lab file, so that [PointsScoring] does not refer to the lab markup.
 */
internal fun PointsScoring.reviewMarkup(sync: () -> Unit): ReviewMarkup = ReviewMarkup(reviewScoring(sync)).also(::reviewShown)
