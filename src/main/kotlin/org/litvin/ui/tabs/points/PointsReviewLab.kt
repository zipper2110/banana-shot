package org.litvin.ui.tabs.points

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.DeclinedPoint
import org.litvin.autodetect.DetectDeclined
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectNote
import org.litvin.autodetect.DetectNotes
import org.litvin.autodetect.PointDetection
import org.litvin.points.PointV1
import java.io.File

/**
 * The lab parts of the detection in the Points tab (A197, a lab file): the lab records of the review: the declined
 * points ([DetectDeclined]) and the notes ([DetectNotes]). [roughOnly] is the lab switch (true: no lab tools). The old
 * lab review window is deleted (auto-detect, 2026-12-30): the Points tab opens the release review.
 */
internal class PointsReviewLab(
    private val dispatcher: org.litvin.points.components.PointsDispatcher,
    private val projectDir: () -> File?,
    private val roughOnly: () -> Boolean,
) : DetectPanelLab {
    private val logger = KotlinLogging.logger {}

    private var recordDetections: Map<String, PointDetection> = emptyMap()
    private var detectNotes: Map<String, DetectNote> = emptyMap()

    /** The project folder of the last [load], or null. */
    private var loaded: File? = null

    /** Reads the records of the imports and the notes of the project. */
    private fun load(dir: File) {
        loaded = dir
        recordDetections = runCatching { DetectImport.detectionsOfRecords(dir) }.getOrDefault(emptyMap())
        detectNotes = runCatching { DetectNotes.read(dir) }.getOrDefault(emptyMap())
    }

    override fun erased() {
        recordDetections = emptyMap()
        loaded = null
    }

    override fun pointDeclined(point: PointV1) {
        val mark = point.auto ?: return
        val dir = projectDir() ?: return
        if (recordDetections.isEmpty()) load(dir)
        val detection = recordDetections[point.id]
        val rally = detection?.rally
        runCatching {
            DetectDeclined.add(
                dir,
                DeclinedPoint(
                    point.id, point.startMs, point.endMs, mark.kind.name, mark.winnerPercent, mark.nearPlayer,
                    rally?.start, rally?.end, rally?.prob, detection?.resultFile, detection?.importFile,
                ),
            )
        }.onFailure { logger.warn(it) { "Declined point not recorded" } }
    }

    override fun pointRestored(pointId: String) {
        projectDir()?.let { dir -> runCatching { DetectDeclined.remove(dir, pointId) } }
    }

    override val labTools: Boolean get() = !roughOnly()

    override fun noteOf(pointId: String): String {
        projectDir()?.takeIf { it != loaded }?.let(::load)
        return detectNotes[pointId]?.text.orEmpty()
    }

    override fun setNote(pointId: String, text: String) {
        projectDir()?.takeIf { it != loaded }?.let(::load)
        val dir = projectDir() ?: return
        val point = dispatcher.getCompletedPoints().firstOrNull { it.id == pointId } ?: return
        val detection = recordDetections[pointId]
        val rally = detection?.rally
        runCatching {
            DetectNotes.save(
                dir,
                DetectNote(
                    pointId, text, point.startMs, point.endMs, rally?.start, rally?.end,
                    resultFile = detection?.resultFile, importFile = detection?.importFile,
                ),
            )
            detectNotes = DetectNotes.read(dir)
        }.onFailure { logger.warn(it) { "Detection note not saved" } }
    }
}
