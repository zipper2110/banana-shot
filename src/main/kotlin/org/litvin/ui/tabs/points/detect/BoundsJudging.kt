package org.litvin.ui.tabs.points.detect

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.BoundsOutcomes
import org.litvin.autodetect.ClipJudge
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.PointDetection
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import java.io.File
import kotlin.math.roundToInt

/**
 * Step B (the user, 2026-12-30): "when I move the point boundaries, the shots outside the point should be not considered
 * for the point and should not influence the outcome". After a move of a bound of a point of an Advanced result, the
 * review judges the point again ([ClipJudge]) and the point gets the new outcome. The rules of the manager
 * (2026-12-30):
 * - The bounds of the import keep the outcome of the result: no new judge.
 * - The call never blocks the review; after two quick moves only the answer of the last one counts.
 * - While the new outcome is not there, the point shows its outcome with "counting again" ([pending]). After an error the
 *   old outcome stays, with the text that it is of the old bounds ([failed]).
 * - A new winner is never set in silence: the point is in [winnerChanged] (not sure, and no "accepted with its game")
 *   with the note "Winner changed after the new bounds" ([changedFrom]) until the user accepts it or selects a winner.
 *   The same winner gives no note. A winner that the user set or accepted stays.
 * - Ctrl+Z of the move ([Moved]) brings back the bounds, the old winner and the old outcome; an answer for other
 *   bounds than the bounds of now is thrown away. A move back to the bounds of the import does the same.
 * - The new outcome is saved in the project ([BoundsOutcomes]); the result file does not change.
 *
 * [judge] is null while the switch is off ([ON]): then nothing changes.
 */
