package org.litvin.autodetect

import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A194: the shared state of a run (DetectFeed) and the lab switch of the lab file. */
class DetectFeedTest {
    private val dir = File("project")

    @Test
    fun `the events of a runner give the same states as the lines of the lab script`() {
        fun run(apply: (DetectFeed) -> Unit): List<DetectState> {
            var now = 0L
            val feed = DetectFeed().apply { nowMs = { now } }
            val states = ArrayList<DetectState>()
            feed.listen { states += it }
            feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 600.0, ballPass = false))
            now = 1_000
            apply(feed)
            return states
        }
        val lines = run { feed ->
            feed.line("@stage media start")
            feed.line("@progress media 0.5")
            feed.line("@stage audio start")
            feed.line("@stage image skip")
            feed.line("@stage rallies done 3.5")
        }
        val events = run { feed ->
            feed.stageStart("media")
            feed.progress("media", 0.5)
            feed.stageStart("audio")
            feed.stageSkip("image")
            feed.stageDone("rallies", 3.5)
        }
        assertEquals(lines, events)
        val last = assertIs<DetectState.Running>(events.last())
        assertEquals(DetectStage.AUDIO, last.stage)
        assertEquals(setOf("image"), last.skipped)
    }

    @Test
    fun `the file of a run of several files shows in its stage only`() {
        val feed = DetectFeed()
        feed.begin(DetectState.Running(dir))
        feed.stageStart("audio")
        feed.filePart(2, 2)
        assertEquals(2 to 2, (feed.state as DetectState.Running).let { it.fileNumber to it.fileCount })
        feed.stageStart("rallies")
        assertEquals(null to null, (feed.state as DetectState.Running).let { it.fileNumber to it.fileCount })
    }

    /** One second of a run as the progress page shows it. */
    private class Shown(val second: Int, val part: Double, val total: Double, val left: Long)

    /**
     * The image stage of 600 s of video, as the progress page shows it each second: a load of [loadS] s, then 75 batches
     * of [batchMs] (batch number). The weights are the CPU times of the runner. [opened] runs when the model is open.
     * [saved]: the batches that an earlier run did.
     */
    private fun imageStage(loadS: Double, batchMs: (Int) -> Double, saved: Int = 0, opened: (DetectFeed) -> Unit = { it.loaded("image") }): List<Shown> {
        var now = 0L
        val feed = DetectFeed().apply { nowMs = { now } }
        val weights = mapOf(DetectStage.MEDIA to 0.007, DetectStage.AUDIO to 0.008, DetectStage.IMAGE to 0.192, DetectStage.RALLIES to 0.001,
            DetectStage.SERVE to 0.25, DetectStage.DEEP to 0.42)
        feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 600.0, ballPass = false, weights = weights))
        feed.stageStart("image")
        feed.progress("image", 0.0)
        if (saved > 0) feed.progress("image", saved / 75.0, start = true)
        val events = ArrayList<Pair<Long, () -> Unit>>()
        var t = loadS * 1000
        events += t.toLong() to { opened(feed) }
        for (i in saved + 1..75) {
            t += batchMs(i)
            events += t.toLong() to { feed.progress("image", minOf(0.99, i / 75.0)) }
        }
        val shown = ArrayList<Shown>()
        var next = 0
        for (s in 0..(t / 1000).toInt()) {
            while (next < events.size && events[next].first <= s * 1000L) { now = events[next].first; events[next++].second() }
            now = s * 1000L
            val p = DetectProgress.of(feed.state as DetectState.Running, now)
            shown += Shown(s, p.stepPart!!, p.totalPart, p.leftSeconds!!)
        }
        for ((a, b) in shown.zipWithNext()) {
            assertTrue(b.part >= a.part - 1e-9 && b.total >= a.total - 1e-9, "the bar goes back at ${b.second} s: ${a.part} to ${b.part}")
        }
        return shown
    }

    /** The largest ratio of two values of the time left from [from] s to 3/4 of the stage. */
    private fun jump(shown: List<Shown>, from: Double): Double =
        shown.filter { it.second >= from && it.second <= from + (shown.size - from) * 0.75 }.map { it.left.toDouble() }.let { it.max() / it.min() }

    @Test
    fun `B-84 the load of a model on the GPU does not count in the time left`() {
        // S6, the first run on the M1: 31 s for the load, then 0.65 s for each batch. Before: 8 min, then 59 min.
        val first = imageStage(31.0, { 650.0 })
        val second = imageStage(0.0, { 650.0 })
        assertTrue(first.drop(31).all { it.left <= first[30].left }, "the time left does not grow after the load")
        assertTrue(jump(first, 41.0) < 2, "${jump(first, 41.0)}")
        // the same work gives nearly the same time as with no load; the bar kept its place, so it is a little ahead
        for (s in 10..40) assertEquals(1.0, first[31 + s].left.toDouble() / second[s].left, 0.15, "$s s of work")
        // the fault before the change: the clock of the stage contains the load
        val before = imageStage(31.0, { 650.0 }, opened = {})
        // (only the time of this stage: the later stages keep their plan of 0.671 s for each second of video)
        val later = 0.671 * 600
        assertTrue(before.drop(31).maxOf { it.left } - later > 3 * (before[30].left - later))
    }

    @Test
    fun `B-84 a load of 0 s changes nothing, and a short load of the CPU nearly nothing`() {
        for ((x, y) in imageStage(0.0, { 1_180.0 }).zip(imageStage(0.0, { 1_180.0 }, opened = {}))) {
            assertEquals(y.part, x.part, 0.0)
            assertEquals(y.left, x.left)
        }
        // 0.3 s move the end of each batch, so the time of one second differs a little (as between two runs with no load)
        val cpu = imageStage(0.3, { 1_180.0 })
        for ((x, y) in cpu.zip(imageStage(0.0, { 1_180.0 }))) {
            assertEquals(y.part, x.part, 0.02)
            assertEquals(1.0, x.left.toDouble() / y.left, if (x.second < 10) 0.3 else 0.1, "${x.second} s")
        }
        assertTrue(jump(cpu, 10.0) < 2)
    }

    @Test
    fun `B-84 a stage that changes from the GPU to the CPU gets a longer time step by step`() {
        // the GPU stops at half of the stage; the CPU loads (0.5 s) and needs 1.18 s for each batch
        val shown = imageStage(31.0, { if (it <= 37) 650.0 else if (it == 38) 1_680.0 else 1_180.0 })
        for ((a, b) in shown.drop(41).zipWithNext()) assertTrue(b.left <= a.left * 1.2 + 2, "${b.second} s: ${a.left} to ${b.left}")
        // the GPU fails the self-test: the CPU does all of the work after the long load
        val cpu = imageStage(31.0, { 1_180.0 })
        assertTrue(jump(cpu, 41.0) < 2, "${jump(cpu, 41.0)}")
    }

    @Test
    fun `B-84 a continued stage keeps its part during the load, and its speed counts only the work of this run`() {
        val shown = imageStage(31.0, { 650.0 }, saved = 30)
        assertEquals(0.4, shown[0].part, 1e-9)
        assertTrue(jump(shown, 41.0) < 2)
        assertTrue(shown.drop(31).all { it.left <= shown[30].left })
    }

    @Test
    fun `B-84 only the stage that runs starts its clock again`() {
        var now = 0L
        val feed = DetectFeed().apply { nowMs = { now } }
        feed.loaded("image")
        feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 600.0, ballPass = false))
        feed.loaded("image")
        feed.stageStart("audio")
        now = 5_000
        val before = feed.state
        feed.loaded("image")
        assertEquals(before, feed.state)
    }

    @Test
    fun `B-84 a second load event or one of another stage changes nothing during the work`() {
        var now = 0L
        val feed = DetectFeed().apply { nowMs = { now } }
        feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 600.0, ballPass = false))
        feed.stageStart("image")
        feed.progress("image", 0.0)
        now = 31_000
        feed.loaded("image")
        val part = DetectProgress.of(feed.state as DetectState.Running, now).stepPart!!
        // two calls before the work: the clock starts at the last one, and the bar keeps its place
        now = 32_000
        feed.loaded("image")
        assertEquals(32_000, (feed.state as DetectState.Running).stageStartedAtMs)
        assertTrue(DetectProgress.of(feed.state as DetectState.Running, now).stepPart!! >= part)
        // during the work: the done part stays, so a new clock would give a time left that is much too short
        now = 52_000
        feed.progress("image", 0.4)
        now = 53_000
        val before = feed.state
        for (code in listOf("image", "serve", "audio", "no-stage")) feed.loaded(code)
        assertEquals(before, feed.state)
        // a continued stage: the part of an earlier run is not work of this run
        feed.progress("image", 0.5, start = true)
        now = 60_000
        feed.loaded("image")
        assertEquals(60_000, (feed.state as DetectState.Running).stageStartedAtMs)
    }

    @Test
    fun `B-84 the measured weights change the later stages, and the total bar never goes back`() {
        var now = 0L
        val feed = DetectFeed().apply { nowMs = { now } }
        val cpu = mapOf(DetectStage.IMAGE to 0.2, DetectStage.SERVE to 0.25, DetectStage.DEEP to 0.4)
        val gpu = mapOf(DetectStage.IMAGE to 0.1, DetectStage.SERVE to 0.15, DetectStage.DEEP to 0.2, DetectStage.AUDIO to 9.0)
        feed.deviceWeights(gpu)
        feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 1000.0, ballPass = false, weights = cpu))
        feed.deviceWeights(gpu)
        assertEquals(cpu, (feed.state as DetectState.Running).weights, "no stage yet")
        feed.stageStart("image")
        val states = ArrayList<DetectState>()
        feed.listen { states += it }
        feed.deviceWeights(cpu)
        assertEquals(0, states.size, "the same weights change nothing")
        feed.deviceWeights(gpu)
        assertEquals(cpu + mapOf(DetectStage.SERVE to 0.15, DetectStage.DEEP to 0.2), (feed.state as DetectState.Running).weights)
        assertEquals(0.1, (feed.state as DetectState.Running).deviceWeight)
        // the picture stage took 3 times its time: the later stages keep their plan (0.15 + 0.2 s for each second of video)
        now = 300_000
        feed.stageStart("serve")
        assertEquals(null, (feed.state as DetectState.Running).speedFactor)
        assertEquals(350L, DetectProgress.of(feed.state as DetectState.Running, now).leftSeconds)
        // the real gaps make the search 3 times longer: the total bar stays, then it goes on to its end
        feed.progress("serve", 0.5)
        val shown = DetectProgress.of(feed.state as DetectState.Running, now).totalPart
        feed.stageSeconds(DetectStage.DEEP, 600.0)
        assertEquals(shown, DetectProgress.of(feed.state as DetectState.Running, now).totalPart, 1e-9)
        feed.progress("serve", 0.9)
        val later = DetectProgress.of(feed.state as DetectState.Running, now).totalPart
        assertTrue(later > shown, "$later after $shown")
        feed.stageStart("deepSearch")
        feed.progress("deepSearch", 1.0)
        assertEquals(1.0, DetectProgress.of(feed.state as DetectState.Running, now).totalPart, 1e-9)
    }

    @Test
    fun `the end of a run and the reset reach the listeners`() {
        val feed = DetectFeed()
        val states = ArrayList<DetectState>()
        val stop = feed.listen { states += it }
        feed.begin(DetectState.Running(dir))
        feed.finished(dir, File(dir, "result.json"))
        feed.failed(dir, null, null)
        stop()
        feed.idle()
        assertEquals(3, states.size)
        assertIs<DetectState.Finished>(states[1])
        assertIs<DetectState.Failed>(states[2])
        assertEquals(DetectState.Idle, feed.state)
    }

    @Test
    fun `the Rough stages are the stages of a run with no ball pass`() {
        assertEquals(listOf("media", "audio", "image", "rallies", "serve"), DetectStage.ROUGH.map { it.code })
    }

    private fun quote(file: File) = "\"" + file.absolutePath.replace("\\", "\\\\") + "\""
}
