package org.litvin

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.export.ExportFailureAdvice
import org.litvin.shared.util.AppActivities
import org.litvin.shared.util.AppActivity
import org.litvin.export.RenderFailReason
import org.litvin.export.RenderRequestCoordinator
import org.litvin.export.RenderRunFacts
import org.litvin.export.RenderRunListener
import org.litvin.export.RenderRunResult
import org.litvin.export.RenderQueueRequest
import org.litvin.export.RenderTerminalOutcome
import org.litvin.points.PointV1
import org.litvin.points.Replays
import org.litvin.scoring.ScoreboardSettingsV1
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.tr

/**
 * Task 3.8 — Render job model and global queue manager (MVP)
 *
 * Provides:
 * - RenderJob data model capturing configuration snapshot and runtime fields
 * - Global RenderQueueManager with a single-worker sequential processor
 * - Simple observer pattern to notify UI on state changes (active queue changes)
 *
 * Note: Actual ffmpeg execution and progress parsing are implemented in later tasks (3.9+).
 */

enum class RenderStatus { QUEUED, RUNNING, COMPLETED, FAILED, CANCELED }

data class RenderJob(
    val id: String = UUID.randomUUID().toString(),
    val projectId: String? = null,
    val projectName: String? = null,
    val sourcePath: String,
    val edlSnapshot: List<PointV1> = emptyList(),
    val presetId: String,
    val outWidth: Int,
    val outHeight: Int,
    // The pixel shape of the source (B-59). The output keeps it. A job from an older build has square pixels.
    val sampleAspect: org.litvin.export.SampleAspect = org.litvin.export.SampleAspect.SQUARE,
    val outputFrameRate: String? = null,
    // Target video bitrate in kilobits per second. Null uses the bitrate table of the preset.
    val videoBitrateK: Int? = null,
    // Estimated size of the output file in bytes. Null when the duration or the bitrate is not known.
    val expectedBytes: Long? = null,
    // The app changes it for the waiting exports after an error of a hardware encoder.
    var encoderLabel: String,
    val idleTrim: Boolean,
    val favoriteOnly: Boolean = false,
    val includeScoreboard: Boolean = false,
    val overlayTimeline: List<OverlaySpan> = emptyList(),
    val scoreboardSettings: ScoreboardSettingsV1 = ScoreboardSettingsV1(),
    // The worker changes the path when the job starts and the file exists. See ExportPlanner.startOutputFile.
    var outputPath: String,
    // The last-modified time of the output file that the user agreed to replace at queue time. Null when the file did not exist.
    val replaceableOutputModifiedMs: Long? = null,
    val includeComments: Boolean = false,
    val commentOverlayTimeline: List<CommentOverlaySpan> = emptyList(),
    // The statistics card after the last point, on a frozen last frame. Null when the export has no card.
    val statsCard: org.litvin.stats.StatsCardVideo? = null,
    // The statistics card of each completed set, after the last kept point of the set.
    val setSummaries: List<org.litvin.stats.SetSummaryCard> = emptyList(),
    // The color, crop and rotate adjustments when the user queued the export. A later change or project switch does not change them.
    val adjustments: org.litvin.adjustments.AdjustmentsV1 = org.litvin.adjustments.AdjustmentsV1(),
    // The language code of the video texts when the user queued the export (B-11 E4-T9). See [videoTextLanguage].
    val videoLanguage: String? = null,
    // The instant replays after the exported points, in output order (B-50). The video timeline of the scoreboard
    // and the comments does not include them, the same as the cards.
    val replays: List<org.litvin.export.ExportReplay> = emptyList(),
    // Each point in its own file (B-91). Then outputPath is a folder. Null writes one video to outputPath.
    val separateVideos: org.litvin.export.SeparateVideos? = null,
    // The corner of the watermark (B-101). Null for a job with no watermark, also for a job from an older build.
    val watermarkCorner: org.litvin.scoring.ScoreboardPosition? = null,
    // True when the worker made the folder of the separate files. A job that starts again after the app closed then
    // continues in this folder, and keeps the files that are complete.
    var separateFolderMade: Boolean = false,
    // Runtime fields
    var status: RenderStatus = RenderStatus.QUEUED,
    var progress: Double = 0.0,          // 0.0 .. 1.0
    var etaSeconds: Long? = null,
    var bytesWritten: Long = 0,
    // Error reporting (negative cases)
    var failureReason: String? = null,
    var stderrTail: String? = null,
    // The kind of the error when ffmpeg did not start or stopped with an error, or after an unknown fault of the worker.
    var failureKind: org.litvin.export.ExportErrorKind? = null,
    // What the user can do, one step on each line. Null when failureReason already tells it.
    var failureSteps: String? = null,
    // The technical error text, for example the error line of ffmpeg. It is in English.
    var failureDetail: String? = null,
    // True when a hardware encoder can be the cause, so that the software encoder can help.
    var encoderFailure: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    var updatedAtEpochMs: Long = System.currentTimeMillis(),
)

/**
 * The language of the video texts of the job. A job from an older build has no language and uses English, because the
 * older build had only English. A language that this build does not have, or a broken value, also gives English. The
 * saved queue keeps the value (plan, "Decisions", "Unknown language value").
 */
val RenderJob.videoTextLanguage: AppLanguage get() = AppLanguage.ofCode(videoLanguage) ?: AppLanguage.SOURCE

/**
 * The width of the overlay frame: the width that a player shows (B-59). The overlay ASS files use it with
 * [RenderJob.outHeight], so that the scoreboard, the comments and the cards keep their shape on non-square pixels.
 */
val RenderJob.overlayWidth: Int get() = sampleAspect.displayWidth(outWidth)

/** Simple snapshot for observers */
data class ActiveQueueSnapshot(
    val current: RenderJob?,
    val queued: List<RenderJob>,
) {
    /** The number of exports that run or wait in the queue. A completed, failed or canceled current job is not counted. */
    val activeCount: Int
        get() {
            val status = current?.status
            val currentActive = status == RenderStatus.RUNNING || status == RenderStatus.QUEUED
            return (if (currentActive) 1 else 0) + queued.size
        }
}

/**
 * Global queue manager: single worker thread consumes jobs sequentially.
 * Exposes observer callbacks for UI to refresh immediately on state changes.
 */
object RenderQueueManager {
    private val logger = KotlinLogging.logger {}

    /** The lines of the stack trace that a job keeps after an unknown fault of the worker. */
    private const val WORKER_STACK_LINES = 20

