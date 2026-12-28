package org.litvin.autodetect.rough

import org.junit.jupiter.api.io.TempDir
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.DetectVideo
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The time left and the total bar of 6 real runs on 2 PCs (2026-12-28), as numbers: PC 1 has 8 cores and 16 logical
 * processors, PC 2 has 8 cores and 8 logical processors (no SMT). All runs used the GPU decode.
 */
class RoughTimeLeftTest {
    /**
     * [seconds]: the real time of the media, sound, picture, rally, serve and search stages; null: skipped (a continued run).
     * [start]: the part of the picture stage that an earlier run did. [plan] and [left]: the estimate before the run and half
     * way through the picture stage, in min.
     */
    private class Real(
        val name: String, val fromS: Double, val toS: Double, val totalS: Double, val logical: Int, val speeds: List<OrtSelector.Speed>?,
        val seconds: List<Double?>, val plan: Double, val left: Double, val start: Double = 0.0,
    )

    private val pc1 = listOf(OrtSelector.Speed(10.0, 100.0), OrtSelector.Speed(25.0, 100.0), OrtSelector.Speed(25.0, 100.0))
    private val pc2 = listOf(OrtSelector.Speed(443.7895, 4621.6761), OrtSelector.Speed(110.108, 272.3186), OrtSelector.Speed(39.1871, 50.0352))

    private val runs = listOf(
        Real("PC 1, run 1", 1321.776, 3122.044, 7059.0, 16, pc1, listOf(52.0, 66.9, 436.6, 1.9, 192.1, 314.7), 13.8, 12.3),
        Real("PC 1, run 2", 56.85, 1293.348, 7059.0, 16, pc1, listOf(44.8, 72.2, 186.9, 1.7, 165.2, 212.7), 11.3, 7.7),
        Real("PC 1, run 3", 3145.725, 5192.342, 7059.0, 16, pc1, listOf(39.6, 63.5, 207.4, 1.9, 220.9, 384.4), 14.9, 11.6),
        Real("PC 1, run 4", 691.197, 4160.65, 6688.0, 16, pc1, listOf(42.0, 56.0, 299.4, 3.0, 353.7, 389.6), 21.0, 18.8),
        Real("PC 2, the models on the GPU", 1149.353, 5546.0, 5546.0, 8, pc2, listOf(null, null, 233.3, 1.8, 896.5, 711.5), 32.8, 32.2, start = 0.269),
        Real("PC 2, the models on the CPU", 910.69, 5546.0, 5546.0, 8, null, listOf(13.5, 16.7, 738.8, 1.6, 1584.3, 2074.3), 68.4, 64.7),
    )

    private val codes = listOf("media", "audio", "image", "rallies", "serve", "deepSearch")

