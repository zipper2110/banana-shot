package org.litvin.ui.tabs.points.detect

import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent

// Option B (the user, 2026-12-16): the drawn pictures at the top of the cards. Each picture draws in its own box of
// design pixels (most are 220 x 150, as in the mockups) and scales to the size that the card gives it.

/** A drawn picture of a card. [paintArt] draws in a box of [designWidth] x [designHeight]. */
internal abstract class HeroArt(private val designWidth: Double = 220.0, val designHeight: Double = 150.0) : JComponent() {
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

/**
 * Step 1 (step-1-start.html, option B): a laptop that shows a match video. A scan line moves across the screen, the
 * rallies under the court light up, a ball flies over the net, and two rings pulse around the laptop. A chip at the
 * right: the detection uses the power of this computer. A Swing timer moves the picture while it is shown; it stops
 * when the picture is not shown (an other page, or the card hides the picture to fit).
 */
internal class LaptopArt : HeroArt() {
    private val started = System.nanoTime()

    /** A fixed time of the animation in ms (the snapshot tool), or null for the clock. */
    var frozenMs: Long? = null

    private val timer = javax.swing.Timer(1000 / 60) {
        if (!isShowing) (it.source as javax.swing.Timer).stop() else repaint()
    }

    override fun addNotify() {
        super.addNotify()
        if (frozenMs == null) timer.start()
    }

    override fun removeNotify() {
        timer.stop()
        super.removeNotify()
    }

    override fun setVisible(visible: Boolean) {
        super.setVisible(visible)
        if (visible && isDisplayable && frozenMs == null) timer.start() else if (!visible) timer.stop()
    }

    /** The time of the animation in seconds. */
    private fun seconds(): Double = (frozenMs ?: ((System.nanoTime() - started) / 1_000_000)) / 1000.0

    override fun paintArt(g: Graphics2D) = with(g) {
        val t = seconds()
        // The pulse rings: r52 at (110, 70), 2.4 s, --ease; opacity .7 to 0 and scale .6 to 1.5. The second ring starts
        // after 1.2 s; before its start it shows with no animation (the CSS has no fill mode).
        for (delay in listOf(0.0, 1.2)) {
            val (alpha, scale) = if (t < delay) 1.0 to 1.0 else {
                val e = EASE.y(((t - delay) % 2.4) / 2.4)
                0.7 * (1 - e) to 0.6 + 0.9 * e
            }
            val r = 52.0 * scale
            color = Palette.withAlpha(Palette.LIME, (255 * alpha).toInt().coerceIn(0, 255))
            stroke = BasicStroke((2 * scale).toFloat())
            draw(Ellipse2D.Double(110 - r, 70 - r, 2 * r, 2 * r))
        }
        round(52.0, 28.0, 116.0, 78.0, 6.0, Palette.RAISED, Palette.LINE_5)
        round(60.0, 36.0, 100.0, 62.0, 3.0, Palette.INSET)
        // The match video: a court, the net, and a ball in play
        round(68.0, 41.0, 84.0, 38.0, 2.0, Palette.RAISED_2)
        color = Palette.LINE_6
        stroke = BasicStroke(1f)
        draw(java.awt.geom.Rectangle2D.Double(70.0, 43.0, 80.0, 34.0))
        draw(Path2D.Double().apply {
            moveTo(70.0, 47.0); lineTo(150.0, 47.0); moveTo(70.0, 73.0); lineTo(150.0, 73.0)
            moveTo(90.0, 47.0); lineTo(90.0, 73.0); moveTo(130.0, 47.0); lineTo(130.0, 73.0); moveTo(90.0, 60.0); lineTo(130.0, 60.0)
        })
        color = Palette.FG_2
        stroke = BasicStroke(1.5f)
        draw(java.awt.geom.Line2D.Double(110.0, 40.0, 110.0, 80.0))
        val ball = BALL_PATH.at((t % 2.2) / 2.2)
        circle(ball.x, ball.y, 2.6, Palette.YELLOW)
        // The rallies under the court: each one is lime for 85 % of a 4 s loop, from its own start (the 1 % fade of the
        // CSS is 40 ms: the color changes in the middle of it)
        for ((x, w, delay) in RALLIES) {
            val lit = t >= delay && ((t - delay) % 4.0) / 4.0 < 0.855
            round(x, 87.0, w, 6.0, 1.5, if (lit) Palette.LIME else Palette.LINE_5)
        }
        // The scan line: 88 px in 4 s, linear
        round(65.0 + 88.0 * ((t % 4.0) / 4.0), 38.0, 2.0, 57.0, 1.0, Palette.withAlpha(Palette.LIME, 191))
        color = Palette.LINE_5
        fill(Path2D.Double().apply { moveTo(36.0, 110.0); lineTo(184.0, 110.0); lineTo(176.0, 120.0); lineTo(44.0, 120.0); closePath() })
        round(96.0, 110.0, 28.0, 4.0, 2.0, Palette.LINE_6)
        // The chip at (178, 98): the detection uses the power of this computer
        circle(178.0, 98.0, 16.0, Palette.LIME_FILL)
        color = Palette.ON_LIME
        stroke = BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        for (d in listOf(-4.0, 0.0, 4.0)) {
            draw(java.awt.geom.Line2D.Double(178 + d, 87.5, 178 + d, 90.5))
            draw(java.awt.geom.Line2D.Double(178 + d, 105.5, 178 + d, 108.5))
            draw(java.awt.geom.Line2D.Double(167.5, 98 + d, 170.5, 98 + d))
            draw(java.awt.geom.Line2D.Double(185.5, 98 + d, 188.5, 98 + d))
        }
        round(171.0, 91.0, 14.0, 14.0, 2.5, null, Palette.ON_LIME, 2f)
        round(175.0, 95.0, 6.0, 6.0, 1.0, Palette.ON_LIME)
    }

