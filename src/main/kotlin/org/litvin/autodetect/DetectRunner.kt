package org.litvin.autodetect

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.JsonFileIO
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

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
    ;

    companion object {
        fun of(code: String): DetectStage? = entries.firstOrNull { it.code == code }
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
     * [reports] the count of its progress lines. [subStage] is a sub-stage of the script that runs in [stage] (court2,
     * netband, netmask: [DetectProgress.SUB_STAGES]); it started at [subStartedAtMs], when [floor] of [stage] was done.
     * [speedFactor] is the time of the stages that ended in this run divided by their reference time (null: no stage
     * ended yet).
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
    ) : DetectState

    /** The run ended. [resultFile] is the copy of the result in the project folder. */
    data class Finished(val projectDir: File, val resultFile: File) : DetectState

    /** The run failed or the user stopped it. [message] is the error line of the script, or null for a stop. */
    data class Failed(val projectDir: File, val message: String?, val logFile: File?) : DetectState
}

/**
 * Runs the lab script for one project at a time. The run continues when the user leaves the Points tab. The listeners
 * get each new state on the thread of the run, not on the EDT.
 */
private const val OVERLAY_LAYERS_FILE = "autodetect-overlay-layers.txt"

/** A148: the speed factor needs ended stages with at least this reference time, and stays in 1/[MAX_FACTOR] to [MAX_FACTOR]. */
private const val MIN_FACTOR_REFERENCE_S = 60.0
private const val MAX_FACTOR = 10.0

/** A148: a sub-stage starts at most at this part of its stage, so that its bar can still move. */
private const val MAX_FLOOR = 0.995
private const val REVIEW_TAB_FILE = "autodetect-review-tab.txt"

/** A152: the file beside run.log with the time of each line (ms after the start, one line for each line of run.log). */
const val TIMES_FILE = "run.times"

/**
 * A134: the guard of a run (`detect_guard.py` beside `detect.py`). It starts `detect.py` again after a crash or a
 * freeze, and it prints a line each 30 s. The app starts it in place of `detect.py` when it is there.
 */
const val GUARD_SCRIPT = "detect_guard.py"

/**
 * A134: the file in the app data where the guard keeps the safety level that worked on this computer. The next run
 * starts on that level. Delete the file to start at level 0 again (the guard also tries a lower level by itself).
 */
const val LEVEL_FILE = "detect-level.json"

class DetectRunner(val lab: DetectLab, private val appDataRoot: File) {
    private val logger = KotlinLogging.logger {}
    private val listeners = CopyOnWriteArrayList<(DetectState) -> Unit>()

    @Volatile
    var state: DetectState = DetectState.Idle
        private set

    @Volatile
    private var process: Process? = null

    @Volatile
    private var stopped = false