    private fun runner(dir: File, logical: Int, cores: Int?, speeds: List<OrtSelector.Speed>?, gpuDecode: Boolean = true): OnnxRoughRunner {
        val models = File(dir, "models").apply { mkdirs() }
        File(models, RoughPose.DETECTOR_FILE).writeText("x")
        File(models, RoughPose.POSE_FILE).writeText("x")
        val names = OnnxRoughRunner.detectionModels(models).map { it.name }
        return OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = logical, deepEngine = { _, _, _, _, _ -> error("not run") },
            speeds = { speeds?.let { names.zip(it).toMap() } ?: emptyMap() }, gpuNext = { speeds != null }, gpuDecode = { gpuDecode },
            readSpeeds = {}, realCores = { cores })
    }

    @Test
    fun `half way through the picture stage, the time left of 6 real runs is within 4 min, and the total bar never goes back`(@TempDir dir: File) {
        for (r in runs) {
            val runner = runner(dir, r.logical, 8, r.speeds)
            val range = (r.fromS * 1000).toLong()..(r.toS * 1000).toLong()
            runner.estimateSeconds(DetectVideo.ofFiles(listOf(File(dir, "v.mp4") to (r.totalS * 1000).toLong())), range)
            var now = 0L
            val feed = runner.feed.apply { nowMs = { now } }
            feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, ballPass = false, videoSeconds = OnnxRoughRunner.readSeconds(range, r.totalS),
                weights = OnnxRoughRunner.rangeWeights(runner.stageWeights, range, r.totalS)))
            fun shown() = DetectProgress.of(feed.state as DetectState.Running, now)
            codes.zip(r.seconds).filter { it.second == null }.forEach { feed.stageSkip(it.first) }
            assertEquals(r.plan, shown().leftSeconds!! / 60.0, 0.1, "${r.name}: the plan")
            val end = r.seconds.sumOf { it ?: 0.0 }
            var t = 0.0
            var total = 0.0
            for ((code, seconds) in codes.zip(r.seconds)) {
                if (seconds == null) continue
                now = (t * 1000).toLong()
                feed.stageStart(code)
                feed.progress(code, 0.0)
                val from = if (code == "image") r.start else 0.0
                if (from > 0) feed.progress(code, from, start = true)
                for (i in 0 until 100) {
                    now = ((t + seconds * i / 100) * 1000).toLong()
                    // the media and the rally stages send only the part 0
                    if (i > 0 && code !in setOf("media", "rallies")) feed.progress(code, from + (1 - from) * i / 100)
                    val p = shown()
                    assertTrue(p.totalPart >= total - 1e-9, "${r.name}, $code $i: the total bar goes from $total to ${p.totalPart}")
                    total = p.totalPart
                    if (code == "image" && i == 50) {
                        val left = p.leftSeconds!! / 60.0
                        assertEquals(r.left, left, 0.1, r.name)
                        assertTrue(abs(left - (end - now / 1000.0) / 60) <= 4.0, "${r.name}: $left min, and ${(end - now / 1000.0) / 60} min really stay")
                    }
                }
                t += seconds
            }
            assertTrue(total > 0.97, "${r.name}: the end of the bar is $total")
        }
    }

    @Test
    fun `the cores change only the work of the CPU, and the image stage never`(@TempDir dir: File) {
        val gpu = OnnxRoughRunner.GPU_DECODE
        val cpu = OnnxRoughRunner.CPU_DECODE
        val names = listOf("dinov2", "yolox", "hrnet")
        val fast = names.zip(pc2).toMap()
        fun of(speeds: Map<String, OrtSelector.Speed>, costs: DecodeCosts, factor: Double) = DeviceSpeed.of(speeds, names, costs = costs, coreFactor = factor)
        // all on the GPU: no change
        assertEquals(of(fast, gpu, 1.0).serve, of(fast, gpu, 2.0).serve, 1e-12)
        assertEquals(of(fast, gpu, 1.0).deep, of(fast, gpu, 2.0).deep, 1e-12)
        // the models on the GPU, the decode on the CPU: only the rest
        assertEquals(of(fast, cpu, 1.0).serve + (1 - cpu.serveShare), of(fast, cpu, 2.0).serve, 1e-12)
        // the models on the CPU, the decode on the GPU: only the models
        assertEquals(1 + gpu.deepShare, of(emptyMap(), gpu, 2.0).deep, 1e-12)
        // all on the CPU: all
        assertEquals(2.0, of(emptyMap(), cpu, 2.0).serve, 1e-12)
        // one model on the CPU: the mean of its CPU time here and the ratio of the other
        val mixed = fast + ("hrnet" to OrtSelector.Speed.CPU)
        assertEquals((1 - gpu.serveShare) + gpu.serveShare * (110.108 / 272.3186 + 2) / 2, of(mixed, gpu, 2.0).serve, 1e-12)
        for (speeds in listOf(fast, mixed, emptyMap())) assertEquals(of(speeds, gpu, 1.0).image, of(speeds, gpu, 2.0).image, 1e-12)
    }

    @Test
    fun `the estimate uses the real cores, else half of the logical processors, and the threads stay`(@TempDir dir: File) {
        fun serve(logical: Int, cores: Int?) = runner(dir, logical, cores, null, gpuDecode = false).stageWeights.getValue(DetectStage.SERVE)
        assertEquals(OnnxRoughRunner.SERVE_SECONDS, serve(8, 8), 1e-12)
        assertEquals(2 * OnnxRoughRunner.SERVE_SECONDS, serve(8, 4), 1e-12)
        assertEquals(OnnxRoughRunner.SERVE_SECONDS * OnnxRoughRunner.coreFactor(RoughImage.cores(8)), serve(8, null), 1e-12)
        assertEquals(listOf(8.0, 2.0, 1.0, 1.0), listOf(1, 4, 8, 16).map { OnnxRoughRunner.coreFactor(it) })
        // the thread rule does not know the real cores
        assertEquals(4, OnnxRoughRunner.poseThreads(8, "Windows 11", "amd64"))
        assertEquals(4, RoughImage.ortThreads(8, "Windows 11", "amd64"))
    }

    @Test
    fun `the count of the cores is null when it cannot be read`() {
        assertEquals(8, ProcessorCores.count(windows = true) { 8 })
        assertNull(ProcessorCores.count(windows = true) { 0 })
        assertNull(ProcessorCores.count(windows = true) { error("no answer") })
        assertNull(ProcessorCores.count(windows = true) { throw UnsatisfiedLinkError("no function") })
        assertNull(ProcessorCores.count(windows = false) { 8 })
        ProcessorCores.count()?.let { assertTrue(it in 1..Runtime.getRuntime().availableProcessors().coerceAtLeast(64), "$it cores") }
    }
}
