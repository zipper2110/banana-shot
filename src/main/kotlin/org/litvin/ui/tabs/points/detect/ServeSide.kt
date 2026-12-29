package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr

/** The side of the court from which the server serves (A87). */
internal enum class ServeSide(val text: String) {
    DEUCE("deuce"),
    AD("ad"),
    ;

    /** The name of the side in the app language ([text] is the value of result.json). */
    val label: String
        get() = when (this) {
            DEUCE -> tr("detect.serve.deuce")
            AD -> tr("detect.serve.ad")
        }

    /**
     * The short name of the side in the review list: the list has little width (the user, 2026-12-18: the list gets
     * the smallest width that fits, and the video gets the rest). In some languages [label] is two or three words.
     */
    val listLabel: String
        get() = when (this) {
            DEUCE -> tr("detect.serve.deuce.short")
            AD -> tr("detect.serve.ad.short")
        }

    /** The short text of the side chip over the video of the review (the user, 2026-12-17, the mock: "Ad side"). */
    val chipLabel: String
        get() = when (this) {
            DEUCE -> tr("detect.review.chip.deuce")
            AD -> tr("detect.review.chip.ad")
        }

    companion object {
        /** The side of the "serveSide" value of result.json ("deuce" or "ad"), or null. */
        fun of(name: String?): ServeSide? = entries.firstOrNull { it.text == name }

        /**
         * The side that the score gives a point after [pointsInGame] points of its game: deuce after an even count, ad
         * after an odd count. A tie-break uses the same rule with its own count of points.
         */
        fun afterPoints(pointsInGame: Int): ServeSide = if (pointsInGame % 2 == 0) DEUCE else AD
    }
}
