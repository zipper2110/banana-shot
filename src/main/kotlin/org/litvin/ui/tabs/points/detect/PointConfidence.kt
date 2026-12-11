package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectedRally
import org.litvin.i18n.tr
import java.util.Locale

/**
 * The confidence level of a detected rally for the Expert tab of the review (A68). The detection gives each rally a
 * confidence level from 0 to 4 (`confidentLevel`, tools/auto-analysis/confidence.py, E226, E227). A result of an older
 * run has no level. A126 (the user, 2026-12-08): the review has no "Not sure" mark now; M3 (A110) brings a mark back.
 */
internal object PointConfidence {
    /** The highest level of confidence.py now. Level 4 is the "top" level (A69, E227). */
    const val MAX_LEVEL = 4
    const val TOP_LEVEL = 4

    /** The winner margins of the levels 2 and 3, as `MARGIN` in confidence.py. Only for the reason text. */
    private const val MARGIN_2 = 0.8
    private const val MARGIN_3 = 0.9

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
        val marginText = margin?.let { tr("detect.review.confidence.margin", "margin" to String.format(Locale.ROOT, "%.2f", it)) }
            ?: tr("detect.review.confidence.noMargin")
        val doubt = rally.chain?.doubt
        val reason = when {
            level <= 0 && doubt != null -> doubtText(doubt)
            level <= 0 -> rally.chain?.case?.let { tr("detect.review.confidence.noSeenEndCase", "case" to it) }
                ?: tr("detect.review.confidence.noSeenEnd")
            level == 1 && margin != null && margin < MARGIN_2 ->
                tr("detect.review.confidence.under", "margin" to marginText, "limit" to "$MARGIN_2")
            level == 1 -> tr("detect.review.confidence.noServe", "margin" to marginText)
            level == 2 -> tr("detect.review.confidence.under", "margin" to marginText, "limit" to "$MARGIN_3")
            level == 3 -> tr(
                "detect.review.confidence.notTop",
                "margin" to marginText,
                "why" to when (rally.lastShot?.nearWins) {
                    null -> tr("detect.review.confidence.oldRuleNoWinner")
                    rally.chain?.nearWins -> tr("detect.review.confidence.serveTime")
                    else -> tr("detect.review.confidence.oldRuleOtherWinner")
                },
            )
            else -> tr("detect.review.confidence.top", "margin" to marginText)
        }
        return if (level >= TOP_LEVEL) {
            tr("detect.review.confidence.levelTop", "level" to level, "max" to MAX_LEVEL, "reason" to reason)
        } else {
            tr("detect.review.confidence.level", "level" to level, "max" to MAX_LEVEL, "reason" to reason)
        }
    }

    private fun doubtText(doubt: String): String = when (doubt) {
        "a" -> tr("detect.review.confidence.doubtA")
        "b" -> tr("detect.review.confidence.doubtB")
        "c" -> tr("detect.review.confidence.doubtC")
        else -> tr("detect.review.confidence.doubtOther")
    }
}
