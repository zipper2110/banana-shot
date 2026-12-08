package org.litvin.stats

import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreV1
import org.litvin.shared.util.PaidEdition
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The performance ratings (B-77) are a paid feature since 2026-12-08 (docs/paid-features.md). */
class RatingsEditionTest {
    private val ratingStats = MatchStat.entries.filter { it.group == StatGroup.RATINGS }
    private val basicRatingKeys = listOf("rating_overall", "rating_serve", "rating_return", "rating_pressure")

    @Test
    fun `the free version has no ratings group`() = PaidEdition.with(paid = false) {
        assertFalse(StatGroup.RATINGS.available)
        assertTrue(ratingStats.none { it.available })
        assertTrue(StatGroup.entries.filter { it != StatGroup.RATINGS }.all { it.available })
    }

    @Test
    fun `the free version shows no rating rows in the table`() = PaidEdition.with(paid = false) {
        val report = report()

        assertTrue(StatRows.shownStats(report.match, report.score.rules).none { it.group == StatGroup.RATINGS })
        assertTrue(StatRows.build(report.match, report.score.rules).none { it.stat.group == StatGroup.RATINGS })
        // The other rows stay.
        assertTrue(StatRows.build(report.match, report.score.rules).any { it.stat == MatchStat.POINTS_WON })
    }

    @Test
    fun `the free version puts no rating rows on the card and keeps the stored selection`() = PaidEdition.with(paid = false) {
        val settings = StatsSettingsV1(videoMomentum = false, videoStats = basicRatingKeys + "points_won")

        val content = StatsCard.content(report(), settings)

        assertEquals(listOf(MatchStat.POINTS_WON), content.rows.map { it.stat })
        // stats.json keeps the selection, so that the paid version shows the rows again.
        assertTrue(settings.inVideo(MatchStat.RATING_OVERALL))
    }

    @Test
    fun `the paid version shows the basic rating rows with values`() = PaidEdition.with(paid = true) {
        assertTrue(StatGroup.RATINGS.available)
        val report = report()

        val rows = StatRows.build(report.match, report.score.rules).filter { it.stat.group == StatGroup.RATINGS }

        // A project in basic mode has no Attack and Consistency rows (advanced mode).
        assertEquals(basicRatingKeys, rows.map { it.stat.key })
        assertTrue(rows.all { it.available }, rows.toString())
    }

    @Test
    fun `the paid version puts the selected rating rows on the card`() = PaidEdition.with(paid = true) {
        val settings = StatsSettingsV1(videoMomentum = false, videoStats = basicRatingKeys)

        val content = StatsCard.content(report(), settings)

        assertEquals(basicRatingKeys, content.rows.map { it.stat.key })
    }

    /** A close basic match of 240 points with a server mark on the first point. All basic ratings have a value. */
    private fun report(): StatsReport {
        val random = Random(SEED)
        val points = (1..240).map { PointV1(id = "p$it", startMs = it * 20_000, endMs = it * 20_000 + 6_000) }
        val outcomes = points.associate { it.id to if (random.nextDouble() < 0.53) Outcome.P1 else Outcome.P2 }
        val score = ScoreV1(
            player1Name = "Alex", player2Name = "Sam",
            outcomes = outcomes, serverMarks = mapOf("p1" to Outcome.P1),
        )
        return StatsReport.build(EdlV1(points = points), score)
    }

    private companion object {
        const val SEED = 7
    }
}
