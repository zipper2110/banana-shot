package org.litvin.autodetect

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * R1 (the user, 2026-12-20, "R1: possible-point rows in all gaps"; S3's proposal): the curve candidates of all gaps on
 * two real matches. The fixtures (src/test/resources/detect/r1) have the curve of the run, the review points at the
 * start of the review (the rows), the taken rows (also the removed rows) and the true points, in ms. No names and no
 * video. m1220: the app run of the author's match. m1116: the r3 rows of the lab (held out), the curve inside the span of
 * the evaluation. The Python port of the rule is D:\bananashot-lab\ws\s2\r1\app_rule.py; S3's reference is
 * ws/s3/dense/r1_app_rule.py.
 */
class CurveCandidatesReplayTest {
    private data class Fixture(
        val name: String = "",
        val curve: ResultCurve = ResultCurve(),
        val points: List<List<Long>> = emptyList(),
        val taken: List<List<Long>> = emptyList(),
        val truth: List<List<Long>> = emptyList(),
    )

    private data class Outcome(val candidates: List<WarningCandidates.Stretch>, val byRows: Set<Int>, val byAll: Set<Int>, val extra: Int)

    private fun replay(name: String): Outcome {
        val file = File(javaClass.getResource("/detect/r1/$name.json")!!.toURI())
        val fixture = DetectJson.mapper.readValue(file, Fixture::class.java)
        val taken = fixture.taken.map { it[0]..it[1] }
        // As the review: the gap of the first point starts FIRST_GAP_MS before the first row of the run
        val firstGapStart = ((taken.minOfOrNull { it.first } ?: 0L) - WarningCandidates.FIRST_GAP_MS).coerceAtLeast(0L)
        val gaps = WarningCandidates.gaps(fixture.points.map { it[0] to it[1] }, firstGapStart, fixture.curve)
        val candidates = WarningCandidates.curveCandidates(fixture.curve, gaps, taken)
        fun hits(start: Long, end: Long) = fixture.truth.indices.filter { start < fixture.truth[it][1] && fixture.truth[it][0] < end }
        val byRows = fixture.points.flatMap { hits(it[0], it[1]) }.toSet()
        val byAll = byRows + candidates.flatMap { hits(it.startMs, it.endMs) }
        return Outcome(candidates, byRows, byAll, candidates.count { hits(it.startMs, it.endMs).isEmpty() })
    }

    @Test
    fun `m1220 - recall 151 to 158 of 160 points with 15 candidates, among them 28, 33, 73, 100 and 149`() {
        val outcome = replay("m1220")
        assertEquals(151, outcome.byRows.size)
        assertEquals(158, outcome.byAll.size)
        assertEquals(15, outcome.candidates.size)
        assertEquals(8, outcome.extra)
        // The app point numbers of the final list (1-based) that only a candidate finds
        assertEquals(listOf(28, 33, 71, 73, 74, 100, 149), (outcome.byAll - outcome.byRows).sorted().map { it + 1 })
    }

    @Test
    fun `m1116 - recall 196 to 197 of 197 points with 10 candidates, among them the point at 0-16-43`() {
        val outcome = replay("m1116")
        assertEquals(196, outcome.byRows.size)
        assertEquals(197, outcome.byAll.size)
        assertEquals(10, outcome.candidates.size)
        assertEquals(9, outcome.extra)
        assertTrue(outcome.candidates.any { it.startMs in 1_000_000L..1_006_000L }, outcome.candidates.toString())
    }
}
