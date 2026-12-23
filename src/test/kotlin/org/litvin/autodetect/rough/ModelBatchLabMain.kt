package org.litvin.autodetect.rough

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * S5 lab tool (essential data, experiment 6): the time of one HRNet pose run for each batch size, and of one YOLOX run,
 * on one [WebGpuDevice] opened directly (no self-test; the lab PC). Random inputs; only the time counts.
 *
 * Usage: ModelBatchLabMain <models folder> [batch sizes, default 1,2,4,8,16,32]
 * Output: one line for each model and batch: the ms of one run and the ms for each row.
 */
object ModelBatchLabMain {
    private val gpu = WebGpuDevice()

    @JvmStatic
    fun main(args: Array<String>) {
        val models = File(args[0])
        val sizes = args.getOrNull(1)?.split(",")?.map { it.trim().toInt() } ?: listOf(1, 2, 4, 8, 16, 32)
        val threads = Runtime.getRuntime().availableProcessors()
        val det = RoughPose.detectorModel(File(models, RoughPose.DETECTOR_FILE), threads)
        time("yolox", det, 1, 3 * 640 * 640)
        for (b in listOf(8, 16, 32)) time("dinov2", RoughImage.ortModel(File(models, RoughPipeline.DINO_FILE), threads, b), b, 252 * 448 * 3)
        val base = RoughPose.poseModel(File(models, RoughPose.POSE_FILE), threads)
        for (b in sizes) {
            val m = OrtModel(base.name + "-b$b", base.file, base.input, base.rowShape, b, base.freeDimension, base.outputs, base.limit,
                base.threads, base.spin, base.interOp, base.testInput)
            time("hrnet", m, b, 3 * 256 * 192)
        }
    }

    private fun time(name: String, model: OrtModel, rows: Int, rowFloats: Int) {
        val net = gpu.open(model, null)
        net.use {
            val input = ByteBuffer.allocateDirect(4 * rows * rowFloats).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val r = java.util.Random(7)
            for (i in 0 until rows * rowFloats) input.put(i, r.nextFloat())
            repeat(3) { run(net, input, rows) }
            val n = 20
            val t = System.nanoTime()
            repeat(n) { run(net, input, rows) }
            val ms = (System.nanoTime() - t) / 1e6 / n
            println("%s batch %d: %.1f ms for one run, %.2f ms for each row".format(name, rows, ms, ms / rows))
        }
    }

    private fun run(net: OrtNet, input: FloatBuffer, rows: Int) {
        input.position(0)
        net.run(input, rows)
    }
}
