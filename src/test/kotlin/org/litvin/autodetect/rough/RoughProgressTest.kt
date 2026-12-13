package org.litvin.autodetect.rough

import org.litvin.autodetect.DetectFeed
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A192 (E456): the time estimate of [OnnxRoughRunner] can be far from the real time on another CPU (the Mac M1: 540 s
 * estimated, 160 s real). During the run, the time left must follow the measured speed, not the estimate.
 */
class RoughProgressTest {
    private val videoSeconds = 900.0

    /** The estimate of the stages for [videoSeconds] with the reference weights (16 threads): 264 s in all. */
    private val estimated = OnnxRoughRunner.STAGE_SECONDS.mapValues { it.value * videoSeconds }

    /**
     * Replays a Rough run through [DetectFeed] that is [speedUp] times faster than the estimate, one image line for each
     * 0.5 % of the stage, and gives the progress at each part of the image stage in [atParts].
     */
    private fun runFaster(speedUp: Double, atParts: List<Double>): Map<Double, DetectProgress> {
        var now = 0L
        val feed = DetectFeed().apply {
            nowMs = { now }
            begin(DetectState.Running(File("project"), startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = videoSeconds,
                ballPass = false, weights = OnnxRoughRunner.STAGE_SECONDS))
        }
        fun at(ms: Long, line: String) {
            now = ms
            feed.line(line)
        }
        fun ms(stage: DetectStage) = (estimated.getValue(stage) / speedUp * 1000).toLong()
        val result = LinkedHashMap<Double, DetectProgress>()
        result[-1.0] = DetectProgress.of(feed.state as DetectState.Running, 0)
        at(0, "@stage media start")
        at(ms(DetectStage.MEDIA), "@stage media done")
        val audioStart = now
        at(audioStart, "@stage audio start")
        for (i in 1..9) at(audioStart + ms(DetectStage.AUDIO) * i / 10, "@progress audio ${"%.3f".format(Locale.ROOT, i / 10.0)}")
        at(audioStart + ms(DetectStage.AUDIO), "@stage audio done")
        val imageStart = now
        at(imageStart, "@stage image start")
        for (i in 1..200) {
            val part = i / 200.0
            if (part >= 1.0) break
            at(imageStart + (ms(DetectStage.IMAGE) * part).toLong(), "@progress image ${"%.3f".format(Locale.ROOT, part)}")
            atParts.firstOrNull { kotlin.math.abs(it - part) < 1e-9 }?.let { result[it] = DetectProgress.of(feed.state as DetectState.Running, now) }
        }
        return result
    }

    /** The real time left at [part] of the image stage of a run [speedUp] times faster than the estimate. */
    private fun realLeft(speedUp: Double, part: Double) =
        (estimated.getValue(DetectStage.IMAGE) * (1 - part) + estimated.getValue(DetectStage.RALLIES)) / speedUp

    @Test
    fun `on a CPU three times faster than the estimate, the time left follows the measured speed`() {
        val parts = listOf(0.05, 0.1, 0.5, 0.9)
        val progress = runFaster(3.0, parts)
        // Before the run, the time left is the estimate (it stays high on a fast CPU).
        assertEquals(estimated.values.sum(), progress.getValue(-1.0).leftSeconds!!.toDouble(), 1.0)
        for (part in parts) {
            val left = progress.getValue(part).leftSeconds!!.toDouble()
            val real = realLeft(3.0, part)
            assertTrue(left in real * 0.85..real * 1.15 + 1, "image $part: left $left s, real $real s")
        }
    }

    @Test
    fun `on a CPU at the speed of the estimate, the time left stays at the estimate`() {
        val progress = runFaster(1.0, listOf(0.1, 0.5))
        for (part in listOf(0.1, 0.5)) {
            val left = progress.getValue(part).leftSeconds!!.toDouble()
            val real = realLeft(1.0, part)
            assertTrue(left in real * 0.9..real * 1.1, "image $part: left $left s, real $real s")
        }
    }
}
