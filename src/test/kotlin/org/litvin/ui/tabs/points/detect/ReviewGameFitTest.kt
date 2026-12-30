package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.PointDetection
import org.litvin.points.PointV1
import org.litvin.scoring.DeuceRule
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.MatchStructure
import org.litvin.ui.tabs.points.detect.ReviewGameFit.Change
import org.litvin.ui.tabs.points.detect.ReviewGameFit.Point
import org.litvin.ui.tabs.points.detect.ReviewGameFit.Reason
import org.litvin.ui.tabs.points.detect.ReviewGameFit.State
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** All points are made up. */
class ReviewGameFitTest {
    private val rules = MatchRulesV1()

    /**
     * The points of games, each a text with a winner for each point: "1", "2", or "-" (no winner). Player 1 serves the first
     * game. The ids are "g<game>p<point>", from 1. The detection is 90 % sure of each winner.
     */
    private fun match(vararg games: String): MutableList<Point> = games.flatMapIndexed { g, winners ->
        winners.mapIndexed { i, char ->
            val winner = char.digitToIntOrNull()
            Point("g${g + 1}p${i + 1}", winner, false, if (winner == null) 0.5 else if (winner == 1) 0.9 else 0.1, 1 + g % 2, if (i % 2 == 0) ServeSide.DEUCE else ServeSide.AD)
        }
    }.toMutableList()

    private fun MutableList<Point>.change(id: String, change: (Point) -> Point) = apply { replaceAll { if (it.id == id) change(it) else it } }

    private fun check(points: List<Point>) = ReviewGameFit.check(points, rules, doubles = false)!!

    @Test
    fun `games that end at the server change fit, and the last game is open`() {
        val result = check(match("1111", "21222", "11122211", "1212"))
        assertEquals(listOf(State.FITS, State.FITS, State.FITS, State.NOT_CHECKED), result.games.map { it.state })
        assertEquals(listOf(1, 2, 1, null), result.games.map { it.winner })
        assertEquals(listOf(1, 2, 1, 2), result.games.map { it.server })
        assertEquals(Reason.OPEN, result.games.last().reason)
        assertEquals(21, result.games.sumOf { it.pointIds.size })
        assertTrue(result.sureness.getValue("g1p1") > 0.9)
        assertEquals(0.9, result.sureness.getValue("g4p1"), 1e-9)
    }

    @Test
    fun `the sureness is the probability over all courses of the game`() {
        // 4 points end a game only as 1111 or 2222.
        val points = match("1112", "1")
        val one = 0.9 * 0.9 * 0.9 * 0.1
        val two = 0.1 * 0.1 * 0.1 * 0.9
        val result = check(points)
        assertEquals(one / (one + two), result.sureness.getValue("g1p1"), 1e-9)
        assertEquals(two / (one + two), result.sureness.getValue("g1p4"), 1e-9)
    }

    @Test
    fun `one wrong winner gives the point and the winner that make the game fit`() {
        val points = match("1111", "1212", "1").change("g2p2") { it.copy(p1Wins = 0.4) }
        // 1212 fits with no single change.
        val open = check(points).games[1]
        assertEquals(Reason.WINNER, open.reason)
        assertNull(open.newWinner)
        assertNull(open.scoreEndId)
        // The winners end this game one point before the server changes.
        assertEquals("g1p5", check(match("112111", "1")).games[0].scoreEndId)

        val game = check(match("1112", "2222", "1")).games[0]
        assertEquals(State.CHECK, game.state)
        assertEquals("g1p4" to 1, game.pointId to game.newWinner)
    }

    @Test
    fun `with more than one possible change the check names the point but no winner`() {
        // It is 3:3. Point 6 to player 1, or point 1, 3 or 5 to player 2, ends the game at 4:2. Point 4 to player 1 ends it too early.
        val game = check(match("121212", "1").change("g1p4") { it.copy(p1Wins = 0.45) }.change("g1p6") { it.copy(p1Wins = 0.2) }).games[0]
        assertEquals(Reason.WINNER, game.reason)
        assertEquals("g1p6", game.pointId)
        assertNull(game.newWinner)
        // Point 6 gives the game to player 1, and the other changes give it to player 2.
        assertTrue(game.lastPointFirst)
        assertNull(game.gameWinner)
        assertEquals(listOf(Change("g1p6", 1), Change("g1p1", 2), Change("g1p3", 2), Change("g1p5", 2)), game.changes)
        assertEquals(listOf("g1p6", "g1p1", "g1p3", "g1p5"), game.suspects)
        assertEquals(listOf("g1p6"), game.probable)
    }

