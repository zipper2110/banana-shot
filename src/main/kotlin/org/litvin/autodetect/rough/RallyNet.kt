package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The rally model of the Rough level (A191): a port of `rally_model.predict` for the model "basedelta" of the lab
 * (feature parts audio, mel, dino and dinodelta). The lab Python stays the reference.
 *
 * Steps: each part is standardized over the whole video (the numpy nanmean and nanstd of each column, float32); the
 * wide parts go through the PCA of the training (mean, components, scale) of each seed; the net is Dropout (off),
 * Linear, ReLU, a 2-layer bidirectional GRU of 64 and a Linear to one value, then the sigmoid. The output is the
 * float32 mean of the seeds: one probability for each second.
 *
 * The weights come from a JSON file of the lab export (ws/s5/a191/export_rally.py): {feats, dim, seeds: [{prep, net}]}.
 * The GRU is small (about 130000 weights for each seed), so it runs here with no ONNX Runtime.
 */
class RallyNet private constructor(val feats: List<String>, val dim: Int, private val seeds: List<Seed>) {

    /**
     * The probability of each second. [parts]: for each name of [feats], the features of each second of the video
     * (rows of the same count; the picture parts already mapped to seconds), before the standardization. [stats]: the
     * standardization numbers (mean, sd) of each part (S5 range-only read: from the full video); null: from [parts].
     */
    fun prob(parts: List<Array<FloatArray>>, stats: List<Pair<FloatArray, FloatArray>>? = null): FloatArray {
        require(parts.size == feats.size) { "${feats.size} parts needed, ${parts.size} given" }
        require(stats == null || stats.size == parts.size) { "${parts.size} standardization numbers needed" }
        val std = parts.mapIndexed { i, f -> if (stats == null) standardize(f) else standardize(f, stats[i]) }
        val n = std.first().size
        val sum = FloatArray(n)
        for (seed in seeds) {
            val p = seed.run(stack(std, seed.prep))
            for (i in 0 until n) sum[i] += p[i]
        }
        return FloatArray(n) { sum[it] / seeds.size }
    }

    internal fun stack(parts: List<Array<FloatArray>>, prep: List<Prep>): Array<FloatArray> {
        val n = parts.first().size
        val out = Array(n) { FloatArray(dim) }
        for (i in 0 until n) {
            var c = 0
            for ((k, part) in parts.withIndex()) {
                val pr = prep[k]
                val row = part[i]
                val v: DoubleArray = if (pr.pcaMean != null) {
                    val comp = pr.pcaComp!!
                    DoubleArray(comp.size) { j ->
                        var s = 0.0
                        val cj = comp[j]
                        for (q in row.indices) s += ((if (row[q].isNaN()) 0f else row[q]) - pr.pcaMean[q]) * cj[q]
                        s / pr.sd!![j]
                    }
                } else DoubleArray(row.size) { row[it].toDouble() }
                for (x in v) out[i][c++] = if (x.isNaN()) 0f else x.toFloat()
                if (pr.miss) for (x in v) out[i][c++] = if (x.isNaN()) 1f else 0f
            }
            require(c == dim) { "input width $c, the model needs $dim" }
        }
        return out
    }

    /** The prep of seed [k] (for the tests). */
    internal fun prepOf(k: Int): List<Prep> = seeds[k].prep

    internal class Prep(val pcaMean: DoubleArray?, val pcaComp: Array<DoubleArray>?, val sd: DoubleArray?, val miss: Boolean)

    internal class Gru(val wih: Array<DoubleArray>, val whh: Array<DoubleArray>, val bih: DoubleArray, val bhh: DoubleArray) {
        val h = whh[0].size

        /** One direction over the sequence [x]; [reverse] runs from the end. */
        fun run(x: Array<DoubleArray>, reverse: Boolean): Array<DoubleArray> {
            val n = x.size
            val out = Array(n) { DoubleArray(h) }
            var state = DoubleArray(h)
            val gi = DoubleArray(3 * h)
            val gh = DoubleArray(3 * h)
            for (step in 0 until n) {
                val t = if (reverse) n - 1 - step else step
                mul(wih, x[t], bih, gi)
                mul(whh, state, bhh, gh)
                val next = DoubleArray(h)
                for (j in 0 until h) {
                    val r = sigmoid(gi[j] + gh[j])
                    val z = sigmoid(gi[h + j] + gh[h + j])
                    val nn = tanh(gi[2 * h + j] + r * gh[2 * h + j])
                    next[j] = (1 - z) * nn + z * state[j]
                }
                state = next
                out[t] = next
            }
            return out
        }
    }