internal class BoundsJudging(
    private val projectDir: File?,
    private val judge: ClipJudge?,
    private val host: ReviewPoints,
    /** The detections of the result (the import records), with no new outcome. */
    private val base: () -> Map<String, PointDetection>,
    /** The points of the review (S4: [RoughReview.winnerChanged]); the not sure state of a changed winner. */
    private val winnerChanged: MutableSet<String>,
    /** Runs on the UI thread (EventQueue.invokeLater in the app). */
    private val post: (() -> Unit) -> Unit,
    /** After a change of an outcome: the review reloads its points and counts. */
    private val changed: () -> Unit,
) {
    private val logger = KotlinLogging.logger {}

    /** A move of a bound, for Ctrl+Z: the bounds, the winner and the saved outcome before it. */
    data class Moved(
        val pointId: String,
        val startMs: Long,
        val endMs: Long,
        val winner: Outcome,
        val winnerPercent: Int?,
        val entry: BoundsOutcomes.Entry?,
        val changedFrom: Outcome?,
    )

    private val entries: MutableMap<String, BoundsOutcomes.Entry> =
        if (judge == null || projectDir == null) LinkedHashMap() else LinkedHashMap(BoundsOutcomes.read(projectDir))

    /** The points with a judge that did not answer yet. */
    val pending = LinkedHashSet<String>()

    /** The points whose judge failed: they keep the outcome of the old bounds. */
    val failed = LinkedHashSet<String>()

    /** The winner before the change of each point of [winnerChanged] that this class changed, and the winner it set. */
    private val changedFrom = LinkedHashMap<String, Pair<Outcome, Outcome>>()

    private val works = HashMap<String, File?>()
    private var version = 0
    private var cache: Triple<Any, Any, Int>? = null
    private var cached: Map<String, PointDetection> = emptyMap()

    val on: Boolean get() = judge != null

    /** [base] with the new outcomes of the points whose bounds are the saved bounds ([BoundsOutcomes.apply]). */
    fun detections(points: List<PointV1>): Map<String, PointDetection> {
        val base = base()
        if (entries.isEmpty()) return base
        val key = Triple<Any, Any, Int>(base, points, version)
        if (cache != key) {
            cached = BoundsOutcomes.apply(base, points.associate { it.id to it.startMs.toLong()..it.endMs.toLong() }, entries)
            cache = key
        }
        return cached
    }

    /** True when the point [pointId] has the new outcome of [bounds] (its shot that decides is of these bounds). */
    fun judged(pointId: String?, bounds: LongRange): Boolean =
        entries[pointId]?.let { it.startMs == bounds.first && it.endMs == bounds.last } == true

    /** The winner before the new bounds of [pointId] when the point has the note, else null. */
    fun changedFrom(pointId: String): Outcome? = changedFrom[pointId]?.first?.takeIf { pointId in winnerChanged }

    /**
     * The user moved the bounds of [before] (the point before the move) to [startMs]..[endMs]; call it after the project
     * has them. The judge gets the bounds that the project keeps (in steps of 10 ms, PointsDispatcher.updatePoint), not
     * the time of the player: the answer must have the bounds of the point. Returns the step for Ctrl+Z, or null when the
     * point has no Advanced row. A point of an Advanced row that cannot be judged keeps the outcome of the old bounds
     * ([failed]); each move that is not judged gets a log line with the reason.
     */
    fun moved(before: PointV1, startMs: Long, endMs: Long): Moved? {
        val id = before.id
        val kept = host.points().firstOrNull { it.id == id }
        val start = kept?.startMs?.toLong() ?: startMs
        val end = kept?.endMs?.toLong() ?: endMs
        val d = base()[id]
        if (d == null || d.level != DetectLevel.ADVANCED) {
            logger.info { "Moved bounds of point $id are not judged: ${if (d == null) "no row of a result" else "the result is not Advanced"}" }
            return null
        }
        val detection = detections(listOf(before))[id]
        val step = Moved(
            id, before.startMs.toLong(), before.endMs.toLong(), host.winnerOf(id), before.auto?.winnerPercent,
            entries[id], changedFrom[id]?.first?.takeIf { id in winnerChanged },
        )
        failed -= id
        val rally = d.rallyIndex
        val resultName = d.resultFile
        val reason = when {
            judge == null -> "no judge (the switch is off, or no lab script)"
            projectDir == null -> "no project folder"
            rally == null -> "no row index in the import record"
            resultName == null -> "no result file in the import record"
            else -> null
        }
        if (reason != null || judge == null || rally == null || resultName == null || projectDir == null) {
            logger.info { "Moved bounds of point $id are not judged: $reason" }
            pending -= id
            // The bounds of the import keep the outcome of the result: no text
            if (d.movedBounds(start, end)) failed += id
            return step
        }
        if (!d.movedBounds(start, end)) {
            // The bounds of the import: the outcome of the result
            pending -= before.id
            setEntry(before.id, null)
            outcome(before, detection, d)
            return step
        }
        val resultFile = File(File(projectDir, DetectImport.FOLDER), resultName)
        val work = works.getOrPut(resultName) { workOf(resultFile) }
        if (work == null) {
            logger.info { "Moved bounds of point $id are not judged: the result $resultName has no work folder" }
            pending -= id
            failed += id
            return step
        }
        val request = ClipJudge.Request(id, work, resultFile, rally, start, end, d.padBeforeMs, d.padAfterMs)
        logger.info { "Moved bounds of point $id: judge of row $rally of $resultName at $start..$end ms" }
        pending += id
        judge.judge(request) { answer -> post { answered(answer, resultName) } }
        return step
    }

    private fun answered(answer: ClipJudge.Answer, resultName: String) {
        val request = answer.request
        val id = request.pointId
        if (judge?.isNewest(request) != true) return
        val point = host.points().firstOrNull { it.id == id }
        // An answer for other bounds than the bounds of now (an undo, a new move): thrown away
        if (point == null || point.startMs.toLong() != request.startMs || point.endMs.toLong() != request.endMs) {
            logger.info { "The judge answer of point $id is for other bounds than the bounds of now: not used" }
            return
        }
        pending -= id
        when (answer) {
            is ClipJudge.Answer.Failed -> {
                logger.info { "The judge of a moved point failed: ${answer.reason}" }
                failed += id
            }
            is ClipJudge.Answer.Judged -> {
                logger.info { "The judge of point $id: winner ${answer.rally.winner}, ${answer.rally.confidence}" }
                val shown = detections(listOf(point))[id]
                setEntry(id, BoundsOutcomes.entryOf(request, resultName, answer.rally))
                val now = detections(listOf(point))[id]
                if (now != null) outcome(point, shown, now)
            }
        }
        changed()
    }

    /**
     * The point gets the winner of [now] when the user did not set or accept a winner: the winner of the project is the
     * winner of [shown] (the outcome it showed). Another winner gets the note; the same winner gets none.
     */
    private fun outcome(point: PointV1, shown: PointDetection?, now: PointDetection) {
        val id = point.id
        val current = host.winnerOf(id)
        val userSet = point.auto?.checked == true || (shown != null && current != outcomeOf(point, shown) && id !in winnerChanged)
        if (userSet) return
        val next = outcomeOf(point, now)
        val from = changedFrom[id]?.first?.takeIf { id in winnerChanged } ?: current
        if (next != current) host.setDetectedWinner(id, next, percentOf(now))
        if (next == from) {
            winnerChanged -= id
            changedFrom -= id
        } else {
            winnerChanged += id
            changedFrom[id] = from to next
        }
    }

    /** Ctrl+Z of [step]: the old bounds, the old winner and the old saved outcome. */
    fun undo(step: Moved) {
        val id = step.pointId
        pending -= id
        failed -= id
        host.setBounds(id, step.startMs, step.endMs)
        setEntry(id, step.entry)
        val setByUs = changedFrom[id]?.second
        if (setByUs != null && host.winnerOf(id) == setByUs) host.setDetectedWinner(id, step.winner, step.winnerPercent)
        if (step.changedFrom != null) {
            winnerChanged += id
            changedFrom[id] = step.changedFrom to step.winner
        } else {
            winnerChanged -= id
            changedFrom -= id
        }
    }

    /**
     * Before each reload: a point that the user accepted, or that has a winner the user selected, loses the note
     * (the manager, 2026-12-30).
     */
    fun sync(points: List<PointV1>) {
        if (changedFrom.isEmpty()) return
        val byId = points.associateBy { it.id }
        changedFrom.keys.toList().forEach { id ->
            val point = byId[id]
            if (point == null || point.auto?.checked == true || host.winnerOf(id) != changedFrom.getValue(id).second) {
                changedFrom -= id
                winnerChanged -= id
            }
        }
    }

    fun close() {
        judge?.close()
    }

    private fun setEntry(id: String, entry: BoundsOutcomes.Entry?) {
        if (entries[id] == entry) return
        if (entry == null) entries -= id else entries[id] = entry
        version++
        val dir = projectDir ?: return
        runCatching { if (entry == null) BoundsOutcomes.remove(dir, id) else BoundsOutcomes.put(dir, id, entry) }
            .onFailure { logger.warn(it) { "The outcome of the new bounds was not saved" } }
    }

    private fun outcomeOf(point: PointV1, detection: PointDetection): Outcome =
        when (AdvancedReview.detectedWinner(point, detection)) {
            1 -> Outcome.P1
            2 -> Outcome.P2
            else -> Outcome.NONE
        }

    /** The winner percent of the mark, as the import makes it. */
    private fun percentOf(detection: PointDetection): Int? =
        detection.rally.confidence?.let { (it * 100).roundToInt().coerceIn(50, 100) }

    private fun workOf(resultFile: File): File? = runCatching {
        DetectJson.mapper.readTree(resultFile).get("work")?.asText()?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory }
    }.getOrNull()

    companion object {
        /**
         * The switch of step B (the manager, 2026-12-30). On since S5 compared the program on all 457 clips (3642
         * results, 0 differences) and the app path was tested on a copy of a real work folder.
         */
        const val ON = true
    }
}
