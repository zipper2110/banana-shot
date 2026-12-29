package org.litvin.autodetect

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Step 4 of the advanced detection plan (auto-detect, way B of advanced-engine-note.md): the runner of the Detect tab on
 * a PC with the lab. A Basic run goes to [basic] (the released runner) with no change. An Advanced run has two parts:
 * 1. Basic: [basic] makes the clips, or the Basic result that is ready for the same video, range and settings is used.
 * 2. The lab script ([python]) with the setting `rows` (the Basic result): it keeps the clips and adds the winners, the
 *    shots, the speeds, the faults and the near player. It starts after the Basic part ended, so the Basic models are
 *    closed (the PC has 16 GB).
 *
 * The state has one progress for the two parts ([DetectState.Running.outer]). A stop stops the part that runs; the next
 * start with the same values continues: it uses the Basic result, and the script continues from its work files. If the
 * script fails, the run ends with the Basic result and a warning ([ADVANCED_FAILED_WARNING]): the user keeps the clips.
 *
 * [advancedAllowed] is the gate (decision 2: the paid app). With false the runner has no [advancedLevel] (the tab shows
 * no cards) and an Advanced run is a Basic run. [python] is null on a PC with no lab tools: the paid app then shows
 * Advanced off with the reason. [hasCuda] tells if the PC has an NVIDIA GPU with CUDA. [now] is the clock (tests).
 */
