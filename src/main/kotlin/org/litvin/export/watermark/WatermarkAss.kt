package org.litvin.export.watermark

import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardFonts
import org.litvin.scoring.ScoreboardPosition
import org.litvin.shared.util.BundledFonts
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.Shape
import java.awt.font.FontRenderContext
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.PathIterator
import java.awt.geom.Rectangle2D
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The watermark of a video with detected points (B-101) as ASS event texts: the ball of the logo, "BananaShot" and
 * "POINTS FOUND BY AI". libass burns it in together with the scoreboard and the comments, so the export has no more
 * filters. The preview sends the same texts to mpv.
 *
 * The sizes are from the design model. One em is 1.755 % of the width of a 16:9 video, that is [EM_SHARE] of its height.
 * A vertical or a square video uses the same share of its short side, so that the text stays readable.
 *
 * The words roll out from the ball at the start of the video ([WatermarkClock]). In a right corner, the ball rolls from the
 * right margin to the left and uncovers the text. In a left corner, the ball stays at the left edge and turns, and the text
 * comes out of the ball.
 */
object WatermarkAss {
    /** One em as a part of the short side of the frame. */
    private const val EM_SHARE = 0.01755 * 16 / 9

    /**
     * The sizes in em. [TEXT_WIDTH] is the space between the ball and the text, and the longer line ([LINE]) with no space
     * after it. So the text ends at the margin. [MARGIN_X] is 1.4 % of the width at 16:9.
     */
    private const val MARGIN_X = 1.4 / 1.755

    /**
     * The margin at the bottom right: 6 % of the width at 16:9. YouTube puts the icon of the channel in this corner. The icon
     * uses 52 px from the right edge of each player, so the watermark is free of it in a player of about 870 px or wider.
     */
    private const val MARGIN_X_BOTTOM_RIGHT = 6.0 / 1.755
    private const val MARGIN_Y = 1.1
    private const val BALL = 1.9
    private const val TEXT_WIDTH = 7.22
    private const val TEXT_GAP = 0.5
    private const val NAME_SIZE = 0.98
    private const val LINE_SIZE = 0.56
    private const val LINE_SPACING = 0.09 * LINE_SIZE

    /** The centers of the two text lines, from the top of the ball. */
    private const val NAME_CENTER = 0.554
    private const val LINE_CENTER = 1.559

    private const val SHADOW_DOWN = 0.05

    /** A standard deviation of 0.13 em. libass multiplies the value of `\blur` by 2 / sqrt(ln 256). */
    private const val SHADOW_BLUR = 0.13 / 0.8493

    private const val OPACITY = 0.95
    private const val SHADOW_OPACITY = 0.533 * OPACITY

    /** The lime of the ball and of the small line. */
    private const val LIME = 0xD3F35A
    private const val NAME_COLOR = 0xFFFFFF

    /** The brand texts. They are the same in all languages. */
    const val NAME = "BananaShot"
    const val LINE = "POINTS FOUND BY AI"

    /** The area of the open watermark in a frame of [width] x [height]. */
    fun box(corner: ScoreboardPosition, width: Double, height: Double): Rectangle2D.Double {
        val em = em(width, height)
        val boxWidth = (BALL + TEXT_WIDTH) * em
        val x = if (corner.isLeft) MARGIN_X * em else width - rightMargin(corner) * em - boxWidth
        return Rectangle2D.Double(x, top(corner, height, em), boxWidth, BALL * em)
    }

