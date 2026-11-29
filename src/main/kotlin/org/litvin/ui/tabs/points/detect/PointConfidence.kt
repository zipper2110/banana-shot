package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectedRally
import java.util.Locale

/**
 * The "Not sure" mark of the review (A68). The detection gives each rally a confidence level from 0 to 3
 * (`confidentLevel`, tools/auto-analysis/confidence.py, E226). A rally with a level of [NOT_SURE_MAX_LEVEL] or less is
 * "Not sure" in the review: at level 0 (no seen end), about 44 % of the rows, only about 55 % are right. A result of
 * an older run has no level: then the point has no mark.
 */
internal object PointConfidence {
    /** The cutoff: a level up to this level is "Not sure". */
    const val NOT_SURE_MAX_LEVEL = 0

    /** The highest level of confidence.py now. */
    const val MAX_LEVEL = 3

    /** The winner margins of the levels 2 and 3, as `MARGIN` in confidence.py. Only for the reason text. */
    private const val MARGIN_2 = 0.8
    private const val MARGIN_3 = 0.9

    const val MARK = "Not sure"

    fun notSure(rally: DetectedRally?): Boolean = rally?.confidentLevel?.let { it <= NOT_SURE_MAX_LEVEL } == true

    /**
     * The level and the reason for the Expert tab, for example "Confidence: level 1 of 3 (no serve at the start;
     * winner margin 0.85)". Null when the rally has no level. The levels of confidence.py are nested: level 1 is a
     * seen end, level 2 adds a serve at the start and a winner margin of 0.8 or more, level 3 a margin of 0.9 or more.
     */
    fun text(rally: DetectedRally): String? {
        val level = rally.confidentLevel ?: return null
        val margin = rally.pNearWins?.let { maxOf(it, 1 - it) }
        val marginText = margin?.let { "winner margin " + String.format(Locale.ROOT, "%.2f", it) } ?: "no winner margin"
        val reason = when {
            level <= 0 -> "no seen end" + (rally.chain?.case?.let { ": the chain case is \"$it\"" } ?: "")
            level == 1 && margin != null && margin < MARGIN_2 -> "$marginText, under $MARGIN_2"
            level == 1 -> "no serve at the start; $marginText"
            level == 2 -> "$marginText, under $MARGIN_3"
            else -> "a seen end, a serve at the start, $marginText"
        }
        val mark = if (level <= NOT_SURE_MAX_LEVEL) " · \"$MARK\" in the review" else ""
        return "Confidence: level $level of $MAX_LEVEL ($reason)$mark"
    }
}
