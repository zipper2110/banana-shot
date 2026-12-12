package org.litvin.autodetect.rough

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.ApplicationLayout
import org.litvin.RuntimeLayout
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectFeed
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectPlan
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.VideoIdentity
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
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
 * - No cache: a second run reads the video again.
 */
class OnnxRoughRunner(
    private val modelDir: File,
    private val workRoot: File,
    private val ffmpeg: String,
    private val ffprobe: String,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
) : DetectEngine {
    private val logger = KotlinLogging.logger {}
    private val feed = DetectFeed()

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
        plan: DetectPlan?,
    ): Boolean {
        if (isRunning) return false
        stopped = false
        val work = File(workRoot, workName).apply { mkdirs() }
        val seconds = rangeMs?.let { (it.last - it.first) / 1000.0 } ?: videoSeconds
        feed.begin(DetectState.Running(projectDir, videoSeconds = seconds, ballPass = false))
        thread(name = "rough-run", isDaemon = true) { run(projectDir, work, video, settings, rangeMs) }
        return true
    }

    /**
     * The run time on this computer: the seconds of the video or the range, times the measured cost of one second
     * (E454: 0.30 s with 8 threads on the dev PC, 95 % of it the image stage), scaled by the count of threads. Null when
     * the length of the video is not known.
     */
    override fun estimateSeconds(video: File, rangeMs: LongRange?): Double? {
        val seconds = rangeMs?.let { (it.last - it.first) / 1000.0 } ?: videoSeconds(video) ?: return null
        return seconds * SECONDS_PER_VIDEO_SECOND * REFERENCE_THREADS / threads.coerceAtLeast(1)
    }

    /** The length of the video from ffprobe (format duration), or null. */
    private fun videoSeconds(video: File): Double? = runCatching {
        val p = ProcessBuilder(ffprobe, "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", video.absolutePath)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val text = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        text.toDoubleOrNull()
    }.getOrNull()

    override fun stop() {
        stopped = true
    }

    @Synchronized
    override fun reset() {
        if (!isRunning) feed.idle()
    }

    private fun run(projectDir: File, work: File, video: File, settings: DetectSettings, rangeMs: LongRange?) {
        val log = File(work, "run.log")
        val t0 = System.nanoTime()
        try {
            if (!isAvailable()) throw IllegalStateException("The Rough model files are not in $modelDir.")
            nativePath()
            var stage = ""
            var range: Pair<Int, Int>? = null
            val result = RoughPipeline(ffmpeg, ffprobe, modelDir, threads).run(
                video,
                rangeOf = { n -> matchRange(rangeMs, n).also { range = it }?.let { it.first.toDouble()..it.second.toDouble() } },
                progress = { name, part ->
                    if (name != stage) {
                        if (stage.isNotEmpty()) feed.stageDone(stage, null)
                        stage = name
                        feed.stageStart(name)
                    }
                    if (part < 1.0) feed.progress(name, part) else feed.stageDone(name, null)
                },
                cancel = { stopped },
            )
            val file = File(work, "result.json")
            DetectJson.mapper.writerWithDefaultPrettyPrinter().writeValue(file, resultJson(video, work, settings, result, range,
                (System.nanoTime() - t0) / 1e9))
            val folder = File(projectDir, DetectImport.FOLDER).apply { mkdirs() }
            val copy = file.copyTo(File(folder, "result-${LocalDateTime.now().format(DetectImport.STAMP)}.json"), overwrite = true)
            log.writeText("rough run: ${result.rows.size} rows, ${result.seconds} s of video, stages ${result.stageSeconds}\n")
            feed.finished(projectDir, copy)
        } catch (e: InterruptedException) {
            feed.failed(projectDir, null, null)
        } catch (e: Throwable) {
            logger.warn(e) { "Rough run failed" }
            runCatching { log.writeText("rough run failed: ${e.stackTraceToString()}") }
            feed.failed(projectDir, if (stopped) null else e.message ?: e.javaClass.simpleName, log.takeIf { it.isFile })
        }
    }

    internal fun resultJson(
        video: File,
        work: File,
        settings: DetectSettings,
        r: RoughPipeline.Result,
        range: Pair<Int, Int>?,
        totalSeconds: Double,
    ): Map<String, Any?> = linkedMapOf(
        "version" to 2,
        "video" to video.absolutePath,
        "videoId" to VideoIdentity.of(video),
        "work" to work.absolutePath,
        "videoSeconds" to r.seconds,
        "settings" to linkedMapOf(
            "ballPass" to false,
            "level" to settings.effectiveLevel.code,
            "threshold" to DetectSettings.RUN_THRESHOLD,
            "shortPoints" to DetectSettings.RUN_SHORT_POINTS,
        ) + (range?.let { mapOf("range" to listOf(it.first.toDouble(), it.second.toDouble())) } ?: emptyMap()),
        "range" to range?.let { listOf(it.first.toDouble(), it.second.toDouble()) },
        "machine" to "app",
        "rallyModel" to RALLY_MODEL,
        "engine" to ENGINE,
        "cache" to mapOf("ballFile" to null, "stageKeys" to mapOf("rallies" to "$ENGINE:$RALLY_MODEL")),
        "stageSeconds" to r.stageSeconds.mapValues { Math.round(it.value * 10) / 10.0 },
        "thisRunSeconds" to Math.round(totalSeconds * 10) / 10.0,
        "created" to LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")),
        "partial" to false,
        "warnings" to emptyList<String>(),
        "rallies" to r.rows.map { mapOf("start" to it.start, "end" to it.end, "kind" to "rally", "prob" to it.prob) },
    )

    companion object {
        const val RALLY_MODEL = "basedelta"
        const val ENGINE = "onnx-rough-1"

        /** E454: the run time for one second of video with [REFERENCE_THREADS] threads (dev PC, m1015 and m1020). */
        const val SECONDS_PER_VIDEO_SECOND = 0.30
        const val REFERENCE_THREADS = 8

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
        internal fun matchRange(rangeMs: LongRange?, n: Int): Pair<Int, Int>? {
            rangeMs ?: return null
            val a = maxOf(0, floor(rangeMs.first / 1000.0).toInt())
            val b = minOf(n, ceil(rangeMs.last / 1000.0).toInt())
            require(b - a >= 10) { "The match range ${rangeMs.first / 1000.0} s to ${rangeMs.last / 1000.0} s is shorter than 10 s (the video has $n s)." }
            return if (a == 0 && b >= n) null else a to b
        }
    }
}
