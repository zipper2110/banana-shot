package org.litvin.autodetect.rough

import org.litvin.ApplicationLayout
import java.io.File
import java.lang.management.ManagementFactory
import kotlin.concurrent.thread

/**
 * Runs the Rough pipeline (A191) on one video and writes its output for the lab comparison (ws/s5/a191/compare.py):
 * the files of [RoughOutput]. Usage: RoughRunMain <video> <out folder> <model folder> [threads] [t0 t1]. With t0 and t1
 * (seconds), the run has a match range (a range-only read); the features and prob.npy are then the read seconds only.
 */
object RoughRunMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val models = File(args[2])
        val threads = args.getOrNull(3)?.toInt() ?: Runtime.getRuntime().availableProcessors()
        val range = if (args.size >= 6) args[4].toDouble()..args[5].toDouble() else null
        val layout = ApplicationLayout.current()
        var peakHeap = 0L
        var running = true
        val mem = ManagementFactory.getMemoryMXBean()
        val sampler = thread(isDaemon = true) {
            while (running) {
                peakHeap = maxOf(peakHeap, mem.heapMemoryUsage.used + mem.nonHeapMemoryUsage.used)
                Thread.sleep(200)
            }
        }
        var last = ""
        val t = System.nanoTime()
        val r = RoughPipeline(layout.ffmpegExecutable, layout.ffprobeExecutable, models, threads).run(video, rangeOf = { range }, progress = { s, p ->
            val line = "$s ${(p * 10).toInt() * 10} %"
            if (line != last) { println("${"%.1f".format((System.nanoTime() - t) / 1e9)} s  $line"); last = line }
        })
        running = false
        sampler.join(500)
        RoughOutput.write(out, r, mapOf(
            "video" to video.absolutePath, "threads" to threads, "peakJvmBytes" to peakHeap,
            "totalSeconds" to (System.nanoTime() - t) / 1e9,
            "range" to range?.let { listOf(it.start, it.endInclusive) },
            "from" to r.parts.firstOrNull()?.from, "to" to r.parts.firstOrNull()?.to,
            "firstPicture" to r.parts.firstOrNull()?.let { RoughPipeline.pictureSpan(it).first },
        ))
        println("done: ${r.rows.size} rows, ${r.seconds} s of video, stages ${r.stageSeconds}, peak JVM ${peakHeap shr 20} MB")
    }
}
