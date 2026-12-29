package org.litvin.autodetect

import org.litvin.JsonFileIO
import java.io.File
import java.time.LocalDateTime

/**
 * An automatic clip that the user declined in the review (deleted as a false rally, A60 step 4). The lab counts the
 * false rallies with these records. [kind] is the kind of the automatic mark, [winnerPercent] and [nearPlayer] come
 * from the mark. [rallyStart] and [rallyEnd] are the times of the detected rally in seconds, [resultFile] and
 * [importFile] name the run and the import record (null when the project has no detection data for the clip).
 */
data class DeclinedPoint(
    val pointId: String = "",
    val pointStartMs: Int = 0,
    val pointEndMs: Int = 0,
    val kind: String? = null,
    val winnerPercent: Int? = null,
    val nearPlayer: Int? = null,
    val rallyStart: Double? = null,
    val rallyEnd: Double? = null,
    val rallyProb: Double? = null,
    val resultFile: String? = null,
    val importFile: String? = null,
    val declined: String = "",
    /**
     * A197 item 31 (label mode): why the user deleted the clip: [REASON_FAULT] (a fault serve, not a rally) or
     * [REASON_OTHER]. Null when the review had no label mode (and in the records of before).
     */
    val reason: String? = null,
    /**
     * A197 item 32: [REMOVED_BY_RULE] when a rule of the run removed the row (the same-side fault rule), not the user.
     * The review shows such a clip as a row that the user can bring back. Null: the user declined the clip.
     */
    val removedBy: String? = null,
    /** A197 item 32: true when the user said in the review that the rule was right ("Nothing missing"). */
    val kept: Boolean? = null,
    /** A gap item ([gapItem]): the point that the user added there in the review, or null. */
    val addedId: String? = null,
    /**
     * B-83: a possible point of the deep search ([DeepFinds]): the sure server end and serve side of its find (both
     * null when the find is not sure). A point made from it gets them ([deepDetection]). Null for all other records.
     */
    val serverNear: Boolean? = null,
    val serveSide: String? = null,
    /**
     * B-83: the source of a possible point, so that the finds of the deep search can be counted apart later:
     * [SOURCE_DEEP] (a find of the deep search) or [SOURCE_CURVE_DEEP] (an R1 row with the start and serve of a find).
     * Null for all other records. Only in the local record: it is not sent.
     */
    val source: String? = null,
    /**
     * Step 4 of the advanced detection plan (auto-detect): the id of the possible point ("cand:deep:<toss ms>") of a
     * record that the user accepted; the accept writes another [pointId]. With it, the point gets the Advanced values
     * of the possible point ([DetectImport.possibleOf]). Null in other records and in the records of before.
     */
    val candidateId: String? = null,
) {
    /**
     * B-83: the detected row of the point that the user made from a find of the deep search ([addedId]), with the sure
     * server end and serve side of the find. Null for other records and for a find that is not sure.
     */
    fun deepDetection(): DetectedRally? {
        if (!candidate || addedId == null || serverNear == null || serveSide == null) return null
        return DetectedRally(start = rallyStart ?: pointStartMs / 1000.0, end = rallyEnd ?: pointEndMs / 1000.0, prob = rallyProb,
            serverNear = serverNear, serveSide = serveSide, serveSure = true)
    }

    /** A197 item 32: a clip that a rule removed and that the user did not check yet. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val openRemoved: Boolean get() = removedBy == REMOVED_BY_RULE && kept != true

    /**
     * A gap item of the run ([REASON_GAP], [GapItems]): a long gap between the rows, not a clip. [pointStartMs] and
     * [pointEndMs] are the gap; [pointId] is the id of the item. [kept]: true when the user closed it or added a point
     * there ([addedId]).
     */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val gapItem: Boolean get() = removedBy == REMOVED_BY_RULE && reason == REASON_GAP

    /**
     * A possible point of a warning gap ([REASON_CANDIDATE], [WarningCandidates]). The review computes the open ones
     * live; the file keeps only the ones that the user decided ([kept] true): "Not a point", or a point ([addedId]).
     * [pointStartMs] and [pointEndMs] are the stretch of the curve.
     */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val candidate: Boolean get() = removedBy == REMOVED_BY_RULE && reason == REASON_CANDIDATE

    companion object {
        const val REASON_FAULT = "fault"
        const val REASON_OTHER = "other"
        const val REASON_GAP = "gap"
        const val REASON_CANDIDATE = "candidate"
        const val REMOVED_BY_RULE = "rule"

        /** B-83: [source] of a possible point of a deep search find, and of an R1 row with a find. */
        const val SOURCE_DEEP = "deepSearch"
        const val SOURCE_CURVE_DEEP = "curve+deepSearch"
    }
}

data class DeclinedPointsFile(val version: Int = 1, val points: List<DeclinedPoint> = emptyList())

/** The declined automatic clips of a project, in `autodetect/declined.json`. */
object DetectDeclined {
    private const val FILE = "declined.json"

    private fun file(projectDir: File) = File(File(projectDir, DetectImport.FOLDER), FILE)

    fun read(projectDir: File): List<DeclinedPoint> {
        val file = file(projectDir)
        if (!file.isFile) return emptyList()
        return runCatching { DetectJson.mapper.readValue(file, DeclinedPointsFile::class.java).points }.getOrDefault(emptyList())
    }

    /** Adds [point] to the record, with the time now. A record of the same clip is replaced. */
    fun add(projectDir: File, point: DeclinedPoint) {
        val stamped = point.copy(declined = LocalDateTime.now().withNano(0).toString())
        write(projectDir, read(projectDir).filter { it.pointId != point.pointId } + stamped)
    }

    /** A197 item 32: adds [points] (the removed rows of an import), with the time now. Records of the same clips are replaced. */
    fun addAll(projectDir: File, points: List<DeclinedPoint>) {
        val stamp = LocalDateTime.now().withNano(0).toString()
        val ids = points.map { it.pointId }.toSet()
        write(projectDir, read(projectDir).filter { it.pointId !in ids } + points.map { it.copy(declined = stamp) })
    }

    /** A197 item 32: replaces the record of the clip [point] as it is (its time stays). */
    fun put(projectDir: File, point: DeclinedPoint) {
        write(projectDir, read(projectDir).filter { it.pointId != point.pointId } + point)
    }

    /** Removes the record of the clip with [pointId] (Undo of the decline). */
    fun remove(projectDir: File, pointId: String) {
        val points = read(projectDir)
        if (points.any { it.pointId == pointId }) write(projectDir, points.filter { it.pointId != pointId })
    }

    private fun write(projectDir: File, points: List<DeclinedPoint>) {
        val file = file(projectDir).apply { parentFile.mkdirs() }
        JsonFileIO.writeAtomically(DetectJson.mapper, file.absolutePath, DeclinedPointsFile(points = points))
    }
}
