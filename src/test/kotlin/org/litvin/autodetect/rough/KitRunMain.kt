package org.litvin.autodetect.rough

import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * A192: the Rough run of the portable test kit. It runs on the runtime of the release app image, which has no
 * java.management module, so it measures the JVM memory with [Runtime] only. The kit script measures the memory of the
 * process tree (java and ffmpeg).
 *
 * Usage: KitRunMain <video> <out folder> <natives folder of the app image (natives\windows-x64)>
 * The natives folder has ffmpeg\bin, models and onnxruntime. The output is the same as [RoughRunMain].
 */
object KitRunMain {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 3) { "Usage: KitRunMain <video> <out folder> <natives folder>" }
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val natives = File(args[2])
        val exe = if (System.getProperty("os.name").lowercase(Locale.ROOT).startsWith("windows")) ".exe" else ""
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg$exe")
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe$exe")
        val models = File(natives, "models")
        for (f in listOf(video, ffmpeg, ffprobe, models)) require(f.exists()) { "Not found: $f" }
        if (System.getProperty("onnxruntime.native.path") == null) {
            File(natives, "onnxruntime").takeIf { it.isDirectory }?.let { System.setProperty("onnxruntime.native.path", it.absolutePath) }
        }
        val threads = Runtime.getRuntime().availableProcessors()
        println("Video: ${video.name}, ${threads} threads")

        val rt = Runtime.getRuntime()
        var peak = 0L
        val running = AtomicBoolean(true)
        val sampler = thread(isDaemon = true, name = "kit-memory") {
            while (running.get()) {
                peak = maxOf(peak, rt.totalMemory() - rt.freeMemory())
                Thread.sleep(200)
            }
        }
        var last = ""
        val t = System.nanoTime()
        val r = RoughPipeline(ffmpeg.absolutePath, ffprobe.absolutePath, models, threads).run(video, progress = { s, p ->
            val line = "$s ${(p * 10).toInt() * 10} %"
            if (line != last) {
                println(String.format(Locale.ROOT, "%6.1f s  %s", (System.nanoTime() - t) / 1e9, line))
                last = line
            }
        })
        val total = (System.nanoTime() - t) / 1e9
        running.set(false)
        sampler.join(500)
        RoughOutput.write(out, r, mapOf(
            "video" to video.name, "threads" to threads, "peakJvmBytes" to peak, "totalSeconds" to total, "kit" to true,
            "java" to System.getProperty("java.version"),
        ))
        println(String.format(Locale.ROOT, "Done: %d rows, %d s of video in %.1f s, stages %s, JVM peak %d MB",
            r.rows.size, r.seconds, total, r.stageSeconds, peak shr 20))
    }
}
