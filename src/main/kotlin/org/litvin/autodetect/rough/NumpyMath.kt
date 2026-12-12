package org.litvin.autodetect.rough

/**
 * The summation order of numpy (A191): `np.sum` and `np.mean` along a contiguous axis add with a pairwise sum, which
 * starts from 0 and uses 8 partial sums for blocks of up to 128 values. The Rough port uses the same order where the
 * lab compares values with a limit (the audio envelopes: a hit is `onset >= 6`), so that the two give the same hits.
 */
internal object NumpyMath {
    private const val BLOCK = 128

    /** The numpy pairwise sum of [a] from [from] (inclusive) to [to] (exclusive), in double precision. */
    fun sum(a: DoubleArray, from: Int = 0, to: Int = a.size): Double {
        val n = to - from
        if (n < 8) {
            var res = 0.0
            for (i in from until to) res += a[i]
            return res
        }
        if (n <= BLOCK) {
            val r = DoubleArray(8) { a[from + it] }
            var i = 8
            while (i < n - n % 8) {
                for (j in 0 until 8) r[j] += a[from + i + j]
                i += 8
            }
            var res = ((r[0] + r[1]) + (r[2] + r[3])) + ((r[4] + r[5]) + (r[6] + r[7]))
            while (i < n) res += a[from + i++]
            return res
        }
        var n2 = n / 2
        n2 -= n2 % 8
        return sum(a, from, from + n2) + sum(a, from + n2, to)
    }

    /** The numpy pairwise sum of [a] from [from] to [to], in single precision (a float32 array). */
    fun sum(a: FloatArray, from: Int = 0, to: Int = a.size): Float {
        val n = to - from
        if (n < 8) {
            var res = 0f
            for (i in from until to) res += a[i]
            return res
        }
        if (n <= BLOCK) {
            val r = FloatArray(8) { a[from + it] }
            var i = 8
            while (i < n - n % 8) {
                for (j in 0 until 8) r[j] += a[from + i + j]
                i += 8
            }
            var res = ((r[0] + r[1]) + (r[2] + r[3])) + ((r[4] + r[5]) + (r[6] + r[7]))
            while (i < n) res += a[from + i++]
            return res
        }
        var n2 = n / 2
        n2 -= n2 % 8
        return sum(a, from, from + n2) + sum(a, from + n2, to)
    }

    /** The index of scipy.ndimage mode "reflect" (d c b a | a b c d | d c b a) for an array of [n] values. */
    fun reflect(i: Int, n: Int): Int {
        if (n == 1) return 0
        var k = i
        val period = 2 * n
        k %= period
        if (k < 0) k += period
        return if (k < n) k else period - 1 - k
    }
}