    @Test
    fun `with no single change the suspects are the points with no winner and the points that are not sure`() {
        // 4 points: 2222 has 0.95, so both winners of player 1 are suspects.
        val two = match("1212", "1").change("g1p1") { it.copy(p1Wins = 0.7) }.change("g1p3") { it.copy(p1Wins = 0.65) }
        assertEquals(listOf("g1p3", "g1p1"), check(two).games[0].suspects)
        assertEquals(listOf("g1p3", "g1p1"), check(two).games[0].probable)
        assertEquals(listOf("g1p3", "g1p4"), check(match("11--", "1")).games[0].suspects)
        assertEquals(listOf("g1p3", "g1p4"), check(match("11--", "1")).games[0].probable)
        // A game that fits, and a game that is not checked, have no suspects.
        assertEquals(listOf(emptyList(), emptyList()), check(match("1111", "1212")).games.map { it.suspects + it.probable })
    }

    @Test
    fun `the changes that lead to the same player give the game winner`() {
        // 3:3, and point 6 of player 1 is decided by the user: only a change of a point of player 2 fits.
        val user = check(match("212121", "1").change("g1p6") { it.copy(decided = true) }.change("g1p3") { it.copy(p1Wins = 0.3) }).games[0]
        assertEquals(listOf(Change("g1p3", 1), Change("g1p1", 1), Change("g1p5", 1)), user.changes)
        assertEquals(1 to false, user.gameWinner to user.lastPointFirst)
        assertEquals("g1p3", user.pointId)
        assertEquals(listOf("g1p3", "g1p1", "g1p5"), user.suspects)
        assertEquals(listOf("g1p3"), user.probable)
        assertNull(user.newWinner)

        // The only change is the last point: the game goes to the other player.
        val last = check(match("1112", "1")).games[0]
        assertEquals(listOf(Change("g1p4", 1)), last.changes)
        assertEquals(1 to false, last.gameWinner to last.lastPointFirst)
        assertEquals(listOf("g1p4"), last.suspects)

        // No single change: the game winner is known only when the user decided the last point.
        assertNull(check(match("1212", "1")).games[0].gameWinner)
        val decided = check(match("1212", "1").change("g1p4") { it.copy(decided = true) }).games[0]
        assertEquals(emptyList<Change>() to 2, decided.changes to decided.gameWinner)
        // A game that fits has its winner in the field winner.
        assertEquals(1 to null, check(match("1111", "1")).games[0].let { it.winner to it.gameWinner })
    }

    @Test
    fun `the last game must not end before its last point`() {
        // 0:3, then a point with no winner: with player 2 the game ends there, and player 2 serves 4 more points.
        val none = check(match("1111", "222-1122")).games[1]
        assertEquals(State.CHECK to Reason.WINNER, none.state to none.reason)
        assertEquals(listOf(Change("g2p4", 1)), none.changes)
        assertEquals("g2p4" to 1, none.pointId to none.newWinner)
        assertEquals(listOf("g2p4") to listOf("g2p4"), none.suspects to none.probable)
        assertTrue(none.open)
        assertNull(none.gameWinner)
        assertNull(none.scoreEndId)

        // The winners end the game at point 4, and there is a point 5. Point 5 cannot repair it.
        val early = check(match("1111", "22221").change("g2p2") { it.copy(p1Wins = 0.4) }).games[1]
        assertEquals("g2p4", early.scoreEndId)
        assertEquals(listOf("g2p2", "g2p1", "g2p3", "g2p4"), early.changes.map { it.pointId })
        assertEquals(false to null, early.lastPointFirst to early.gameWinner)
        // The user decided the last point: it still does not give the game winner.
        assertNull(check(match("1111", "22221").change("g2p5") { it.copy(decided = true) }).games[1].gameWinner)
    }

