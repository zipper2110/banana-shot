package org.litvin.autodetect

import java.io.File

// A197: the run state, the stages and the script lines. Both runners (DetectEngine) and DetectFeed use them, so they
// are not in DetectRunner.kt (the Python lab runner).

/** The stages of the lab script, in run order. The script names them in its "@stage" lines. */
enum class DetectStage(val code: String) {
    MEDIA("media"),
    AUDIO("audio"),
    IMAGE("image"),
    COURT("court"),
    BALL("ball"),
    FLIGHTS("flights"),
    POSE("pose"),
    RALLIES("rallies"),
    WINNERS("winners"),

    /**
     * A197 item 32: the server end and the serve side of each Rough row (the pose at the row starts), and the same-side
     * fault rule. Only the release runner has it: it is not a stage of the lab script ([LAB]).
     */
    SERVE("serve"),

    /**
     * B-83: the deep search for missed points in the gaps between the rows, after [SERVE]. Only the release runner has
     * it (on for everyone; a run of an older version has no such stage).
     */
    DEEP("deepSearch"),
    ;

    companion object {
        fun of(code: String): DetectStage? = entries.firstOrNull { it.code == code }

        /** A194: the stages of a Rough run (no ball pass): the rally boundaries from the sound and the picture. */
        val ROUGH: List<DetectStage> get() = listOf(MEDIA, AUDIO, IMAGE, RALLIES, SERVE)

        /** The stages of the lab script (all but [SERVE] and [DEEP]), in run order. */
        val LAB: List<DetectStage> get() = entries.filter { it != SERVE && it != DEEP }

        /** The stages of a Rough run for the step strips: [ROUGH] with [SERVE] only for [serve], and [DEEP] for [deep]. */
        fun rough(serve: Boolean, deep: Boolean = false): List<DetectStage> =
            ROUGH.filter { serve || it != SERVE } + listOfNotNull(DEEP.takeIf { deep })
    }
}

/**
 * One line of the lab script for the app: a line that starts with "@" (see `detect.py`). [kind] is the first word
 * ("@stage", "@progress", "@result", ...), [args] are the next words, and [text] is the rest of the line after [kind].
 */
internal data class ScriptLine(val kind: String, val args: List<String>, val text: String) {
    companion object {
        /** The line for the app, or null for another line (log text of the script). */
        fun parse(line: String): ScriptLine? {
            if (!line.startsWith("@")) return null
            val parts = line.trim().split(" ")
            return ScriptLine(parts[0], parts.drop(1), line.trim().removePrefix(parts[0]).trim())
        }
    }
}

/** What the detection does now. */
sealed interface DetectState {
    /** No run, and no result of this session. */
    data object Idle : DetectState

    /**
     * A run for the project in [projectDir]. [stage] is null before the first stage. [progress] is the part of the
     * stage that is done (0 to 1), or null when the stage does not tell it. [startedAtMs] is the wall clock time of
     * the start, and [stageStartedAtMs] is that of the start of [stage]. [videoSeconds] is the length of the video
     * when the caller knows it, and [ballPass] is the setting of the run: [DetectProgress] uses them for the time
     * estimate. [progressAtStart] is the part of [stage] that was done before this run (the ball parts of a stopped run,
     * E119): the measured speed counts only the part after it.
     *
     * A148 (steady progress, see [DetectProgress]): [progressAtMs] is the time of the last progress line of [stage], and
     * [reports] the count of its progress lines. [subStage] is a sub-stage of the script that runs in [stage] (best3,
     * drift, court2, netband, netmask: [DetectProgress.SUB_STAGES]); it started at [subStartedAtMs], when [floor] of [stage] was done.
     * [speedFactor] is the time of the stages that ended in this run divided by their reference time (null: no stage
     * ended yet, or a runner with its own [weights]).
     *
     * A152: [plan] is the plan of the run (`detect.py --plan`, [DetectPlan]): the expected time of each stage in this run
     * from the cache. Null: no plan (the weights of [DetectProgress]).
     */
    data class Running(
        val projectDir: File,
        val stage: DetectStage? = null,
        val progress: Double? = null,
        val startedAtMs: Long = System.currentTimeMillis(),
        val stageStartedAtMs: Long = startedAtMs,
        val videoSeconds: Double? = null,
        val ballPass: Boolean = true,
        val progressAtStart: Double? = null,
        val progressAtMs: Long? = null,
        val reports: Int = 0,
        val subStage: String? = null,
        val subStartedAtMs: Long = stageStartedAtMs,
        val floor: Double = 0.0,
        val speedFactor: Double? = null,
        val plan: DetectPlan? = null,
        /** The stages of the script that printed "skip" in this run (their cache is valid; DetectProgress counts them 0). */
        val skipped: Set<String> = emptySet(),
        /**
         * A197: the run time of each stage for one second of video for the runner of this run
         * ([DetectEngine.stageWeights]), or null for the times of the lab script ([DetectProgress.weight]).
         */
        val weights: Map<DetectStage, Double>? = null,
        /**
         * B-84: the weight of [stage] on the device that a self-test of this run measured ([DetectFeed.deviceWeights]), or
         * null: its weight in [weights]. The bars keep [weights]; only the time left uses this weight.
         */
        val deviceWeight: Double? = null,
        /** The total bar after a change of [weights] that makes the done part smaller, or null ([DetectFeed]). */
        val totalFrom: TotalFrom? = null,
        /** A197 item 29: the file (1 to [fileCount]) that the run reads now, for a video of several files; else null. */
        val fileNumber: Int? = null,
        val fileCount: Int? = null,
        /**
         * Step 4 of the advanced detection plan (auto-detect): this run is one part of a run of two parts (Basic, then the
         * lab script), or null for a run of one part (all Basic runs). [DetectProgress] shows one progress for the two.
         */
        val outer: Outer? = null,
    ) : DetectState

    /**
     * The other part of a run of two parts: [before] are the stages of the part that ended, and it took [beforeSeconds];
     * [after] are the stages of the part that comes, and it takes about [afterSeconds]. [ownSeconds] is the expected time of
     * this part when its stages do not give one (null: not known).
     */
    data class Outer(
        val before: List<DetectStage> = emptyList(),
        val beforeSeconds: Double = 0.0,
        val after: List<DetectStage> = emptyList(),
        val afterSeconds: Double = 0.0,
        val ownSeconds: Double? = null,
    )

    /** The total bar showed [shown] when the new weights gave [part]: the rest of the bar is for the rest of the run. */
    data class TotalFrom(val part: Double, val shown: Double)

    /** The run ended. [resultFile] is the copy of the result in the project folder. */
    data class Finished(val projectDir: File, val resultFile: File) : DetectState

    /**
     * The run failed or the user stopped it. [message] is the error line of the script, or null for a stop. [videos]: the
     * video files of the run (B-87: a report of the failure takes their names and folders out of the log).
     */
    data class Failed(val projectDir: File, val message: String?, val logFile: File?, val videos: List<File> = emptyList()) : DetectState
}
