package org.litvin.export

import org.litvin.RenderJob
import java.io.File

/** The free disk space that an export needs. The app asks the user before an export that can fill the disk. */
object ExportDiskSpace {
    data class Shortage(val needBytes: Long, val freeBytes: Long, val videoBytes: Long)

    /** The space is too small for [job], or null when it is sufficient or not known. */
    fun shortage(job: RenderJob, free: (File) -> Long? = ::freeBytes): Shortage? {
        val videoBytes = job.expectedBytes?.takeIf { it > 0 } ?: return null
        val need = needBytes(job) ?: return null
        val available = free(File(job.outputPath)) ?: return null
        return if (available < need) Shortage(need, available, videoBytes) else null
    }

    /** The disk space that [job] needs during the export, or null when the size of the video is not known. */
    fun needBytes(job: RenderJob): Long? =
        job.expectedBytes?.takeIf { it > 0 }?.let { if (joinsParts(job)) it * 2 else it }

    /**
     * True when the export writes the video in parts and then joins them: until the end of the join, the disk has the
     * video two times. Separate videos (B-91) do this for one file at a time, so they do not need the double space.
     */
    internal fun joinsParts(job: RenderJob): Boolean = job.separateVideos == null && (
        job.statsCard != null || job.setSummaries.isNotEmpty() || job.replays.isNotEmpty() ||
            job.idleTrim && job.edlSnapshot.size > ExportChunkPlanner.maxSegmentsPerChunk()
        )

    /** The free bytes of the disk of [output]. The file and its folders can be missing. Null when the system gives no number. */
    fun freeBytes(output: File): Long? = runCatching {
        generateSequence(output.absoluteFile) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace?.takeIf { it > 0 }
    }.getOrNull()
}
