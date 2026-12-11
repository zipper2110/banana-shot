package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.ChainShot
import org.litvin.autodetect.DetectOverlayData
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.PredictedEnd
import org.litvin.autodetect.ShotChain
import org.litvin.media.OverlayShape
import org.litvin.ui.commons.Palette
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShotViewsTest {
    private val players = ScorePlayers("Dima", "Alex", Color(0x4DA3FF), Color(0xFF6B6B))

    /** The far player serves, the ball comes back, the far player hits, and the last end is not seen. */
    private val rally = DetectedRally(
        start = 1067.0,
        end = 1077.0,
        chain = ShotChain(
            case = "in",
            nearWins = false,
            shots = listOf(
                ChainShot(t = 1066.767, near = false, how = "first", end = "in", court = listOf(-2.22, -4.23), margin = 1.89, tLast = 1069.434, tEnd = 1068.834),
                ChainShot(t = 1069.934, near = true, how = "back", end = "out", court = listOf(-3.53, 12.4), margin = -0.52, tLast = 1071.483, tEnd = 1070.765),
                ChainShot(t = 1071.525, near = false, how = "hit", end = "net", tLast = 1073.083, tEnd = 1072.806),
                ChainShot(t = 1073.616, near = true, how = "gap", end = "none", tLast = 1074.416),
            ),
        ),
    )

    @Test
    fun `each shot has its hitter, its times, and its outcome`() {
        val shots = ShotViews.of(rally, near = 1, players)

        assertEquals(listOf("Alex", "Dima", "Alex", "Dima"), shots.map { it.who })
        assertEquals(listOf(players.p2Color, players.p1Color, players.p2Color, players.p1Color), shots.map { it.color })
        assertEquals(1_066_767L, shots[0].startMs)
        // A shot is on the timeline until the next shot starts. The last shot is there until its last ball sample.
        assertEquals(1_069_934L, shots[0].untilMs)
        assertEquals(1_074_416L, shots[3].untilMs)
        assertEquals("In at -2.2, -4.2\u00a0m", shots[0].outcome)
        assertEquals("Out by 0.5\u00a0m", shots[1].outcome)
        assertEquals("Net", shots[2].outcome)
        assertEquals("End not seen", shots[3].outcome)
        assertEquals(listOf(Palette.GREEN, Palette.RED, Palette.YELLOW, null), shots.map { it.endColor })
        assertNull(shots[3].endMs)
    }

    @Test
    fun `a shot with no seen end shows the predicted end of its flight`() {
        val shot = ChainShot(
            t = 13.71, near = true, how = "hit", end = "none", tLast = 14.595,
            predicted = PredictedEnd(t = 14.562, end = "out", court = listOf(-4.53, 9.59), margin = -0.42, sigma = 0.35),
        )
        val view = ShotViews.of(DetectedRally(start = 10.0, end = 19.0, chain = ShotChain(shots = listOf(shot))), near = 1, players).single()

        assertTrue(view.predicted)
        assertEquals("Predicted: Out by 0.4\u00a0m", view.outcome)
        assertEquals(Palette.RED, view.endColor)
        assertEquals(14_562L, view.endMs)
    }

    @Test
    fun `a shot that starts after the end of the rally is not a shot of the point`() {
        val shots = listOf(
            ChainShot(t = 106.36, near = true, how = "hit", end = "net", tEnd = 106.88, tLast = 106.88),
            ChainShot(t = 110.88, near = true, how = "gap", end = "out", tEnd = 111.54, tLast = 111.53, margin = -10.5),
        )
        val views = ShotViews.of(DetectedRally(start = 88.0, end = 109.0, chain = ShotChain(shots = shots)), near = 1, players)

        assertEquals(listOf(false, true), views.map { it.afterPoint })
        assertEquals("After the point", views[1].outcome)
        assertNull(views[1].endColor)
        assertEquals(Palette.FG_3, views[1].color)
    }

    @Test
    fun `an out bounce that the players played on shows a sure out, a close call, or too close to call`() {
        // A174 (the user): the detection marks each out "played on" and gives the out margin and the measuring error
        // of the half of the bounce. The serve: 0.6 m long (the margin 0.3 m: a sure out). The return: 0.47 m long
        // (between the error 0.43 m and the margin 0.6 m: a close call). The next shot: 0.1 m long (inside the error).
        val shots = listOf(
            ChainShot(t = 20.0, near = false, how = "first", end = "out", court = listOf(1.0, -7.0), margin = -0.6, tEnd = 20.8, tLast = 21.0,
                playedOn = true, outMargin = 0.3, callError = 0.19),
            ChainShot(t = 21.4, near = true, how = "hit", end = "out", court = listOf(1.0, 12.355), margin = -0.47, tEnd = 22.3, tLast = 22.4,
                playedOn = true, outMargin = 0.6, callError = 0.43),
            ChainShot(t = 22.9, near = false, how = "hit", end = "out", court = listOf(1.0, -11.985), margin = -0.1, tEnd = 23.6, tLast = 23.7,
                playedOn = true, outMargin = 0.3, callError = 0.19),
            ChainShot(t = 24.1, near = true, how = "hit", end = "net", tEnd = 24.5, tLast = 24.5),
        )
        val views = ShotViews.of(DetectedRally(start = 19.0, end = 25.0, chain = ShotChain(shots = shots)), near = 1, players)

        assertEquals("Serve out by 0.6\u00a0m, played on", views[0].outcome)
        assertEquals("Close call: out by 0.5\u00a0m, played on", views[1].outcome)
        assertEquals("Too close to call, played on", views[2].outcome)
        assertEquals(listOf(Palette.RED, Palette.RED, Palette.FG_2), views.take(3).map { it.endColor })
        assertEquals("The ball bounced out by 0.6\u00a0m, and the players played on.", ReviewEventText.endText(views[0]))
        assertEquals("The ball bounced out by 0.5\u00a0m, a close call, and the players played on.", ReviewEventText.endText(views[1]))
        assertEquals("The ball bounced too near a line to call, and the players played on.", ReviewEventText.endText(views[2]))
        // An out with no "played on" stays as it was: the real distance.
        val plain = shots[1].copy(playedOn = null)
        assertEquals("Out by 0.5\u00a0m", ShotViews.of(DetectedRally(start = 19.0, end = 25.0, chain = ShotChain(shots = listOf(plain))), near = 1, players).single().outcome)

        val overlay = DetectOverlay(DetectOverlayData(width = 1920, height = 1080)) { null }
        overlay.layers = setOf(OverlayLayer.SHOTS)
        overlay.shotPanel = { t -> ShotViews.panelAt(views, (t * 1000).toLong()) }
        val area = Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        snapshot(overlay.shapes(21.0, area), area, "shot-panel-played-on-sure.png")
        snapshot(overlay.shapes(22.5, area), area, "shot-panel-played-on-close.png")
        snapshot(overlay.shapes(23.8, area), area, "shot-panel-played-on-too-close.png")
        // The long call goes on two smaller lines inside the box (the box keeps its size).
        val box = overlay.shapes(22.5, area).filterIsInstance<OverlayShape.Rect>().single()
        val lines = overlay.shapes(22.5, area).filterIsInstance<OverlayShape.Text>().filter { it.color == Palette.RED }
        assertEquals(listOf("Close call: out by 0.5\u00a0m,", "played on"), lines.map { it.text })
        lines.forEach { assertTrue(it.x + DetectOverlay.textWidth(it.text, it.size) <= box.x + box.width - 10, it.text) }
    }

    @Test
    fun `a long outcome in any language stays inside the shot panel`() {
        val width = DetectOverlay.PANEL_WIDTH - 32.0
        listOf(
            "In at -2.2, -4.2\u00a0m",
            "Knapp: Aufschlag aus um 0,5\u00a0m, weitergespielt, und noch viel mehr Text, der nicht passt",
            "際どい：サーブがアウト（0.5\u00a0m 外側）、プレー続行",
        ).forEach { text ->
            val lines = DetectOverlay.outcomeLines(text, width, 1.0)
            assertTrue(lines.size in 1..2, text)
            lines.forEach { (_, size, line) -> assertTrue(DetectOverlay.textWidth(line, size) <= width, line) }
        }
        assertEquals(1, DetectOverlay.outcomeLines("In at -2.2, -4.2\u00a0m", width, 1.0).size)
        assertTrue(DetectOverlay.outcomeLines("Knapp: Aufschlag aus um 0,5\u00a0m, weitergespielt, und noch viel mehr Text, der nicht passt", width, 1.0).last().third.endsWith("…"))
    }

    @Test
    fun `with no known near player the shots name the ends`() {
        assertEquals(listOf("Far player", "Near player"), ShotViews.of(rally, near = null, players).take(2).map { it.who })
    }

    @Test
    fun `the panel shows the shot in progress, and its outcome from the end of the shot`() {
        val shots = ShotViews.of(rally, near = 1, players)

        assertEquals("–", ShotViews.panelAt(shots, 1_066_000).number)
        val flying = ShotViews.panelAt(shots, 1_068_000)
        assertEquals("1", flying.number)
        assertEquals("Alex", flying.who)
        assertEquals("17:46.7 to 17:49.9", flying.time)
        assertEquals("In the air", flying.outcome)
        val landed = ShotViews.panelAt(shots, 1_069_000)
        assertEquals("In at -2.2, -4.2\u00a0m", landed.outcome)
        assertEquals(Palette.GREEN, landed.outcomeColor)
        assertEquals("4", ShotViews.panelAt(shots, 1_080_000).number)
    }

    @Test
    fun `the overlay draws the panel with the same box for each shot`() {
        val shots = ShotViews.of(rally, near = 1, players)
        val overlay = DetectOverlay(DetectOverlayData(width = 1920, height = 1080)) { null }
        overlay.layers = setOf(OverlayLayer.SHOTS)
        overlay.shotPanel = { t -> ShotViews.panelAt(shots, (t * 1000).toLong()) }
        val area = Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)

        val boxes = listOf(1066.0, 1068.0, 1070.9, 1076.0).map { t -> overlay.shapes(t, area).filterIsInstance<OverlayShape.Rect>().single() }

        assertEquals(1, boxes.toSet().size)
        assertTrue(boxes[0].x + boxes[0].width <= area.width - 10)
        snapshot(overlay.shapes(1070.9, area), area)
    }

    @Test
    fun `the overlay marks the start of a shot at the ball`() {
        val shots = ShotViews.of(rally, near = 1, players)
        val ball = listOf(listOf(1069.90, 400.0, 300.0), listOf(1069.95, 410.0, 310.0), listOf(1070.00, 420.0, 320.0))
        val overlay = DetectOverlay(DetectOverlayData(width = 1920, height = 1080, ball = ball)) { null }
        overlay.layers = setOf(OverlayLayer.SHOTS)
        overlay.shotStarts = { shots }
        val area = Rectangle2D.Double(0.0, 0.0, 1920.0, 1080.0)

        // Shot 2 starts at 1069.934 s: the mark is at the first ball position from that time.
        val ring = overlay.shapes(1070.2, area).filterIsInstance<OverlayShape.Circle>().single()
        assertEquals(410.0, ring.centerX, 0.01)
        assertEquals(players.p1Color, ring.stroke)
        assertTrue(overlay.shapes(1070.2, area).filterIsInstance<OverlayShape.Text>().any { it.text == "Shot 2" })
        assertTrue(overlay.shapes(1071.0, area).isEmpty())
    }

    @Test
    fun `the path of a flight stops where the fit goes far out of the picture`() {
        // A bad fit passes the plane of the camera: its path goes to infinity and comes back from the other side.
        val curve = listOf(
            listOf(10.0, 875.0, 617.0), listOf(10.1, 620.0, 605.0), listOf(10.2, -37.0, -484.0),
            listOf(10.3, -4270.0, -8532.0), listOf(10.4, 17404.0, 33123.0), listOf(10.5, 1618.0, 2000.0),
        )
        val flight = org.litvin.autodetect.OverlayFlight(t0 = 10.0, t1 = 10.2, good = true, curve = curve, curveObsEnd = 10.2)
        val overlay = DetectOverlay(DetectOverlayData(width = 1920, height = 1080, flights = listOf(flight))) { null }
        overlay.layers = setOf(OverlayLayer.SHOTS)
        val area = Rectangle2D.Double(0.0, 0.0, 1920.0, 1080.0)
        val lines = overlay.shapes(10.1, area).filterIsInstance<OverlayShape.Line>()

        assertEquals(2, lines.size)
        assertEquals(-484.0, lines.last().y2, 0.5)
    }

    @Test
    fun `a bounce is a crosshair with the color of the court diagram`() {
        fun bounce(t: Double, court: List<Double>?) = org.litvin.autodetect.OverlayEvent(t = t, kind = "bounce", px = listOf(960.0, 540.0), court = court)
        val events = listOf(bounce(10.0, listOf(1.0, 5.0)), bounce(20.0, listOf(4.5, 5.0)), bounce(30.0, null))
        val overlay = DetectOverlay(DetectOverlayData(width = 1920, height = 1080, events = events)) { null }
        overlay.layers = setOf(OverlayLayer.EVENTS)
        val area = Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        fun cross(t: Double) = overlay.shapes(t, area).filterIsInstance<OverlayShape.Line>()

        // In the singles court: green. Out of it: red. No place on the court: yellow.
        assertEquals(listOf(Palette.GREEN, Palette.GREEN), cross(10.1).map { it.color })
        assertEquals(listOf(Palette.RED, Palette.RED), cross(20.1).map { it.color })
        assertEquals(listOf(Palette.YELLOW, Palette.YELLOW), cross(30.1).map { it.color })
        // Two lines of the same length through the bounce, 2 px wide at the reference size.
        val (across, down) = cross(10.1)
        assertEquals(640.0, (across.x1 + across.x2) / 2, 0.01)
        assertEquals(across.x2 - across.x1, down.y2 - down.y1, 0.01)
        assertEquals(across.width, down.width, 0.0)
        // The bounce that ends a shot of the selected point has the color of that end.
        val shots = ShotViews.of(rally, near = 1, players)
        val out = shots.first { it.endColor == Palette.RED && !it.predicted && it.endMs != null }
        val atShot = DetectOverlay(DetectOverlayData(width = 1920, height = 1080, events = listOf(bounce(out.endMs!! / 1000.0, listOf(1.0, 5.0))))) { null }
        atShot.layers = setOf(OverlayLayer.EVENTS)
        atShot.shotStarts = { shots }
        assertEquals(Palette.RED, atShot.shapes(out.endMs / 1000.0 + 0.1, area).filterIsInstance<OverlayShape.Line>().first().color)
    }

    @Test
    fun `the rejected ball candidates are red rings for a short time`() {
        val other = listOf(listOf(10.0, 100.0, 200.0, 0.7), listOf(10.0, 900.0, 500.0, 0.6), listOf(10.5, 300.0, 300.0, 0.8))
        val overlay = DetectOverlay(DetectOverlayData(width = 1920, height = 1080, ballOther = other)) { null }
        val area = Rectangle2D.Double(0.0, 0.0, 1920.0, 1080.0)
        fun rings(t: Double) = overlay.shapes(t, area).filterIsInstance<OverlayShape.Circle>().filter { it.stroke == Palette.RED }

        overlay.layers = setOf(OverlayLayer.BALL_OTHER)
        assertEquals(listOf(100.0, 900.0), rings(10.01).map { it.centerX })
        assertTrue(rings(10.2).isEmpty())
        assertEquals(listOf(300.0), rings(10.52).map { it.centerX })
        overlay.layers = setOf(OverlayLayer.BALL)
        assertTrue(rings(10.01).isEmpty())
    }

    @Test
    fun `the court diagram shows the ball of this time when its switch is on`() {
        // A flight from the near end (y = -10 m) to the far end (y = 10 m) in 1 s. The rows: time, pixel, place on the court.
        val curve = listOf(listOf(10.0, 900.0, 800.0, 0.0, -10.0), listOf(11.0, 900.0, 300.0, 2.0, 10.0))
        val flight = org.litvin.autodetect.OverlayFlight(t0 = 10.0, t1 = 11.0, good = true, curve = curve, curveObsEnd = 11.0)
        val overlay = DetectOverlay(DetectOverlayData(width = 1920, height = 1080, flights = listOf(flight))) { null }
        val area = Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        fun ball(t: Double) = overlay.shapes(t, area).filterIsInstance<OverlayShape.Circle>().singleOrNull { it.fill == Palette.FG }

        overlay.layers = setOf(OverlayLayer.DIAGRAM)
        assertNull(ball(10.5))
        overlay.layers = setOf(OverlayLayer.DIAGRAM, OverlayLayer.DIAGRAM_BALL)
        val box = overlay.shapes(10.5, area).filterIsInstance<OverlayShape.Rect>().single()
        // At the middle of the flight the ball is over the net, 1 m to the right of the center.
        val middle = ball(10.5)!!
        assertEquals(box.y + box.height / 2, middle.centerY, 0.01)
        assertTrue(middle.centerX > box.x + box.width / 2)
        // The near end is at the bottom of the diagram.
        assertTrue(ball(10.1)!!.centerY > middle.centerY)
        assertTrue(ball(10.9)!!.centerY < middle.centerY)
        assertNull(ball(11.5))
        // The ball has no dot without the diagram.
        overlay.layers = setOf(OverlayLayer.DIAGRAM_BALL)
        assertNull(ball(10.5))
    }

    @Test
    fun `the court diagram shows the end of each shot up to the video time`() {
        val shots = ShotViews.of(rally, near = 1, players)
        val overlay = DetectOverlay(DetectOverlayData(width = 1920, height = 1080)) { null }
        overlay.layers = setOf(OverlayLayer.DIAGRAM)
        overlay.shotStarts = { shots }
        val area = Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        fun dots(t: Double) = overlay.shapes(t, area).filterIsInstance<OverlayShape.Circle>().mapNotNull { it.fill }

        // The court is there before the first bounce. The bounces come one after the other: in, out, net.
        assertTrue(dots(1067.0).isEmpty())
        assertEquals(10, overlay.shapes(1067.0, area).filterIsInstance<OverlayShape.Line>().size)
        assertEquals(listOf(Palette.GREEN), dots(1069.0))
        assertEquals(listOf(Palette.GREEN, Palette.RED), dots(1071.0))
        assertEquals(listOf(Palette.GREEN, Palette.RED, Palette.YELLOW), dots(1076.0))
        // The first shot is from the far player and ends at x = -2.22 m, y = -4.23 m: its dot is at the lower left.
        val box = overlay.shapes(1069.0, area).filterIsInstance<OverlayShape.Rect>().single()
        val dot = overlay.shapes(1069.0, area).filterIsInstance<OverlayShape.Circle>().first { it.fill == Palette.GREEN }
        assertTrue(dot.centerY > box.y + box.height / 2)
        assertTrue(dot.centerX < box.x + box.width / 2)
        snapshot(overlay.shapes(1076.0, area), area, "court-diagram.png")
    }

    @Test
    fun `the bar draws the shot tracks`() {
        val folder = System.getProperty("detect.snapshot") ?: return
        val bar = ReviewBoundsBar({}, { _, _ -> }, {})
        bar.setSize(1100, bar.preferredSize.height)
        bar.setState(1_062_000, 1_082_000, 1_066_000, 1_078_000, 0, 2_000_000, emptyList())
        bar.setShots(ShotViews.of(rally, near = 1, players))
        bar.setPlayhead(1_070_900)
        val image = BufferedImage(bar.width, bar.height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Palette.OVERLAY
        g.fillRect(0, 0, bar.width, bar.height)
        bar.paint(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "shot-tracks.png"))
    }

    /** Writes a picture of the panel when the property `detect.snapshot` names a folder. For a check by eye. */
    private fun snapshot(shapes: List<OverlayShape>, area: Rectangle2D.Double, file: String = "shot-panel.png") {
        val folder = System.getProperty("detect.snapshot") ?: return
        val image = BufferedImage(area.width.toInt(), area.height.toInt(), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0x6E7F6A)
        g.fillRect(0, 0, image.width, image.height)
        shapes.forEach { shape ->
            when (shape) {
                is OverlayShape.Rect -> {
                    g.color = shape.fill ?: return@forEach
                    g.fillRoundRect(shape.x.toInt(), shape.y.toInt(), shape.width.toInt(), shape.height.toInt(), (2 * shape.radius).toInt(), (2 * shape.radius).toInt())
                }
                is OverlayShape.Text -> {
                    g.color = shape.color
                    g.font = Font(shape.font, if (shape.bold) Font.BOLD else Font.PLAIN, shape.size.toInt())
                    g.drawString(shape.text, shape.x.toInt(), (shape.y + g.fontMetrics.ascent).toInt())
                }
                is OverlayShape.Line -> {
                    g.color = shape.color
                    g.stroke = java.awt.BasicStroke(shape.width.toFloat())
                    g.draw(java.awt.geom.Line2D.Double(shape.x1, shape.y1, shape.x2, shape.y2))
                }
                is OverlayShape.Circle -> {
                    val circle = java.awt.geom.Ellipse2D.Double(shape.centerX - shape.radius, shape.centerY - shape.radius, 2 * shape.radius, 2 * shape.radius)
                    shape.fill?.let { g.color = it; g.fill(circle) }
                    shape.stroke?.let { g.color = it; g.stroke = java.awt.BasicStroke(shape.strokeWidth.toFloat()); g.draw(circle) }
                }
                else -> Unit
            }
        }
        g.dispose()
        ImageIO.write(image, "png", File(folder, file))
    }
}
