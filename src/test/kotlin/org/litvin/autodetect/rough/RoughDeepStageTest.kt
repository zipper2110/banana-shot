package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.litvin.autodetect.CurvePart
import org.litvin.autodetect.DeepFind
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.DetectVideo
import org.litvin.autodetect.ResultCurve
import java.io.File

/**
 * B-83: the deep search stage of the Rough runner with a fake engine (on for everyone), and the same run as before with
 * the property off.
 */
class RoughDeepStageTest {
    /** Runs [block] with the property [OnnxRoughRunner.DEEP_PROPERTY] = [value], and then sets the old value again. */
    private fun <T> withProperty(value: String?, block: () -> T): T {
        val old = System.getProperty(OnnxRoughRunner.DEEP_PROPERTY)
        if (value == null) System.clearProperty(OnnxRoughRunner.DEEP_PROPERTY) else System.setProperty(OnnxRoughRunner.DEEP_PROPERTY, value)
        try {
            return block()
        } finally {
            if (old == null) System.clearProperty(OnnxRoughRunner.DEEP_PROPERTY) else System.setProperty(OnnxRoughRunner.DEEP_PROPERTY, old)
        }
    }

    /** A fake engine: the finds [finds], the input and the resume folder of each call; [fault] is thrown. */
    private class Fake(val finds: List<RoughDeepSearch.Find> = emptyList(), val fault: Throwable? = null) : DeepSearchEngine {
        val inputs = ArrayList<RoughDeepSearch.Input>()
        val resumes = ArrayList<File?>()
        override fun run(input: RoughDeepSearch.Input, progress: (Double) -> Unit, cancel: () -> Boolean, resume: File?, key: String): RoughDeepSearch.Output {
            fault?.let { throw it }
            inputs += input
            resumes += resume
            progress(0.5)
            return RoughDeepSearch.Output(finds, listOf(RoughDeepSearch.Dropped(70.0, true, null, RoughDeepSearch.Drop.FAULT)),
                gaps = 2, gapSeconds = 75.04, groups = 3, pictures = 100, detectorCalls = 20, seconds = 9.0,
                triggerSeconds = 2.5, denseSeconds = 6.04, skippedGaps = 1, skippedSeconds = 12.34)
        }
    }

    private val rows = listOf(RoughRows.Row(10.0, 20.0, 0.8), RoughRows.Row(22.0, 40.0, 0.7), RoughRows.Row(38.0, 50.0, 0.6))

