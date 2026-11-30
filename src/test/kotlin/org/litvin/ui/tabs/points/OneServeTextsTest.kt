package org.litvin.ui.tabs.points

import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreChange
import org.litvin.scoring.ServerChangePreview
import org.litvin.scoring.Sport
import org.litvin.scoring.WinnerChange
import org.litvin.ui.tabs.points.ui.ScorePlayers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The texts of the Points tab for table tennis: one serve, games of points, and the scoreboard sample. */
class OneServeTextsTest {
    @Test
    fun `with one serve, the X button is always Serve fault, and tennis keeps Double fault on the 2nd serve`() {
        assertEquals("Serve fault", PointsScoringControls.faultLabel(1, oneServe = false))
        assertEquals("Double fault", PointsScoringControls.faultLabel(2, oneServe = false))
        assertEquals("Serve fault", PointsScoringControls.faultLabel(1, oneServe = true))
        assertEquals("Serve fault", PointsScoringControls.faultLabel(2, oneServe = true))
        assertFalse(PointsScoringControls.faultTooltip(oneServe = true).contains("2nd serve"))
        assertTrue(PointsScoringControls.faultTooltip(oneServe = false).contains("double fault"))
    }

    @Test
    fun `the server change of table tennis names a serve fault and a game`() {
        val preview = ServerChangePreview(
            winners = listOf(WinnerChange("F", 4, doubleFault = true, from = Outcome.P2, to = Outcome.P1)),
            scoreChanges = listOf(ScoreChange(set = 2, game = null, from = 2, to = 1)),
        )
        val players = ScorePlayers(p1Name = "Ana", p2Name = "Ben")
        val tt = ServerChangeText.message(preview, players, Sport.TABLE_TENNIS)
        assertTrue("Point 4: serve fault, Ben → Ana" in tt, tt)
        assertTrue("Game 2: Ben → Ana" in tt, tt)
        val tennis = ServerChangeText.message(preview, players, Sport.TENNIS)
        assertTrue("Point 4: double fault, Ben → Ana" in tennis, tennis)
        assertTrue("Set 2: Ben → Ana" in tennis, tennis)
    }

    @Test
    fun `the scoreboard sample shows a score of the sport`() {
        val tt = ScoreboardSample.of(Sport.TABLE_TENNIS, "Ana", "Ben", null, null)
        assertEquals(listOf(11 to 7, 9 to 11, 11 to 6), tt.completedSets)
        assertEquals(2 to 1, tt.setsP1 to tt.setsP2)
        assertEquals(7 to 5, tt.p1Pts to tt.p2Pts)
        assertTrue(tt.isTiebreak)
        assertEquals(0 to 0, tt.gamesP1 to tt.gamesP2)
        val tennis = ScoreboardSample.of(Sport.TENNIS, "Ana", "Ben", null, null)
        assertEquals(listOf(6 to 4), tennis.completedSets)
        assertEquals(4 to 3, tennis.gamesP1 to tennis.gamesP2)
        assertEquals(3 to 1, tennis.p1Pts to tennis.p2Pts)
        assertFalse(tennis.isTiebreak)
    }
}
