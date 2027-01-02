package org.litvin.stats

import org.junit.jupiter.api.extension.ExtendWith
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.ErrorKind
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.Ratio
import org.litvin.scoring.ScoreV1
import org.litvin.shared.util.PaidEdition
import org.litvin.ui.tabs.points.detect.AdvancedReview
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@ExtendWith(PaidEdition::class)
class MatchSummaryTest {
    private val names = PerPlayer("Ann", "Bea")

    @Test
    fun tooFewPointsGiveNoSummary() {
        val report = report("1111".repeat(4))

        assertNull(summary(report))
    }

    @Test
    fun theResultAndWhatDecidedIt() {
        // Ann wins 6-0 and all 24 points. All points are short (5 s).
        val summary = summary(report("1111".repeat(6)))!!

        assertEquals(1, summary.winner)
        assertEquals("6-0", summary.score)
        assertEquals(SummaryTopic.SHORT_POINTS, summary.decided?.topic)
        assertEquals(
            listOf(
                "Ann won the match 6-0.",
                "What decided it: Ann won 24 of 24 short points (≤ 10\u00a0s).",
            ),
            summary.lines(names).map { it.text }.take(2),
        )
    }

    @Test
    fun theResultHasTheViewOfTheWinner() {
        val summary = summary(report("2222".repeat(6)))!!

        assertEquals(2, summary.winner)
        assertEquals("Bea won the match 6-0.", summary.lines(names).first().text)
    }

    @Test
    fun aWeakSideSaysWhatTheNumberMeans() {
        val report = report("1111".repeat(6))
        val detected = DetectedStats(
            serveSpeed = PerPlayer(Average(1200.0, 10), Average(1000.0, 10)),
            errorKinds = ErrorKind.entries.associateWith { PerPlayer(0, 0) } + (ErrorKind.NET to PerPlayer(1, 9)),
        )

        val summary = summary(report, detected)!!

        // The faster serve is a strong side of Ann. Fewer balls into the net is not a strong side, but more balls
        // into the net is a weak side of Bea.
        assertEquals(listOf(SummaryTopic.SERVE_SPEED), summary.strong.map { it.topic })
        assertEquals(listOf(SummaryTopic.NET_ERRORS), summary.weak.map { it.topic })
        val weak = summary.lines(names).first { it.weak }
        assertEquals(MatchSummary.Line("Bea hit more balls into the net: about 9, Ann about 1. Each one is a lost point.", 2, weak = true), weak)
    }

    @Test
    fun theShotCountReplacesTheClipLengthWhenBothSayTheSame() {
        // All clips are short, and Ann won them all. The detection counts 1 to 4 shots in 20 of them.
        val report = report("1111".repeat(6))
        fun topics(p1: Int) = summary(report, DetectedStats(lengthGroups = DetectedStats.LENGTH_GROUPS.mapIndexed { index, _ ->
            if (index == 0) PerPlayer(Ratio(p1, 20), Ratio(20 - p1, 20)) else PerPlayer(Ratio(0, 0), Ratio(0, 0))
        }))?.facts.orEmpty().map { it.topic }

        assertEquals(true, SummaryTopic.SHORT_RALLIES in topics(20))
        assertEquals(false, SummaryTopic.SHORT_POINTS in topics(20))
        // Bea won the points of 1 to 4 shots: the two measures do not agree, so neither is a fact
        assertEquals(false, topics(0).any { it == SummaryTopic.SHORT_RALLIES || it == SummaryTopic.SHORT_POINTS })
        // With no shot fact, the clip length stays
        assertEquals(true, SummaryTopic.SHORT_POINTS in topics(10))
    }

    @Test
    fun aTopicWithoutItsRowInTheTabIsNotUsed() {
        val report = report("1111".repeat(6))
        val rows = StatRows.build(report.match, report.score.rules).filter { it.stat != MatchStat.SHORT_POINTS_WON }

        assertNull(MatchSummary.of(report.match, rows, report.setScores(), false, StatsSettingsV1(), null))
    }

    @Test
    fun withADoubtAboutTheServersTheSummaryHasNoServeNumbers() {
        // Ann wins all points: break points and return games qualify (each game is a break of Bea or a hold of Ann)
        val report = report("1111".repeat(12))
        val rows = StatRows.build(report.match, report.score.rules)
        val normal = MatchSummary.of(report.match, rows, report.setScores(), false, StatsSettingsV1(), null)!!
        val checked = MatchSummary.of(report.match, rows, report.setScores(), false, StatsSettingsV1(), null, serveCheckFrom = 30)!!

        assertEquals(true, normal.facts.any { it.topic.server })
        assertEquals(false, checked.facts.any { it.topic.server })
        val last = checked.lines(names).last()
        assertEquals(30, last.pointIndex)
        assertEquals(
            "The serve numbers wait for a check: from point 31 on, the detection sees the other player serving. Click to open the point.",
            last.text,
        )
    }

