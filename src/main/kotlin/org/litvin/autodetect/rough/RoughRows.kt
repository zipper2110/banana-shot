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

    /** One row: [start] and [end] in seconds of the video, and the mean probability [prob]. */
    data class Row(val start: Double, val end: Double, val prob: Double)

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
