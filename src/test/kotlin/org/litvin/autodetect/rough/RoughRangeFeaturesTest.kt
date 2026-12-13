package org.litvin.autodetect.rough

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * S5 range-only read: the sound features of a read that starts at a second of the video are the features of the full
 * read for the seconds inside the read (away from its first second, where the filters and the median start again).
 */
class RoughRangeFeaturesTest {
    private val rate = RoughAudio.SAMPLE_RATE
    private val seconds = 12

    /** Stereo 24-bit samples: tones that change each second, short clicks, and noise. */
    private val samples: IntArray = run {
        val rnd = Random(7)
        IntArray(2 * seconds * rate) { i ->
            val k = i / 2
            val t = k.toDouble() / rate
            val tone = 0.2 * sin(2 * PI * (300 + 150 * (k / rate)) * t)
            val click = if (k % (rate / 3) < 40) 0.6 * sin(2 * PI * 3000 * t) else 0.0
            val v = tone + click + 0.01 * (rnd.nextDouble() - 0.5) + (if (i % 2 == 0) 0.0 else 0.05 * sin(2 * PI * 90 * t))
            (v * (1 shl 22)).toInt()
        }
    }

    private fun feed(from: Int, sink: (IntArray, Int) -> Unit) {
        var k = from * rate
        val end = seconds * rate
        while (k < end) {
            val n = minOf(rate, end - k)
            sink(samples.copyOfRange(2 * k, 2 * (k + n)), n)
            k += n
        }
    }

    @Test
    fun `the mel rows of a read from second 5 are the rows of the full read`() {
        val full = RoughMel(seconds).also { m -> feed(0) { b, n -> m.add(b, n) } }.features()
        val from = 5
        val part = RoughMel(seconds - from, from).also { m -> feed(from) { b, n -> m.add(b, n) } }.features()
        // the full rows after the first second of the read are the same; the first row differs only in the flux
        for (s in from + 1 until seconds) assertTrue(full[s].contentEquals(part[s - from]), "second $s")
        val n = RoughMel.NMEL
        for (c in 0 until 2 * n) assertEquals(full[from][c], part[0][c], "second $from column $c")
    }

    @Test
    fun `the sound rows of a read from second 5 are the rows of the full read`() {
        val full = RoughAudio().also { a -> feed(0) { b, n -> a.add(b, n) } }.features(seconds)
        val from = 5
        val part = RoughAudio().also { a -> feed(from) { b, n -> a.add(b, n) } }.features(seconds - from)
        // the median of 1 s starts again at the start of the read: compare the seconds from + 2 to the end - 1
        for (s in from + 2 until seconds - 1) for (c in full[s].indices) {
            assertTrue(abs(full[s][c] - part[s - from][c]) <= 1e-4f * maxOf(1f, abs(full[s][c])), "second $s column $c: ${full[s][c]} ${part[s - from][c]}")
        }
    }
}
