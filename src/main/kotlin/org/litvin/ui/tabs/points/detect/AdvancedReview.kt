package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.PointDetection
import org.litvin.i18n.tr
import org.litvin.scoring.Ending

/**
 * Step 5 of the advanced detection plan (docs/auto-analysis/advanced-tab-plan.md, layout A): the facts of the advanced
 * tools of the review ([RoughReview]) for one point.
 *
 * The gate: the advanced tools show only in the paid app, for a point of an Advanced result. A Basic result (also in the
 * paid app) and the free app show the review of 2.1.0. The review only reads the result: the free app keeps the
 * advanced data of the project, and does not change it.
 */
internal object AdvancedReview {
    /** The detected rally of a point for the advanced tools, or null: the free app, a Basic result, or no detection. */
    fun rallyOf(detection: PointDetection?, paid: Boolean): DetectedRally? =
        detection?.takeIf { paid && it.level == DetectLevel.ADVANCED }?.rally

    /**
     * How sure the detection is of the winner of a point: [bars] of [MAX_BARS] (0 to 4), and [notSure] when the review
     * marks the winner yellow and counts it in "winners not sure".
     */
    data class Sure(val bars: Int, val notSure: Boolean)

    /**
     * The "sure" value of [rally], or null when the rally has no winner value.
     *
     * The limits are here only. The bars are the confidence level of the detection (confidence.py: 0 to 4) when the
     * result has it, else they come from the winner confidence ([BAR_CONFIDENCE]). A winner is "not sure" under
     * [SURE_BARS]. Level 2 is a serve at the start and a winner margin of 0.8 or more.
     *
     * ⚠ The values are not measured for an Advanced run on the clips of Basic (S5 measures them, 2026-12-29). Change the
     * limits here, and nowhere else.
     */
    fun sureOf(rally: DetectedRally): Sure? {
        val bars = rally.confidentLevel?.coerceIn(0, MAX_BARS)
            ?: rally.confidence?.let { c -> BAR_CONFIDENCE.count { c >= it } }
            ?: return null
        return Sure(bars, bars < SURE_BARS)
    }

    const val MAX_BARS = 4

    /** A winner with fewer bars is "not sure". */
    const val SURE_BARS = 2

    /** The winner confidence (0.5 to 1) of each bar, for a result with no confidence level. */
    private val BAR_CONFIDENCE = listOf(0.6, 0.7, 0.8, 0.9)

    /**
     * The ending that the list shows for a point of an Advanced result: the user sets the endings, so a point shows its
     * ending only after the user checked it ([checked]). The serve fault comes from the detection: it always shows.
     */
    fun listEnding(ending: Ending?, checked: Boolean): Ending? = ending?.takeIf { it == Ending.SERVE_FAULT || checked }

    /** The short text of [ending] for the list (the words of the narrow point bar of the Points tab). Null: a let. */
    fun endingText(ending: Ending): String? = when (ending) {
        Ending.ACE -> tr("points.ending.short.ace")
        Ending.UNRETURNED_SERVE -> tr("points.ending.short.unreturnedServe")
        Ending.WINNER -> tr("points.ending.short.winner")
        Ending.FORCED_ERROR -> tr("points.ending.short.forcedError")
        Ending.UNFORCED_ERROR -> tr("points.ending.short.unforcedError")
        Ending.SERVE_FAULT -> tr("points.fault")
        else -> null
    }
}
