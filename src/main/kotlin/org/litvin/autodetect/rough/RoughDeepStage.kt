package org.litvin.autodetect.rough

import org.litvin.autodetect.DeepFind
import org.litvin.autodetect.DeepFinds
import org.litvin.autodetect.DeepSearchRecord
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.ResultCurve
import org.litvin.autodetect.WarningCandidates
import java.io.File

/**
 * B-83: the deep search engine as the Rough runner uses it: [RoughDeepSearch.run] of S5, or a fake in the tests.
 * [resume] is the folder of the saved parts ("Continue the run"), [key] the identity of the run.
 */
fun interface DeepSearchEngine {
    fun run(
        input: RoughDeepSearch.Input,
        progress: (Double) -> Unit,
        cancel: () -> Boolean,
        resume: File?,
        key: String,
    ): RoughDeepSearch.Output

    companion object {
        /** The engine of S5 with the model files of [modelDir], or null when the models are not there. */
        fun of(ffmpeg: String, ffprobe: String, modelDir: File, threads: Int): DeepSearchEngine? =
            RoughDeepSearch(ffmpeg, ffprobe, modelDir, threads).takeIf { it.isAvailable() }
                ?.let { s -> DeepSearchEngine { input, progress, cancel, resume, key -> s.run(input, progress, cancel, resume, key) } }
    }
}

/**
 * B-83: the deep search stage of the Rough runner, after the serve step: the input of the engine from the run, and its
 * finds as the run record ([DeepSearchRecord]). The finds do not change the rows: the review shows them as possible
 * points ([DeepFinds]).
 */
object RoughDeepStage {
    /** The code of the stage ([org.litvin.autodetect.DetectStage.DEEP]). */
    const val DEEP = RoughDeepSearch.STAGE

    /** The id of the engine in the record of the run. */
    const val ENGINE = "rough-deep-1"

    /**
     * The R1 rows of the run, as the review shows them at its first open ([WarningCandidates.curveCandidates]): the
     * points are the rows that stay after the fault rule ([kept]); the rows of [all] (also the removed rows) are taken;
     * the gap of the first point starts [WarningCandidates.FIRST_GAP_MS] before the first row. [curve]: the curve of
     * the result file. [rangeS]: the match range of the run in seconds, or null; no R1 row is outside it, as in the
     * review ([WarningCandidates.inRange]). Timeline seconds, in time order.
     */
    fun r1Rows(
        all: List<RoughRows.Row>, kept: List<RoughRows.Row>, curve: ResultCurve?, rangeS: Pair<Int, Int>? = null,
    ): List<ClosedFloatingPointRange<Double>> {
        curve ?: return emptyList()
        fun ms(s: Double) = Math.round(s * 1000)
        val taken = all.map { ms(it.start)..ms(it.end) }
        val firstGapStart = ((taken.minOfOrNull { it.first } ?: 0L) - WarningCandidates.FIRST_GAP_MS).coerceAtLeast(0L)
        val rangeMs = rangeS?.let { WarningCandidates.rangeMsOf(listOf(it.first.toDouble(), it.second.toDouble())) }
        val gaps = WarningCandidates.gaps(kept.map { ms(it.start) to ms(it.end) }, firstGapStart, curve, rangeMs)
        return WarningCandidates.curveCandidates(curve, gaps, taken).map { it.startMs / 1000.0..it.endMs / 1000.0 }
    }

    /** The curve of the result file ([OnnxRoughRunner.curveJson], the same rounding) for [r1Rows]. */
    internal fun curveOf(json: Map<String, Any?>): ResultCurve = DetectJson.mapper.convertValue(json, ResultCurve::class.java)

    /**
     * The finds of [output] for the result file. The end of each possible point: the start of the next row of [rows] after
     * the toss, else [to] (the end of the match range or of the timeline), at most [DeepFinds.MAX_LEN_S] after the toss.
     * The server end and the serve side only for a sure find. A find with an R1 row ([RoughDeepSearch.Find.r1]) keeps it
     * ([DeepFind.r1Start], [DeepFind.r1End]): the review gives its serve to that R1 row and shows no second row.
     */
    fun finds(output: RoughDeepSearch.Output, rows: List<RoughRows.Row>, r1: List<ClosedFloatingPointRange<Double>>, to: Double): List<DeepFind> =
        output.finds.sortedBy { it.toss }.map { f ->
            val next = rows.map { it.start }.filter { it > f.toss }.minOrNull() ?: to
            val joined = f.r1?.let { r1.getOrNull(it) }
            DeepFind(
                toss = f.toss,
                end = DeepFinds.pointEnd(f.toss, minOf(next, to)),
                serverNear = f.near.takeIf { f.sure },
                serveSide = f.side.takeIf { f.sure },
                serveSure = f.sure,
                r1Start = joined?.start,
                r1End = joined?.endInclusive,
            )
        }

    /** The record of a run of the engine: [output] with its finds [finds]. */
    fun record(output: RoughDeepSearch.Output, finds: List<DeepFind>) =
        DeepSearchRecord(ran = true, engine = ENGINE, gaps = output.gaps, gapSeconds = tenth(output.gapSeconds),
            skippedGaps = output.skippedGaps, skippedSeconds = tenth(output.skippedSeconds), finds = finds)

    private fun tenth(v: Double) = Math.round(v * 10) / 10.0

    /**
     * The line of run.log with the times and the counts of [output]: the gaps, the complete gaps that it did not
     * search, the keyframe pass (trigger), the dense
     * read, all, the groups, the pictures, the detector calls (of them after a lost player), the finds (sure), the dropped tosses for each reason.
     */
    fun logLine(output: RoughDeepSearch.Output): String {
        fun s(v: Double) = "${tenth(v)} s"
        return "deep search: ${output.gaps} gaps (${s(output.gapSeconds)}), skipped ${output.skippedGaps} complete (${s(output.skippedSeconds)}), " +
            "trigger ${s(output.triggerSeconds)}, " +
            "dense ${s(output.denseSeconds)}, all ${s(output.seconds)}, ${output.groups} groups, ${output.pictures} pictures, " +
            "${output.detectorCalls} detector calls (${output.lostCalls} after a lost player), ${output.finds.size} finds (${output.finds.count { it.sure }} sure), " +
            "${output.dropped.size} dropped (" +
            RoughDeepSearch.Drop.entries.joinToString(" ") { d -> "${d.name.lowercase()} ${output.dropped.count { it.why == d }}" } + ")"
    }
}
