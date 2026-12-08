package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.ChainShot
import org.litvin.autodetect.DetectedFault
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.OverlayFlight
import org.litvin.autodetect.ShotChain
import org.litvin.media.OverlayShape
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.geom.Rectangle2D
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReviewCourtOverlayTest {
    private val players = ScorePlayers("Anna", "Bea")
    private val area = Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)

    /** A flight from [t0] to [t1] s along the court from y0 to y1 m (x 1 m). */
    private fun flight(t0: Double, t1: Double, y0: Double, y1: Double) = OverlayFlight(
        t0 = t0, t1 = t1, good = true,
        curve = (0..10).map { i -> val f = i / 10.0; listOf(t0 + f * (t1 - t0), 0.0, 0.0, 1.0, y0 + f * (y1 - y0)) },
    )

    private fun overlay(): ReviewCourtOverlay {
        val rally = DetectedRally(
            start = 10.0, end = 20.0, fault = DetectedFault(t = 4.0),
            chain = ShotChain(shots = listOf(
                ChainShot(t = 10.5, near = true, how = "first", kmh = 150.0, end = "in", tEnd = 11.2, court = listOf(1.0, 5.0)),
                ChainShot(t = 12.0, near = false, how = "hit", kmh = 72.0, end = "out", tEnd = 13.0, court = listOf(-2.0, -12.5)),
            )),
        )
        val shots = ShotViews.of(rally, 1, players)
        return ReviewCourtOverlay().apply {
            setPoint(rally, shots, listOf(flight(10.5, 11.2, -11.0, 5.0), flight(12.0, 13.0, 5.0, -12.5)), 10_000, 20_000)
        }
    }

    private fun lines(overlay: ReviewCourtOverlay, color: java.awt.Color) =
        overlay.shapes(area).filterIsInstance<OverlayShape.Line>().filter { it.color == color }

    @Test
    fun `the flight line of a shot shows only while the shot is in the air, and the bounce marks stay`() {
        val court = overlay()
        court.setTime(10_900)
        assertTrue(lines(court, players.p1Color).isNotEmpty(), "the serve is in the air")
        court.setTime(11_500)
        assertTrue(lines(court, players.p1Color).isEmpty(), "the serve ended")
        val marks = court.shapes(area).filterIsInstance<OverlayShape.Circle>().filter { it.fill == org.litvin.ui.commons.Palette.GREEN }
        assertEquals(1, marks.size)
        court.setTime(12_500)
        assertTrue(lines(court, players.p1Color).isEmpty())
        assertTrue(lines(court, players.p2Color).isNotEmpty(), "the return is in the air")
        court.setTime(13_500)
        assertTrue(lines(court, players.p2Color).isEmpty())
        assertEquals(2, court.shapes(area).filterIsInstance<OverlayShape.Circle>().count { it.fill == org.litvin.ui.commons.Palette.GREEN || it.fill == org.litvin.ui.commons.Palette.RED })
    }

    @Test
    fun `the court is at the place of the Expert court diagram, with the chip and the event at its left and no speed labels`() {
        val court = overlay()
        court.setTime(13_500)
        val shapes = court.shapes(area)
        // The court box: at the right, under the shot panel (14 + 160 + 10 px at a width of 1280 px).
        val box = shapes.filterIsInstance<OverlayShape.Rect>().first()
        assertEquals(1280.0 - 16.0 - DetectOverlay.DIAGRAM_WIDTH, box.x, 1e-9)
        assertEquals(184.0, box.y, 1e-9)
        val texts = shapes.filterIsInstance<OverlayShape.Text>()
        assertEquals(listOf("2", "2nd serve", "Far player (Bea) hit, 72 km/h.", "The ball bounced out."), texts.map { it.text })
        // The texts at the left of the court end at its left edge - 10 px.
        texts.drop(1).forEach { assertTrue(it.x < box.x - 10.0, it.text) }
        assertEquals(1, texts.count { it.text.contains("km/h") })
    }

    @Test
    fun `with no detection data the overlay draws nothing`() {
        val court = ReviewCourtOverlay()
        court.setPoint(null, emptyList(), emptyList(), 0, 0)
        assertEquals(emptyList(), court.shapes(area))
        assertEquals("", court.eventText)
    }

    @Test
    fun `the event text has one sentence on each line`() {
        assertEquals(listOf("Far player (Bea) hit, 72 km/h.", "The ball bounced out."), ReviewCourtOverlay.sentences("Far player (Bea) hit, 72 km/h. The ball bounced out."))
        assertEquals(listOf("No shot yet."), ReviewCourtOverlay.sentences("No shot yet."))
        assertEquals(emptyList(), ReviewCourtOverlay.sentences(""))
    }
}
