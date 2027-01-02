package org.litvin.export

import org.litvin.ApplicationLayout
import org.litvin.CompletedRender
import org.litvin.ExportPresetsIO
import org.litvin.RenderJob
import org.litvin.RenderQueueManager
import org.litvin.RenderStatus
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.ScoreV1
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Exports two short points of each video in a folder with the same steps as the Export tab, and checks the result. Use it
 * to test the app with original videos of cameras and phones. The report is a table in the output folder.
 *
 * Run it from the repository root, with FFMPEG_PATH set to the bundled ffmpeg:
 * ```
 * mvn -q test-compile exec:java -Dexec.classpathScope=test -Dapp.mainClass=org.litvin.export.VideoBankMainKt -Dexec.args="--videos=D:/video-bank"
 * ```
 * Options:
 * - `--videos=<path;path>`: folders or files. The tool also reads the subfolders. It does not change the videos.
 * - `--out=<folder>`: the folder of the exported videos and of `report.tsv`. The default is `target/video-bank`.
 * - `--encoders=<id,id>`: the [ExportEncoder.id] values. The default is each encoder that works on this computer.
 * - `--preset=<id>`: the [ExportSimplePreset.id]. The default is `balanced`.
 * - `--content=<points|full>`: two short points (the default) or the full video. Use `full` only for short videos.
 * - `--only=<text>`: only the videos with this text in the path.
 */
fun main(args: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    val options = args.associate { it.removePrefix("--").substringBefore('=') to it.substringAfter('=') }
    val unknown = options.keys - setOf("videos", "out", "encoders", "preset", "only", "content")
    require(unknown.isEmpty()) { "Unknown options: $unknown" }
    val roots = requireNotNull(options["videos"]) { "Give the videos with --videos=<path;path>" }.split(';').map(::File)
    roots.forEach { require(it.exists()) { "Not found: $it" } }
    val out = File(options["out"] ?: "target/video-bank").absoluteFile.apply { mkdirs() }
    val capabilities = EncoderCapabilities.production()
    val encoders = options["encoders"]?.split(',')?.map { requireNotNull(ExportEncoder.fromId(it)) { "Unknown encoder $it" } } ?: capabilities.options
    val full = options["content"] == "full"
    val preset = requireNotNull(ExportSimplePreset.fromId(options["preset"] ?: "balanced"))
    val videos = roots.flatMap { root -> root.walkTopDown().map { it to (if (root.isFile) root.absoluteFile.parentFile else root) } }.filter { (it, _) -> it.isFile && it.extension.lowercase() in VideoBank.EXTENSIONS }
        .filter { (it, _) -> options["only"]?.lowercase()?.let { text -> text in it.path.lowercase() } ?: true }.sortedBy { it.first.path }

    val lines = mutableListOf("result\tvideo\tencoder\tused\tsource\texport\tseconds\tproblem")
    var bad = 0
    videos.forEach { (video, folder) ->
        encoders.forEach { encoder ->
            val line = VideoBank.check(video, folder, encoder, preset, out, full)
            if (!line.startsWith("OK")) bad++
            lines += line
            println(line)
        }
    }
    File(out, "report.tsv").writeText(lines.joinToString("\n") + "\n")
    println("${videos.size} videos, ${lines.size - 1} exports, $bad with a problem. Report: ${File(out, "report.tsv")}")
}

private object VideoBank {
    val EXTENSIONS = setOf("mp4", "mov", "m4v", "mts", "m2ts", "avi", "mkv", "3gp", "webm", "insv", "360", "lrv", "ts", "mxf", "mod", "3g2")
    private const val OWNER = "video-bank"
    private val layout = ApplicationLayout.current()