    @Test
    fun `the last game fits when it ends at its last point, and it is not checked when it does not end`() {
        // The example of the user: the point with no winner gets player 1, and the game ends 5:3 at its last point.
        listOf("2222", "221122", "22211122").forEach { last ->
            val game = check(match("1111", last)).games[1]
            assertEquals(State.FITS to 2, game.state to game.winner, last)
            assertTrue(game.open)
            assertEquals(emptyList(), game.suspects)
        }
        assertEquals(State.FITS, check(match("1111", "2222").map { it.copy(decided = true) }).games[1].state)
        listOf("1", "22", "2212", "2211212").forEach { last ->
            val result = check(match("1111", last))
            assertEquals(State.NOT_CHECKED to Reason.OPEN, result.games[1].let { it.state to it.reason }, last)
            assertEquals(0.9, result.sureness.getValue("g2p1"), 1e-9)
        }
        // The score says nothing about this point: both players can win it.
        val either = check(match("1111", "22-1")).games[1]
        assertEquals(State.CHECK, either.state)
        assertEquals(emptyList(), either.changes)
        assertNull(either.newWinner)
        assertEquals(listOf("g2p3") to listOf("g2p3"), either.suspects to either.probable)
        // The user decided all points.
        assertEquals(Reason.USER, check(match("1111", "22221").map { it.copy(decided = true) }).games[1].reason)
    }

    @Test
    fun `with a doubt about its start the last game is not checked`() {
        val reason = { points: List<Point> -> check(points).games.last().let { it.state to it.reason } }
        val open = State.NOT_CHECKED to Reason.OPEN
        assertEquals(open, reason(match("22221")))
        assertEquals(open, reason(match("1111", "22", "11112")))
        assertEquals(open, reason(match("1111", "22221").change("g1p4") { it.copy(detectedServer = null) }))
        assertEquals(open, reason(match("1111", "22221").change("g2p3") { it.copy(side = ServeSide.AD) }))
        assertEquals(State.CHECK to Reason.WINNER, reason(match("1111", "22221")))
    }

    @Test
    fun `a game with a typed score inside it is not checked, and the games beside it are`() {
        // The players lost the score: player 1 won the game at point 6 (4:2), and they played on from 40:40.
        val games = arrayOf("1111", "21112122", "1112", "2222", "1")
        val before = check(match(*games)).games
        assertEquals(State.CHECK, before[1].state)
        val result = check(match(*games).change("g2p6") { it.copy(scoreSet = true) })
        val game = result.games[1]
        assertEquals(State.NOT_CHECKED to Reason.SCORE_SET, game.state to game.reason)
        assertEquals(emptyList(), game.suspects + game.probable + game.changes.map { it.pointId })
        assertNull(game.gameWinner)
        // The sureness is the one of the detection.
        (1..8).forEach { assertEquals(0.9, result.sureness.getValue("g2p$it"), 1e-9) }
        // The games beside it are as before.
        assertEquals(before - before[1], result.games - game)
        // Also when the winners of such a game fit, the last game, and a typed score at a point that does not count.
        assertEquals(Reason.SCORE_SET, check(match("1111", "2222", "1").change("g2p2") { it.copy(scoreSet = true) }).games[1].reason)
        assertEquals(Reason.SCORE_SET, check(match("1111", "22221").change("g2p4") { it.copy(scoreSet = true) }).games[1].reason)
        assertEquals(Reason.SCORE_SET, check(match("11121", "2222").change("g1p2") { it.copy(scoreSet = true, noPoint = true) }).games[0].reason)
    }

    @Test
    fun `a typed score at the last point leaves a game that fits, and a game that does not fit is not checked`() {
        val set = { points: MutableList<Point>, id: String -> check(points.change(id) { it.copy(scoreSet = true) }) }
        val plain = check(match("1111", "2222", "1"))
        assertEquals(plain, set(match("1111", "2222", "1"), "g2p4"))
        assertEquals(State.FITS, set(match("1111", "2222"), "g2p4").games[1].state)

        val result = set(match("1111", "2221", "1"), "g2p4")
        assertEquals(State.NOT_CHECKED to Reason.SCORE_SET, result.games[1].let { it.state to it.reason })
        assertEquals(0.9, result.sureness.getValue("g2p1"), 1e-9)
    }

