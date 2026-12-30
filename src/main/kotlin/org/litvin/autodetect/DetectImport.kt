package org.litvin.autodetect

import org.litvin.JsonFileIO
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetailV1
import org.litvin.scoring.PointDetails
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine
import org.litvin.shared.util.Edition
import org.litvin.shared.util.Timecode
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Why a result does not import (G14). The wizard shows it as a catalog text (DetectTexts.importProblem). */
sealed interface ImportProblem {
    /** The result has the contract version [version]; this app reads [max] or lower. */
    data class NewerVersion(val version: Int, val max: Int) : ImportProblem

    /** The result is for another video, with the file name [name]. */
    data class OtherVideo(val name: String) : ImportProblem
}

/** Why the import did not add a detected rally. */
enum class SkipReason {
    /** A clip of the project is already at this time. */
    OVERLAP,

    /** The clip is shorter than the minimum length of a clip. */
    TOO_SHORT,

    /** The rally is outside the trim of the video. */
    OUTSIDE_TRIM,
}

/**
 * What the import did with the rally [rally] (an index into [DetectResult.rallies]): the id of its clip, the id of
 * the fault clip before it, or why it was skipped. The lab compares these ids with the project at a later time to
 * find the corrections of the user.
 */
data class ImportRow(
    val rally: Int,
    val pointId: String? = null,
    val faultPointId: String? = null,
    val skipped: SkipReason? = null,
    /** True when [pointId] is a clip of an earlier rallies-only import that this import filled (A159). */
    val updated: Boolean = false,
)

/** The clips that an import adds, with their winners and details. */
data class ImportPlan(
    val points: List<PointV1>,
    val outcomes: Map<String, Outcome>,
    val details: Map<String, PointDetailV1>,
    val rows: List<ImportRow>,
    /** The server (1 or 2) that the detection saw in each new rally clip, when it knows the server. */
    val detectedServers: Map<String, Int> = emptyMap(),
    /** The clips of the project that this import filled with the data of their rally (A159), with the new auto mark. */
    val updated: List<PointV1> = emptyList(),
    /**
     * A197 item 32: the rows that a rule of the run removed ([DetectResult.removedRows]), as declined clips that the
     * user can bring back in the review. [removedRows] has the index of each in [DetectResult.removedRows].
     */
    val removed: List<DeclinedPoint> = emptyList(),
    val removedRows: List<ImportRow> = emptyList(),
    /** The gap items of the run ([GapItems]), as records that the review shows. A second import adds none at an item. */
    val gapItems: List<DeclinedPoint> = emptyList(),
) {
    /** The count of the new clips that give a point or a rally (not the fault clips, not the [updated] clips). */
    val rallyCount: Int get() = rows.count { it.pointId != null && !it.updated }
    val updatedCount: Int get() = rows.count { it.updated }
    val faultCount: Int get() = rows.count { it.faultPointId != null }
    val skippedCount: Int get() = rows.count { it.skipped != null }
}

/** The record of an import, in the `autodetect` folder of the project. */
data class ImportRecord(
    val created: String,
    val resultFile: String,
    val settings: DetectSettings,
    val rows: List<ImportRow>,
    /** True when player 1 of the detection is player 2 of the project. */
    val swapped: Boolean = false,
    /** The trim that limited the import, in ms, or null. */
    val rangeStartMs: Long? = null,
    val rangeEndMs: Long? = null,
    /**
     * The ids of the clips that were in the project before the import (G11), or null in an old record. The lab
     * (corrections.py) does not count them as clips that the user added for a missed point.
     */
    val existingPointIds: List<String>? = null,
    /**
     * A115: [swapped] for each look of the players ([DetectResult.looks]), from the answer of the user for that look.
     * Null in an old record and for a result with one look: then [swapped] is for all rallies.
     */
    val lookSwaps: List<Boolean>? = null,
    /**
     * A197 item 32: the removed rows of the result ([DetectResult.removedRows]) that the import recorded as declined
     * clips. [ImportRow.rally] is the index in [DetectResult.removedRows].
     */
    val removed: List<ImportRow> = emptyList(),
    /**
     * The rule of the gap items ([GapItems.RULE]) when this import made them, or null in an old record. With it, the
     * review shows the gap items of the run in the place of the gap rows that it computes from the points of now.
     */
    val gapRule: String? = null,
) {
    /** True when player 1 of the detection is player 2 of the project in [rally]. */
    fun swappedOf(rally: DetectedRally): Boolean = DetectImport.swappedOf(rally, swapped, lookSwaps)
}

/**
 * The detected rally of a clip of the project. [swapped] is true when player 1 of the detection is player 2 of the
 * project. [resultFile] and [importFile] are the names of the result and of the import record of the clip (G11).
 * [level] is the level of the run of the result (A159): the review window shows the shots only for [DetectLevel.ADVANCED].
 * [rallyIndex] is the row of [rally] in "rallies" of the result (null: a row of another list), and [padBeforeMs] and
 * [padAfterMs] are the clip times of the import: with them the review knows if the user moved a bound ([movedBounds]).
 */
