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

    /** R1: a gap with two stretches over 0,12, one at 0,11, and one that a row cuts. */
    private fun r1Curve(): ResultCurve {
        val prob = MutableList<Double?>(80) { 0.0 }
        (10..13).forEach { prob[it] = 0.2 }      // 10-14 s, peak 0.2
        (20..24).forEach { prob[it] = 0.15 }     // 20-25 s, peak 0.15 (more than 3,5 s after the first: not joined)
        (30..34).forEach { prob[it] = 0.11 }     // 30-35 s, peak 0.11: below PEAK_ALL
        (40..47).forEach { prob[it] = 0.3 }      // 40-48 s; a row takes 45-50 s, so 40-45 s stays
        return ResultCurve(1.0, listOf(CurvePart(0L, prob)))
    }

    @Test
    fun `R1 - each gap gives all its stretches with a peak of 0,12 or more, and a row cuts a stretch`() {
        val gaps = WarningCandidates.gaps(listOf(5_000L to 8_000L, 50_000L to 60_000L), 0L, r1Curve())
        assertEquals(listOf(0L to 5_000L, 8_000L to 50_000L, 60_000L to 80_000L), gaps)
        val taken = listOf(45_500L..50_000L)
        assertEquals(
            listOf(
                WarningCandidates.Stretch(10_000, 14_000, 0.2),
                WarningCandidates.Stretch(20_000, 25_000, 0.15),
                WarningCandidates.Stretch(40_000, 45_000, 0.3),
            ),
            WarningCandidates.curveCandidates(r1Curve(), gaps, taken),
        )
        // No point: one gap from the start of the first gap to the end of the curve
        assertEquals(listOf(0L to 80_000L), WarningCandidates.gaps(emptyList(), 0L, r1Curve()))
    }

    @Test
    fun `R1 - a curve candidate under a warning candidate or a decided record does not show`() {
        val all = WarningCandidates.curveCandidates(r1Curve(), listOf(8_000L to 50_000L), listOf(45_500L..50_000L))
        // A warning candidate at 19-24 s and a decided record ("Not a point") at 41-43 s
        val shown = WarningCandidates.notBlocked(all, listOf(19_000L..24_000L, 41_000L..43_000L))
        assertEquals(listOf(WarningCandidates.Stretch(10_000, 14_000, 0.2)), shown)
        assertEquals(all, WarningCandidates.notBlocked(all, listOf(14_000L..20_000L)), "Touching is not an overlap")
    }
}