    fun check(video: File, folder: File, encoder: ExportEncoder, preset: ExportSimplePreset, out: File, full: Boolean): String {
        val name = video.absoluteFile.relativeTo(folder.absoluteFile).path.replace('\\', '/')
        val started = System.nanoTime()
        fun line(result: String, used: String, source: String, export: String, problem: String) = listOf(
            result, name, encoder.title, used, source, export, "%.1f".format(java.util.Locale.US, (System.nanoTime() - started) / 1e9),
            problem.replace(Regex("\\s+"), " ").take(400),
        ).joinToString("\t")
        return try {
            val source = ExportSourceProbe.probe(video.path, layout.ffprobeExecutable)
            val duration = source.durationMs ?: 0L
            val size = source.resolution ?: return line("PROBE", "-", "-", "-", "the app cannot read the size of the video")
            val sourceText = "${size.width}x${size.height}@${source.frameRate?.displayFps ?: "?"} ${duration}ms"
            val points = points(duration)
            if (points.isEmpty()) return line("PROBE", "-", sourceText, "-", "the app cannot read the duration of the video")

            val target = ExportVideoOptions.simpleTarget(preset, source)
            val used = encoder.forTarget(target, source)
            val output = File(out, name.replace('/', '_').substringBeforeLast('.') + "-${encoder.id}.mp4").apply { delete() }
            val presets = ExportPresetsIO.load()
            val job = ExportPlanner.buildRenderPlan(
                ExportRenderPlanRequest(
                    manifest = null, sourcePath = video.absolutePath, edl = EdlV1(points = points), score = ScoreV1(),
                    preset = presets[ExportPresetsIO.defaultBalancedIndex(presets)], resolution = target.resolution,
                    outputFrameRate = target.frameRate?.ffmpegArgument, videoBitrateK = target.bitrateK, encoderLabel = used.jobLabel,
                    idleTrim = !full, favoriteOnly = false, includeScoreboard = true, outputPath = output.path, sourceDurationMs = duration,
                ),
            ).job
            run(job)
            if (job.status != RenderStatus.COMPLETED) {
                return line("FAILED", used.title, sourceText, "-", "${job.failureKind}: ${job.failureDetail ?: job.failureReason}")
            }
            val result = ExportSourceProbe.probe(job.outputPath, layout.ffprobeExecutable)
            val exportText = result.resolution?.let { "${it.width}x${it.height}@${result.frameRate?.displayFps} ${result.durationMs}ms" } ?: "-"
            val expectedMs = if (full) duration else points.sumOf { (it.endMs - it.startMs).toLong() }
            val problems = problems(expectedMs, target, size, result) + decodeErrors(File(job.outputPath)) + audioProblem(video, File(job.outputPath))
            line(if (problems.isEmpty()) "OK" else "CHECK", used.title, sourceText, exportText, problems.joinToString("; "))
        } catch (t: Throwable) {
            line("FAULT", "-", "-", "-", t.toString())
        }
    }

    /** Two points of at most 2 s, one at the start and one near the end, so that the export seeks in the video. */
    private fun points(durationMs: Long): List<PointV1> {
        val length = min(2_000L, durationMs / 3).toInt()
        if (length < 100) return emptyList()
        val second = max(length + 50L, durationMs - length - 300L).toInt()
        return listOf(PointV1(id = "a", startMs = 0, endMs = length), PointV1(id = "b", startMs = second, endMs = min(durationMs.toInt(), second + length)))
    }

    private fun run(job: RenderJob) {
        val ended = CountDownLatch(1)
        RenderQueueManager.enqueue(RenderQueueRequest(OWNER, job, NoCompleted) { ended.countDown() })
        if (!ended.await(5, TimeUnit.MINUTES)) {
            RenderQueueManager.cancelCurrent(OWNER)
            error("the export takes more than 5 minutes")
        }
    }

    private fun problems(expectedMs: Long, target: ExportVideoTarget, source: ExportResolution, result: ExportSourceInfo) = buildList {
        val actualMs = result.durationMs ?: 0
        if (abs(actualMs - expectedMs) > 250) add("duration $actualMs ms, expected $expectedMs ms")
        val size = result.resolution
        if (size == null) {
            add("no picture size")
        } else {
            if (size.width != target.resolution.width || abs(size.height - target.resolution.height) > 2) {
                add("size ${size.width}x${size.height}, expected ${target.resolution.width}x${target.resolution.height}")
            }
            val shape = size.displayWidth.toDouble() / size.height / (source.displayWidth.toDouble() / source.height)
            if (abs(shape - 1) > 0.02) add("the picture has a different shape")
        }
        val rate = target.frameRate?.framesPerSecond
        val actualRate = result.averageFrameRate?.framesPerSecond ?: result.frameRate?.framesPerSecond
        if (rate != null && actualRate != null && abs(actualRate / rate - 1) > 0.05) add("frame rate $actualRate, expected $rate")
    }

    private fun decodeErrors(file: File): List<String> =
        output(layout.ffmpegExecutable, "-v", "error", "-i", file.path, "-f", "null", "-").take(1).map { "decode error: $it" }

    private fun audioProblem(source: File, export: File): List<String> {
        fun streams(file: File) =
            output(layout.ffprobeExecutable, "-v", "error", "-select_streams", "a", "-show_entries", "stream=codec_name", "-of", "csv=p=0", file.path)
        return if (streams(source).isNotEmpty() && streams(export).isEmpty()) listOf("the sound is missing") else emptyList()
    }

    private fun output(vararg command: String): List<String> {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        return process.inputStream.bufferedReader().readLines().filter { it.isNotBlank() }.also { process.waitFor() }
    }

    private object NoCompleted : CompletedRendersRepository {
        override fun loadAll(): List<CompletedRender> = emptyList()
        override fun append(job: RenderJob) = Unit
        override fun clear() = Unit
    }
}
