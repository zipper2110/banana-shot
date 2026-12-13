package org.litvin.autodetect.rough

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The sound features of the Rough level (A191): a port of the lab file `feat_audio.py`, which stays the reference.
 *
 * Input: the stereo samples of the video at 24 kHz, as 24-bit integers (ffmpeg `-ac 2 -ar 24000 -f s32le`, shifted
 * right by 8: these are the samples of the lab file audio.flac). Method: five band-pass envelopes at 5 ms steps
 * (4th-order Butterworth filters, the coefficients of scipy for 24 kHz), the background (a median of 1 s), and the
 * hit candidates (a local peak with a sharp rise). Output: one row of [COLUMNS] values for each second.
 *
 * The sums use the numpy order ([NumpyMath]), so that the hits are the same as in the lab.
 */
class RoughAudio {
    private val bands = BANDS.map { Band(it) }
    private var steps = 0

    /** Adds [frames] stereo frames of [samples] (left, right, left, ...; 24-bit integers). */
    fun add(samples: IntArray, frames: Int) {
        for (k in 0 until frames) {
            val l = samples[2 * k] / SCALE
            val r = samples[2 * k + 1] / SCALE
            val mono = (l + r) / 2f                         // numpy float32 mean of the two channels
            for (band in bands) band.add(
                when (band.spec.channel) {
                    MONO -> mono.toDouble()
                    0 -> l.toDouble()
                    else -> r.toDouble()
                },
            )
        }
        steps = bands[0].env.size
    }

    /** The features: [seconds] rows of [COLUMNS] values (feat_audio.npy of the lab). */
    fun features(seconds: Int): Array<FloatArray> {
        val db = bands[0].env.toArray()
        val lo = bands[1].env.toArray()
        val l = bands[3].env.toArray()
        val r = bands[4].env.toArray()
        val n = db.size
        val bg = medianFilter(db, MEDIAN_SIZE)
        val onset = DoubleArray(n) { db[it] - bg[it] }
        val lm = maximumFilter(onset, MAX_SIZE)
        val out = Array(seconds) { FloatArray(COLUMNS) }
        for (i in 0 until n) {
            val rise = db[i] - db[if (i < 3) 0 else i - 3]
            if (!(onset[i] >= THRESHOLDS[0] && onset[i] == lm[i] && rise > 5)) continue
            val s = (i * HOP_S).toInt()
            if (s >= seconds) continue
            val row = out[s]
            for (k in THRESHOLDS.indices) if (onset[i] >= THRESHOLDS[k]) row[k] += 1f
            row[THRESHOLDS.size] = max(row[THRESHOLDS.size].toDouble(), onset[i]).toFloat()
        }
        val lr = DoubleArray(n) { l[it] - r[it] }
        for (s in 0 until minOf(seconds, n / PER_SECOND)) {
            val a = s * PER_SECOND
            val b = a + PER_SECOND
            val row = out[s]
            row[THRESHOLDS.size + 1] = (NumpyMath.sum(bg, a, b) / PER_SECOND).toFloat()
            var top = db[a]
            for (i in a + 1 until b) top = max(top, db[i])
            row[THRESHOLDS.size + 2] = top.toFloat()
            row[THRESHOLDS.size + 3] = (NumpyMath.sum(lo, a, b) / PER_SECOND).toFloat()
            row[THRESHOLDS.size + 4] = (NumpyMath.sum(lr, a, b) / PER_SECOND).toFloat()
        }
        return out
    }

    /** The count of 5 ms steps so far. */
    val stepCount: Int get() = steps

    private class Band(val spec: BandSpec) {
        private val z = Array(spec.sos.size) { DoubleArray(2) }
        private val squares = DoubleArray(HOP)
        private var filled = 0
        val env = DoubleBuffer()

        /** scipy sosfilt (transposed direct form II), then the mean square of each step of [HOP] samples. */
        fun add(x: Double) {
            var cur = x
            for (k in spec.sos.indices) {
                val c = spec.sos[k]
                val zk = z[k]
                val y = c[0] * cur + zk[0]
                zk[0] = c[1] * cur - c[4] * y + zk[1]
                zk[1] = c[2] * cur - c[5] * y
                cur = y
            }
            squares[filled++] = cur * cur
            if (filled == HOP) {
                val e = sqrt(NumpyMath.sum(squares) / HOP) + 1e-7
                env.add(20 * log10(e))
                filled = 0
            }
        }
    }

    internal class DoubleBuffer {
        private var data = DoubleArray(1 shl 16)
        var size = 0
            private set

        fun add(v: Double) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }

        fun toArray(): DoubleArray = data.copyOf(size)
    }

    internal data class BandSpec(val name: String, val channel: Int, val sos: Array<DoubleArray>)

    companion object {
        const val SAMPLE_RATE = 24_000
        const val HOP_S = 0.005
        const val HOP = 120                     // samples of one step: int(SAMPLE_RATE * HOP_S)
        const val PER_SECOND = 200
        const val COLUMNS = 10
        const val MEDIAN_SIZE = 200
        const val MAX_SIZE = 21
        private const val MONO = -1
        private const val SCALE = 8_388_608f    // 2^23: a 24-bit sample as a float of -1 to 1 (soundfile float32)
        val THRESHOLDS = doubleArrayOf(6.0, 9.0, 12.0, 16.0, 20.0)

        // scipy.signal.butter(4, [lo, hi], btype="band", fs=24000, output="sos"): b0, b1, b2, a0, a1, a2 of each section
        private val SOS_1500_7000 = arrayOf(
            doubleArrayOf(0.07151050071840259, 0.14302100143680518, 0.07151050071840259, 1.0, -0.010472495910312848, 0.10210958931816926),
            doubleArrayOf(1.0, -2.0, 1.0, 1.0, -1.2462305520822063, 0.4294858256167241),
            doubleArrayOf(1.0, 2.0, 1.0, 1.0, 0.3659500137138745, 0.5639119184727324),
            doubleArrayOf(1.0, -2.0, 1.0, 1.0, -1.6538310586026552, 0.7978120911731363),
        )
        private val SOS_500_1500 = arrayOf(
            doubleArrayOf(0.00021313872697507883, 0.00042627745395015765, 0.00021313872697507883, 1.0, -1.6629743890914404, 0.737409538909936),
            doubleArrayOf(1.0, 2.0, 1.0, 1.0, -1.8044725669342698, 0.8327147257216042),
            doubleArrayOf(1.0, -2.0, 1.0, 1.0, -1.729988376676295, 0.8640696211714332),
            doubleArrayOf(1.0, -2.0, 1.0, 1.0, -1.9310435189358999, 0.9487203610004836),
        )
        private val SOS_4000_10000 = arrayOf(
            doubleArrayOf(0.09398085143379446, -0.18796170286758893, 0.09398085143379446, 1.0, -0.2980882766400064, 0.12197872109365554),
            doubleArrayOf(1.0, 2.0, 1.0, 1.0, 1.0301390842088836, 0.32436911570995286),
            doubleArrayOf(1.0, -2.0, 1.0, 1.0, -0.7673189938478389, 0.5992565735507716),
            doubleArrayOf(1.0, 2.0, 1.0, 1.0, 1.4993698014167158, 0.7450276090027121),
        )

        /** The bands of feat_audio.BANDS: db (mono 1.5 to 7 kHz), lo, hi, l and r. */
        internal val BANDS = listOf(
            BandSpec("db", MONO, SOS_1500_7000),
            BandSpec("lo", MONO, SOS_500_1500),
            BandSpec("hi", MONO, SOS_4000_10000),
            BandSpec("l", 0, SOS_1500_7000),
            BandSpec("r", 1, SOS_1500_7000),
        )

        /** scipy.ndimage.median_filter(a, size) with mode "reflect": the value of rank size / 2 of the window. */
        internal fun medianFilter(a: DoubleArray, size: Int): DoubleArray {
            val n = a.size
            if (n == 0) return DoubleArray(0)
            val left = size / 2
            val window = DoubleArray(size) { a[NumpyMath.reflect(it - left, n)] }.apply { sort() }
            val out = DoubleArray(n)
            for (i in 0 until n) {
                out[i] = window[size / 2]
                if (i + 1 < n) {
                    remove(window, a[NumpyMath.reflect(i - left, n)])
                    insert(window, size - 1, a[NumpyMath.reflect(i - left + size, n)])
                }
            }
            return out
        }

        /** scipy.ndimage.maximum_filter(a, size) with mode "reflect" (size odd). */
        internal fun maximumFilter(a: DoubleArray, size: Int): DoubleArray {
            val n = a.size
            val half = size / 2
            return DoubleArray(n) { i ->
                var m = Double.NEGATIVE_INFINITY
                for (k in i - half until i - half + size) m = max(m, a[NumpyMath.reflect(k, n)])
                m
            }
        }

        /** Removes one copy of [v] from the sorted [w]; the last place becomes free. */
        private fun remove(w: DoubleArray, v: Double) {
            var i = java.util.Arrays.binarySearch(w, v)
            require(i >= 0) { "value not in the window" }
            System.arraycopy(w, i + 1, w, i, w.size - i - 1)
        }

        /** Puts [v] into the sorted first [count] places of [w]. */
        private fun insert(w: DoubleArray, count: Int, v: Double) {
            var i = java.util.Arrays.binarySearch(w, 0, count, v)
            if (i < 0) i = -i - 1
            System.arraycopy(w, i, w, i + 1, count - i)
            w[i] = v
        }
    }
}
