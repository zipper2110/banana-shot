package org.litvin.autodetect.rough

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.ApplicationLayout
import org.litvin.RuntimeLayout
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectFeed
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectProblem
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.DetectVideo
import org.litvin.autodetect.VideoIdentity
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread
import kotlin.math.ceil
import kotlin.math.floor

/**
 * A191: the Rough level in the app, with no Python ([DetectEngine]). It runs [RoughPipeline] (ffprobe and ffmpeg as
 * separate processes, DINOv2 in ONNX Runtime, the rally model in Kotlin) and writes `result.json` version 2 with the
 * rows of `rallies` (start, end, kind "rally", prob), as `detect.py` with no ball pass. [DetectImport] reads it.
 *
 * - [modelDir]: the folder of [RoughPipeline.DINO_FILE] and [RoughPipeline.RALLY_FILE] ([defaultModelDir]).
 * - [workRoot]: the work folders of the runs (result.json and run.log of each run).
 * - The match range of the settings limits the rows (as `detect.match_range`: whole seconds, at least 10 s). The
 *   threshold of the settings is not used: the Rough rows have their own limits ([RoughRows]).
 * - A run saves the results of each done stage, and the DINO rows of the image stage in chunks of about 1 min, in the
 *   folder [RoughResume.FOLDER] of the work folder. A new run in the same work folder ("Continue the run", "Try again")
 *   skips the done stages ("@stage <code> skip") and continues the image stage after the last saved chunk ("@progress
 *   image <part> start"). The rally stage and the serve step always run again. "Erase and start over" deletes the work
 *   folder, and with it the saved results.
 * - The work folder gets the files that [org.litvin.ui.tabs.points.detect.EarlierRun] reads, as `detect.py` writes
 *   them: `run.log` with the lines `@stage <code> start|done`, `@progress <code> <part>`, `@result <file>` and
 *   `@error <text>`; `stage_times.json` (the seconds of each stage); `settings.json` with the match range and the
 *   deep search choice (B-83). A stop
 *   writes no `@error` line, so the run is "stopped", not "failed". The stack trace of a fault goes to `error.log`.
 * - B-83 (the user, 2026-12-22: on for everyone, no setting): with a [deepEngine], the deep search stage
 *   ([RoughDeepStage]) runs in each run after the serve step. Its finds go into `result.json` "deepSearch"
 *   ([org.litvin.autodetect.DeepSearchRecord]); the rows stay. A fault of the stage keeps the result of the run. The
 *   property [DEEP_PROPERTY] = "off" turns the stage off (tests and support only): then the run and its result are as
 *   before B-83. A continued run of an older version has no saved deep parts, so the stage runs in full.
 */