data class PointDetection(
    val rally: DetectedRally,
    val swapped: Boolean,
    val resultFile: String? = null,
    val importFile: String? = null,
    val level: DetectLevel = DetectLevel.MEDIUM,
    val rallyIndex: Int? = null,
    val padBeforeMs: Long = 0L,
    val padAfterMs: Long = 0L,
) {
    /**
     * True when the bounds [startMs] to [endMs] of the point are not the bounds of the import (the rally and the clip
     * times, to [BOUNDS_SAME_MS]): the user moved a bound. The same bounds keep the saved outcome of the result.
     */
    fun movedBounds(startMs: Long, endMs: Long): Boolean {
        // The import starts an Advanced clip at its first hit ([DetectImport.clipStartMs]); a project of before has the start
        val starts = listOf(Math.round(rally.start * 1000), DetectImport.clipStartMs(rally, advanced = true))
        return starts.none { kotlin.math.abs(startMs - (it - padBeforeMs)) <= BOUNDS_SAME_MS } ||
            kotlin.math.abs(endMs - (Math.round(rally.end * 1000) + padAfterMs)) > BOUNDS_SAME_MS
    }

    companion object {
        /** The import rounds a bound to 10 ms. */
        const val BOUNDS_SAME_MS = 10L
    }
}

/** Step 4 (auto-detect): the [mark] and the winner ([outcome]) of a point that the user made from a possible point. */
data class AcceptedValues(val mark: AutoMarkV1, val outcome: Outcome)

/** Changes the result of a detection run into clips of the project. */
object DetectImport {
    /** The folder of the project that keeps the result files and the import records. */
    const val FOLDER = "autodetect"

    /** The shortest clip that the Points tab accepts. */
    private const val MIN_CLIP_MS = 200

    /**
     * The problem that stops the import of [result] into the project with the video [video], or null (G14): a result
     * of a newer lab script, or of another video. A result with [DetectResult.videoId] must have the identity of
     * [video]; an old result with no identity must have the file name of [video].
     */
    fun check(result: DetectResult, video: File?): ImportProblem? {
        if (result.version > DetectResult.CONTRACT_VERSION) {
            return ImportProblem.NewerVersion(result.version, DetectResult.CONTRACT_VERSION)
        }
        if (video == null) return null
        val other = when (val id = result.videoId) {
            null -> result.video.isNotBlank() && File(result.video).name != video.name
            else -> runCatching { VideoIdentity.of(video) }.getOrNull()?.let { it != id } ?: false
        }
        return if (other) ImportProblem.OtherVideo(File(result.video).name) else null
    }

    /**
     * A197 item 29: [check] for the video of a run: one file as [check], or the files of a match of several files. A
     * result of several files must have the identity of the same files in the same order ([DetectVideo.identity]).
     */
    fun checkVideo(result: DetectResult, video: DetectVideo?): ImportProblem? {
        if (video == null || !video.isJoined) return check(result, video?.single)
        check(result, null)?.let { return it }
        val id = runCatching { video.identity() }.getOrNull() ?: return null
        return if (result.videoId != id) ImportProblem.OtherVideo(File(result.video).name) else null
    }

    /**
     * A197 item 29: a point never spans two files of a match of several files. Each rally that crosses the start of a
     * file of [parts] is cut there; a piece shorter than [MIN_PIECE_S] goes. No parts: no change. The runner cuts its
     * rows already; this is the same rule for any result.
     */
    fun splitAtParts(rallies: List<DetectedRally>, parts: List<ResultPart>): List<DetectedRally> {
        if (parts.size < 2) return rallies
        val cuts = parts.drop(1).map { it.offsetMs / 1000.0 }
        return rallies.flatMap { rally ->
            val inside = cuts.filter { it > rally.start && it < rally.end }
            if (inside.isEmpty()) return@flatMap listOf(rally)
            val bounds = listOf(rally.start) + inside + rally.end
            bounds.zipWithNext().filter { (a, b) -> b - a >= MIN_PIECE_S }.map { (a, b) -> rally.copy(start = a, end = b) }
        }
    }

    /** A197 item 29: the timeline ms [startMs, endMs) of the file of [parts] that has [timeMs]; the full time with no parts. */
    internal fun partBounds(parts: List<ResultPart>, timeMs: Long): Pair<Long, Long> {
        if (parts.size < 2) return 0L to Long.MAX_VALUE
        val part = parts.lastOrNull { it.offsetMs <= timeMs } ?: parts.first()
        return part.offsetMs to part.offsetMs + part.durationMs
    }

    /** A197 item 29: a piece of a rally cut at a file boundary that is shorter than this (seconds) goes. */
    const val MIN_PIECE_S = 1.0

    /** The kind of the detection data of a fault clip ([faultDetection]). */
    const val FAULT_KIND = "fault"

    /** A fault clip starts this long before the serve and ends this long after it. */
    private const val FAULT_BEFORE_MS = 1_000
    private const val FAULT_AFTER_MS = 2_500

