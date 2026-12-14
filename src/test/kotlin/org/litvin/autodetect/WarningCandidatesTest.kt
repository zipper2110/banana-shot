package org.litvin.autodetect

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WarningCandidatesTest {
    /** The curve of the test: the same values give the same stretches in S4's gapfind.py (`stretches`). */
    private fun curve(offsetMs: Long = 0L): ResultCurve {
        val prob = MutableList<Double?>(60) { 0.0 }
        (10..11).forEach { prob[it] = 0.05 }; prob[14] = 0.2; prob[15] = 0.04  // 10-12 s and 14-16 s, joined over 2 s
        (20..21).forEach { prob[it] = 0.5 }                                     // 2 s only: no stretch
        (30..32).forEach { prob[it] = 0.06 }; (33..34).forEach { prob[it] = 0.01 }; (35..37).forEach { prob[it] = 0.3 }
        (45..49).forEach { prob[it] = 0.9 }                                     // after the gap
        prob[25] = null
        return ResultCurve(1.0, listOf(CurvePart(offsetMs, prob)))
    }

    @Test
    fun `the stretches are the free seconds at 0,03 or more, joined over less than 3,5 s, 3 s or longer, as in gapfind`() {
        // The row 33,2-34,6 s takes the seconds 33 and 34, so 30-33 s and 35-38 s are not joined
        val stretches = WarningCandidates.stretches(curve(), 9_500, 44_500, listOf(33_200L..34_600L))
        assertEquals(
            listOf(
                WarningCandidates.Stretch(10_000, 16_000, 0.2),
                WarningCandidates.Stretch(30_000, 33_000, 0.06),
                WarningCandidates.Stretch(35_000, 38_000, 0.3),
            ),
            stretches,
        )
        assertEquals(WarningCandidates.Stretch(35_000, 38_000, 0.3), WarningCandidates.candidate(curve(), 9_500, 44_500, listOf(33_200L..34_600L)))
    }

    @Test
    fun `with no free row in the way the near stretches join, and a part has its place on the timeline`() {
        // No row: 30-33 s and 35-38 s join over the 2 s between them
        assertEquals(WarningCandidates.Stretch(130_000, 138_000, 0.3), WarningCandidates.candidate(curve(100_000), 129_000, 140_000, emptyList()))
    }

    @Test
    fun `a gap with no stretch or no curve has no candidate`() {
        assertNull(WarningCandidates.candidate(curve(), 19_000, 29_000, emptyList()))       // only the 2 s stretch at 20 s
        assertNull(WarningCandidates.candidate(null, 0, 60_000, emptyList()))
        // A second must be fully in the gap: 10-16 s is cut to 11-16 s by a gap start at 10,5 s
        assertEquals(WarningCandidates.Stretch(11_000, 16_000, 0.2), WarningCandidates.stretches(curve(), 10_500, 19_000, emptyList()).single())
    }
}