    @Test
    fun eachSentenceNamesItsPoints() {
        // Ann wins all points of 12 games. Ann serves the odd games, Bea the even games.
        val report = report("1111".repeat(12))
        val score = report.score
        val pointsOf = SummaryPoints(
            report.points, score.outcomes, score.details, report.timeline, score.rules.normalized(), report.points.indices,
            StatsSettingsV1(), null,
        )

        // Ann has a break point at 0-40 in each game of Bea: the last point of the game
        assertEquals(listOf(7, 15, 23, 31, 39, 47), pointsOf.of(SummaryTopic.BREAK_POINTS, 1, weak = false))
        assertEquals(emptyList(), pointsOf.of(SummaryTopic.BREAK_POINTS, 1, weak = true))
        // Bea lost all return games: the last point of each game of Ann
        assertEquals(listOf(3, 11, 19, 27, 35, 43), pointsOf.of(SummaryTopic.RETURN_GAMES, 2, weak = true))
        // A speed has no points
        assertEquals(emptyList(), pointsOf.of(SummaryTopic.SERVE_SPEED, 1, weak = false))

        val summary = summary(report)!!
        val lines = summary.lines(names, pointsOf)
        assertEquals(emptyList(), lines.first().points, "The result opens no point")
        val decided = lines[1]
        assertEquals(SummaryTopic.SERVICE_POINTS, summary.decided?.topic)
        assertEquals(pointsOf.of(SummaryTopic.SERVICE_POINTS, 1, weak = false), decided.points)
        assertEquals(24, decided.points.size)
        assertEquals(0, decided.pointIndex)
    }

    @Test
    fun whatToWorkOnComesAfterThePlayers() {
        val report = report("1111".repeat(6))
        val rows = StatRows.build(report.match, report.score.rules)
        val area = WorkCandidate(WorkArea.NET_ERRORS, 2, Ratio(9, 10), null, 3.8, listOf(3, 5))
        val summary = MatchSummary.of(report.match, rows, report.setScores(), false, StatsSettingsV1(), null, work = listOf(area))!!

        val lines = summary.lines(names)
        val title = lines.indexOfFirst { it.heading }
        assertEquals("What to work on", lines[title].text)
        assertEquals(
            MatchSummary.Line("Most errors of Bea went into the net: about 9 of 10.", 2, weak = true, points = listOf(3, 5)),
            lines[title + 1],
        )
    }

    @Test
    fun aMatchThatTheEngineDidNotEndNamesTheSetsThatEnded() {
        // Best of 3: Ann wins the first set 6-0, Bea leads the second set 2-0. The video can be a part of the match.
        val report = report("1111".repeat(6) + "2222".repeat(2))
        assertEquals(listOf(false, true, false), listOf(0, 1, 2).map(report::scopeEnded))

        val summary = open(report)
        assertNull(summary.score)
        assertEquals("Ann won the first set 6-0.", summary.lines(names).first().text)
        assertEquals(1, summary.lines(names).first().player)
    }

    @Test
    fun eachEndedSetHasItsOwnWinner() {
        val report = report("1111".repeat(6) + "2222".repeat(6) + "1111")
        // The faster serve of Ann is a fact, so that the summary has a fact
        val detected = DetectedStats(serveSpeed = PerPlayer(Average(1200.0, 10), Average(1000.0, 10)))

        val first = open(report, detected).lines(names).first()
        assertEquals("Ann won the first set 6-0. Bea won the second set 6-0.", first.text)
        assertEquals(0, first.player)
    }

    @Test
    fun withNoEndedSetTheResultIsThePointsWon() {
        val summary = open(report("1111".repeat(5)))

        assertEquals("Ann won more points: 20 of 20.", summary.lines(names).first().text)
    }

    @Test
    fun aMatchThatTheEngineEndedHasItsScore() {
        val report = report("1111".repeat(6), MatchRulesV1(bestOfSets = 1))

        assertEquals(true, report.scopeEnded(0))
        assertEquals("Ann won the match 6-0.", open(report).lines(names).first().text)
    }

