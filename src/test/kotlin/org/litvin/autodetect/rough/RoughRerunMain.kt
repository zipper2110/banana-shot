package org.litvin.autodetect.rough

import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import java.io.File
import java.util.concurrent.CountDownLatch

/**
 * Lab tool (BC01 retrain): runs the app Rough run ([OnnxRoughRunner]) again on a work folder that has the rough-resume
 * cache of an earlier run. The media, sound and picture stages come from the cache; the rally stage (with the model of
 * [models]) and the serve step run again. So the rows are the app rows of the new rally model: the same row rules, the
 * still-row rule, the serve step and the fault rule. The result is the file result.json of the work folder.
 *
 * Usage: RoughRerunMain <video> <work root> <work name> <models folder> <natives folder> <t0 ms> <t1 ms> [format]
 * The natives folder has ffmpeg\bin and onnxruntime. The models folder has the 4 model files of the Rough level.
 * With -Drerun.fresh=true the run needs no cache: all stages run (a first run that makes the cache).
 */
object RoughRerunMain {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 7) { "Usage: RoughRerunMain <video> <work root> <work name> <models> <natives> <t0 ms> <t1 ms> [format]" }
        val video = File(args[0])
        val workRoot = File(args[1])
        val workName = args[2]
        val models = File(args[3])
        val natives = File(args[4])
        val range = args[5].toLong()..args[6].toLong()
        val format = args.getOrNull(7) ?: "singles"
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe")
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe.exe")
        val fresh = System.getProperty("rerun.fresh") == "true"
        val needed = listOfNotNull(video, File(workRoot, "$workName/${RoughResume.FOLDER}").takeUnless { fresh }, models, ffmpeg, ffprobe)
        for (f in needed) {
            require(f.exists()) { "Not found: $f" }
        }
        System.setProperty("onnxruntime.native.path", File(natives, "onnxruntime").absolutePath)
        val project = File(workRoot, "$workName-project").apply { mkdirs() }
        val runner = OnnxRoughRunner(models, workRoot, ffmpeg.absolutePath, ffprobe.absolutePath)
        val done = CountDownLatch(1)
        var end: DetectState? = null
        var last = ""
        val t = System.nanoTime()
        runner.listen { s ->
            when (s) {
                is DetectState.Running -> {
                    // the picture stage must come from the cache (about 1 h of work otherwise): a miss stops the run
                    if (!fresh && s.stage == DetectStage.IMAGE && DetectStage.IMAGE.code !in s.skipped && (s.progress ?: 0.0) > 0.0) {
                        println("The picture cache does not match: stop")
                        runner.stop()
                    }
                    val line = "${s.stage} ${((s.progress ?: 0.0) * 10).toInt() * 10} %"
                    if (line != last) {
                        println("%7.1f s  %s".format((System.nanoTime() - t) / 1e9, line))
                        last = line
                    }
                }
                is DetectState.Finished, is DetectState.Failed -> {
                    end = s
                    done.countDown()
                }
                else -> Unit
            }
        }
        val settings = DetectSettings(ballPass = false, level = DetectLevel.BASIC, format = format)
        check(runner.start(project, workName, video, settings, null, range)) { "The run did not start" }
        done.await()
        println("end: $end after %.1f s".format((System.nanoTime() - t) / 1e9))
        if (end is DetectState.Failed) System.exit(1)
    }
}