    internal class Seed(
        val prep: List<Prep>,
        private val inW: Array<DoubleArray>,
        private val inB: DoubleArray,
        private val layers: List<Pair<Gru, Gru>>,
        private val outW: DoubleArray,
        private val outB: Double,
    ) {
        fun run(x: Array<FloatArray>): FloatArray {
            var seq = Array(x.size) { i ->
                val v = DoubleArray(inB.size)
                mul(inW, DoubleArray(x[i].size) { x[i][it].toDouble() }, inB, v)
                for (j in v.indices) if (v[j] < 0) v[j] = 0.0
                v
            }
            for ((fwd, bwd) in layers) {
                val a = fwd.run(seq, reverse = false)
                val b = bwd.run(seq, reverse = true)
                seq = Array(seq.size) { a[it] + b[it] }
            }
            return FloatArray(seq.size) { i ->
                var s = outB
                for (j in outW.indices) s += outW[j] * seq[i][j]
                sigmoid(s).toFloat()
            }
        }
    }

    companion object {
        /** Reads the JSON file of the lab export. */
        fun load(file: File): RallyNet {
            val root = ObjectMapper().readTree(file)
            val feats = root["feats"].map { it.asText() }
            val dim = root["dim"].asInt()
            val seeds = root["seeds"].map { s ->
                val net = s["net"]
                fun m(name: String) = matrix(net[name])
                fun v(name: String) = vector(net[name])
                val layers = (0 until 2).map { l ->
                    Gru(m("gru.weight_ih_l$l"), m("gru.weight_hh_l$l"), v("gru.bias_ih_l$l"), v("gru.bias_hh_l$l")) to
                        Gru(m("gru.weight_ih_l${l}_reverse"), m("gru.weight_hh_l${l}_reverse"),
                            v("gru.bias_ih_l${l}_reverse"), v("gru.bias_hh_l${l}_reverse"))
                }
                val prep = s["prep"].map { pr ->
                    Prep(
                        pr["pca_mean"].takeUnless { it.isNull }?.let { vector(it) },
                        pr["pca_comp"].takeUnless { it.isNull }?.let { matrix(it) },
                        pr["sd"].takeUnless { it.isNull }?.let { vector(it) },
                        pr["miss"].asBoolean(),
                    )
                }
                Seed(prep, m("inp.1.weight"), v("inp.1.bias"), layers, vector(net["out.weight"]), v("out.bias").single())
            }
            return RallyNet(feats, dim, seeds)
        }

        private fun vector(node: JsonNode): DoubleArray = node["data"].map { it.asDouble() }.toDoubleArray()

        private fun matrix(node: JsonNode): Array<DoubleArray> {
            val shape = node["shape"].map { it.asInt() }
            val data = vector(node)
            return Array(shape[0]) { r -> data.copyOfRange(r * shape[1], (r + 1) * shape[1]) }
        }

        private fun sigmoid(x: Double) = 1.0 / (1.0 + exp(-x))

        private fun mul(w: Array<DoubleArray>, x: DoubleArray, b: DoubleArray, out: DoubleArray) {
            for (j in w.indices) {
                var s = b[j]
                val row = w[j]
                for (q in x.indices) s += row[q] * x[q]
                out[j] = s
            }
        }

        /** The numpy per-match standardization: (f - nanmean) / (nanstd + 1e-6) of each column, in float32. */
        internal fun standardize(f: Array<FloatArray>): Array<FloatArray> = if (f.isEmpty()) f else standardize(f, stats(f))

        /** The standardization with the numbers [st] (mean, sd) of each column. */
        internal fun standardize(f: Array<FloatArray>, st: Pair<FloatArray, FloatArray>): Array<FloatArray> {
            val (mean, sd) = st
            return Array(f.size) { i -> FloatArray(f[i].size) { c -> (f[i][c] - mean[c]) / (sd[c] + 1e-6f) } }
        }

        /** The numpy nanmean and nanstd of each column of [f] (float32), the numbers of [standardize]. */
        fun stats(f: Array<FloatArray>): Pair<FloatArray, FloatArray> {
            val cols = f[0].size
            val sum = FloatArray(cols)
            val cnt = IntArray(cols)
            for (row in f) for (c in 0 until cols) if (!row[c].isNaN()) { sum[c] += row[c]; cnt[c]++ }
            val mean = FloatArray(cols) { sum[it] / cnt[it] }
            val sq = FloatArray(cols)
            for (row in f) for (c in 0 until cols) if (!row[c].isNaN()) { val d = row[c] - mean[c]; sq[c] += d * d }
            val sd = FloatArray(cols) { sqrt(sq[it] / cnt[it]) }
            return mean to sd
        }
    }
}
