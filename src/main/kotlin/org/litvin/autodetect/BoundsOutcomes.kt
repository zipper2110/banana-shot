package org.litvin.autodetect

import org.litvin.JsonFileIO
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The new outcomes of points of an Advanced result after the user moved a bound (step B; the user, 2026-12-30: "the
 * shots outside the point should be not considered for the point and should not influence the outcome"). [ClipJudge]
 * gives them; the review saves them here, so they are there after a restart of the app. The result file of the run
 * never changes.
 *
 * The file `autodetect/bounds-outcomes.json` of the project (the format that the manager agreed, 2026-12-30):
 * ```
 * { "version": 1, "points": { "<point id>": {
 *     "resultFile": "result-....json", "rally": 5,      // the result and the index of its row in "rallies"
 *     "startMs": 890500, "endMs": 912000,             // the bounds of the point that this outcome is for
 *     "created": "2026-12-30T15:10:00",
 *     "row": { "start", "end", "winner", "pNearWins", "pBall", "confidence", "confidentLevel", "confident",
 *              "shots", "lastShot", "chain", "serveSpeedKmh" } } } }
 * ```
 * "row" has the schema of a row of the result. Its "winner" is in the players of the RESULT, as in the result file:
 * the app maps it to the players of the project with the same swap as the import (the swap of the import, the swaps of
 * the looks, and a later "Swap players"). A point gets these values only while its bounds are [Entry.startMs] and
 * [Entry.endMs] ([apply]); other bounds (an undo, a new move) give the values of the result again.
 */
object BoundsOutcomes {
    const val FILE = "bounds-outcomes.json"
    const val VERSION = 1

    /** The new outcome of one point. */
    data class Entry(
        val resultFile: String = "",
        val rally: Int = 0,
        val startMs: Long = 0L,
        val endMs: Long = 0L,
        val created: String = "",
        val row: DetectedRally = DetectedRally(),
    )

    data class Content(val version: Int = VERSION, val points: Map<String, Entry> = emptyMap())

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT)

    private fun file(projectDir: File) = File(File(projectDir, DetectImport.FOLDER), FILE)

    /** The entries of the project by point id; none when there is no file or it does not parse. */
    fun read(projectDir: File): Map<String, Entry> = runCatching {
        val f = file(projectDir)
        if (!f.isFile) return emptyMap()
        DetectJson.mapper.readValue(f, Content::class.java).takeIf { it.version <= VERSION }?.points
    }.getOrNull() ?: emptyMap()

    /** Saves [entry] for [pointId] (atomically; the other entries stay). */
    fun put(projectDir: File, pointId: String, entry: Entry) = write(projectDir, read(projectDir) + (pointId to entry))

    /** Removes the entry of [pointId] (for example: the user deleted the point). */
    fun remove(projectDir: File, pointId: String) {
        val all = read(projectDir)
        if (pointId in all) write(projectDir, all - pointId)
    }

    private fun write(projectDir: File, points: Map<String, Entry>) {
        val f = file(projectDir)
        f.parentFile.mkdirs()
        JsonFileIO.writeAtomically(DetectJson.mapper, f.absolutePath, Content(VERSION, points.toSortedMap()))
    }

    /** A new entry for the judged row [judged] of [request], made now. */
    fun entryOf(request: ClipJudge.Request, resultFile: String, judged: DetectedRally, now: LocalDateTime = LocalDateTime.now()) =
        Entry(resultFile, request.rally, request.startMs, request.endMs, now.format(STAMP), judged)

    /**
     * [detections] with the saved new outcomes: a point of [bounds] (point id to its bounds now) gets the values of its
     * entry ([ClipJudge.merge]) when the entry is of the same result and of the same bounds. Else the point keeps the
     * values of the result.
     */
    fun apply(
        detections: Map<String, PointDetection>,
        bounds: Map<String, LongRange>,
        entries: Map<String, Entry>,
    ): Map<String, PointDetection> {
        if (entries.isEmpty()) return detections
        return detections.mapValues { (id, d) ->
            val e = entries[id] ?: return@mapValues d
            val b = bounds[id] ?: return@mapValues d
            if (e.resultFile != d.resultFile || e.rally != d.rallyIndex || e.startMs != b.first || e.endMs != b.last) d
            else d.copy(rally = ClipJudge.merge(d.rally, e.row))
        }
    }
}
