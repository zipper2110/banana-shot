package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.ChainShot
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.PredictedEnd
import org.litvin.autodetect.ShotChain
import org.litvin.ui.commons.Palette
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Color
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
}