    /** Adds a listener. The result removes it. */
    fun listen(listener: (DetectState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    val isRunning: Boolean get() = state is DetectState.Running

    /** The settings that the user used last. */
    fun loadSettings(): DetectSettings = DetectSettings.load(appDataRoot)

    /** The names of the overlay parts that the user had on in the review window. */
    fun loadOverlayLayers(): Set<String> = runCatching {
        File(appDataRoot, OVERLAY_LAYERS_FILE).takeIf { it.isFile }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
    }.getOrNull() ?: emptySet()

    /** The tab of the review window that the user had open the last time (A61), or null. */
    fun loadReviewTab(): String? = runCatching {
        File(appDataRoot, REVIEW_TAB_FILE).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun saveReviewTab(tab: String) {
        runCatching { File(appDataRoot, REVIEW_TAB_FILE).writeText(tab) }.onFailure { logger.warn(it) { "Review tab not saved" } }
    }

    fun saveOverlayLayers(layers: Set<String>) {
        runCatching { File(appDataRoot, OVERLAY_LAYERS_FILE).writeText(layers.joinToString(System.lineSeparator())) }
            .onFailure { logger.warn(it) { "Overlay switches not saved" } }
    }

    fun saveSettings(settings: DetectSettings) {
        runCatching { DetectSettings.save(appDataRoot, settings) }.onFailure { logger.warn(it) { "Detection settings not saved" } }
    }

    /**
     * Starts a run for the video [video] of the project in [projectDir]. [workName] names the work folder of the
     * project in the work root of the lab: a second run for the same project continues from the files of the first.
     * Returns false when a run is active. [videoSeconds] is the length of the video, for the time estimate.
     * [rangeMs] (A81) is the match range of the "Before the detection" window: the run detects only there, and the
     * settings file has it as "range" in seconds. Null: the full video (the settings file has no "range").
     */
    @Synchronized
    fun start(
        projectDir: File,
        workName: String,
        video: File,
        settings: DetectSettings,
        videoSeconds: Double? = null,
        rangeMs: LongRange? = null,
        plan: DetectPlan? = null,
    ): Boolean {
        if (isRunning) return false
        stopped = false
        val work = File(lab.workRoot, workName).apply { mkdirs() }
        val settingsFile = File(work, "settings.json")
        val runSettings = settingsJson(settings, rangeMs)
        JsonFileIO.writeAtomically(DetectJson.mapper, settingsFile.absolutePath, runSettings)
        val logFile = File(work, "run.log")
        // A134: the guard, when the lab has it (it passes the arguments on to detect.py)
        val guard = File(File(lab.script).parentFile, GUARD_SCRIPT).takeIf { it.isFile }
        val command = listOf(
            lab.python, "-u", guard?.absolutePath ?: lab.script, "--video", video.absolutePath, "--work", work.absolutePath,
            "--settings", settingsFile.absolutePath,
        ) + (if (guard != null) listOf("--level-file", File(appDataRoot, LEVEL_FILE).absolutePath) else emptyList())
        val builder = ProcessBuilder(command).directory(File(lab.script).parentFile).redirectErrorStream(true)
        builder.environment().putAll(lab.environment)
        // The time estimate uses the length that the run detects: the range, or the full video.
        val seconds = rangeMs?.let { (it.last - it.first) / 1000.0 } ?: videoSeconds
        endedSeconds = 0.0
        endedReference = 0.0
        segmentStartMs = 0L
        segmentStartPart = 0.0
        publish(DetectState.Running(projectDir, videoSeconds = seconds, ballPass = settings.effectiveBallPass, plan = plan))
        thread(name = "autodetect-run", isDaemon = true) {
            // A152: with no plan from the caller, the plan of the cache before the run (a few seconds)
            if (plan == null && !stopped) {
                DetectPlan.read(lab, video, work, runSettings)?.let { p ->
                    (state as? DetectState.Running)?.takeIf { it.stage == null }?.let { publish(it.copy(plan = p)) }
                }
            }
            if (!stopped) run(builder, projectDir, work, logFile) else publish(DetectState.Failed(projectDir, null, null))
        }
        return true
    }

    /**
     * The settings file of a run: the settings of detect.py and, with a match range (A81), "range" in seconds. The
     * threshold and the short points are fixed (A149).
     */
    internal fun settingsJson(settings: DetectSettings, rangeMs: LongRange?): Map<String, Any> =
        mapOf<String, Any>(
            "ballPass" to settings.effectiveBallPass,
            "level" to settings.effectiveLevel.code,
            "threshold" to DetectSettings.RUN_THRESHOLD,
            "shortPoints" to DetectSettings.RUN_SHORT_POINTS,
        ) +
            (rangeMs?.let { mapOf("range" to listOf(it.first / 1000.0, it.last / 1000.0)) } ?: emptyMap())

    /**
     * The picture number [picture] (file `kf/<picture+1>.jpg`) of the work folder of [result], or null when it is not
     * there. A result with no work folder (an old result) uses the old work name: the name of [projectDir]. A picture
     * number is not a second of the video (see [RallyView]).
     */
    fun frameFile(result: DetectResult, projectDir: File, picture: Int): File? {
        val work = result.work?.takeIf { it.isNotBlank() }?.let(::File) ?: File(lab.workRoot, projectDir.name)
        return File(work, "kf/%05d.jpg".format(java.util.Locale.ROOT, picture + 1)).takeIf { it.isFile }
    }

    companion object {
        /**
         * The name of the work folder for [video] of the project in [projectDir]: the project folder name and the
         * short identity of the video (G12). Another video, or another project with the same folder name, gets
         * another work folder, so no run reads the work files of another video.
         */
        fun workName(projectDir: File, video: File): String = "${projectDir.name}-${VideoIdentity.short(video)}"
    }

    /** Stops the active run. The work files stay, so the next run continues after the last complete stage. */
    fun stop() {
        stopped = true
        process?.let { p ->
            p.descendants().forEach { it.destroyForcibly() }
            p.destroyForcibly()
        }
    }

    /** Forgets a finished or failed run. */
    @Synchronized
    fun reset() {
        if (!isRunning) publish(DetectState.Idle)
    }

    private fun run(builder: ProcessBuilder, projectDir: File, work: File, logFile: File) {
        var error: String? = null
        var result: File? = null
        var overlay: File? = null
        try {
            val p = builder.start()
            process = p
            // A134: the last resort: the guard prints a line each 30 s, so a long silence means that it is gone or frozen
            val guarded = builder.command().any { it.endsWith(GUARD_SCRIPT) }
            lastLineMs = System.currentTimeMillis()
            silent = false
            if (guarded) {
                thread(name = "autodetect-silence", isDaemon = true) {
                    while (p.isAlive) {
                        Thread.sleep(minOf(10_000L, silenceLimitMs / 4).coerceAtLeast(10L))
                        if (p.isAlive && System.currentTimeMillis() - lastLineMs > silenceLimitMs) {
                            silent = true
                            p.descendants().forEach { it.destroyForcibly() }
                            p.destroyForcibly()
                        }
                    }
                }
            }
            // A152: run.times has the time of each line of run.log in ms after the start (for a replay of the progress)
            val t0 = System.currentTimeMillis()
            logFile.bufferedWriter().use { log -> File(logFile.parentFile, TIMES_FILE).bufferedWriter().use { times ->
                log.appendLine("# ${LocalDateTime.now()} ${builder.command().joinToString(" ")}")
                times.appendLine("0")
                p.inputStream.bufferedReader().forEachLine { line ->
                    lastLineMs = System.currentTimeMillis()
                    log.appendLine(line)
                    times.appendLine((System.currentTimeMillis() - t0).toString())
                    times.flush()
                    val script = ScriptLine.parse(line) ?: return@forEachLine
                    log.flush()
                    val args = script.args
                    when (script.kind) {
                        "@stage" -> stageLine(args)
                        // "@progress <stage> <part> start": the part that an earlier run did (E119)
                        "@progress" -> progressLine(args.getOrNull(0).orEmpty(), args.getOrNull(1)?.toDoubleOrNull(), args.getOrNull(2) == "start")
                        "@result" -> result = File(script.text)
                        "@overlay" -> overlay = File(script.text)
                        "@error" -> error = script.text
                    }
                }
            } }
            val exit = p.waitFor()
            if (silent && !stopped) {
                error = "The detection stopped: no message from it for ${silenceLimitMs / 60_000} min."
            }
            if (exit != 0 && error == null && !stopped) error = "exit code $exit"
        } catch (t: Exception) {
            logger.warn(t) { "Detection run failed" }
            if (!stopped) error = t.message ?: t.javaClass.simpleName
        } finally {
            process = null
        }
        val file = result?.takeIf { it.isFile && error == null && !stopped }
        if (file == null) {
            publish(DetectState.Failed(projectDir, error.takeIf { !stopped }, logFile.takeIf { it.isFile }))
            return
        }
        val copy = runCatching {
            val folder = File(projectDir, DetectImport.FOLDER).apply { mkdirs() }
            val stamp = LocalDateTime.now().format(DetectImport.STAMP)
            // The overlay data is a debug view: a failed copy must not fail the run.
            overlay?.takeIf { it.isFile }?.let { source ->
                runCatching { source.copyTo(File(folder, "overlay-$stamp.json"), overwrite = true) }
                    .onFailure { logger.warn(it) { "Overlay data not copied" } }
            }
            file.copyTo(File(folder, "result-$stamp.json"), overwrite = true)
        }
        copy.fold(
            onSuccess = { publish(DetectState.Finished(projectDir, it)) },
            onFailure = { publish(DetectState.Failed(projectDir, it.message, logFile)) },
        )
    }

    /** The time of the stages that ended in this run, and their reference time (A148: [DetectState.Running.speedFactor]). */
    private var endedSeconds = 0.0
    private var endedReference = 0.0

    /**
     * A152: the start (time, part of the bar of the stage) of the part of the stage that is not in [endedSeconds] yet.
     * A sub-stage start closes the part before it; the end of the stage closes the rest. A resumed stage (E119) starts at
     * the part of its "@progress ... start" line.
     */
    private var segmentStartMs = 0L
    private var segmentStartPart = 0.0

    /** Adds the part of the stage of [running] from the segment start up to [part] to the speed factor; returns the factor. */
    private fun closeSegment(running: DetectState.Running, now: Long, part: Double): Double? {
        val stage = running.stage
        val reference = stage?.let { DetectProgress.expectedSeconds(running, it, running = true) }   // A152: the plan time
        val from = maxOf(segmentStartMs, running.stageStartedAtMs)
        val share = part - maxOf(segmentStartPart, running.progressAtStart ?: 0.0)
        if (stage != null && reference != null && reference > 0 && share > 0) {
            endedSeconds += (now - from) / 1000.0
            endedReference += reference * share
        }
        segmentStartMs = now
        segmentStartPart = part
        return if (endedReference >= MIN_FACTOR_REFERENCE_S) {
            (endedSeconds / endedReference).coerceIn(1 / MAX_FACTOR, MAX_FACTOR)
        } else {
            running.speedFactor
        }
    }

    /** "@stage <name> start": a stage of the app, or a sub-stage of the stage that runs (A148). Other names: no change. */
    /** An "@stage <name> start|done|skip" line. */
    private fun stageLine(args: List<String>) {
        val name = args.getOrNull(0).orEmpty()
        when (args.getOrNull(1)) {
            "start" -> stageStart(name)
            // A152 fix: a resumed run skips the main stages (the iPhone run of 2026-12-10 00:43: only the net masks ran)
            "skip" -> (state as? DetectState.Running)?.takeIf { name !in it.skipped }?.let { publish(it.copy(skipped = it.skipped + name)) }
        }
    }

    private fun stageStart(name: String) {
        val running = state as? DetectState.Running ?: return
        val now = nowMs()
        DetectStage.of(name)?.let { stage ->
            if (stage != running.stage) {
                publish(nextStage(running, stage, now))
            } else {
                publish(running.copy(progress = null, stageStartedAtMs = now, progressAtStart = null, progressAtMs = null, reports = 0, subStage = null, floor = 0.0))
            }
            return
        }
        val parent = DetectProgress.SUB_STAGES[name]?.parent ?: return
        // A152: a sub-stage of a later stage moves the app to that stage (the iPhone run of 2026-12-09: "@stage ball
        // skip" after a cut, then netmask; before, the app stayed on the court step). A sub-stage of an earlier stage
        // (a side process) changes nothing.
        val base = when {
            parent == running.stage -> running
            running.stage == null || parent.ordinal > running.stage.ordinal -> nextStage(running, parent, now)
            else -> return
        }
        // The sub-stage continues the bar from the part that it shows now: the bar never goes back. The time of the part
        // before it goes into the speed factor (A152: the estimate keeps the measured speed of the own lines).
        val shown = if (base === running) DetectProgress.of(running, now).stepPart ?: 0.0 else 0.0
        val factor = if (base === running) closeSegment(running, now, DetectProgress.slotStart(running, name)) else base.speedFactor
        publish(base.copy(progress = null, progressAtMs = null, reports = 0, subStage = name, subStartedAtMs = now,
            floor = shown.coerceAtMost(MAX_FLOOR), speedFactor = factor))
    }

    /** "@progress <name> <part> [start]": the part of a stage of the app, or of a sub-stage of the stage that runs. */
    private fun progressLine(name: String, part: Double?, start: Boolean) {
        val running = state as? DetectState.Running ?: return
        val p = part?.coerceIn(0.0, 1.0) ?: return
        val now = nowMs()
        val stage = DetectStage.of(name)
        if (stage != null) {
            val base = if (stage != running.stage) nextStage(running, stage, now) else running
            // The bar never goes back: a line below the part that the bar shows now keeps that part as the floor.
            val shown = if (stage == running.stage && !start) DetectProgress.of(running, now).stepPart ?: 0.0 else 0.0
            // The own lines of a stage with sub-stages (court, ball) leave room for the sub-stages after them.
            val own = p * DetectProgress.ownShare(base, stage)
            if (start) {
                segmentStartMs = now
                segmentStartPart = own
            }
            publish(
                base.copy(
                    progress = own,
                    stageStartedAtMs = if (start) now else base.stageStartedAtMs,
                    progressAtStart = if (start) own else base.progressAtStart,
                    progressAtMs = now,
                    reports = if (start) 0 else base.reports + 1,
                    subStage = null,
                    floor = shown.coerceAtMost(MAX_FLOOR),
                ),
            )
            return
        }
        // A sub-stage: its part fills the rest of the bar of its stage after the floor. A sub-stage with no start line
        // (netmask) starts with its first progress line.
        if (running.subStage != name) {
            if (DetectProgress.SUB_STAGES[name] == null) return
            stageStart(name)
        }
        val sub = state as? DetectState.Running ?: return
        if (sub.subStage != name) return
        // A152: the part fills the slot of the sub-stage in the bar of its stage
        val value = DetectProgress.slotStart(sub, name) + DetectProgress.subShare(sub, name) * p
        publish(sub.copy(progress = maxOf(sub.floor, value).coerceAtMost(1.0), progressAtMs = now))
    }

    /** The state at the start of [stage]: the time of the stage that ended goes into the speed factor. */
    private fun nextStage(running: DetectState.Running, stage: DetectStage, now: Long): DetectState.Running {
        val factor = closeSegment(running, now, 1.0)
        segmentStartPart = 0.0
        return running.copy(stage = stage, progress = null, stageStartedAtMs = now, progressAtStart = null, progressAtMs = null,
            reports = 0, subStage = null, floor = 0.0, speedFactor = factor)
    }

    /** The clock of the progress (tests can set it). */
    internal var nowMs: () -> Long = System::currentTimeMillis

    /** A134: a guarded run with no line for this long fails (the guard prints a line each 30 s). */
    internal var silenceLimitMs: Long = 5 * 60_000L

    @Volatile
    private var lastLineMs = 0L

    @Volatile
    private var silent = false

    /** Feeds one line of the script, as the run does (tests). */
    internal fun feed(line: String) {
        val script = ScriptLine.parse(line) ?: return
        val args = script.args
        when (script.kind) {
            "@stage" -> stageLine(args)
            "@progress" -> progressLine(args.getOrNull(0).orEmpty(), args.getOrNull(1)?.toDoubleOrNull(), args.getOrNull(2) == "start")
        }
    }

    /** Sets the state of a run (tests). */
    internal fun setRunning(running: DetectState.Running) {
        endedSeconds = 0.0
        endedReference = 0.0
        segmentStartMs = running.stageStartedAtMs
        segmentStartPart = 0.0
        publish(running)
    }

    private fun publish(next: DetectState) {
        state = next
        listeners.forEach { listener -> runCatching { listener(next) }.onFailure { logger.warn(it) { "Detection listener failed" } } }
    }
}
