package org.litvin.ui.tabs.points.detect

import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent

// Option B (the user, 2026-12-16): the drawn pictures at the top of the cards. Each picture draws in its own box of
// design pixels (most are 220 x 150, as in the mockups) and scales to the size that the card gives it.

/** A drawn picture of a card. [paintArt] draws in a box of [designWidth] x [designHeight]. */
internal abstract class HeroArt(private val designWidth: Double = 220.0, private val designHeight: Double = 150.0) : JComponent() {
    init {
        preferredSize = Dimension(designWidth.toInt(), designHeight.toInt())
    }

    /** The width of the picture for its height. */
    val aspect: Double get() = designWidth / designHeight

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val s = minOf(width / designWidth, height / designHeight)
            g2.translate((width - designWidth * s) / 2, (height - designHeight * s) / 2)
            g2.scale(s, s)
            paintArt(g2)
        } finally {
            g2.dispose()
        }
    }

    abstract fun paintArt(g: Graphics2D)

    protected fun Graphics2D.round(x: Double, y: Double, w: Double, h: Double, r: Double, fill: Color?, line: Color? = null, stroke: Float = 2f) {
        val shape = RoundRectangle2D.Double(x, y, w, h, 2 * r, 2 * r)
        fill?.let { color = it; fill(shape) }
        line?.let { color = it; this.stroke = BasicStroke(stroke); draw(shape) }
    }

    protected fun Graphics2D.circle(cx: Double, cy: Double, r: Double, fill: Color?, line: Color? = null, stroke: Float = 2f) {
        val shape = Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r)
        fill?.let { color = it; fill(shape) }
        line?.let { color = it; this.stroke = BasicStroke(stroke); draw(shape) }
    }

    protected fun Graphics2D.check(cx: Double, cy: Double, size: Double, ink: Color, width: Float = 3f) {
        color = ink
        stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        draw(Path2D.Double().apply {
            moveTo(cx - size * 0.4, cy)
            lineTo(cx - size * 0.1, cy + size * 0.3)
            lineTo(cx + size * 0.45, cy - size * 0.35)
        })
    }

    /** A text in the middle at [cx], with its baseline at [baseline]. */
    protected fun Graphics2D.centered(text: String, cx: Double, baseline: Double, size: Float, ink: Color, weight: UiKit.Weight = UiKit.Weight.REGULAR, maxWidth: Double = 200.0) {
        font = UiKit.font(size, weight)
        val shown = UiKit.ellipsize(text, font, maxWidth.toFloat())
        color = ink
        drawString(shown, (cx - UiKit.textWidth(shown, font) / 2).toFloat(), baseline.toFloat())
    }
}

/** Step 1: a laptop with a line chart and a chip: the detection runs on this computer. */
internal class LaptopArt : HeroArt() {
    override fun paintArt(g: Graphics2D) = with(g) {
        circle(110.0, 70.0, 64.0, null, Palette.withAlpha(Palette.LIME, 40), 2f)
        circle(110.0, 70.0, 52.0, null, Palette.withAlpha(Palette.LIME, 70), 2f)
        round(52.0, 28.0, 116.0, 78.0, 6.0, Palette.RAISED, Palette.LINE_5)
        round(60.0, 36.0, 100.0, 62.0, 3.0, Palette.INSET)
        color = Palette.LIME
        stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        draw(Path2D.Double().apply {
            moveTo(66.0, 86.0); lineTo(80.0, 70.0); lineTo(92.0, 78.0); lineTo(106.0, 56.0); lineTo(120.0, 66.0); lineTo(134.0, 48.0); lineTo(154.0, 62.0)
        })
        circle(134.0, 48.0, 4.0, Palette.LIME_FILL)
        color = Palette.LINE_5
        fill(Path2D.Double().apply { moveTo(36.0, 110.0); lineTo(184.0, 110.0); lineTo(176.0, 120.0); lineTo(44.0, 120.0); closePath() })
        round(96.0, 110.0, 28.0, 4.0, 2.0, Palette.LINE_6)
        // the chip: the detection uses the power of this computer
        circle(150.0, 96.0, 16.0, Palette.LIME_FILL)
        color = Palette.ON_LIME
        stroke = BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        for (d in listOf(-4.0, 0.0, 4.0)) {
            draw(java.awt.geom.Line2D.Double(150 + d, 85.5, 150 + d, 88.5))
            draw(java.awt.geom.Line2D.Double(150 + d, 103.5, 150 + d, 106.5))
            draw(java.awt.geom.Line2D.Double(139.5, 96 + d, 142.5, 96 + d))
            draw(java.awt.geom.Line2D.Double(157.5, 96 + d, 160.5, 96 + d))
        }
        round(143.0, 89.0, 14.0, 14.0, 2.5, null, Palette.ON_LIME, 2f)
        round(147.0, 93.0, 6.0, 6.0, 1.0, Palette.ON_LIME)
    }
}