    // public read-only view
    @Volatile private var currentJob: RenderJob? = null
    @Volatile private var currentOwnerId: String? = null
    private val queue = LinkedBlockingQueue<RenderQueueRequest>()

    private data class ObserverRegistration(
        val ownerId: String,
        val callback: (ActiveQueueSnapshot) -> Unit,
    )
    private val observers = CopyOnWriteArrayList<ObserverRegistration>()
    private val requestCoordinator = RenderRequestCoordinator()

    private val started = AtomicBoolean(false)
    private val stopSignal = AtomicBoolean(false)

    /** The listener of the usage analytics (B-9). It gets only [RenderRunFacts], not the job. */
    @Volatile var runListener: RenderRunListener? = null

    /** Keeps the computer awake while an export runs. Null when the app does not stop the sleep (tests). */
    @Volatile private var sleepBlock: org.litvin.export.ExportSleepBlock? = null

    /**
     * Sets the sleep block. Null removes it. The new block also gets the exports that run now, for example a queued
     * export that continued at the start of the app before the window opened.
     */
    fun useSleepBlock(block: org.litvin.export.ExportSleepBlock?) {
        sleepBlock = block
        runs.keys.forEach { block?.exportStarted(it) }
    }

    private class RunRecord(val facts: RenderRunFacts, val startedAtNanos: Long) {
        @Volatile var failReason: RenderFailReason? = null
        @Volatile var videoMs: Long? = null
    }

    /** The exports that started and did not end, by job ID. */
    private val runs = ConcurrentHashMap<String, RunRecord>()

    /** The facts of the exports that run now. The app counts them as interrupted when it closes. */
    fun runningExports(): List<RenderRunFacts> = runs.values.map { it.facts }

    private fun startRun(job: RenderJob) {
        val record = RunRecord(RenderRunFacts.of(job), System.nanoTime())
        runs[job.id] = record
        // The crash marker keeps the export as an activity (B-67).
        AppActivities.set(AppActivity.EXPORT, job.id, true)
        sleepBlock?.exportStarted(job.id)
        try {
            runListener?.started(record.facts)
        } catch (failure: Throwable) {
            logger.warn(failure) { "Render run listener failed" }
        }
    }

    private fun failRun(job: RenderJob, reason: RenderFailReason) {
        runs[job.id]?.failReason = reason
    }

    private fun endRun(job: RenderJob) {
        val record = runs.remove(job.id) ?: return
        AppActivities.set(AppActivity.EXPORT, job.id, false)
        sleepBlock?.exportEnded(job.id)
        val result = when (job.status) {
            RenderStatus.COMPLETED -> RenderRunResult.Completed((System.nanoTime() - record.startedAtNanos) / 1_000_000, record.videoMs)
            RenderStatus.CANCELED -> RenderRunResult.Canceled
            else -> RenderRunResult.Failed(record.failReason ?: RenderFailReason.OTHER, job.failureKind)
        }
        try {
            runListener?.finished(record.facts, result)
        } catch (failure: Throwable) {
            logger.warn(failure) { "Render run listener failed" }
        }
    }

    /** Cancel the currently running job, if any. */
    fun cancelCurrent() = cancelCurrent(org.litvin.export.LEGACY_RENDER_OWNER_ID)

    internal fun cancelCurrent(ownerId: String) {
        currentJob?.takeIf { currentOwnerId == ownerId }?.let { job ->
            logger.info { "Cancel requested for render job id=${job.id}" }
        }
        requestCoordinator.cancelCurrent(ownerId)
    }

    internal fun closeOwner(ownerId: String) {
        requestCoordinator.closeOwner(ownerId)
    }

    /** Cancel a job that is still waiting in the queue. */
    fun cancelQueued(jobId: String): Boolean = cancelQueued(org.litvin.export.LEGACY_RENDER_OWNER_ID, jobId)

    internal fun cancelQueued(ownerId: String, jobId: String): Boolean {
        val request = queue.toList().firstOrNull {
            it.ownerId == ownerId && it.job.id == jobId && it.job.status == RenderStatus.QUEUED
        }
            ?: return false
        val removed = queue.remove(request)
        if (removed) {
            val job = request.job
            logger.info { "Canceled queued render job id=${job.id}" }
            job.status = RenderStatus.CANCELED
            job.updatedAtEpochMs = System.currentTimeMillis()
            finishRequest(request)
            notifyObservers()
        }
        return removed
    }

    fun addObserver(cb: (ActiveQueueSnapshot) -> Unit) =
        addObserver(org.litvin.export.LEGACY_RENDER_OWNER_ID, cb)

    internal fun addObserver(ownerId: String, cb: (ActiveQueueSnapshot) -> Unit) {
        observers.add(ObserverRegistration(ownerId, cb))
        // Push initial snapshot to new observer
        cb(snapshot(ownerId))
    }

    fun removeObserver(cb: (ActiveQueueSnapshot) -> Unit) =
        removeObserver(org.litvin.export.LEGACY_RENDER_OWNER_ID, cb)

    internal fun removeObserver(ownerId: String, cb: (ActiveQueueSnapshot) -> Unit) {
        observers.removeIf { it.ownerId == ownerId && it.callback === cb }
    }

    private fun notifyObservers() {
        observers.forEach { registration ->
            try { registration.callback(snapshot(registration.ownerId)) } catch (_: Throwable) {}
        }
    }

    private fun snapshot(ownerId: String): ActiveQueueSnapshot {
        val list = queue.toList().filter { it.ownerId == ownerId }.map { it.job }
        val current = currentJob.takeIf { currentOwnerId == ownerId }
        return ActiveQueueSnapshot(current = current, queued = list)
    }

    private fun useSoftwareEncoderInQueue() {
        queue.map { it.job }
            .filter { ExportFailureAdvice.hardwareEncoder(it) != null }
            .forEach { it.encoderLabel = org.litvin.export.ExportEncoder.SOFTWARE.jobLabel }
    }

    internal fun enqueue(request: RenderQueueRequest) {
        val job = request.job
        logger.info { "Enqueue render job id=${job.id} -> ${job.outputPath}" }
        job.status = RenderStatus.QUEUED
        job.updatedAtEpochMs = System.currentTimeMillis()
        requestCoordinator.register(request.ownerId, job.id)
        try {
            queue.put(request)
        } catch (failure: Throwable) {
            requestCoordinator.finish(request.ownerId, job.id)
            throw failure
        }
        notifyObservers()
        ensureWorker()
    }

