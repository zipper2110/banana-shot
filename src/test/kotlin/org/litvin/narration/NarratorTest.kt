package org.litvin.narration

import org.litvin.OverlaySpan
import org.litvin.ScoreboardTimelineBuilder
import org.litvin.points.PointV1
import org.litvin.scoring.DeuceRule
import org.litvin.scoring.Ending
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.NarratorLevel
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringMode
import org.litvin.scoring.Sport
import org.litvin.shared.util.Edition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The lines of the narrator (B-71). In the strings of winners, "1" and "2" are the players. Player 1 serves first. */
class NarratorTest {
    private fun points(count: Int, lengthMs: Int = 8_000, gapMs: Int = 12_000) =
        List(count) { PointV1("p$it", startMs = it * (lengthMs + gapMs), endMs = it * (lengthMs + gapMs) + lengthMs) }

    private fun score(winners: String, rules: MatchRulesV1 = MatchRulesV1(), sport: Sport = Sport.TENNIS, server: Boolean = true) = ScoreV1(
        outcomes = winners.mapIndexed { i, c -> "p$i" to if (c == '1') Outcome.P1 else Outcome.P2 }.toMap(),
        player1Name = "Anna", player2Name = "Maria", rules = rules, sport = sport,
        serverMarks = if (server) mapOf("p0" to Outcome.P1) else emptyMap(),
    )

    /** The lines after the points of [winners]. The list has one more point, so that the last "before" line is there too. */
    private fun lines(winners: String, level: NarratorLevel = NarratorLevel.BASIC, score: ScoreV1 = score(winners)): List<ClipLines> {
        val points = points(winners.length + 1)
        val narration = Narrator.narrate(points, score, level)
        return points.map { assertNotNull(narration.of(it.id)) }
    }

    private fun NarrationLine?.brief() = this?.let { listOfNotNull(it.text, it.value).joinToString(" ") }

    @Test
    fun `break points have a number from the second one, and a saved break point gets a line`() {
        val lines = lines("2222".dropLast(1) + "1")
        assertEquals("BREAK POINT", lines[3].before.brief())
        assertEquals(2, lines[3].before?.player)
        assertTrue(lines[3].beforeIsChance)
        assertEquals("BREAK POINT SAVED", lines[3].after.brief())
        assertEquals("BREAK POINT 2", lines[4].before.brief())
    }

    @Test
    fun `without a server mark there are no break points and no breaks`() {
        val lines = lines("2222", score = score("2222", server = false))
        assertTrue(lines.all { it.before == null && it.after == null })
    }

    @Test
    fun `the deuce has a number from the second deuce`() {
        // 40-40, advantage player 1, deuce, advantage player 1, deuce.
        val lines = lines("1112221212")
        assertEquals("DEUCE", lines[6].before.brief())
        assertEquals("DEUCE 2", lines[8].before.brief())
        assertEquals("DEUCE 3", lines[10].before.brief())
    }

    @Test
    fun `a golden point has its own badge and no deuce`() {
        val score = score("111222", MatchRulesV1(deuce = DeuceRule.NO_AD))
        assertEquals("BREAK POINT", lines("111222", score = score)[6].before.brief())
    }

    @Test
    fun `a break and a break back`() {
        val lines = lines("2222" + "1111")
        assertEquals("BREAK", lines[3].after.brief())
        assertEquals(2, lines[3].after?.player)
        assertEquals(true, lines[3].after?.good)
        assertEquals("BREAK BACK", lines[7].after.brief())
    }

    @Test
    fun `the last game of a set has the serve for the set, the set points and the result`() {
        // Player 1 wins each game: 1-0 … 5-0. Player 2 serves the game at 5-0.
        val toFive = "1111".repeat(5)
        val lines = lines(toFive + "2222" + "1111")
        assertNull(lines[20].before, "Player 2 serves at 5-0")
        assertEquals("SERVES FOR THE SET", lines[24].before.brief())
        assertEquals("SET POINT", lines[27].before.brief())
        assertEquals("SET 1 6–1", lines[27].after.brief())
        assertNull(lines[28].before)
    }

    @Test
    fun `match points, the serve for the match and the end of the match`() {
        val set = "1111".repeat(6)
        val rules = MatchRulesV1(bestOfSets = 1)
        val lines = lines(set, NarratorLevel.NARRATOR, score(set, rules))
        // At 5-0 player 2 serves, so player 1 does not serve for the match, but has match points.
        assertEquals("MATCH POINT", lines[23].before.brief())
        assertEquals("GAME, SET, MATCH", lines[23].after.brief())
        assertEquals("Anna wins the match", lines[23].popup?.text)
        assertEquals("6–0", lines[23].popup?.value)
        assertNull(lines[24].before)
        assertFalse(lines[24].scored)
    }

    @Test
    fun `a tiebreak starts with a tag, and its points are not break points`() {
        val games = (0 until 12).joinToString("") { if (it % 2 == 0) "1111" else "2222" }
        val lines = lines(games + "222222" + "2")
        assertEquals("TIEBREAK", lines[48].before.brief())
        assertNull(lines[49].before)
        assertEquals("SET POINT", lines[54].before.brief())
        assertEquals("SET 1 7–6", lines[54].after.brief())
    }

    @Test
    fun `the Basic level has no pop-ups`() {
        assertTrue(lines("1111111111").all { it.popup == null })
    }

