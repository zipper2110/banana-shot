package org.litvin

import org.litvin.export.scoreboard.SceneItem
import org.litvin.export.scoreboard.ScoreboardLayouts
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoreboardStyleId
import org.litvin.scoring.ScoringMode
import org.litvin.scoring.Sport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * B-79: the scoreboard of a table tennis project in the video (TT-7, TT-18, TT-24). The winners of the points are a
 * string, for example "1122" (player 1, 1, 2, 2).
 */
class TableTennisScoreboardTest {
    private val bestOf5 = MatchRulesV1.rallyGames(bestOf = 5)
    private val game1 = "1".repeat(11)
    private val game2 = "2".repeat(11)

    private val gamePoint get() = DisplayFormats.upper(tr("video.badge.gamePoint"))
    private val matchPoint get() = DisplayFormats.upper(tr("video.badge.matchPoint"))

    /** A span of the middle of game 3: player 1 won game 1 (11–7), player 2 won game 2 (9–11), and the points are 7–5. */
    private val liveSpan = OverlaySpan(
        startMs = 0L,
        endMs = 1_000L,
        text = "",
        p1Name = "Alice",
        p2Name = "Bob",
        isTiebreak = true,
        tbP1 = 7,
        tbP2 = 5,
        p1Pts = 7,
        p2Pts = 5,
        setsP1 = 1,
        setsP2 = 1,
        completedSets = listOf(11 to 7, 9 to 11),
        server = 2,
        sport = Sport.TABLE_TENNIS,
    )

    @Test
    fun theLiveBoardShowsThePointsAsNumbersAndTheGamesWonInTheGamesColumn() {
        val display = ScoreboardComponent.display(liveSpan)

        assertEquals("7", display.player1PointText)
        assertEquals("5", display.player2PointText)
        assertEquals(1 to 1, display.player1Games to display.player2Games)
        assertEquals(emptyList(), display.completedSets, "The usual styles have no columns for the finished games")
        assertEquals(listOf(11 to 7, 9 to 11), display.gameScores)
        assertEquals(1, display.pointLeader)
        assertEquals(2, display.server)
        assertTrue(display.showsPoints)
        assertEquals(Sport.TABLE_TENNIS, display.sport)
    }

    @Test
    fun theFinalBoardShowsTheGamesWonAndNoPoints() {
        val final = ScoreboardComponent.display(
            liveSpan.copy(
                isTiebreak = false, tbP1 = 0, tbP2 = 0, p1Pts = 0, p2Pts = 0, setsP1 = 3, setsP2 = 1, matchEnded = true,
                completedSets = listOf(11 to 7, 9 to 11, 11 to 5, 11 to 9), badge = "X",
            ),
        )

        assertEquals(3 to 1, final.player1Games to final.player2Games)
        assertFalse(final.showsPoints)
        assertEquals(emptyList(), final.completedSets)
        assertEquals(4, final.gameScores.size)
        assertEquals(0, final.server)
        assertNull(final.badge)
    }

    @Test
    fun theTimelineHasTheSportAndPlainPoints() {
        val spans = spans("1" + "1" + "2")

        assertTrue(spans.all { it.sport == Sport.TABLE_TENNIS })
        assertTrue(spans[2].text.contains("pts 2"), spans[2].text)
        val display = ScoreboardComponent.display(spans[3])
        assertEquals("2" to "1", display.player1PointText to display.player2PointText)
    }

    @Test
    fun theTimelineShowsGamePointAndMatchPointBadges() {
        // 10–0 in game 1: game point for player 1.
        val first = spans("1".repeat(10))
        assertEquals(gamePoint, first[10].badge)
        assertNull(first[9].badge, "9–0 is not a game point")

        // Player 1 won two games and leads 10–3 in game 3: match point.
        val match = spans(game1 + game1 + "1".repeat(10) + "222")
        assertEquals(matchPoint, match.last().badge)
        assertEquals(matchPoint, ScoreboardComponent.display(match.last()).badge)
    }

    @Test
    fun theStakesOfTheSnapshotAreTheStakesOfTheEngine() {
        val points = points(10)
        val snapshots = org.litvin.scoring.ScoringRules.computeSnapshotsBefore(points + PointV1("end", 999_000, 999_500), outcomes(points, "1".repeat(10)), bestOf5)

        assertEquals(org.litvin.scoring.ScoringEngine.Stake.NONE, snapshots[0].topStake)
        assertEquals(org.litvin.scoring.ScoringEngine.Stake.SET, snapshots[10].stakes.p1)
        assertEquals(org.litvin.scoring.ScoringEngine.Stake.NONE, snapshots[10].stakes.p2)
    }

    @Test
    fun tennisKeepsOnlyTheDecidingPointBadge() {
        // 40–0: a game point in tennis, but tennis shows no badge for it.
        val points = points(3)
        val spans = ScoreboardTimelineBuilder.build(points + PointV1("end", 999_000, 999_500), outcomes(points, "111"), idleTrim = false)
        assertTrue(spans.all { it.badge == null && it.sport == Sport.TENNIS })
    }

    @Test
    fun tableTennisHasNoSecondServes() {
        // Two serve faults in a row give a 2nd serve in tennis. Table tennis has no advanced mode, so the stored
        // details give no 2nd serve.
        val points = points(3)
        val score = ScoreV1(
            sport = Sport.TABLE_TENNIS,
            rules = bestOf5,
            scoringMode = ScoringMode.ADVANCED,
            outcomes = outcomes(points, "111"),
            details = mapOf("p1" to PointDetailV1(Ending.SERVE_FAULT), "p2" to PointDetailV1(Ending.SERVE_FAULT)),
        )
        assertEquals(emptySet(), ScoreboardTimelineBuilder.secondServeIds(points, score))
    }

