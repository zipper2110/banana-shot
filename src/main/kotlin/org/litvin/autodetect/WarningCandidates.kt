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

    /**
     * R1 (the user, 2026-12-20, "R1: possible-point rows in all gaps"; S3's proposal): the peak of a curve candidate.
     * Recall is the main metric, so each gap gives all its stretches with this peak or more ([curveCandidates]).
     */
    const val PEAK_ALL = 0.12

    /** The name of the R1 rule in the records of the review. */
    const val RULE_ALL = "curveGap:p0.03,len3s,join3.5s,peak0.12"

    /** The start of the point id of a curve candidate: `cand:curve:<startMs>`. */
    const val CURVE_ID = "cand:curve:"

    /** A stretch of the curve: [startMs] to [endMs] on the timeline, and the highest probability in it ([peak]). */
    data class Stretch(val startMs: Long, val endMs: Long, val peak: Double)

    /**
     * The candidate of the gap [gapStartMs] to [gapEndMs] ([stretches]): the stretch with the highest peak, or null. The
     * gap is cut to the match range [rangeMs] of the run ([inRange]).
     */
    fun candidate(curve: ResultCurve?, gapStartMs: Long, gapEndMs: Long, taken: List<LongRange>, rangeMs: LongRange? = null): Stretch? {
        val (start, end) = inRange(listOf(gapStartMs to gapEndMs), rangeMs).singleOrNull() ?: return null
        return stretches(curve, start, end, taken).filter { it.peak >= PEAK_MIN }.maxByOrNull { it.peak }
    }

    /**
     * The match range of a run in ms on the timeline, from [DetectResult.range] (start and end in seconds), or null: the
     * run read the full video, or an old result file has no range.
     */
    fun rangeMsOf(range: List<Double>?): LongRange? =
        range?.takeIf { it.size == 2 && it[1] > it[0] }?.let { Math.round(it[0] * 1000)..Math.round(it[1] * 1000) }

    /**
     * The [gaps] (start to end in ms) inside the match range [rangeMs] of the run (the Mac check of 2.1.0, 2026-12-29:
     * possible points at 2:41 and 3:15 after a range that ended at 2:35). The run reads [RoughPipeline.MARGIN_S] s at
     * each edge of the range, and its curve has these seconds too, but the rows of the run are only in the range. A gap
     * that crosses an edge is cut at the edge, and a gap outside the range goes. [stretches] counts only the seconds
     * fully inside a gap, so a stretch at an edge is cut too, and it goes when it is then shorter than [MIN_LEN_S].
     * Null [rangeMs]: the gaps do not change.
     */
    fun inRange(gaps: List<Pair<Long, Long>>, rangeMs: LongRange?): List<Pair<Long, Long>> =
        if (rangeMs == null) {
            gaps
        } else {
            gaps.map { (start, end) -> maxOf(start, rangeMs.first) to minOf(end, rangeMs.last) }.filter { (start, end) -> end > start }
        }

    /**
     * R1: the curve candidates of all [gaps] (start to end in ms, in time order): each stretch of a gap ([stretches])
     * with a peak of [PEAK_ALL] or more. One gap can give more than one candidate (two missed points in one gap). No
     * serve warning is necessary. In time order.
     */
    fun curveCandidates(curve: ResultCurve?, gaps: List<Pair<Long, Long>>, taken: List<LongRange>): List<Stretch> =
        gaps.filter { (start, end) -> end > start }
            .flatMap { (start, end) -> stretches(curve, start, end, taken).filter { it.peak >= PEAK_ALL } }
            .sortedBy { it.startMs }

    /**
     * R1: the curve candidates that overlap none of [blocked] (start to end in ms, the end not included): a warning
     * candidate goes first, and a decided record (a point, "Not a point") stays decided.
     */
    fun notBlocked(candidates: List<Stretch>, blocked: List<LongRange>): List<Stretch> =
        candidates.filter { c -> blocked.none { c.startMs < it.last && it.first < c.endMs } }

    /**
     * R1: the gaps of the review (start to end in ms, in time order): before the first point (from [firstGapStartMs],
     * at most the start of the first point), between the neighbor points ([points]: start to end in ms), and after the
     * last point to the end of [curve]. With no point: [firstGapStartMs] to the end of the curve. The gaps are cut to
     * the match range [rangeMs] of the run ([inRange]).
     */
    fun gaps(points: List<Pair<Long, Long>>, firstGapStartMs: Long, curve: ResultCurve?, rangeMs: LongRange? = null): List<Pair<Long, Long>> {
        val end = curveEndMs(curve)
        val ordered = points.sortedBy { it.first }
        if (ordered.isEmpty()) return inRange(listOf(firstGapStartMs to end), rangeMs)
        return inRange(
            listOf(minOf(firstGapStartMs, ordered.first().first) to ordered.first().first) +
                ordered.zipWithNext { before, after -> before.second to after.first } +
                listOf(ordered.last().second to end),
            rangeMs,
        )
    }

    /** The end of [curve] in ms (the end of its last part), or 0. */
    fun curveEndMs(curve: ResultCurve?): Long {
        curve ?: return 0L
        val stepMs = (curve.stepS * 1000).toLong().coerceAtLeast(1)
        return curve.parts.maxOfOrNull { it.offsetMs + it.prob.size * stepMs } ?: 0L
    }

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