    private fun ensureWorker() {
        if (started.compareAndSet(false, true)) {
            Thread({ workerLoop() }, "RenderQueue-Worker").apply { isDaemon = true }.start()
            logger.info { "Render queue worker started" }
        }
    }

    private fun workerLoop() {
        while (!stopSignal.get()) {
            var activeRequest: RenderQueueRequest? = null
            try {
                val request = queue.take() // blocks
                activeRequest = request
                val job = request.job
                val mayContinue = requestCoordinator.markCurrent(request.ownerId, job.id)
                currentJob = job
                currentOwnerId = request.ownerId
                if (!mayContinue) {
                    cancelBeforeProcessStart(request)
                    continue
                }
                // An earlier export can have written a file with the same name after the user queued this job.
                val separate = job.separateVideos
                val startOutput = when {
                    separate == null -> org.litvin.export.ExportPlanner.startOutputFile(
                        java.io.File(job.outputPath),
                        job.replaceableOutputModifiedMs,
                    )
                    job.separateFolderMade -> java.io.File(job.outputPath)
                    else -> org.litvin.export.SeparateVideos.freeFolder(java.io.File(job.outputPath))
                }
                if (startOutput.path != job.outputPath) {
                    logger.info { "Render job id=${job.id}: ${job.outputPath} exists, the export writes ${startOutput.path}" }
                    job.outputPath = startOutput.path
                }
                if (separate != null) job.separateFolderMade = true
                job.status = RenderStatus.RUNNING
                job.updatedAtEpochMs = System.currentTimeMillis()
                logger.info { "Render job running id=${job.id} -> ${job.outputPath} (${job.encoderLabel} / ${job.outWidth}x${job.outHeight})" }
                startRun(job)
                notifyObservers()
                if (abortIfCanceled(request)) continue

                // Task 3.8.1 — Actual rendering engine (ffmpeg execution)
                val finalOut = java.io.File(job.outputPath)
                finalOut.parentFile?.let { if (!it.exists()) it.mkdirs() }
                val partOut = java.io.File(job.outputPath + ".part")
                if (partOut.exists()) partOut.delete()

                // Pre-run validations
                // 1) Source exists
                // A source of several files (B-49) needs all its files.
                val source = org.litvin.media.SourceVideo.of(job.sourcePath)
                val missingSource = source.missingFiles().firstOrNull()
                if (missingSource != null) {
                    job.failureReason = tr("export.failure.sourceMissing", "path" to missingSource)
                    job.failureSteps = tr("export.help.sourceMissing")
                    // The status last: an observer on another thread that sees FAILED also sees the reason
                    job.status = RenderStatus.FAILED
                    failRun(job, RenderFailReason.SOURCE_MISSING)
                    job.stderrTail = null
                    job.updatedAtEpochMs = System.currentTimeMillis()
                    logger.error { job.failureReason.orEmpty() }
                    notifyObservers()
                    clearCurrent(request)
                    notifyObservers()
                    continue
                }
                // 2) The output is not the source. A saved queue can have an old job with this path (B-38 T5).
                if (org.litvin.export.ExportOutputGuard.isSourceVideo(finalOut, job.sourcePath)) {
                    job.failureReason = tr("export.failure.sameAsSource", "path" to job.outputPath)
                    // The status last: an observer on another thread that sees FAILED also sees the reason
                    job.status = RenderStatus.FAILED
                    failRun(job, RenderFailReason.OUTPUT_WRITE)
                    job.stderrTail = null
                    job.updatedAtEpochMs = System.currentTimeMillis()
                    logger.error { job.failureReason.orEmpty() }
                    notifyObservers()
                    clearCurrent(request)
                    notifyObservers()
                    continue
                }
                // 3) Output directory writable (attempt temp write)
                val outDir = finalOut.parentFile ?: java.io.File(".")
                try {
                    if (!outDir.exists()) outDir.mkdirs()
                    val probe = java.io.File(outDir, ".write_probe_${System.nanoTime()}.tmp")
                    probe.writeText("")
                    probe.delete()
                } catch (ex: Throwable) {
                    job.failureReason = tr("export.failure.outputDirectory", "path" to outDir.absolutePath)
                    job.failureSteps = ExportFailureAdvice.permissionSteps()
                    job.failureDetail = ExportFailureAdvice.technical(ex)
                    // The status last: an observer on another thread that sees FAILED also sees the reason
                    job.status = RenderStatus.FAILED
                    failRun(job, RenderFailReason.OUTPUT_WRITE)
                    job.stderrTail = null
                    job.updatedAtEpochMs = System.currentTimeMillis()
                    logger.error(ex) { job.failureReason.orEmpty() }
                    notifyObservers()
                    clearCurrent(request)
                    notifyObservers()
                    continue
                }
                if (abortIfCanceled(request, partOut)) continue

                // Prepare the requested overlay ASS file.
                var assFile: java.io.File? = null
                try {
                    assFile = RenderOverlayScript.writeFor(job, partOut)
                } catch (t: Throwable) {
                    logger.warn(t) { "Failed to prepare overlay ASS; proceeding without overlay" }
                    assFile = null
                }
                if (abortIfCanceled(request, partOut, assFile)) continue

                // Pre-probe total duration when not using EDL trimming (needed for percentage)
                // A source of several files (B-49) knows the length of its files.
                var probedDurationMs: Long? = source.durationMs
                if (probedDurationMs == null && !(job.idleTrim && job.edlSnapshot.isNotEmpty())) {
                    try {
                        val pbProbe = ProcessBuilder(
                            ApplicationLayout.current().ffprobeExecutable,
                            "-v", "error",
                            "-show_entries", "format=duration",
                            "-of", "default=nk=1:nw=1",
                            job.sourcePath
                        )
                        pbProbe.redirectErrorStream(true)
                        val pr = requestCoordinator.startProcess(request.ownerId, job.id) { pbProbe.start() }
                        if (pr == null) {
                            cancelBeforeProcessStart(request, partOut, assFile)
                            continue
                        }
                        val out = try {
                            pr.inputStream.bufferedReader().readText().trim().also { pr.waitFor() }
                        } finally {
                            requestCoordinator.clearProcess(request.ownerId, job.id, pr)
                        }
                        val seconds = out.toDoubleOrNull()
                        if (seconds != null && seconds.isFinite() && seconds > 0) {
                            probedDurationMs = (seconds * 1000).toLong()
                        }
                    } catch (_: Throwable) { /* ignore probe errors */ }
                }
                if (abortIfCanceled(request, partOut, assFile)) continue

                // The crop/rotate geometry needs the source aspect. Probe the size only when the geometry is used.
                val jobAdjustments = job.adjustments
                val sourceSize = jobAdjustments
                    .takeIf { org.litvin.adjustments.GeometryTimeline.hasGeometry(it, job.outWidth, job.outHeight) }
                    ?.let { org.litvin.export.ExportResolutionProbe.probe(job.sourcePath, ApplicationLayout.current().ffprobeExecutable) }
                // The brightness and shadows/highlights curve needs the black and white codes of the source. Probe them only when the curve is used.
                val toneRange = jobAdjustments
                    .takeIf { adj -> org.litvin.adjustments.ColorTimeline.allColors(adj).any { FfmpegColorAdjustmentStrategy.map(it).hasToneAdjustments } }
                    ?.let { org.litvin.export.SourceToneRangeProbe.probe(job.sourcePath, ApplicationLayout.current().ffprobeExecutable) }
                    ?: ToneRange.LIMITED
                // A source without audio gets silent audio. Without it, the filter graph refers to a missing stream.
                val sourceHasAudio = org.litvin.export.SourceAudioProbe.probe(job.sourcePath, ApplicationLayout.current().ffprobeExecutable)

                val interlaced = org.litvin.export.SourceInterlaceProbe.probe(job.sourcePath, ApplicationLayout.current().ffprobeExecutable)

                // Files with a different frame rate or sound (B-100). All parts of the export get the same format.
                val mix = if (source.isJoined) {
                    org.litvin.export.SourceMix.of(org.litvin.media.CachingSourceFileProbe.SHARED.probeAll(source))
                } else {
                    org.litvin.export.SourceMix.NONE
                }

                // Build command(s). Idle trim gives every kept segment its own seeked input, and
                // ffmpeg allocates a decoder for each input up front, so a long match is encoded in
                // bounded chunks that are joined afterwards without re-encoding.
                val presets = ExportPresetsIO.load()
                val defIdx = ExportPresetsIO.defaultBalancedIndex(presets)
                val preset = presets.find { it.id.equals(job.presetId, ignoreCase = true) } ?: presets[defIdx]
                val keeps = if (job.idleTrim) job.edlSnapshot else emptyList()
                // A full video export uses only the trimmed part of the source (B-62).
                val fullVideoTrim = if (keeps.isEmpty()) org.litvin.export.ExportTrim.of(job.adjustments, probedDurationMs) else null
                // The video chunks and the statistics cards, in output order. A card is one more pass on a
                // frozen frame, so a job with a card always joins passes.
                // Separate files (B-91): each output has its own passes. All outputs have one timeline.
                val outputs = separate?.outputs(keeps, job.setSummaries, job.statsCard, job.replays)
                    ?: listOf(
                        org.litvin.export.SeparateVideos.Output(
                            finalOut.name,
                            org.litvin.export.ExportPassPlanner.plan(
                                keeps = keeps,
                                setSummaries = job.setSummaries,
                                endCard = job.statsCard,
                                fullVideoDurationMs = probedDurationMs,
                                replays = job.replays,
                                trim = fullVideoTrim,
                            ),
                        ),
                    )
                val passCount = outputs.sumOf { it.passes.size }
                // A replay pass counts the source frames for the zoom and slows the sound (B-50).
                val replayFrameRate = job.replays.takeIf { it.isNotEmpty() }
                    ?.let { org.litvin.export.ExportSourceProbe.probe(job.sourcePath, ApplicationLayout.current().ffprobeExecutable).frameRate }
                val replaySampleRate = mix.sampleRate ?: if (job.replays.isNotEmpty() && sourceHasAudio) {
                    org.litvin.export.SourceSampleRateProbe.probe(job.sourcePath, ApplicationLayout.current().ffprobeExecutable)
                } else {
                    org.litvin.export.SourceSampleRateProbe.DEFAULT_RATE
                }

                // Keep the last N stderr lines for diagnostics, across every pass of this job.
                val tailSize = 200
                val errTail = java.util.ArrayDeque<String>(tailSize)

                val videoDurationMs: Long? = if (keeps.isNotEmpty()) {
                    org.litvin.export.ExportChunkPlanner.keptDurationMs(keeps)
                } else if (fullVideoTrim != null) {
                    fullVideoTrim.durationMs(probedDurationMs)
                } else {
                    probedDurationMs
                }
                val totalDurationMs: Long? = videoDurationMs?.plus(org.litvin.export.ExportPassPlanner.extraDurationMs(outputs.flatMap { it.passes }))
                runs[job.id]?.videoMs = totalDurationMs

                fun buildFor(
                    passKeeps: List<PointV1>,
                    target: java.io.File,
                    outputOffsetMs: Long,
                    chunkOutput: Boolean,
                    freezeFrame: FFmpegCommandBuilder.FreezeFrame? = null,
                    subtitlesPath: String? = assFile?.absolutePath,
                    fadeIn: org.litvin.export.PassFade? = null,
                    fadeOut: org.litvin.export.PassFade? = null,
                    replay: FFmpegCommandBuilder.ReplayRender? = null,
                ) = FFmpegCommandBuilder.build(
                    FFmpegCommandBuilder.BuildParams(
                        sourcePath = job.sourcePath,
                        outputPath = target.absolutePath,
                        preset = preset,
                        outWidth = job.outWidth,
                        outHeight = job.outHeight,
                        sampleAspect = job.sampleAspect,
                        outputFrameRate = job.outputFrameRate ?: mix.frameRate?.ffmpegArgument,
                        encoderLabel = job.encoderLabel,
                        // A full video export with replays splits the source into ranges. Each range seeks like a kept segment.
                        idleTrim = job.idleTrim || passKeeps.isNotEmpty(),
                        keeps = passKeeps,
                        subtitlesAssPath = subtitlesPath,
                        adjustments = jobAdjustments,
                        sourceWidth = sourceSize?.width,
                        sourceHeight = sourceSize?.height,
                        toneRange = toneRange,
                        outputTimeOffsetMs = outputOffsetMs,
                        chunkOutput = chunkOutput,
                        videoBitrateK = job.videoBitrateK,
                        freezeFrame = freezeFrame,
                        sourceHasAudio = sourceHasAudio,
                        mix = mix,
                        interlaced = interlaced,
                        fadeIn = fadeIn,
                        fadeOut = fadeOut,
                        replay = replay,
                        fontsDir = org.litvin.shared.util.BundledFonts.directoryOrNull()?.absolutePath,
                    )
                )

                // Only a statistics card needs the end of the video stream, so the probe runs at the first card.
                val videoEndMs by lazy {
                    org.litvin.export.SourceVideoEndProbe.probe(job.sourcePath, ApplicationLayout.current().ffprobeExecutable)
                }
                val chunkFiles = mutableListOf<java.io.File>()
                val concatListFile = java.io.File(partOut.absolutePath + ".concat.txt")
                val cardAssFiles = mutableListOf<java.io.File>()
                fun discardIntermediates() {
                    chunkFiles.forEach { file -> try { file.delete() } catch (_: Throwable) { } }
                    try { concatListFile.delete() } catch (_: Throwable) { }
                    cardAssFiles.forEach { file -> try { file.delete() } catch (_: Throwable) { } }
                    // The next separate file starts with no chunks.
                    chunkFiles.clear()
                    cardAssFiles.clear()
                }

                var exit = 0
                // False while ffmpeg only joins the parts, which uses no encoder.
                var encoding = true
                var abandoned = false
                // The bytes of the separate files that are complete, and the failure of the move of one of them.
                var finishedBytes = 0L
                var separateMoveFailure: Throwable? = null

                for (output in outputs) {
                    encoding = true
                    val passes = output.passes
                    val separateFile = separate?.let { java.io.File(finalOut, output.fileName) }
                    if (separateFile != null && separateFile.isFile) {
                        // The job started again after the app closed. This file is complete, because only a move makes it.
                        finishedBytes += separateFile.length()
                        continue
                    }
                    // With a watermark (B-101), each pass has its own overlay file, because the watermark uses the time of the output.
                    val watermark = org.litvin.export.watermark.WatermarkPasses.of(job, passes, videoDurationMs)
                    fun videoOverlay(pass: org.litvin.export.ExportPassPlanner.Video, index: Int): String? {
                        if (watermark == null) return assFile?.absolutePath
                        val passAss = java.io.File(partOut.absolutePath + ".video$index.ass")
                        cardAssFiles += passAss
                        return try {
                            watermark.writeVideo(pass, passAss).absolutePath
                        } catch (t: Throwable) {
                            logger.warn(t) { "Failed to prepare the watermark; the export does not show it" }
                            assFile?.absolutePath
                        }
                    }
                    val singleVideo = passes.singleOrNull() as? org.litvin.export.ExportPassPlanner.Video
                    if (singleVideo != null) {
                        // A trimmed full video has one range of the source as its keep.
                        val build = buildFor(
                            singleVideo.chunk.keeps, partOut, singleVideo.chunk.outputOffsetMs, chunkOutput = false,
                            subtitlesPath = videoOverlay(singleVideo, 0),
                        )
                        logger.debug { "ffmpeg command: ${build.preview}" }
                        val pass = runFfmpegPass(
                            request, build.args, finalOut.parentFile, partOut, errTail, tailSize,
                            totalDurationMs, singleVideo.progressBaseMs, finishedBytes,
                        )
                        when (pass) {
                            is PassResult.Exited -> exit = pass.code
                            is PassResult.StartFailed -> {
                                reportStartFailure(request, pass.cause)
                                abandoned = true
                            }
                            PassResult.CanceledBeforeStart -> {
                                cancelBeforeProcessStart(request, partOut, assFile)
                                abandoned = true
                            }
                        }
                        discardIntermediates()
                    } else {
                        logger.info { "Render job ${job.id}: ${keeps.size} segments over $passCount encode passes" }
                        var bytesBase = finishedBytes
                        for ((index, pass) in passes.withIndex()) {
                            if (abortIfCanceled(request, partOut, assFile)) {
                                discardIntermediates()
                                abandoned = true
                                break
                            }
                            val passFile = java.io.File(partOut.absolutePath + ".chunk$index.ts")
                            val build = when (pass) {
                                is org.litvin.export.ExportPassPlanner.Video ->
                                    buildFor(
                                        pass.chunk.keeps, passFile, pass.chunk.outputOffsetMs, chunkOutput = true,
                                        subtitlesPath = videoOverlay(pass, index),
                                        fadeIn = pass.fadeIn, fadeOut = pass.fadeOut,
                                    )
                                is org.litvin.export.ExportPassPlanner.Replay -> {
                                    // The comments and the badge of the replay are burned in, without the scoreboard.
                                    val replayAss = java.io.File(partOut.absolutePath + ".replay$index.ass")
                                    cardAssFiles += replayAss
                                    val withOverlay = try {
                                        org.litvin.i18n.I18n.inVideo(job.videoTextLanguage) {
                                            watermark?.writeReplay(pass, replayAss)
                                                ?: AssOverlayWriter.writeReplay(replayAss, pass.replay, job.overlayWidth, job.outHeight)
                                        }
                                        true
                                    } catch (t: Throwable) {
                                        logger.warn(t) { "Failed to prepare the replay overlay; the replay shows without it" }
                                        false
                                    }
                                    val part = pass.replay.replay
                                    val render = FFmpegCommandBuilder.ReplayRender(
                                        startMs = part.startMs.toLong(),
                                        endMs = part.endMs.toLong(),
                                        speed = part.speed,
                                        zoom = part.zoom,
                                        zoomIn = Replays.zoomsIn(pass.replay.replayIndex),
                                        muted = part.muted,
                                        sourceFrameRate = replayFrameRate,
                                        sampleRate = replaySampleRate,
                                        freezeAtMs = Replays.freezeOffsetMs(part),
                                        freezeMs = Replays.freezeMs(part),
                                        freezeSourceMs = part.freeze?.atMs?.toLong(),
                                    )
                                    buildFor(
                                        emptyList(), passFile, 0L, chunkOutput = true,
                                        subtitlesPath = replayAss.absolutePath.takeIf { withOverlay },
                                        fadeIn = pass.fadeIn, fadeOut = pass.fadeOut, replay = render,
                                    )
                                }
                                is org.litvin.export.ExportPassPlanner.Card -> {
                                    // The card pages are burned in over a frozen frame, without the scoreboard.
                                    val cardAss = java.io.File(partOut.absolutePath + ".card$index.ass")
                                    cardAssFiles += cardAss
                                    try {
                                        AssOverlayWriter.writeStatsCard(cardAss, pass.card, job.overlayWidth, job.outHeight)
                                    } catch (t: Throwable) {
                                        logger.warn(t) { "Failed to prepare a statistics card; the export does not show it" }
                                        continue
                                    }
                                    // The still frame is the last frame of the video stream, also when the audio is longer.
                                    val stillAtMs = org.litvin.export.SourceVideoEndProbe.stillFrameAtMs(pass.freezeAtMs, videoEndMs)
                                    val freeze = FFmpegCommandBuilder.FreezeFrame(stillAtMs, pass.card.durationMs)
                                    buildFor(emptyList(), passFile, 0L, chunkOutput = true, freeze, cardAss.absolutePath)
                                }
                            }
                            if (passFile.exists()) passFile.delete()
                            chunkFiles += passFile
                            logger.debug { "ffmpeg pass ${index + 1}/${passes.size}: ${build.preview}" }
                            val result = runFfmpegPass(
                                request, build.args, finalOut.parentFile, passFile, errTail, tailSize,
                                totalDurationMs, pass.progressBaseMs, bytesBase,
                            )
                            when (result) {
                                is PassResult.Exited -> exit = result.code
                                is PassResult.StartFailed -> {
                                    discardIntermediates()
                                    reportStartFailure(request, result.cause)
                                    abandoned = true
                                }
                                PassResult.CanceledBeforeStart -> {
                                    discardIntermediates()
                                    cancelBeforeProcessStart(request, partOut, assFile)
                                    abandoned = true
                                }
                            }
                            if (abandoned || exit != 0) break
                            bytesBase += if (passFile.exists()) passFile.length() else 0L
                        }

                        // The card of a separate file has no pass when its overlay failed. Then the file does not exist.
                        if (!abandoned && exit == 0 && chunkFiles.isEmpty()) {
                            discardIntermediates()
                            continue
                        }

                        // Join the chunks into the real container. Copying the streams keeps the join a
                        // remux rather than a second encode.
                        if (!abandoned && exit == 0) {
                            if (abortIfCanceled(request, partOut, assFile)) {
                                discardIntermediates()
                                abandoned = true
                            } else {
                                concatListFile.writeText(
                                    chunkFiles.joinToString("\n") { file -> concatEntry(file) } + "\n"
                                )
                                val joinArgs = mutableListOf(
                                    "-y", "-v", "info", "-progress", "pipe:2", "-nostats",
                                    "-f", "concat", "-safe", "0", "-i", concatListFile.absolutePath,
                                    "-c", "copy",
                                    // TS carries AAC as ADTS frames; MP4 wants raw AAC with the config in
                                    // the sample entry, which is what this bitstream filter converts.
                                    "-bsf:a", "aac_adtstoasc",
                                )
                                preset.container?.format?.let { fmt -> joinArgs += listOf("-f", fmt) }
                                if (preset.container?.fastStart == true) {
                                    joinArgs += listOf("-movflags", "+faststart")
                                }
                                joinArgs += partOut.absolutePath
                                logger.debug { "ffmpeg join: ${joinArgs.joinToString(" ")}" }
                                encoding = false
                                // The join writes the whole output afresh, so its byte count starts at
                                // zero; the progress bar is already full and just waits out the remux.
                                // A separate file counts its time again, so that the bar ends at the end of the file.
                                val joinBaseMs = if (separate != null) passes.first().progressBaseMs else totalDurationMs ?: 0L
                                val pass = runFfmpegPass(
                                    request, joinArgs, finalOut.parentFile, partOut, errTail, tailSize,
                                    totalDurationMs, joinBaseMs, finishedBytes,
                                )
                                when (pass) {
                                    is PassResult.Exited -> exit = pass.code
                                    is PassResult.StartFailed -> {
                                        discardIntermediates()
                                        reportStartFailure(request, pass.cause)
                                        abandoned = true
                                    }
                                    PassResult.CanceledBeforeStart -> {
                                        discardIntermediates()
                                        cancelBeforeProcessStart(request, partOut, assFile)
                                        abandoned = true
                                    }
                                }
                            }
                        }
                        discardIntermediates()
                    }
                    if (abandoned || exit != 0) break
                    if (separateFile != null) {
                        // Each complete file goes to the folder at once. It stays there after a cancel or an error.
                        if (abortIfCanceled(request, partOut, assFile)) {
                            abandoned = true
                            break
                        }
                        try {
                            finalOut.mkdirs()
                            java.nio.file.Files.move(
                                partOut.toPath(),
                                separateFile.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            )
                        } catch (failure: Throwable) {
                            separateMoveFailure = failure
                            break
                        }
                        finishedBytes += separateFile.length()
                    }
                }
                if (abandoned) continue
                job.updatedAtEpochMs = System.currentTimeMillis()

                val terminalized = when {
                    requestCoordinator.isCanceled(request.ownerId, job.id) -> false
                    exit == 0 -> requestCoordinator.terminalize(request.ownerId, job.id) {
                        try {
                            if (separate != null) {
                                separateMoveFailure?.let { throw it }
                                job.bytesWritten = finishedBytes
                            } else {
                                java.nio.file.Files.move(
                                    partOut.toPath(),
                                    finalOut.toPath(),
                                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                                )
                                job.bytesWritten = if (finalOut.exists()) finalOut.length() else 0
                            }
                            job.progress = 1.0
                            job.status = RenderStatus.COMPLETED
                            logger.info { "Render job completed id=${job.id}" }
                            try { java.io.File(partOut.absolutePath + ".ass").delete() } catch (_: Throwable) { }
                            try { request.completedRenders.append(job) } catch (_: Throwable) { }
                        } catch (moveFailure: Throwable) {
                            logger.error(moveFailure) { "Failed to finalize output move for render job ${job.id}" }
                            job.stderrTail = try {
                                synchronized(errTail) { errTail.joinToString("\n") }
                            } catch (_: Throwable) {
                                null
                            }
                            job.failureReason = tr("export.failure.move", "path" to job.outputPath)
                            job.failureSteps = tr("export.help.move")
                            job.failureDetail = ExportFailureAdvice.technical(moveFailure)
                            // The status last: an observer on another thread that sees FAILED also sees the reason
                            job.status = RenderStatus.FAILED
                            failRun(job, RenderFailReason.OUTPUT_WRITE)
                            if (partOut.exists()) partOut.delete()
                            try { java.io.File(partOut.absolutePath + ".ass").delete() } catch (_: Throwable) { }
                        }
                        notifyObservers()
                    }
                    else -> requestCoordinator.terminalize(request.ownerId, job.id) {
                        failRun(job, RenderFailReason.FFMPEG_EXIT)
                        if (partOut.exists()) partOut.delete()
                        try { java.io.File(partOut.absolutePath + ".ass").delete() } catch (_: Throwable) { }
                        val tailCopy = synchronized(errTail) { errTail.joinToString("\n") }
                        job.stderrTail = tailCopy
                        ExportFailureAdvice.describeExit(job, exit, tailCopy, encoding)
                        // The next export starts at once, so the waiting exports change here and not in the Export tab.
                        if (job.encoderFailure) useSoftwareEncoderInQueue()
                        // The status last: an observer on another thread that sees FAILED also sees the reason
                        job.status = RenderStatus.FAILED
                        logger.error { "ffmpeg exited with code $exit for job ${job.id}. Stderr tail:\n$tailCopy" }
                        notifyObservers()
                    }
                }
                if (!terminalized) {
                    job.status = RenderStatus.CANCELED
                    if (partOut.exists()) partOut.delete()
                    try { java.io.File(partOut.absolutePath + ".ass").delete() } catch (_: Throwable) { }
                    logger.info { "Render job canceled id=${job.id}" }
                    notifyObservers()
                }

                // Clear current and notify
                clearCurrent(request)
                notifyObservers()
            } catch (ie: InterruptedException) {
                // exiting
                break
            } catch (t: Throwable) {
                logger.error(t) { "Render queue worker failure" }
                activeRequest?.let { request ->
                    ExportFailureAdvice.describeWorkerFault(request.job, t)
                    request.job.stderrTail = t.stackTraceToString().lineSequence().take(WORKER_STACK_LINES).joinToString("\n")
                    request.job.status = if (requestCoordinator.isCanceled(request.ownerId, request.job.id)) {
                        RenderStatus.CANCELED
                    } else {
                        RenderStatus.FAILED
                    }
                    // The observers see the failed job first. Without this, the export disappears with no message.
                    notifyObservers()
                    clearCurrent(request)
                    notifyObservers()
                }
            }
        }
        logger.info { "Render queue worker stopped" }
    }

