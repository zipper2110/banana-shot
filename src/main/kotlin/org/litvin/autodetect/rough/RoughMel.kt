package org.litvin.autodetect.rough

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * The log-mel features of the Rough level (A191): a port of the lab file `feat_mel.py`, which stays the reference.
 *
 * Input: the same 24-bit stereo samples as [RoughAudio]; the mono signal is the float32 mean of the two channels. Each
 * 10 ms frame is a power spectrum (periodic Hann window of [NFFT] samples, no centering), then [NMEL] mel bands (100 Hz
 * to 11 kHz, triangles of the HTK mel scale, not normalized) and the natural log. Output: one row of 3 x [NMEL] values
 * for each second: the mean and the max level of each band, and the mean rise (flux) of each band.
 *
 * The lab cuts the audio into blocks of [CHUNK_S] s, and the flux starts again at 0 in each block; this port does the
 * same. The frames are on one grid: frame j starts at sample j x [HOP] (a block is 60000 frames).
 *
 * A range-only read: [offsetSeconds] is the second of the video of the first sample. The frames and the blocks keep the
 * grid of the full video, and row i is the second [offsetSeconds] + i. The first frame of the read has no frame before
 * it, so its flux is 0 (as at a block start).
 */
class RoughMel(private val seconds: Int, private val offsetSeconds: Int = 0) {
    private val ring = FloatArray(NFFT)          // the last NFFT mono samples
    private var samples = 0L                     // mono samples so far
    private val firstFrame = offsetSeconds.toLong() * PER_SECOND
    private var frame = firstFrame               // the next frame to compute (on the grid of the full video)
    private val re = DoubleArray(NFFT)
    private val im = DoubleArray(NFFT)
    private val mel = DoubleArray(NMEL)
    private val prev = DoubleArray(NMEL)
    private val sumLevel = DoubleArray(NMEL)
    private val maxLevel = DoubleArray(NMEL)
    private val sumFlux = DoubleArray(NMEL)
    private val out = Array(seconds) { FloatArray(3 * NMEL) }

    /** Adds [frames] stereo frames of [samples24] (left, right, left, ...; 24-bit integers). */
    fun add(samples24: IntArray, frames: Int) {
        for (k in 0 until frames) {
            val l = samples24[2 * k] / SCALE
            val r = samples24[2 * k + 1] / SCALE
            ring[(samples % NFFT).toInt()] = (l + r) / 2f
            samples++
            // frame j needs the samples j * HOP to j * HOP + NFFT - 1
            if (samples >= NFFT && (samples - NFFT) % HOP == 0L) computeFrame()
        }
    }

    /** The features: [seconds] rows of 3 x [NMEL] values (feat_mel.npy of the lab). */
    fun features(): Array<FloatArray> = out

    private fun computeFrame() {
        val j = frame++
        val second = j / PER_SECOND - offsetSeconds
        if (second >= seconds) return
        val start = samples - NFFT
        for (i in 0 until NFFT) {
            re[i] = ring[((start + i) % NFFT).toInt()] * WINDOW[i]
            im[i] = 0.0
        }
        fft(re, im)
        for (m in 0 until NMEL) {
            var s = 0.0
            val f = FB[m]
            for (b in FB_FIRST[m]..FB_LAST[m]) s += f[b] * (re[b] * re[b] + im[b] * im[b])
            mel[m] = ln(s + 1e-8)
        }
        val inSecond = (j % PER_SECOND).toInt()
        val blockStart = j % FRAMES_PER_CHUNK == 0L || j == firstFrame
        if (inSecond == 0) {
            sumLevel.fill(0.0); sumFlux.fill(0.0); maxLevel.fill(Double.NEGATIVE_INFINITY)
        }
        for (m in 0 until NMEL) {
            val flux = if (blockStart) 0.0 else max(mel[m] - prev[m], 0.0)
            sumLevel[m] += mel[m]
            sumFlux[m] += flux
            maxLevel[m] = max(maxLevel[m], mel[m])
            prev[m] = mel[m]
        }
        if (inSecond == PER_SECOND - 1) {
            val row = out[second.toInt()]
            for (m in 0 until NMEL) {
                row[m] = (sumLevel[m] / PER_SECOND).toFloat()
                row[NMEL + m] = maxLevel[m].toFloat()
                row[2 * NMEL + m] = (sumFlux[m] / PER_SECOND).toFloat()
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 24_000
        const val NFFT = 1024
        const val HOP = 240
        const val NMEL = 64
        const val CHUNK_S = 600
        const val PER_SECOND = SAMPLE_RATE / HOP                 // 100 frames
        private const val FRAMES_PER_CHUNK = (CHUNK_S * SAMPLE_RATE / HOP).toLong()
        private const val SCALE = 8_388_608f

        private val WINDOW = DoubleArray(NFFT) { 0.5 - 0.5 * cos(2 * PI * it / NFFT) }     // periodic Hann
        private val COS = DoubleArray(NFFT / 2) { cos(-2 * PI * it / NFFT) }
        private val SIN = DoubleArray(NFFT / 2) { sin(-2 * PI * it / NFFT) }
        private val BITS = IntArray(NFFT) { Integer.reverse(it) ushr (32 - 10) }

        /** The mel filters of feat_mel.mel_fb (float32 in the lab), over the NFFT / 2 + 1 bins. */
        internal val FB: Array<DoubleArray> = run {
            fun hz2mel(f: Double) = 2595 * log10(1 + f / 700)
            fun mel2hz(m: Double) = 700 * (10.0.pow(m / 2595) - 1)
            val m0 = hz2mel(100.0)
            val m1 = hz2mel(11_000.0)
            val step = (m1 - m0) / (NMEL + 1)
            val pts = DoubleArray(NMEL + 2) { if (it == NMEL + 1) mel2hz(m1) else mel2hz(m0 + it * step) }
            val bins = DoubleArray(NFFT / 2 + 1) { it * (SAMPLE_RATE.toDouble() / NFFT) }
            Array(NMEL) { i ->
                val (l, c, r) = Triple(pts[i], pts[i + 1], pts[i + 2])
                DoubleArray(bins.size) { b ->
                    max(minOf((bins[b] - l) / (c - l), (r - bins[b]) / (r - c)), 0.0).toFloat().toDouble()
                }
            }
        }
        private val FB_FIRST = IntArray(NMEL) { m -> FB[m].indexOfFirst { it > 0 }.coerceAtLeast(0) }
        private val FB_LAST = IntArray(NMEL) { m -> FB[m].indexOfLast { it > 0 }.coerceAtLeast(0) }

        /** An in-place radix-2 FFT of NFFT complex values. */
        private fun fft(re: DoubleArray, im: DoubleArray) {
            for (i in 0 until NFFT) {
                val j = BITS[i]
                if (j > i) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= NFFT) {
                val half = len / 2
                val stride = NFFT / len
                var i = 0
                while (i < NFFT) {
                    for (k in 0 until half) {
                        val wr = COS[k * stride]
                        val wi = SIN[k * stride]
                        val a = i + k
                        val b = a + half
                        val xr = re[b] * wr - im[b] * wi
                        val xi = re[b] * wi + im[b] * wr
                        re[b] = re[a] - xr; im[b] = im[a] - xi
                        re[a] += xr; im[a] += xi
                    }
                    i += len
                }
                len *= 2
            }
        }
    }
}
