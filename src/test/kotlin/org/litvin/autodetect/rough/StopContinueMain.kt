package org.litvin.autodetect.rough

import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

/**
 * Lab check of a Stop and "Continue the run" in one JVM, as the app does it ([OnnxRoughRunner.stop], then
 * [OnnxRoughRunner.start] with the same work name), with the real ffmpeg, models and GPU. It stops while an ffmpeg
 * process of this JVM runs, and prints: the time that the stop took, the ffmpeg processes that stay, the GPU method
 * ([RoughMedia.HwDecode.method]) before and after the stop, and the saved parts. Compare the result.json of the work
 * folder with that of a run with no stop.
 *
 * Usage: StopContinueMain <video> <work root> <work name> <models> <natives> <t0 ms> <t1 ms> <none|image|deep> [end]
 * "image" stops at 30 % of the image stage, "deep" stops when the first gap of the deep search is saved. With "end" the
 * run does not continue after the stop. The natives folder has ffmpeg\bin and onnxruntime.
 */
object StopContinueMain {
    private val t0 = System.nanoTime()

    private fun say(text: String) = println("@check %7.2f s  %s".format(Locale.ROOT, (System.nanoTime() - t0) / 1e9, text))

    private fun ffmpegs(): List<Long> = ProcessHandle.current().children().filter { it.isAlive && it.info().command().orElse("").endsWith("ffmpeg.exe") }
        .map { it.pid() }.toList()

    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 8) { "Usage: StopContinueMain <video> <work root> <work name> <models> <natives> <t0 ms> <t1 ms> <none|image|deep> [end]" }
        val video = File(args[0])
        val workRoot = File(args[1])
        val work = args[2]
        val natives = File(args[4])
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath
        val stopAt = args[7]
        System.setProperty("onnxruntime.native.path", File(natives, "onnxruntime").absolutePath)
        val project = File(workRoot, "$work-project").apply { mkdirs() }
        val saved = File(workRoot, "$work/${RoughResume.FOLDER}")
        val runner = OnnxRoughRunner(File(args[3]), workRoot, ffmpeg, File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath)
        val settings = DetectSettings(ballPass = false, level = DetectLevel.BASIC, format = "singles")

        fun start() = check(runner.start(project, work, video, settings, null, args[5].toLong()..args[6].toLong())) { "The run did not start" }

        /** Waits for the end of the run; [each] sees each state. */
        fun await(each: (DetectState.Running) -> Unit = {}): DetectState {
            var stage: DetectStage? = null
            while (true) {
                val s = runner.state
                if (s !is DetectState.Running) return s
                if (s.stage != stage) say("stage ${s.stage}, skipped ${s.skipped}").also { stage = s.stage }
                each(s)
                Thread.sleep(5)
            }
        }

        say("start, stop at: $stopAt")
        start()
        if (stopAt != "none") {
            var stopNanos = 0L
            val end = await { s ->
                val due = when (stopAt) {
                    "image" -> s.stage == DetectStage.IMAGE && (s.progress ?: 0.0) >= 0.3
                    "deep" -> s.stage == DetectStage.DEEP && File(saved, "deep").list().orEmpty().any { it.startsWith("trig-") && it.endsWith(".bin") }
                    else -> error("stop at $stopAt")
                }
                if (stopNanos == 0L && due) {
                    val live = ffmpegs()
                    if (live.isNotEmpty()) {
                        say("STOP in ${s.stage} at ${s.progress}, active ffmpeg $live, GPU method ${RoughMedia.HwDecode.method(ffmpeg)}")
                        stopNanos = System.nanoTime()
                        runner.stop()
                    }
                }
            }
            check(stopNanos != 0L) { "The run ended before the stop: $end" }
            say("the stop took %.2f s, end %s".format(Locale.ROOT, (System.nanoTime() - stopNanos) / 1e9, end))
            say("after the stop: ffmpeg ${ffmpegs()}, GPU method ${RoughMedia.HwDecode.method(ffmpeg)}")
            say("saved: " + saved.walk().filter { it.isFile }.joinToString { "${it.name} ${it.length()}" })
            if (args.getOrNull(8) == "end") exitProcess(0)
            say("CONTINUE")
            start()
        }
        val end = await()
        say("end: $end, GPU method ${RoughMedia.HwDecode.method(ffmpeg)}")
        exitProcess(if (end is DetectState.Finished) 0 else 1)
    }
}
