package org.litvin.ui.commons

import java.awt.Color
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class AnimatedAppMarkTest {
    private var nanos = 0L
    private val mark = AnimatedAppMark(84) { nanos }.apply { setSize(84, 84) }

    // The mark shows the 42-unit view box that starts at 11, so at 84 px one unit is 2 px.
    private fun pixel(x: Double, y: Double) = ((x - 11) * 2).toInt() to ((y - 11) * 2).toInt()

    // At rest, the left seam has its inner point at x = 32 - 21 * 0.6.
    private val leftSeam = pixel(19.4, 32.0)

    private fun renderAt(seconds: Double): BufferedImage {
        nanos = (seconds * 1_000_000_000).toLong()
        val image = BufferedImage(84, 84, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        mark.paint(g)
        g.dispose()
        return image
    }

    private fun BufferedImage.rgbAt(point: Pair<Int, Int>) = Color(getRGB(point.first, point.second), true)

    private fun Color.isDark() = red < 60 && green < 60 && blue < 60

    @Test
    fun ballColorShiftsOverTime() {
        val ballPoint = pixel(22.0, 32.0)
        val first = renderAt(2.0).rgbAt(ballPoint)
        val later = renderAt(4.0).rgbAt(ballPoint)
        assertEquals(255, first.alpha)
        assertNotEquals(first, later)
    }

    @Test
    fun playTriangleTurnsWithTheBallAndCornersStayTransparent() {
        val center = pixel(32.0, 32.0)
        for (seconds in listOf(0.0, 0.3, 5.0)) {
            assertEquals(0, renderAt(seconds).rgbAt(0 to 0).alpha, "corner at $seconds s")
        }
        assertEquals(DETAIL, renderAt(0.0).rgbAt(center), "triangle at rest")
        assertEquals(false, renderAt(0.5).rgbAt(center).isDark(), "triangle on the back at half a turn")
        assertEquals(DETAIL, renderAt(5.0).rgbAt(center), "triangle back after the spin")
    }

    @Test
    fun seamSpinsInTheFirstSecondOfEachCycleAndThenRests() {
        assertEquals(true, renderAt(0.0).rgbAt(leftSeam).isDark(), "rest pose at start")
        assertEquals(false, renderAt(0.35).rgbAt(leftSeam).isDark(), "seam moved during the spin")
        assertEquals(true, renderAt(5.0).rgbAt(leftSeam).isDark(), "rest pose after the spin")
        assertEquals(false, renderAt(16.35).rgbAt(leftSeam).isDark(), "seam moved during the next spin")
    }

    @Test
    fun withTwoBallsTheMarkShowsEachBallForSixSeconds() {
        val rotating = AnimatedAppMark(84, listOf(MarkBall.TENNIS, MarkBall.TABLE_TENNIS)) { nanos }
        nanos = 0
        assertEquals(0, rotating.ballIndex)
        nanos = 5_900_000_000
        assertEquals(0, rotating.ballIndex)
        nanos = 6_000_000_000
        assertEquals(1, rotating.ballIndex)
        nanos = 12_100_000_000
        assertEquals(0, rotating.ballIndex)
    }

    @Test
    fun theTableTennisBallHasNoSeamAndBounces() {
        val rotating = AnimatedAppMark(84, listOf(MarkBall.TABLE_TENNIS)) { nanos }.apply { setSize(84, 84) }
        fun render(seconds: Double): BufferedImage {
            nanos = (seconds * 1_000_000_000).toLong()
            return BufferedImage(84, 84, BufferedImage.TYPE_INT_ARGB).also { image ->
                val g = image.createGraphics()
                rotating.paint(g)
                g.dispose()
            }
        }
        // At rest, the ball stands on the bottom: the top of the view box is empty, and the bottom center is ball.
        val rest = render(5.0)
        val top = pixel(32.0, 12.0)
        assertEquals(0, rest.rgbAt(top).alpha, "the top is empty at rest")
        assertEquals(255, rest.rgbAt(pixel(32.0, 51.0)).alpha, "the bottom is ball at rest")
        // No seam: the place of the tennis seam is ball color, not dark.
        assertFalse(rest.rgbAt(pixel(19.4, 36.0)).isDark(), "no seam")
        // The play triangle is on the ball.
        assertEquals(DETAIL, rest.rgbAt(pixel(32.0, 34.5)), "triangle at rest")
        // At the top of the first hop, the ball touches the top of the view box.
        val high = render(0.25)
        assertEquals(255, high.rgbAt(top).alpha, "the ball is up during the bounce")
    }

    @Test
    fun doesNotAnimateWhileNotShowing() {
        assertFalse(AnimatedAppMark(44).isAnimating)
    }

    private companion object {
        val DETAIL = Color(0x0E, 0x0E, 0x0E)
    }
}