    private companion object {
        /** The rallies: x, width and the start of the animation in seconds. */
        val RALLIES = listOf(
            Triple(66.0, 8.0, 0.0), Triple(78.0, 12.0, 0.55), Triple(94.0, 6.0, 1.27), Triple(104.0, 14.0, 1.73),
            Triple(122.0, 9.0, 2.55), Triple(135.0, 7.0, 3.14), Triple(146.0, 8.0, 3.64),
        )

        /** --ease: cubic-bezier(.2, .7, .2, 1). */
        val EASE = CubicBezier(0.2, 0.7, 0.2, 1.0)

        /** The path of the ball (animateMotion, paced): M76 66 Q110 46 144 52 Q110 64 76 66. */
        val BALL_PATH = PacedPath(Path2D.Double().apply {
            moveTo(76.0, 66.0); quadTo(110.0, 46.0, 144.0, 52.0); quadTo(110.0, 64.0, 76.0, 66.0)
        })
    }
}

/** A CSS timing function cubic-bezier(x1, y1, x2, y2). */
internal class CubicBezier(private val x1: Double, private val y1: Double, private val x2: Double, private val y2: Double) {
    private fun bez(t: Double, a: Double, b: Double) = 3 * (1 - t) * (1 - t) * t * a + 3 * (1 - t) * t * t * b + t * t * t

    /** The output for the input progress [x] (0 to 1). */
    fun y(x: Double): Double {
        var lo = 0.0
        var hi = 1.0
        repeat(40) {
            val mid = (lo + hi) / 2
            if (bez(mid, x1, x2) < x) lo = mid else hi = mid
        }
        return bez((lo + hi) / 2, y1, y2)
    }
}

/** A path with a point at each part of its length (SVG animateMotion with calcMode "paced"). */
internal class PacedPath(path: Path2D) {
    private val points = ArrayList<java.awt.geom.Point2D.Double>()
    private val lengths = ArrayList<Double>()

    init {
        val it = path.getPathIterator(null, 0.05)
        val c = DoubleArray(6)
        var total = 0.0
        while (!it.isDone) {
            it.currentSegment(c)
            val p = java.awt.geom.Point2D.Double(c[0], c[1])
            if (points.isNotEmpty()) total += points.last().distance(p)
            points += p
            lengths += total
            it.next()
        }
    }

