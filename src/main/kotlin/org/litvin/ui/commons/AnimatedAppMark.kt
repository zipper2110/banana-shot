package org.litvin.ui.commons

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.LinearGradientPaint
import java.awt.MultipleGradientPaint
import java.awt.RenderingHints
import java.awt.event.HierarchyEvent
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.PathIterator
import java.awt.geom.Point2D
import javax.swing.JComponent
import javax.swing.Timer
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The ball of the app mark. */
enum class MarkBall {
    /** A tennis ball with its seam. Tennis, padel, and beach tennis use it. The ball spins. */
    TENNIS,

    /** A table tennis ball: smaller, with no seam. The ball bounces. */
    TABLE_TENNIS,
}

/**
 * The app mark (a ball that is also a play button) with a gradient that moves across the ball.
 * The tennis ball spins one full turn around a diagonal axis, then stays still, and then spins again.
 * The play triangle is printed on the ball and turns with it. At rest, the mark is close to `icons/app-icon.svg`.
 *
 * With more than one ball in [balls], the mark shows the balls one after the other, each for [TURN_NANOS]. Each ball
 * moves at the start of its turn (a spin or a bounce), and [onBallChange] gets the index of the new ball, for
 * example to change the tagline (the author's review of 2026-12-08, decision 8 in docs/table-tennis.md).
 * The animation runs only while the mark is on screen.
 */