/** Step 0, a finished run with a result that is not added: a bar chart with a check. */
internal class ResultBarsArt : HeroArt() {
    override fun paintArt(g: Graphics2D) = with(g) {
        round(40.0, 30.0, 140.0, 92.0, 10.0, Palette.RAISED, Palette.LINE_5)
        val heights = listOf(30, 14, 40, 22, 34, 18, 44, 26, 36)
        heights.forEachIndexed { i, h -> round(54.0 + i * 13, 92.0 - h, 8.0, h.toDouble(), 2.0, Palette.LIME_LINE) }
        color = Palette.LINE_5
        stroke = BasicStroke(2f)
        draw(java.awt.geom.Line2D.Double(54.0, 96.0, 166.0, 96.0))
        circle(170.0, 116.0, 18.0, Palette.LIME_FILL)
        check(171.0, 116.0, 18.0, Palette.ON_LIME)
    }
}

/** Step 0, a run that is not finished: a pause sign in a yellow circle. */
internal class PauseArt : HeroArt() {
    override fun paintArt(g: Graphics2D) = with(g) {
        // .pause-art: --yellow-tint (9 %) and a 2 px --yellow line
        circle(110.0, 75.0, 50.0, Palette.withAlpha(Palette.YELLOW, 23), Palette.YELLOW, 2f)
        round(94.0, 55.0, 11.0, 40.0, 3.0, Palette.YELLOW)
        round(115.0, 55.0, 11.0, 40.0, 3.0, Palette.YELLOW)
    }
}

/**
 * Step 0, a run with added points: a ring of the reviewed part. [big] is the number in the middle, [sub] the text under
 * it ("points", or "of 38 reviewed"), and [part] the reviewed part (0 to 1).
 */
