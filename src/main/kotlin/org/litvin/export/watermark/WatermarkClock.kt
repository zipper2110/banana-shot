package org.litvin.export.watermark

/**
 * The time plan of the watermark (B-101): open for the first minute, then only the ball for a minute, and so on.
 * All times are times of the exported video, with the replays and the cards.
 *
 * The openness is 1.0 for the open watermark and 0.0 for only the ball. It changes in [TURN_MS] at the start of a minute.
 */
object WatermarkClock {
    /** The time of one state. */
    const val PHASE_MS = 60_000L

    /** The time of the animation between two states. */
    const val TURN_MS = 800L

    /** The export draws the animation as straight moves of this length. It is a multiple of the 10 ms of an ASS time. */
    const val STEP_MS = 40L

    /** The new state must show for this time before the video ends. If not, the animation does not start. */
    const val END_HOLD_MS = 1_000L

    /** A part of the video time. The openness goes from [from] at [startMs] to [to] at [endMs]. */
    data class Piece(val startMs: Long, val endMs: Long, val from: Double, val to: Double) {
        val durationMs: Long get() = endMs - startMs
    }

    /** The number of animations in a video of [videoMs]. A video with no known length has no animation. */
    private fun turns(videoMs: Long?): Long =
        if (videoMs == null) 0L else ((videoMs - TURN_MS - END_HOLD_MS) / PHASE_MS).coerceAtLeast(0L)

    /** The openness at [timeMs] of a video of [videoMs]. */
    fun openness(timeMs: Long, videoMs: Long?): Double {
        val turn = (timeMs.coerceAtLeast(0L) / PHASE_MS).coerceAtMost(turns(videoMs))
        if (turn == 0L) return 1.0
        val done = ease(((timeMs - turn * PHASE_MS).toDouble() / TURN_MS).coerceIn(0.0, 1.0))
        return if (turn % 2 == 1L) 1.0 - done else done
    }

    /** The pieces from [fromMs] to [toMs] of a video of [videoMs], in time order and with no gap. */
    fun pieces(fromMs: Long, toMs: Long, videoMs: Long?): List<Piece> {
        if (toMs <= fromMs) return emptyList()
        val cuts = sortedSetOf(fromMs, toMs)
        for (turn in 1..turns(videoMs)) {
            val start = turn * PHASE_MS
            if (start >= toMs || start + TURN_MS <= fromMs) continue
            for (time in start..start + TURN_MS step STEP_MS) if (time in fromMs..toMs) cuts += time
        }
        return cuts.zipWithNext { start, end -> Piece(start, end, openness(start, videoMs), openness(end, videoMs)) }
    }

    /** The cubic ease of the design model: slow, fast, slow. */
    private fun ease(x: Double): Double {
        if (x < 0.5) return 4 * x * x * x
        val rest = 2 - 2 * x
        return 1 - rest * rest * rest / 2
    }
}
