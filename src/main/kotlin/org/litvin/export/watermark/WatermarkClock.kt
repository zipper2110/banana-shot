package org.litvin.export.watermark

/**
 * The time plan of the watermark (B-101): only the ball at the start of the video, then the words roll out from the ball,
 * and then the watermark stays open to the end. All times are times of the exported video, from the first picture that
 * can have the watermark.
 *
 * The openness is 1.0 for the open watermark and 0.0 for only the ball.
 */
object WatermarkClock {
    /** The time of only the ball, before the animation. */
    const val BALL_MS = 500L

    /** The time of the animation. */
    const val TURN_MS = 800L

    /** The export draws the animation as straight moves of this length. It is a multiple of the 10 ms of an ASS time. */
    const val STEP_MS = 40L

    /** The open state must show for this time before the video ends. If not, the video starts open. */
    const val END_HOLD_MS = 1_000L

    /** A part of the video time. The openness goes from [from] at [startMs] to [to] at [endMs]. */
    data class Piece(val startMs: Long, val endMs: Long, val from: Double, val to: Double)

    /** True when a video of [videoMs] has the animation. A video with no known length starts open. */
    private fun rollsOut(videoMs: Long?): Boolean = videoMs != null && videoMs >= BALL_MS + TURN_MS + END_HOLD_MS

    /** The openness at [timeMs] of a video of [videoMs]. */
    fun openness(timeMs: Long, videoMs: Long?): Double =
        if (rollsOut(videoMs)) ease(((timeMs - BALL_MS).toDouble() / TURN_MS).coerceIn(0.0, 1.0)) else 1.0

    /** The pieces from [fromMs] to [toMs] of a video of [videoMs], in time order and with no gap. */
    fun pieces(fromMs: Long, toMs: Long, videoMs: Long?): List<Piece> {
        if (toMs <= fromMs) return emptyList()
        val cuts = sortedSetOf(fromMs, toMs)
        if (rollsOut(videoMs)) cuts += (BALL_MS..BALL_MS + TURN_MS step STEP_MS).filter { it in fromMs..toMs }
        return cuts.zipWithNext { start, end -> Piece(start, end, openness(start, videoMs), openness(end, videoMs)) }
    }

    /** The cubic ease of the design model: slow, fast, slow. */
    private fun ease(x: Double): Double {
        if (x < 0.5) return 4 * x * x * x
        val rest = 2 - 2 * x
        return 1 - rest * rest * rest / 2
    }
}
