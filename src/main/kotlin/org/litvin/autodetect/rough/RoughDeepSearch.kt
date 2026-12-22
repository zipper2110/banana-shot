package org.litvin.autodetect.rough

import java.io.File

/**
 * The deep search (B-83; S5, gap program, 2026-12-22): it reads the gaps between the rows and looks for a serve. It
 * gives possible points for the review; it adds no point itself. No UI and no setting here (S2 connects it).
 *
 * The method is the lab method of the deep search speed night (ws/s5/a_cov, "ps6" = trk6 with prefetch; the lab
 * scripts labtrig.py, trk.py, labeval.py and bwd.py are the reference):
 * 1. Gaps: the stretches of the match range with no row (found rows, removed rows and R1 rows), [MIN_GAP_S] or longer.
 * 2. Trigger pass: the keyframes of each gap (one each second). The full detector ([RoughServe.nearFar]) at the gap
 *    start, then each [TRACK_S], or [RETRY_S] after a player is missing or lost (crop pose score under [LOST]); between,
 *    the box of each player follows the keypoint center of its last crop pose. The pose on the 2 player boxes.
 *    A trigger: the near wrist, or the wrist of a far player of [FAR_MIN_PX] or more, is [TRIGGER] or more
 *    ([RoughServe.wristUp]). Triggers less than [MERGE_S] apart are one group.
 * 3. Dense read of each group: [DENSE_RATE] pictures each second from the first trigger + [DENSE_FROM_S] to the last
 *    trigger + [DENSE_TO_S]; the detector on the picture nearest each whole second, the pose on the 2 player boxes
 *    between (as [RoughServeDense]); the toss by [RoughServeDense.toss]; the side: singles the diagonal rule
 *    ([RoughServeDense.singles]), doubles the court rule ([RoughServeDense.doubles], the court of the file).
 * 4. Filters: no group that starts within [EDGE_AFTER_END_S] after the end of a found or removed row; no toss less
 *    than [EDGE_BEFORE_START_S] before the start of a found or removed row; no toss inside such a row.
 * 5. Fault rules: forward (the next row read or a later toss of the same end and side 5-30 s later, before the next
 *    row) and backward (a row read or an earlier toss of the same end and side 5-12 s before).
 * While the models work on a part, a reader thread decodes the pictures of the next part (the same pictures).
 */
class RoughDeepSearch(
    private val ffmpeg: String,
    private val ffprobe: String,
    private val modelDir: File,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
) {
    /**
     * The input of a run.
     * - [files]: the files of the match on the timeline (as for [RoughServeStage]).
     * - [rows]: all rows of the serve step input (found rows and the rows that the fault rule removed), timeline s.
     * - [serve]: the output of [RoughServeStage.run] on [rows] (the serve reads, [RoughServeStage.Output.removed],
     *   and for doubles [RoughServeStage.Output.courts]); null when the serve step did not run (then no row read).
     * - [r1]: the R1 rows (curve candidates, [org.litvin.autodetect.WarningCandidates.curveCandidates]), timeline s.
     * - [doubles]: the match format (false: singles or not known).
     * - [range]: the match range on the timeline (s); null: all files.
     */
    class Input(
        val files: List<RoughServeStage.FileRef>,
        val rows: List<RoughRows.Row>,
        val serve: RoughServeStage.Output?,
        val r1: List<ClosedFloatingPointRange<Double>>,
        val doubles: Boolean,
        val range: ClosedFloatingPointRange<Double>? = null,
    )

    /**
     * A serve in a gap: [toss] = the time of the toss (timeline s, the highest wrist of the toss); [near] = the server
     * end (true: near); [side] = "deuce", "ad" or null (not known); [sure] = end and side known. [r1] = the index in
     * [Input.r1] of the R1 row that starts less than [EDGE_BEFORE_START_S] after the toss (the toss is its start
     * evidence), or null. [groupStart] and [groupEnd] = the first and the last trigger of its group (timeline s).
     * The start time of a possible point is not decided here (open for the user): use [toss].
     */
    data class Find(
        val toss: Double,
        val near: Boolean,
        val side: String?,
        val sure: Boolean,
        val r1: Int?,
        val groupStart: Double,
        val groupEnd: Double,
    )

    /** Why a toss is not a find: the fault rule forward, the second-serve rule backward, or an edge filter. */
    enum class Drop { FAULT, SECOND_SERVE, EDGE }

    /** A toss that is not a find, with the reason (for the log). */
    data class Dropped(val toss: Double, val near: Boolean, val side: String?, val why: Drop)

    /**
     * The result: [finds] in time order; [dropped]; the counts of the run: [gaps] and [gapSeconds] (the read gaps),
     * [groups] (trigger groups), [pictures] (with a person), [detectorCalls]; [seconds] = wall time of the run.
     */
    class Output(
        val finds: List<Find>,
        val dropped: List<Dropped>,
        val gaps: Int,
        val gapSeconds: Double,
        val groups: Int,
        val pictures: Int,
        val detectorCalls: Int,
        val seconds: Double,
    )

    fun isAvailable(): Boolean = RoughServeStage.available(modelDir)

    /**
     * Runs the deep search. [progress] gets 0..1; [cancel] stops it (InterruptedException, as the serve step).
     * [resume]: a folder for the saved parts (each done gap of the trigger pass and each done group of the dense read),
     * so that "Continue the run" does not read them again; [key]: the identity of the run (for example the video
     * identity and the model file names). A saved part with another key, or of other input, is not used. Null: no save.
     */
    fun run(
        input: Input,
        progress: (Double) -> Unit = {},
        cancel: () -> Boolean = { false },
        resume: File? = null,
        key: String = "",
    ): Output = throw NotImplementedError("RoughDeepSearch: the implementation follows (S5, B-83)")

    companion object {
        const val STAGE = "deepSearch"
        const val MIN_GAP_S = 4.0
        const val TRACK_S = 6.0
        const val RETRY_S = 3.0
        const val LOST = 0.3f
        const val TRIGGER = 0.3
        const val FAR_MIN_PX = 60f
        const val MERGE_S = 4.0
        const val DENSE_RATE = 4.0
        const val DENSE_FROM_S = -1.0
        const val DENSE_TO_S = 2.0
        const val EDGE_AFTER_END_S = 3.0
        const val EDGE_BEFORE_START_S = 5.0
        const val FAULT_FROM_S = 5.0
        const val FAULT_TO_S = 30.0
        const val SECOND_TO_S = 12.0
    }
}