    /**
     * The clips for [result]. [existing] are the clips of the project: a rally at the time of one of them is skipped,
     * so a second import adds nothing twice. A fault candidate gives a clip when [DetectSettings.faults] is on for the
     * scoring mode (A84): in [advanced] mode a serve fault clip (ending [Ending.SERVE_FAULT]), in basic mode a clip with
     * no winner and no ending. Two detected rallies never overlap: the padding of [settings] stops at the middle of the
     * gap between them.
     * With [swapped], player 1 of the detection is player 2 of the project. [lookSwaps] (A115) has it for each look
     * of the players ([DetectedRally.look]); a rally with no look, or a look with no answer, uses [swapped]. A rally that
     * is not fully inside [rangeMs] (the trim of the video) is skipped.
     * A159 (the levels): a clip in [upgradable] (a clip of an earlier rallies-only import that the user did not
     * change, see [upgradableClips]) is not skipped: a rally that overlaps it by half of the shorter span or more
     * fills it with its winner, server and near player, and can add its fault clip before it. The limits of the clip
     * stay. The filled clips are in [ImportPlan.updated].
     */
    fun plan(
        result: DetectResult,
        existing: List<PointV1>,
        advanced: Boolean,
        settings: DetectSettings,
        newId: () -> String = EdlIO::generateId,
        swapped: Boolean = false,
        rangeMs: LongRange? = null,
        lookSwaps: List<Boolean>? = null,
        upgradable: Set<String> = emptySet(),
        declined: List<DeclinedPoint> = emptyList(),
    ): ImportPlan {
        val s = settings.normalized()
        val videoEndMs = if (result.videoSeconds > 0) result.videoSeconds * 1000L else Long.MAX_VALUE
        val order = importRallies(result).withIndex().sortedBy { it.value.start }
        // The manager (2026-12-30): a point of an Advanced result contains its first hit ([clipStartMs])
        val advancedResult = levelOf(result) == DetectLevel.ADVANCED
        val rawStart = order.map { clipStartMs(it.value, advancedResult, rangeMs?.first) }
        val rawEnd = order.map { (it.value.end * 1000).roundToLong() }
        val points = ArrayList<PointV1>()
        val updated = ArrayList<PointV1>()
        val outcomes = LinkedHashMap<String, Outcome>()
        val details = LinkedHashMap<String, PointDetailV1>()
        val rows = ArrayList<ImportRow>()
        val servers = LinkedHashMap<String, Int>()
        val open = existing.filter { it.id in upgradable && it.auto != null }.toMutableList()
        var lastEnd = 0

        fun free(start: Int, end: Int) = existing.none { start < it.endMs && it.startMs < end }

        /** The clip of [open] that the span overlaps by half of the shorter span or more (the most overlap), or null. */
        fun openClip(start: Long, end: Long): PointV1? = open.map { clip ->
            val overlap = minOf(end, clip.endMs.toLong()) - maxOf(start, clip.startMs.toLong())
            val shorter = minOf(end - start, (clip.endMs - clip.startMs).toLong())
            clip to if (shorter > 0 && overlap * 2 >= shorter) overlap else 0L
        }.filter { it.second > 0 }.maxByOrNull { it.second }?.first

        order.forEachIndexed { k, (index, rally) ->
            val swap = swappedOf(rally, swapped, lookSwaps)
            // The limits of this rally: the middle of the gap to its neighbors.
            // A197 item 29: the padding stays in the file of the rally (a point never spans two files)
            val (partStart, partEnd) = partBounds(result.parts, rawStart[k])
            val lower = maxOf(partStart, if (k == 0) 0L else maxOf(0L, (minOf(rawEnd[k - 1], rawStart[k]) + rawStart[k]) / 2))
            val upper = minOf(partEnd, if (k == order.lastIndex) videoEndMs else maxOf(rawEnd[k], (rawEnd[k] + maxOf(rawEnd[k], rawStart[k + 1])) / 2))
            // The 10 ms grid must not move a point out of its file (a file starts at any ms): one step back in.
            val start = Timecode.roundTo10ms((rawStart[k] - s.padBeforeMs).coerceIn(lower, maxOf(lower, rawEnd[k])))
                .let { if (it < partStart) it + 10 else it }
            val end = Timecode.roundTo10ms((rawEnd[k] + s.padAfterMs).coerceIn(rawStart[k], minOf(upper, videoEndMs)))
                .let { if (it > partEnd) it - 10 else it }
            val fill = if (rangeMs != null && (rawStart[k] < rangeMs.first || rawEnd[k] > rangeMs.last)) null else openClip(rawStart[k], rawEnd[k])
            val from = fill?.startMs ?: maxOf(start, lastEnd)

            /** A149: the basic (simple) mode has no serve fault clips. The fault clip ends at [from] at the latest. */
            fun faultClip(): String? = rally.fault?.takeIf { advanced && s.advancedFaults }?.let { fault ->
                val t = (fault.t * 1000).roundToLong()
                val fs = maxOf(Timecode.roundTo10ms(maxOf(0L, t - FAULT_BEFORE_MS)), lastEnd)
                val fe = minOf(Timecode.roundTo10ms(t + FAULT_AFTER_MS), from)
                if (fe - fs < MIN_CLIP_MS || !free(fs, fe)) return@let null
                val id = newId()
                points += PointV1(id = id, startMs = fs, endMs = fe, auto = AutoMarkV1(AutoKind.FAULT, nearPlayer = nearPlayer(rally, swap)))
                outcomes[id] = Outcome.NONE
                if (advanced) details[id] = PointDetailV1(ending = Ending.SERVE_FAULT)
                id
            }

            val percent = rally.confidence?.let { (it * 100).roundToInt().coerceIn(50, 100) }
            val winner = when (rally.winner.takeIf { s.addWinners && percent != null && percent >= DetectSettings.MIN_WINNER_PERCENT }) {
                "P1" -> if (swap) Outcome.P2 else Outcome.P1
                "P2" -> if (swap) Outcome.P1 else Outcome.P2
                else -> Outcome.NONE
            }
            when {
                rangeMs != null && (rawStart[k] < rangeMs.first || rawEnd[k] > rangeMs.last) ->
                    rows += ImportRow(index, skipped = SkipReason.OUTSIDE_TRIM)
                fill != null -> {
                    open.remove(fill)
                    val faultId = faultClip()
                    val mark = fill.auto!!.copy(winnerPercent = percent.takeIf { winner != Outcome.NONE }, nearPlayer = nearPlayer(rally, swap))
                    updated += fill.copy(auto = mark)
                    // A197 window check: no outcome for a clip with no winner (outcomeOf gives NONE). Thus the score
                    // keeps "not set" apart from the "No point" of the user, which the release review needs to know
                    // the games (the serve check of item 32 counted the clips of the run as decided).
                    if (winner != Outcome.NONE) outcomes[fill.id] = winner
                    serverPlayer(rally, swap)?.let { servers[fill.id] = it }
                    rows += ImportRow(index, pointId = fill.id, faultPointId = faultId, updated = true)
                    lastEnd = maxOf(lastEnd, fill.endMs)
                }
                end - from < MIN_CLIP_MS -> rows += ImportRow(index, skipped = SkipReason.TOO_SHORT)
                !free(from, end) -> rows += ImportRow(index, skipped = SkipReason.OVERLAP)
                else -> {
                    val faultId = faultClip()
                    val id = newId()
                    val kind = if (rally.kind == "short") AutoKind.SHORT else AutoKind.RALLY
                    points += PointV1(
                        id = id, startMs = from, endMs = end,
                        auto = AutoMarkV1(kind, percent.takeIf { winner != Outcome.NONE }, nearPlayer = nearPlayer(rally, swap)),
                    )
                    if (winner != Outcome.NONE) outcomes[id] = winner
                    serverPlayer(rally, swap)?.let { servers[id] = it }
                    rows += ImportRow(index, pointId = id, faultPointId = faultId)
                    lastEnd = end
                }
            }
        }
        val (removed, removedRows) = removedClips(result, existing + points, declined.filterNot { it.gapItem || it.candidate }, s, rangeMs, videoEndMs, newId)
        val rallies = rawStart.indices.map { rawStart[it]..rawEnd[it] }
        val gaps = if (GapItems.enabled) gapItems(result, rallies, declined, rangeMs, videoEndMs, newId) else emptyList()
        return ImportPlan(points, outcomes, details, rows.sortedBy { it.rally }, servers, updated, removed, removedRows, gaps)
    }