    @Test
    fun `a winner of the user is no suspect, and a point of the user with no winner is one`() {
        val user = match("1112", "1").change("g1p4") { it.copy(decided = true) }
        assertTrue("g1p4" !in check(user).games[0].suspects)
        val added = match("1111", "1").change("g1p2") { it.copy(winner = null, decided = true, p1Wins = null) }
        assertTrue("g1p2" in check(added).games[0].suspects)
        // With no probabilities, only the point to look at first is a suspect.
        assertEquals(listOf("g1p4"), check(match("1112", "1").map { it.copy(p1Wins = null) }).games[0].suspects)
    }

    @Test
    fun `with the same sureness the check names the point that the detection was less sure of`() {
        val points = match("1212", "1").change("g1p1") { it.copy(p1Wins = 0.83) }.change("g1p3") { it.copy(p1Wins = 0.8) }
        assertEquals("g1p3", check(points).games[0].pointId)
    }

    @Test
    fun `one point with no winner gets the winner that ends the game`() {
        val game = check(match("111-", "1")).games[0]
        assertEquals(State.CHECK, game.state)
        assertEquals("g1p4" to 1, game.pointId to game.newWinner)
        assertNull(check(match("11--", "1")).games[0].newWinner)
    }

    @Test
    fun `the check never asks to change a winner of the user`() {
        // Only the last point can make this game fit, and the user decided it.
        val points = match("1112", "1").change("g1p4") { it.copy(decided = true) }
        val game = check(points).games[0]
        assertEquals(Reason.WINNER, game.reason)
        assertNull(game.newWinner)
        assertTrue(game.pointId != "g1p4")
        assertEquals(1.0, check(points).sureness.getValue("g1p4"))
    }

    @Test
    fun `a game that the user checked in full has no message`() {
        val points = match("1112", "1").map { it.copy(decided = true) }
        assertEquals(State.NOT_CHECKED to Reason.USER, check(points).games[0].let { it.state to it.reason })
        assertEquals(State.FITS, check(match("1111", "1").map { it.copy(decided = true) }).games[0].state)
    }

    @Test
    fun `a break of the serve sides gives the two points beside it, and an added point closes the game`() {
        val points = match("1111", "212222", "1").apply { removeAll { it.id == "g2p3" } }
        val game = check(points).games[1]
        assertEquals(State.CHECK to Reason.MISSING, game.state to game.reason)
        assertEquals("g2p2" to "g2p4", game.afterId to game.beforeId)
        assertEquals(listOf("g2p2", "g2p4"), game.suspects)
        assertEquals(game.suspects, game.probable)

        // The user adds the point. It has no server and no side of the detection.
        points.add(points.indexOfFirst { it.id == "g2p4" }, Point("new", 1, true, null, null, null))
        assertEquals(listOf("g2p1", "g2p2", "new", "g2p4", "g2p5", "g2p6"), check(points).games[1].pointIds)
        assertEquals(State.FITS, check(points).games[1].state)
    }

    @Test
    fun `a game that starts on the ad side has its place at the game border`() {
        val points = match("1111", "22122", "1").apply { removeAll { it.id == "g2p1" } }
        val game = check(points).games[1]
        assertEquals("g1p4" to "g2p2", game.afterId to game.beforeId)
        assertEquals(listOf("g1p4", "g2p2"), game.suspects)
        val first = check(match("11211", "2").drop(1)).games[0]
        assertNull(first.afterId)
        assertEquals(listOf(first.beforeId), first.suspects)

        // An added point at the border goes to the game that starts on the ad side.
        points.add(4, Point("new", 2, true, null, null, null))
        val games = check(points).games
        assertEquals("new", games[1].pointIds.first())
        assertEquals(listOf(State.FITS, State.FITS), games.take(2).map { it.state })
    }

    @Test
    fun `one wrong side is no clear place`() {
        assertEquals(Reason.SIDES, check(match("112111", "1").change("g1p3") { it.copy(side = ServeSide.AD) }).games[0].reason)
        assertEquals(Reason.SIDES, check(match("1111", "1").change("g1p4") { it.copy(side = ServeSide.DEUCE) }).games[0].reason)
        assertEquals(State.FITS, check(match("1111", "1").change("g1p4") { it.copy(side = null) }).games[0].state)
    }