class AdvancedRunner(
    private val basic: DetectEngine,
    private val python: DetectRunner?,
    private val advancedAllowed: () -> Boolean,
    private val hasCuda: () -> Boolean = ::cudaDriver,
    private val now: () -> Long = System::currentTimeMillis,
    /** The id of the model files of the Basic runner now ([OnnxRoughRunner.modelId]), or null when it is not known. */
    private val modelId: () -> String? = { (basic as? org.litvin.autodetect.rough.OnnxRoughRunner)?.modelId },
) : DetectEngine {
    private val logger = KotlinLogging.logger {}
    private val listeners = CopyOnWriteArrayList<(DetectState) -> Unit>()

    /** The Advanced run, or null: the state is that of [basic]. */
    @Volatile
    private var run: Run? = null

    /** The state of the Advanced run (null: the state of [basic]). */
    @Volatile
    private var own: DetectState? = null

    private enum class Part { BASIC, SCRIPT }

    private data class Run(
        val projectDir: File,
        val workName: String,
        val video: File,
        val settings: DetectSettings,
        val videoSeconds: Double?,
        val rangeMs: LongRange?,
        val part: Part,
        val basicStages: List<DetectStage> = emptyList(),
        val basicSeconds: Double = 0.0,
        val basicResult: File? = null,
        val stopped: Boolean = false,
    )

    init {
        basic.listen(::onBasic)
        python?.listen(::onScript)
    }

    private val level = object : AdvancedLevel {
        override fun off(video: DetectVideo, format: String?): AdvancedOff? = offFor(video.files.size, format)

        override fun addedSeconds(videoSeconds: Double, rangeSeconds: Double): Double = scriptSeconds(videoSeconds, rangeSeconds)

        override fun basicReady(projectDir: File, video: File, settings: DetectSettings, rangeMs: LongRange?): Boolean =
            readyBasic(projectDir, video, settings, rangeMs, modelId()) != null

        override fun frameFile(result: DetectResult, projectDir: File, picture: Int): File? =
            runCatching { python?.frameFile(result, projectDir, picture) }.getOrNull()
    }

    /** The cards of the levels show only in the paid app (decision 2 of the plan). */
    override val advancedLevel: AdvancedLevel? get() = level.takeIf { advancedAllowed() }

    /** Why Advanced is off for a video of [files] files in a match of [format], or null. */
    private fun offFor(files: Int, format: String?): AdvancedOff? = when {
        python == null -> AdvancedOff(AdvancedOff.Kind.NO_LAB)
        !hasCuda() -> AdvancedOff(AdvancedOff.Kind.NO_CUDA)
        files > 1 -> AdvancedOff(AdvancedOff.Kind.SEVERAL_FILES, files)
        format == DetectSettings.FORMAT_DOUBLES -> AdvancedOff(AdvancedOff.Kind.DOUBLES)
        else -> null
    }

    override val state: DetectState get() = own ?: basic.state

    override fun listen(listener: (DetectState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    override val supportsSeveralFiles: Boolean get() = basic.supportsSeveralFiles

    override val stageWeights: Map<DetectStage, Double>? get() = basic.stageWeights

    override fun gpuPreview() = basic.gpuPreview()

    override fun estimateSeconds(video: File, rangeMs: LongRange?): Double? = basic.estimateSeconds(video, rangeMs)

    override fun estimateSeconds(video: DetectVideo, rangeMs: LongRange?): Double? = basic.estimateSeconds(video, rangeMs)

    override fun estimateSeconds(video: DetectVideo, rangeMs: LongRange?, deepSearch: Boolean): Double? =
        basic.estimateSeconds(video, rangeMs, deepSearch)

    /** A video of several files is always a Basic run (the lab script takes one file). */
    override fun start(
        projectDir: File,
        workName: String,
        video: DetectVideo,
        settings: DetectSettings,
        videoSeconds: Double?,
        rangeMs: LongRange?,
    ): Boolean = video.single?.let { start(projectDir, workName, it, settings, videoSeconds, rangeMs) }
        ?: startBasic { basic.start(projectDir, workName, video, settings.basic(), videoSeconds, rangeMs) }

    @Synchronized
    override fun start(
        projectDir: File,
        workName: String,
        video: File,
        settings: DetectSettings,
        videoSeconds: Double?,
        rangeMs: LongRange?,
    ): Boolean {
        if (isRunning) return false
        // The gate again at the start (decision 2), and the off states (step 4, part 5)
        val script = python
        if (settings.level != DetectLevel.ADVANCED || !advancedAllowed() || script == null || offFor(1, settings.format) != null) {
            return startBasic { basic.start(projectDir, workName, video, settings.basic(), videoSeconds, rangeMs) }
        }
        val ready = readyBasic(projectDir, video, settings, rangeMs, modelId())
        val first = Run(projectDir, workName, video, settings, videoSeconds, rangeMs, Part.BASIC)
        if (ready != null) {
            logger.info { "Advanced run: the Basic result is ready (${ready.name})" }
            run = first.copy(part = Part.SCRIPT, basicResult = ready)
            return startScript(run!!)
        }
        run = first
        own = null
        val started = basic.start(projectDir, workName, video, settings.basic(), videoSeconds, rangeMs)
        if (!started) run = null
        return started
    }

    /** A Basic run: the state of [basic] passes through. */
    private fun startBasic(start: () -> Boolean): Boolean {
        run = null
        own = null
        return start()
    }

    private fun startScript(r: Run): Boolean {
        val started = python!!.startWithPlan(
            r.projectDir, r.workName, r.video, r.settings.copy(level = DetectLevel.ADVANCED), r.videoSeconds, r.rangeMs, rows = r.basicResult,
        )
        if (!started) {
            // The manager (2026-12-29): the Basic result of this run stays, as for a failed script part
            logger.warn { "Advanced part did not start" }
            run = null
            publish(keptOrFailed(r, SCRIPT_NOT_STARTED))
        }
        return started
    }

    override fun stop() {
        val r = run
        if (r == null) {
            basic.stop()
            return
        }
        run = r.copy(stopped = true)
        if (r.part == Part.BASIC) basic.stop() else python?.stop()
    }

    @Synchronized
    override fun reset() {
        if (isRunning) return
        run = null
        own = null
        basic.reset()
        python?.reset()
    }

    private fun onBasic(state: DetectState) {
        val r = run
        if (r == null || r.part != Part.BASIC) {
            if (r == null && own == null) publish(state, keep = false)
            return
        }
        when (state) {
            is DetectState.Running -> publish(state.copy(outer = DetectState.Outer(after = SCRIPT_STAGES, afterSeconds = scriptSeconds(r))))
            is DetectState.Finished -> {
                val running = own as? DetectState.Running
                val next = r.copy(
                    part = Part.SCRIPT,
                    basicResult = state.resultFile,
                    basicStages = running?.let { DetectProgress.stages(it.copy(outer = null)) }.orEmpty(),
                    basicSeconds = running?.let { (now() - it.startedAtMs) / 1000.0 } ?: 0.0,
                )
                run = next
                // On a new thread: the Basic runner calls this on its own thread, before it ends.
                thread(name = "advanced-script-start", isDaemon = true) {
                    System.gc()
                    if (run?.stopped == true) {
                        run = null
                        publish(DetectState.Failed(r.projectDir, null, null, listOf(r.video)))
                    } else {
                        startScript(next)
                    }
                }
            }
            is DetectState.Failed -> {
                run = null
                publish(state)
            }
            DetectState.Idle -> Unit
        }
    }

    private fun onScript(state: DetectState) {
        val r = run?.takeIf { it.part == Part.SCRIPT } ?: return
        when (state) {
            is DetectState.Running -> publish(
                state.copy(outer = DetectState.Outer(before = r.basicStages, beforeSeconds = r.basicSeconds, ownSeconds = scriptSeconds(r))),
            )
            is DetectState.Finished -> {
                run = null
                publish(state)
            }
            is DetectState.Failed -> {
                run = null
                val basicResult = r.basicResult
                if (state.message == null || basicResult == null || !basicResult.isFile) {
                    publish(state)
                } else {
                    logger.warn { "Advanced part failed: ${state.message}" }
                    publish(keptOrFailed(r, state.message, state))
                }
            }
            DetectState.Idle -> Unit
        }
    }

    /**
     * The end of an Advanced run whose script part failed with [message]: the Basic result with the warning, or [failed]
     * when the Basic result cannot be kept.
     */
    private fun keptOrFailed(r: Run, message: String, failed: DetectState = DetectState.Failed(r.projectDir, message, null, listOf(r.video))): DetectState {
        val basicResult = r.basicResult?.takeIf { it.isFile } ?: return failed
        val kept = runCatching { keepBasic(r.projectDir, basicResult, message) }
            .onFailure { logger.warn(it) { "Basic result not kept" } }.getOrNull()
        return kept?.let { DetectState.Finished(r.projectDir, it) } ?: failed
    }

    private fun publish(state: DetectState, keep: Boolean = true) {
        if (keep) own = state
        listeners.forEach { runCatching { it(state) } }
    }

    private fun scriptSeconds(r: Run): Double {
        val range = r.rangeMs?.let { (it.last - it.first) / 1000.0 } ?: r.videoSeconds ?: 0.0
        return scriptSeconds(r.videoSeconds ?: range, range)
    }

    companion object {
        /**
         * The seconds of the lab script with `rows` for each second of the full video: court, second court pass, poses,
         * media, pictures and sound read the full video (S5, 2026-12-30: DEFAULT_RATES of detect_plan.py, the slower of two
         * full runs on the RTX 3060, 0.452 rounded up). A second run of the same video can skip some of them; the
         * estimate does not know it, so it shows the longer time.
         */
        const val SCRIPT_SECONDS_PER_VIDEO_SECOND = 0.46

        /** The seconds for each second of the match range: ball, net mask, flights and net band (S5: 1.775 rounded up). */
        const val SCRIPT_SECONDS_PER_RANGE_SECOND = 1.80

        /**
         * The seconds of the Advanced part for a video of [videoSeconds] with a match range of [rangeSeconds]. The card,
         * the Start button and the time left of a run use it. A 103 min video (Yana): a range of 8 min 63 min, the match range
         * of 92 min 214 min.
         */
        fun scriptSeconds(videoSeconds: Double, rangeSeconds: Double): Double =
            videoSeconds * SCRIPT_SECONDS_PER_VIDEO_SECOND + rangeSeconds * SCRIPT_SECONDS_PER_RANGE_SECOND

        /** The message of an Advanced part that did not start (the lab runner had another run). */
        internal const val SCRIPT_NOT_STARTED = "the lab detection did not start"

        /** The warning of a result whose advanced part failed: the result has the Basic clips only. */
        const val ADVANCED_FAILED_WARNING = "advanced part failed:"

        /**
         * The stages of the lab script in the bars: those of [DetectProgress] for a run with the ball stage, so that the list
         * stays the same when the script part starts. With `rows` the image and rally stages are short (part 8 of the note).
         */
        val SCRIPT_STAGES: List<DetectStage> = DetectProgress.stages(ballPass = true)

        /** The settings of a Basic run: an Advanced choice runs as Basic Rough (no ball stages), as the release wizard sets it. */
        internal fun DetectSettings.basic(): DetectSettings =
            if (level == DetectLevel.ADVANCED) copy(level = DetectLevel.BASIC, mode = DetectMode.ROUGH, ballPass = false).normalized() else this

        /**
         * True when the PC has the NVIDIA driver with CUDA (Windows: nvcuda.dll in the system folder; else libcuda). A
         * file check only: it starts no process and no GPU work.
         */
        fun cudaDriver(): Boolean {
            val windows = System.getenv("SystemRoot")?.let { File(it, "System32/nvcuda.dll") }
            return listOfNotNull(windows, File("/usr/lib/x86_64-linux-gnu/libcuda.so.1"), File("/usr/lib64/libcuda.so.1")).any { it.isFile }
        }

        /**
         * The newest Basic result in [projectDir] for [video], [rangeMs] and the [settings] that change the clips (the deep
         * search and the format), made by the detection of the app now ([isReadyBasic]: [modelId] and more), or null. Only a result of the released runner counts, not one of the lab script. The
         * runner writes the range in whole seconds, so a range within 1 s is the same.
         */
        fun readyBasic(projectDir: File, video: File, settings: DetectSettings, rangeMs: LongRange?, modelId: String?): File? {
            // The manager (2026-12-29): only a result of the detection of the app now; with no model id, no result is ready
            if (modelId == null) return null
            val files = File(projectDir, DetectImport.FOLDER)
                .listFiles { f -> f.isFile && f.name.startsWith("result-") && f.name.endsWith(".json") }
                ?.sortedByDescending { it.name }.orEmpty()
            if (files.isEmpty()) return null
            val id = runCatching { VideoIdentity.of(video) }.getOrNull() ?: return null
            return files.firstOrNull { file -> runCatching { isReadyBasic(read(file), id, settings, rangeMs, modelId) }.getOrDefault(false) }
        }

        @Suppress("UNCHECKED_CAST")
        private fun read(file: File): Map<String, Any?> = DetectJson.mapper.readValue(file, Map::class.java) as Map<String, Any?>

        @Suppress("UNCHECKED_CAST")
        internal fun isReadyBasic(json: Map<String, Any?>, videoId: String, settings: DetectSettings, rangeMs: LongRange?, modelId: String): Boolean {
            val runSettings = json["settings"] as? Map<String, Any?> ?: return false
            // The detection that made it: the same contract version, engine, rally model and model files as the app now.
            // A missing field: an older app, so the result is not ready.
            if (json["version"] != DetectResult.CONTRACT_VERSION) return false
            if (json["engine"] != org.litvin.autodetect.rough.OnnxRoughRunner.ENGINE) return false
            if (json["rallyModel"] != org.litvin.autodetect.rough.OnnxRoughRunner.RALLY_MODEL) return false
            if (json["model"] != modelId) return false
            if (json["machine"] != "app" || json.containsKey("rowsFrom") || runSettings["level"] != DetectLevel.BASIC.code) return false
            if (json["videoId"] != videoId) return false
            if ((json["warnings"] as? List<*>)?.any { it.toString().startsWith(ADVANCED_FAILED_WARNING) } == true) return false
            val range = (json["range"] as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }
            val want = rangeMs?.let { listOf(it.first / 1000.0, it.last / 1000.0) }
            val sameRange = if (want == null) range == null else range != null && range.size == 2 && range.zip(want).all { (a, b) -> kotlin.math.abs(a - b) <= 1.0 }
            if (!sameRange) return false
            val format = runSettings["format"] as? String ?: DetectSettings.FORMAT_SINGLES
            if (format != (settings.format ?: DetectSettings.FORMAT_SINGLES)) return false
            // B-83: only a run with the deep search has the record
            return json.containsKey("deepSearch") == settings.deepSearch
        }

        /**
         * A copy of the Basic result [basicResult] with the warning that the advanced part failed with [message]: the newest
         * result of [projectDir], so the Detect tab imports the Basic clips and shows the warning.
         */
        @Suppress("UNCHECKED_CAST")
        internal fun keepBasic(projectDir: File, basicResult: File, message: String): File {
            val json = LinkedHashMap(read(basicResult))
            json["warnings"] = (json["warnings"] as? List<Any?>).orEmpty() + "$ADVANCED_FAILED_WARNING $message"
            val folder = File(projectDir, DetectImport.FOLDER).apply { mkdirs() }
            // A new stamp, so that this copy is the newest result (DetectImport.latestResult sorts by name)
            var file = File(folder, "result-${LocalDateTime.now().format(DetectImport.STAMP)}.json")
            while (file.exists() || file.name <= basicResult.name) {
                Thread.sleep(1_000)
                file = File(folder, "result-${LocalDateTime.now().format(DetectImport.STAMP)}.json")
            }
            DetectJson.mapper.writerWithDefaultPrettyPrinter().writeValue(file, json)
            return file
        }
    }
}