    /**
     * The events in the frame at ([frameX], [frameY]), in drawing order. The openness goes from [from] at the start of
     * the event to [to] at its end. With two equal values, nothing moves.
     */
    fun events(
        corner: ScoreboardPosition,
        from: Double,
        to: Double,
        frameX: Double,
        frameY: Double,
        frameWidth: Double,
        frameHeight: Double,
    ): List<String> {
        val em = em(frameWidth, frameHeight)
        val top = frameY + top(corner, frameHeight, em)
        val left = frameX + MARGIN_X * em
        val right = frameX + frameWidth - rightMargin(corner) * em
        fun ballX(openness: Double) = if (corner.isLeft) left + BALL / 2 * em else right - (TEXT_WIDTH * openness + BALL / 2) * em

        val ball = listOf(true, false).map { shadow ->
            val y = top + BALL / 2 * em + if (shadow) SHADOW_DOWN * em else 0.0
            val color = if (shadow) 0x000000 else LIME
            "{\\an5${move(ballX(from), ballX(to), y)}${change("\\frz", angle(corner, from), angle(corner, to))}" +
                "\\bord0\\shad0\\blur${if (shadow) fmt(SHADOW_BLUR * em) else "0"}\\fscx100\\fscy100" +
                "\\1c${ScoreboardAss.color(color)}\\1a${ScoreboardAss.alpha(if (shadow) SHADOW_OPACITY else OPACITY)}\\p1}" +
                "${ballPath(BALL * em)}{\\p0}"
        }

        val visibleFrom = textOpacity(from)
        val visibleTo = textOpacity(to)
        if (visibleFrom <= 0.0 && visibleTo <= 0.0) return ball
        // Only a moving text needs a clip: the text is not wider than its place.
        val clip = when {
            from == to && from >= 1.0 -> ""
            corner.isLeft -> clip(frameX, frameY, frameHeight, left + (BALL + TEXT_WIDTH * from) * em, left + (BALL + TEXT_WIDTH * to) * em)
            else -> clip(frameX, frameY, frameHeight, right, right)
        }
        val textOffset = (BALL / 2 + TEXT_GAP) * em
        fun line(text: String, family: String, bold: Boolean, size: Double, spacing: Double, center: Double, color: Int, shadow: Boolean): String {
            val y = top + center * em + if (shadow) SHADOW_DOWN * em else 0.0
            val opacity = if (shadow) SHADOW_OPACITY else OPACITY
            return "{\\an4${move(ballX(from) + textOffset, ballX(to) + textOffset, y)}\\q2$clip" +
                "\\fn$family\\fs${fmt(ScoreboardFonts.assSize(family, bold, size * em))}\\b${if (bold) 1 else 0}\\i0\\u0\\s0" +
                "\\fsp${fmt(spacing * em)}\\fscx100\\fscy100\\frz0\\bord0\\shad0\\blur${if (shadow) fmt(SHADOW_BLUR * em) else "0"}" +
                "\\1c${ScoreboardAss.color(color)}" +
                "${change("\\1a", ScoreboardAss.alpha(opacity * visibleFrom), ScoreboardAss.alpha(opacity * visibleTo))}}$text"
        }
        val texts = listOf(true, false).flatMap { shadow ->
            listOf(
                line(NAME, BundledFonts.INTER_BLACK, false, NAME_SIZE, 0.0, NAME_CENTER, if (shadow) 0x000000 else NAME_COLOR, shadow),
                line(LINE, BundledFonts.INTER, true, LINE_SIZE, LINE_SPACING, LINE_CENTER, if (shadow) 0x000000 else LIME, shadow),
            )
        }
        return listOf(ball[0]) + texts + ball[1]
    }

    /**
     * Draws the open watermark with Java2D in a picture of [width] x [height], for a preview that is not a video. The
     * shadow is almost the same as in the video.
     */
    fun draw(g: Graphics2D, corner: ScoreboardPosition, width: Double, height: Double) {
        val em = em(width, height)
        val box = box(corner, width, height)
        val toPixels = AffineTransform.getTranslateInstance(box.x + BALL / 2 * em, box.y + BALL / 2 * em)
        toPixels.scale(BALL * em / (2 * RADIUS), BALL * em / (2 * RADIUS))
        val ball = toPixels.createTransformedShape(ballShape)
        val textX = box.x + (BALL + TEXT_GAP) * em
        fun text(text: String, family: String, bold: Boolean, size: Double, spacing: Double, center: Double): Shape {
            val assSize = ScoreboardFonts.assSize(family, bold, size * em)
            val font = ScoreboardFonts.awtFont(family, bold, assSize).deriveFont(mapOf(TextAttribute.TRACKING to (spacing / size).toFloat()))
            val baseline = box.y + center * em + (ScoreboardFonts.ascentShare(family, bold) - 0.5) * assSize
            return TextLayout(text, font, FontRenderContext(null, true, true)).getOutline(AffineTransform.getTranslateInstance(textX, baseline))
        }
        val name = text(NAME, BundledFonts.INTER_BLACK, false, NAME_SIZE, 0.0, NAME_CENTER)
        val line = text(LINE, BundledFonts.INTER, true, LINE_SIZE, LINE_SPACING, LINE_CENTER)
        fun fill(shape: Shape, rgb: Int, opacity: Double) {
            g.color = Color(rgb ushr 16 and 0xFF, rgb ushr 8 and 0xFF, rgb and 0xFF, (opacity * 255).roundToInt())
            g.fill(shape)
        }
        for ((dx, dy) in SHADOW_COPIES) {
            val move = AffineTransform.getTranslateInstance(dx * em, (dy + SHADOW_DOWN) * em)
            for (shape in listOf(ball, name, line)) fill(move.createTransformedShape(shape), 0x000000, SHADOW_OPACITY / SHADOW_COPIES.size)
        }
        fill(ball, LIME, OPACITY)
        fill(name, NAME_COLOR, OPACITY)
        fill(line, LIME, OPACITY)
    }

