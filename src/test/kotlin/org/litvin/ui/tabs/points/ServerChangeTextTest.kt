package org.litvin.ui.tabs.points

import org.litvin.i18n.tr
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreChange
import org.litvin.scoring.ServerChangePreview
import org.litvin.scoring.Sport
import org.litvin.scoring.WinnerChange
import org.litvin.ui.tabs.points.ui.ScorePlayers
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The confirmation text of a server change uses the words of the sport. */
class ServerChangeTextTest {
    private val players = ScorePlayers(p1Name = "Ana", p2Name = "Ben")
    private val preview = ServerChangePreview(
        winners = listOf(WinnerChange("p1", 14, doubleFault = true, from = Outcome.P1, to = Outcome.P2)),
        scoreChanges = listOf(ScoreChange(set = 3, game = null, from = 1, to = 2)),
    )

    @Test
    fun `table tennis names the game and the serve fault`() {
        val message = ServerChangeText.message(preview, players, Sport.TABLE_TENNIS)
        assertTrue(tr("points.serverChange.rallyGame", "game" to 3, "from" to "Ana", "to" to "Ben") in message, message)
        assertTrue(tr("points.serverChange.serveFault", "number" to 14, "from" to "Ana", "to" to "Ben") in message, message)
        assertFalse(tr("points.serverChange.set", "set" to 3, "from" to "Ana", "to" to "Ben") in message, message)
        assertFalse(tr("points.serverChange.doubleFault", "number" to 14, "from" to "Ana", "to" to "Ben") in message, message)
    }

    @Test
    fun `tennis keeps the set and the double fault`() {
        val message = ServerChangeText.message(preview, players, Sport.TENNIS)
        assertTrue(tr("points.serverChange.set", "set" to 3, "from" to "Ana", "to" to "Ben") in message, message)
        assertTrue(tr("points.serverChange.doubleFault", "number" to 14, "from" to "Ana", "to" to "Ben") in message, message)
    }
}
