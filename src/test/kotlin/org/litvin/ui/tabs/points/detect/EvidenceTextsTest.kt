package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.ChainServe
import org.litvin.autodetect.ChainShot
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.NetHit
import org.litvin.autodetect.ShotChain
import org.litvin.ui.tabs.points.ui.ScorePlayers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The winner texts after E142: the winner is the evidence of the rally; only a score decoder result names the decoder. */
class EvidenceTextsTest {
    private val players = ScorePlayers(p1Name = "Ann", p2Name = "Bob")

    private fun outcome(rally: DetectedRally) = EvidenceTexts.outcomeLines(rally, near = 1, players = players)

    @Test
    fun `with no decoder the winner line names the rally evidence`() {
        val lines = outcome(DetectedRally(pBall = 0.8, pNearWins = 0.8))
        assertTrue("Rally evidence: 80\u00a0% Ann" in lines, lines.toString())
        assertFalse(lines.any { "score" in it }, lines.toString())
    }

    @Test
    fun `a result of the score decoder names the decoder and warns when it changed the winner`() {
        val lines = outcome(DetectedRally(pBall = 0.7, pNearWins = 0.4))
        assertTrue("Rally evidence: 70\u00a0% Ann → score decoder: 60\u00a0% Bob" in lines, lines.toString())
        assertTrue("Warning: the score decoder changed the winner of the rally evidence." in lines, lines.toString())
    }

    @Test
    fun `the chain and net warnings name the winner of the rally`() {
        val chain = outcome(DetectedRally(pBall = 0.8, pNearWins = 0.8, chain = ShotChain(nearWins = false)))
        assertTrue("Warning: the winner of the rally and the shot chain are different." in chain, chain.toString())
        val net = outcome(DetectedRally(pBall = 0.8, pNearWins = 0.8, netHit = NetHit(t = 10.0, hitterNear = true)))
        assertTrue("Warning: the winner of the rally is the player who hit the net." in net, net.toString())
        assertEquals(0, (chain + net).count { "score model" in it })
    }

    @Test
    fun `the found line counts the shots of the chain from the serve, as the statistics`() {
        // The clip has 25 usable flights, but the point has 3 shots: the ball before the serve does not count
        val shots = listOf(ChainShot(t = 1.0), ChainShot(t = 3.0, serve = ChainServe(side = 1)), ChainShot(t = 4.0), ChainShot(t = 5.0))
        val lines = EvidenceTexts.lines(DetectedRally(shots = 25, chain = ShotChain(shots = shots)), near = 1, players = players)
        assertEquals("Found as: a rally, 3 shots", lines.first())
        // With no serve in the chain, the line has no count
        val noServe = EvidenceTexts.lines(DetectedRally(shots = 25, chain = ShotChain(shots = shots.take(1))), near = 1, players = players)
        assertEquals("Found as: a rally", noServe.first())
    }
}
