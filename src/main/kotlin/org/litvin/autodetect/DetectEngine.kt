package org.litvin.autodetect

import java.io.File

/**
 * A194 (S2 and S5, 2026-12-12): a runner of the detection for one project at a time. The wizard and the Points tab use
 * this interface, so that either runner can do the run:
 * - [DetectRunner]: the lab runner, which starts the lab script `detect.py` (a PC with the lab file `autodetect.json`);
 * - the in-app Rough runner of S5 (A191, `org.litvin.autodetect.rough.OnnxRoughRunner`): ONNX Runtime in Java, no Python.
 *
 * The contract:
 * - [state] and [listen]: the [DetectState] of the run. Both runners make it with a [DetectFeed], so the progress and the
 *   time estimate ([DetectProgress]) are the same. The listeners get each state on the thread of the run, not on the EDT.
 * - The stages have the codes of [DetectStage]. A Rough run reports `media`, `audio`, `image` and `rallies`.
 * - [DetectState.Finished.resultFile]: a copy of `result.json` (the schema of `detect.py`, version 2) in the folder
 *   [DetectImport.FOLDER] of the project. A Rough result has the rows of `rallies` with `start`, `end`, `kind` and `prob`,
 *   and `version`, `settings`, `range`, `videoSeconds`, `stageSeconds` and `warnings`. [DetectImport] reads it.
 */
interface DetectEngine {
    /** What the run does now. */
    val state: DetectState

    /** True while a run is active. */
    val isRunning: Boolean get() = state is DetectState.Running

    /** Adds a listener of the state. The result removes it. */
    fun listen(listener: (DetectState) -> Unit): () -> Unit

    /**
     * Starts a run for the video [video] of the project in [projectDir]. [workName] names the work folder of the
     * project: a second run for the same project can continue from the files of the first. [videoSeconds] is the length
     * of the video (for the time estimate). [rangeMs] is the match range (null: the full video). Returns false when a run
     * is active.
     */
    fun start(
        projectDir: File,
        workName: String,
        video: File,
        settings: DetectSettings,
        videoSeconds: Double? = null,
        rangeMs: LongRange? = null,
    ): Boolean

    /**
     * A197 item 29: starts a run for [video], one file or the files of a match of several files ([DetectVideo]). The
     * other values are those of the [start] for one file. The default runs one file with [start] and refuses several
     * files (false): only a runner with [supportsSeveralFiles] takes them.
     */
    fun start(
        projectDir: File,
        workName: String,
        video: DetectVideo,
        settings: DetectSettings,
        videoSeconds: Double? = null,
        rangeMs: LongRange? = null,
    ): Boolean = video.single?.let { start(projectDir, workName, it, settings, videoSeconds, rangeMs) } ?: false

    /** A197 item 29: true when the runner takes a video of several files ([start] with a [DetectVideo]). */
    val supportsSeveralFiles: Boolean get() = false

    /** Stops the active run. The work files stay. */
    fun stop()

    /** Forgets a finished or failed run. */
    fun reset()

    /**
     * The estimated time of a run in seconds on this computer, for the video [video] and the match range [rangeMs] (null:
     * the full video), or null when the runner has no estimate.
     */
    fun estimateSeconds(video: File, rangeMs: LongRange?): Double? = null

    /** A197 item 29: the estimate for [video] (one file or several files). The default: one file only. */
    fun estimateSeconds(video: DetectVideo, rangeMs: LongRange?): Double? = video.single?.let { estimateSeconds(it, rangeMs) }

    /**
     * B-83: the estimate for [video] with or without the deep search ([DetectSettings.deepSearch]). The default: the same
     * as [estimateSeconds] (a runner with no deep search).
     */
    fun estimateSeconds(video: DetectVideo, rangeMs: LongRange?, deepSearch: Boolean): Double? = estimateSeconds(video, rangeMs)

    /**
     * B-85: the GPU that the next run will try, for "Use the GPU" and "Runs on" ([org.litvin.autodetect.rough.OrtSelector.Preview]).
     * The answer comes later, on another thread; the caller never waits. Null: this runner does not tell (no GPU part).
     */
    fun gpuPreview(): java.util.concurrent.CompletableFuture<org.litvin.autodetect.rough.OrtSelector.Preview>? = null

    /**
     * A197: the run time of each stage for one second of video on this computer, for the progress bars
     * ([DetectProgress]): the runner puts them into its [DetectState.Running.weights]. Null: the times of the lab script
     * ([DetectProgress.weight]).
     */
    val stageWeights: Map<DetectStage, Double>? get() = null

    /**
     * Step 4 of the advanced detection plan (auto-detect): the Advanced level of this runner, or null (Basic only: the
     * release and the free app). The Detect tab shows the level cards only when it is not null.
     */
    val advancedLevel: AdvancedLevel? get() = null
}