    /** The places of the shadow copies in em. Together they are a soft shadow. */
    private val SHADOW_COPIES = listOf(-0.1 to 0.0, 0.1 to 0.0, 0.0 to -0.1, 0.0 to 0.1)

    private val ScoreboardPosition.isLeft get() = this == ScoreboardPosition.TOP_LEFT || this == ScoreboardPosition.BOTTOM_LEFT
    private val ScoreboardPosition.isTop get() = this == ScoreboardPosition.TOP_LEFT || this == ScoreboardPosition.TOP_RIGHT

    /** The space between the watermark and the right edge in em. */
    private fun rightMargin(corner: ScoreboardPosition) =
        if (corner == ScoreboardPosition.BOTTOM_RIGHT) MARGIN_X_BOTTOM_RIGHT else MARGIN_X

    private fun em(width: Double, height: Double) = minOf(width, height) * EM_SHARE

    private fun top(corner: ScoreboardPosition, height: Double, em: Double) =
        if (corner.isTop) MARGIN_Y * em else height - (MARGIN_Y + BALL) * em

    /** The text is not visible in the last part of the closing. */
    private fun textOpacity(openness: Double): Double = ((openness - 0.15) / 0.6).coerceIn(0.0, 1.0)

    /** One full turn from open to closed. ASS angles go counterclockwise. The ball rolls to its edge. */
    private fun angle(corner: ScoreboardPosition, openness: Double): String =
        fmt(360 * (1 - openness) * if (corner.isLeft) 1 else -1)

    private fun move(fromX: Double, toX: Double, y: Double): String =
        if (fmt(fromX) == fmt(toX)) "\\pos(${fmt(fromX)},${fmt(y)})" else "\\move(${fmt(fromX)},${fmt(y)},${fmt(toX)},${fmt(y)})"

    /** [tag] with the value [from], and a change to [to] over the time of the event. */
    private fun change(tag: String, from: String, to: String): String = if (from == to) "$tag$from" else "$tag$from\\t($tag$to)"

    /** The text shows only from the left edge of the frame to the right edge [fromRight], which moves to [toRight]. */
    private fun clip(frameX: Double, frameY: Double, frameHeight: Double, fromRight: Double, toRight: Double): String {
        fun area(right: Double) = "(${frameX.roundToInt()},${frameY.roundToInt()},${right.roundToInt()},${(frameY + frameHeight).roundToInt()})"
        return change("\\clip", area(fromRight), area(toRight))
    }

    /**
     * The ball of the logo in the 42 units of its icon, with the center at (0, 0). The seams and the play triangle are
     * real holes: the video shows in them.
     */
    private val ballShape: Area by lazy {
        val seam = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        fun curve(x: Double, controlX: Double) = Path2D.Double().apply {
            moveTo(x, -17.0)
            quadTo(controlX, 0.0, x, 17.0)
        }
        val triangle = Path2D.Double().apply {
            moveTo(-4.5, -8.5)
            lineTo(9.0, 0.0)
            lineTo(-4.5, 8.5)
            closePath()
        }
        Area(Ellipse2D.Double(-RADIUS, -RADIUS, 2 * RADIUS, 2 * RADIUS)).apply {
            subtract(Area(seam.createStrokedShape(curve(-20.0, -10.5))))
            subtract(Area(seam.createStrokedShape(curve(20.0, 10.5))))
            subtract(Area(triangle))
            subtract(Area(seam.createStrokedShape(triangle)))
        }
    }

    /**
     * The drawing of the ball with the diameter [size], from (0, 0) of its bounds. An [Area] gives a hole the opposite
     * direction, and libass needs that for a hole.
     */
    internal fun ballPath(size: Double): String {
        val scale = size / (2 * RADIUS)
        val toPixels = AffineTransform(scale, 0.0, 0.0, scale, size / 2, size / 2)
        val points = ballShape.getPathIterator(toPixels, FLATNESS)
        val at = DoubleArray(6)
        return buildString {
            var line = false
            while (!points.isDone) {
                when (points.currentSegment(at)) {
                    PathIterator.SEG_MOVETO -> {
                        append(if (isEmpty()) "m " else " m ").append(fmt(at[0])).append(' ').append(fmt(at[1]))
                        line = false
                    }
                    PathIterator.SEG_LINETO -> {
                        append(if (line) " " else " l ").append(fmt(at[0])).append(' ').append(fmt(at[1]))
                        line = true
                    }
                }
                points.next()
            }
        }
    }

    private const val RADIUS = 21.0

    /** The largest distance between the drawn lines and the real curve, in pixels. */
    private const val FLATNESS = 0.05

    private fun fmt(value: Double): String {
        val text = String.format(Locale.US, "%.2f", if (abs(value) < 0.005) 0.0 else value)
        return text.trimEnd('0').trimEnd('.')
    }
}
