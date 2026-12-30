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
    fun `the court is at the top right of the video, with the chip and the event at its left and no speed labels`() {
        val court = overlay()
        court.setTime(13_500)
        val shapes = court.shapes(area)
        // The court box: at the top right (14 px at a width of 1280 px), with the width of the Expert court diagram.
        val box = shapes.filterIsInstance<OverlayShape.Rect>().first()
        assertEquals(1280.0 - 16.0 - DetectOverlay.DIAGRAM_WIDTH, box.x, 1e-9)
        assertEquals(14.0, box.y, 1e-9)
        val texts = shapes.filterIsInstance<OverlayShape.Text>()
        assertEquals(listOf("2", "2nd serve", "Far player (Bea) hit, 72\u00a0km/h.", "The ball bounced out."), texts.map { it.text })
        // The texts at the left of the court end at its left edge - 10 px.
        texts.drop(1).forEach { assertTrue(it.x < box.x - 10.0, it.text) }
        assertEquals(1, texts.count { it.text.contains("km/h") })
    }

    @Test
    fun `the court goes under a scoreboard at the top right, and under the shot panel of the Expert overlay`() {
        val court = overlay()
        court.setTime(13_500)
        val scene = org.litvin.export.scoreboard.ScoreboardLayouts.scene(
            org.litvin.ScoreboardComponent.display(org.litvin.ScoreboardTimelineBuilder.build(
                points = listOf(org.litvin.points.PointV1(id = "a", startMs = 0, endMs = 1_000)),
                outcomes = emptyMap(), idleTrim = false, player1Name = "Anna", player2Name = "Bea", fullVideo = true, preview = true,
            ).first()),
            org.litvin.scoring.ScoreboardSettingsV1(),
        )
        for (position in org.litvin.scoring.ScoreboardPosition.entries) {
            val style = org.litvin.scoring.ScoreboardSettingsV1(position = position)
            court.board = scene to style
            val place = org.litvin.export.scoreboard.ScoreboardAss.place(scene, style, 0.0, 0.0, 1280.0, 720.0)
            val expected = if (position == org.litvin.scoring.ScoreboardPosition.TOP_RIGHT) place.y + scene.height * place.scale + 10.0 else 14.0
            assertEquals(expected, court.topOf(area), 1e-9, position.name)
            assertEquals(expected, court.shapes(area).filterIsInstance<OverlayShape.Rect>().first().y, 1e-9, position.name)
        }
        court.board = null
        court.underPanel = true
        assertEquals(14.0 + DetectOverlay.PANEL_HEIGHT + 10.0, court.topOf(area), 1e-9)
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

    @Test
    fun `the release review shows the last hit and the last bounce in their own places, and the box keeps its height`() {
        val court = overlay().apply { eventInside = true; secondServeChip = false; heightScale = ReviewCourtOverlay.SHORT_HEIGHT }
        fun at(ms: Long): Pair<OverlayShape.Rect, String> {
            court.setTime(ms)
            val shapes = court.shapes(area)
            val box = shapes.filterIsInstance<OverlayShape.Rect>().first()
            val caption = shapes.filterIsInstance<OverlayShape.Text>().filter { kotlin.math.abs(it.x - (box.x + ReviewCourtOverlay.CAPTION_PAD)) < 1e-9 }
            return box to caption.joinToString(" ") { it.text }
        }
        val (before, empty) = at(10_000)
        assertEquals("", empty)
        assertEquals("Serve: Anna, 150\u00a0km/h", at(10_900).second)
        assertEquals("Serve: Anna, 150\u00a0km/h Bounce: in", at(11_500).second)
        // A new hit does not remove the bounce text, and a new bounce does not remove the hit text.
        assertEquals("Hit: Bea, 72\u00a0km/h Bounce: in", at(12_500).second)
        assertEquals("Hit: Bea, 72\u00a0km/h Bounce: out", at(13_500).second)
        listOf(10_900L, 11_500L, 12_500L, 13_500L).forEach { assertEquals(before.height, at(it).first.height, 1e-9, "box height at $it ms") }
        // The court is 1.25 times less tall than its true shape.
        val full = overlay().apply { eventInside = true; secondServeChip = false }
        full.setTime(10_000)
        val fullBox = full.shapes(area).filterIsInstance<OverlayShape.Rect>().first()
        assertEquals(2 * ReviewCourtOverlay.HALF_Y * (fullBox.width / (2 * ReviewCourtOverlay.HALF_X)) * (1 - 1 / 1.25), fullBox.height - before.height, 1e-9)
    }
}