    private val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), false, 120, doubleArrayOf(0.0, 1.0))

    /** A result of 120 s with [rows]; the curve rises to 0.3 at 60-64 s (an R1 row). */
    private fun result(dir: File) = RoughPipeline.Result(rows, FloatArray(120) { if (it in 60..64) 0.3f else 0f }, 120, probe,
        emptyArray(), emptyArray(), emptyArray(), emptyArray(), mapOf("media" to 1.0),
        listOf(RoughPipeline.PartInfo(0, File(dir, "v.mp4").apply { writeBytes(ByteArray(100)) }, 0.0, 120.0, 120, true, true, probe)))

    private fun find(toss: Double, sure: Boolean = true, r1: Int? = null) =
        RoughDeepSearch.Find(toss, near = true, side = "deuce", sure = sure, r1 = r1, groupStart = toss - 1, groupEnd = toss + 1)

    @Test
    fun `property off - no deep stage, no weight, the same estimate and the same result file as before`(@TempDir dir: File): Unit = withProperty("off") {
        val fake = Fake()
        val off = DetectSettings(ballPass = false)
        val with = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = fake)
        val without = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = null)
        assertFalse(with.deepRuns())
        assertNull(with.deepStep(off, result(dir), null, null, dir, RoughServeInput(), { _, _ -> }))
        assertEquals(emptyList<RoughDeepSearch.Input>(), fake.inputs)
        assertEquals(without.stageWeights, with.stageWeights)
        assertEquals(OnnxRoughRunner.STAGE_SECONDS.keys, with.stageWeights.keys)            // no models here: no serve step
        val video = DetectVideo.ofFiles(listOf(File(dir, "a.mp4") to 600_000L, File(dir, "b.mp4") to 300_000L))
        assertEquals(without.estimateSeconds(video, null), with.estimateSeconds(video, null))
        // the result file of the run with the setting off is the result file of before (the time of the file aside)
        fun json(runner: OnnxRoughRunner, file: File, settings: DetectSettings) = file.also {
            DetectJson.mapper.writeValue(it, runner.resultJson(File(dir, "v.mp4"), dir, settings, result(dir), null, 3.0, videoId = "id"))
        }.let { DetectJson.mapper.readTree(it).also { tree -> (tree as com.fasterxml.jackson.databind.node.ObjectNode).remove("created") } }
        assertEquals(json(without, File(dir, "before.json"), DetectSettings(ballPass = false)), json(with, File(dir, "off.json"), off))
        assertNull(DetectResult.read(File(dir, "off.json")).deepSearch)
        assertFalse(File(dir, "off.json").readText().contains("deep", ignoreCase = true))
    }

    @Test
    fun `on for everyone - the deep stage runs after the serve step, and the result has the finds and the record`(@TempDir dir: File): Unit = withProperty(null) {
        val fake = Fake(listOf(find(52.0), find(66.0, sure = false), find(59.5, r1 = 0)))
        val on = DetectSettings(ballPass = false)
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = fake)
        val before = withProperty("off") { OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = fake) }
        assertTrue(runner.deepRuns())
        assertFalse(OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe").deepRuns())          // no model files: no engine
        assertEquals(OnnxRoughRunner.DEEP_SECONDS, runner.stageWeights.getValue(DetectStage.DEEP), 1e-12)
        // 58.5 min for each hour of video on the dev PC (8 cores, no GPU) before the run: 2.5 s for each gap second, 60 %
        // gaps, 65 % of them searched
        assertEquals(58.5 * 60, 3600 * OnnxRoughRunner.DEEP_SECONDS, 1e-9)
        assertEquals(2.5, OnnxRoughRunner.CPU_DECODE.deepGap, 1e-12)
        // when the rows are known: the real gaps (0-10 s, 50.3-120 s; the R1 row 60-65 s is read)
        assertEquals(79.7, runner.deepGapSeconds(result(dir), null, RoughServeInput())!!, 1e-9)
        assertNull(withProperty("off") { runner.deepGapSeconds(result(dir), null, RoughServeInput()) })
        // after the serve step: only the gaps that the search reads (30.3 to 55 s is complete)
        val two = result(dir).let { r -> RoughPipeline.Result(listOf(RoughRows.Row(10.0, 30.0, 0.8), RoughRows.Row(55.0, 70.0, 0.7)), r.prob, r.seconds, r.probe,
            emptyArray(), emptyArray(), emptyArray(), emptyArray(), r.stageSeconds, r.parts) }
        val reads = RoughServeStage.Output(listOf(RoughServe.Serve(true, "deuce"), RoughServe.Serve(true, "ad")), emptySet(), 6)
        assertEquals(10 + 24.7 + 49.7, runner.deepGapSeconds(two, null, RoughServeInput())!!, 1e-9)
        assertEquals(10 + 49.7, runner.deepGapSeconds(two, null, RoughServeInput(), serve = reads)!!, 1e-9)
        val feed = org.litvin.autodetect.DetectFeed()
        feed.begin(DetectState.Running(dir, ballPass = false, videoSeconds = 120.0, weights = runner.stageWeights))
        feed.stageSeconds(DetectStage.DEEP, 74.7 * 2.5)
        assertEquals(74.7 * 2.5 / 120, (feed.state as DetectState.Running).weights!!.getValue(DetectStage.DEEP), 1e-12)
        assertEquals(runner.stageWeights.getValue(DetectStage.MEDIA), (feed.state as DetectState.Running).weights!!.getValue(DetectStage.MEDIA))
        val video = DetectVideo.ofFiles(listOf(File(dir, "a.mp4") to 600_000L, File(dir, "b.mp4") to 300_000L))
        val withDeep = runner.estimateSeconds(video, null)!!
        val noDeep = withProperty("off") { before.estimateSeconds(video, null)!! }
        assertEquals(noDeep + 900 * OnnxRoughRunner.DEEP_SECONDS, withDeep, 1e-9)
        // the progress bars: the deep search is the last stage
        val state = DetectState.Running(dir, ballPass = false, weights = runner.stageWeights + (DetectStage.SERVE to 0.1))
        assertEquals(DetectStage.DEEP, DetectProgress.stages(state).last())
        assertFalse(DetectStage.DEEP in DetectProgress.stages(state.copy(weights = OnnxRoughRunner.STAGE_SECONDS)))
        assertEquals(DetectStage.DEEP, DetectStage.of(RoughDeepStage.DEEP))
        // the serve step removed row 1 (a fault row)
        val serve = RoughServeStage.Output(List(3) { RoughServe.Serve(null, null) }, setOf(1), 9)
        val stages = ArrayList<Pair<String, Double>>()
        val lines = ArrayList<String>()
        val resume = File(dir, "resume")
        val record = runner.deepStep(on, result(dir), serve, 5 to 100, resume, RoughServeInput(doubles = true), { s, p -> stages += s to p }, { lines += it })!!
        val input = fake.inputs.single()
        assertEquals(rows, input.rows)                                                   // all rows, also the removed row
        assertSame(serve, input.serve)
        assertEquals(listOf(60.0..65.0), input.r1)                                       // the R1 row of the review
        assertEquals(5.0..100.0, input.range)
        assertTrue(input.doubles)
        assertEquals(resume, fake.resumes.single())
        assertEquals(listOf("deepSearch" to 0.0, "deepSearch" to 0.5, "deepSearch" to 1.0), stages)
        assertEquals("deep search: 2 gaps (75.0 s), skipped 1 complete (12.3 s), trigger 2.5 s, dense 6.0 s, all 9.0 s, 3 groups, 100 pictures, 20 detector calls (0 after a lost player), " +
            "3 finds (2 sure), 1 dropped (fault 1 second_serve 0 edge 0 near_row 0)", lines.single())
        assertTrue(record.ran)
        assertEquals(listOf(52.0, 59.5, 66.0), record.finds.map { it.toss })
        // the end: at most 9 s after the toss, before the end of the range; the serve only of a sure find
        assertEquals(listOf(61.0, 68.5, 75.0), record.finds.map { it.end })
        assertEquals(listOf(true, true, null), record.finds.map { it.serverNear })
        assertEquals(60.0 to 65.0, record.finds[1].r1Start to record.finds[1].r1End)
        val file = File(dir, "on.json")
        DetectJson.mapper.writeValue(file, runner.resultJson(File(dir, "v.mp4"), dir, on, result(dir), 5 to 100, 3.0, deep = record, deepSeconds = 4.04))
        val read = DetectResult.read(file)
        assertEquals(true, read.deepSearch?.ran)
        assertEquals(record.finds, read.deepSearch?.finds)
        assertEquals(2 to 75.0, read.deepSearch!!.gaps to read.deepSearch!!.gapSeconds)
        assertEquals(1 to 12.3, read.deepSearch!!.skippedGaps to read.deepSearch!!.skippedSeconds)
        assertNull(read.settings["deepSearch"])                                          // no setting
        assertEquals(4.0, read.stageSeconds.getValue("deepSearch"), 1e-9)
        // the rows stay: the finds are only possible points for the review
        assertEquals(rows.size, read.rallies.size)
    }

    @Test
    fun `the setting off - no deep stage, no deep step in the run, the estimate without it, and the run keeps the choice`(@TempDir dir: File): Unit = withProperty(null) {
        val fake = Fake(listOf(find(52.0)))
        val off = DetectSettings(ballPass = false, deepSearch = false)
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", threads = 16, deepEngine = fake)
        assertNull(runner.deepStep(off, result(dir), null, null, dir, RoughServeInput(), { _, _ -> }))
        assertEquals(emptyList<RoughDeepSearch.Input>(), fake.inputs)
        assertNull(runner.deepGapSeconds(result(dir), null, RoughServeInput(), deep = false))
        val video = DetectVideo.ofFiles(listOf(File(dir, "a.mp4") to 600_000L, File(dir, "b.mp4") to 300_000L))
        val withDeep = runner.estimateSeconds(video, null)!!
        assertEquals(withDeep, runner.estimateSeconds(video, null, deepSearch = true)!!, 1e-9)
        assertEquals(withDeep - 900 * OnnxRoughRunner.DEEP_SECONDS, runner.estimateSeconds(video, null, deepSearch = false)!!, 1e-9)
        // A run with the setting off: no deep weight, so no deep step; settings.json keeps the choice
        val states = java.util.concurrent.CopyOnWriteArrayList<DetectState>()
        runner.listen { states += it }
        val project = File(dir, "project").apply { mkdirs() }
        assertTrue(runner.start(project, "work-off", File(dir, "missing.mp4"), off, 120.0, null))
        val running = states.filterIsInstance<DetectState.Running>().first()
        assertFalse(DetectStage.DEEP in running.weights!!.keys)
        assertFalse(DetectStage.DEEP in DetectProgress.stages(running))
        val until = System.currentTimeMillis() + 10_000
        while (runner.isRunning && System.currentTimeMillis() < until) Thread.sleep(20)
        val settings = DetectJson.mapper.readTree(File(dir, "work-off/settings.json"))
        assertFalse(settings["deepSearch"].asBoolean(true))
        assertNull(settings["range"])
    }

    @Test
    fun `the end of a find is the start of the next row`() {
        val out = RoughDeepSearch.Output(listOf(find(5.0), find(95.0)), emptyList(), 1, 1.0, 1, 1, 1, 1.0)
        assertEquals(listOf(10.0, 100.0), RoughDeepStage.finds(out, rows, emptyList(), 100.0).map { it.end })
    }

    @Test
    fun `the R1 rows are those of the review at its first open`() {
        val prob = MutableList<Double?>(120) { 0.0 }
        (60..64).forEach { prob[it] = 0.3 }
        (25..29).forEach { prob[it] = 0.3 }                                              // in the removed row: taken
        val curve = ResultCurve(1.0, listOf(CurvePart(0, prob)))
        val all = rows + RoughRows.Row(24.0, 30.0, 0.5)
        assertEquals(listOf(60.0..65.0), RoughDeepStage.r1Rows(all, rows, curve))
        assertEquals(emptyList<ClosedFloatingPointRange<Double>>(), RoughDeepStage.r1Rows(all, rows, null))
    }

    @Test
    fun `no R1 row is outside the match range of the run, and a row at its end is cut`() {
        val prob = MutableList<Double?>(120) { 0.0 }
        (60..64).forEach { prob[it] = 0.3 }                                              // after the last row (50 s)
        val curve = ResultCurve(1.0, listOf(CurvePart(0, prob)))
        assertEquals(listOf(60.0..65.0), RoughDeepStage.r1Rows(rows, rows, curve, 0 to 100))
        assertEquals(listOf(60.0..63.0), RoughDeepStage.r1Rows(rows, rows, curve, 0 to 63)) // cut: 3 s stay
        assertEquals(emptyList<ClosedFloatingPointRange<Double>>(), RoughDeepStage.r1Rows(rows, rows, curve, 0 to 62)) // 2 s: too short
        assertEquals(emptyList<ClosedFloatingPointRange<Double>>(), RoughDeepStage.r1Rows(rows, rows, curve, 0 to 55)) // in the margin
    }

    @Test
    fun `a fault of the deep search keeps the rows, and the record says that it failed`(@TempDir dir: File) {
        for (fault in listOf(IllegalStateException("engine fault"), NotImplementedError("not yet"), OutOfMemoryError("no memory"))) {
            val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", deepEngine = Fake(fault = fault))
            val lines = ArrayList<String>()
            val record = withProperty(null) { runner.deepStep(DetectSettings(), result(dir), null, null, null, RoughServeInput(), { _, _ -> }, { lines += it }) }!!
            assertTrue(lines.single().startsWith("deep search failed"), lines.toString())
            assertFalse(record.ran)
            assertTrue(record.failed)
            assertEquals(emptyList<DeepFind>(), record.finds)
        }
    }

    @Test
    fun `a stop ends the run, it is no fault`(@TempDir dir: File) {
        val runner = OnnxRoughRunner(dir, dir, "ffmpeg", "ffprobe", deepEngine = Fake(fault = InterruptedException("stopped")))
        assertThrows<InterruptedException> {
            withProperty(null) { runner.deepStep(DetectSettings(), result(dir), null, null, null, RoughServeInput(), { _, _ -> }) }
        }
    }
}