    /**
     * The gap items ([GapItems]) of the rows [rallies] of [result] (ms, the rows of the run before the user deletes
     * one). The spans are the files of the run (one span: the video), cut to [rangeMs]. An item at a gap item of
     * [declined] (a second import) gives no record, so the state of the user stays.
     */
    private fun gapItems(
        result: DetectResult,
        rallies: List<LongRange>,
        declined: List<DeclinedPoint>,
        rangeMs: LongRange?,
        videoEndMs: Long,
        newId: () -> String,
    ): List<DeclinedPoint> {
        val end = if (videoEndMs != Long.MAX_VALUE) videoEndMs else rallies.maxOfOrNull { it.last } ?: 0L
        val files = if (result.parts.size >= 2) result.parts.map { it.offsetMs..it.offsetMs + it.durationMs } else listOf(0L..end)
        val spans = files.mapNotNull { file ->
            val start = maxOf(file.first, rangeMs?.first ?: file.first)
            val stop = minOf(file.last, rangeMs?.last ?: file.last)
            if (stop > start) start..stop else null
        }
        val old = declined.filter { it.gapItem }
        return GapItems.items(rallies, spans)
            .filter { gap -> old.none { gap.first < it.pointEndMs && it.pointStartMs < gap.last } }
            .map { gap ->
                DeclinedPoint(
                    pointId = newId(), pointStartMs = gap.first.toInt(), pointEndMs = gap.last.toInt(),
                    reason = DeclinedPoint.REASON_GAP, removedBy = DeclinedPoint.REMOVED_BY_RULE,
                )
            }
    }

