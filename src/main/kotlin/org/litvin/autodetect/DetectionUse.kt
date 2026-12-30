package org.litvin.autodetect

import org.litvin.points.EdlIO
import org.litvin.points.reviewed
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.Sport
import java.io.File

/**
 * What a project can do with the automatic detection (the author, 2026-12-27, B-87): the detection is only for tennis
 * ([Sport.hasDetection]). An old project of another sport can have an added detection. It keeps the review, so that no
 * work is lost, but no new run can start.
 */
enum class DetectionUse {
    /** A tennis project: runs and the review. */
    RUN,

    /** A project of another sport with an added detection: only the review. */
    REVIEW_ONLY,

    /** A project of another sport with no detection: no Detect tab. */
    NONE,
    ;

    companion object {
        /**
         * The use for the project in [projectDir], from its files. An added detection is an import record
         * ([ReviewStatsRecord.newestImport]), or a detected point that is not reviewed: the dialogs for a review that is
         * not complete need the Detect tab for it. A project with no score file is a tennis project.
         */
        fun of(projectDir: File): DetectionUse {
            val sport = runCatching { ScoreIO.readForProjectDir(projectDir.absolutePath).sport }.getOrDefault(Sport.TENNIS)
            return when {
                sport.hasDetection -> RUN
                ReviewStatsRecord.newestImport(projectDir) != null || hasOpenReview(projectDir) -> REVIEW_ONLY
                else -> NONE
            }
        }

        private fun hasOpenReview(projectDir: File): Boolean = runCatching {
            EdlIO.readForProjectDir(projectDir.absolutePath).points.any { it.auto?.reviewed == false }
        }.getOrDefault(false)
    }
}
