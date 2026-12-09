package org.litvin.autodetect

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DetectPlanTest {
    /** The plan of the iPhone work folder at the stop of 2026-12-09 23:35 (detect.py --plan, the court stage not ended). */
    private val iphone = listOf(
        "platform: torch cuda fp16",
        """@plan {"stage": "media", "step": "media", "state": "valid", "reason": "cache", "after": null, "seconds": 0.0}""",
        """@plan {"stage": "audio", "step": "audio", "state": "valid", "reason": "cache", "after": null, "seconds": 0.0}""",
        """@plan {"stage": "image", "step": "image", "state": "valid", "reason": "cache", "after": null, "seconds": 0.0}""",
        """@plan {"stage": "court", "step": "court", "state": "rerun", "reason": "key", "after": null, "seconds": 220.1}""",
        """@plan {"stage": "court2", "step": "court", "state": "rerun", "reason": "follows", "after": "court", "seconds": 194.6}""",
        """@plan {"stage": "ball", "step": "ball", "state": "valid", "reason": "cut", "after": null, "seconds": 2.0}""",
        """@plan {"stage": "netmask", "step": "ball", "state": "rerun", "reason": "key", "after": null, "seconds": 342.8}""",
        """@plan {"stage": "netband", "step": "ball", "state": "rerun", "reason": "key", "after": null, "seconds": 16.6}""",
        """@plan {"stage": "flights", "step": "flights", "state": "rerun", "reason": "follows", "after": "court", "seconds": 402.9}""",
        """@plan {"stage": "netevents", "step": "flights", "state": "rerun", "reason": "follows", "after": "flights", "seconds": 60.2}""",
        """@plan {"stage": "wasbf", "step": "flights", "state": "rerun", "reason": "follows", "after": "flights", "seconds": 4.6}""",
        """@plan {"stage": "pose", "step": "pose", "state": "valid", "reason": "cache", "after": null, "seconds": 0.0}""",
        """@plan {"stage": "rallies", "step": "rallies", "state": "rerun", "reason": "always", "after": null, "seconds": 1.3}""",
        """@plan {"stage": "winners", "step": "winners", "state": "rerun", "reason": "always", "after": null, "seconds": 1.9}""",
        """@plan-end {"videoSeconds": 5546, "range": [1184, 5546], "seconds": 1247.0, "unknown": []}""",
    )

    @Test
    fun `the plan lines give the valid steps, the steps that run and their times`() {
        val plan = assertNotNull(DetectPlan.parse(iphone))

        assertEquals(14, plan.stages.size)
        assertEquals(listOf(DetectStage.MEDIA, DetectStage.AUDIO, DetectStage.IMAGE, DetectStage.POSE), plan.validSteps)
        assertEquals(PlanState.RERUN, plan.stepState(DetectStage.BALL))       // the cut is valid, the net masks run
        assertEquals(listOf("netmask", "netband"), plan.runStages(DetectStage.BALL).map { it.stage })
        assertEquals(2.0 + 342.8 + 16.6, plan.stepSeconds(DetectStage.BALL)!!, 1e-9)
        assertEquals(0.0, plan.stepSeconds(DetectStage.POSE))
        assertEquals("court", plan.stages.first { it.stage == "court2" }.after)
        assertEquals(listOf(1184.0, 5546.0), plan.range)
        assertEquals(5546.0, plan.videoSeconds)
    }

    @Test
    fun `an error line or a plan with no end gives no plan`() {
        assertNull(DetectPlan.parse(iphone + "@error RuntimeError: the work folder has the files of another video"))
        assertNull(DetectPlan.parse(iphone.dropLast(1)))
    }

    @Test
    fun `with the plan the first estimate counts only the stages that run`() {
        // A152: the iPhone case. With the weights: 1.659 x 4362 s = about 2 h; with the plan: about 21 min.
        val plan = DetectPlan.parse(iphone)
        val noPlan = DetectState.Running(File("p"), null, null, startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 4362.0)
        val withPlan = noPlan.copy(plan = plan)

        assertEquals(1.717 * 4362, DetectProgress.of(noPlan, 0).leftSeconds!!.toDouble(), 2.0)
        assertEquals(1247.4, DetectProgress.of(withPlan, 0).leftSeconds!!.toDouble(), 1.0)
    }

    @Test
    fun `a step that the plan expected in the cache but runs gets its weight time`() {
        val plan = DetectPlan.parse(iphone)
        val running = DetectState.Running(File("p"), DetectStage.POSE, null, startedAtMs = 0, stageStartedAtMs = 0,
            videoSeconds = 1000.0, plan = plan)

        assertEquals(144.0, DetectProgress.expectedSeconds(running, DetectStage.POSE, running = true)!!, 1e-9)
        assertEquals(0.0, DetectProgress.expectedSeconds(running, DetectStage.POSE))
        val progress = DetectProgress.of(running, 72_000)                   // half of 144 s
        assertEquals(0.5, progress.stepPart!!, 1e-9)
    }
}
