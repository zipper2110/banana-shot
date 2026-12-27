package org.litvin.export.watermark

import org.litvin.AssOverlayWriter
import org.litvin.RenderJob
import org.litvin.RenderOverlayScript
import org.litvin.export.ExportChunkPlanner
import org.litvin.export.ExportPassPlanner
import org.litvin.overlayWidth
import org.litvin.scoring.ScoreboardPosition
import java.io.File

/** An ASS event text of the watermark with its time in the ASS file of a pass. [layer] keeps the drawing order. */
data class WatermarkLine(val startMs: Long, val endMs: Long, val layer: Int, val text: String)

/**
 * The watermark in the encode passes of one output video (B-101). The scoreboard and the comments have the time of the
 * points, which does not count the replays and the cards. The watermark has the time of the output video. So each pass
 * gets its own ASS file. The state then goes on through the passes, also when `-c copy` joins them.
 *
 * A card has no watermark: it fills the picture and has its own line with the app name. The time starts at the first pass
 * that is not a card, so the animation at the start is not under a card.
 */
class WatermarkPasses private constructor(
    private val job: RenderJob,
    private val corner: ScoreboardPosition,
    /** The place of the first pass with the watermark on the timeline of the job. A separate video starts at 0. */
    private val originMs: Long,
    /** The length of the video up to its last picture that is not a card, or null when it is not known. */
    private val videoMs: Long?,
) {
    /** The ASS file for [pass]: the scoreboard and the comments of its time, and the watermark. */
    fun writeVideo(pass: ExportPassPlanner.Video, file: File): File {
        val durationMs = durationMs(pass, videoMs)
        val from = pass.chunk.outputOffsetMs
        return RenderOverlayScript.writePass(
            job = job,
            file = file,
            window = durationMs?.let { (from - SPARE_MS)..(from + it + SPARE_MS) },
            watermark = lines(pass.progressBaseMs - originMs, durationMs, from),
        )
    }

    /** The ASS file for one play of a replay: its comments, its badge and the watermark. */
    fun writeReplay(pass: ExportPassPlanner.Replay, file: File) =
        AssOverlayWriter.writeReplay(
            file, pass.replay, job.overlayWidth, job.outHeight,
            lines(pass.progressBaseMs - originMs, pass.durationMs, 0L),
        )

    /**
     * The events of a pass that starts at [outMs] of the video. Its ASS time starts at [assMs]. The first and the last
     * state also show for [SPARE_MS] before and after the pass, because the frames of a pass do not end exactly at its
     * planned end.
     */
    private fun lines(outMs: Long, durationMs: Long?, assMs: Long): List<WatermarkLine> {
        if (durationMs == null) return lines(1.0, 1.0, 0L, UNKNOWN_END_MS)
        val pieces = WatermarkClock.pieces(outMs, outMs + durationMs, videoMs)
        if (pieces.isEmpty()) return emptyList()
        val first = pieces.first().from
        val last = pieces.last().to
        val endMs = assMs + durationMs
        return lines(first, first, (assMs - SPARE_MS).coerceAtLeast(0L), assMs) +
            pieces.flatMap { lines(it.from, it.to, it.startMs - outMs + assMs, it.endMs - outMs + assMs) } +
            lines(last, last, endMs, endMs + SPARE_MS)
    }

    private fun lines(from: Double, to: Double, startMs: Long, endMs: Long): List<WatermarkLine> {
        if (endMs <= startMs) return emptyList()
        return WatermarkAss.events(corner, from, to, 0.0, 0.0, job.overlayWidth.toDouble(), job.outHeight.toDouble())
            .mapIndexed { layer, text -> WatermarkLine(startMs, endMs, layer, text) }
    }

    companion object {
        private const val SPARE_MS = 5_000L

        /** The end of the events of a video with no known length. */
        private const val UNKNOWN_END_MS = 24 * 60 * 60 * 1000L

        /**
         * The watermark of the output video with [passes], or null when it has none. [sourceVideoMs] is the length of the
         * video part of the job, or null when it is not known. A separate video of a point has the watermark only when the
         * detection made this point.
         */
        fun of(job: RenderJob, passes: List<ExportPassPlanner.Pass>, sourceVideoMs: Long?): WatermarkPasses? {
            val corner = job.watermarkCorner ?: return null
            val videos = passes.filterIsInstance<ExportPassPlanner.Video>()
            if (videos.isEmpty()) return null
            if (job.separateVideos != null && videos.none { WatermarkPlace.hasDetectedPoint(it.chunk.keeps) }) return null
            val origin = passes.first { it !is ExportPassPlanner.Card }.progressBaseMs
            val last = passes.last { it !is ExportPassPlanner.Card }
            val lastMs = when (last) {
                is ExportPassPlanner.Video -> durationMs(last, sourceVideoMs)
                is ExportPassPlanner.Replay -> last.durationMs
                is ExportPassPlanner.Card -> null
            }
            val videoMs = if (sourceVideoMs == null || lastMs == null) null else last.progressBaseMs - origin + lastMs
            return WatermarkPasses(job, corner, origin, videoMs)
        }

        /** The length of a video pass. A pass with no points is the whole video of [wholeMs]. */
        private fun durationMs(pass: ExportPassPlanner.Video, wholeMs: Long?): Long? = when {
            wholeMs == null -> null
            pass.chunk.keeps.isEmpty() -> wholeMs
            else -> ExportChunkPlanner.keptDurationMs(pass.chunk.keeps)
        }
    }
}
