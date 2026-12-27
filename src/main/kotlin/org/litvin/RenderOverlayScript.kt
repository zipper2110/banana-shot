package org.litvin

import org.litvin.export.watermark.WatermarkLine
import org.litvin.export.watermark.WatermarkPlace
import org.litvin.i18n.I18n
import java.io.File

/** Creates the temporary ASS overlay file used by a single render job. */
object RenderOverlayScript {
    fun writeFor(job: RenderJob, partOutput: File): File? {
        val scoreboardSpans = if (job.includeScoreboard) job.overlayTimeline else emptyList()
        val commentSpans = if (job.includeComments) job.commentOverlayTimeline else emptyList()
        if (scoreboardSpans.isEmpty() && commentSpans.isEmpty()) return null

        return File(partOutput.absolutePath + ".ass").also { file ->
            // The scoreboard texts use the language of the job, not the app language of this start.
            I18n.inVideo(job.videoTextLanguage) {
                AssOverlayWriter.write(
                    file = file,
                    scoreboardSpans = scoreboardSpans,
                    commentSpans = commentSpans,
                    outWidth = job.overlayWidth,
                    outHeight = job.outHeight,
                    settings = job.scoreboardSettings,
                )
            }
        }
    }

    /**
     * Writes the overlay of one encode pass of a video with a watermark (B-101): the [watermark], and the scoreboard and
     * the comments that show in the time [window]. All times stay on the timeline of the job. A null [window] is all of it.
     */
    fun writePass(job: RenderJob, file: File, window: LongRange?, watermark: List<WatermarkLine>): File {
        fun shows(startMs: Long, endMs: Long) = window == null || (startMs <= window.last && endMs >= window.first)
        I18n.inVideo(job.videoTextLanguage) {
            AssOverlayWriter.write(
                file = file,
                scoreboardSpans = if (job.includeScoreboard) job.overlayTimeline.filter { shows(it.startMs, it.endMs) } else emptyList(),
                commentSpans = if (job.includeComments) job.commentOverlayTimeline.filter { shows(it.startMs, it.endMs) } else emptyList(),
                outWidth = job.overlayWidth,
                outHeight = job.outHeight,
                settings = WatermarkPlace.boardSettings(job.scoreboardSettings),
                watermark = watermark,
            )
        }
        return file
    }
}
