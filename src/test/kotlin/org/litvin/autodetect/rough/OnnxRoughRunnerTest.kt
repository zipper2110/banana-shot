package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.DetectVideo
import java.io.File

/** A191: the match range of the Rough runner (as detect.match_range) and its result.json (read by DetectResult). */
class OnnxRoughRunnerTest {
    @Test
    fun `the match range has whole seconds and is null for the full video`() {
        assertEquals(12 to 3600, OnnxRoughRunner.matchRange(12_500L..3_599_200L, 3921))
        assertNull(OnnxRoughRunner.matchRange(0L..3_921_000L, 3921))
        assertNull(OnnxRoughRunner.matchRange(null, 3921))
        assertEquals(100 to 3921, OnnxRoughRunner.matchRange(100_000L..5_000_000L, 3921))
        assertThrows<IllegalArgumentException> { OnnxRoughRunner.matchRange(10_000L..19_000L, 3921) }
    }

    @Test
    fun `the result file is read by DetectResult`(@TempDir dir: File) {
        val video = File(dir, "v.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 120, doubleArrayOf(0.0, 1.0))
        val r = RoughPipeline.Result(
            listOf(RoughRows.Row(10.0, 25.0, 0.8), RoughRows.Row(40.0, 52.0, 0.6)), FloatArray(120), 120, probe,
            emptyArray(), emptyArray(), emptyArray(), emptyArray(), mapOf("media" to 1.0, "image" to 9.04),
        )
        val file = File(dir, "result.json")
        DetectJson.mapper.writeValue(file, runner.resultJson(video, dir, DetectSettings(ballPass = false), r, 5 to 100, 12.0))
        val res = DetectResult.read(file)
        assertEquals(2, res.version)
        assertEquals(120, res.videoSeconds)
        assertEquals(listOf(5.0, 100.0), res.range)
        assertEquals(2, res.rallies.size)
        assertEquals(10.0, res.rallies[0].start, 1e-9)
        assertEquals(52.0, res.rallies[1].end, 1e-9)
        assertEquals("basedelta", res.rallyModel)
        assertEquals(9.0, res.stageSeconds["image"]!!, 1e-9)
    }

    /**
     * The rally model r4 (2026-12-23): a saved result of the r3 model ("model" d228e62ed3f3, the id of the r3 app files)
     * reads as before, with its rows and its curve. No reader checks the model id: it is a record only, so an old run
     * needs no new run, and the user's review and label work on it stays.
     */
    @Test
    fun `a saved result of the r3 model reads as before`(@TempDir dir: File) {
        val video = File(dir, "v.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 120, doubleArrayOf(0.0, 1.0))
        val prob = FloatArray(120) { if (it in 10..25) 0.8f else 0.05f }
        val r = RoughPipeline.Result(
            listOf(RoughRows.Row(10.0, 25.0, 0.8)), prob, 120, probe,
            emptyArray(), emptyArray(), emptyArray(), emptyArray(), mapOf("media" to 1.0),
        )
        val json = runner.resultJson(video, dir, DetectSettings(ballPass = false), r, null, 12.0) + ("model" to "d228e62ed3f3")
        val file = File(dir, "result.json")
        DetectJson.mapper.writeValue(file, json)
        val res = DetectResult.read(file)
        assertEquals(1, res.rallies.size)
        assertEquals(10.0, res.rallies[0].start, 1e-9)
        assertEquals(25.0, res.rallies[0].end, 1e-9)
        assertEquals("basedelta", res.rallyModel)
        val curve = res.curve!!.parts.single()
        assertEquals(120, curve.prob.size)
        assertEquals(0.8, curve.prob[10]!!, 1e-9)
    }

    @Test
    fun `the result of two files has the parts, the timeline length and the no-sound warning`(@TempDir dir: File) {
        val a = File(dir, "a.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val b = File(dir, "b.mp4").apply { writeBytes(ByteArray(1000) { (it * 3).toByte() }) }
        val video = DetectVideo.ofFiles(listOf(a to 60_040L, b to 59_500L))
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 61, doubleArrayOf(0.0, 1.0))
        val parts = listOf(
            RoughPipeline.PartInfo(0, a, 0.0, 60.04, 61, hasAudio = true, used = true, probe = probe),
            RoughPipeline.PartInfo(1, b, 60.04, 59.5, 60, hasAudio = false, used = true, probe = probe),
        )
        val r = RoughPipeline.Result(
            listOf(RoughRows.Row(70.04, 80.04, 0.8)), FloatArray(121), 121, probe,
            emptyArray(), emptyArray(), emptyArray(), emptyArray(), mapOf("media" to 1.0), parts, 119.54,
        )
        val file = File(dir, "result.json")
        DetectJson.mapper.writeValue(file, runner.resultJson(a, dir, DetectSettings(ballPass = false), r, null, 12.0, video.identity()))
        val res = DetectResult.read(file)
        assertEquals(120, res.videoSeconds)
        assertEquals(70.04, res.rallies[0].start, 1e-9)
        assertEquals(listOf("${OnnxRoughRunner.NO_SOUND_WARNING} b.mp4"), res.warnings)
        val json = DetectJson.mapper.readTree(file)
        assertEquals(video.identity(), json["videoId"].asText())
        assertEquals(listOf(0L, 60_040L), json["parts"].map { it["offsetMs"].asLong() })
        assertEquals(listOf(60_040L, 59_500L), json["parts"].map { it["durationMs"].asLong() })
        assertEquals(b.absolutePath, json["parts"][1]["path"].asText())
    }

    @Test
    fun `the estimate of several files counts only the seconds that the run reads`(@TempDir dir: File) {
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", threads = 16)
        val video = DetectVideo.ofFiles(listOf(File(dir, "a.mp4") to 600_000L, File(dir, "b.mp4") to 300_000L))
        assertEquals(900 * OnnxRoughRunner.SECONDS_PER_VIDEO_SECOND, runner.estimateSeconds(video, null)!!, 1e-9)
        fun time(read: Double, length: Double) = read * OnnxRoughRunner.SECONDS_PER_VIDEO_SECOND + OnnxRoughRunner.outsideSeconds(read, length)
        // the range 650 to 800 s is in file b (600 to 900 s): its seconds 0 to 200 and the 60 s margin after the range,
        // and the other 40 s at the outside time
        assertEquals(time(260.0, 300.0), runner.estimateSeconds(video, 650_000L..800_000L)!!, 1e-9)
        // the range 500 to 700 s: file a from 440 s to its end (160 s), file b from 0 to 160 s; outside: 440 s and 140 s
        assertEquals(time(160.0, 600.0) + time(160.0, 300.0), runner.estimateSeconds(video, 500_000L..700_000L)!!, 1e-9)
        assertEquals(true, runner.supportsSeveralFiles)
    }

    @Test
    fun `the Rough estimate does not scale with the threads, the serve step does`(@TempDir dir: File) {
        // E491: DINOv2 runs on 4 to 6 threads on each computer (before: 16 / threads, 2 x too long with 8 threads)
        val video = DetectVideo.ofFiles(listOf(File(dir, "a.mp4") to 400_000L, File(dir, "b.mp4") to 200_000L))
        for (threads in listOf(4, 8, 16)) {
            assertEquals(600 * OnnxRoughRunner.SECONDS_PER_VIDEO_SECOND,
                OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", threads = threads).estimateSeconds(video, null)!!, 1e-9)
        }
        val models = File(dir, "models").apply { mkdirs() }
        File(models, RoughPose.DETECTOR_FILE).writeText("x")
        File(models, RoughPose.POSE_FILE).writeText("x")
        // the serve step scales with the cores of this computer: 8 threads are 4 cores on x86 and 8 cores on Apple
        // silicon ([RoughImage.cores]); half of the threads give 2 x the time on both
        fun serve(threads: Int) = OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = threads).stageWeights.getValue(DetectStage.SERVE)
        assertEquals(OnnxRoughRunner.serveSecondsFor(8), serve(8), 1e-12)
        assertEquals(2 * serve(8), serve(4), 1e-12)
        assertEquals(OnnxRoughRunner.STAGE_SECONDS.getValue(DetectStage.IMAGE),
            OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = 8).stageWeights.getValue(DetectStage.IMAGE), 1e-12)
    }

    @Test
    fun `the serve estimate is scaled by the cores, and Apple silicon has one logical processor on each core`() {
        val s = OnnxRoughRunner.SERVE_SECONDS
        assertEquals(s, OnnxRoughRunner.serveSecondsFor(16, "Windows 11", "amd64"), 1e-12)
        assertEquals(2 * s, OnnxRoughRunner.serveSecondsFor(8, "Windows 11", "amd64"), 1e-12)
        assertEquals(s, OnnxRoughRunner.serveSecondsFor(32, "Windows 11", "amd64"), 1e-12, "the pose has at most 8 threads")
        assertEquals(2 * s, OnnxRoughRunner.serveSecondsFor(8, "Mac OS X", "x86_64"), 1e-12)
        // S6, the M1 (8 cores): 0.124 s measured; before, 0.21
        assertEquals(s, OnnxRoughRunner.serveSecondsFor(8, "Mac OS X", "aarch64"), 1e-12)
        assertEquals(listOf(1, 4, 8, 8), listOf(1, 8, 16, 8).zip(listOf("Windows 11", "Windows 11", "Windows 11", "Mac OS X"))
            .map { (n, os) -> RoughImage.cores(n, os, if (os.startsWith("Mac")) "aarch64" else "amd64") })
    }

    @Test
    fun `DINOv2 gets half of the logical processors minus 2, from 4 to 6, and all of them on Apple silicon`() {
        val logical = listOf(2, 4, 8, 12, 14, 16, 20, 64)
        assertEquals(listOf(4, 4, 4, 4, 5, 6, 6, 6), logical.map { RoughImage.ortThreads(it, "Windows 11", "amd64") })
        // an Intel Mac keeps the rule; Apple silicon has no SMT: all logical processors (S6, M1: 8 threads 91 s, 4 threads 113 s)
        assertEquals(listOf(4, 4, 4, 4, 5, 6, 6, 6), logical.map { RoughImage.ortThreads(it, "Mac OS X", "x86_64") })
        assertEquals(logical, logical.map { RoughImage.ortThreads(it, "Mac OS X", "aarch64") })
        assertEquals(4, RoughImage.ortThreads(8, "Linux", "aarch64"), "only macOS on arm64")
        // the property wins over both rules
        System.setProperty("bananashot.roughOrtThreads", "3")
        try {
            assertEquals(3, RoughImage.ortThreads(8, "Mac OS X", "aarch64"))
            assertEquals(3, RoughImage.ortThreads(16, "Windows 11", "amd64"))
        } finally {
            System.clearProperty("bananashot.roughOrtThreads")
        }
    }

    @Test
    fun `B-85 the estimate uses the self-test times of the GPU`(@TempDir dir: File) {
        val models = File(dir, "models").apply { mkdirs() }
        File(models, RoughPose.DETECTOR_FILE).writeText("x")
        File(models, RoughPose.POSE_FILE).writeText("x")
        val names = OnnxRoughRunner.detectionModels(models).map { it.name }
        // the RTX 3060 of the dev PC (WebGPU): DINOv2 141 / 1426 ms, the detector 43 / 226, the pose 27 / 53
        val rtx = mapOf(names[0] to OrtSelector.Speed(141.0, 1426.0), names[1] to OrtSelector.Speed(43.0, 226.0), names[2] to OrtSelector.Speed(27.0, 53.0))
        var speeds: Map<String, OrtSelector.Speed> = emptyMap()
        val deep = DeepSearchEngine { _, _, _, _, _ -> error("not run") }
        val runner = OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = deep, speeds = { speeds })
        // m1220: 6205 s, the match range 529 to 6075 s
        val video = DetectVideo.ofFiles(listOf(File(dir, "m1220.mp4") to 6_205_000L))
        val range = 529_000L..6_075_000L
        val hour = (6075 - 529) / 3600.0
        // the CPU decode (no video file here): the models on the CPU and on WebGPU (the fast reading of master)
        val cpu = runner.estimateSeconds(video, range)!!
        assertEquals(89.0, cpu / 60 / hour, 0.5, "no self-test: the CPU estimate")
        speeds = rtx
        val gpu = runner.estimateSeconds(video, range)!!
        assertEquals(0.532, gpu / cpu, 0.01)
        assertEquals(47.4, gpu / 60 / hour, 0.4)
        assertEquals(runner.stageWeights.getValue(DetectStage.IMAGE), OnnxRoughRunner.STAGE_SECONDS.getValue(DetectStage.IMAGE) * runner.speed().image, 1e-12)
        assertTrue(runner.stageWeights.getValue(DetectStage.DEEP) < OnnxRoughRunner.deepSecondsFor(16) * 0.55)
        // a fault of the source of the times gives the CPU estimate
        assertEquals(cpu, OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = deep, speeds = { error("x") })
            .estimateSeconds(video, range)!!, 1e-9)
    }

    @Test
    fun `B-84 the first self-test of a run sets the times of the later stages`(@TempDir dir: File) {
        val models = File(dir, "models").apply { mkdirs() }
        File(models, RoughPose.DETECTOR_FILE).writeText("x")
        File(models, RoughPose.POSE_FILE).writeText("x")
        val names = OnnxRoughRunner.detectionModels(models).map { it.name }
        var saved: Map<String, OrtSelector.Speed> = emptyMap()
        var speeds: Map<String, OrtSelector.Speed> = emptyMap()
        var reads = 0
        val runner = OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = 8, deepEngine = { _, _, _, _, _ -> error("not run") },
            speeds = { speeds }, readSpeeds = { reads++; speeds = saved })
        val cpu = runner.stageWeights
        fun weights() = (runner.feed.state as DetectState.Running).weights!!
        runner.feed.begin(DetectState.Running(dir, videoSeconds = 600.0, ballPass = false, weights = cpu))

        // no self-test (the CPU): the values of today
        runner.feed.stageStart("image")
        runner.modelsOpen("image", null, 600.0)
        assertEquals(cpu, weights())
        assertEquals(1, reads)

        // the M1: DINOv2 in the image stage, the detector and the pose in the serve step
        saved = mapOf(names[0] to OrtSelector.Speed(232.0, 822.0))
        runner.modelsOpen("image", null, 600.0)
        assertEquals(cpu.getValue(DetectStage.IMAGE), weights().getValue(DetectStage.IMAGE), "the image stage keeps its size in the bar")
        // the other models have no self-test yet: the careful ratio
        assertEquals(cpu.getValue(DetectStage.SERVE) * (1 - OnnxRoughRunner.SERVE_MODEL_SHARE * (1 - DeviceSpeed.CAREFUL_PEOPLE_RATIO)), weights().getValue(DetectStage.SERVE), 1e-9)
        val afterImage = weights()
        saved = saved + mapOf(names[1] to OrtSelector.Speed(53.0, 380.0), names[2] to OrtSelector.Speed(18.0, 91.0))
        runner.feed.stageStart("serve")
        runner.modelsOpen("serve", null, 600.0)
        assertEquals(afterImage + (DetectStage.DEEP to runner.stageWeights.getValue(DetectStage.DEEP)), weights(), "the serve step keeps its size")
        assertTrue(weights().getValue(DetectStage.DEEP) < 0.5 * cpu.getValue(DetectStage.DEEP))

        // the times are known: the models are not read again
        val n = reads
        runner.modelsOpen("serve", null, 600.0)
        assertEquals(n, reads)

        // a fault of the self-test times never stops the run
        val state = weights()
        OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", deepEngine = null, speeds = { error("x") }, readSpeeds = { error("y") }).modelsOpen("serve", null, 600.0)
        speeds = emptyMap()
        saved = emptyMap()
        runner.feed.stageStart("deepSearch")
        runner.modelsOpen("deepSearch", null, null)
        assertEquals(state, weights())
    }

    /** The time left (s) at each second of a run of 600 s of video on the M1 (S6), and the seconds that really stay. */
    private fun m1Run(dir: File, saved: Boolean): List<Triple<String, Long, Double>> {
        val models = File(dir, "models").apply { mkdirs() }
        File(models, RoughPose.DETECTOR_FILE).writeText("x")
        File(models, RoughPose.POSE_FILE).writeText("x")
        val names = OnnxRoughRunner.detectionModels(models).map { it.name }
        val m1 = mapOf(names[0] to OrtSelector.Speed(232.0, 822.0), names[1] to OrtSelector.Speed(53.0, 380.0), names[2] to OrtSelector.Speed(18.0, 91.0))
        var tested: Map<String, OrtSelector.Speed> = if (saved) m1 else emptyMap()
        var speeds = tested
        // 8 cores on each computer, as the M1: 8 logical processors on Apple silicon, else 16
        val threads = if (OnnxRoughRunner.poseThreads(8) == 8) 8 else 16
        val runner = OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = threads, deepEngine = { _, _, _, _, _ -> error("not run") },
            speeds = { speeds }, readSpeeds = { speeds = tested })
        var now = 0L
        val feed = runner.feed.apply { nowMs = { now } }
        feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 600.0, ballPass = false, weights = runner.stageWeights))
        val events = ArrayList<Pair<Long, () -> Unit>>()
        var t = 0.0
        fun stage(code: String, load: Double, work: Double, steps: Int, open: (() -> Unit)?) {
            events += (t * 1000).toLong() to { feed.stageStart(code); feed.progress(code, 0.0) }
            t += load
            open?.let { events += (t * 1000).toLong() to it }
            for (i in 1..steps) { t += work / steps; val p = i.toDouble() / steps; if (p < 1) events += (t * 1000).toLong() to { feed.progress(code, p) } }
        }
        stage("media", 0.0, 1.8, 2, null)
        stage("audio", 0.0, 4.3, 5, null)
        stage("image", if (saved) 0.3 else 31.0, 50.0, 75) { if (!saved) tested = tested + (names[0] to m1.getValue(names[0])); runner.modelsOpen("image", null, 600.0) }
        stage("rallies", 0.0, 0.4, 1, null)
        stage("serve", if (saved) 0.7 else 4.5, 46.0, 38) { tested = m1; runner.modelsOpen("serve", null, 600.0) }
        // the search of 1 picture each second took 84 s; 4 pictures each second: 4 times that, calculated and not measured
        stage("deepSearch", 0.7, 4 * 84.0, 60) { runner.modelsOpen("deepSearch", null, 600.0) }
        val out = ArrayList<Triple<String, Long, Double>>()
        var next = 0
        for (s in 0 until t.toInt()) {
            while (next < events.size && events[next].first <= s * 1000L) { now = events[next].first; events[next++].second() }
            now = s * 1000L
            val state = feed.state as DetectState.Running
            out += Triple(state.stage!!.code, org.litvin.autodetect.DetectProgress.of(state, now).leftSeconds!!, t - s)
        }
        return out
    }

    @Test
    fun `B-84 the time left of a complete run has no jump, also with the first self-test in the run`(@TempDir dir: File) {
        for (saved in listOf(false, true)) {
            val run = m1Run(dir, saved)
            // 10 s after the start of the real work of the image stage; the last 20 s have only some seconds left
            val from = if (saved) 17 else 48
            for (s in from until run.size - 20) {
                val (stage, left, real) = run[s]
                val before = run[s - 1].second
                assertTrue(maxOf(left, before) <= 2.1 * minOf(left, before), "saved=$saved, $s s ($stage): $before to $left")
                assertTrue(left / real in 0.45..1.5, "saved=$saved, $s s ($stage): $left, and $real s really stay")
            }
            // the load of the first run (6 to 37 s) does not make the time left longer
            if (!saved) assertTrue((38..60).all { run[it].second <= run[36].second })
        }
    }

    @Test
    fun `B-85 the ratio of a stage is more than 0 and at most 1, and a bad number gives 1`() {
        val names = listOf("dinov2", "yolox", "hrnet")
        val f = DeviceSpeed.of(mapOf("dinov2" to OrtSelector.Speed(141.0, 1426.0), "yolox" to OrtSelector.Speed(43.0, 226.0),
            "hrnet" to OrtSelector.Speed(27.0, 53.0)), names)
        assertEquals(1 - OnnxRoughRunner.IMAGE_MODEL_SHARE * (1 - 141.0 / 1426), f.image, 1e-12)
        assertEquals(1 - OnnxRoughRunner.SERVE_MODEL_SHARE * (1 - 70.0 / 279), f.serve, 1e-12)
        assertEquals(1 - OnnxRoughRunner.DEEP_MODEL_SHARE * (1 - 70.0 / 279), f.deep, 1e-12)
        for (bad in listOf(OrtSelector.Speed(0.0, 100.0), OrtSelector.Speed(-1.0, 100.0), OrtSelector.Speed(Double.NaN, 100.0),
            OrtSelector.Speed(10.0, 0.0), OrtSelector.Speed(300.0, 100.0))) {
            val one = DeviceSpeed.of(names.associateWith { bad }, names)
            assertEquals(listOf(1.0, 1.0, 1.0), listOf(one.image, one.serve, one.deep), "${bad.gpuMs} / ${bad.cpuMs}")
        }
        // the pose on the CPU: the mean of 1 and the ratio of the detector
        assertEquals(1 - OnnxRoughRunner.SERVE_MODEL_SHARE * (1 - (43.0 / 226 + 1) / 2),
            DeviceSpeed.of(mapOf("yolox" to OrtSelector.Speed(43.0, 226.0), "hrnet" to OrtSelector.Speed.CPU), names).serve, 1e-12)
        assertEquals(1.0, DeviceSpeed.of(emptyMap(), names).rough)
    }

    @Test
    fun `B-85 a model with no self-test on the GPU of the next run gets a careful ratio, not the CPU time`() {
        val names = listOf("dinov2", "yolox", "hrnet")
        val careful = DeviceSpeed.of(emptyMap(), names, gpu = true)
        assertEquals(1 - OnnxRoughRunner.IMAGE_MODEL_SHARE * (1 - DeviceSpeed.CAREFUL_IMAGE_RATIO), careful.image, 1e-12)
        assertEquals(1 - OnnxRoughRunner.SERVE_MODEL_SHARE * (1 - DeviceSpeed.CAREFUL_PEOPLE_RATIO), careful.serve, 1e-12)
        assertEquals(1 - OnnxRoughRunner.DEEP_MODEL_SHARE * (1 - DeviceSpeed.CAREFUL_PEOPLE_RATIO), careful.deep, 1e-12)
        // no GPU in the next run: the CPU
        assertEquals(1.0, DeviceSpeed.of(emptyMap(), names, gpu = false).deep)
        // DINOv2 tested: its ratio, and the careful ratio for the detector and the pose
        val dino = DeviceSpeed.of(mapOf("dinov2" to OrtSelector.Speed(181.0, 2528.0)), names)
        assertEquals(1 - OnnxRoughRunner.IMAGE_MODEL_SHARE * (1 - 181.0 / 2528), dino.image, 1e-12)
        assertEquals(careful.deep, dino.deep, 1e-12)
        // one tested model: the mean of its ratio and the careful one
        assertEquals(1 - OnnxRoughRunner.SERVE_MODEL_SHARE * (1 - (0.2 + DeviceSpeed.CAREFUL_PEOPLE_RATIO) / 2),
            DeviceSpeed.of(mapOf("yolox" to OrtSelector.Speed(20.0, 100.0)), names).serve, 1e-12)
        // a model of this GPU on the CPU (too slow): the GPU is not fast, the models with no self-test count as the CPU
        val slow = DeviceSpeed.of(mapOf("dinov2" to OrtSelector.Speed.CPU), names, gpu = true)
        assertEquals(listOf(1.0, 1.0, 1.0), listOf(slow.image, slow.serve, slow.deep))
    }

    @Test
    fun `B-85 the first run of a new version on an RTX 3060 with the GPU decode expects about 50 min for 2,34 h of match`(@TempDir dir: File) {
        val models = File(dir, "models").apply { mkdirs() }
        File(models, RoughPose.DETECTOR_FILE).writeText("x")
        File(models, RoughPose.POSE_FILE).writeText("x")
        val names = OnnxRoughRunner.detectionModels(models).map { it.name }
        var speeds: Map<String, OrtSelector.Speed> = emptyMap()
        var gpu = true
        var decode = true
        val deep = DeepSearchEngine { _, _, _, _, _ -> error("not run") }
        val runner = OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = deep, speeds = { speeds },
            gpuNext = { gpu }, gpuDecode = { decode })
        // m1116: PXL_20261116_1_Igor.mp4, 8891 s, the match range 160 to 8593 s; the run with the GPU decode and the models
        // on WebGPU took 49.7 min with the search of all gaps (2026-12-27); with no search of the complete gaps 33.6 min
        // (calculated)
        val video = DetectVideo.ofFiles(listOf(File(dir, "igor.mp4") to 8_890_911L))
        val range = 160_308L..8_592_557L
        fun minutes() = runner.estimateSeconds(video, range)!! / 60
        // the Start button before the first run of a new version: a usable GPU, no self-test (the careful ratios)
        val start = minutes()
        assertEquals(50.0, start, 0.5, "before the run")
        // the time left after the self-test of DINOv2 (181 / 2528 ms, the only entry of the saved file)
        speeds = mapOf(names[0] to OrtSelector.Speed(181.0, 2528.0))
        assertEquals(49.1, minutes(), 0.5, "after the DINOv2 self-test")
        // all 3 tested (the RTX 3060 values of m1220): 1.33 of the calculated time
        speeds = speeds + mapOf(names[1] to OrtSelector.Speed(43.0, 226.0), names[2] to OrtSelector.Speed(27.0, 53.0))
        assertEquals(44.6, minutes(), 0.5, "all tested")
        // the models on the CPU with the GPU decode
        speeds = emptyMap()
        gpu = false
        assertEquals(124.0, minutes(), 0.7, "the CPU models")
        // the CPU decode, the careful ratios
        gpu = true
        decode = false
        assertEquals(116.1, minutes(), 0.7, "the CPU decode")
    }

    private val nameOfPc = listOf("dinov2", "yolox", "hrnet")

    /** The self-test of the dev PC (RTX 3060, WebGPU) in the runs of 2026-12-27. */
    private val pc = nameOfPc.zip(listOf(OrtSelector.Speed(134.1, 1127.5), OrtSelector.Speed(34.5, 195.5), OrtSelector.Speed(19.8, 36.9))).toMap()

    /** A runner of the dev PC with the serve step and the deep search, on the given devices. */
    private fun pcRunner(dir: File, gpuDecode: Boolean, gpuModels: Boolean): OnnxRoughRunner {
        val models = File(dir, "models").apply { mkdirs() }
        File(models, RoughPose.DETECTOR_FILE).writeText("x")
        File(models, RoughPose.POSE_FILE).writeText("x")
        assertEquals(nameOfPc, OnnxRoughRunner.detectionModels(models).map { it.name })
        // 8 cores on each computer: 8 logical processors on Apple silicon, else 16
        return OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = if (OnnxRoughRunner.poseThreads(8) == 8) 8 else 16,
            deepEngine = { _, _, _, _, _ -> error("not run") }, speeds = { if (gpuModels) pc else emptyMap() },
            gpuNext = { gpuModels }, gpuDecode = { gpuDecode })
    }

    /**
     * The runs of 2026-12-27 (the dev PC; docs/auto-analysis/full-match-2026-12-27.md on auto-detect) searched all gaps. So
     * the costs are checked with the search time of all gaps. [Case.calculated]: the real time with only the share of the
     * search time that the complete gaps leave (RoughDeepSearch.complete on the rows of the runs); the estimate must not
     * be shorter than it by more than 5 percent.
     */
    @Test
    fun `the first estimate is within 20 percent of the real time of 3 full matches and of a piece on the CPU`(@TempDir dir: File) {
        class Case(val name: String, val ms: Long, val range: LongRange, val gpu: Boolean, val real: Double, val calculated: Double?)
        val cases = listOf(
            Case("Yana (m1220)", 6_204_227, 528_000L..6_076_000L, true, 38.3, 29.3),
            Case("Igor (m1116)", 8_890_912, 160_308L..8_592_557L, true, 49.7, 33.6),
            Case("Edvard (m1030)", 5_652_011, 700_000L..5_365_000L, true, 31.9, 19.5),
            Case("Yana 1260 to 1860 s, all on the CPU", 6_204_227, 1_260_000L..1_860_000L, false, 28.3, null),
        )
        for (c in cases) {
            val runner = pcRunner(dir, c.gpu, c.gpu)
            val video = DetectVideo.ofFiles(listOf(File(dir, "v.mp4") to c.ms))
            val estimate = runner.estimateSeconds(video, c.range)!! / 60
            val noSearch = runner.estimateSeconds(video, c.range, deepSearch = false)!! / 60
            val allGaps = noSearch + (estimate - noSearch) / OnnxRoughRunner.SEARCHED_SHARE
            assertEquals(1.0, allGaps / c.real, 0.2, "${c.name}: estimate with all gaps $allGaps min, real ${c.real} min")
            c.calculated?.let { assertTrue(estimate / it in 0.95..1.35, "${c.name}: estimate $estimate min, calculated $it min") }
            // the progress weights follow the decode of the estimate
            assertEquals(if (c.gpu) OnnxRoughRunner.GPU_DECODE.image else OnnxRoughRunner.CPU_DECODE.image,
                runner.stageWeights.getValue(DetectStage.IMAGE) / runner.speed().image, 1e-12, c.name)
        }
    }

    /** The same piece of Yana (600 s, 720 read seconds, 362 s of gaps) with the models and the decode on each device. */
    @Test
    fun `the search and the serve step follow the device of the models and of the decode`(@TempDir dir: File) {
        class Case(val gpuModels: Boolean, val gpuDecode: Boolean, val search: Double, val serve: Double)
        for (c in listOf(Case(true, true, 164.2, 71.2), Case(true, false, 455.6, 95.1), Case(false, true, 469.6, 178.2), Case(false, false, 909.2, 188.4))) {
            val runner = pcRunner(dir, c.gpuDecode, c.gpuModels)
            val costs = if (c.gpuDecode) OnnxRoughRunner.GPU_DECODE else OnnxRoughRunner.CPU_DECODE
            val f = runner.speed(costs)
            val name = "models on the GPU ${c.gpuModels}, decode on the GPU ${c.gpuDecode}"
            assertEquals(1.0, 362 * costs.deepGap * f.deep / c.search, 0.03, "search, $name")
            // the serve step with all on the GPU follows the 3 full matches (0.074 to 0.103 s for each read second)
            assertEquals(1.0, 720 * costs.serve * f.serve / c.serve, 0.17, "serve step, $name")
        }
    }

    /**
     * The stage times of the full run of Yana (2026-12-27), the search with the 0.63 of its gap seconds that the complete
     * gaps leave (calculated); the first 0.8 of the search bar is its first pass (1065 s for all gaps).
     */
    @Test
    fun `the time left of a full match on the GPU is near the real time in each stage`(@TempDir dir: File) {
        val runner = pcRunner(dir, gpuDecode = true, gpuModels = true)
        val video = DetectVideo.ofFiles(listOf(File(dir, "v.mp4") to 6_204_227L))
        val range = 528_000L..6_076_000L
        runner.estimateSeconds(video, range)
        var now = 0L
        val feed = runner.feed.apply { nowMs = { now } }
        feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, ballPass = false,
            videoSeconds = OnnxRoughRunner.readSeconds(range, 6204.227),
            weights = OnnxRoughRunner.rangeWeights(runner.stageWeights, range, 6204.227)))
        val parts = listOf(Triple("media", 0.0 to 1.0, 36.7), Triple("audio", 0.0 to 1.0, 51.6), Triple("image", 0.0 to 1.0, 161.9),
            Triple("rallies", 0.0 to 1.0, 3.0), Triple("serve", 0.0 to 1.0, 581.9), Triple("deepSearch", 0.0 to 0.8, 0.63 * 1065.5),
            Triple("deepSearch", 0.8 to 1.0, 0.63 * 393.1))
        val end = parts.sumOf { it.third }
        var t = 0.0
        for ((code, bar, seconds) in parts) {
            now = (t * 1000).toLong()
            if (bar.first == 0.0) feed.stageStart(code)
            for (i in 0 until 50) {
                now = ((t + seconds * i / 50) * 1000).toLong()
                // the media and the rally stages send only the part 0 (run.log)
                if (i == 0 || code !in setOf("media", "rallies")) feed.progress(code, bar.first + (bar.second - bar.first) * i / 50)
                val left = org.litvin.autodetect.DetectProgress.of(feed.state as DetectState.Running, now).leftSeconds!!
                val real = end - now / 1000.0
                if (real > 60) assertTrue(left / real in 0.65..1.45, "$code, step $i: $left s, and ${real.toLong()} s really stay")
            }
            t += seconds
        }
    }

    @Test
    fun `the estimate of several files counts the serve step as for one file`(@TempDir dir: File) {
        // the serve step runs when its two pose models are there (the files only need to exist here)
        val models = File(dir, "models").apply { mkdirs() }
        File(models, RoughPose.DETECTOR_FILE).writeText("x")
        File(models, RoughPose.POSE_FILE).writeText("x")
        // B-83: with no deep search (RoughDeepStageTest has its estimate)
        val runner = OnnxRoughRunner(models, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = null)
        // m1015 in 2 files (A197 window check): 300.972 s and 299.259 s; the run took 270 s (serve step 79 s)
        val video = DetectVideo.ofFiles(listOf(File(dir, "a.mp4") to 300_972L, File(dir, "b.mp4") to 299_259L))
        val perSecond = OnnxRoughRunner.SECONDS_PER_VIDEO_SECOND + OnnxRoughRunner.SERVE_SECONDS
        assertEquals(600.231 * perSecond, runner.estimateSeconds(video, null)!!, 1e-6)
        // the range 100 to 200 s: file a from 40 to 260 s; the serve step only for the read seconds
        val read = 220.0
        assertEquals(read * perSecond + OnnxRoughRunner.outsideSeconds(read, 300.972), runner.estimateSeconds(video, 100_000L..200_000L)!!, 1e-6)
    }

    @Test
    fun `the curve has one list for each read file, on the time base of the rows`(@TempDir dir: File) {
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0), false, 3, doubleArrayOf(0.0))
        val prob = floatArrayOf(0.12345f, Float.NaN, 0.9f, 0.5f, 0.25f)
        // one file (no part list, as in the tests): one list at offset 0
        val one = RoughPipeline.Result(emptyList(), prob, 5, probe, emptyArray(), emptyArray(), emptyArray(), emptyArray(), emptyMap())
        assertEquals(mapOf("stepS" to 1.0, "parts" to listOf(mapOf("offsetMs" to 0L, "prob" to listOf(0.123, null, 0.9, 0.5, 0.25)))),
            runner.curveJson(one))
        // three files, the first outside the match range (not read): the read files 2 and 3 with their own offsets
        val parts = listOf(
            RoughPipeline.PartInfo(0, File(dir, "a.mp4"), 0.0, 60.0, 60, hasAudio = true, used = false, probe = probe),
            RoughPipeline.PartInfo(1, File(dir, "b.mp4"), 60.0, 2.5, 3, hasAudio = true, used = true, probe = probe),
            RoughPipeline.PartInfo(2, File(dir, "c.mp4"), 62.5, 1.9, 2, hasAudio = true, used = true, probe = probe),
        )
        val three = RoughPipeline.Result(emptyList(), prob, 5, probe, emptyArray(), emptyArray(), emptyArray(), emptyArray(), emptyMap(), parts, 64.4)
        val curve = runner.curveJson(three)["parts"] as List<*>
        assertEquals(listOf(mapOf("offsetMs" to 60_000L, "prob" to listOf(0.123, null, 0.9)), mapOf("offsetMs" to 62_500L, "prob" to listOf(0.5, 0.25))), curve)
        // a range-only read of one file: the seconds 100 to 105 of a file of 600 s; the curve starts at 100 s
        val window = listOf(RoughPipeline.PartInfo(0, File(dir, "a.mp4"), 0.0, 600.0, 600, hasAudio = true, used = true, probe = probe,
            from = 100, to = 105))
        val ranged = RoughPipeline.Result(emptyList(), prob, 600, probe, emptyArray(), emptyArray(), emptyArray(), emptyArray(), emptyMap(), window, 600.0)
        assertEquals(listOf(mapOf("offsetMs" to 100_000L, "prob" to listOf(0.123, null, 0.9, 0.5, 0.25))), runner.curveJson(ranged)["parts"])
    }

    @Test
    fun `the read seconds are the range and the margins, inside the video`() {
        val m = RoughPipeline.MARGIN_S.toDouble()
        assertEquals(3600.0, OnnxRoughRunner.readSeconds(null, 3600.0))
        assertNull(OnnxRoughRunner.readSeconds(null, null))
        assertEquals(1851.0 + 2 * m, OnnxRoughRunner.readSeconds(147_000L..1_998_000L, 8891.0))
        // the margins stop at the start and at the end of the video
        assertEquals(1000.0 + m, OnnxRoughRunner.readSeconds(0L..1_000_000L, 8891.0))
        assertEquals(91.0 + m, OnnxRoughRunner.readSeconds(8_800_000L..8_891_000L, 8891.0))
        // the length of the video is not known: the range and both margins
        assertEquals(100.0 + 2 * m, OnnxRoughRunner.readSeconds(500_000L..600_000L, null))
        // no time outside a full read, or when the length is not known
        assertEquals(0.0, OnnxRoughRunner.outsideSeconds(3600.0, 3600.0))
        assertEquals(0.0, OnnxRoughRunner.outsideSeconds(3600.0, null))
    }

    @Test
    fun `the model id is a short hash of both model files and null when a file is missing`(@TempDir dir: File) {
        assertNull(OnnxRoughRunner.modelId(dir))
        File(dir, RoughPipeline.DINO_FILE).writeText("dino")
        File(dir, RoughPipeline.RALLY_FILE).writeText("rally")
        val id = OnnxRoughRunner.modelId(dir)!!
        assertEquals(12, id.length)
        assertEquals(id, OnnxRoughRunner.modelId(dir))
        File(dir, RoughPipeline.RALLY_FILE).writeText("rally2")
        assertNotEquals(id, OnnxRoughRunner.modelId(dir))
    }

    @Test
    fun `serve step - the rows get the serve, the fault rows move to removedRows`() {
        val runner = OnnxRoughRunner(File("."), File("."), "ffmpeg", "ffprobe")
        val rows = listOf(RoughRows.Row(10.0, 18.0, 0.8), RoughRows.Row(25.0, 40.0, 0.9), RoughRows.Row(60.0, 70.0, 0.7))
        // no serve step: the rows as before, no removed rows
        assertEquals(rows.map { mapOf("start" to it.start, "end" to it.end, "kind" to "rally", "prob" to it.prob) }, runner.ralliesJson(rows, null))
        assertEquals(emptyList<Any>(), runner.removedJson(rows, null))
        val serves = listOf(RoughServe.Serve(true, "deuce"), RoughServe.Serve(true, "deuce"), RoughServe.Serve(null, "ad"))
        val out = RoughServeStage.Output(serves, setOf(0), 9)
        val kept = runner.ralliesJson(rows, out)
        assertEquals(listOf(25.0, 60.0), kept.map { it["start"] })
        assertEquals(listOf(true, null), kept.map { it["serverNear"] })
        assertEquals(listOf("deuce", "ad"), kept.map { it["serveSide"] })
        assertEquals(listOf(true, false), kept.map { it["serveSure"] })
        val removed = runner.removedJson(rows, out).single()
        assertEquals(10.0, removed["start"])
        assertEquals("fault", removed["reason"])
        assertEquals(0, removed["next"])
    }

    @Test
    fun `the result file has the chosen format and the format that the people show (E493)`(@TempDir dir: File) {
        val video = File(dir, "v.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe")
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 120, doubleArrayOf(0.0, 1.0))
        val r = RoughPipeline.Result(listOf(RoughRows.Row(10.0, 25.0, 0.8)), FloatArray(120), 120, probe,
            emptyArray(), emptyArray(), emptyArray(), emptyArray(), mapOf("media" to 1.0))
        val serves = listOf(RoughServe.Serve(null, null))
        val settings = DetectSettings(ballPass = false)
        // singles chosen, the people show doubles (m1001 with no team names): a mismatch for the result page
        val mismatch = RoughServeStage.Output(serves, emptySet(), 3, doubles = false, doublesShare = 0.8037, voteRows = 121)
        val json = runner.resultJson(video, dir, settings, r, null, 1.0, serve = mismatch)
        assertEquals(mapOf("chosen" to "singles", "seen" to "doubles", "share" to 0.804, "rows" to 121), json["format"])
        assertEquals(emptyList<Any>(), json["warnings"])
        // doubles chosen and seen; too few row starts: not known; no serve step: only the chosen format
        val doubles = DetectSettings(ballPass = false, format = DetectSettings.FORMAT_DOUBLES)
        val same = RoughServeStage.Output(serves, emptySet(), 3, listOf(null), doubles = true, doublesShare = 0.87, voteRows = 40)
        val j2 = runner.resultJson(video, dir, doubles, r, null, 1.0, serve = same, serveInput = OnnxRoughRunner.serveInputOf(doubles))
        assertEquals(mapOf("chosen" to "doubles", "seen" to "doubles", "share" to 0.87, "rows" to 40), j2["format"])
        assertEquals(listOf(OnnxRoughRunner.NO_COURT_WARNING), j2["warnings"])
        // Detection steps (S4): the court counts for the analytics, only with court rows (doubles)
        assertEquals(null, runner.resultJson(video, dir, settings, r, null, 1.0)["court"])
        val few = RoughServeStage.Output(serves, emptySet(), 3, doubles = false, doublesShare = 1.0, voteRows = RoughServe.MIN_VOTE_ROWS - 1)
        assertEquals(null, runner.resultJson(video, dir, settings, r, null, 1.0, serve = few)["format"].let { (it as Map<*, *>)["seen"] })
        assertEquals(mapOf("chosen" to "singles", "seen" to null, "share" to null, "rows" to 0),
            runner.resultJson(video, dir, settings, r, null, 1.0)["format"])
    }

    @Test
    fun `serve warnings - no court only when the serve step found no court at any row`() {
        val serves = List(3) { RoughServe.Serve(null, null) }
        val court = DoubleArray(8)
        val found = RoughServeStage.Output(serves, emptySet(), 9, listOf(court, court, null))
        val none = RoughServeStage.Output(serves, emptySet(), 9, listOf(null, null, null))
        // doubles with no project court: the serve step found the court by itself at 2 of 3 rows, so no warning
        assertEquals(emptyList<String>(), OnnxRoughRunner.serveWarnings(3, found, doubles = true, models = true))
        assertEquals(listOf(OnnxRoughRunner.NO_COURT_WARNING), OnnxRoughRunner.serveWarnings(3, none, doubles = true, models = true))
        // singles: no court warning; no rows: nothing to warn about
        assertEquals(emptyList<String>(), OnnxRoughRunner.serveWarnings(3, RoughServeStage.Output(serves, emptySet(), 9), doubles = false, models = true))
        assertEquals(emptyList<String>(), OnnxRoughRunner.serveWarnings(0, null, doubles = true, models = true))
        // no serve models: the serve step does not run
        assertEquals(listOf(OnnxRoughRunner.NO_SERVE_MODELS_WARNING), OnnxRoughRunner.serveWarnings(3, null, doubles = true, models = false))
        assertEquals(listOf(OnnxRoughRunner.NO_SERVE_MODELS_WARNING), OnnxRoughRunner.serveWarnings(3, null, doubles = false, models = false))
    }

    @Test
    fun `the court counts of the result are the counts of the serve warnings, and singles have none`() {
        val serves = List(3) { RoughServe.Serve(null, null) }
        val court = DoubleArray(8)
        assertEquals(mapOf("found" to 2, "rows" to 3), OnnxRoughRunner.courtJson(RoughServeStage.Output(serves, emptySet(), 9, listOf(court, court, null), doubles = true)))
        assertEquals(mapOf("found" to 0, "rows" to 3), OnnxRoughRunner.courtJson(RoughServeStage.Output(serves, emptySet(), 9, listOf(null, null, null), doubles = true)))
        assertEquals(null, OnnxRoughRunner.courtJson(RoughServeStage.Output(serves, emptySet(), 9, doubles = true)))
        // singles: the serve step has no court rows, so the result has no court field
        assertEquals(null, OnnxRoughRunner.courtJson(RoughServeStage.Output(serves, emptySet(), 9)))
        assertEquals(null, OnnxRoughRunner.courtJson(null))
    }

    @Test
    fun `serve warnings - the court at fewer than half of the rows gives the few-courts warning with the counts`() {
        fun output(found: Int, rows: Int) = RoughServeStage.Output(
            List(rows) { RoughServe.Serve(null, null) }, emptySet(), rows, List(rows) { if (it < found) DoubleArray(8) else null },
        )
        // 0 rows with a court: the old warning
        assertEquals(listOf(OnnxRoughRunner.NO_COURT_WARNING), OnnxRoughRunner.serveWarnings(49, output(0, 49), doubles = true, models = true))
        // fewer than half (the user's Set 3: 5 of 49; 4 of 9): the new warning
        assertEquals(listOf("${OnnxRoughRunner.FEW_COURTS_WARNING} 5 of 49"), OnnxRoughRunner.serveWarnings(49, output(5, 49), doubles = true, models = true))
        assertEquals(listOf("${OnnxRoughRunner.FEW_COURTS_WARNING} 4 of 9"), OnnxRoughRunner.serveWarnings(9, output(4, 9), doubles = true, models = true))
        // half or more: no warning
        assertEquals(emptyList<String>(), OnnxRoughRunner.serveWarnings(10, output(5, 10), doubles = true, models = true))
        assertEquals(emptyList<String>(), OnnxRoughRunner.serveWarnings(9, output(5, 9), doubles = true, models = true))
        assertEquals(emptyList<String>(), OnnxRoughRunner.serveWarnings(41, output(41, 41), doubles = true, models = true))
        // singles have no court step
        assertEquals(emptyList<String>(), OnnxRoughRunner.serveWarnings(49, output(5, 49), doubles = false, models = true))
    }

    @Test
    fun `range stage weights - media and sound follow the full video, the serve step the read seconds`() {
        val base = OnnxRoughRunner.STAGE_SECONDS + mapOf(DetectStage.SERVE to OnnxRoughRunner.SERVE_SECONDS)
        assertEquals(base, OnnxRoughRunner.rangeWeights(base, null, 7654.0))
        assertEquals(base, OnnxRoughRunner.rangeWeights(base, 1_790_000L..3_600_000L, null))
        // m1016, range 1790 to 3600 s of 7654 s: the progress gives each stage weight x the read seconds
        val range = 1_790_000L..3_600_000L
        val read = OnnxRoughRunner.readSeconds(range, 7654.0)!!
        val w = OnnxRoughRunner.rangeWeights(base, range, 7654.0)
        fun time(stage: DetectStage) = w.getValue(stage) * read
        // media and sound: the full video (measured: 46.8 s and 68.7 s; weights 6 and 7 s for each 900 s)
        assertEquals(base.getValue(DetectStage.MEDIA) * 7654.0, time(DetectStage.MEDIA), 1e-6)
        assertEquals(base.getValue(DetectStage.AUDIO) * 7654.0, time(DetectStage.AUDIO), 1e-6)
        assertEquals(46.8, time(DetectStage.MEDIA), 0.2 * 46.8)
        assertEquals(68.7, time(DetectStage.AUDIO), 0.2 * 68.7)
        // image: the read seconds, and the picture pairs outside them; serve: the read seconds
        assertEquals(base.getValue(DetectStage.IMAGE) * read + OnnxRoughRunner.OUTSIDE_SECONDS * (7654.0 - read), time(DetectStage.IMAGE), 1e-6)
        assertEquals(base.getValue(DetectStage.SERVE) * read, time(DetectStage.SERVE), 1e-6)
    }

    /** The CPU reads the picture pairs outside the range, so a GPU makes only the read seconds faster (2026-12-27). */
    @Test
    fun `the time outside the range is the same with and with no GPU, and the progress and the estimate agree`(@TempDir dir: File) {
        // "Dima set 2": 1321.8 to 3122.0 s of 7059 s
        val range = 1_321_776L..3_122_044L
        val video = DetectVideo.ofFiles(listOf(File(dir, "v.mp4") to 7_059_000L))
        val read = OnnxRoughRunner.readSeconds(range, 7059.0)!!
        for (gpu in listOf(true, false)) {
            val runner = pcRunner(dir, gpuDecode = gpu, gpuModels = gpu)
            val estimate = runner.estimateSeconds(video, range)!!
            val w = OnnxRoughRunner.rangeWeights(runner.stageWeights, range, 7059.0)
            val outside = (w.getValue(DetectStage.IMAGE) - runner.stageWeights.getValue(DetectStage.IMAGE)) * read
            assertEquals(OnnxRoughRunner.OUTSIDE_SECONDS * (7059.0 - read), outside, 1e-6, "GPU $gpu")
            assertEquals(1.0, w.values.sum() * read / estimate, 0.02, "GPU $gpu")
        }
    }

    @Test
    fun `serve input from the settings - format and the 4 service corners`() {
        assertEquals(false, OnnxRoughRunner.serveInputOf(DetectSettings()).doubles)
        val noCourt = OnnxRoughRunner.serveInputOf(DetectSettings(format = DetectSettings.FORMAT_DOUBLES))
        assertEquals(true, noCourt.doubles)
        assertNull(noCourt.court)
        val pts = listOf(listOf(500.0, 900.0), listOf(1400.0, 900.0), listOf(1200.0, 400.0), listOf(700.0, 400.0))
        val court = OnnxRoughRunner.serveInputOf(DetectSettings(format = DetectSettings.FORMAT_DOUBLES, court = pts)).court!!
        assertEquals(RoughServe.SERVICE_CORNERS, court.metres)
        assertEquals(1400.0, court.pixels[1][0])
        assertNull(OnnxRoughRunner.serveInputOf(DetectSettings(format = DetectSettings.FORMAT_DOUBLES, court = pts.take(3))).court)
    }

    @Test
    fun `pose threads - the cores, 1 to 8, and all logical processors on Apple silicon`() {
        assertEquals(8, OnnxRoughRunner.poseThreads(16, "Windows 11", "amd64"))
        assertEquals(4, OnnxRoughRunner.poseThreads(8, "Windows 11", "amd64"))
        assertEquals(1, OnnxRoughRunner.poseThreads(1, "Windows 11", "amd64"))
        assertEquals(8, OnnxRoughRunner.poseThreads(64, "Windows 11", "amd64"))
        assertEquals(4, OnnxRoughRunner.poseThreads(8, "Mac OS X", "x86_64"), "an Intel Mac keeps the rule")
        // Apple silicon has no SMT: all logical processors, at most 8 (S5 P1: 4 threads +36 % time, byte-equal people)
        assertEquals(8, OnnxRoughRunner.poseThreads(8, "Mac OS X", "aarch64"))
        assertEquals(8, OnnxRoughRunner.poseThreads(10, "Mac OS X", "aarch64"))
        assertEquals(4, OnnxRoughRunner.poseThreads(4, "Mac OS X", "aarch64"))
    }
}