    /** The newest import record of the project in [projectDir] and its result, or null. */
    fun newestRun(projectDir: File): Pair<ImportRecord, DetectResult>? = runCatching {
        val folder = File(projectDir, FOLDER)
        val file = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name } ?: return null
        val record = DetectJson.mapper.readValue(file, ImportRecord::class.java)
        record to DetectResult.read(File(folder, record.resultFile))
    }.getOrNull()

    /** True when an import of the project in [projectDir] made the gap items of its run ([ImportRecord.gapRule]). */
    fun hasGapItems(projectDir: File): Boolean = runCatching {
        File(projectDir, FOLDER).listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.any { DetectJson.mapper.readValue(it, ImportRecord::class.java).gapRule != null } == true
    }.getOrDefault(false)

    /**
     * A197 item 32: the clips of the rows that a rule of the run removed ([DetectResult.removedRows]), as declined clips
     * ([DeclinedPoint.REMOVED_BY_RULE]). Each gets the clip times of the settings, between the clips of [clips] and in
     * its file. A row outside [rangeMs], a row with no room, or a row at a declined clip of [declined] (a second
     * import) gives no clip.
     */
    private fun removedClips(
        result: DetectResult,
        clips: List<PointV1>,
        declined: List<DeclinedPoint>,
        s: DetectSettings,
        rangeMs: LongRange?,
        videoEndMs: Long,
        newId: () -> String,
    ): Pair<List<DeclinedPoint>, List<ImportRow>> {
        val taken = clips.map { it.startMs.toLong() to it.endMs.toLong() }.toMutableList()
        val removed = ArrayList<DeclinedPoint>()
        val rows = ArrayList<ImportRow>()
        result.removedRows.forEachIndexed { index, row ->
            val rawStart = (row.start * 1000).roundToLong()
            val rawEnd = (row.end * 1000).roundToLong()
            if (rangeMs != null && (rawStart < rangeMs.first || rawEnd > rangeMs.last)) return@forEachIndexed
            if (declined.any { rawStart < it.pointEndMs && it.pointStartMs < rawEnd }) return@forEachIndexed
            val (partStart, partEnd) = partBounds(result.parts, rawStart)
            val lower = maxOf(partStart, taken.filter { it.second <= rawStart }.maxOfOrNull { it.second } ?: 0L)
            val upper = minOf(partEnd, videoEndMs, taken.filter { it.first >= rawEnd }.minOfOrNull { it.first } ?: Long.MAX_VALUE)
            val start = Timecode.roundTo10ms((rawStart - s.padBeforeMs).coerceIn(lower, maxOf(lower, rawEnd)))
                .let { if (it < lower) it + 10 else it }
            val end = Timecode.roundTo10ms((rawEnd + s.padAfterMs).coerceIn(rawStart, maxOf(rawStart, upper)))
                .let { if (it > upper) it - 10 else it }
            if (end - start < MIN_CLIP_MS || taken.any { start < it.second && it.first < end }) return@forEachIndexed
            val id = newId()
            taken.add(start.toLong() to end.toLong())
            removed += DeclinedPoint(
                pointId = id, pointStartMs = start.toInt(), pointEndMs = end.toInt(), kind = AutoKind.RALLY.name,
                rallyStart = row.start, rallyEnd = row.end, rallyProb = row.prob,
                reason = row.reason ?: DeclinedPoint.REASON_FAULT, removedBy = DeclinedPoint.REMOVED_BY_RULE,
            )
            rows += ImportRow(index, pointId = id)
        }
        return removed to rows
    }

    /**
     * A159: the clips of [points] that an import of a result with more data can fill: a rally or short-point clip of
     * an earlier import whose rally has no winner, server or player data (a rallies-only run, [detections] from
     * [detectionsOfRecords]), that the user did not review ([AutoMarkV1.checked]) and that has no outcome in [score].
     */
    fun upgradableClips(points: List<PointV1>, score: ScoreV1, detections: Map<String, PointDetection>): Set<String> =
        points.filter { point ->
            val auto = point.auto
            val rally = detections[point.id]?.rally
            auto != null && auto.kind != AutoKind.FAULT && !auto.checked && score.outcomeOf(point.id) == Outcome.NONE &&
                rally != null && rally.winner == null && rally.server == null &&
                // A197 item 32: a Rough row has the server end, but no winner and no near player
                (rally.serverNear == null || detections[point.id]?.level == DetectLevel.BASIC) &&
                rally.p1Near == null && rally.chain == null
        }.map { it.id }.toSet()

    /**
     * The server marks that the import writes (A60 step 2): one mark, on the first clip with a detected server. The
     * score then gives a server to each clip, with the change of the server at each game end. The mark has the player
     * for which the most clips of [detected] get the detected server, so one wrong detected server does not give a
     * wrong mark. With no detected server, or when [score] has a server mark on one of [points] already, no mark.
     */
    fun serverMarks(points: List<PointV1>, score: ScoreV1, detected: Map<String, Int>): Map<String, Outcome> {
        if (score.serverMarks.keys.any { id -> points.any { it.id == id } }) return emptyMap()
        val first = points.firstOrNull { it.id in detected } ?: return emptyMap()
        val rules = score.rules.normalized()
        val choices = listOf(Outcome.P1, Outcome.P2).map { server ->
            val marks = score.serverMarks + (first.id to server)
            val servers = ScoringEngine.timeline(points, score.outcomes, rules, score.manualMarks(), marks).serverOfPoint
            val agree = points.indices.count { index -> detected[points[index].id]?.let { it == servers.getOrNull(index) } == true }
            server to agree
        }
        // On a tie, the detected server of the first clip.
        val firstServer = if (detected[first.id] == 1) Outcome.P1 else Outcome.P2
        val best = choices.maxWith(compareBy<Pair<Outcome, Int>> { it.second }.thenBy { if (it.first == firstServer) 1 else 0 })
        return mapOf(first.id to best.first)
    }

    /**
     * The player of the project (1 or 2) that serves in [rally]: from the server at the near end and the player at
     * the near end, or else from the detected server. Null when the detection does not know the server.
     */
    fun serverPlayer(rally: DetectedRally, swapped: Boolean): Int? =
        rally.serverNear?.let { serverNear -> nearPlayer(rally, swapped)?.let { near -> if (serverNear) near else 3 - near } }
            ?: when (rally.server) {
                "P1" -> if (swapped) 2 else 1
                "P2" -> if (swapped) 1 else 2
                else -> null
            }

    /**
     * Adds the clips of [resultFile] to the project in [projectDir], and writes the record of the import. The caller
     * must write its pending changes of the project before this call, and read the project again after it.
     */
    fun apply(
        projectDir: File,
        resultFile: File,
        settings: DetectSettings,
        swapped: Boolean = false,
        rangeMs: LongRange? = null,
        lookSwaps: List<Boolean>? = null,
    ): ImportPlan {
        val result = DetectResult.read(resultFile)
        val dir = projectDir.absolutePath
        val edl = EdlIO.readForProjectDir(dir)
        val score = ScoreIO.readForProjectDir(dir)
        val upgradable = upgradableClips(edl.points, score, detectionsOfRecords(projectDir))
        val plan = plan(
            result, edl.points, score.isAdvanced, settings, swapped = swapped, rangeMs = rangeMs, lookSwaps = lookSwaps,
            upgradable = upgradable, declined = DetectDeclined.read(projectDir),
        )
        if (plan.points.isEmpty() && plan.updated.isEmpty() && plan.removed.isEmpty() && plan.gapItems.isEmpty()) return plan
        val filled = plan.updated.associateBy { it.id }
        val points = (edl.points.map { filled[it.id] ?: it } + plan.points).sortedWith(compareBy({ it.startMs }, { it.endMs }))
        EdlIO.writeForProjectDir(dir, edl.copy(points = points))
        val scored = score.copy(outcomes = score.outcomes + plan.outcomes, details = score.details + plan.details)
        val updated = scored.copy(serverMarks = scored.serverMarks + serverMarks(points, scored, plan.detectedServers))
        ScoreIO.writeForProjectDir(dir, PointDetails.resolve(points, updated))
        val stamp = LocalDateTime.now().format(STAMP)
        val record = ImportRecord(
            stamp, resultFile.name, settings.normalized(), plan.rows, swapped, rangeMs?.first, rangeMs?.last,
            existingPointIds = edl.points.map { it.id }, lookSwaps = lookSwaps, removed = plan.removedRows,
            gapRule = GapItems.RULE.takeIf { GapItems.enabled },
        )
        val folder = File(projectDir, FOLDER).apply { mkdirs() }
        val recordName = "import-$stamp.json"
        JsonFileIO.writeAtomically(DetectJson.mapper, File(folder, recordName).absolutePath, record)
        if (plan.removed.isNotEmpty() || plan.gapItems.isNotEmpty()) {
            DetectDeclined.addAll(projectDir, (plan.removed + plan.gapItems).map { it.copy(resultFile = resultFile.name, importFile = recordName) })
        }
        return plan
    }

    /**
     * The rallies of [result] as the import and the review use them. A Basic result gives only the limits of each
     * rally (A159): also a Precise one, which has the ball stages and the winner step (the user, 2026-12-10, "Basic has
     * 2 modes"). So its clips get no winner, server or fault clip, a later Medium import can fill them
     * ([upgradableClips]), and the review shows no shots.
     */
    fun importRallies(result: DetectResult, paid: Boolean = Edition.isPaid): List<DetectedRally> =
        if (levelOf(result, paid) != DetectLevel.BASIC) result.rallies
        else splitAtParts(
            // A197 item 32: the Rough runner gives the server end and the serve side of each row
            result.rallies.map {
                DetectedRally(
                    start = it.start, end = it.end, kind = it.kind, prob = it.prob, pNotPoint = it.pNotPoint,
                    serverNear = it.serverNear, serveSide = it.serveSide, serveSure = it.serveSure,
                )
            },
            result.parts,
        )

    /**
     * The level of [result] for the import and the review. Step 4 (auto-detect, decision 2 of the plan): the free app
     * reads an Advanced result as a Basic one. It keeps the file and the data: it does not change or delete them.
     */
    /** The first hit of an Advanced rally is at most this long before its start, else the start stays. */
    const val FIRST_HIT_MAX_MS = 1_000L

    /**
     * The start of the clip of [rally] before the padding, in ms (the manager, 2026-12-30): the start of the rally, or,
     * for a rally of an [advanced] result, the hit of the first shot of its chain when that hit is before the start, but
     * at most [FIRST_HIT_MAX_MS] before it (the serve is often up to 1 s before the start of the clip). Not before
     * [rangeStartMs] (the match range).
     */
    fun clipStartMs(rally: DetectedRally, advanced: Boolean, rangeStartMs: Long? = null): Long {
        val start = (rally.start * 1000).roundToLong()
        if (!advanced) return start
        val hit = rally.chain?.shots?.firstOrNull()?.t?.let { (it * 1000).roundToLong() } ?: return start
        if (hit >= start || hit < start - FIRST_HIT_MAX_MS) return start
        return maxOf(hit, rangeStartMs ?: hit, 0L)
    }

    fun levelOf(result: DetectResult, paid: Boolean = Edition.isPaid): DetectLevel =
        DetectLevel.ofResult(result.settings).let { if (it == DetectLevel.ADVANCED && !paid) DetectLevel.BASIC else it }

    /** The time limit for a match of a possible point by its start, for a record with no [DeclinedPoint.candidateId]. */
    private const val POSSIBLE_START_S = 0.05

    /**
     * Step 4 (auto-detect): the Advanced values of the possible point [record] in [result], or null (a Basic result, the
     * free app, or no such possible point). The id ([DeclinedPoint.candidateId], else [DeclinedPoint.pointId]) finds it;
     * a record of before with no id finds the possible point of the deep search with the same start (within 0.05 s).
     */
    fun possibleOf(result: DetectResult, record: DeclinedPoint, paid: Boolean = Edition.isPaid): DetectedRally? {
        if (levelOf(result, paid) != DetectLevel.ADVANCED || result.possible.isEmpty()) return null
        val id = record.candidateId ?: record.pointId
        result.possible.firstOrNull { it.id != null && it.id == id }?.let { return it }
        if (record.candidateId != null || record.source != DeclinedPoint.SOURCE_DEEP) return null
        val start = record.rallyStart ?: (record.pointStartMs / 1000.0)
        return result.possible.firstOrNull { it.id?.startsWith(DeepFinds.DEEP_ID) == true && kotlin.math.abs(it.start - start) <= POSSIBLE_START_S }
    }

    /**
     * Step 4 (auto-detect): the mark and the winner of a point that the user made from the possible point [rally] (its
     * Advanced values), with the rules of [plan]: the winner only with [DetectSettings.addWinners] and enough
     * confidence; [swapped] as in [plan]. The mark is checked: the user accepted it.
     */
    fun acceptValues(rally: DetectedRally, swapped: Boolean, settings: DetectSettings): AcceptedValues {
        val s = settings.normalized()
        val percent = rally.confidence?.let { (it * 100).roundToInt().coerceIn(50, 100) }
        val winner = when (rally.winner.takeIf { s.addWinners && percent != null && percent >= DetectSettings.MIN_WINNER_PERCENT }) {
            "P1" -> if (swapped) Outcome.P2 else Outcome.P1
            "P2" -> if (swapped) Outcome.P1 else Outcome.P2
            else -> Outcome.NONE
        }
        val kind = if (rally.kind == "short") AutoKind.SHORT else AutoKind.RALLY
        return AcceptedValues(AutoMarkV1(kind, percent.takeIf { winner != Outcome.NONE }, nearPlayer = nearPlayer(rally, swapped), checked = true), winner)
    }

    /**
     * Step 4 (auto-detect, the manager 2026-12-30): true when player 1 of the detection is player 2 of the project in
     * the possible point [possible] of [result], from the answers of the import [record]. A possible point with a look
     * uses the answer of that look. With no look, it uses the look of the nearest clip before it; with no clip before
     * it, the first answer ([ImportRecord.swapped]).
     */
    fun possibleSwapped(result: DetectResult, record: ImportRecord, possible: DetectedRally): Boolean {
        if (possible.look != null) return record.swappedOf(possible)
        val before = result.rallies.filter { it.start <= possible.start }.maxByOrNull { it.start }
        return before?.let(record::swappedOf) ?: record.swapped
    }

    /** True when player 1 of the detection is player 2 of the project in [rally]: the swap of its look, else [swapped]. */
    fun swappedOf(rally: DetectedRally, swapped: Boolean, lookSwaps: List<Boolean>?): Boolean =
        rally.look?.let { lookSwaps?.getOrNull(it) } ?: swapped

    /** The player of the project (1 or 2) at the near end in [rally], or null when the detection does not know it. */
    fun nearPlayer(rally: DetectedRally, swapped: Boolean): Int? = rally.p1Near?.let { p1Near -> if (p1Near != swapped) 1 else 2 }

    /**
     * The detection data of the fault clip before [rally]: the server and the ends of the rally, and the shots of the
     * fault candidate. Its kind is [FAULT_KIND]. It has no winner. Null when the rally has no fault candidate.
     */
    fun faultDetection(rally: DetectedRally): DetectedRally? = rally.fault?.let { fault ->
        DetectedRally(
            start = fault.t - FAULT_BEFORE_MS / 1000.0, end = fault.t + FAULT_AFTER_MS / 1000.0, kind = FAULT_KIND,
            server = rally.server, serverNear = rally.serverNear, serveSpeedKmh = fault.speed, p1Near = rally.p1Near,
            chain = fault.chain,
        )
    }

    /**
     * The warnings of the result of the newest import of the project, for example "no court found". Empty when the
     * project has no import or the files do not open.
     */
    fun latestImportWarnings(projectDir: File): List<String> {
        val folder = File(projectDir, DetectImport.FOLDER)
        val newest = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name } ?: return emptyList()
        return runCatching {
            val record = DetectJson.mapper.readValue(newest, ImportRecord::class.java)
            DetectResult.read(File(folder, record.resultFile)).warnings
        }.getOrDefault(emptyList())
    }

    /**
     * The detected rally for each clip of the imports of the project, from the import records and their result files.
     * [paid]: the edition that reads the results ([levelOf]); the review gives its own value.
     */
    fun detectionsOfRecords(projectDir: File, paid: Boolean = Edition.isPaid): Map<String, PointDetection> {
        val folder = File(projectDir, FOLDER)
        val records = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") } ?: return emptyMap()
        val found = HashMap<String, PointDetection>()
        records.sortedBy { it.name }.forEach { file ->
            runCatching {
                val record = DetectJson.mapper.readValue(file, ImportRecord::class.java)
                val result = DetectResult.read(File(folder, record.resultFile))
                val level = levelOf(result, paid)
                val rallies = importRallies(result, paid)
                record.rows.forEach { row ->
                    val id = row.pointId ?: return@forEach
                    val rally = rallies.getOrNull(row.rally) ?: return@forEach
                    found[id] = PointDetection(
                        rally, record.swappedOf(rally), record.resultFile, file.name, level,
                        rallyIndex = row.rally.takeIf { level == DetectLevel.ADVANCED },
                        padBeforeMs = record.settings.padBeforeMs.toLong(), padAfterMs = record.settings.padAfterMs.toLong(),
                    )
                    row.faultPointId?.let { faultId ->
                        faultDetection(rally)?.let { found[faultId] = PointDetection(it, record.swappedOf(rally), record.resultFile, file.name, level) }
                    }
                }
                // A197 item 32: a removed row that the user brought back
                record.removed.forEach { row ->
                    val id = row.pointId ?: return@forEach
                    val removed = result.removedRows.getOrNull(row.rally) ?: return@forEach
                    val rally = DetectedRally(start = removed.start, end = removed.end, prob = removed.prob)
                    found[id] = PointDetection(rally, record.swapped, record.resultFile, file.name, level)
                }
            }
        }
        val newest = runCatching { newestRun(projectDir) }.getOrNull()
        found.putAll(deepDetections(DetectDeclined.read(projectDir), newest?.second, newest?.first, paid))
        return found
    }

    /**
     * B-83: the detected rows of the points that the user made from sure finds of the deep search ([DeclinedPoint.deepDetection]),
     * by point id. The serve check of the review uses their server end and serve side as those of a row.
     */
    fun deepDetections(
        records: List<DeclinedPoint>,
        result: DetectResult? = null,
        record: ImportRecord? = null,
        paid: Boolean = Edition.isPaid,
    ): Map<String, PointDetection> =
        records.mapNotNull { r ->
            // Step 4 (auto-detect): an accepted possible point of an Advanced result has its Advanced values, and the
            // answer of the player question of its look ([possibleSwapped]) of the import [record] of [result]
            val advanced = result?.takeIf { r.candidate && r.addedId != null }?.let { possibleOf(it, r, paid) }
            if (advanced != null) {
                val swapped = record?.let { possibleSwapped(result, it, advanced) } ?: false
                return@mapNotNull r.addedId!! to PointDetection(advanced, swapped = swapped, level = DetectLevel.ADVANCED)
            }
            r.deepDetection()?.let { rally -> r.addedId!! to PointDetection(rally, swapped = false, level = DetectLevel.BASIC) }
        }.toMap()

    /** The newest result file of the project, or null when the project has none. */
    fun latestResult(projectDir: File): File? =
        File(projectDir, FOLDER).listFiles { f -> f.isFile && f.name.startsWith("result-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name }

    internal val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
}
