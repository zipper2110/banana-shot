package org.litvin.export

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.litvin.CommentOverlaySpan
import org.litvin.points.PointV1
import org.litvin.shared.util.SafeFileName
import org.litvin.stats.SetSummaryCard
import org.litvin.stats.StatsCardVideo
import java.io.File

/**
 * An export that writes each point to its own video file (B-91). The output path of the job is then a folder.
 * - A point file has the number of the point in the Points list, for example "Match-point-007.mp4". Thus the files
 *   sort in match order, also when the export has only the favorites.
 * - The replays of a point are in the file of the point.
 * - A set card and the statistics card are files of their own, after the points.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SeparateVideos(
    /** The start of each file name: the project name, correct for a file name and not longer than [MAX_BASE_NAME_LENGTH]. */
    val baseName: String,
    /** The extension of the files, without a period. */
    val extension: String,
    /** The number of each exported point in the Points list, by point ID. */
    val pointNumbers: Map<String, Int>,
    /** The number of digits of a point number in a file name. */
    val digits: Int,
) {
    /** One output file and the encode passes that make it. */
    data class Output(val fileName: String, val passes: List<ExportPassPlanner.Pass>)

    /**
     * The output files of a job. The scoreboard and the comments stay on one timeline for all files, so the passes keep
     * the offsets of one joined video.
     */
    fun outputs(
        keeps: List<PointV1>,
        setSummaries: List<SetSummaryCard>,
        endCard: StatsCardVideo?,
        replays: List<ExportReplay>,
    ): List<Output> {
        val passes = ExportPassPlanner.plan(
            keeps = keeps,
            setSummaries = setSummaries,
            endCard = endCard,
            maxSegmentsPerChunk = 1,
            replays = replays,
        )
        val outputs = mutableListOf<Pair<String, MutableList<ExportPassPlanner.Pass>>>()
        for (pass in passes) {
            when (pass) {
                // The fade in belongs to the replay before the point. That replay is in a different file.
                is ExportPassPlanner.Video ->
                    outputs += pointFileName(pass.chunk.keeps.single()) to mutableListOf(pass.copy(fadeIn = null))
                is ExportPassPlanner.Replay -> outputs.last().second += pass
                is ExportPassPlanner.Card -> {
                    val set = setSummaries.firstOrNull { it.card === pass.card }
                    outputs += (if (set != null) "$baseName-set-${set.setNumber}.$extension" else "$baseName-statistics.$extension") to
                        mutableListOf(pass)
                }
            }
        }
        // A card goes after its last point in the plan, so a replay can never follow a card.
        return outputs.map { (name, group) -> Output(name, group) }
    }

    private fun pointFileName(point: PointV1): String {
        val number = (pointNumbers[point.id] ?: 0).toString().padStart(digits, '0')
        return "$baseName-point-$number.$extension"
    }

    companion object {
        /** An export of fewer points makes no sense as separate files: it is the same as one video. */
        const val MIN_POINTS = 2

        /** A longer project name is cut in the file names, so that the point number stays easy to see. */
        const val MAX_BASE_NAME_LENGTH = 40

        /** [allValidPoints] gives the point numbers: the order of the Points list. */
        fun of(projectName: String, extension: String, allValidPoints: List<PointV1>, keptPoints: List<PointV1>): SeparateVideos {
            val kept = keptPoints.mapTo(HashSet()) { it.id }
            return SeparateVideos(
                baseName = SafeFileName.shortened(SafeFileName.of(projectName, "export"), MAX_BASE_NAME_LENGTH),
                extension = extension,
                pointNumbers = allValidPoints.withIndex().filter { it.value.id in kept }.associate { (index, point) -> point.id to index + 1 },
                digits = allValidPoints.size.toString().length.coerceAtLeast(2),
            )
        }

        /**
         * The folder of a new export in [parent], for example "Match-points". It has the full project name. [contentLabel] is the label of
         * [ExportPlanner.contentLabel].
         */
        fun folder(parent: File, projectName: String, contentLabel: String): File =
            freeFolder(File(parent, "${SafeFileName.of(projectName, "export")}-$contentLabel"))

        /** [folder], or the first folder `name_1`, `name_2`, ... that does not exist. An export never mixes with other files. */
        fun freeFolder(folder: File): File =
            if (!folder.exists()) folder else generateSequence(1) { it + 1 }.map { File(folder.parentFile, "${folder.name}_$it") }.first { !it.exists() }

        /**
         * [comments] for separate files. In one joined video, a comment can continue over the next points. In a point file,
         * it ends at the end of the point, so that the next file does not start with it.
         */
        fun commentsInsidePoints(comments: List<CommentOverlaySpan>, keptPoints: List<PointV1>): List<CommentOverlaySpan> {
            var end = 0L
            val pointEnds = keptPoints.map { point -> (end + (point.endMs - point.startMs)).also { end = it } }
            return comments.map { comment ->
                val pointEnd = pointEnds.firstOrNull { comment.startMs < it } ?: return@map comment
                if (comment.endMs > pointEnd) comment.copy(endMs = pointEnd) else comment
            }
        }
    }
}