    @Test
    fun `the Narrator level tells points in a row, games in a row and comebacks`() {
        val streak = lines("11111", NarratorLevel.NARRATOR)
        // Two points after the "Game to love" line of the 4th point are not there yet.
        assertEquals("Game to love", streak[3].popup?.text)
        assertNull(streak[4].popup)
        val games = lines("1111".repeat(3), NarratorLevel.NARRATOR)
        assertEquals("3 games in a row", games[11].popup?.text)
        assertEquals("Anna", games[11].popup?.detail)
        val comeback = lines("222" + "11111", NarratorLevel.NARRATOR)
        assertEquals("Game won from 0–40", comeback[7].popup?.text)
    }

    @Test
    fun `a line uses no later point`() {
        val winners = "2221112211" + "1212121211" + "2222" + "11221121"
        val all = lines(winners, NarratorLevel.NARRATOR)
        for (length in 1 until winners.length) {
            val part = lines(winners.take(length), NarratorLevel.NARRATOR)
            assertEquals(all.take(length), part.take(length), "the lines of the first $length points")
        }
    }

    @Test
    fun `table tennis has game points with a number and the result of the game`() {
        val rules = MatchRulesV1.rallyGames()
        val winners = "1".repeat(10) + "2" + "1"
        val lines = lines(winners, score = score(winners, rules, Sport.TABLE_TENNIS))
        assertEquals("GAME POINT", lines[10].before.brief())
        assertEquals("GAME POINT SAVED", lines[10].after.brief())
        assertEquals("GAME POINT 2", lines[11].before.brief())
        assertEquals("GAME 1 11–1", lines[11].after.brief())
    }

    @Test
    fun `aces and double faults of the advanced markup have the count and the share`() = withPaid(true) {
        val points = points(3)
        val ace = PointDetailV1(Ending.ACE)
        val score = score("111").copy(scoringMode = ScoringMode.ADVANCED, details = mapOf("p0" to ace, "p2" to ace))
        val narration = Narrator.narrate(points, score, NarratorLevel.BASIC)
        assertEquals("ACE", narration.of("p0")?.after.brief())
        assertEquals("ACE 2 · 67%", narration.of("p2")?.after.brief())
    }

    @Test
    fun `the free version uses the Narrator level for the Pro level`() = withPaid(false) {
        assertFalse(NarratorLevel.PRO.available)
        assertEquals(lines("1111".repeat(3), NarratorLevel.NARRATOR), lines("1111".repeat(3), NarratorLevel.PRO))
    }

    @Test
    fun `the lines of a result show at the start of the next span`() {
        val spans = spans("222" + "2" + "1", points(5), idleTrim = false)
        val next = spans[4]
        val tag = next.narration.first { it.place == NarrationPlace.TAG }
        assertEquals("BREAK", tag.line.text)
        assertEquals(0L, tag.fromMs)
        assertEquals(Narration.AFTER_MS, tag.toMs)
        assertNotNull(next.narration.firstOrNull { it.place == NarrationPlace.POPUP })
    }

    @Test
    fun `in a short span the break point wins over the saved break point`() {
        val spans = spans("2221", points(5, lengthMs = 5_000), idleTrim = true)
        assertEquals(listOf("BREAK POINT"), spans[4].narration.filter { it.place == NarrationPlace.TAG }.map { it.line.text })
        assertEquals("2", spans[4].narration.first().line.value)
    }

    @Test
    fun `a clip that the video does not show gives no line`() {
        val spans = spans("2222" + "1", points(6), idleTrim = true, exported = setOf("p2", "p4"))
        assertEquals(2, spans.size)
        assertTrue(spans[1].narration.none { it.line.text == "BREAK" })
    }

    @Test
    fun `a span without a narrator does not change`() {
        val points = points(5)
        val plain = ScoreboardTimelineBuilder.build(points, score("2222").outcomes, idleTrim = false)
        assertTrue(plain.all { it.narration.isEmpty() })
        assertEquals(1, plain[1].boardParts().size)
    }

    @Test
    fun `a cut keeps the lines at their time in the video`() {
        val line = NarrationLine("BREAK")
        val span = OverlaySpan(10_000, 20_000, "", narration = listOf(NarrationCue(NarrationPlace.TAG, line, 0, 4_500)))
        assertEquals(listOf(0L to 1_500L), span.cutTo(13_000, 20_000).narration.map { it.fromMs to it.toMs })
        assertTrue(span.cutTo(15_000, 20_000).narration.isEmpty())
        assertEquals(
            listOf(BoardPart(10_000, 14_500, span.narration[0]), BoardPart(14_500, 20_000, null)),
            span.boardParts(),
        )
    }

    private fun spans(winners: String, points: List<PointV1>, idleTrim: Boolean, exported: Set<String>? = null): List<OverlaySpan> {
        val score = score(winners)
        return ScoreboardTimelineBuilder.build(
            points, score.outcomes, idleTrim, serverMarks = score.serverMarks, exportedPointIds = exported,
            narration = Narrator.narrate(points, score, NarratorLevel.NARRATOR),
        )
    }

    private fun withPaid(paid: Boolean, block: () -> Unit) {
        val old = System.getProperty(Edition.PROPERTY)
        System.setProperty(Edition.PROPERTY, paid.toString())
        try {
            block()
        } finally {
            if (old == null) System.clearProperty(Edition.PROPERTY) else System.setProperty(Edition.PROPERTY, old)
        }
    }
}
