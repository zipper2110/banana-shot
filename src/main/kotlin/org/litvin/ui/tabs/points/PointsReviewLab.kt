package org.litvin.ui.tabs.points

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.DeclinedPoint
import org.litvin.autodetect.DetectDeclined
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectImportLab
import org.litvin.autodetect.DetectNote
import org.litvin.autodetect.DetectNotes
import org.litvin.autodetect.DetectPrefs
import org.litvin.autodetect.PointDetection
import org.litvin.media.SwingMediaPlayer
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.ui.tabs.points.detect.ReviewHost
import org.litvin.ui.tabs.points.detect.ReviewMarkup
import org.litvin.ui.tabs.points.detect.ReviewPoints
import org.litvin.ui.tabs.points.detect.ReviewView
import org.litvin.ui.tabs.points.detect.ReviewWindow
import java.awt.Window
import java.io.File

/**
 * The lab parts of the detection in the Points tab (A197, a lab file): the lab review window ([ReviewWindow]) and its
 * host, and the lab records of the review: the declined points ([DetectDeclined]) and the notes ([DetectNotes]).
 * [points] gives the clips of the Points tab; [roughOnly] is the lab switch (true: the release review); [prefs] keeps
 * the open tab of the lab review.
 */
internal class PointsReviewLab(
    private val points: ReviewPoints,
    private val dispatcher: org.litvin.points.components.PointsDispatcher,
    private val scoring: PointsScoring,
    private val projectDir: () -> File?,
    private val roughOnly: () -> Boolean,
    private val prefs: DetectPrefs,
) : DetectPanelLab {
    private val logger = KotlinLogging.logger {}

    /** The player at the near end for the clips of an import before the mark of a clip had this value. */
    private var recordNearPlayers: Map<String, Int> = emptyMap()
    private var recordDetections: Map<String, PointDetection> = emptyMap()
    private var detectNotes: Map<String, DetectNote> = emptyMap()

    /** The project folder of the last [load], or null. */
    private var loaded: File? = null

    /** Reads the records of the imports and the notes of the project. */
    private fun load(dir: File) {
        loaded = dir
        recordNearPlayers = runCatching { DetectImportLab.nearPlayersOfRecords(dir) }.getOrDefault(emptyMap())
        recordDetections = runCatching { DetectImport.detectionsOfRecords(dir) }.getOrDefault(emptyMap())
        detectNotes = runCatching { DetectNotes.read(dir) }.getOrDefault(emptyMap())
    }

    override fun erased() {
        recordNearPlayers = emptyMap()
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
        return host.noteOf(pointId)
    }

    override fun setNote(pointId: String, text: String) {
        projectDir()?.takeIf { it != loaded }?.let(::load)
        host.setNote(pointId, text)
    }

    override fun openReview(
        owner: Window?,
        player: SwingMediaPlayer,
        videoFile: File,
        projectDir: File,
        adjustments: AdjustmentsV1,
        selectId: String?,
        onClosed: () -> Unit,
    ): ReviewView? {
        load(projectDir)
        if (roughOnly()) return null
        return ReviewWindow(
            owner = owner,
            player = player,
            videoFile = videoFile,
            adjustments = adjustments,
            host = host,
            overlayInfo = DetectImportLab.overlayInfo(projectDir),
            selectId = selectId,
            onClosed = onClosed,
        ).also { it.isVisible = true }
    }

    /** The host of the lab review window: the clips of the Points tab, and the lab data of the detection. */
    internal val host: ReviewHost = object : ReviewHost, ReviewPoints by points {
        override fun nearPlayerOf(pointId: String): Int? =
            dispatcher.getCompletedPoints().firstOrNull { it.id == pointId }?.auto?.nearPlayer ?: recordNearPlayers[pointId]

        override fun setWinner(pointId: String, winner: Outcome) {
            // The scoring must know the clips of the project as they are now.
            scoring.setPoints(dispatcher.getCompletedPoints())
            scoring.setWinner(pointId, winner)
        }

        override fun detectionOf(pointId: String) = recordDetections[pointId]?.rally

        override fun levelOf(pointId: String) = recordDetections[pointId]?.level

        override fun gameEnds() = scoring.gameEndIds()

        override fun gameMarks() = scoring.gameMarks()

        override fun gamePlaces() = scoring.gamePlaces()

        override fun handServers() = scoring.serverMarkIds()

        override fun scoreOverrides() = scoring.scoreOverrideIds()

        override fun serverOf(pointId: String) = scoring.serverOf(pointId)

        override fun scoreServeSideOf(pointId: String) = scoring.serveSideOf(pointId)

        override fun scoreboardAt(timeMs: Long) = scoring.scoreboardAt(timeMs)

        override fun markup() = scoring.reviewMarkup { scoring.setPoints(dispatcher.getCompletedPoints()) }

        override fun markupClosed(markup: ReviewMarkup) = scoring.reviewClosed(markup)

        override fun isServeFault(point: PointV1) = scoring.isServeFault(point)

        override fun switchServer(pointId: String) {
            scoring.setPoints(dispatcher.getCompletedPoints())
            scoring.switchServerOf(pointId)
        }

        override fun reviewTab() = prefs.loadReviewTab()

        override fun roughOnly() = this@PointsReviewLab.roughOnly()

        override fun setReviewTab(tab: String) {
            prefs.saveReviewTab(tab)
        }

        override fun noteOf(pointId: String) = detectNotes[pointId]?.text.orEmpty()

        override fun setNote(pointId: String, text: String) {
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

        override fun swapWinners(pointIds: Set<String>) {
            scoring.swapWinners(pointIds)
            dispatcher.swapNearPlayers(pointIds, recordNearPlayers)
        }
    }
}
