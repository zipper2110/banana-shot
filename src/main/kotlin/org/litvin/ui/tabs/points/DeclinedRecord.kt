package org.litvin.ui.tabs.points

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.DeclinedPoint
import org.litvin.autodetect.DetectDeclined
import org.litvin.autodetect.DetectImport
import org.litvin.points.PointV1
import java.io.File

/**
 * A197 item 25 (the user, 2026-12-13): the release review writes the record of each deleted automatic clip into the
 * project folder (`autodetect/declined.json`), with the same fields as the lab record (PointsReviewLab). It is for the
 * advanced statistics later. It stays on the computer: nothing is sent.
 */
internal object DeclinedRecord {
    private val logger = KotlinLogging.logger {}

    /**
     * Writes the record of [point] (an automatic clip) in the project in [projectDir]. A manual clip has no record.
     * [reason]: A197 item 31, the delete reason of label mode (DeclinedPoint.REASON_FAULT or REASON_OTHER), else null.
     */
    fun declined(projectDir: File, point: PointV1, reason: String? = null) {
        val mark = point.auto ?: return
        runCatching {
            val detection = DetectImport.detectionsOfRecords(projectDir)[point.id]
            val rally = detection?.rally
            DetectDeclined.add(
                projectDir,
                DeclinedPoint(
                    point.id, point.startMs, point.endMs, mark.kind.name, mark.winnerPercent, mark.nearPlayer,
                    rally?.start, rally?.end, rally?.prob, detection?.resultFile, detection?.importFile, reason = reason,
                ),
            )
        }.onFailure { logger.warn(it) { "Declined point not recorded" } }
    }

    /** Removes the record of the clip with [pointId] (Undo of the delete). */
    fun restored(projectDir: File, pointId: String) {
        runCatching { DetectDeclined.remove(projectDir, pointId) }
    }
}
