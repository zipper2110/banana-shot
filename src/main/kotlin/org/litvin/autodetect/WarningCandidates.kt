package org.litvin.autodetect

/**
 * The possible point of a warning gap (gap-program idea 6 on the r2 rows, S4 E484). When the serve check of the score
 * warns at a point, a missed point is often in the gap before it: from the end of the point before to the start of the
 * warned point. The candidate is the stretch of the rally curve of the run in that gap that no row took, with the
 * highest peak. The review computes it live, because the warnings come from the winners of the user.
 *
 * A stretch: the seconds with a probability of [LOW] or more that no row took, joined over gaps of less than [JOIN_S]
 * (only over seconds that no row took), [MIN_LEN_S] or longer. The candidate needs a peak of [PEAK_MIN] or more. The
 * reference is S4's gapfind.py (`stretches`) with the values of refit.py on the r2 rows.
 *
 * This object is the only place of the rule: a new rule changes the values, [stretches] and [RULE] here.
 */
object WarningCandidates {
    const val LOW = 0.03
    const val PEAK_MIN = 0.03
    const val MIN_LEN_S = 3.0
    const val JOIN_S = 3.5

    /** The gap of the first point starts this long before the first row of the run (gapfind.py: the span). */
    const val FIRST_GAP_MS = 20_000L

    /** The name of the rule in the records of the review. */
    const val RULE = "warnGap:p0.03,len3s,join3.5s,peak0.03"

    /** A stretch of the curve: [startMs] to [endMs] on the timeline, and the highest probability in it ([peak]). */
    data class Stretch(val startMs: Long, val endMs: Long, val peak: Double)

    /** The candidate of the gap [gapStartMs] to [gapEndMs] ([stretches]): the stretch with the highest peak, or null. */
    fun candidate(curve: ResultCurve?, gapStartMs: Long, gapEndMs: Long, taken: List<LongRange>): Stretch? =
        stretches(curve, gapStartMs, gapEndMs, taken).filter { it.peak >= PEAK_MIN }.maxByOrNull { it.peak }

    /**
     * The stretches of [curve] inside the gap [gapStartMs] to [gapEndMs]. A second of the curve counts only when it is
     * fully inside the gap and touches no time of [taken] (start to end in ms, the end not included). In time order.
     */
    fun stretches(curve: ResultCurve?, gapStartMs: Long, gapEndMs: Long, taken: List<LongRange>): List<Stretch> {
        curve ?: return emptyList()
        val stepMs = (curve.stepS * 1000).toLong().coerceAtLeast(1)
        val result = ArrayList<Stretch>()
        curve.parts.forEach { part ->
            val prob = part.prob
            fun startOf(i: Int) = part.offsetMs + i * stepMs
            fun free(i: Int): Boolean {
                val start = startOf(i)
                val end = start + stepMs
                return start >= gapStartMs && end <= gapEndMs && taken.none { it.first < end && start < it.last }
            }
            // The runs of seconds that are free and at LOW or more, as [first, end) indexes
            val runs = ArrayList<IntArray>()
            var first = -1
            for (i in 0..prob.size) {
                val on = i < prob.size && (prob[i] ?: 0.0) >= LOW && free(i)
                if (on && first < 0) first = i
                if (!on && first >= 0) {
                    runs += intArrayOf(first, i)
                    first = -1
                }
            }
            val joined = ArrayList<IntArray>()
            runs.forEach { run ->
                val last = joined.lastOrNull()
                if (last != null && (run[0] - last[1]) * stepMs < JOIN_S * 1000 && (last[1] until run[0]).all(::free)) {
                    last[1] = run[1]
                } else {
                    joined += run
                }
            }
            joined.filter { (it[1] - it[0]) * stepMs >= MIN_LEN_S * 1000 }.forEach { (from, to) ->
                result += Stretch(startOf(from), startOf(to), (from until to).maxOf { prob[it] ?: 0.0 })
            }
        }
        return result.sortedBy { it.startMs }
    }
}