class OnnxRoughRunner(
    private val modelDir: File,
    private val workRoot: File,
    private val ffmpeg: String,
    private val ffprobe: String,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
    /**
     * B-83: the deep search engine (S5, [RoughDeepSearch]), or null: the runner has no deep search stage. The default:
     * the engine when its model files are there.
     */
    private val deepEngine: DeepSearchEngine? = DeepSearchEngine.of(ffmpeg, ffprobe, modelDir, threads),
    /**
     * B-85: the self-test times of the models on the GPU of the next run ([OrtSelector.speeds]), for the estimate
     * ([speed]). It never waits; an empty map gives the CPU estimate.
     */
    private val speeds: () -> Map<String, OrtSelector.Speed> = { OrtSelector.app().speeds() },
    /** B-85: the next run uses or tests a GPU ([OrtSelector.gpuNext]): a model with no self-test gets a careful ratio. */
    private val gpuNext: () -> Boolean = { OrtSelector.app().gpuNext() },
    /** The reads of a video file use the GPU decode on this PC ([RoughMedia.gpuDecode]): the estimate uses [GPU_DECODE]. */
    private val gpuDecode: (File) -> Boolean = { RoughMedia(ffmpeg, ffprobe).gpuDecode(it) },
    /** B-84: reads the saved self-tests again for [speeds], after a self-test of this run (0.5 s: it reads the models). */
    private val readSpeeds: () -> Unit = { OrtSelector.app().preview(detectionModels(modelDir)) },
    /** The real count of the cores ([ProcessorCores.count]) for the estimate; null: the rule of [RoughImage.cores]. */
    private val realCores: () -> Int? = { null },
) : DetectEngine {
    private val logger = KotlinLogging.logger {}
    /** The state of the run (internal: the tests set its clock). */
    internal val feed = DetectFeed()

    /** The cores for the estimate only: the threads of the models stay with [RoughImage.ortThreads] and [poseThreads]. */
    private val estimateCores: Int by lazy { realCores() ?: RoughImage.cores(threads) }

    @Volatile
    private var stopped = false

    override val state: DetectState get() = feed.state

    override fun listen(listener: (DetectState) -> Unit): () -> Unit = feed.listen(listener)

    /** True when both model files are there. */
    fun isAvailable(): Boolean = File(modelDir, RoughPipeline.DINO_FILE).isFile && File(modelDir, RoughPipeline.RALLY_FILE).isFile

    @Synchronized
    override fun start(
        projectDir: File,
        workName: String,
        video: File,
        settings: DetectSettings,
        videoSeconds: Double?,
        rangeMs: LongRange?,
    ): Boolean = startRun(projectDir, workName, DetectVideo.of(video), settings, videoSeconds, rangeMs)

    /** Item 29: this runner takes a video of several files. */
    override val supportsSeveralFiles: Boolean get() = true

    /**
     * Item 29: starts a run for [video], one file or the files of a match ([DetectVideo]). A video of one file runs as
     * [start] with that file. The rows are in seconds of the project timeline ([DetectVideo.Part.offsetMs]).
     */
    @Synchronized
    override fun start(
        projectDir: File,
        workName: String,
        video: DetectVideo,
        settings: DetectSettings,
        videoSeconds: Double?,
        rangeMs: LongRange?,
    ): Boolean = startRun(projectDir, workName, video, settings, videoSeconds, rangeMs)

    @Synchronized
    private fun startRun(
        projectDir: File,
        workName: String,
        video: DetectVideo,
        settings: DetectSettings,
        timelineSeconds: Double?,
        rangeMs: LongRange?,
    ): Boolean {
        if (isRunning) return false
        stopped = false
        val work = File(workRoot, workName).apply { mkdirs() }
        // the decode of the last estimate (the same video: the Start button shows it); no ffprobe on this thread
        val seconds = readSeconds(rangeMs, timelineSeconds)
        deepGap = null
        // B-83: a run with "Look for missed points" off has no deep search step (no weight, so no step in the list)
        val weights = stageWeights.filterKeys { settings.deepSearch || it != DetectStage.DEEP }
        feed.begin(DetectState.Running(projectDir, videoSeconds = seconds, ballPass = false,
            weights = rangeWeights(weights, rangeMs, timelineSeconds)))
        thread(name = "rough-run", isDaemon = true) { run(projectDir, work, video, settings, rangeMs, timelineSeconds) }
        return true
    }

    /**
     * B-83: the gap seconds that the deep search of this run reads, or null when the rows are not known yet: before the
     * serve step the real gaps x [SEARCHED_SHARE], after it the searched gaps ([deepGapSeconds]).
     */
    private var deepGap: Double? = null

    /**
     * The step costs of the decode of the last estimated or run video ([CPU_DECODE] or [GPU_DECODE]): the stage weights
     * of the progress ([stageWeights]) use them.
     */
    @Volatile
    private var costs: DecodeCosts = CPU_DECODE

    /** The step costs for [file]: [GPU_DECODE] when its reads use the GPU decode, else [CPU_DECODE] (also on a fault). */
    private fun costsOf(file: File): DecodeCosts = if (runCatching { gpuDecode(file) }.getOrDefault(false)) GPU_DECODE else CPU_DECODE

    /**
     * B-84: the models of the stage [code] are open: its clock starts again ([DetectFeed.loaded]). When a self-test ran
     * in this load, the measured speeds give the times of the later stages ([DetectFeed.deviceWeights]). With no
     * self-test and with no GPU, the weights stay as they are. A fault here changes only the time left, never the run.
     */
    internal fun modelsOpen(code: String, rangeMs: LongRange?, timelineSeconds: Double?) {
        try {
            val names = detectionModels(modelDir).map { it.name }
            val own = if (code == RoughPipeline.IMAGE) names.take(1) else names.drop(1)
            // a model with no times, or on the CPU before this run (a "too slow" that this run tested again)
            if (own.any { speeds()[it]?.let { s -> s.ratio >= 1.0 } != false }) runCatching(readSpeeds).onFailure { logger.warn(it) { "The self-test times are not read" } }
            feed.loaded(code)
            val video = readSeconds(rangeMs, timelineSeconds)?.takeIf { it > 0 } ?: return
            val gap = deepGap?.let { mapOf(DetectStage.DEEP to it * costs.deepGap * speed().deep / video) } ?: emptyMap()
            feed.deviceWeights(rangeWeights(stageWeights, rangeMs, timelineSeconds) + gap)
        } catch (e: Exception) {
            logger.warn(e) { "The time left does not use the self-test" }
        }
    }

    /**
     * The run time on this computer: the seconds of the video times the measured cost of one second
     * ([SECONDS_PER_VIDEO_SECOND]; 95 % of it the image stage), and the serve step scaled by the cores ([DeviceSpeed]).
     * The Rough part is not scaled by the threads (E491: DINOv2 runs on 4 to 6 threads, [RoughImage.ortThreads], and took
     * the same time with 4 and 16 threads; before, 16 / threads showed the Mac M1 run 3 times too long, E456).
     * With a match range, the image stage reads only the range and [RoughPipeline.MARGIN_S] s at each edge, and one
     * picture pair each [RoughPipeline.SAMPLE_S] s outside them ([OUTSIDE_SECONDS]; S5 range-only read, option B). The serve
     * step works only on the rows of the range ([readSeconds]). Null when the length of the video and the range are not
     * known.
     */
    /**
     * A197: the stage times of [DecodeCosts.stageSeconds] on this computer (the same rule of the cores as [estimateSeconds]),
     * with the decode of the last estimated or run video ([costs]).
     */
    override val stageWeights: Map<DetectStage, Double>
        get() {
            val c = costs
            val f = speed(c)
            return c.stageSeconds + mapOf(DetectStage.IMAGE to c.image * f.image) +
                (if (RoughServeStage.available(modelDir)) mapOf(DetectStage.SERVE to c.serve * f.serve) else emptyMap()) +
                (if (deepRuns()) mapOf(DetectStage.DEEP to c.deep * f.deep) else emptyMap())
        }

    /**
     * B-85: the factors of the stages for the device of the next run and the cores of this computer ([DeviceSpeed.of]).
     * The CPU times count for no saved self-test and for no answer yet of [gpuPreview].
     */
    internal fun speed(c: DecodeCosts = costs): DeviceSpeed =
        DeviceSpeed.of(runCatching(speeds).getOrDefault(emptyMap()), runCatching { detectionModels(modelDir).map { it.name } }.getOrDefault(emptyList()),
            runCatching(gpuNext).getOrDefault(false), c, coreFactor(estimateCores))

    /** B-83: the deep search stage runs: the runner has the engine, and [DEEP_PROPERTY] is not "off". */
    fun deepRuns(): Boolean = deepEngine != null && System.getProperty(DEEP_PROPERTY) != "off"

    /** The serve step and, with [deep], the deep search ([deepRuns]) for one second of read video, on the device of [f]. */
    private fun afterRowsSeconds(f: DeviceSpeed, deep: Boolean, c: DecodeCosts): Double =
        (if (RoughServeStage.available(modelDir)) c.serve * f.serve else 0.0) + (if (deep && deepRuns()) c.deep * f.deep else 0.0)

    override fun estimateSeconds(video: File, rangeMs: LongRange?): Double? = estimateFile(video, rangeMs, deep = true)

    /**
     * The estimate for one file, with or without the deep search ([deep]). [knownSeconds]: the length of the file when the
     * caller knows it (a part of [DetectVideo]); else ffprobe.
     */
    private fun estimateFile(video: File, rangeMs: LongRange?, deep: Boolean, knownSeconds: Double? = null): Double? {
        val total = knownSeconds ?: videoSeconds(video)
        val c = costsOf(video).also { costs = it }
        val read = readSeconds(rangeMs, total) ?: return null
        // B-83: the deep search, as the serve step, for the read seconds
        val f = speed(c)
        return read * (c.perVideoSecond * f.rough + afterRowsSeconds(f, deep, c)) + outsideSeconds(read, total)
    }

    /** B-85: the GPU of the next run, for the UI ([Companion.gpuPreview] with the models of this runner). */
    override fun gpuPreview(): CompletableFuture<OrtSelector.Preview> = Companion.gpuPreview(modelDir)

    /** B-83: the estimate of a run with or without the deep search (the setting "Look for missed points"). */
    override fun estimateSeconds(video: DetectVideo, rangeMs: LongRange?, deepSearch: Boolean): Double? =
        estimateVideo(video, rangeMs, deepSearch)

    /**
     * Item 29: the run time for [video]. For several files: the read seconds of each file that the match range touches
     * (the match range and the margins inside the file) times the cost of one second, the time for the seconds outside
     * them ([outsideSeconds]), and the serve step for the read seconds (as for one file; before, the serve step was not counted: m1015
     * in 2 files, 601 s, "about 3 min" for a run of 270 s with 79 s of serve step). Null when the length of a counted
     * file is not known.
     */
    override fun estimateSeconds(video: DetectVideo, rangeMs: LongRange?): Double? = estimateVideo(video, rangeMs, deep = true)

    private fun estimateVideo(video: DetectVideo, rangeMs: LongRange?, deep: Boolean): Double? {
        video.parts.singleOrNull()?.let { return estimateFile(it.file, rangeMs, deep, it.durationMs.takeIf { d -> d > 0 }?.let { d -> d / 1000.0 }) }
        var sum = 0.0
        var first: DecodeCosts? = null
        for (p in video.parts) {
            if (rangeMs != null && !(p.offsetMs < rangeMs.last && p.endMs > rangeMs.first)) continue
            val length = p.durationMs.takeIf { it > 0 }?.let { it / 1000.0 } ?: videoSeconds(p.file) ?: return null
            val (from, to) = RoughPipeline.window(rangeMs?.let { it.first / 1000.0..it.last / 1000.0 }, p.offsetMs / 1000.0,
                ceil(length - 1e-9).toInt())
            val read = minOf(length, (to - from).toDouble())
            // each file with the costs of its decode (a file of another format can need the CPU decode)
            val c = costsOf(p.file).also { if (first == null) first = it }
            val f = speed(c)
            sum += read * (c.perVideoSecond * f.rough + afterRowsSeconds(f, deep, c)) + outsideSeconds(read, length)
        }
        first?.let { costs = it }
        return sum
    }

    /** The length of the video from ffprobe (format duration), or null. */
    private fun videoSeconds(video: File): Double? = runCatching {
        val p = ProcessBuilder(ffprobe, "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", video.absolutePath)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val text = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        text.toDoubleOrNull()
    }.getOrNull()

    /** Stops the run: the stages see the flag, and the ffprobe and ffmpeg processes end at once (a read that waits ends). */
    override fun stop() {
        stopped = true
        if (isRunning) RoughMedia.stopAll()
    }

    @Synchronized
    override fun reset() {
        if (!isRunning) feed.idle()
    }

    private fun run(projectDir: File, work: File, video: DetectVideo, settings: DetectSettings, rangeMs: LongRange?, timelineSeconds: Double?) {
        val parts = video.single?.let { listOf(RoughPipeline.Part(it, 0.0)) }
            ?: video.parts.map { RoughPipeline.Part(it.file, it.offsetMs / 1000.0, it.durationMs.takeIf { d -> d > 0 }?.let { d -> d / 1000.0 }) }
        val log = RunLog(work)
        val t0 = System.nanoTime()
        var stage = ""
        var ended = false
        try {
            log.begin(rangeMs, settings.deepSearch)
            if (!writable(work)) throw DetectProblem(DetectErrors.workFolder(work))
            if (!isAvailable()) throw DetectProblem(DetectErrors.noModels(modelDir))
            // before the media and the sound stages, so that an old C++ runtime stops the run at once
            CppRuntime.check()
            nativePath()
            // a missing Windows file (the C++ runtime, for example) stops the run here, with the same text each time
            OrtLoad.check()
            // the decode of this video for the time left (the start used the decode of the last estimate)
            parts.firstOrNull()?.let { costs = costsOf(it.video) }
            var range: Pair<Int, Int>? = null
            val onProgress = { name: String, part: Double ->
                if (name != stage) {
                    if (stage.isNotEmpty()) {
                        feed.stageDone(stage, null)
                        log.stageDone(stage)
                    }
                    stage = name
                    feed.stageStart(name)
                    log.stageStart(name)
                }
                if (part < 1.0) {
                    feed.progress(name, part)
                    log.progress(name, part)
                } else {
                    feed.stageDone(name, null)
                    log.stageDone(name)
                    stage = ""
                }
            }
            val result = RoughPipeline(ffmpeg, ffprobe, modelDir, threads).run(
                parts,
                rangeOf = { n -> matchRange(rangeMs, n).also { range = it }?.let { it.first.toDouble()..it.second.toDouble() } },
                progress = onProgress,
                part = { index, count ->
                    if (count > 1) {
                        log.line("@file ${index + 1} $count")
                        feed.filePart(index + 1, count)
                    }
                },
                cancel = { stopped },
                resume = RoughResume(File(work, RoughResume.FOLDER)),
                skipped = { code ->
                    feed.stageSkip(code)
                    log.line("@stage $code skip")
                },
                resumed = { code, part ->
                    feed.progress(code, part, start = true)
                    log.line("@progress $code ${"%.3f".format(Locale.ROOT, part)} start")
                },
                loaded = { code -> modelsOpen(code, rangeMs, timelineSeconds) },
            )
            val input = serveInputOf(settings)
            // B-83: the rows are known, so the deep search time comes from the real gaps (the remaining time). The serve
            // step gives the reads that show the complete gaps, so before it the usual share of the gaps counts
            fun gapTime(seconds: Double?) {
                deepGap = seconds
                seconds?.let { feed.stageSeconds(DetectStage.DEEP, it * costs.deepGap * speed().deep) }
            }
            gapTime(deepGapSeconds(result, range, input, settings.deepSearch)?.let { it * SEARCHED_SHARE })
            var serveSeconds: Double? = null
            var serveFailed = false
            val serve = if (RoughServeStage.available(modelDir) && result.rows.isNotEmpty()) {
                val t = System.nanoTime()
                onProgress(RoughServeStage.SERVE, 0.0)
                val files = result.parts.filter { it.used }.map { RoughServeStage.FileRef(it.video, it.startS, it.seconds, it.probe) }
                try {
                    val opened = firstCall { modelsOpen(RoughServeStage.SERVE, rangeMs, timelineSeconds) }
                    RoughServeStage(ffmpeg, ffprobe, modelDir, poseThreads(threads))
                        .run(result.rows, files, input.doubles, input.court, { opened(); onProgress(RoughServeStage.SERVE, minOf(0.99, it)) }, { stopped })
                } catch (e: Exception) {
                    // a fault of the serve step keeps the rows: they get no server and no side, and a warning
                    if (stopped || e is InterruptedException) throw e
                    logger.warn(e) { "Serve step failed" }
                    log.text("serve step failed: ${e.stackTraceToString()}")
                    serveFailed = true
                    null
                }.also {
                    onProgress(RoughServeStage.SERVE, 1.0)
                    serveSeconds = (System.nanoTime() - t) / 1e9
                    it?.let { o -> log.text("serve second pass (E496): ${o.secondPass} rows, ${o.secondRead} with a sure serve") }
                }
            } else null
            // B-83: the deep search after the serve step, with the time of the gaps that it searches
            gapTime(deepGapSeconds(result, range, input, settings.deepSearch, serve))
            val deepStart = System.nanoTime()
            val deep = deepStep(settings, result, serve, range, File(File(work, RoughResume.FOLDER), "deep"), input, onProgress, log::text,
                firstCall { modelsOpen(RoughDeepStage.DEEP, rangeMs, timelineSeconds) })
            val deepSeconds = deep?.let { (System.nanoTime() - deepStart) / 1e9 }
            // the last GPU work of the run ended, and the app did not stop
            OrtSelector.app().runEnded()
            val file = File(work, "result.json")
            DetectJson.mapper.writerWithDefaultPrettyPrinter().writeValue(file, resultJson(video.files[0], work, settings, result, range,
                (System.nanoTime() - t0) / 1e9, video.identity(), serve, input, serveSeconds, RoughServeStage.available(modelDir), serveFailed,
                deep, deepSeconds))
            val folder = File(projectDir, DetectImport.FOLDER).apply { mkdirs() }
            val copy = file.copyTo(File(folder, "result-${LocalDateTime.now().format(DetectImport.STAMP)}.json"), overwrite = true)
            log.text("rough run: ${result.rows.size} rows, ${result.seconds} s of video, stages ${result.stageSeconds}")
            log.line("@result ${copy.absolutePath}")
            feed.finished(projectDir, copy)
            ended = true
        } catch (e: Throwable) {
            val stop = stopped || e is InterruptedException
            val message = if (stop) null else runCatching { DetectErrors.of(e, work, stage) }.getOrDefault(DetectErrors.MEMORY)
            if (stop) {
                log.text("rough run stopped")
            } else {
                runCatching { logger.warn(e) { "Rough run failed" } }
                log.error(e, message!!)
            }
            feed.failed(projectDir, message, log.file.takeIf { it.isFile }, video.files)
            ended = true
        } finally {
            // the wizard never waits for a run that has ended (a fault in the catch block above, for example no memory)
            if (!ended) feed.failed(projectDir, DetectErrors.MEMORY.takeIf { !stopped }, null, video.files)
        }
    }

    /**
     * B-83: the deep search stage of a run with [settings] after the serve step ([serve]; null: it did not run) on the
     * rows of [result] inside the match [range]: null when it does not run ([deepRuns] false: no engine, or the
     * property is off). [resumeFolder] keeps the done parts for "Continue the run". [progress] gets (stage,
     * part) as the progress of the pipeline. A stop throws; another fault keeps the rows, and the record says that the
     * deep search failed ([text] gets the stack trace and the counts).
     */
    /**
     * B-83: the gap seconds that the deep search reads in the run [result] ([RoughDeepSearch.gaps]) with the serve reads
     * [serve]; null: before the serve step, or it did not run (then all gaps). Null when the stage does not run. Only for
     * the time estimate: a fault gives null.
     */
    internal fun deepGapSeconds(
        result: RoughPipeline.Result, range: Pair<Int, Int>?, input: RoughServeInput, deep: Boolean = true, serve: RoughServeStage.Output? = null,
    ): Double? {
        if (!deep || !deepRuns()) return null
        return runCatching {
            val files = result.parts.filter { it.used }.map { RoughServeStage.FileRef(it.video, it.startS, it.seconds, it.probe) }
            val r1 = RoughDeepStage.r1Rows(result.rows, result.rows, RoughDeepStage.curveOf(curveJson(result)), range)
            RoughDeepSearch.gaps(RoughDeepSearch.Input(files, result.rows, serve, r1, input.doubles,
                range?.let { it.first.toDouble()..it.second.toDouble() })).searched.sumOf { it.t1 - it.t0 }
        }.getOrNull()
    }

    internal fun deepStep(
        settings: DetectSettings,
        result: RoughPipeline.Result,
        serve: RoughServeStage.Output?,
        range: Pair<Int, Int>?,
        resumeFolder: File?,
        input: RoughServeInput,
        progress: (String, Double) -> Unit,
        text: (String) -> Unit = {},
        opened: () -> Unit = {},
    ): org.litvin.autodetect.DeepSearchRecord? {
        // B-83: the setting "Look for missed points" off: no deep search stage
        val engine = deepEngine?.takeIf { deepRuns() && settings.deepSearch } ?: return null
        progress(RoughDeepStage.DEEP, 0.0)
        val files = result.parts.filter { it.used }.map { RoughServeStage.FileRef(it.video, it.startS, it.seconds, it.probe) }
        val kept = result.rows.filterIndexed { i, _ -> serve == null || i !in serve.removed }
        val r1 = RoughDeepStage.r1Rows(result.rows, kept, RoughDeepStage.curveOf(curveJson(result)), range)
        val to = range?.second?.toDouble() ?: result.timelineSeconds
        // the video files and the court of the settings; the engine adds its input and its version (S5)
        val key = result.parts.joinToString(";") { "${VideoIdentity.of(it.video)},${it.startS}" } + "|" +
            (settings.court?.joinToString(";") { c -> c.joinToString(",") } ?: "")
        val record = try {
            val output = engine.run(
                RoughDeepSearch.Input(files, result.rows, serve, r1, input.doubles, range?.let { it.first.toDouble()..it.second.toDouble() }),
                { opened(); progress(RoughDeepStage.DEEP, minOf(0.99, it)) }, { stopped }, resumeFolder, key,
            )
            text(RoughDeepStage.logLine(output))
            RoughDeepStage.record(output, RoughDeepStage.finds(output, result.rows, r1, to))
        } catch (e: Throwable) {
            // a fault of the deep search (also an Error, for example no memory) never loses the points of the run: the
            // result has no finds, the record says that it failed, and the log has a warning. A stop stops the run.
            if (stopped || e is InterruptedException) throw e
            runCatching { logger.warn(e) { "Deep search failed" } }
            text("deep search failed: ${e.stackTraceToString()}")
            org.litvin.autodetect.DeepSearchRecord(ran = false, engine = RoughDeepStage.ENGINE, failed = true)
        }
        progress(RoughDeepStage.DEEP, 1.0)
        return record
    }

    /** The first progress of the serve step and of the deep search comes when their models are open: [body] runs then, once. */
    private fun firstCall(body: () -> Unit): () -> Unit {
        var done = false
        return { if (!done) { done = true; body() } }
    }

    /** True when the run can write a file into [work] (the folder exists, there is write access, the disk is not full). */
    private fun writable(work: File): Boolean = runCatching {
        val probe = File(work, ".write-check")
        probe.writeText("")
        probe.delete()
    }.isSuccess

    /** The files of the work folder that the wizard reads (see the class comment). Faults of these files are ignored. */
    private class RunLog(private val work: File) {
        val file = File(work, "run.log")
        private val times = linkedMapOf<String, Double>()
        private val started = HashMap<String, Long>()
        private var lastPart = -1.0

        /**
         * The start of a run: `settings.json` gets the match range (no key: the full video) and, B-83, the choice
         * "deepSearch", so that "Continue the run" keeps the choice of the run ([org.litvin.ui.tabs.points.detect.EarlierRun]).
         */
        fun begin(rangeMs: LongRange?, deepSearch: Boolean) = safe {
            file.writeText("")
            val settings = File(work, "settings.json")
            DetectJson.mapper.writeValue(settings, linkedMapOf<String, Any>().apply {
                rangeMs?.let { put("range", listOf(it.first / 1000.0, it.last / 1000.0)) }
                put("deepSearch", deepSearch)
            })
            File(work, "stage_times.json").delete()
            File(work, "error.log").delete()
        }

        fun stageStart(code: String) {
            started[code] = System.nanoTime()
            lastPart = -1.0
            line("@stage $code start")
        }

        fun progress(code: String, part: Double) {
            if (part - lastPart < 0.01) return
            lastPart = part
            line("@progress $code ${"%.3f".format(java.util.Locale.ROOT, part)}")
        }

        fun stageDone(code: String) {
            val t = started.remove(code) ?: return
            line("@stage $code done")
            times[code] = Math.round((System.nanoTime() - t) / 1e8) / 10.0
            safe { DetectJson.mapper.writeValue(File(work, "stage_times.json"), times) }
        }

        /** The fault [e] of the run: its stack trace to error.log, and the "@error" line with [message] (an error code or a text). */
        fun error(e: Throwable, message: String) {
            safe { File(work, "error.log").writeText(e.stackTraceToString()) }
            line("@error ${message.replace('\n', ' ')}")
        }

        fun text(text: String) = line(text)

        fun line(text: String) = safe { file.appendText(text + "\n") }

        private fun safe(block: () -> Unit) {
            runCatching(block)
        }
    }

    internal fun resultJson(
        video: File,
        work: File,
        settings: DetectSettings,
        r: RoughPipeline.Result,
        range: Pair<Int, Int>?,
        totalSeconds: Double,
        videoId: String = VideoIdentity.of(video),
        serve: RoughServeStage.Output? = null,
        serveInput: RoughServeInput = RoughServeInput(),
        serveSeconds: Double? = null,
        serveModels: Boolean = true,
        serveFailed: Boolean = false,
        deep: org.litvin.autodetect.DeepSearchRecord? = null,
        deepSeconds: Double? = null,
    ): Map<String, Any?> = linkedMapOf(
        "version" to 2,
        "video" to video.absolutePath,
        "videoId" to videoId,
        "work" to work.absolutePath,
        // item 29: for several files, the end of the last file on the timeline in whole seconds (up), as DetectResult reads
        // an Int; the rows are in timeline seconds
        "videoSeconds" to if (r.parts.size > 1) ceil(r.timelineSeconds - 1e-9).toInt() else r.seconds,
        "settings" to linkedMapOf(
            "ballPass" to false,
            "level" to settings.effectiveLevel.code,
            "threshold" to DetectSettings.RUN_THRESHOLD,
            "shortPoints" to DetectSettings.RUN_SHORT_POINTS,
            "format" to if (serveInput.doubles) "doubles" else "singles",
        ) + (range?.let { mapOf("range" to listOf(it.first.toDouble(), it.second.toDouble())) } ?: emptyMap()),
        "range" to range?.let { listOf(it.first.toDouble(), it.second.toDouble()) },
        "machine" to "app",
        "rallyModel" to RALLY_MODEL,
        "engine" to ENGINE,
        "cache" to mapOf("ballFile" to null, "stageKeys" to mapOf("rallies" to "$ENGINE:$RALLY_MODEL")),
        "stageSeconds" to (r.stageSeconds + (serveSeconds?.let { mapOf(RoughServeStage.SERVE to it) } ?: emptyMap()) +
            (deepSeconds?.let { mapOf(RoughDeepStage.DEEP to it) } ?: emptyMap()))
            .mapValues { Math.round(it.value * 10) / 10.0 },
        "thisRunSeconds" to Math.round(totalSeconds * 10) / 10.0,
        "created" to LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT)),
        "partial" to false,
        "format" to formatJson(serveInput.doubles, serve),
        "warnings" to r.silentParts.map { "$NO_SOUND_WARNING ${it.video.name}" } +
            (if (serveFailed) listOf(DetectErrors.SERVE_FAILED) else serveWarnings(r.rows.size, serve, serveInput.doubles, serveModels)),
        "rallies" to ralliesJson(r.rows, serve),
        "removedRows" to removedJson(r.rows, serve),
        "curve" to curveJson(r),
        "model" to modelId,
    ) + (if (r.parts.size > 1) mapOf("parts" to r.parts.map { partJson(it) }) else emptyMap()) +
        (courtJson(serve)?.let { mapOf("court" to it) } ?: emptyMap()) +
        // B-83: only a run with the deep search has the record (the setting off: the result of before)
        (deep?.let { mapOf("deepSearch" to deepJson(it)) } ?: emptyMap())

    /** B-83: the record of the deep search in result.json (the times in s with 3 decimals). */
    internal fun deepJson(d: org.litvin.autodetect.DeepSearchRecord): Map<String, Any?> = linkedMapOf(
        "ran" to d.ran,
        "engine" to d.engine,
        "failed" to d.failed,
        "gaps" to d.gaps,
        "gapSeconds" to d.gapSeconds,
        "skippedGaps" to d.skippedGaps,
        "skippedSeconds" to d.skippedSeconds,
        "finds" to d.finds.map { f ->
            fun s(v: Double?) = v?.let { Math.round(it * 1000) / 1000.0 }
            linkedMapOf("toss" to s(f.toss), "end" to s(f.end), "serverNear" to f.serverNear, "serveSide" to f.serveSide,
                "serveSure" to f.serveSure, "r1Start" to s(f.r1Start), "r1End" to s(f.r1End))
        },
    )

    /**
     * The rows of "rallies": each row with no serve step as before; with the serve step the rows that the fault rule
     * removed go, and each row gets "serverNear" (true, false or null), "serveSide" ("deuce", "ad" or null) and
     * "serveSure" (both known).
     */
    internal fun ralliesJson(rows: List<RoughRows.Row>, serve: RoughServeStage.Output?): List<Map<String, Any?>> =
        rows.indices.filter { serve == null || it !in serve.removed }.map { i ->
            val row = rows[i]
            val base = linkedMapOf<String, Any?>("start" to row.start, "end" to row.end, "kind" to "rally", "prob" to row.prob)
            serve?.serves?.getOrNull(i)?.let { s ->
                base["serverNear"] = s.near
                base["serveSide"] = s.side
                base["serveSure"] = s.sure
            }
            base
        }

    /**
     * The rows that the same-side fault rule removed (the first serve was a fault, E468): start, end, prob, the reason
     * "fault", the serve, and "next" = the index in "rallies" of the next row that stays (null: none). The review shows
     * them as declined rows that the user can bring back.
     */
    internal fun removedJson(rows: List<RoughRows.Row>, serve: RoughServeStage.Output?): List<Map<String, Any?>> {
        if (serve == null || serve.removed.isEmpty()) return emptyList()
        val kept = rows.indices.filter { it !in serve.removed }
        return serve.removed.sorted().map { i ->
            val s = serve.serves[i]
            val next = kept.indexOfFirst { it > i }.takeIf { it >= 0 }
            linkedMapOf("start" to rows[i].start, "end" to rows[i].end, "prob" to rows[i].prob, "reason" to "fault",
                "serverNear" to s.near, "serveSide" to s.side, "next" to next)
        }
    }

    /**
     * Item 31: the rally probability of each second that [RoughRows] segments (the label mode reads it for the "maybe"
     * rows). One list for each file that the run read; prob[i] is the second from + i of that file
     * ([RoughPipeline.PartInfo.from]: 0 with no match range, the start of the read seconds with a range), at
     * offsetMs = (file start + from) on the timeline (the time base of the rows); 3 decimals; a NaN second is null.
     */
    internal fun curveJson(r: RoughPipeline.Result): Map<String, Any?> {
        val read = r.parts.filter { it.used }
        val slices = if (read.isEmpty()) listOf(0L to r.prob.asList()) else {
            var k = 0
            read.map { p -> Math.round((p.startS + p.from) * 1000) to r.prob.asList().subList(k, k + p.read).also { k += p.read } }
        }
        return linkedMapOf(
            "stepS" to 1.0,
            "parts" to slices.map { (offset, prob) ->
                linkedMapOf("offsetMs" to offset, "prob" to prob.map { if (it.isNaN()) null else Math.round(it * 1000.0) / 1000.0 })
            },
        )
    }

    /**
     * Item 31: a short identity of the Rough model files: the first 12 hex digits of the SHA-256 of the SHA-256 values of
     * [RoughPipeline.DINO_FILE] and [RoughPipeline.RALLY_FILE] (in this order). Null when a file cannot be read.
     */
    internal val modelId: String? by lazy { modelId(modelDir) }

    /**
     * Item 29: one file of the match in result.json ([DetectVideo]): the path, the start and the length on the timeline in
     * ms, the identity, and if the run read it and if it has sound.
     */
    private fun partJson(p: RoughPipeline.PartInfo): Map<String, Any?> = linkedMapOf(
        "path" to p.video.absolutePath,
        "offsetMs" to Math.round(p.startS * 1000),
        "durationMs" to Math.round(p.lengthS * 1000),
        "videoId" to VideoIdentity.of(p.video),
        "read" to p.used,
        "sound" to p.hasAudio,
    )

    companion object {
        const val RALLY_MODEL = "basedelta"
        const val ENGINE = "onnx-rough-1"

        /**
         * The shortest match range that the runner takes, in seconds. The Match range step of the wizard uses this
         * limit too, so that a run never starts with a shorter range (the user, 2026-12-16: a range of 8 s failed at
         * each "Try again").
         */
        const val MIN_RANGE_SECONDS = 10

        /** Item 31: see [modelId]. */
        internal fun modelId(modelDir: File): String? = runCatching {
            fun sha(bytes: (java.security.MessageDigest) -> Unit) =
                java.security.MessageDigest.getInstance("SHA-256").also(bytes).digest()
            val parts = listOf(RoughPipeline.DINO_FILE, RoughPipeline.RALLY_FILE).map { name ->
                sha { md -> File(modelDir, name).inputStream().use { input ->
                    val buf = ByteArray(1 shl 16)
                    while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
                } }
            }
            java.util.HexFormat.of().formatHex(sha { md -> parts.forEach { md.update(it) } }).substring(0, 12)
        }.getOrNull()

        /** Item 29: the start of the warning for a file with no sound; the file name follows. */
        const val NO_SOUND_WARNING = "no sound in"

        /**
         * The serve step of a doubles match found no ok court at any row (the court of each file comes from the
         * detection, E472; the project court is only a start court): the rows get no server and no side.
         */
        const val NO_COURT_WARNING = "doubles: the court was not found: no server and serve side"

        /** The serve models (the pose models) are not there: the serve step does not run, the rows get no server and side. */
        const val NO_SERVE_MODELS_WARNING = "no serve models: no server and serve side"

        /**
         * The start of the warning for a doubles match whose serve step found an ok court at fewer than half of the rows
         * (the user's Set 3, 2026-12-18: a low camera behind the near baseline, the court at 5 of 49 rows, no sure serve,
         * so the review did not ask for the first server). The counts follow: "<found> of <rows>".
         */
        const val FEW_COURTS_WARNING = "doubles: the court was found at few rows:"

        /**
         * E493 and the user decision "Singles or doubles": the format of the run ("chosen": the settings; the serve step
         * uses it) and the format that the people show ("seen", [RoughServe.seenFormat]; null with no serve step or too
         * few row starts), the share of the row starts with 2 or more far people, and the count of row starts used.
         */
        internal fun formatJson(doubles: Boolean, serve: RoughServeStage.Output?): Map<String, Any?> = linkedMapOf(
            "chosen" to if (doubles) DetectSettings.FORMAT_DOUBLES else DetectSettings.FORMAT_SINGLES,
            "seen" to serve?.seen,
            "share" to serve?.let { Math.round(it.doublesShare * 1000) / 1000.0 },
            "rows" to (serve?.voteRows ?: 0),
        )

        /**
         * The serve warnings of a result with [rows] rows: [NO_SERVE_MODELS_WARNING] when the serve models are not there
         * ([models] false); [NO_COURT_WARNING] for a doubles match ([doubles]) when the serve step found no ok court at any
         * row; [FEW_COURTS_WARNING] with the counts when it found an ok court at fewer than half of the rows. Before, the
         * court warning came for each doubles match with no project court, also when the serve step found the court by
         * itself (S2 window check, m1016: 39 of 60 rows with a server).
         */
        /**
         * Detection steps (S4, the author 2026-12-18): the rows with an ok court ("found") and the rows that the serve
         * step checked ("rows"), the same counts as [serveWarnings], for the analytics. Null when the serve step has no
         * court rows (singles): then the result has no "court" field.
         */
        internal fun courtJson(serve: RoughServeStage.Output?): Map<String, Int>? =
            serve?.courts?.takeIf { it.isNotEmpty() }?.let { courts -> mapOf("found" to courts.count { it != null }, "rows" to courts.size) }

        internal fun serveWarnings(rows: Int, serve: RoughServeStage.Output?, doubles: Boolean, models: Boolean): List<String> {
            if (rows == 0) return emptyList()
            if (!models) return listOf(NO_SERVE_MODELS_WARNING)
            if (serve == null || !doubles) return emptyList()
            val found = serve.courts.count { it != null }
            return when {
                found == 0 -> listOf(NO_COURT_WARNING)
                found * 2 < serve.courts.size -> listOf("$FEW_COURTS_WARNING $found of ${serve.courts.size}")
                else -> emptyList()
            }
        }

        /**
         * The threads of the pose models (the serve step): the cores of [threads] logical processors ([RoughImage.cores]),
         * at most 8. On the PC with 16 logical processors 16 threads took 3.1 s for each picture, 8 threads 1.2 s (E468).
         * Apple silicon has no SMT: all logical processors. Before, the M1 (8 cores) got 4 threads; on the PC 4 threads
         * took 4.44 s for each row and 8 threads 3.26 s, with byte-equal people (S5 P1, m1116, 46 rows).
         */
        internal fun poseThreads(
            threads: Int,
            os: String = System.getProperty("os.name").orEmpty(),
            arch: String = System.getProperty("os.arch").orEmpty(),
        ): Int = RoughImage.cores(threads, os, arch).coerceIn(1, 8)

        /**
         * The run time for one second of video with the E491 thread rule ([RoughImage.ortThreads]), not scaled by the
         * threads: E454 (the dev PC, 8 cores, 16 logical processors; 5 lab videos, 0.29 to 0.33 s before the rule) times
         * the E492 ratio 0.70 (the m1020 clip of 900 s on the same day: before the rule 326 s and 320 s, with the rule
         * 230 s and 222 s). The ratio keeps the E454 calibration; the times of one day differ by up to 20 %.
         * The MacBook Air M1 (S6, all 8 threads, m1113t 0 to 600 s) took 0.151 s: the estimate is about 40 % too long
         * there. It stays: one Mac and one clip only, a long estimate is the safe side, and the bars correct the time
         * left of a stage with its measured speed during the run ([org.litvin.autodetect.DetectProgress]).
         */
        const val SECONDS_PER_VIDEO_SECOND = 0.21

        /** The cores of the serve step reference ([SERVE_SECONDS]): the dev PC, 8 cores (16 logical processors). */
        const val REFERENCE_CORES = 8

        /**
         * The time of the CPU work of the serve step and the deep search on a computer with [cores] cores, against the
         * reference PC: [REFERENCE_CORES] / the cores, with at most [REFERENCE_CORES] cores (the pose has at most 8 threads,
         * [poseThreads]). [DeviceSpeed] says which part of a stage is CPU work.
         *
         * The cores are the real ones ([ProcessorCores]). 2026-12-28, a PC with 8 cores and no SMT (8 logical processors):
         * with 4 cores (half of the logical processors) the plan was 126 min for a run of 74 min with the models on the CPU,
         * and 64 min for a run of about 33 min on the GPU; with 8 cores it is 68 and 34 min. The M1 has 8 cores too. A
         * computer with 4 real cores or fewer is not measured: its factor is only calculated.
         */
        internal fun coreFactor(cores: Int): Double = REFERENCE_CORES.toDouble() / cores.coerceIn(1, REFERENCE_CORES)

        /**
         * A197: the run time of each stage for one second of video, for the progress bars (E454, the m1020 clip, 900 s
         * of video: media 6 s, audio 7 s, image 250 s, rallies 1 s; the image stage times the E492 ratio of the E491
         * thread rule, 0.69: 309 s before, 213 s with the rule, the mean of 2 runs each). The lab weights of
         * [DetectProgress] are the times of the Python script: with them the bars ran to 97 % at 31 % of the image stage.
         */
        /**
         * The serve step for one second of video with [REFERENCE_CORES] cores (E468: 3 pictures for each row, about
         * 107 rows in an hour, 1.2 s for each picture with 8 pose threads: 6.3 min for each hour of video), plus the
         * second pass ([RoughServeDense], E496: about 37 rows in an hour of m1220, about 14 s for each row when the
         * reader thread reads the next row during the pose; 25 s with no overlap in the lab): 0.105 + 0.145 = 0.25.
         * With the fast reading of master (2026-12-24, S5: 4K60 pieces of 594 and 600 s with the CPU decode, serve 75.0 and
         * 75.6 s with the models on WebGPU; the iPhone piece 66.3 s): 0.18 with the CPU decode ([CPU_DECODE]).
         * 2026-12-27 (2.1.0, the serve step also finds the court of singles rows): 0.26. Yana 1260 to 1860 s (720 read
         * seconds), all on the CPU: 188 s; the models on WebGPU and the CPU decode: 95 s ([SERVE_MODEL_SHARE] 0.64).
         * Later on 2026-12-27 the court of singles went out again. The value stays: doubles need the court, and the estimate
         * does not know the format. For singles it is about 2 min too long for a match of 90 min.
         */
        const val SERVE_SECONDS = 0.26

        /**
         * B-83: the deep search for one second of gap with [REFERENCE_CORES] cores, the models and the decode on the CPU.
         * 2026-12-27 (2.1.0, 4 pictures each second, so the decode of all frames of a gap; before, the keyframes only:
         * 0.70): the dev PC, Yana 1260 to 1860 s, 362 s of gaps, seconds for each second of gap:
         * - decode on the CPU: the models on the CPU 2.512, on WebGPU 1.258 ([DEEP_MODEL_SHARE] 0.65);
         * - decode on the GPU: the models on the CPU 1.297, on WebGPU 0.453 ([GPU_DECODE] 1.3, share 0.85).
         * Three full matches with all on the GPU took 0.40 to 0.42, so the estimate of the search is about 11 % long.
         * A Mac uses this value too (the CPU decode): calculated, not measured with the new search. The M1 with CoreML
         * (self-test 71 / 471 ms) gets 1.12. The old search of its 10 min clip took 84 s; 4 times that work is 336 s,
         * and these values give 403 s.
         */
        const val DEEP_GAP_SECONDS = 2.5

        /** B-83: the gap seconds for one second of video before the run (S5: m1220 63 %, t40 56 %). */
        const val GAP_SHARE = 0.6

        /**
         * B-98: the share of the gap seconds that the deep search reads, before the serve step shows the complete gaps
         * ([RoughDeepSearch.complete]). The rule on the results of 3 full matches (2026-12-27): 0.63 (m1220), 0.52 (m1116)
         * and 0.41 (m1030). The value is just above the highest one: a long estimate is the safe side.
         */
        const val SEARCHED_SHARE = 0.65

        /**
         * B-83: the deep search for one second of video before the run: [DEEP_GAP_SECONDS] × [GAP_SHARE] ×
         * [SEARCHED_SHARE], 58.5 min for each hour of video on the dev PC with no GPU (11 min with the GPU). When the rows
         * are known, the runner uses the real gaps ([deepGapSeconds]).
         */
        const val DEEP_SECONDS = DEEP_GAP_SECONDS * GAP_SHARE * SEARCHED_SHARE

        /** B-83: the system property that turns the deep search off ("off"; tests and support only, no control in the app). */
        const val DEEP_PROPERTY = "bananashot.deepSearch"

        /**
         * The input of the serve step from the run settings: doubles when [DetectSettings.format] is doubles; the court
         * from [DetectSettings.court] (the 4 service-box corners on the singles side lines, [RoughServe.SERVICE_CORNERS]),
         * when it has 4 points.
         */
        internal fun serveInputOf(settings: DetectSettings): RoughServeInput = RoughServeInput(
            doubles = settings.format == DetectSettings.FORMAT_DOUBLES,
            court = settings.court?.takeIf { c -> c.size == 4 && c.all { it.size == 2 } }
                ?.let { c -> RoughCourt(c.map { doubleArrayOf(it[0], it[1]) }, RoughServe.SERVICE_CORNERS) },
        )

        /**
         * B-85: the share of each stage that runs as fast as its models on a GPU; the rest (the decode, the Java work, the
         * sample reads of a range) stays at the CPU time. Fitted on one PC (RTX 3060), not checked on another
         * (the lab script ws/s4/gpu/estimate_fit.py):
         * - image: the m1220 match range (529 to 6075 s), CPU 1413 s (the run of 2026-12-20) against WebGPU 965 s, DINOv2
         *   self-test 141 / 1426 ms;
         * - serve: the mean of 3 short runs with the same code on both devices (stage 1 and the 5-min runs of B-85);
         * - deep: m1220, CPU 2372 s (S5) against WebGPU 1026 s, the detector and the pose 70 / 279 ms.
         * The estimate of m1220 is then 31.4 min for each hour (the run: 32.4; the CPU estimate: 54.4); the 5-min runs
         * of long files (mostly sample reads) ran up to 14 % slower than this estimate.
         * 2026-12-24 (the fast reading of master): the model part of each stage is the same CPU time as before (image
         * 0.085 s for each read second, serve 0.10, deep search 0.317 for each read second, from the runs above), but the
         * decode part is smaller, so the share is larger: these are the shares of [CPU_DECODE]; [GPU_DECODE] has its own.
         * 2026-12-27: the serve step (0.56 before) and the deep search (0.75 before) from the runs of [SERVE_SECONDS] and
         * [DEEP_GAP_SECONDS], the detector and the pose 54 / 232 ms.
         */
        const val IMAGE_MODEL_SHARE = 0.44
        const val SERVE_MODEL_SHARE = 0.64
        const val DEEP_MODEL_SHARE = 0.65

        /**
         * The step costs with the CPU decode: the fallback, the Mac (VideoToolbox is not used), and a video that the GPU
         * chain does not read ([RoughMedia.HwDecode.chain]: 90 or 270 degrees, other frame formats). The values of before
         * the GPU decode, with the serve step and the shares of the fast reading ([SERVE_SECONDS], [IMAGE_MODEL_SHARE]).
         */
        val CPU_DECODE = DecodeCosts(
            image = 173.0 / 900, perVideoSecond = SECONDS_PER_VIDEO_SECOND, serve = SERVE_SECONDS,
            deepGap = DEEP_GAP_SECONDS, imageShare = IMAGE_MODEL_SHARE, serveShare = SERVE_MODEL_SHARE, deepShare = DEEP_MODEL_SHARE,
        )

        /**
         * The step costs with the GPU decode ([RoughMedia.HwDecode], Windows d3d11va): the keyframes, the serve pictures
         * and the deep search reads on the GPU. S2 and S5, 2026-12-24, this PC (RTX 3060, the models on WebGPU, one run
         * each): m1220 (5548 s of 4K60) pictures 161.6 s, serve 462.9 s, deep search 578.8 s; m1116 (8432 s) 209.7, 520.9,
         * 748.0 s (the old deep search); the 4K60 pieces of 594 and 600 s: 17 to 18, 51 to 59, 54 to 68 s; the iPhone
         * piece (1080p60 10 bit, 600 s): 17.6, 60.7, 62.9 s. The model part of the image stage is that of [CPU_DECODE];
         * the decode part is the rest:
         * - image 93 / 900 for each read second (decode 0.018), share 0.82;
         * - serve 0.24 for each read second, share 0.85 (2026-12-27: 178 s for 720 read seconds with the models on the
         *   CPU; the share gives 0.084 on WebGPU, and the 3 full matches took 0.074 to 0.103);
         * - deep search 1.3 for each gap second, share 0.85 (2026-12-27, [DEEP_GAP_SECONDS]).
         * The seconds outside the read seconds cost the same with each decode ([OUTSIDE_SECONDS]).
         * The estimate of the 3 matches of 2026-12-27: 1.00 (m1220), 1.15 (m1116) and 1.02 (m1030) of the real time. m1116
         * is high: the search ran faster than in the piece of the fit, and the match has fewer rows for each hour. Its
         * gaps are 59 % of the read seconds, so [GAP_SHARE] is not the cause. Lower values make the other two too short.
         * These numbers are of before the skip of the complete gaps ([SEARCHED_SHARE]).
         */
        val GPU_DECODE = DecodeCosts(
            image = 93.0 / 900, perVideoSecond = 107.0 / 900, serve = 0.24,
            deepGap = 1.3, imageShare = 0.82, serveShare = 0.85, deepShare = 0.85, cpuDecode = false,
        )

        val STAGE_SECONDS: Map<DetectStage, Double> = mapOf(
            DetectStage.MEDIA to 6.0 / 900,
            DetectStage.AUDIO to 7.0 / 900,
            DetectStage.IMAGE to 173.0 / 900,
            DetectStage.RALLIES to 1.0 / 900,
        )

        /**
         * The folder of the Rough model files: the property `bananashot.roughModels`, else `natives/<platform>/models`
         * of the app folder, else `target/native/<platform>/models` (development).
         */
        fun defaultModelDir(layout: RuntimeLayout = ApplicationLayout.current()): File {
            System.getProperty("bananashot.roughModels")?.let { return File(it) }
            val platform = layout.nativeRoot.name
            return listOf(File(layout.nativeRoot, "models"), File("target/native/$platform/models"))
                .firstOrNull { File(it, RoughPipeline.DINO_FILE).isFile } ?: File(layout.nativeRoot, "models")
        }

        /**
         * The GPU that the next run will try, for the UI ([OrtSelector.preview]): the result comes later and the caller
         * never waits. The same start checks as a run come first, so that ONNX Runtime loads from the app folder; a
         * fault of them gives no GPU ([OrtSelector.Off.UNUSABLE]), and the run then shows its own error text.
         */
        fun gpuPreview(modelDir: File = defaultModelDir()): CompletableFuture<OrtSelector.Preview> =
            CompletableFuture.supplyAsync({
                try {
                    CppRuntime.check()
                    nativePath()
                    OrtLoad.check()
                    OrtSelector.app().preview(detectionModels(modelDir))
                } catch (e: DetectProblem) {
                    OrtSelector.Preview(null, false, OrtSelector.Off.UNUSABLE, "error: ${e.message}")
                }
            }, { thread(name = "ort-preview", isDaemon = true, block = it::run) })

        /** The ONNX models of the detection, as the stages open them (the count of threads is not in the saved key). */
        internal fun detectionModels(modelDir: File): List<OrtModel> = listOf(
            RoughImage.ortModel(File(modelDir, RoughPipeline.DINO_FILE), 1),
            RoughPose.detectorModel(File(modelDir, RoughPose.DETECTOR_FILE), 1),
            RoughPose.poseModel(File(modelDir, RoughPose.POSE_FILE), 1),
        )

        /**
         * ONNX Runtime loads its DLLs from `natives/<platform>/onnxruntime` of the app folder when that folder exists
         * (not from a copy in %TEMP%). Call before the first ONNX Runtime class loads.
         */
        fun nativePath(layout: RuntimeLayout = ApplicationLayout.current()) {
            if (System.getProperty("onnxruntime.native.path") != null) return
            val dir = File(layout.nativeRoot, "onnxruntime")
            if (dir.isDirectory) System.setProperty("onnxruntime.native.path", dir.absolutePath)
        }

        /**
         * detect.match_range: the range in whole seconds (start down, end up) inside 0 to [n]; null for no range and for
         * the full video. A range of less than 10 s is an error.
         */
        /**
         * The seconds that a run reads: with no [rangeMs], [total] (the length of the video); with a match range, the range
         * and [RoughPipeline.MARGIN_S] s at each edge, inside the video when [total] is known. Null: nothing known.
         */
        internal fun readSeconds(rangeMs: LongRange?, total: Double?): Double? {
            rangeMs ?: return total
            val from = maxOf(0.0, floor(rangeMs.first / 1000.0) - RoughPipeline.MARGIN_S)
            val to = ceil(rangeMs.last / 1000.0) + RoughPipeline.MARGIN_S
            return (if (total != null) minOf(total, to) else to) - from
        }

        /**
         * The time in seconds for the part of a file outside the [read] seconds of a range-only read: the packet times and
         * the sound of the full file ([STAGE_SECONDS]), and the picture pairs ([OUTSIDE_SECONDS]). [total]: the length of
         * the file; null: 0.
         */
        internal fun outsideSeconds(read: Double, total: Double?): Double =
            if (total == null) 0.0
            else maxOf(0.0, total - read) * (STAGE_SECONDS.getValue(DetectStage.MEDIA) + STAGE_SECONDS.getValue(DetectStage.AUDIO) + OUTSIDE_SECONDS)

        /**
         * The time of the image stage for one second outside the read seconds of a range-only read: one picture pair each
         * [RoughPipeline.SAMPLE_S] s ([RoughMedia.picturesAt]).
         * It is a time, not a share of a read second: the CPU decodes the pairs with each device of the models, so a GPU does
         * not make them faster. Before (0.36 and 0.87 of a read second), a run with all on the GPU got about 170 s for an image
         * stage of 437 s ("Dima set 2": 1800 s of 7059 s).
         * Calculated, not measured in a full run: with one reader the pairs took 0.075 and 0.065 s ("Dima set 2" and
         * "Oksana 2.1", 2026-12-27: the image stage without the read pictures); 4 readers were 2.4 times faster (20 pairs
         * of a 4K60 file, the dev PC, 16 threads: 10.8 s and 4.5 s), so 0.027 to 0.031. A computer with 2 readers
         * ([RoughMedia.pairReaders]: 1.6 times faster) takes about 0.045: the estimate is then about 1 min short for
         * each hour outside the range.
         */
        const val OUTSIDE_SECONDS = 0.03

        /**
         * The stage weights of a run with a match range, for [DetectState.Running.videoSeconds] = [readSeconds]: the
         * progress gives each stage weight x the video seconds. The media and the sound stages read the full video also
         * for a range (the packet times of the full file; option B: the full sound), so their weight is scaled by the
         * full length [total] over the read seconds; the image stage also reads the picture pairs outside the read seconds
         * ([OUTSIDE_SECONDS]). The serve step works only on the rows of the range (the read seconds). Before, the media and the sound stages of the m1016 range
         * run (62 GB, 1810 s of 7654 s) took 3.9 and 4.9 times their weight, and the progress gave that speed to the
         * image stage (time left 26, then 57, then 21 min). With no range or no known length: [weights].
         */
        internal fun rangeWeights(weights: Map<DetectStage, Double>, rangeMs: LongRange?, total: Double?): Map<DetectStage, Double> {
            if (rangeMs == null || total == null || total <= 0) return weights
            val read = readSeconds(rangeMs, total)?.takeIf { it > 0 } ?: return weights
            return weights.mapValues { (stage, w) ->
                when (stage) {
                    DetectStage.MEDIA, DetectStage.AUDIO -> w * total / read
                    DetectStage.IMAGE -> w + OUTSIDE_SECONDS * maxOf(0.0, total - read) / read
                    else -> w
                }
            }
        }

        internal fun matchRange(rangeMs: LongRange?, n: Int): Pair<Int, Int>? {
            rangeMs ?: return null
            val a = maxOf(0, floor(rangeMs.first / 1000.0).toInt())
            val b = minOf(n, ceil(rangeMs.last / 1000.0).toInt())
            require(b - a >= MIN_RANGE_SECONDS) {
                "${DetectErrors.RANGE_TEXT}${rangeMs.first / 1000.0} s to ${rangeMs.last / 1000.0} s is shorter than $MIN_RANGE_SECONDS s (the video has $n s)."
            }
            return if (a == 0 && b >= n) null else a to b
        }
    }
}

