package org.litvin.autodetect.rough

/**
 * The rally rows of the Rough level (A191): a port of `lab.segment` and `chain.segments` with no flights (the lab
 * files stay the reference). The rally probability of each second goes through a hysteresis: a row starts where the
 * probability is [HI] or more (and goes back while it stays [LO] or more, but not into the row before), and ends at
 * the first second under [LO]. Rows with a gap of less than [JOIN] s join; rows of less than [MIN_LEN] s go. The prob
 * of a row is the float32 mean of the probabilities from its start to its end (one value after the end too, as the lab).
 *
 * The limits are not the threshold setting. They are the values of the retrained rally model basedelta-r2 (Rough recall
 * step 2, S3: the lowest cost of 5 x missed + 1 x false rows; before: E482 HI 0.15, LO 0.05, JOIN 3.5 s for the first
 * model, and HI 0.45, LO 0.25, MIN_LEN 2 s of chain.py, A193). The lab reference is lab.segment with these values
 * (smooth 1).
 */
object RoughRows {
    const val HI = 0.35
    const val LO = 0.15
    const val JOIN = 3.0
    const val MIN_LEN = 3.0

    /**
     * The end rule (gap program, 2026-12-21, "Dense pictures and exact bounds after E497"; S3's bound rules proposal,
     * the end part only): [RoughPipeline.rowsOf] moves the end of each row by this value, after all row rules (JOIN,
     * MIN_LEN, the range, the still rule stay on the whole seconds). The import pads are added after it, as before. The
     * fault rule uses the whole-second end ([wholeEnd]), so the found and removed rows do not change.
     * Facts (E497, ends against the true points): m1116 (held out) end abs. median 0.81 to 0.60 s, ends within 1 s 0.63
     * to 0.69; FIT6 0.80 to 0.71 s; m1220 ends within 1 s 0.67 to 0.74. The median of the fit is -0.61 s; -0.3 s cuts
     * fewer ends (FIT6 with the pads: end cuts 12 to 20, with -0.61 s 32).
     */
    const val END_SHIFT_S = -0.3

    /** The whole-second end of a row of [RoughPipeline.rowsOf] (before [END_SHIFT_S]), for the fault rule. */
    fun wholeEnd(row: Row): Double = row.end - END_SHIFT_S

    /**
     * The still-row rule (S3, 2026-12-17, gap-program.md "BC01 case done"): a row goes when its mean picture change is
     * under [STILL] x the median of the rows of the run, and its [Row.prob] is under [STILL_PROB]. Such a row has rally
     * sounds but a still picture, for example a changeover or a set break of a broadcast, where the model hears sounds
     * (applause, a ball bounce) and nobody plays. The picture change is the patch-mean column of the dinodelta part
     * ([CHANGE_COLUMN]). The rule is relative to the run, so the camera and the video quality do not change it.
     *
     * Facts of the choice (r2 curves, cost 5 x missed + 1 x false rows, the fault rule after it):
     * - The 7 labeled fit videos (leave one out): missed 35 the same, false rows 52 to 50, cost 227 to 225. The held-out
     *   m1116: the same (2 missed, 7 false). On all 9 videos, 90 % of the true rows have a change of 0.5 x the median
     *   or more.
     * - The held-out broadcast benchmark BC01: false rows 45 to 38 (13 changeovers and set breaks have a median change
     *   of 0.30), no point lost. It was not tuned on BC01 alone: a cut of 0.5 removes more on BC01, but it costs the
     *   library 10.
     * - A cut on the row probability alone (0.35 or 0.4) costs the library 39 to 70, so the picture change is needed.
     */
    const val STILL = 0.3
    const val STILL_PROB = 0.5

    /** The column of the dinodelta part with the change of the patch mean to the picture before ([RoughImage]). */
    const val CHANGE_COLUMN = 6

    /** One row: [start] and [end] in seconds of the video, and the mean probability [prob]. */
    data class Row(val start: Double, val end: Double, val prob: Double)

    /**
     * The [rows] without the still rows ([STILL]). [change] is the mean picture change of each row (the same order). With
     * fewer than 3 rows, or a median change of 0, all rows stay: there is no reference.
     */
    fun withoutStill(rows: List<Row>, change: List<Double>): List<Row> {
        require(rows.size == change.size) { "a change for each row" }
        if (rows.size < 3) return rows
        val sorted = change.sorted()
        val n = sorted.size
        val median = if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
        if (!(median > 0.0)) return rows
        return rows.filterIndexed { i, r -> !(change[i] < STILL * median && r.prob < STILL_PROB) }
    }

    /**
     * The mean of the finite [values] from the second [from] to [to] (both included, as the row prob), or 0 when there is
     * no finite value.
     */
    fun meanChange(values: FloatArray, from: Int, to: Int): Double {
        var sum = 0.0
        var count = 0
        for (i in from.coerceAtLeast(0)..minOf(to, values.size - 1)) {
            val v = values[i].toDouble()
            if (v.isFinite()) {
                sum += v
                count++
            }
        }
        return if (count == 0) 0.0 else sum / count
    }

    /** The rows of [prob] (one value for each second) inside [t0] to [t1] s ([t1] null: to the end). */
    fun rows(prob: FloatArray, t0: Double = 0.0, t1: Double? = null): List<Row> {
        val end = t1 ?: prob.size.toDouble()
        return segment(prob).filter { (a, b) -> a >= t0 && b <= end }.map { (a, b) ->
            val from = a.toInt()
            val to = minOf(b.toInt() + 1, prob.size)
            Row(a, b, (NumpyMath.sum(prob, from, to) / (to - from)).toDouble())
        }
    }

    /** lab.segment(prob, hi=HI, lo=LO, min_len=MIN_LEN, join_gap=JOIN, smooth=1, step=1). */
    internal fun segment(p: FloatArray): List<Pair<Double, Double>> {
        val segs = ArrayList<Pair<Double, Double>>()
        var inside = false
        var start = 0
        for (i in p.indices) {
            val v = p[i].toDouble()
            if (!inside && v >= HI) {
                var j = i
                while (j > 0 && p[j - 1].toDouble() >= LO && (segs.isEmpty() || (j - 1).toDouble() >= segs.last().second)) j--
                inside = true
                start = j
            } else if (inside && v < LO) {
                segs.add(start.toDouble() to i.toDouble())
                inside = false
            }
        }
        if (inside) segs.add(start.toDouble() to p.size.toDouble())
        val joined = ArrayList<Pair<Double, Double>>()
        for ((a, b) in segs) {
            if (joined.isNotEmpty() && a - joined.last().second < JOIN) joined[joined.size - 1] = joined.last().first to b
            else joined.add(a to b)
        }
        return joined.filter { (a, b) -> b - a >= MIN_LEN }
    }
}