    @Test
    fun everyStyleShowsATableTennisScoreWithoutTennisParts() {
        val display = ScoreboardComponent.display(liveSpan.copy(p1ColorHex = "#112233", p2ColorHex = "#445566"))
        ScoreboardStyleId.entries.filter { it != ScoreboardStyleId.TABLE_TENNIS }.forEach { style ->
            val texts = ScoreboardLayouts.scene(display, ScoreboardSettingsV1(style = style)).texts()

            assertTrue(texts.containsAll(listOf("ALICE", "BOB", "7", "5", "1")), "$style: $texts")
            // No finished game columns, and no tennis points.
            assertFalse(texts.any { it == "11" || it == "9" || it == "15" || it == "40" || it == "Ad" }, "$style: $texts")
        }
    }

    @Test
    fun theTableTennisStyleShowsTheFinishedGamesSmallBeforeTheGamesWon() {
        val scene = ScoreboardLayouts.scene(ScoreboardComponent.display(liveSpan), ScoreboardSettingsV1(style = ScoreboardStyleId.TABLE_TENNIS))
        val labels = scene.items.filterIsInstance<SceneItem.Label>()
        val games = labels.filter { it.text == "11" }
        val points = labels.single { it.text == "7" && it.y < labels.single { l -> l.text == "BOB" }.y }

        assertEquals(2, games.size, "One 11 for each finished game")
        assertTrue(games.all { it.size < points.size }, "The finished games are small")
        assertTrue(games.all { it.x < points.x }, "The finished games are before the points")
        // The winner of a game is bold.
        assertTrue(games.all { it.bold })
        assertFalse(labels.single { it.text == "9" }.bold)
    }

    @Test
    fun theTableTennisStyleStaysLegibleWithSevenGames() {
        val seven = listOf(11 to 9, 10 to 12, 11 to 7, 9 to 11, 13 to 11, 8 to 11, 11 to 6)
        val final = ScoreboardComponent.display(
            liveSpan.copy(isTiebreak = false, setsP1 = 4, setsP2 = 3, completedSets = seven, matchEnded = true),
        )
        val live = ScoreboardComponent.display(liveSpan.copy(setsP1 = 3, setsP2 = 3, completedSets = seven.dropLast(1)))
        val settings = ScoreboardSettingsV1(style = ScoreboardStyleId.TABLE_TENNIS)

        val finalScene = ScoreboardLayouts.scene(final, settings)
        val liveScene = ScoreboardLayouts.scene(live, settings)
        assertTrue(finalScene.texts().containsAll(listOf("13", "12", "4", "3")), "${finalScene.texts()}")
        assertFalse(finalScene.texts().any { it.contains('…') }, "No text is cut")
        // The board stays narrower than half of a 1080p frame.
        assertTrue(finalScene.width < 960.0 && liveScene.width < 960.0, "${finalScene.width} ${liveScene.width}")
        // The game scores do not overlap.
        val small = finalScene.items.filterIsInstance<SceneItem.Label>().filter { it.size < 24.0 && it.text.all(Char::isDigit) }
        small.groupBy { it.y }.values.forEach { row ->
            row.sortedBy { it.x }.zipWithNext().forEach { (a, b) -> assertTrue(b.x - a.x >= 30.0, "$a $b") }
        }
    }

    @Test
    fun aNewTableTennisProjectGetsTheTableTennisStyle() {
        val saved = ScoreboardSettingsV1(style = ScoreboardStyleId.STADIUM, sizePercent = 120)

        assertEquals(ScoreboardStyleId.TABLE_TENNIS, saved.forNewProject(Sport.TABLE_TENNIS).style)
        assertEquals(120, saved.forNewProject(Sport.TABLE_TENNIS).sizePercent)
        assertEquals(saved, saved.forNewProject(Sport.TENNIS))
        assertEquals(ScoreboardStyleId.BROADCAST, saved.copy(style = ScoreboardStyleId.TABLE_TENNIS).forNewProject(Sport.PADEL).style)
    }

    @Test
    fun anOldSavedSpanWithoutTheSportIsTennis() {
        val json = """{"startMs":0,"endMs":10,"text":""}"""
        val span = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readValue(json, OverlaySpan::class.java)
        assertEquals(Sport.TENNIS, span.sport)
    }

    private fun org.litvin.export.scoreboard.ScoreboardScene.texts() = items.filterIsInstance<SceneItem.Label>().map { it.text }

    /** The spans of [winners], and one more span after the last point. */
    private fun spans(winners: String, rules: MatchRulesV1 = bestOf5): List<OverlaySpan> {
        val points = points(winners.length)
        return ScoreboardTimelineBuilder.build(
            points + PointV1("end", 9_999_000, 9_999_500), outcomes(points, winners), idleTrim = false, rules = rules,
            sport = Sport.TABLE_TENNIS,
        )
    }

    private fun points(count: Int) = (1..count).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000) }

    private fun outcomes(points: List<PointV1>, winners: String) =
        points.zip(winners.toList()).associate { (point, c) -> point.id to if (c == '1') Outcome.P1 else Outcome.P2 }
}
