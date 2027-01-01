package org.litvin.stats

import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.ErrorKind
import org.litvin.scoring.Outcome
import org.litvin.scoring.Ratio
import org.litvin.scoring.ScoreV1
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkAreasTest {
    @Test
    fun aWeakSetIsComparedWithTheOtherSetsOfTheSamePlayer() {
        // Ann wins all points of set 1 and no point of set 2
        val report = report("1111".repeat(6) + "2222".repeat(6))

        val best = areas(report).lines(1).single()

        assertEquals(WorkArea.SET, best.area)
        assertEquals(2, best.set)
        assertEquals(Ratio(0, 24), best.value)
        assertEquals(Ratio(24, 24), best.reference)
        assertEquals((24..47).toList(), best.points)
    }

    @Test
    fun anErrorKindIsAPartOfTheOwnErrors() {
        val report = report("1111".repeat(6))
        val ids = report.points.map { it.id }
        val detected = DetectedStats(
            errorPoints = mapOf(
                ErrorKind.NET to ids.take(9).map { it to 2 },
                ErrorKind.LONG to listOf(ids[9] to 2),
            ),
        )

        val best = areas(report, detected).lines(2).single()

        assertEquals(WorkArea.NET_ERRORS, best.area)
        assertEquals(Ratio(9, 10), best.value)
        assertEquals((0..8).toList(), best.points)
    }

    @Test
    fun anErrorKindBelowAClearMajorityGivesNoLine() {
        val report = report("1111".repeat(6))
        val ids = report.points.map { it.id }
        // 5 of 10 errors into the net: not 60 %
        val detected = DetectedStats(
            errorPoints = mapOf(ErrorKind.NET to ids.take(5).map { it to 2 }, ErrorKind.LONG to ids.drop(5).take(5).map { it to 2 }),
        )

        assertEquals(emptyList(), areas(report, detected).lines(2))
    }

    @Test
    fun fewCasesGiveNoLine() {
        // Bea wins the first game and Ann the second: each part has fewer than 10 points
        val report = report("22221111")

        assertEquals(emptyList(), areas(report).lines(1))
        assertEquals(emptyList(), areas(report).lines(2))
    }

    private fun areas(report: StatsReport, detected: DetectedStats? = null) = WorkAreas(
        report.points, report.score.outcomes, report.score.details, report.timeline, report.score.rules.normalized(),
        report.points.indices, report.setRanges, StatsSettingsV1(), detected,
    )

    private fun report(winners: String): StatsReport {
        val points = (1..winners.length).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000) }
        val outcomes = points.zip(winners.toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 }
        return StatsReport.build(EdlV1(points = points), ScoreV1(outcomes = outcomes, serverMarks = mapOf("p1" to Outcome.P1)))
    }
}