    @Test
    fun withTheServeNoteTheResultIsThePointsWon() {
        val report = report("1111".repeat(6), MatchRulesV1(bestOfSets = 1))
        val rows = StatRows.build(report.match, report.score.rules)
        val summary = MatchSummary.of(report.match, rows, report.setScores(), false, StatsSettingsV1(), null, serveCheckFrom = 3)!!

        assertEquals(
            "Ann won more points: 24 of 24. The score can change when the servers are correct.",
            summary.lines(names).first().text,
        )
    }

    @Test
    fun breakPointsAndDeuceGamesWaitForTheCheckOfWinnersThatAreNotSure() {
        // Ann wins all points: break points qualify. Point 6 is in a game of Bea with a break point, and it has a
        // detected winner that is not sure (70 %).
        val mark = AutoMarkV1(winnerPercent = 70)
        val report = report("1111".repeat(12), auto = mapOf("p6" to mark))
        val range = StatsCard.range(report, 0)
        fun unsure(r: StatsReport) = SummaryPoints(
            r.points, r.score.outcomes, r.score.details, r.timeline, r.score.rules, range, StatsSettingsV1(), null,
        ).unsureTopics()
        val rows = StatRows.build(report.match, report.score.rules)

        assertEquals(setOf(SummaryTopic.BREAK_POINTS), unsure(report))
        val summary = MatchSummary.of(report.match, rows, report.setScores(), false, StatsSettingsV1(), null, unsure = unsure(report))!!
        assertEquals(false, summary.facts.any { it.topic == SummaryTopic.BREAK_POINTS })
        // A checked point, a game that the user accepted, or a sure winner: the topic comes back
        for (done in listOf(mark.copy(checked = true), mark.copy(gameAccepted = true), mark.copy(winnerPercent = 90))) {
            assertEquals(emptySet(), unsure(report("1111".repeat(12), auto = mapOf("p6" to done))))
        }
    }

    @Test
    fun theRatingsWaitForTheCheckOfWinnersThatAreNotSure() {
        val mark = AutoMarkV1(winnerPercent = 70)
        val all = 0..47
        assertEquals(false, report("1111".repeat(12)).ratingsWait(all, null))
        assertEquals(true, report("1111".repeat(12), auto = mapOf("p6" to mark)).ratingsWait(all, null))
        // Only the points of the range count
        assertEquals(false, report("1111".repeat(12), auto = mapOf("p6" to mark)).ratingsWait(24..47, null))
        assertEquals(false, report("1111".repeat(12), auto = mapOf("p6" to mark.copy(checked = true))).ratingsWait(all, null))

        val report = report("1111".repeat(12), auto = mapOf("p6" to mark))
        val rows = StatRows.build(report.match, report.score.rules, ratingsWait = report.ratingsWait(all, null))
        val ratings = rows.filter { it.stat.group == StatGroup.RATINGS }
        // One row with the reason for the whole group: the card cannot select it
        assertEquals(listOf(MatchStat.RATING_OVERALL), ratings.map { it.stat })
        assertEquals(StatRows.RATINGS_WAIT, ratings.single().unavailableReason)
        assertEquals(false, ratings.single().available)
    }

    @Test
    fun theNotSureLimitIsTheLimitOfTheReview() {
        assertEquals((AdvancedReview.NOT_SURE_BELOW * 100).roundToInt(), SummaryPoints.NOT_SURE_PERCENT)
    }

    private fun open(report: StatsReport, detected: DetectedStats? = null): MatchSummary {
        val rows = StatRows.build(report.match, report.score.rules, detected = detected)
        return MatchSummary.of(
            report.match, rows, report.setScores(), false, StatsSettingsV1(), detected,
            ended = report.scopeEnded(0), setWinners = report.setWinners(),
        )!!
    }

    @Test
    fun aSetScoreFlipsForPlayer2() {
        assertEquals("6-4", MatchSummary.flip("4-6"))
        assertEquals("[10-7]", MatchSummary.flip("[7-10]"))
    }

    private fun summary(report: StatsReport, detected: DetectedStats? = null): MatchSummary? {
        val rows = StatRows.build(report.match, report.score.rules, detected = detected)
        return MatchSummary.of(report.match, rows, report.setScores(), false, StatsSettingsV1(), detected)
    }

    private fun report(winners: String, rules: MatchRulesV1 = MatchRulesV1(), auto: Map<String, AutoMarkV1> = emptyMap()): StatsReport {
        val points = (1..winners.length).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000, auto = auto["p$it"]) }
        val outcomes = points.zip(winners.toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 }
        return StatsReport.build(EdlV1(points = points), ScoreV1(outcomes = outcomes, serverMarks = mapOf("p1" to Outcome.P1), rules = rules))
    }
}
