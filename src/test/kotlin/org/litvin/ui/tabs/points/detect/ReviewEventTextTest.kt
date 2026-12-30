package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.ChainShot
import org.litvin.autodetect.DetectedFault
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.PredictedEnd
import org.litvin.autodetect.ShotChain
import org.litvin.ui.tabs.points.ui.ScorePlayers
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewEventTextTest {
    private val players = ScorePlayers("Anna", "Bea")

    private fun views(vararg shots: ChainShot, near: Int? = 1) =
        ShotViews.of(DetectedRally(start = 10.0, end = 30.0, chain = ShotChain(shots = shots.toList())), near, players)

    @Test
    fun `the text names the end of the hitter and the player of the project`() {
        val shots = views(
            ChainShot(t = 10.5, near = false, how = "first", end = "out", tEnd = 11.0, court = listOf(0.5, -7.0)),
            ChainShot(t = 12.0, near = true, how = "hit", end = "own", tEnd = 12.5),
        )
        assertNull(ReviewEventText.at(shots, 10_000))
        assertEquals("Far player (Bea) served.", ReviewEventText.at(shots, 10_800))
        assertEquals("Far player (Bea) served. The ball bounced out.", ReviewEventText.at(shots, 11_500))
        assertEquals("Near player (Anna) hit. The ball bounced on the side of the hitter.", ReviewEventText.at(shots, 13_000))
    }

    @Test
    fun `with no near player the text has the end only, and with no end it has the hit only`() {
        val shots = views(ChainShot(t = 10.5, near = true, how = "first", end = "none"), ChainShot(t = 12.0, near = null, end = "in", tEnd = 12.6), near = null)
        assertEquals("Near player served.", ReviewEventText.at(shots, 11_900))
        assertEquals("A player hit. The ball bounced in.", ReviewEventText.at(shots, 12_700))
    }

    @Test
    fun `the speed shows from 10 to 200 km per h, and the first shot has the serve speed of the rally`() {
        assertNull(ReviewEventText.speedText(null))
        assertNull(ReviewEventText.speedText(9.9))
        assertEquals("10\u00a0km/h", ReviewEventText.speedText(10.0))
        assertEquals("72\u00a0km/h", ReviewEventText.speedText(71.6))
        assertEquals("200\u00a0km/h", ReviewEventText.speedText(200.0))
        assertNull(ReviewEventText.speedText(200.4))
        assertNull(ReviewEventText.speedText(Double.NaN))

        val rally = DetectedRally(
            start = 10.0, end = 30.0, serveSpeedKmh = 150.0,
            chain = ShotChain(shots = listOf(ChainShot(t = 10.5, near = true, end = "in", tEnd = 11.0), ChainShot(t = 12.0, near = false, kmh = 72.0, end = "in", tEnd = 12.8))),
        )
        val shots = ShotViews.of(rally, 1, players)
        assertEquals("Near player (Anna) served, 150\u00a0km/h. The ball bounced in.", ReviewEventText.at(shots, 11_500))
        assertEquals("Far player (Bea) hit, 72\u00a0km/h. The ball bounced in.", ReviewEventText.at(shots, 13_000))
        // 206 km/h is out of the range: no number.
        assertEquals("Far player (Bea) served.", ReviewEventText.at(ShotViews.of(rally.copy(chain = ShotChain(shots = listOf(ChainShot(t = 12.0, near = false, kmh = 206.0)))), 1, players), 12_100))
    }

    @Test
    fun `a predicted end says that the end was not seen`() {
        val shots = views(ChainShot(t = 10.5, near = true, how = "first", end = "none", predicted = PredictedEnd(t = 11.2, end = "out", court = listOf(5.0, 6.0))))
        assertEquals("Near player (Anna) served. The ball bounced out (predicted).", ReviewEventText.at(shots, 11_300))
    }

    @Test
    fun `the 2nd serve chip needs a fault candidate before the start of the rally`() {
        val serve = ShotChain(shots = listOf(ChainShot(t = 4.0, near = true, end = "none", predicted = PredictedEnd(t = 4.6, end = "out"))))
        val before = DetectedRally(start = 10.0, end = 20.0, fault = DetectedFault(t = 4.0, kind = "toss+serve", chain = serve))
        assertTrue(ReviewEventText.secondServe(before))
        assertEquals("1st serve: out", ReviewEventText.firstServeEnd(before))
        // No fault field: no chip, also after a long gap.
        assertFalse(ReviewEventText.secondServe(DetectedRally(start = 10.0, end = 20.0)))
        assertFalse(ReviewEventText.secondServe(null))
        // A candidate in the rally is not a fault before the point.
        assertFalse(ReviewEventText.secondServe(before.copy(fault = before.fault?.copy(t = 10.5))))
        // A first serve with an end that was not seen: the chip has no detail.
        assertNull(ReviewEventText.firstServeEnd(before.copy(fault = DetectedFault(t = 4.0))))
    }

    @Test
    fun `the court map puts the far end at the top and the near end at the bottom`() {
        val map = ReviewCourtOverlay.CourtMap.fit(160.0, 310.0)
        assertEquals(10.0, map.scale)
        assertEquals(80.0, map.x(0.0))
        assertEquals(155.0 - 118.85, map.y(11.885), 1e-9)
        assertEquals(155.0 + 118.85, map.y(-11.885), 1e-9)
    }

    @Test
    fun `the hit and bounce labels are short and each keeps the last event of its kind`() {
        val shots = views(
            ChainShot(t = 10.5, near = false, how = "first", end = "in", tEnd = 11.0),
            ChainShot(t = 12.0, near = true, how = "hit", end = "none"),
            ChainShot(t = 13.0, near = null, how = "hit", end = "net", tEnd = 13.4),
        )
        assertNull(ReviewEventText.hitLabel(shots, 10_000))
        assertNull(ReviewEventText.bounceLabel(shots, 10_000))
        assertEquals("Serve: Bea", ReviewEventText.hitLabel(shots, 10_800))
        assertNull(ReviewEventText.bounceLabel(shots, 10_800))
        assertEquals("Bounce: in", ReviewEventText.bounceLabel(shots, 11_500))
        // The second shot has no end: the bounce label keeps the bounce of the serve.
        assertEquals("Hit: Anna", ReviewEventText.hitLabel(shots, 12_500))
        assertEquals("Bounce: in", ReviewEventText.bounceLabel(shots, 12_500))
        // With no known player, the label says "A player".
        assertEquals("Hit: A player", ReviewEventText.hitLabel(shots, 13_200))
        assertEquals("Bounce: net", ReviewEventText.bounceLabel(shots, 13_500))
    }

    @Test
    fun `the short court of the release review is 1_25 times less tall and keeps its width`() {
        val area = java.awt.geom.Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        val full = ReviewCourtOverlay.CourtMap.place(area, 20.0)
        val short = ReviewCourtOverlay.CourtMap.place(area, 20.0, ReviewCourtOverlay.SHORT_HEIGHT)
        assertEquals(full.scale, short.scale, 1e-9)
        assertEquals(full.x(-4.0), short.x(-4.0), 1e-9)
        // The top stays at its place, and each line along the court is 1.25 times nearer to the top.
        assertEquals(20.0, short.y(ReviewCourtOverlay.HALF_Y), 1e-9)
        listOf(11.885, 6.4, 0.0, -6.4, -11.885).forEach { m ->
            assertEquals((full.y(m) - 20.0) / 1.25, short.y(m) - 20.0, 1e-9)
        }
    }
}
