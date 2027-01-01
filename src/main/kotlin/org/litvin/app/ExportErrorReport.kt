package org.litvin.app

import org.litvin.RenderJob
import org.litvin.export.ExportDiskSpace
import org.litvin.export.FfmpegOutput
import org.litvin.feedback.FeedbackTopic
import org.litvin.feedback.PersonalPaths
import org.litvin.i18n.tr
import org.litvin.media.SourceVideo
import org.litvin.ui.feedback.presenter.FeedbackRequest
import java.io.File

/**
 * The report of an export with an error that the app does not know. The feedback form opens with it, ready to send.
 * The app sends nothing until the user clicks Send.
 */
internal object ExportErrorReport {
    fun request(job: RenderJob, freeBytes: Long? = ExportDiskSpace.freeBytes(File(job.outputPath))) = FeedbackRequest(
        topic = FeedbackTopic.PROBLEM,
        error = errorText(job, freeBytes),
        attachLog = true,
        message = tr("export.report.message"),
    )

    /** The error, the facts of the export and the end of the ffmpeg output, without the names and the folders of the user. */
    fun errorText(job: RenderJob, freeBytes: Long?): String {
        val files = SourceVideo.of(job.sourcePath).files.map(::File) + File(job.outputPath)
        val text = listOfNotNull(
            tr("export.error.failed"),
            job.failureReason ?: tr("export.error.unknown"),
            facts(job, freeBytes),
            job.stderrTail?.let { FfmpegOutput.lastLines(it) }?.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "ffmpeg:\n"),
        ).joinToString("\n\n")
        return PersonalPaths(files).clean(text)
    }

    /** In English, because the report is for the author. */
    private fun facts(job: RenderJob, freeBytes: Long?): String = listOf(
        "encoder=${job.encoderLabel}",
        "size=${job.outWidth}x${job.outHeight}",
        "fps=${job.outputFrameRate ?: "source"}",
        "bitrate_k=${job.videoBitrateK ?: "-"}",
        "clips=${if (job.idleTrim) job.edlSnapshot.size else 0}",
        "source_files=${SourceVideo.of(job.sourcePath).files.size}",
        "replays=${job.replays.size}",
        "cards=${job.setSummaries.size + if (job.statsCard != null) 1 else 0}",
        "separate=${job.separateVideos != null}",
        "progress=${(job.progress * 100).toInt()}%",
        "expected_bytes=${job.expectedBytes ?: "-"}",
        "free_bytes=${freeBytes ?: "-"}",
    ).joinToString(" ")
}
