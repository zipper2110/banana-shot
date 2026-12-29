package org.litvin.autodetect

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetectProgressTest {
    private val dir = File("project")

    private fun running(stage: DetectStage?, progress: Double?, stageSeconds: Long, videoSeconds: Double? = 6_000.0, ballPass: Boolean = true) =
        DetectState.Running(dir, stage, progress, startedAtMs = 0, stageStartedAtMs = 1_000_000 - stageSeconds * 1000, videoSeconds, ballPass)

    private fun of(state: DetectState.Running, nowMs: Long = 1_000_000) = DetectProgress.of(state, nowMs)

    /** The weights of E312: all stages 1.717 of the video length; after the ball stage 0.185. */
    private val all = 1.717
    private val afterBall = 0.185
    private val beforeBall = 0.287

    @Test
    fun `before the first stage, the estimate is the reference time of all stages`() {
        val progress = of(running(null, null, 0))

        assertEquals(1 to 9, progress.step to progress.steps)
        assertEquals(0.0, progress.totalPart)
        assertEquals(all * 6_000, progress.leftSeconds!!.toDouble(), 1.0)
    }

    @Test
    fun `a stage with progress reports gives the time left from its measured speed`() {
        // Half of the ball stage in 1,000 s: 1,000 s more for it. The later stages get the measured speed too.
        val progress = of(running(DetectStage.BALL, 0.5, 1_000))

        assertEquals(5, progress.step)
        assertEquals(0.5, progress.stepPart)
        assertEquals(1_000 + afterBall * 1_000 / (1.245 * 0.5), progress.leftSeconds!!.toDouble(), 2.0)
        assertEquals((beforeBall + 1.245 * 0.5) / all, progress.totalPart, 0.001)
    }

    @Test
    fun `a resumed stage measures its speed only on the part that this run did`() {
        // E119: a stopped run did 0.6 of the ball stage. This run did 0.6 to 0.8 in 400 s: 0.2 more takes 400 s.
        val resumed = of(running(DetectStage.BALL, 0.8, 400).copy(progressAtStart = 0.6))

        assertEquals(0.8, resumed.stepPart)
        assertEquals(400.0 + afterBall * 400.0 / (1.245 * 0.2), resumed.leftSeconds!!.toDouble(), 2.0)

        // At once after the start, the bar shows the parts that are done, and the estimate is the reference time.
        val start = of(running(DetectStage.BALL, 0.6, 1).copy(progressAtStart = 0.6))
        assertEquals(0.6, start.stepPart)
        assertEquals((1.245 * 0.4 + afterBall) * 6_000, start.leftSeconds!!.toDouble(), 2.0)
    }

    @Test
    fun `a stage with no progress reports gets its part from the time, and never stops`() {
        // The pose stage: the reference is 0.144 x 6,000 s = 864 s.
        val half = of(running(DetectStage.POSE, null, 432))
        assertEquals(0.5, half.stepPart!!, 0.001)
        assertEquals(432.0 + 0.003 * 6_000, half.leftSeconds!!.toDouble(), 2.0)

        // A148: after the knee the bar goes on more and more slowly; it does not stop at 95 %.
        val parts = listOf(700L, 864L, 1_200L, 2_000L, 5_000L, 20_000L).map { of(running(DetectStage.POSE, null, it)).stepPart!! }
        parts.zipWithNext().forEach { (a, b) -> assertTrue(b > a, "$a then $b") }
        assertTrue(parts.last() < 1.0)
        assertEquals(0.9, DetectProgress.timedPart(1.0), 1e-9)
        assertTrue(of(running(DetectStage.POSE, null, 20_000)).totalPart < 1.0)
    }

    @Test
    fun `the speed factor of the ended stages sets the expected time of a stage with no reports`() {
        // This computer took twice the reference time: the pose stage is at half after 864 s, not at 90 %.
        val slow = of(running(DetectStage.POSE, null, 864).copy(speedFactor = 2.0))
        assertEquals(0.5, slow.stepPart!!, 0.001)
        assertEquals((0.144 * 0.5 + 0.003) * 6_000 * 2, slow.leftSeconds!!.toDouble(), 2.0)
    }

    @Test
    fun `between two progress lines the bar moves on at the measured speed, a little at most`() {
        // 0.1 of the ball stage in 1,000 s, in 10 lines; the last line came 60 s ago.
        val base = running(DetectStage.BALL, 0.1, 1_060).copy(progressAtMs = 1_000_000 - 60_000, reports = 10)
        assertEquals(0.106, of(base).stepPart!!, 1e-6)
        // Long after the last line: near max(0.02, 1.5 mean steps) ahead (A152: more and more slowly, no stop).
        assertEquals(0.1 + 0.02 * DetectProgress.timedPart(0.106 / 0.02), of(base, nowMs = 2_000_000).stepPart!!, 1e-6)
        assertTrue(of(base, nowMs = 2_000_000).stepPart!! < 0.12)
        // A first line (A152): its speed counts too; the cap is 1.5 times its step.
        assertEquals(0.106, of(base.copy(reports = 1)).stepPart!!, 1e-6)
    }

    @Test
    fun `a run with rallies only has four steps`() {
        val progress = of(running(DetectStage.RALLIES, null, 0, ballPass = false))

        assertEquals(4 to 4, progress.step to progress.steps)
        assertTrue(progress.totalPart > 0.98)
    }

    @Test
    fun `with no video length, the estimate starts with the first progress report`() {
        assertNull(of(running(DetectStage.MEDIA, null, 30, videoSeconds = null)).leftSeconds)
        assertNull(of(running(DetectStage.MEDIA, null, 30, videoSeconds = null)).stepPart)
        assertNotNull(of(running(DetectStage.BALL, 0.2, 400, videoSeconds = null)).leftSeconds)
    }

    /** The state of a run fed with script lines at the times of a test clock (A197: the release [DetectFeed]). */
    private class Feed {
        var now = 0L
        val feed = DetectFeed().apply {
            nowMs = { now }
            begin(DetectState.Running(File("project"), startedAtMs = 0, videoSeconds = 6_000.0))
        }

        fun at(seconds: Long, line: String) {
            now = seconds * 1000
            feed.line(line)
        }

        val state get() = feed.state as DetectState.Running
        fun part(seconds: Long) = DetectProgress.of(state, seconds * 1000)
    }

    @Test
    fun `a sub-stage continues the bar of its stage and never sends it back`() {
        val f = Feed()
        f.at(0, "@stage court start")
        f.at(1_000, "@progress court 0.5")
        f.at(1_800, "@progress court 0.85")
        val before = f.part(1_900).stepPart!!
        f.at(1_900, "@stage court2 start")
        assertEquals(DetectStage.COURT, f.state.stage)
        assertEquals("court2", f.state.subStage)
        assertTrue(f.part(1_900).stepPart!! >= before - 1e-9, "court2 starts at ${f.part(1_900).stepPart}, before $before")
        val later = listOf(1_950L, 2_000L, 2_200L, 3_000L).map { f.part(it).stepPart!! }
        later.zipWithNext().forEach { (a, b) -> assertTrue(b > a) }
        assertTrue(later.last() < 1.0)
        assertEquals(4, f.part(3_000).step)    // still the court step (4 of 9)
    }

    @Test
    fun `an unknown stage or a sub-stage of another stage does not change the bar`() {
        val f = Feed()
        f.at(0, "@stage ball start")
        f.at(100, "@progress ball 0.2")
        f.at(110, "@stage court2 start")        // a side process: court2 is not a part of the ball stage
        f.at(120, "@progress whatever 0.9")
        assertEquals(DetectStage.BALL, f.state.stage)
        assertNull(f.state.subStage)
        assertEquals(0.2 * DetectProgress.ownShare(DetectStage.BALL), f.state.progress!!, 1e-9)    // 0.98: netband and netmask follow
    }

    @Test
    fun `a progress line below the shown part does not send the bar back`() {
        val f = Feed()
        f.at(0, "@stage ball start")
        for (k in 1..10) f.at(k * 100L, "@progress ball ${"%.2f".format(java.util.Locale.ROOT, k * 0.01)}")
        val shown = f.part(1_190).stepPart!!
        f.at(1_190, "@progress ball 0.105")       // slower than the lines before: the bar was already further
        assertTrue(f.part(1_190).stepPart!! >= shown - 1e-9)
        assertTrue(f.part(1_400).stepPart!! >= shown - 1e-9)
    }

    @Test
    fun `a progress line of a sub-stage with no start line starts it`() {
        val f = Feed()
        f.at(0, "@stage ball start")
        f.at(100, "@progress ball 0.6")
        f.at(200, "@progress netmask 0.5")
        assertEquals("netmask", f.state.subStage)
        assertTrue(f.state.progress!! > 0.6, "netmask is after the ball part: ${f.state.progress}")
    }

    @Test
    fun `the ended stages give the speed factor`() {
        val f = Feed()
        f.at(0, "@stage media start")
        // media: reference 0.048 x 6,000 s = 288 s; this computer took 576 s
        f.at(576, "@stage audio start")
        assertEquals(2.0, f.state.speedFactor!!, 1e-9)
        f.at(636, "@stage image start")       // audio: 60 s for a reference of 30 s
        assertEquals(636.0 / 318.0, f.state.speedFactor!!, 1e-9)
    }

    /**
     * A197: the in-app Rough run of the app run (S2, 2026-12-13: 600 s of video, media 3.5 s, audio 3.6 s, image 157 s,
     * one image line each 1.5 s), replayed through [DetectFeed] up to 31 % of the image stage.
     */
    private fun roughRunAtImage31(weights: Map<DetectStage, Double>?): DetectProgress {
        var now = 0L
        val feed = DetectFeed().apply {
            nowMs = { now }
            begin(DetectState.Running(File("project"), startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 600.0, ballPass = false, weights = weights))
        }
        fun at(ms: Long, line: String) {
            now = ms
            feed.line(line)
        }
        at(0, "@stage media start")
        at(0, "@progress media 0.000")
        at(3_500, "@stage media done")
        at(3_500, "@stage audio start")
        for (i in 1..9) at(3_500 + i * 360L, "@progress audio ${"%.3f".format(java.util.Locale.ROOT, i / 10.0)}")
        at(7_100, "@stage audio done")
        at(7_100, "@stage image start")
        var part = 0.0
        var ms = 7_100L
        while (part < 0.31) {
            at(ms, "@progress image ${"%.3f".format(java.util.Locale.ROOT, part)}")
            part += 1.5 / 157
            ms += 1_500
        }
        return DetectProgress.of(feed.state as DetectState.Running, ms - 1_000)
    }

    @Test
    fun `the in-app runner gives its stage times, and at 31 percent of the image stage the total shows about 31 percent`() {
        val rough = roughRunAtImage31(org.litvin.autodetect.rough.OnnxRoughRunner.STAGE_SECONDS)
        assertEquals(3, rough.step)
        assertTrue(rough.stepPart!! in 0.28..0.40, "step ${rough.stepPart}")
        assertTrue(rough.totalPart in 0.28..0.40, "total ${rough.totalPart}")
        // The left time: the rest of the image stage (about 108 s) and the rallies
        assertTrue(rough.leftSeconds!! in 80..140, "left ${rough.leftSeconds}")
        // The fault before (the lab times of the Python script): the bars ran to 97 %
        val lab = roughRunAtImage31(null)
        assertTrue(lab.totalPart > 0.9, "lab weights: total ${lab.totalPart}")
    }

    @Test
    fun `the serve stage is a stage of the release runner only`() {
        assertEquals(listOf("media", "audio", "image", "rallies", "serve"), DetectStage.ROUGH.map { it.code })
        kotlin.test.assertFalse(DetectStage.SERVE in DetectStage.LAB)
        assertEquals(DetectStage.LAB, DetectProgress.stages(ballPass = true))
        val lab = DetectState.Running(java.io.File("p"), videoSeconds = 100.0, ballPass = false)
        assertEquals(4, DetectProgress.stages(lab).size)                             // a lab run with no ball pass
        val runner = lab.copy(weights = mapOf(DetectStage.IMAGE to 0.2, DetectStage.SERVE to 0.05))
        assertEquals(DetectStage.SERVE, DetectProgress.stages(runner).last())
        assertEquals(5, DetectProgress.of(runner.copy(stage = DetectStage.SERVE, stageStartedAtMs = 0L), 1_000L).step)
    }
}