/**
 * The step costs of one decode on the reference PC with the models on the CPU ([OnnxRoughRunner.CPU_DECODE],
 * [OnnxRoughRunner.GPU_DECODE]): [image] the image stage for each read second ([OnnxRoughRunner.readSeconds]),
 * [perVideoSecond] the media, sound, image and rally stages together, [serve] the serve step for each read second, [deepGap] the deep search for each gap second (before the run:
 * × [OnnxRoughRunner.GAP_SHARE] × [OnnxRoughRunner.SEARCHED_SHARE] for each read second),
 * and the shares of the model part of each stage ([DeviceSpeed]). [cpuDecode]: the rest of a stage is work of the CPU.
 */
class DecodeCosts(
    val image: Double,
    val perVideoSecond: Double,
    val serve: Double,
    val deepGap: Double,
    val imageShare: Double,
    val serveShare: Double,
    val deepShare: Double,
    val cpuDecode: Boolean = true,
) {
    /** The deep search for each read second before the run, when the gaps are not known. */
    val deep: Double get() = deepGap * OnnxRoughRunner.GAP_SHARE * OnnxRoughRunner.SEARCHED_SHARE

    /** The stage weights of the media, sound, image and rally stages for each read second. */
    val stageSeconds: Map<DetectStage, Double> get() = OnnxRoughRunner.STAGE_SECONDS + (DetectStage.IMAGE to image)
}