    private sealed interface PassResult {
        data class Exited(val code: Int) : PassResult
        data class StartFailed(val cause: Throwable) : PassResult
        object CanceledBeforeStart : PassResult
    }

    /** One line of a concat demuxer list file; the path is single-quoted, so quotes are escaped. */
    private fun concatEntry(file: java.io.File): String =
        "file '" + file.absolutePath.replace("'", "'\\''") + "'"

    private fun reportStartFailure(request: RenderQueueRequest, cause: Throwable) {
        val job = request.job
        logger.error(cause) { "Failed to start ffmpeg" }
        failRun(job, RenderFailReason.PROCESS_START)
        job.failureKind = org.litvin.export.ExportErrorKind.ofStart(cause)
        job.failureReason = ExportFailureAdvice.startFailure(cause)
        job.failureSteps = ExportFailureAdvice.startSteps(cause)
        job.failureDetail = ExportFailureAdvice.technical(cause)
        job.stderrTail = null
        // The status last: an observer on another thread that sees FAILED also sees the reason
        job.status = RenderStatus.FAILED
        job.updatedAtEpochMs = System.currentTimeMillis()
        notifyObservers()
        clearCurrent(request)
        notifyObservers()
    }

    /**
     * Runs one ffmpeg pass to completion, streaming its `-progress` output into the job.
     *
     * A chunked export runs this several times. Each pass reports its own output time starting at
     * zero, so [progressBaseMs] carries the output time already produced and [bytesBase] the bytes
     * already written, which keeps the job showing one continuous progress bar and byte count.
     */
    private fun runFfmpegPass(
        request: RenderQueueRequest,
        args: List<String>,
        workingDir: java.io.File?,
        sizeProbeFile: java.io.File,
        errTail: java.util.ArrayDeque<String>,
        tailSize: Int,
        totalDurationMs: Long?,
        progressBaseMs: Long,
        bytesBase: Long,
    ): PassResult {
        val job = request.job
        val cmd = mutableListOf<String>()
        cmd += ApplicationLayout.current().ffmpegExecutable
        cmd += args
        val pb = ProcessBuilder(cmd)
        pb.redirectErrorStream(false)
        pb.directory(workingDir)
        val proc = try {
            requestCoordinator.startProcess(request.ownerId, job.id) { pb.start() }
        } catch (ex: Throwable) {
            return PassResult.StartFailed(ex)
        } ?: return PassResult.CanceledBeforeStart

        // Progress parsing state
        var resolvedTotalMs: Long? = totalDurationMs
        var lastUpdateMs = 0L
        var lastTimeMs = 0L
        var lastSpeed = 0.0

        val durRegex = Regex("""Duration:\s*(\d{2}):(\d{2}):(\d{2}(?:\.\d{1,6})?)(?:,|\s)""")
        val timeRegex = Regex("""time=\s*(\d{2}):(\d{2}):(\d{2}(?:\.\d{1,6})?)""")
        val sizeRegex = Regex("""size=\s*([0-9.]+)\s*([kKmMgG]i?[bB])""")
        val speedRegex = Regex("""speed=\s*([0-9.]+)x""")

        fun hmsToMs(h: String, m: String, s: String): Long {
            val hh = h.toLong()
            val mm = m.toLong()
            val ss = s.toDouble()
            return ((hh * 3600 + mm * 60) * 1000L) + (ss * 1000).toLong()
        }
        fun parseSizeToBytes(num: Double, unit: String): Long {
            val u = unit.lowercase()
            return when {
                u.startsWith("g") -> (num * 1_000_000_000L).toLong()
                u.startsWith("m") -> (num * 1_000_000L).toLong()
                u.startsWith("k") -> (num * 1_000L).toLong()
                else -> num.toLong()
            }
        }

        val errReader = Thread({
            try {
                proc.errorStream.bufferedReader().use { br ->
                    var line: String?
                    val kvRegex = Regex("^([a-z_]+)=(.*)$", RegexOption.IGNORE_CASE)
                    while (br.readLine().also { line = it } != null) {
                        val ln = line!!.trimEnd('\r')

                        // keep tail for diagnostics
                        synchronized(errTail) {
                            if (errTail.size == tailSize) errTail.removeFirst()
                            errTail.addLast(ln)
                        }

                        // Parse -progress key=value lines first (robust across builds)
                        val kv = kvRegex.find(ln)?.destructured
                        if (kv != null) {
                            val (kRaw, vRaw) = kv
                            val k = kRaw.lowercase()
                            val v = vRaw.trim()
                            when (k) {
                                "out_time_ms" -> {
                                    val ms = v.toLongOrNull()
                                    if (ms != null) lastTimeMs = ms
                                }
                                "out_time_us" -> {
                                    val us = v.toLongOrNull()
                                    if (us != null) lastTimeMs = us / 1000
                                }
                                "out_time" -> {
                                    // format HH:MM:SS.micro
                                    val parts = v.split(":")
                                    if (parts.size == 3) {
                                        lastTimeMs = hmsToMs(parts[0], parts[1], parts[2])
                                    }
                                }
                                "total_size" -> {
                                    val b = v.toLongOrNull()
                                    if (b != null) job.bytesWritten = bytesBase + b
                                }
                                "speed" -> {
                                    val s = v.removeSuffix("x").toDoubleOrNull()
                                    if (s != null) lastSpeed = s
                                }
                                "progress" -> {
                                    if (v.equals("end", true)) {
                                        // Only the final pass completes the job; earlier chunks just
                                        // hand their output time over to the next one.
                                        val total = resolvedTotalMs
                                        val done = progressBaseMs + lastTimeMs
                                        job.progress = if (total != null && total > 0) {
                                            (done.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
                                        } else {
                                            1.0
                                        }
                                        job.updatedAtEpochMs = System.currentTimeMillis()
                                        notifyObservers()
                                    }
                                }
                            }
                            // After handling kv, continue to throttled UI update below
                        } else {
                            // Attempt to extract duration from banner if not set yet
                            if (resolvedTotalMs == null) {
                                val m = durRegex.find(ln)
                                if (m != null) {
                                    val (h, m2, s) = m.destructured
                                    resolvedTotalMs = hmsToMs(h, m2, s)
                                }
                            }

                            // Fallback: classic stderr status parsing (time= size= speed=)
                            val t = timeRegex.find(ln)?.destructured
                            if (t != null) {
                                val (h, m3, s) = t
                                lastTimeMs = hmsToMs(h, m3, s)
                            }
                            val sz = sizeRegex.find(ln)?.destructured
                            if (sz != null) {
                                val (num, unit) = sz
                                job.bytesWritten = bytesBase + parseSizeToBytes(num.toDoubleOrNull() ?: 0.0, unit)
                            }
                            val sp = speedRegex.find(ln)?.destructured
                            if (sp != null) {
                                lastSpeed = sp.component1().toDoubleOrNull() ?: lastSpeed
                            }
                        }

                        // Fallback to filesystem check occasionally if size unknown
                        if (job.bytesWritten <= bytesBase && System.currentTimeMillis() - lastUpdateMs > 1000 && sizeProbeFile.exists()) {
                            job.bytesWritten = bytesBase + sizeProbeFile.length()
                        }

                        // Throttle UI updates to ~2.5Hz
                        val now = System.currentTimeMillis()
                        if (now - lastUpdateMs >= 400) {
                            val total = resolvedTotalMs
                            if (total != null && total > 0) {
                                val done = progressBaseMs + lastTimeMs
                                val prog = (done.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
                                job.progress = prog
                                // ETA estimation using progress if available
                                val elapsed = (now - job.createdAtEpochMs) / 1000.0
                                val eta = if (prog > 0.0001) ((1 - prog) / prog * elapsed).toLong() else null
                                // If ffmpeg reports speed, refine ETA
                                val eta2 = if (lastSpeed > 0.0) (((total - done) / 1000.0) / lastSpeed).toLong() else null
                                job.etaSeconds = eta2 ?: eta
                            } else {
                                // Without total duration, show unknown ETA and keep 0%
                                job.progress = 0.0
                                job.etaSeconds = null
                            }
                            job.updatedAtEpochMs = now
                            notifyObservers()
                            lastUpdateMs = now
                        }
                    }
                }
            } catch (_: Throwable) {}
        }, "ffmpeg-stderr-${job.id}")
        errReader.isDaemon = true
        errReader.start()

        val outReader = Thread({
            try {
                proc.inputStream.bufferedReader().use { br ->
                    while (br.readLine() != null) { /* discard or log if needed */ }
                }
            } catch (_: Throwable) {}
        }, "ffmpeg-stdout-${job.id}")
        outReader.isDaemon = true
        outReader.start()

        val exit = proc.waitFor()
        errReader.join(200)
        outReader.join(200)
        job.updatedAtEpochMs = System.currentTimeMillis()

        // Clear the process reference while retaining cancellation until request completion.
        requestCoordinator.clearProcess(request.ownerId, job.id, proc)
        return PassResult.Exited(exit)
    }

    private fun abortIfCanceled(
        request: RenderQueueRequest,
        partFile: java.io.File? = null,
        assFile: java.io.File? = null,
    ): Boolean {
        if (!requestCoordinator.isCanceled(request.ownerId, request.job.id)) return false
        cancelBeforeProcessStart(request, partFile, assFile)
        return true
    }

    private fun cancelBeforeProcessStart(
        request: RenderQueueRequest,
        partFile: java.io.File? = null,
        assFile: java.io.File? = null,
    ) {
        request.job.status = RenderStatus.CANCELED
        request.job.updatedAtEpochMs = System.currentTimeMillis()
        try { partFile?.delete() } catch (_: Throwable) { }
        try { assFile?.delete() } catch (_: Throwable) { }
        notifyObservers()
        clearCurrent(request)
        notifyObservers()
    }

    private fun clearCurrent(request: RenderQueueRequest) {
        currentJob = null
        currentOwnerId = null
        finishRequest(request)
    }

    private fun finishRequest(request: RenderQueueRequest) {
        requestCoordinator.finish(request.ownerId, request.job.id)
        endRun(request.job)
        val outcome = when (request.job.status) {
            RenderStatus.COMPLETED -> RenderTerminalOutcome.COMPLETED
            RenderStatus.CANCELED -> RenderTerminalOutcome.CANCELED
            else -> RenderTerminalOutcome.FAILED
        }
        try {
            request.signalTerminal(outcome)
        } catch (failure: Throwable) {
            logger.warn(failure) { "Render terminal callback failed for job ${request.job.id}" }
        }
    }
}