internal class RingArt(private val big: String, private val sub: String, private val part: Double) : HeroArt() {
    override fun paintArt(g: Graphics2D) = with(g) {
        // bRing of the mockup: a 140 px svg (the radius 61, a 10 px --track ring, the number 600 36px at the center + 4,
        // the text 11.5 px at the center + 24) that `.b-hero svg` scales to the 150 px height of the picture
        val k = 150.0 / 140.0
        val r = 61.0 * k
        circle(110.0, 75.0, r, null, Palette.TRACK, (10 * k).toFloat())
        if (part > 0) {
            color = if (part >= 1.0) Palette.LIME else Palette.LIME_FILL
            stroke = BasicStroke((10 * k).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            draw(Arc2D.Double(110 - r, 75 - r, 2 * r, 2 * r, 90.0, -360.0 * part.coerceIn(0.0, 1.0), Arc2D.OPEN))
        }
        centered(big, 110.0, 75 + 4 * k, (36 * k).toFloat(), Palette.FG, UiKit.Weight.SEMIBOLD)
        centered(sub, 110.0, 75 + 24 * k, (11.5 * k).toFloat(), Palette.FG_2, maxWidth = 110.0)
    }
}

/** Step 5: three clips of the match, the middle one with a play sign and a check: the detection found the points. */
internal class ClipsArt : HeroArt(240.0, 150.0) {
    override fun paintArt(g: Graphics2D) = with(g) {
        fun clip(x: Double, y: Double, w: Double, h: Double, angle: Double, time: String?, front: Boolean) {
            val old = transform
            rotate(Math.toRadians(angle), x + w / 2, y + h / 2)
            round(x, y, w, h, 7.0, Palette.COURT_SURROUND, if (front) Palette.LIME else Palette.LINE_5, if (front) 2.5f else 1.5f)
            // a court in the clip
            color = Palette.COURT_HARD
            fill(Path2D.Double().apply {
                moveTo(x + w * 0.22, y + h * 0.42); lineTo(x + w * 0.78, y + h * 0.42); lineTo(x + w * 0.95, y + h * 0.92); lineTo(x + w * 0.05, y + h * 0.92); closePath()
            })
            color = Palette.COURT_LINE
            stroke = BasicStroke(1.2f)
            draw(java.awt.geom.Line2D.Double(x + w * 0.15, y + h * 0.6, x + w * 0.85, y + h * 0.6))
            time?.let {
                round(x + 8, y + h - 24, 34.0, 17.0, 4.0, Palette.SCRIM)
                font = UiKit.font(11f, UiKit.Weight.BOLD)
                color = Palette.FG_STRONG
                drawString(it, (x + 25 - UiKit.textWidth(it, font) / 2).toFloat(), (y + h - 11.5).toFloat())
            }
            transform = old
        }
        clip(12.0, 40.0, 96.0, 70.0, -8.0, null, false)
        clip(132.0, 40.0, 96.0, 70.0, 8.0, null, false)
        clip(62.0, 28.0, 116.0, 82.0, 0.0, null, true)
        circle(120.0, 64.0, 13.0, Palette.SCRIM)
        color = Palette.FG_STRONG
        fill(Path2D.Double().apply { moveTo(116.0, 57.0); lineTo(126.0, 64.0); lineTo(116.0, 71.0); closePath() })
        circle(176.0, 32.0, 15.0, Palette.LIME_FILL)
        check(177.0, 32.0, 15.0, Palette.ON_LIME, 2.6f)
    }
}

/**
 * The failed or stopped run: a dot for each step of the run (done, failed or stopped, waiting) and [caption] under the
 * dots ("1 of 5 steps done").
 */
internal class StepDotsArt(private val states: List<SegState>, private val caption: String) : HeroArt() {
    override fun paintArt(g: Graphics2D) = with(g) {
        val n = states.size.coerceAtLeast(1)
        val gap = 40.0
        val x0 = 110 - gap * (n - 1) / 2
        val cy = 64.0
        for (i in 0 until n - 1) {
            val done = states[i] == SegState.DONE && states[i + 1] == SegState.DONE
            color = if (done) Palette.LIME_LINE else Palette.LINE_5
            stroke = if (done) BasicStroke(2f) else BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, floatArrayOf(2f, 4f), 0f)
            draw(java.awt.geom.Line2D.Double(x0 + i * gap + 14, cy, x0 + (i + 1) * gap - 14, cy))
        }
        states.forEachIndexed { i, state ->
            val cx = x0 + i * gap
            when (state) {
                SegState.DONE -> {
                    circle(cx, cy, 13.0, Palette.LIME_TINT_2, Palette.LIME_LINE)
                    check(cx + 1, cy, 13.0, Palette.LIME, 2.4f)
                }
                SegState.FAILED -> {
                    circle(cx, cy, 13.0, Palette.RED)
                    centered("!", cx, cy + 6, 17f, Palette.FG_STRONG, UiKit.Weight.BOLD)
                }
                SegState.STOPPED -> {
                    circle(cx, cy, 13.0, Palette.YELLOW)
                    round(cx - 5, cy - 5, 10.0, 10.0, 1.5, Palette.BG)
                }
                else -> circle(cx, cy, 13.0, null, Palette.LINE_5)
            }
        }
        centered(caption, 110.0, 110.0, 12.5f, Palette.FG_2, maxWidth = 216.0)
    }
}

