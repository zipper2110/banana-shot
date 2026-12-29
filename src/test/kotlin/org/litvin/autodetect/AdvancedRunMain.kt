package org.litvin.autodetect

import org.litvin.autodetect.rough.OnnxRoughRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.system.exitProcess

/**
 * A lab tool: one Advanced run with no window, on the same [AdvancedRunner] as the Detect tab (Basic, then the lab script
 * with `rows`). A Basic result that is ready in the project folder is used. A stopped run continues with the same values.
 *
 * It writes only to its arguments and to its own app data: the property `bananashot.appDataDir` is necessary, so that it
 * never uses the app data of the user. It prints a line for each new state. The exit code is 0 only for a finished run.
 *
 * Arguments: the video, the work root of Basic, the work root of the script, the project folder, the models folder, the
 * natives folder (`ffmpeg/bin`, `onnxruntime`), python, `detect.py`, HF_HOME, the start and the end of the range in ms.
 */
fun main(args: Array<String>) {
    require(args.size == 11) { "11 arguments are necessary, see the comment of AdvancedRunMain" }
    val appData = File(requireNotNull(System.getProperty("bananashot.appDataDir")) { "bananashot.appDataDir is not set" })
    val (video, basicRoot, scriptRoot, project, models) = args.take(5).map(::File)
    val natives = File(args[5])
    val (python, script, hfHome) = args.slice(6..8)
    val range = args[9].toLong()..args[10].toLong()
    val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe")
    val ffprobe = File(natives, "ffmpeg/bin/ffprobe.exe")
    for (f in listOf(video, models, ffmpeg, ffprobe, File(python), File(script))) require(f.exists()) { "Not found: $f" }
    listOf(appData, basicRoot, scriptRoot, project).forEach { it.mkdirs() }
    System.setProperty("onnxruntime.native.path", File(natives, "onnxruntime").absolutePath)

    val basic = OnnxRoughRunner(models, basicRoot, ffmpeg.absolutePath, ffprobe.absolutePath)
    val lab = DetectRunner(DetectLab(python, script, scriptRoot.absolutePath, mapOf("HF_HOME" to hfHome)), appData)
    val runner = AdvancedRunner(basic, lab, advancedAllowed = { true })
    val settings = DetectSettings(level = DetectLevel.ADVANCED, format = DetectSettings.FORMAT_SINGLES).normalized()
    val ready = AdvancedRunner.readyBasic(project, video, settings, range, basic.modelId)
    println("settings $settings, model ${basic.modelId}, ready Basic result: ${ready?.name}")

    val ended = CountDownLatch(1)
    val t0 = System.nanoTime()
    var last = ""
    runner.listen { state ->
        if (state is DetectState.Running) {
            val line = "%s %.4f".format(java.util.Locale.ROOT, state.stage, state.progress ?: -1.0)
            if (line != last) println("STATE %.1f %s".format(java.util.Locale.ROOT, (System.nanoTime() - t0) / 1e9, line))
            last = line
        }
        if (state is DetectState.Finished || state is DetectState.Failed) ended.countDown()
    }
    val started = runner.start(project, DetectRunner.workName(project, video), video, settings, null, range)
    if (!started) {
        println("END not started: ${runner.state}")
        exitProcess(1)
    }
    ended.await()
    val end = runner.state
    println("END after %.1f s: %s".format(java.util.Locale.ROOT, (System.nanoTime() - t0) / 1e9, end))
    (end as? DetectState.Finished)?.let { println("RESULT ${it.resultFile}") }
    exitProcess(if (end is DetectState.Finished) 0 else 1)
}
