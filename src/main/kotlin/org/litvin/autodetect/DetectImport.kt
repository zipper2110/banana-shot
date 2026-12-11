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
import org.litvin.shared.util.Timecode
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlin.math.roundToLong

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
) {
    /** True when player 1 of the detection is player 2 of the project in [rally]. */
    fun swappedOf(rally: DetectedRally): Boolean = DetectImport.swappedOf(rally, swapped, lookSwaps)
}

/**
 * The detected rally of a clip of the project. [swapped] is true when player 1 of the detection is player 2 of the
 * project. [resultFile] and [importFile] are the names of the result and of the import record of the clip (G11).
 * [level] is the level of the run of the result (A159): the review window shows the shots only for [DetectLevel.ADVANCED].
 */
data class PointDetection(
    val rally: DetectedRally,
    val swapped: Boolean,
    val resultFile: String? = null,
    val importFile: String? = null,
    val level: DetectLevel = DetectLevel.MEDIUM,
)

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
    fun check(result: DetectResult, video: File?): String? {
        if (result.version > DetectResult.CONTRACT_VERSION) {
            return "The result file has version ${result.version}. This app reads version ${DetectResult.CONTRACT_VERSION} or lower: update the app."
        }
        if (video == null) return null
        val other = when (val id = result.videoId) {
            null -> result.video.isNotBlank() && File(result.video).name != video.name
            else -> runCatching { VideoIdentity.of(video) }.getOrNull()?.let { it != id } ?: false
        }
        return if (other) "The result is for another video (${File(result.video).name}). Start a new detection for this video." else null
    }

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
    ): ImportPlan {
        val s = settings.normalized()
        val videoEndMs = if (result.videoSeconds > 0) result.videoSeconds * 1000L else Long.MAX_VALUE
        val order = importRallies(result).withIndex().sortedBy { it.value.start }
        val rawStart = order.map { (it.value.start * 1000).roundToLong() }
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
            val lower = if (k == 0) 0L else maxOf(0L, (minOf(rawEnd[k - 1], rawStart[k]) + rawStart[k]) / 2)
            val upper = if (k == order.lastIndex) videoEndMs else maxOf(rawEnd[k], (rawEnd[k] + maxOf(rawEnd[k], rawStart[k + 1])) / 2)
            val start = Timecode.roundTo10ms((rawStart[k] - s.padBeforeMs).coerceIn(lower, maxOf(lower, rawEnd[k])))
            val end = Timecode.roundTo10ms((rawEnd[k] + s.padAfterMs).coerceIn(rawStart[k], minOf(upper, videoEndMs)))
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
                    outcomes[fill.id] = winner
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
                    outcomes[id] = winner
                    serverPlayer(rally, swap)?.let { servers[id] = it }
                    rows += ImportRow(index, pointId = id, faultPointId = faultId)
                    lastEnd = end
                }
            }
        }
        return ImportPlan(points, outcomes, details, rows.sortedBy { it.rally }, servers, updated)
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
                rally != null && rally.winner == null && rally.server == null && rally.serverNear == null &&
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
            upgradable = upgradable,
        )
        if (plan.points.isEmpty() && plan.updated.isEmpty()) return plan
        val filled = plan.updated.associateBy { it.id }
        val points = (edl.points.map { filled[it.id] ?: it } + plan.points).sortedWith(compareBy({ it.startMs }, { it.endMs }))
        EdlIO.writeForProjectDir(dir, edl.copy(points = points))
        val scored = score.copy(outcomes = score.outcomes + plan.outcomes, details = score.details + plan.details)
        val updated = scored.copy(serverMarks = scored.serverMarks + serverMarks(points, scored, plan.detectedServers))
        ScoreIO.writeForProjectDir(dir, PointDetails.resolve(points, updated))
        val stamp = LocalDateTime.now().format(STAMP)
        val record = ImportRecord(
            stamp, resultFile.name, settings.normalized(), plan.rows, swapped, rangeMs?.first, rangeMs?.last,
            existingPointIds = edl.points.map { it.id }, lookSwaps = lookSwaps,
        )
        val folder = File(projectDir, FOLDER).apply { mkdirs() }
        JsonFileIO.writeAtomically(DetectJson.mapper, File(folder, "import-$stamp.json").absolutePath, record)
        return plan
    }

    /**
     * The rallies of [result] as the import and the review use them. A Basic result gives only the limits of each
     * rally (A159): also a Precise one, which has the ball stages and the winner step (the user, 2026-12-10, "Basic has
     * 2 modes"). So its clips get no winner, server or fault clip, a later Medium import can fill them
     * ([upgradableClips]), and the review shows no shots.
     */
    fun importRallies(result: DetectResult): List<DetectedRally> =
        if (DetectLevel.ofResult(result.settings) != DetectLevel.BASIC) result.rallies
        else result.rallies.map { DetectedRally(start = it.start, end = it.end, kind = it.kind, prob = it.prob, pNotPoint = it.pNotPoint) }

    /**
     * The rally for the player question: the first rally inside [rangeMs] for which the detection knows the end of
     * its player 1 and has a picture with the two players. With no such picture in the result, it is the first rally
     * for which the detection knows the end. Null when the result has no winners, so the import needs no question.
     */
    fun questionRally(result: DetectResult, rangeMs: LongRange?): DetectedRally? {
        val known = importRallies(result).sortedBy { it.start }.filter { rally ->
            rally.p1Near != null && rally.kind == "rally" && (
                rangeMs == null ||
                    ((rally.start * 1000).roundToLong() >= rangeMs.first && (rally.end * 1000).roundToLong() <= rangeMs.last)
                )
        }
        return known.firstOrNull { it.view?.near?.size == 4 } ?: known.firstOrNull()
    }

    /**
     * A115: the player questions of [result]: one for each look of the players ([DetectResult.looks]), as pairs of the
     * look index and its question rally ([questionRally] among the rallies of that look). A result with fewer than two
     * looks gives one question with the look index null, as before A115. A look with no rally for a question is left
     * out: its rallies use the answer of the first question ([swappedOf]).
     */
    fun questionRallies(result: DetectResult, rangeMs: LongRange?): List<Pair<Int?, DetectedRally>> {
        if (result.looks.size < 2) return listOfNotNull(questionRally(result, rangeMs)?.let { null to it })
        return result.looks.indices.mapNotNull { look ->
            questionRally(result.copy(rallies = result.rallies.filter { it.look == look }), rangeMs)?.let { look to it }
        }
    }

    /**
     * The user (2026-12-11, place 2 of "Player 1 = near end"): true when the result has winners or servers but no
     * rally for a question with a picture ([questionRallies] is empty). The wizard then asks a plain question with no
     * picture: who is at the near end at the start of the match. Nothing is assumed without an answer.
     */
    fun needsPlainQuestion(result: DetectResult, rangeMs: LongRange?): Boolean =
        questionRallies(result, rangeMs).isEmpty() && importRallies(result).any { it.winner != null || it.server != null }

    /**
     * The answer of the plain question: [nearPlayer] (1 or 2) is the player of the project at the near end at the
     * start of the match. Player 1 of the detection is the player at the near end in the first rally, so the swap is
     * true when the project player at the near end is player 2.
     */
    fun plainSwapped(nearPlayer: Int): Boolean = nearPlayer == 2

    /**
     * The swaps of the looks from the answers of the player questions: [answers] has the look index (or null) and
     * [isSwapped] for each question. Null when no answer is for a look (one look). A look with no answer takes the swap
     * of the first answer.
     */
    fun lookSwaps(lookCount: Int, answers: List<Pair<Int?, Boolean>>): List<Boolean>? {
        val byLook = answers.mapNotNull { (look, swap) -> look?.let { it to swap } }.toMap()
        if (byLook.isEmpty()) return null
        val first = answers.first().second
        return List(lookCount) { byLook[it] ?: first }
    }

    /** True when player 1 of the detection is player 2 of the project in [rally]: the swap of its look, else [swapped]. */
    fun swappedOf(rally: DetectedRally, swapped: Boolean, lookSwaps: List<Boolean>?): Boolean =
        rally.look?.let { lookSwaps?.getOrNull(it) } ?: swapped

    /**
     * True when player 1 of the detection is player 2 of the project. [nearPlayer] (1 or 2) is the player of the
     * project at the near end in [rally].
     */
    fun isSwapped(rally: DetectedRally, nearPlayer: Int): Boolean = (rally.p1Near == true) != (nearPlayer == 1)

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
     * The player at the near end for each clip of the imports of the project, from the import records and their
     * result files. It is for the clips of an import before the mark had this value. It does not know a later
     * "Swap players".
     */
    fun nearPlayersOfRecords(projectDir: File): Map<String, Int> {
        val folder = File(projectDir, FOLDER)
        val records = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") } ?: return emptyMap()
        val near = HashMap<String, Int>()
        records.sortedBy { it.name }.forEach { file ->
            runCatching {
                val record = DetectJson.mapper.readValue(file, ImportRecord::class.java)
                val rallies = importRallies(DetectResult.read(File(folder, record.resultFile)))
                record.rows.forEach { row ->
                    val id = row.pointId ?: return@forEach
                    rallies.getOrNull(row.rally)?.let { nearPlayer(it, record.swappedOf(it)) }?.let { player ->
                        near[id] = player
                        row.faultPointId?.let { near[it] = player }    // the fault clip has the ends of its rally
                    }
                }
            }
        }
        return near
    }

    /** The detected rally for each clip of the imports of the project, from the import records and their result files. */
    fun detectionsOfRecords(projectDir: File): Map<String, PointDetection> {
        val folder = File(projectDir, FOLDER)
        val records = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") } ?: return emptyMap()
        val found = HashMap<String, PointDetection>()
        records.sortedBy { it.name }.forEach { file ->
            runCatching {
                val record = DetectJson.mapper.readValue(file, ImportRecord::class.java)
                val result = DetectResult.read(File(folder, record.resultFile))
                val level = DetectLevel.ofResult(result.settings)
                val rallies = importRallies(result)
                record.rows.forEach { row ->
                    val id = row.pointId ?: return@forEach
                    val rally = rallies.getOrNull(row.rally) ?: return@forEach
                    found[id] = PointDetection(rally, record.swappedOf(rally), record.resultFile, file.name, level)
                    row.faultPointId?.let { faultId ->
                        faultDetection(rally)?.let { found[faultId] = PointDetection(it, record.swappedOf(rally), record.resultFile, file.name, level) }
                    }
                }
            }
        }
        return found
    }

    /**
     * The warnings of the result of the newest import of the project, for example "no court found". Empty when the
     * project has no import or the files do not open.
     */
    fun latestImportWarnings(projectDir: File): List<String> {
        val folder = File(projectDir, FOLDER)
        val newest = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name } ?: return emptyList()
        return runCatching {
            val record = DetectJson.mapper.readValue(newest, ImportRecord::class.java)
            DetectResult.read(File(folder, record.resultFile)).warnings
        }.getOrDefault(emptyList())
    }

    /**
     * The overlay data of the result of the newest import of the project (G12: the overlay belongs to its result), or
     * of the newest result when the project has no import. Null when that run wrote no overlay: an overlay of another
     * run does not match the clips.
     */
    fun overlayOfResult(projectDir: File): File? = resultOfProject(projectDir)?.let(::overlayOf)

    /**
     * The overlay of the review (A61): [file] is the overlay data of [overlayOfResult]. When it is null, [missing] says
     * why, for the user: the run of the result wrote no overlay data, for example because it found no tennis court
     * (detect.py writes the overlay only after the ball stage). Null when the project has no detection result.
     */
    data class OverlayInfo(val file: File?, val missing: String?)

    fun overlayInfo(projectDir: File): OverlayInfo? {
        val result = resultOfProject(projectDir) ?: return null
        overlayOf(result)?.let { return OverlayInfo(it, null) }
        val read = runCatching { DetectResult.read(result) }.getOrNull()
        val run = read?.created?.take(10)?.let { "The detection run of $it" } ?: "The detection run"
        val why = if (read?.warnings.orEmpty().any { it.startsWith("No tennis court found") }) {
            "found no tennis court, so it wrote no overlay data"
        } else {
            "wrote no overlay data (a run with no ball stage, or a run of an older version)"
        }
        return OverlayInfo(null, "No overlay: $run $why. A new run can have it.")
    }

    /** The result of the newest import of the project, or the newest result when the project has no import. */
    private fun resultOfProject(projectDir: File): File? {
        val folder = File(projectDir, FOLDER)
        val record = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name }
            ?.let { runCatching { DetectJson.mapper.readValue(it, ImportRecord::class.java) }.getOrNull() }
        val name = record?.resultFile ?: latestResult(projectDir)?.name ?: return null
        return File(folder, name)
    }

    /** The overlay file that the run of [resultFile] wrote (the same time stamp), or null. */
    fun overlayOf(resultFile: File): File? =
        File(resultFile.parentFile, resultFile.name.replaceFirst("result-", "overlay-")).takeIf { it.isFile && it != resultFile }

    /** The newest result file of the project, or null when the project has none. */
    fun latestResult(projectDir: File): File? =
        File(projectDir, FOLDER).listFiles { f -> f.isFile && f.name.startsWith("result-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name }

    internal val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
}