/**
 * B-85: the time factors of the stages on the device of a run (1 = the CPU time of the reference PC). For a stage with a model:
 * 1 - share x (1 - ratio), with the shares of the decode [costs] ([DecodeCosts.imageShare], [DecodeCosts.serveShare],
 * [DecodeCosts.deepShare]) and the ratio GPU ms / CPU ms of the saved self-test ([OrtSelector.Speed]).
 * The same formula on Windows and on a Mac.
 *
 * The cores of the computer ([OnnxRoughRunner.coreFactor]) change only the CPU work of [serve] and [deep]: a model on the
 * CPU, and the rest of the stage with the CPU decode. A model on the GPU does not follow the cores. The rest with the GPU
 * decode is the decode and some CPU work; their shares are not measured, so it does not follow the cores too. [image]
 * never follows them (E491). [rough] is the factor of the media, sound, image and rally stages together
 * ([DecodeCosts.perVideoSecond]).
 */
class DeviceSpeed(val image: Double, val serve: Double, val deep: Double, val costs: DecodeCosts = OnnxRoughRunner.CPU_DECODE) {
    val rough: Double
        get() {
            val stages = costs.stageSeconds
            return 1 - costs.image / stages.values.sum() * (1 - image)
        }

    companion object {
        val CPU = DeviceSpeed(1.0, 1.0, 1.0)

        /**
         * The careful ratios (GPU ms / CPU ms) of a model that the GPU of the next run did not test yet ([of]). The RTX
         * 3060 of the dev PC (WebGPU): DINOv2 0.07 to 0.12 (45 lab self-tests, the user's 0.072), the detector and the
         * pose together 0.21 to 0.25 (the m1220 fit 70 / 279 ms; the lab 56 / 267 ms). The careful values are about 1.5
         * and 1.2 times these, so the first estimate is a little long on that GPU, not the CPU time. With the GPU decode the
         * models are most of the time ([GPU_DECODE] shares 0.82 to 0.95), so the first values (0.25 and 0.40) gave m1116
         * 43 min for a run of 27 min; 0.15 and 0.30 give 36 min. A GPU that is slower than the CPU (Intel UHD 630: DINOv2
         * 1.2 to 1.5) goes to the CPU at its first self-test, and from then the estimate uses the CPU time.
         */
        const val CAREFUL_IMAGE_RATIO = 0.15
        const val CAREFUL_PEOPLE_RATIO = 0.30

        /**
         * The factors from the times [speeds] of the models [names] (DINOv2, the detector, the pose; the order of
         * [OnnxRoughRunner.detectionModels]; [OrtSelector.speeds]). The serve step and the deep search run the detector
         * and the pose: their ratio is the sum of the GPU ms over the sum of the CPU ms; with one of the two on the CPU,
         * the mean of its CPU time (1, or [coreFactor]) and the ratio of the other.
         *
         * A model with no entry is not tested yet on the GPU of the next run ([gpu]): it gets a careful ratio
         * ([CAREFUL_IMAGE_RATIO], [CAREFUL_PEOPLE_RATIO]). But when a model of this GPU goes to the CPU (ratio 1), the GPU
         * is not fast, and the models with no entry count as the CPU too. Before, a new app version gave the CPU time to
         * all models that had no self-test of this version: the user's first run of 2.1.0 (RTX 3060, 2.34 h of match,
         * only DINOv2 tested) showed about 3 h for a run of about 80 min.
         */
        fun of(
            speeds: Map<String, OrtSelector.Speed>,
            names: List<String>,
            gpu: Boolean = speeds.isNotEmpty(),
            costs: DecodeCosts = OnnxRoughRunner.CPU_DECODE,
            coreFactor: Double = 1.0,
        ): DeviceSpeed {
            // the serve step and the deep search: the part of the models (the share), and the rest
            fun people(share: Double, ratio: Double) = (1 - share) * (if (costs.cpuDecode) coreFactor else 1.0) + share * ratio
            if (!(gpu || speeds.isNotEmpty()) || names.size < 3) {
                return DeviceSpeed(1.0, people(costs.serveShare, coreFactor), people(costs.deepShare, coreFactor), costs)
            }
            val slow = names.any { n -> speeds[n]?.let { it.ratio >= 1.0 } == true }
            val dino = speeds[names[0]]?.ratio ?: if (slow) 1.0 else CAREFUL_IMAGE_RATIO
            // the ratio of the detector or the pose alone: a model on the CPU takes the CPU time of this computer
            fun one(speed: OrtSelector.Speed?) = when {
                speed == null -> if (slow) coreFactor else CAREFUL_PEOPLE_RATIO
                speed.ratio >= 1.0 -> coreFactor
                else -> speed.ratio
            }
            val det = speeds[names[1]]
            val pose = speeds[names[2]]
            val ratio = when {
                det != null && pose != null && det.ratio < 1 && pose.ratio < 1 -> minOf(1.0, (det.gpuMs + pose.gpuMs) / (det.cpuMs + pose.cpuMs))
                else -> (one(det) + one(pose)) / 2
            }
            return DeviceSpeed(1 - costs.imageShare * (1 - dino), people(costs.serveShare, ratio), people(costs.deepShare, ratio), costs)
        }
    }
}
