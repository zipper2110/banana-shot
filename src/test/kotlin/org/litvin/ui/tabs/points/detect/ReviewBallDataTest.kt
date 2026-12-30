package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectOverlayData
import org.litvin.autodetect.OverlayEvent
import org.litvin.autodetect.OverlayFlight
import org.litvin.media.OverlayShape
import org.litvin.ui.commons.Palette
import java.awt.geom.Rectangle2D
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewBallDataTest {
    /** The video area: the same size as the source frame, so a mark is at its px place. */
    private val area = Rectangle2D.Double(0.0, 0.0, 1920.0, 1080.0)

    private val data = DetectOverlayData(
        ball = listOf(listOf(10.40, 900.0, 500.0), listOf(10.45, 910.0, 520.0), listOf(10.50, 920.0, 540.0)),
        events = listOf(
            OverlayEvent(t = 10.5, kind = "bounce", px = listOf(920.0, 540.0), court = listOf(1.0, 5.0)),     // 0: seen bounce
            OverlayEvent(t = 12.0, kind = "end", px = listOf(300.0, 700.0)),                                   // 1: the track ends
            OverlayEvent(t = 14.2, kind = "hit", px = listOf(500.0, 300.0)),                                   // 2: a volley
            OverlayEvent(t = 11.0, kind = "hit", px = listOf(600.0, 400.0)),                                   // 3: a hit
        ),
        flights = listOf(
            // a landing with a seen bounce: the bounce event is its only mark
            OverlayFlight(t0 = 10.0, t1 = 10.5, landT = 10.5, land = listOf(925.0, 545.0), landM = listOf(1.0, 5.0), good = true, used = true, bounceEv = 0, ev1 = 0),
            // a calculated landing after the end of the track: a ring
            OverlayFlight(t0 = 11.5, t1 = 12.0, landT = 12.0, land = listOf(300.0, 700.0), landM = listOf(0.0, 20.0), good = true, used = true, ev1 = 1),
            // a hit before the landing time: the ball did not land there
            OverlayFlight(t0 = 14.0, t1 = 14.2, landT = 14.5, land = listOf(500.0, 900.0), good = true, used = true, ev1 = 2),
            // a flight that the shot chain does not use
            OverlayFlight(t0 = 15.5, t1 = 16.0, landT = 16.0, land = listOf(800.0, 800.0), good = true, used = false),
        ),
    )

    private fun overlay() = ReviewBallData.overlayOf(data) { null }

    @Test
    fun `a seen bounce has one mark, a calculated landing has a ring, and hits and texts stay out`() {
        val overlay = overlay()
        // 0.3 s after the seen bounce: the cross of the bounce, no ring of its landing, no hit mark, no text
        val atBounce = overlay.shapes(10.8, area)
        assertEquals(2, atBounce.filterIsInstance<OverlayShape.Line>().count { it.color == Palette.GREEN })
        assertTrue(atBounce.filterIsInstance<OverlayShape.Circle>().none { it.stroke != null && it.radius == 7.0 }, "no landing ring")
        assertTrue(atBounce.none { it is OverlayShape.Text || it is OverlayShape.Rect }, "no texts")
        assertEquals(listOf(10.5), overlay.eventsAt(11.2).map { it.t })                  // the hit at 11.0 s is not a mark
        // A calculated landing with no seen bounce: a ring (red: out of the court), and no cross
        val atLanding = overlay.shapes(12.3, area)
        val ring = atLanding.filterIsInstance<OverlayShape.Circle>().single { it.stroke != null }
        assertEquals(Triple(300.0, 700.0, Palette.RED), Triple(ring.centerX, ring.centerY, ring.stroke))
        assertTrue(atLanding.none { it is OverlayShape.Line })
        // A hit before the landing time, and a flight that the chain does not use: no ring
        assertEquals(emptyList(), overlay.landingsAt(14.8))
        assertEquals(emptyList(), overlay.landingsAt(16.2))
        // After 1 s the marks go away
        assertTrue(overlay.shapes(13.1, area).isEmpty())
    }

    @Test
    fun `the ball, the events and the landings outside the bounds of the point do not show (the user, 2026-12-30)`() {
        val overlay = overlay()
        var bounds: LongRange? = 10_000L..10_440L
        overlay.bounds = { bounds }
        // The end at 10.44 s: only the first ball row of the trail, no fresh ring, no bounce at 10.5 s
        val atEnd = overlay.shapes(10.5, area)
        assertEquals(1, atEnd.filterIsInstance<OverlayShape.Circle>().count { it.fill != null })
        assertTrue(atEnd.none { it is OverlayShape.Line || (it is OverlayShape.Circle && it.stroke != null) })
        assertEquals(emptyList(), overlay.eventsAt(10.8))
        // A start after the calculated landing at 12.0 s: no ring
        bounds = 12_100L..20_000L
        assertEquals(emptyList(), overlay.landingsAt(12.3))
        // A new end draws the video again: the key changes
        val key = overlay.marksKey(10.5)
        bounds = 10_000L..11_000L
        assertNotEquals(key, overlay.marksKey(10.5))
        // A longer point shows the saved ball and bounce of the new part at once
        val longer = overlay.shapes(10.5, area)
        assertEquals(3, longer.filterIsInstance<OverlayShape.Circle>().count { it.fill != null })
        assertEquals(listOf(10.5), overlay.eventsAt(10.8).map { it.t })
    }

    @Test
    fun `a bounce is a cross in the color of its place, and the end of a shot of the point has the color of that end`() {
        fun bounce(t: Double, court: List<Double>?) = OverlayEvent(t = t, kind = "bounce", px = listOf(960.0, 540.0), court = court)
        val events = listOf(bounce(10.0, listOf(1.0, 5.0)), bounce(20.0, listOf(4.5, 5.0)), bounce(30.0, null))
        val overlay = ReviewBallData.overlayOf(DetectOverlayData(events = events)) { null }
        val small = Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        fun cross(t: Double) = overlay.shapes(t, small).filterIsInstance<OverlayShape.Line>()
        // In the singles court: green. Out of it: red. No place on the court: yellow.
        assertEquals(listOf(Palette.GREEN, Palette.GREEN), cross(10.1).map { it.color })
        assertEquals(listOf(Palette.RED, Palette.RED), cross(20.1).map { it.color })
        assertEquals(listOf(Palette.YELLOW, Palette.YELLOW), cross(30.1).map { it.color })
        // Two lines of the same length through the bounce, 2 px wide at the reference size.
        val (across, down) = cross(10.1)
        assertEquals(640.0, (across.x1 + across.x2) / 2, 0.01)
        assertEquals(across.x2 - across.x1, down.y2 - down.y1, 0.01)
        assertEquals(2.0, across.width, 1e-9)
        // A bounce at the end of a shot of the selected point: the color of that end (an own-side bounce is red, also
        // in the court).
        val rally = org.litvin.autodetect.DetectedRally(start = 9.0, end = 12.0, chain = org.litvin.autodetect.ShotChain(shots = listOf(
            org.litvin.autodetect.ChainShot(t = 9.5, near = true, how = "first", end = "own", court = listOf(1.0, 5.0), tEnd = 10.0),
        )))
        val shots = ShotViews.of(rally, 1, org.litvin.ui.tabs.points.ui.ScorePlayers("Anna", "Bea"))
        overlay.shotStarts = { shots }
        assertEquals(listOf(shots.single().endColor, shots.single().endColor), cross(10.1).map { it.color })
        assertEquals(Palette.RED, shots.single().endColor)
    }

    @Test
    fun `without the bounce events, the landing of a seen bounce shows`() {
        val overlay = overlay().apply { layers = setOf(OverlayLayer.LANDINGS) }
        assertEquals(listOf(10.5), overlay.landingsAt(10.8).map { it.landT })
    }

    @Test
    fun `the ball has a trail, and the marks key changes only when the marks change`() {
        val overlay = overlay()
        val ball = overlay.shapes(10.5, area).filterIsInstance<OverlayShape.Circle>().filter { it.fill == Palette.LIME }
        assertEquals(3, ball.size)
        assertEquals(overlay.marksKey(10.501), overlay.marksKey(10.502))
        assertNotEquals(overlay.marksKey(10.46), overlay.marksKey(10.51))                  // a new ball row
        assertNotEquals(overlay.marksKey(10.49), overlay.marksKey(10.51))                  // the bounce comes
    }

    @Test
    fun `the ball data is the overlay file of the imported result, and a missing file gives none`() {
        val dir = Files.createTempDirectory("review-ball").toFile()
        try {
            val folder = java.io.File(dir, DetectImport.FOLDER).apply { mkdirs() }
            assertNull(ReviewBallData.fileOf(dir, "result-20261230-035413.json"))
            DetectJson.mapper.writeValue(java.io.File(folder, "overlay-20261230-035413.json"), data)
            val file = ReviewBallData.fileOf(dir, "result-20261230-035413.json")
            assertEquals("overlay-20261230-035413.json", file?.name)
            assertNull(ReviewBallData.fileOf(dir, "other.json"))
            // The read keeps the ball, the flights and the events
            val read = ReviewBallData.read(file!!)
            assertEquals(Triple(3, 4, 4), Triple(read.ball.size, read.flights.size, read.events.size))
            assertEquals(0, read.flights[0].bounceEv)
        } finally {
            dir.deleteRecursively()
        }
    }
}
