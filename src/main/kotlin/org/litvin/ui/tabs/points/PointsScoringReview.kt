package org.litvin.ui.tabs.points

import org.litvin.points.AutoKind
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.ui.tabs.points.detect.ReviewMarkup

/**
 * The outcome markup of the lab review window (A85): the controls of the point bar for the clip that the review
 * selects. A197: a lab file, so that [PointsScoring] does not refer to the lab markup.
 */
internal fun PointsScoring.reviewMarkup(sync: () -> Unit): ReviewMarkup = ReviewMarkup(reviewScoring(sync)).also(::reviewShown)

/**
 * True when [point] is a serve fault (manager decision, A85): a fault clip of the detection (the kind FAULT), and in
 * advanced mode also a clip with the ending "serve fault". The lab review asks it through its host; the release markup
 * has no such check (back-merge of master, 2026-12-29).
 */
internal fun PointsScoring.isServeFault(point: PointV1): Boolean =
    point.auto?.kind == AutoKind.FAULT || (isAdvanced && reviewScoring {}.endingOf(point.id) == Ending.SERVE_FAULT)