    /** The point at the part [f] (0 to 1) of the length. */
    fun at(f: Double): java.awt.geom.Point2D.Double {
        val goal = f.coerceIn(0.0, 1.0) * lengths.last()
        val i = lengths.indexOfFirst { it >= goal }.coerceAtLeast(1)
        val a = points[i - 1]
        val b = points[i]
        val span = lengths[i] - lengths[i - 1]
        val k = if (span <= 0) 0.0 else (goal - lengths[i - 1]) / span
        return java.awt.geom.Point2D.Double(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k)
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
 * The count under the clips of step 0 (the author, 2026-12-18: design/detect-earlier-run): [big] ("38", or "12 of
 * 38"), [sub] under it ("points, all reviewed"), and with [part] (0 to 1) a small lime bar of the reviewed part.
 */
internal data class ClipsCount(val big: String, val sub: String, val part: Double? = null)

/** The height of the clips picture with a count under the clips. */
private const val COUNT_ART_HEIGHT = 214.0

/**
 * Step 5 (.clips-art of step-5-result.html, option B): a fan of three rally clips with a check on the front clip. The
 * clips are 128 x 80 with a 2 px --card border (the front clip: --lime-fill), radius 9, a shadow and a 1 px --line-2
 * ring; each one has a play disc and its [tags] (the length of the rally) at the bottom left. Q-C (the manager,
 * 2026-12-16): the clips show real frames of the video ([setFrame], read off the event thread); a clip with no frame
 * shows a drawn court. The order of the clips: left, right, front.
 *
 * Step 0 uses the same picture for a run with added points (the author, 2026-12-18): [count] shows under the clips,
 * and the check shows only with [check] (all points are reviewed).
 */
internal class ClipsArt(
    tags: List<String?> = emptyList(),
    private val check: Boolean = true,
    private val count: ClipsCount? = null,
) : HeroArt(220.0, if (count == null) 150.0 else COUNT_ART_HEIGHT) {
    var tags: List<String?> = tags
        set(v) {
            field = v
            repaint()
        }
    private val frames = arrayOfNulls<java.awt.image.BufferedImage>(3)

    /** Sets the frame of clip [index] (0: left, 1: right, 2: front). */
    fun setFrame(index: Int, image: java.awt.image.BufferedImage?) {
        if (index !in frames.indices) return
        frames[index] = image
        repaint()
    }

    override fun paintArt(g: Graphics2D): Unit = with(g) {
        // --x, --y and --r of each clip
        listOf(Triple(-46.0, 4.0, -12.0), Triple(46.0, 4.0, 12.0), Triple(0.0, -6.0, 0.0)).forEachIndexed { i, (dx, dy, r) ->
            drawClip(i, dx, dy, r, front = i == 2)
        }
        // .check: 30 px, --lime-fill, a 4 px --card ring, at the top right corner of the front clip
        if (check) {
            circle(177.0, 32.0, 19.0, Palette.CARD)
            circle(177.0, 32.0, 15.0, Palette.LIME_FILL)
            check(177.0, 32.5, 13.0, Palette.ON_LIME, 2.6f)
        }
        // The count of step 0 under the clips: the number (600 26 px, --fg), the text (12.5 px, --fg-2), and the bar
        // of the reviewed part (120 x 4, --track, the lime part)
        count?.let { c ->
            centered(c.big, 110.0, 176.0, 26f, Palette.FG, UiKit.Weight.SEMIBOLD, maxWidth = 216.0)
            centered(c.sub, 110.0, 195.0, 12.5f, Palette.FG_2, maxWidth = 216.0)
            c.part?.let { part ->
                round(50.0, 205.0, 120.0, 4.0, 2.0, Palette.TRACK)
                if (part > 0) round(50.0, 205.0, 120.0 * part.coerceIn(0.0, 1.0), 4.0, 2.0, Palette.LIME)
            }
        }
    }

    private fun Graphics2D.drawClip(index: Int, dx: Double, dy: Double, angle: Double, front: Boolean) {
        val old = transform
        val oldClip = clip
        translate(110.0 + dx, 71.0 + dy)
        rotate(Math.toRadians(angle))
        val x = -W / 2
        val y = -H / 2
        // box-shadow 0 10px 22px -8px --shade-2: soft layers under the clip
        for (k in 0 until 6) {
            val spread = -8.0 + k * 2.2
            round(x - spread, y + 10 - spread, W + 2 * spread, H + 2 * spread, 9.0 + spread.coerceAtLeast(0.0), Palette.withAlpha(Palette.VIDEO_BG, 16))
        }
        // the 1 px --line-2 ring, the border, then the video
        round(x - 1, y - 1, W + 2, H + 2, 10.0, Palette.LINE_2)
        round(x, y, W, H, 9.0, if (front) Palette.LIME_FILL else Palette.CARD)
        val inner = java.awt.geom.RoundRectangle2D.Double(x + 2, y + 2, W - 4, H - 4, 14.0, 14.0)
        color = Palette.VIDEO_BG
        fill(inner)
        clip(inner)
        val frame = frames[index]
        if (frame != null) {
            // object-fit: cover
            val s = maxOf((W - 4) / frame.width, (H - 4) / frame.height)
            val fw = frame.width * s
            val fh = frame.height * s
            setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(frame, java.awt.geom.AffineTransform(s, 0.0, 0.0, s, x + 2 + (W - 4 - fw) / 2, y + 2 + (H - 4 - fh) / 2), null)
        } else {
            // no frame: a drawn court
            color = Palette.COURT_SURROUND
            fill(inner)
            color = Palette.COURT_HARD
            fill(Path2D.Double().apply {
                moveTo(x + W * 0.24, y + H * 0.38); lineTo(x + W * 0.76, y + H * 0.38); lineTo(x + W * 0.94, y + H * 0.92); lineTo(x + W * 0.06, y + H * 0.92); closePath()
            })
            color = Palette.COURT_LINE
            stroke = BasicStroke(1.2f)
            draw(java.awt.geom.Line2D.Double(x + W * 0.15, y + H * 0.6, x + W * 0.85, y + H * 0.6))
        }
        // .play: a 26 px disc, black 55 %, with a white 18 px play icon
        circle(0.0, 0.0, 13.0, Palette.withAlpha(Palette.VIDEO_BG, 140))
        color = Palette.PURE_WHITE
        fill(Path2D.Double().apply { moveTo(-3.5, -6.0); lineTo(6.0, 0.0); lineTo(-3.5, 6.0); closePath() })
        // .tag: 6 px from the left and the bottom edge, black 72 %, white 600 10.5 px, padding 1 6, radius 4
        tags.getOrNull(index)?.let { tag ->
            font = UiKit.font(10.5f, UiKit.Weight.SEMIBOLD)
            val tw = UiKit.textWidth(tag, font) + 12.0
            val th = 15.0
            val tx = x + 2 + 6
            val ty = y + H - 2 - 6 - th
            round(tx, ty, tw, th, 4.0, Palette.SCRIM_2)
            color = Palette.PURE_WHITE
            drawString(tag, (tx + 6).toFloat(), (ty + th / 2 + font.size2D * 0.36).toFloat())
        }
        // the old clip is in the space of the old transform
        transform = old
        clip = oldClip
    }

    private companion object {
        const val W = 128.0
        const val H = 80.0
    }
}

/**
 * The failed or stopped run: a dot for each step of the run (done, failed or stopped, waiting) and [caption] under the
 * dots ("1 of 6 steps done").
 */
internal class StepDotsArt(private val states: List<SegState>, private val caption: String) : HeroArt() {
    override fun paintArt(g: Graphics2D) = with(g) {
        val n = states.size.coerceAtLeast(1)
        // 6 steps (with the deep search) go nearer to each other: else the box cuts the first and the last dot
        val gap = minOf(40.0, 190.0 / (n - 1).coerceAtLeast(1))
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
internal class CourtArt : HeroArt(480.0, 250.0) {
    var doubles: Boolean? = null
    var near = ""
    var far = ""
    var nearColor: Color = Palette.LINE_5
    var farColor: Color = Palette.LINE_5

    // courtSvg() of design/detect-wizard-redesign/step-3-players.html (option B), viewBox 0 0 480 250
    override fun paintArt(g: Graphics2D) = with(g) {
        color = Palette.COURT_HARD
        fill(path(120.0 to 40.0, 360.0 to 40.0, 450.0 to 236.0, 30.0 to 236.0))
        color = Palette.COURT_LINE_3
        stroke = BasicStroke(2f)
        draw(path(140.0 to 46.0, 340.0 to 46.0, 420.0 to 228.0, 60.0 to 228.0))
        color = Palette.COURT_LINE_2
        stroke = BasicStroke(1.5f)
        draw(java.awt.geom.Line2D.Double(162.0, 46.0, 106.0, 228.0))
        draw(java.awt.geom.Line2D.Double(318.0, 46.0, 374.0, 228.0))
        draw(java.awt.geom.Line2D.Double(125.0, 120.0, 355.0, 120.0))
        draw(java.awt.geom.Line2D.Double(240.0, 120.0, 240.0, 172.0))
        draw(java.awt.geom.Line2D.Double(85.0, 172.0, 395.0, 172.0))
        // the net
        color = Palette.COURT_NET_BAND
        fill(java.awt.geom.Rectangle2D.Double(92.0, 98.0, 296.0, 22.0))
        color = Palette.PURE_WHITE
        stroke = BasicStroke(2.5f)
        draw(java.awt.geom.Line2D.Double(92.0, 98.0, 388.0, 98.0))
        val farInk = if (doubles == null) Palette.LINE_5 else farColor
        val nearInk = if (doubles == null) Palette.LINE_5 else nearColor
        if (doubles == true) {
            person(205.0, 98.0, 0.62, farInk); person(265.0, 98.0, 0.62, farInk)
            person(175.0, 214.0, 1.0, nearInk); person(305.0, 214.0, 1.0, nearInk)
        } else {
            person(240.0, 96.0, 0.62, farInk)
            person(240.0, 214.0, 1.0, nearInk)
        }
        tag(far, 8.0, 30.0, farInk)
        tag(near, 322.0, 232.0, nearInk)
    }

    private fun path(vararg points: Pair<Double, Double>) = Path2D.Double().apply {
        moveTo(points[0].first, points[0].second)
        points.drop(1).forEach { (x, y) -> lineTo(x, y) }
        closePath()
    }

    /** A player at [x], [y] (the hips): the head, the body, and the legs at 75 %. */
    private fun Graphics2D.person(x: Double, y: Double, scale: Double, ink: Color) {
        val saved = transform
        translate(x, y)
        scale(scale, scale)
        color = ink
        fill(Ellipse2D.Double(-7.0, -37.0, 14.0, 14.0))
        fill(path(-9.0 to -20.0, 9.0 to -20.0, 12.0 to 2.0, -12.0 to 2.0))
        color = Palette.withAlpha(ink, 191)
        fill(RoundRectangle2D.Double(-8.0, 2.0, 6.0, 16.0, 4.0, 4.0))
        fill(RoundRectangle2D.Double(2.0, 2.0, 6.0, 16.0, 4.0, 4.0))
        transform = saved
    }

    /** A name tag: a 150 x 26 box from [x], with its middle at [y] - 2; the text is 700 15 px in --fg. */
    private fun Graphics2D.tag(text: String, x: Double, y: Double, ink: Color) {
        round(x, y - 15, 150.0, 26.0, 13.0, Palette.CARD, ink, 1.5f)
        val f = UiKit.font(15f, UiKit.Weight.BOLD)
        val shown = UiKit.ellipsize(text, f, 136f)
        UiKit.drawText(this, shown, f, Palette.FG, (x + 75 - UiKit.textWidth(shown, f) / 2).toFloat(), (y - 15).toFloat(), 26f)
    }
}
