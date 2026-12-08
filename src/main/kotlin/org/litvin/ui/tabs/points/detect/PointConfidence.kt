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

    /** The highest level of confidence.py now. Level 4 is the "top" level (A69, E227). */
    const val MAX_LEVEL = 4
    const val TOP_LEVEL = 4

    /** The winner margins of the levels 2 and 3, as `MARGIN` in confidence.py. Only for the reason text. */
    private const val MARGIN_2 = 0.8
    private const val MARGIN_3 = 0.9

    const val MARK = "Not sure"

    fun notSure(rally: DetectedRally?): Boolean = rally?.confidentLevel?.let { it <= NOT_SURE_MAX_LEVEL } == true

    /**
     * The level and the reason for the Expert tab, for example "Confidence: level 1 of 4 (no serve at the start;
     * winner margin 0.85)". Null when the rally has no level. The levels of confidence.py are nested: level 1 is a
     * seen end, level 2 adds a serve at the start and a winner margin of 0.8 or more, level 3 a margin of 0.9 or more,
     * level 4 ("top") a serve 1.1 to 1.7 s after the start and the old ball rule with the same winner as the chain.
     * The row has no serve time, so for level 3 the reason is the old ball rule when it does not agree, else the
     * serve time. A row with a doubt of the chain (A101, [org.litvin.autodetect.ShotChain.doubt]) has level 0 with a
     * seen end: its reason is the doubt.
     */
    fun text(rally: DetectedRally): String? {
        val level = rally.confidentLevel ?: return null
        val margin = rally.pNearWins?.let { maxOf(it, 1 - it) }
        val marginText = margin?.let { "winner margin " + String.format(Locale.ROOT, "%.2f", it) } ?: "no winner margin"
        val doubt = rally.chain?.doubt
        val reason = when {
            level <= 0 && doubt != null -> doubtText(doubt)
            level <= 0 -> "no seen end" + (rally.chain?.case?.let { ": the chain case is \"$it\"" } ?: "")
            level == 1 && margin != null && margin < MARGIN_2 -> "$marginText, under $MARGIN_2"
            level == 1 -> "no serve at the start; $marginText"
            level == 2 -> "$marginText, under $MARGIN_3"
            level == 3 -> "$marginText; not top: " + when (val old = rally.lastShot?.nearWins) {
                null -> "the old ball rule gives no winner"
                rally.chain?.nearWins -> "the serve is not 1.1 to 1.7 s after the start"
                else -> "the old ball rule gives the other winner"
            }
            else -> "a seen end, a serve 1.1 to 1.7 s after the start, $marginText, the old ball rule agrees"
        }
        val mark = if (level <= NOT_SURE_MAX_LEVEL) " · \"$MARK\" in the review" else ""
        val name = if (level >= TOP_LEVEL) "level $level of $MAX_LEVEL, top" else "level $level of $MAX_LEVEL"
        return "Confidence: $name ($reason)$mark"
    }

    private fun doubtText(doubt: String): String = when (doubt) {
        "a" -> "the ball is not tracked after the bounce"
        "b" -> "the rally goes on after the serve bounce"
        "c" -> "the bounce is not seen; the flight lands near a line"
        else -> "the detection is not sure of the winner"
    }
}
