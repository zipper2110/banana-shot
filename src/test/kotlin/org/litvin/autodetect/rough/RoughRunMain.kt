package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.DataOutputStream
import java.io.File
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * Runs the Rough pipeline (A191) on one video and writes its output for the lab comparison (ws/s5/a191/compare.py):
 * rows.json (rows, stage times, peak heap), prob.npy, audio.npy, mel.npy, dino.npy (by picture), dinodelta.npy and
 * picture_times.npy. Usage: RoughRunMain <video> <out folder> <model folder> [threads]
 */
object RoughRunMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val models = File(args[2])
        val threads = args.getOrNull(3)?.toInt() ?: Runtime.getRuntime().availableProcessors()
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
        val r = RoughPipeline(layout.ffmpegExecutable, layout.ffprobeExecutable, models, threads).run(video, progress = { s, p ->
            val line = "$s ${(p * 10).toInt() * 10} %"
            if (line != last) { println("${"%.1f".format((System.nanoTime() - t) / 1e9)} s  $line"); last = line }
        })
        running = false
        sampler.join(500)
        npy(File(out, "prob.npy"), arrayOf(r.prob))
        npy(File(out, "audio.npy"), r.audio)
        npy(File(out, "mel.npy"), r.mel)
        npy(File(out, "dino.npy"), r.dino)
        npy(File(out, "dinodelta.npy"), r.dinodelta)
        npy(File(out, "picture_times.npy"), arrayOf(FloatArray(r.probe.pictureTimes.size) { r.probe.pictureTimes[it].toFloat() }))
        ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(File(out, "rows.json"), mapOf(
            "video" to video.absolutePath, "seconds" to r.seconds, "fps1" to r.probe.fps1, "pictures" to r.dino.size,
            "threads" to threads, "stageSeconds" to r.stageSeconds, "peakJvmBytes" to peakHeap,
            "totalSeconds" to (System.nanoTime() - t) / 1e9, "pixelPath" to "1920 nv12, PIL reduce(2) + BILINEAR",
            "rows" to r.rows.map { listOf(it.start, it.end, it.prob) },
        ))
        println("done: ${r.rows.size} rows, ${r.seconds} s of video, stages ${r.stageSeconds}, peak JVM ${peakHeap shr 20} MB")
    }

    /** A float32 .npy file; one row becomes a 1-D array. */
    private fun npy(file: File, rows: Array<FloatArray>) {
        val cols = rows.firstOrNull()?.size ?: 0
        val shape = if (rows.size == 1) "($cols,)" else "(${rows.size}, $cols)"
        var header = "{'descr': '<f4', 'fortran_order': False, 'shape': $shape, }"
        val pad = 64 - (10 + header.length + 1) % 64
        header += " ".repeat(pad % 64) + "\n"
        DataOutputStream(file.outputStream().buffered()).use { o ->
            o.write(byteArrayOf(0x93.toByte()) + "NUMPY".toByteArray() + byteArrayOf(1, 0))
            o.write(header.length and 0xFF); o.write(header.length shr 8)
            o.write(header.toByteArray())
            val bb = ByteBuffer.allocate(cols * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (row in rows) { bb.clear(); for (v in row) bb.putFloat(v); o.write(bb.array()) }
        }
    }
}
