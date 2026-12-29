package org.litvin.analytics

/**
 * The fine buckets of the detection accuracy of a finished review (the user, 2026-12-15, "send the detection accuracy
 * of each finished review on the essential level"). The Worker and the cockpit use the same rule:
 * - A value is a percent: 100 × part ÷ whole, from the exact counts. With whole = 0, the app sends no key.
 * - Each bucket holds its lower limit and not its upper limit ([lo, hi)).
 * - "100" (in [percentBucket]) and "0" (in [shareBucket]) hold only the exact value.
 */
object ReviewAccuracy {
    /** The buckets of [percentBucket]: lower limit to key, high to low. Under 50 is "lt50". */
    private val PERCENT: List<Pair<Double, String>> = listOf(
        98.0 to "98_100", 96.0 to "96_98", 94.0 to "94_96", 92.0 to "92_94", 90.0 to "90_92", 88.0 to "88_90",
        86.0 to "86_88", 84.0 to "84_86", 82.0 to "82_84", 80.0 to "80_82", 75.0 to "75_80", 70.0 to "70_75",
        65.0 to "65_70", 60.0 to "60_65", 55.0 to "55_60", 50.0 to "50_55",
    )

    /** The buckets of [shareBucket]: lower limit to key, high to low. Over 0 and under 1 is "0_1". */
    private val SHARE: List<Pair<Double, String>> = listOf(
        30.0 to "30p", 20.0 to "20_30", 15.0 to "15_20", 10.0 to "10_15", 7.0 to "7_10", 5.0 to "5_7", 3.0 to "3_5",
        2.0 to "2_3", 1.0 to "1_2",
    )

    /** All keys of [percentBucket], low to high. */
    val PERCENT_KEYS: List<String> = listOf("lt50") + PERCENT.reversed().map { it.second } + "100"

    /** All keys of [shareBucket], low to high. */
    val SHARE_KEYS: List<String> = listOf("0", "0_1") + SHARE.reversed().map { it.second }

    /** 100 × [part] ÷ [whole], or null when [whole] is 0 or less. */
    fun percent(part: Int, whole: Int): Double? = if (whole > 0) 100.0 * part / whole else null

    /** The bucket of a high percent (the kept points, the serve reads): lt50, 50_55 … 98_100, 100. */
    fun percentBucket(percent: Double): String = when {
        percent >= 100.0 -> "100"
        else -> PERCENT.firstOrNull { percent >= it.first }?.second ?: "lt50"
    }

    /** The bucket of a low percent (the points brought back, added, moved): 0, 0_1 … 20_30, 30p. */
    fun shareBucket(percent: Double): String = when {
        percent <= 0.0 -> "0"
        else -> SHARE.firstOrNull { percent >= it.first }?.second ?: "0_1"
    }
}