    @Test
    fun `a point that is no point stays in the list of its game and does not count`() {
        val points = match("1111", "2222", "1")
        points.add(2, Point("x", null, true, 0.5, 1, ServeSide.DEUCE, noPoint = true))
        val result = check(points)
        assertEquals(listOf("g1p1", "g1p2", "x", "g1p3", "g1p4"), result.games[0].pointIds)
        assertEquals(State.FITS, result.games[0].state)
        assertNull(result.sureness["x"])
    }

    @Test
    fun `a detected point with no server blocks its game and the next one`() {
        val points = match("1111", "2222", "1111", "2")
        points.add(4, Point("x", 1, false, 0.7, null, null))
        assertEquals(listOf(Reason.NO_SERVER, Reason.NO_SERVER, null, Reason.OPEN), check(points).games.map { it.reason })
        // The server of the user, or "no point", takes the block away.
        assertEquals(State.FITS, check(points.toMutableList().change("x") { it.copy(noPoint = true) }).games[1].state)
        assertEquals(State.FITS, check(points.toMutableList().change("x") { it.copy(userServer = 1) }).games[1].state)
    }

    @Test
    fun `the server of the user wins over the detected one`() {
        val points = match("112111", "2222", "1111", "2").change("g1p3") { it.copy(detectedServer = 2) }
        assertEquals(5 + 1, check(points).games.size)
        assertEquals(4, check(points.change("g1p3") { it.copy(userServer = 1) }).games.size)
    }

    @Test
    fun `a wrong server in a game closes no part of it as good`() {
        // 11112111 with a wrong server at point 5: the first 4 points look like a game.
        val points = match("2222", "11112211", "2222", "1").change("g2p5") { it.copy(detectedServer = 1) }
        val games = check(points).games
        assertEquals(listOf(4, 4, 1, 3, 4, 1), games.map { it.pointIds.size })
        assertEquals(listOf(State.FITS, State.NOT_CHECKED, State.NOT_CHECKED, State.NOT_CHECKED, State.NOT_CHECKED, State.NOT_CHECKED), games.map { it.state })
        assertEquals(Reason.BORDER, games[1].reason)
    }

    @Test
    fun `a tiebreak and other rules are not checked`() {
        val tiebreak = match("1111", "2222", "1", "22", "11", "22", "1111")
        assertEquals(setOf(State.NOT_CHECKED), check(tiebreak).games.drop(2).map { it.state }.toSet())
        assertEquals(Reason.LENGTH, check(match("1111", "1212121", "1")).games[1].reason)

        val points = match("1111", "2222", "1")
        listOf(MatchRulesV1(deuce = DeuceRule.NO_AD), MatchRulesV1(manualScoring = true), MatchRulesV1(structure = MatchStructure.SINGLE_TIEBREAK)).forEach {
            assertNull(ReviewGameFit.check(points, it, doubles = false))
        }
        assertNull(ReviewGameFit.check(points, rules, doubles = true))
        assertEquals(State.FITS, ReviewGameFit.check(points, MatchRulesV1(structure = MatchStructure.GAMES_ONLY), doubles = false)!!.games[0].state)
    }

    @Test
    fun `an empty list and a list with no server have no check`() {
        assertNull(ReviewGameFit.check(emptyList(), rules, doubles = false))
        assertNull(ReviewGameFit.check(match("1111").map { it.copy(detectedServer = null) }, rules, doubles = false))
    }

    @Test
    fun `the probability of player 1 follows the near player and a swap`() {
        val rally = DetectedRally(p1Near = true, pNearWins = 0.8)
        val point = PointV1(id = "a", startMs = 0, endMs = 5_000)
        assertEquals(0.8, ReviewGameFit.probability(point, PointDetection(rally, swapped = false))!!, 1e-9)
        assertEquals(0.2, ReviewGameFit.probability(point, PointDetection(rally, swapped = true))!!, 1e-9)
        assertNull(ReviewGameFit.probability(point, PointDetection(rally.copy(pNearWins = null), swapped = false)))
        assertNull(ReviewGameFit.probability(point, PointDetection(rally.copy(p1Near = null), swapped = false)))
    }
}
