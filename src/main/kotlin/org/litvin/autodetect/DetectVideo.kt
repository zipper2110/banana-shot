package org.litvin.autodetect

import java.io.File

/**
 * A197 item 29 (the user, 2026-12-13, way (b)): the video of a detection run. One file, or the files of a match of
 * several files (B-49) that play back to back on the project timeline, with no gaps.
 *
 * [parts] are in play order. [Part.offsetMs] is the time on the project timeline where the file starts: the sum of the
 * [Part.durationMs] of the files before it (the durations of the manifest, ffprobe "format=duration"). The runner
 * maps its rows with these offsets, not with its own count of seconds of each file.
 *
 * The contract of a run of several files (S2 and S5):
 * - The rows of `rallies` in result.json are in seconds of the project timeline.
 * - A row never spans two files: the runner cuts a row at each file boundary, and drops a piece shorter than its
 *   minimum rally length.
 * - The match range is in timeline ms, as for one file.
 * - result.json has `parts` (path, offsetMs, durationMs, videoId of each file), `videoId` = [identity], and
 *   `videoSeconds` = [seconds].
 * - The runner calls [DetectFeed.filePart] when it starts the work of a file, so that the progress can say "file 2 of 3".
 */
data class DetectVideo(val parts: List<Part>) {
    init {
        require(parts.isNotEmpty()) { "A detection video needs a file." }
    }

    /** One file. [offsetMs] is its start on the project timeline. */
    data class Part(val file: File, val offsetMs: Long, val durationMs: Long) {
        val endMs: Long get() = offsetMs + durationMs
    }

    /** True for a match of several files. */
    val isJoined: Boolean get() = parts.size > 1

    /** The video file of a project of one file; null for several files. */
    val single: File? get() = parts.singleOrNull()?.file

    /** All files, in play order. */
    val files: List<File> get() = parts.map { it.file }

    /** The files that are not on the disk. */
    fun missingFiles(): List<File> = files.filterNot { it.isFile }

    /** The length of the timeline in seconds; null for one file of unknown length (duration 0). */
    val seconds: Double? get() = parts.sumOf { it.durationMs }.takeIf { it > 0 }?.let { it / 1000.0 }

    /** The identity of the video: of the file, or of the ordered list of files ([VideoIdentity.ofList]). */
    fun identity(): String = single?.let(VideoIdentity::of) ?: VideoIdentity.ofList(files)

    companion object {
        /** One video file. */
        fun of(file: File, durationMs: Long = 0L) = DetectVideo(listOf(Part(file, 0L, durationMs)))

        /** The files with their durations, in play order: the offsets are the sums of the durations before each file. */
        fun ofFiles(files: List<Pair<File, Long>>): DetectVideo {
            var offset = 0L
            return DetectVideo(files.map { (file, duration) -> Part(file, offset, duration).also { offset += duration } })
        }
    }
}