/** No new point: a list with an information sign. */
internal class ListArt : HeroArt() {
    override fun paintArt(g: Graphics2D) = with(g) {
        round(56.0, 30.0, 110.0, 90.0, 10.0, Palette.RAISED, Palette.LINE_5)
        for (i in 0 until 3) round(74.0, 50.0 + i * 22, 74.0, 10.0, 3.0, Palette.LINE_5)
        circle(162.0, 112.0, 17.0, Palette.BLUE)
        // the letter i of "information", drawn
        circle(162.0, 104.5, 2.6, Palette.FG_STRONG)
        round(159.8, 109.0, 4.4, 11.0, 1.5, Palette.FG_STRONG)
    }
}

/**
 * Step 3: a court seen from behind with the players of the format (one or two on each side) in their colors, and the
 * name of each side on a tag. [doubles] null: no choice yet, the players are gray.
 */
internal class CourtArt : HeroArt(320.0, 160.0) {
    var doubles: Boolean? = null
    var near = ""
    var far = ""
    var nearColor: Color = Palette.LINE_6
    var farColor: Color = Palette.LINE_6

    override fun paintArt(g: Graphics2D) = with(g) {
        // the court in perspective
        val court = Path2D.Double().apply { moveTo(95.0, 26.0); lineTo(225.0, 26.0); lineTo(292.0, 140.0); lineTo(28.0, 140.0); closePath() }
        color = Palette.COURT_HARD
        fill(court)
        color = Palette.COURT_LINE
        stroke = BasicStroke(1.6f)
        draw(Path2D.Double().apply { moveTo(108.0, 30.0); lineTo(212.0, 30.0); lineTo(270.0, 134.0); lineTo(50.0, 134.0); closePath() })
        draw(java.awt.geom.Line2D.Double(123.0, 30.0, 86.0, 134.0))
        draw(java.awt.geom.Line2D.Double(197.0, 30.0, 234.0, 134.0))
        draw(java.awt.geom.Line2D.Double(101.0, 95.0, 219.0, 95.0))
        draw(java.awt.geom.Line2D.Double(160.0, 63.0, 160.0, 95.0))
        // the net
        color = Palette.COURT_LINE_2
        fill(java.awt.geom.Rectangle2D.Double(76.0, 58.0, 168.0, 9.0))
        color = Palette.COURT_LINE
        draw(java.awt.geom.Line2D.Double(76.0, 58.0, 244.0, 58.0))
        val farInk = if (doubles == null) Palette.LINE_6 else farColor
        val nearInk = if (doubles == null) Palette.LINE_6 else nearColor
        if (doubles == true) {
            person(140.0, 50.0, 0.7, farInk); person(180.0, 50.0, 0.7, farInk)
            person(126.0, 112.0, 1.0, nearInk); person(196.0, 112.0, 1.0, nearInk)
        } else {
            person(160.0, 50.0, 0.7, farInk)
            person(160.0, 112.0, 1.0, nearInk)
        }
        tag(far, 64.0, 14.0, farInk)
        tag(near, 256.0, 146.0, nearInk)
    }

    private fun Graphics2D.person(cx: Double, footY: Double, scale: Double, ink: Color) {
        color = ink
        fill(Ellipse2D.Double(cx - 6 * scale, footY - 42 * scale, 12 * scale, 12 * scale))
        fill(RoundRectangle2D.Double(cx - 8 * scale, footY - 29 * scale, 16 * scale, 18 * scale, 5 * scale, 5 * scale))
        fill(java.awt.geom.Rectangle2D.Double(cx - 6 * scale, footY - 12 * scale, 4 * scale, 12 * scale))
        fill(java.awt.geom.Rectangle2D.Double(cx + 2 * scale, footY - 12 * scale, 4 * scale, 12 * scale))
    }

    /** A name tag in the middle at [cx], [cy], with a border in [ink]. */
    private fun Graphics2D.tag(text: String, cx: Double, cy: Double, ink: Color) {
        font = UiKit.font(12.5f, UiKit.Weight.BOLD)
        val shown = UiKit.ellipsize(text, font, 120f)
        val w = UiKit.textWidth(shown, font) + 26.0
        round(cx - w / 2, cy - 11, w, 22.0, 11.0, Palette.CARD, ink, 1.6f)
        color = Palette.FG_STRONG
        drawString(shown, (cx - UiKit.textWidth(shown, font) / 2).toFloat(), (cy + 4.5).toFloat())
    }
}
