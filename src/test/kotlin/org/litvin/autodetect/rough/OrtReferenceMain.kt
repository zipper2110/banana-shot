package org.litvin.autodetect.rough

import java.io.File

/**
 * Makes the stored outputs of the GPU self-test ([OrtReference]) with the CPU: `<out folder>/<model>.bin`. Run it again
 * after a new model file or a change of [OrtTestInput], with the out folder src/main/resources/autodetect/ort.
 * Usage: OrtReferenceMain <models folder> <out folder>. It also prints what the models find in the test pictures.
 */
object OrtReferenceMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val models = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val threads = Runtime.getRuntime().availableProcessors()
        for (m in models(models, threads)) {
            val outputs = CpuDevice.open(m, null).use { it.run(m.testInput(), m.batch) }
            OrtReference.of(m.sha, outputs).write(File(out, "${m.name}.bin"))
            println("${m.name}: ${File(out, "${m.name}.bin").length()} bytes, outputs ${outputs.map { it.remaining() }}")
            if (m.name == "yolox") println("  persons: " + RoughPose.decodeYolox(outputs[0], 85, 1.0).map { b -> b.map { Math.round(it * 100) / 100f } })
            if (m.name == "hrnet") println("  heatmap maxima: " + (0 until 17).map { k -> (0 until 64 * 48).maxOf { outputs[0].get(k * 64 * 48 + it) }.let { Math.round(it * 100) / 100f } })
        }
    }

    fun models(folder: File, threads: Int): List<OrtModel> = listOf(
        RoughImage.ortModel(File(folder, RoughPipeline.DINO_FILE), RoughImage.ortThreads(threads)),
        RoughPose.detectorModel(File(folder, RoughPose.DETECTOR_FILE), minOf(threads, 8)),
        RoughPose.poseModel(File(folder, RoughPose.POSE_FILE), minOf(threads, 8)),
    )
}