class AnimatedAppMark(
    private val size: Int,
    private val balls: List<MarkBall> = listOf(MarkBall.TENNIS),
    private val onBallChange: (index: Int) -> Unit = {},
    private val nanoClock: () -> Long = System::nanoTime,
) : JComponent() {
    init {
        require(balls.isNotEmpty()) { "The mark needs a ball." }
    }

    private val startNanos = nanoClock()
    private var shownIndex = 0
    private val timer = Timer(REST_FRAME_MILLIS) {
        val elapsed = elapsedNanos()
        val index = ballIndexAt(elapsed)
        if (index != shownIndex) {
            shownIndex = index
            onBallChange(index)
        }
        (it.source as Timer).delay = if (isMoving(elapsed)) SPIN_FRAME_MILLIS else REST_FRAME_MILLIS
        repaint()
    }

    /** The index in [balls] of the ball that the mark shows now. */
    val ballIndex: Int get() = ballIndexAt(elapsedNanos())

    private val rotating get() = balls.size > 1

    /** The time of one turn of a ball: the spin cycle with one ball, [TURN_NANOS] with more balls. */
    private val cycleNanos get() = if (rotating) TURN_NANOS else SPIN_CYCLE_NANOS

    private fun ballIndexAt(elapsed: Long): Int =
        if (rotating) Math.floorMod(Math.floorDiv(elapsed, TURN_NANOS), balls.size.toLong()).toInt() else 0

    private fun inCycle(elapsed: Long): Long = Math.floorMod(elapsed, cycleNanos)

    private fun isMoving(elapsed: Long): Boolean {
        val motion = if (balls[ballIndexAt(elapsed)] == MarkBall.TABLE_TENNIS) BOUNCE_NANOS else SPIN_NANOS
        return inCycle(elapsed) < motion
    }

    init {
        isOpaque = false
        preferredSize = Dimension(size, size)
        minimumSize = preferredSize
        maximumSize = preferredSize
        addHierarchyListener { event ->
            if (event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L) updateTimer()
        }
    }

    override fun addNotify() {
        super.addNotify()
        updateTimer()
    }

    override fun removeNotify() {
        timer.stop()
        super.removeNotify()
    }

    internal val isAnimating: Boolean get() = timer.isRunning

    private fun updateTimer() {
        if (isShowing) timer.start() else timer.stop()
    }

    private fun elapsedNanos(): Long = nanoClock() - startNanos

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            val scale = minOf(width, height) / VIEW_SIZE
            g2.translate((width - VIEW_SIZE * scale) / 2.0, (height - VIEW_SIZE * scale) / 2.0)
            g2.scale(scale, scale)
            g2.translate(-VIEW_ORIGIN, -VIEW_ORIGIN)
            val elapsed = elapsedNanos()
            if (balls[ballIndexAt(elapsed)] == MarkBall.TABLE_TENNIS) {
                paintTableTennisBall(g2, elapsed)
                return
            }

            g2.paint = ballPaint(elapsed)
            g2.fill(BALL)

            val angle = spinAngle(inCycle(elapsed))
            g2.color = DETAIL
            g2.stroke = DETAIL_STROKE
            g2.clip(BALL)
            g2.draw(seamPath(angle))
            playPath(angle)?.let(g2::fill)
        } finally {
            g2.dispose()
        }
    }

    /** A diagonal gradient that repeats and moves by one full cycle in each [GRADIENT_CYCLE_NANOS]. */
    private fun ballPaint(elapsed: Long): LinearGradientPaint {
        val phase = Math.floorMod(elapsed, GRADIENT_CYCLE_NANOS).toDouble() / GRADIENT_CYCLE_NANOS
        val shift = (phase * GRADIENT_LENGTH).toFloat()
        val start = Point2D.Float(VIEW_ORIGIN.toFloat() + shift, VIEW_ORIGIN.toFloat() + shift)
        val end = Point2D.Float(start.x + GRADIENT_LENGTH, start.y + GRADIENT_LENGTH)
        return LinearGradientPaint(start, end, STOPS, COLORS, MultipleGradientPaint.CycleMethod.REPEAT)
    }

    /**
     * A table tennis ball with the same gradient and play triangle, and no seam. It is smaller than the tennis ball, and
     * at rest it stands on the bottom of the view box. In the first [BOUNCE_NANOS] of its turn, it bounces: three hops
     * that get lower, and a short squash at each contact.
     */
    private fun paintTableTennisBall(g2: Graphics2D, elapsed: Long) {
        val (lift, squash) = bounce(inCycle(elapsed))
        val scaleX = 1 + squash * SQUASH
        val scaleY = 1 - squash * SQUASH
        val radius = TT_RADIUS
        val bottom = VIEW_ORIGIN + VIEW_SIZE
        val centerY = bottom - radius * scaleY - lift
        g2.translate(BALL_CENTER, centerY)
        g2.scale(scaleX * radius / BALL_RADIUS, scaleY * radius / BALL_RADIUS)
        g2.translate(-BALL_CENTER, -BALL_CENTER)

        g2.paint = ballPaint(elapsed)
        g2.fill(BALL)
        // A soft light at the top left: the ball is smooth plastic.
        g2.color = TT_LIGHT
        g2.fill(TT_LIGHT_SHAPE)
        g2.color = DETAIL
        g2.clip(BALL)
        playPath(0.0)?.let(g2::fill)
    }

    /**
     * The height of the table tennis ball above its rest place (in view units) and its squash (0 to 1) at [inCycle].
     * The hops get lower. The time of a hop is in proportion to the square root of its height, as for a real ball.
     */
    private fun bounce(inCycle: Long): Pair<Double, Double> {
        if (inCycle >= BOUNCE_NANOS) return 0.0 to 0.0
        val durations = HOPS.map { sqrt(it) }
        var t = inCycle.toDouble() / BOUNCE_NANOS * durations.sum()
        for ((index, height) in HOPS.withIndex()) {
            val duration = durations[index]
            if (t <= duration) {
                val u = t / duration
                val lift = 4 * height * u * (1 - u)
                val squash = (1 - minOf(u, 1 - u) / SQUASH_PART).coerceAtLeast(0.0) * height / HOPS.first()
                return lift to squash
            }
            t -= duration
        }
        return 0.0 to 0.0
    }

    /** The ball turns once in the first [SPIN_NANOS] of each cycle, with ease-in and ease-out. */
    private fun spinAngle(inCycle: Long): Double {
        if (inCycle >= SPIN_NANOS) return 0.0
        val t = inCycle.toDouble() / SPIN_NANOS
        val eased = if (t < 0.5) 4 * t * t * t else 1 - (-2 * t + 2).pow(3) / 2
        return 2 * PI * eased
    }

    /** Projects the seam points that face the viewer (z >= 0) after the rotation. */
    private fun seamPath(angle: Double): Path2D {
        val path = Path2D.Double()
        val cosA = cos(angle)
        val sinA = sin(angle)
        val point = DoubleArray(3)
        var prevX = 0.0
        var prevY = 0.0
        var prevZ = -1.0
        var drawing = false
        for (i in 0..SEAM_POINTS) {
            val index = i % SEAM_POINTS
            rotate(SEAM_X[index], SEAM_Y[index], SEAM_Z[index], cosA, sinA, point)
            val (x, y, z) = Triple(point[0], point[1], point[2])
            if (z >= 0) {
                if (!drawing) {
                    if (i == 0) {
                        path.moveTo(screen(x), screen(y))
                    } else {
                        val f = prevZ / (prevZ - z)
                        path.moveTo(screen(prevX + (x - prevX) * f), screen(prevY + (y - prevY) * f))
                        path.lineTo(screen(x), screen(y))
                    }
                    drawing = true
                } else {
                    path.lineTo(screen(x), screen(y))
                }
            } else if (drawing) {
                val f = prevZ / (prevZ - z)
                path.lineTo(screen(prevX + (x - prevX) * f), screen(prevY + (y - prevY) * f))
                drawing = false
            }
            prevX = x
            prevY = y
            prevZ = z
        }
        return path
    }

    /**
     * Projects the play triangle after the rotation. Outline points on the back of the ball move to the
     * nearest point of the ball edge, so the path covers only the part that faces the viewer.
     * Returns null when the whole triangle is on the back.
     */
    private fun playPath(angle: Double): Path2D? {
        val path = Path2D.Double()
        val cosA = cos(angle)
        val sinA = sin(angle)
        val point = DoubleArray(3)
        var anyFront = false
        for (outline in PLAY_OUTLINES) {
            for (i in outline.indices) {
                val p = outline[i]
                rotate(p[0], p[1], p[2], cosA, sinA, point)
                var x = point[0]
                var y = point[1]
                if (point[2] >= 0) {
                    anyFront = true
                } else {
                    val r = hypot(x, y)
                    if (r > 0) { x /= r; y /= r }
                }
                if (i == 0) path.moveTo(screen(x), screen(y)) else path.lineTo(screen(x), screen(y))
            }
            path.closePath()
        }
        return if (anyFront) path else null
    }

    private companion object {
        const val REST_FRAME_MILLIS = 40
        const val SPIN_FRAME_MILLIS = 16
        const val GRADIENT_CYCLE_NANOS = 6_000_000_000L
        const val SPIN_NANOS = 1_000_000_000L
        const val SPIN_CYCLE_NANOS = SPIN_NANOS + 15_000_000_000L

        /** The time that the mark shows each ball when it shows more than one ball. */
        const val TURN_NANOS = 6_000_000_000L

        /** The time of the bounce of the table tennis ball at the start of its turn. */
        const val BOUNCE_NANOS = 1_200_000_000L

        /** The radius of the table tennis ball, in view units. The tennis ball has [BALL_RADIUS]. */
        const val TT_RADIUS = 18.5

        /** The heights of the hops of the bounce, in view units. The first hop goes to the top of the view box. */
        val HOPS = listOf(VIEW_SIZE - 2 * TT_RADIUS, 2.2, 0.8)

        /** The part of a hop at each end where the ball is squashed. */
        const val SQUASH_PART = 0.12

        /** The most squash: the ball gets 10 % wider and 10 % lower. */
        const val SQUASH = 0.10

        val TT_LIGHT get() = Palette.BRAND_BALL_LIGHT
        val TT_LIGHT_SHAPE = Ellipse2D.Double(18.0, 15.0, 13.0, 8.0)
        const val VIEW_ORIGIN = 11.0
        const val VIEW_SIZE = 42.0
        const val GRADIENT_LENGTH = 42f
        const val BALL_CENTER = 32.0
        const val BALL_RADIUS = 21.0
        const val SEAM_POINTS = 192

        val DETAIL get() = Palette.BG

        // Lime and pale lime come from the Import button gradient. The yellow comes from the design palette.
        val STOPS = floatArrayOf(0f, 0.35f, 0.65f, 1f)
        val COLORS = arrayOf(
            Palette.LIME_FILL,
            Palette.LIME_LIGHT,
            Palette.BRAND_GOLD,
            Palette.LIME_FILL,
        )

        val DETAIL_STROKE = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        val BALL = Ellipse2D.Double(11.0, 11.0, 42.0, 42.0)
        val PLAY = Path2D.Double().apply {
            moveTo(25.6, 23.5); lineTo(39.1, 32.0); lineTo(25.6, 40.5); closePath()
        }

        // The outline of the play triangle with its rounded corners, as points on the front of the unit
        // sphere. Long straight parts are cut into short parts, so that they bend on the ball.
        val PLAY_OUTLINES: List<List<DoubleArray>> = run {
            val rounded = Area(PLAY).apply { add(Area(DETAIL_STROKE.createStrokedShape(PLAY))) }
            val outlines = mutableListOf<MutableList<DoubleArray>>()
            val coords = DoubleArray(6)
            var lastX = 0.0
            var lastY = 0.0
            val iterator = rounded.getPathIterator(null, 0.05)
            while (!iterator.isDone) {
                when (iterator.currentSegment(coords)) {
                    PathIterator.SEG_MOVETO -> {
                        outlines += mutableListOf(onSphere(coords[0], coords[1]))
                        lastX = coords[0]
                        lastY = coords[1]
                    }
                    PathIterator.SEG_LINETO -> {
                        val steps = ceil(hypot(coords[0] - lastX, coords[1] - lastY) / 0.5).toInt().coerceAtLeast(1)
                        for (step in 1..steps) {
                            val f = step.toDouble() / steps
                            outlines.last() += onSphere(lastX + (coords[0] - lastX) * f, lastY + (coords[1] - lastY) * f)
                        }
                        lastX = coords[0]
                        lastY = coords[1]
                    }
                }
                iterator.next()
            }
            outlines
        }

        // The seam of a tennis ball on a unit sphere: (a cos t + b cos 3t, a sin t - b sin 3t, c sin 2t),
        // with a + b = 1 and c = 2 sqrt(ab). It is turned 45 degrees so that at rest the two front arcs
        // are at the left and the right, with their inner points at x = ±(a - b). A larger b gives more
        // curved arcs, but then the right arc comes nearer to the tip of the play triangle.
        // Screen axes: x to the right, y down, z to the viewer.
        const val SEAM_B = 0.2
        const val SEAM_A = 1 - SEAM_B
        val SEAM_C = 2 * sqrt(SEAM_A * SEAM_B)
        val SEAM_X = DoubleArray(SEAM_POINTS)
        val SEAM_Y = DoubleArray(SEAM_POINTS)
        val SEAM_Z = DoubleArray(SEAM_POINTS)

        // The ball turns around the diagonal from the bottom left to the top right,
        // so its front moves to the bottom right.
        val AXIS = doubleArrayOf(-1 / sqrt(2.0), 1 / sqrt(2.0), 0.0)

        init {
            for (i in 0 until SEAM_POINTS) {
                val t = 2 * PI * i / SEAM_POINTS
                val x = SEAM_A * cos(t) + SEAM_B * cos(3 * t)
                val y = SEAM_A * sin(t) - SEAM_B * sin(3 * t)
                SEAM_X[i] = (x + y) / sqrt(2.0)
                SEAM_Y[i] = (y - x) / sqrt(2.0)
                SEAM_Z[i] = SEAM_C * sin(2 * t)
            }
        }

        fun screen(unit: Double): Double = BALL_CENTER + BALL_RADIUS * unit

        /** Moves a view-box point straight back onto the front of the unit sphere. */
        fun onSphere(x: Double, y: Double): DoubleArray {
            val ux = (x - BALL_CENTER) / BALL_RADIUS
            val uy = (y - BALL_CENTER) / BALL_RADIUS
            return doubleArrayOf(ux, uy, sqrt((1 - ux * ux - uy * uy).coerceAtLeast(0.0)))
        }

        /** Rodrigues rotation of (x, y, z) around [AXIS]. */
        fun rotate(x: Double, y: Double, z: Double, cosA: Double, sinA: Double, out: DoubleArray) {
            val (ux, uy, uz) = Triple(AXIS[0], AXIS[1], AXIS[2])
            val dot = ux * x + uy * y + uz * z
            out[0] = x * cosA + (uy * z - uz * y) * sinA + ux * dot * (1 - cosA)
            out[1] = y * cosA + (uz * x - ux * z) * sinA + uy * dot * (1 - cosA)
            out[2] = z * cosA + (ux * y - uy * x) * sinA + uz * dot * (1 - cosA)
        }
    }
}
