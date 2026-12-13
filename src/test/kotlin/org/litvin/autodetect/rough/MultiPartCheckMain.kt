package org.litvin.autodetect.rough

import org.litvin.ApplicationLayout
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectMode
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.DetectVideo
import org.litvin.autodetect.VideoIdentity
import org.litvin.media.FfprobeSourceFileProbe
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A197 item 29 check (S2): runs the release Rough runner through the app path on a video of one or several files, and
 * writes the result rows and the imported points of each run, for the comparison with the one-file run.
 *
 * The app path: the durations come from the probe of the New project window ([FfprobeSourceFileProbe]), the offsets
 * from [DetectVideo.ofFiles] (as the project timeline), the run from [OnnxRoughRunner.start] with the [DetectVideo]
 * and the work name of the file list, and the points from [DetectImport.checkVideo] and [DetectImport.plan] with the
 * clip times of the wizard. No window, no project file.
 *
 * Arguments: the model folder, the output folder, then one run spec for each run: `name=file1,file2[@startMs-endMs]`.
 * Output: `<out>/<name>.json` with the parts, the rows, the points, the warnings and the files of the progress.
 */
object MultiPartCheckMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val models = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val layout = ApplicationLayout.current()
        val probe = FfprobeSourceFileProbe { layout.ffprobeExecutable }
        val engine = OnnxRoughRunner(models, File(out, "work").apply { mkdirs() }, layout.ffmpegExecutable, layout.ffprobeExecutable)
        for (spec in args.drop(2)) {
            val (name, rest) = spec.split("=", limit = 2)
            val filesText = rest.substringBefore("@")
            val range = rest.substringAfter("@", "").takeIf { it.isNotEmpty() }?.split("-")?.let { it[0].toLong()..it[1].toLong() }
            val files = filesText.split(",").map { File(it) }
            val video = DetectVideo.ofFiles(files.map { file ->
                val info = probe.probe(file.absolutePath) ?: error("no probe: $file")
                file to info.file.durationMs
            })
            val project = File(out, "$name-project").apply { mkdirs() }
            val done = CountDownLatch(1)
            var end: DetectState? = null
            val fileParts = LinkedHashSet<String>()
            val stop = engine.listen { state ->
                if (state is DetectState.Running && state.fileNumber != null) fileParts += "${state.stage?.name}:${state.fileNumber}/${state.fileCount}"
                if (state is DetectState.Finished || state is DetectState.Failed) {
                    end = state
                    done.countDown()
                }
            }
            val settings = DetectSettings(level = DetectLevel.BASIC, mode = DetectMode.ROUGH).normalized()
            val t0 = System.nanoTime()
            check(engine.start(project, VideoIdentity.workName(project, video), video, settings, video.seconds, range)) { "no start: $name" }
            done.await(3, TimeUnit.HOURS)
            stop()
            val seconds = (System.nanoTime() - t0) / 1e9
            val finished = end as? DetectState.Finished ?: error("run $name: $end")
            val result = DetectResult.read(finished.resultFile)
            val problem = DetectImport.checkVideo(result, video)
            val plan = DetectImport.plan(result, emptyList(), advanced = false, settings = settings, rangeMs = range)
            val report = linkedMapOf(
                "name" to name,
                "files" to files.map { it.name },
                "offsetsMs" to video.parts.map { it.offsetMs },
                "durationsMs" to video.parts.map { it.durationMs },
                "range" to range?.let { listOf(it.first, it.last) },
                "runSeconds" to seconds,
                "importProblem" to problem?.toString(),
                "warnings" to result.warnings,
                "parts" to result.parts,
                "fileParts" to fileParts.toList(),
                "rows" to result.rallies.map { listOf(it.start, it.end, it.prob) },
                "points" to plan.points.map { listOf(it.startMs, it.endMs) },
            )
            DetectJson.mapper.writerWithDefaultPrettyPrinter().writeValue(File(out, "$name.json"), report)
            println("run $name: ${result.rallies.size} rows, ${plan.points.size} points, ${"%.0f".format(java.util.Locale.ROOT, seconds)} s, problem $problem")
            engine.reset()
        }
        System.exit(0)
    }
}
