package org.litvin.autodetect

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeftTimeTest {
    /** The shown values of [seconds] s, two calls each second, with the estimate [left] (second). */
    private fun shown(seconds: Int, left: (Double) -> Double): List<Pair<Double, Long>> {
        val time = LeftTime()
        return (0..seconds * 2).map { it / 2.0 }.map { s -> s to time.next("run", left(s).toLong(), (s * 1000).toLong())!! }
    }

    @Test
    fun `the shown time changes at most once in 5 seconds`() {
        val changes = shown(300) { 900 - it }.zipWithNext().filter { (a, b) -> a.second != b.second }.map { it.second.first }
        assertTrue(changes.size > 50, "${changes.size}")
        assertTrue(changes.zipWithNext().all { (a, b) -> b - a >= 5.0 }, "$changes")
    }

    @Test
    fun `an estimate that jumps by 20 percent each half second gives a time that only goes down`() {
        val values = shown(300) { (900 - it) * if ((it * 2).toInt() % 2 == 0) 1.2 else 0.8 }
        assertTrue(values.zipWithNext().all { (a, b) -> b.second <= a.second }, "$values")
        for ((s, v) in values.filter { it.first >= 60 }) assertEquals(1.0, v / (900 - s), 0.1, "$s s")
    }

    @Test
    fun `a large change of the estimate shows inside a minute, up and down`() {
        for (after in listOf(300.0, 2400.0)) {
            val values = shown(120) { if (it < 30) 900.0 else after }
            assertEquals(after, values.first { it.first >= 90 }.second.toDouble(), 0.12 * after)
        }
    }

    @Test
    fun `a small rise does not show`() {
        assertTrue(shown(60) { if (it < 20) 900.0 else 930.0 }.zipWithNext().all { (a, b) -> b.second <= a.second })
    }

    @Test
    fun `no estimate gives null, a gap of the estimate keeps the time, and a new run starts again`() {
        val time = LeftTime()
        assertNull(time.next("a", null, 0))
        assertEquals(900L, time.next("a", 900, 1_000))
        assertEquals(900L, time.next("a", null, 20_000))
        assertNull(time.next("b", null, 21_000))
        assertEquals(100L, time.next("b", 100, 22_000))
    }

    @Test
    fun `between two progress lines of the serve step the estimate does not grow`() {
        var now = 0L
        val feed = DetectFeed().apply { nowMs = { now } }
        val weights = mapOf(DetectStage.MEDIA to 0.007, DetectStage.AUDIO to 0.008, DetectStage.IMAGE to 0.05, DetectStage.RALLIES to 0.001,
            DetectStage.SERVE to 0.08, DetectStage.DEEP to 0.3)
        feed.begin(DetectState.Running(File("project"), startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 3_600.0, ballPass = false, weights = weights))
        feed.stageStart("serve")
        // a line each 6 s: the search after this step is the larger part of the time left
        for (i in 0..30) {
            now = i * 6_000L
            feed.progress("serve", i / 50.0)
            if (i < 5) continue
            val left = (0..11).map { DetectProgress.of(feed.state as DetectState.Running, now + it * 500L).leftSeconds!! }
            assertTrue(left.zipWithNext().all { (a, b) -> b <= a + 1 }, "line $i: $left")
        }
        // no line for a long time: the estimate grows, because the stage is slower than its lines said
        val state = feed.state as DetectState.Running
        // (only its own time, 288 s in the plan: the search after it keeps its plan of 1080 s)
        val before = DetectProgress.of(state, now).leftSeconds!! - 1080
        assertTrue(DetectProgress.of(state, now + 300_000).leftSeconds!! - 1080 > 1.5 * before)
    }
}
