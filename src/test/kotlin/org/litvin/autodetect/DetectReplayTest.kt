package org.litvin.autodetect

import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A152: the bars of a run like the iPhone run of 2026-12-09 (a range, a cut ball file, the court stages and the net
 * masks again), at the stage times of that run: court 270 s, court2 319 s, netmask about 700 s; flights 1.5 times
 * its plan time (a guess: the run is not at its end yet). The user's rule: the
 * bars move as close to linear as possible; before A152 the court bar stood at 99 % for minutes, and the app stayed
 * on the court step during the net masks.
 */
class DetectReplayTest {
    private fun line(s: Double, text: String) = (s * 1000).toLong() to text

    /** The lines of the run: [n] progress lines of [name] from [from] s to [to] s. */
    private fun lines(name: String, from: Double, to: Double, n: Int) = (1..n).map { k ->
        line(from + (to - from) * k / (n + 1), String.format(Locale.ROOT, "@progress %s %.3f", name, k.toDouble() / (n + 1)))
    }

    private val run: List<Pair<Long, String>> = buildList {
        add(line(0.0, "platform: torch cuda fp16"))
        add(line(4.0, "@stage media skip"))
        add(line(4.0, "@stage audio skip"))
        add(line(4.0, "@stage image skip"))
        add(line(5.0, "@stage court start"))
        addAll(lines("court", 5.0, 275.0, 93))
        add(line(275.0, "@stage court done 269.7"))
        add(line(275.0, "@stage court2 start"))
        addAll(lines("court2", 275.0, 594.0, 93))                 // A152: a line after each refined window
        add(line(594.0, "@stage court2 done 319.2"))
        add(line(596.0, "@stage ball skip"))
        add(line(596.0, "@stage netmask start"))
        addAll(lines("netmask", 596.0, 1300.0, 499))
        add(line(1300.0, "@stage netmask done 704"))
        add(line(1300.0, "@stage netband start"))
        add(line(1320.0, "@stage netband done 20"))
        add(line(1320.0, "@stage flights start"))
        add(line(1929.0, "@progress flights 0.870"))
        add(line(2020.0, "@stage flights done 700"))
        add(line(2020.0, "@stage pose skip"))
        add(line(2020.0, "@stage rallies start"))
        add(line(2022.0, "@stage rallies done 1.3"))
        add(line(2022.0, "@stage winners start"))
        add(line(2024.0, "@stage winners done 1.9"))
    }

    @Test
    fun `with the plan the bars never stand longer than a minute`() {
        val samples = DetectReplay.run(run, DetectPlan.parse(IPHONE_PLAN_LINES), 4362.0)

        assertTrue(DetectReplay.longestStand(samples) { it.stepPart } <= 60.0, "step bar")
        assertTrue(DetectReplay.longestStand(samples) { it.totalPart } <= 60.0, "total bar")
        assertEquals(5, samples.first { it.atS == 900.0 }.step)                 // the net masks: the ball step
        assertEquals(4, samples.first { it.atS == 500.0 }.step)
        samples.zipWithNext().forEach { (a, b) -> assertTrue(b.totalPart >= a.totalPart - 1e-9, "the total goes back at ${b.atS} s") }
    }

    @Test
    fun `with the plan the estimate stays near the real end`() {
        val samples = DetectReplay.run(run, DetectPlan.parse(IPHONE_PLAN_LINES), 4362.0)
        val end = 2024.0
        val first = samples.first { it.atS == 10.0 }
        // The plan has the times of the run of 2026-12-08 (court 220 s, court2 195 s, netmask 343 s): this run was slower.
        assertTrue(first.leftS!! in 1100..1400, "first estimate ${first.leftS}")
        // After the court stages, the measured speed corrects the estimate: within 30 % of the time that is left (+ 90 s).
        samples.filter { it.atS in 600.0..1900.0 }.forEach { s ->
            val left = end - s.atS
            assertTrue(kotlin.math.abs(s.leftS!! - left) <= 0.3 * left + 90, "at ${s.atS} s: ${s.leftS} s left, real $left s")
        }
    }

    @Test
    fun `with no plan the app still moves to the ball step for the net masks`() {
        // The fallback when detect.py --plan fails: the E312 weights do not know the cut and the net mask time.
        val samples = DetectReplay.run(run, null, 4362.0)

        assertEquals(5, samples.first { it.atS == 900.0 }.step)
    }


    /**
     * The resumed iPhone run of 2026-12-10 00:43 (the app had the code before A152: "Step 1 of 9: Starting · 0 %" for
     * the whole run): each main stage up to the ball stage prints "skip", and only the net masks (500 lines, 575.8 s),
     * the net band (26 s), the flights (two lines, the parts 253.5 s and 30.8 s), the rallies and the winners run. The
     * script lines of its run.log; the times come from the stage times of the log.
     */
    private val resume = DetectReplay.read(File(javaClass.getResource("/autodetect/iphone-resume-2026-12-10.times")!!.toURI()))

    /** The plan of this run: as the 23:40 plan, with the court stages valid (they ended in the run before). */
    private val resumePlan = DetectPlan.parse(
        IPHONE_PLAN_LINES.map { line ->
            if (line.contains("\"step\": \"court\"")) {
                line.replace(Regex("\"state\": \"rerun\", \"reason\": \"[a-z]+\", \"after\": [^,]+, \"seconds\": [0-9.]+"),
                    "\"state\": \"valid\", \"reason\": \"cache\", \"after\": null, \"seconds\": 0.0")
            } else {
                line
            }
        },
    )

    @Test
    fun `a resumed run with only sub-stages shows the ball step and moves both bars`() {
        assertEquals(PlanState.VALID, resumePlan!!.stepState(DetectStage.COURT))
        for (plan in listOf(resumePlan, null)) {
            val samples = DetectReplay.run(resume, plan, 4362.0)
            val what = if (plan == null) "no plan" else "plan"
            assertEquals(5, samples.first { it.atS == 30.0 }.step, what)
            // The net masks: about linear over their 576 s (the step bar 20, 40 and 60 % at 120, 240 and 360 s)
            listOf(120.0 to 0.2, 240.0 to 0.4, 360.0 to 0.6).forEach { (at, part) ->
                assertEquals(part, samples.first { it.atS == at }.stepPart!!, 0.08, "$what at $at s")
            }
            assertTrue(DetectReplay.longestStand(samples) { it.stepPart } <= 60.0, "$what: step bar")
            assertTrue(DetectReplay.longestStand(samples) { it.totalPart } <= 60.0, "$what: total bar")
            samples.zipWithNext().forEach { (a, b) -> assertTrue(b.totalPart >= a.totalPart - 1e-9, "$what: total at ${b.atS} s") }
        }
    }

    @Test
    fun `with the plan the first estimate of the resumed run is near its real time`() {
        val samples = DetectReplay.run(resume, resumePlan, 4362.0)
        val first = samples.first { it.atS == 10.0 }.leftS!!
        assertTrue(kotlin.math.abs(first - 885.0) <= 0.25 * 885, "first estimate $first s, real 885 s")
    }

    /**
     * The same run with the flights lines of the A152 fix (detect.counted_fits): one line after each of its 146 chunk
     * fits in the 253.5 s of the fit, in place of one line at its end.
     */
    private val resumeFlights = (
        resume.filterNot { it.second == "@progress flights 0.861" } +
            (1..146).map { k -> (605_400L + 253_500L * k / 146) to String.format(Locale.ROOT, "@progress flights %.3f", 0.861 * k / 146) }
        ).sortedBy { it.first }

    @Test
    fun `with the flights lines the flights bar moves during the chunk fits`() {
        for (plan in listOf(resumePlan, null)) {
            val what = if (plan == null) "no plan" else "plan"
            val samples = DetectReplay.run(resumeFlights, plan, 4362.0)
            val flights = samples.filter { it.atS in 610.0..885.0 }
            assertTrue(flights.all { it.step == 6 }, what)
            assertTrue(DetectReplay.longestStand(flights) { it.stepPart } <= 30.0, "$what: flights bar")
            assertEquals(0.4, samples.first { it.atS == 730.0 }.stepPart!!, 0.1, "$what: half of the fits")
        }
    }

    /**
     * Gap program (S2, 2026-12-30): a court stage like that of the Oksana run of 2026-12-29 (6688 s of video), at its
     * times: media 294 s, audio 40 s, the court windows 1012 s, best3 51 s, drift 951 s, court2 757 s. S3 (03cb2d71)
     * added the best3 and drift lines (each 30 s); that run had none, so they are made here. [moved] false: a fixed
     * camera, with one best3 line and one drift line.
     */
    private fun courtRun(moved: Boolean): List<Pair<Long, String>> = buildList {
        add(line(5.0, "@stage media start"))
        add(line(299.0, "@stage media done 294.3"))
        add(line(299.3, "@stage audio start"))
        add(line(339.7, "@stage audio done 40.4"))
        add(line(339.7, "@stage court start"))
        addAll(lines("court", 339.7, 1352.0, 111))
        if (moved) {
            add(line(1360.0, "@progress best3 0.300"))
            add(line(1390.0, "@progress best3 0.800"))
            // drift: the first part is the time of its first sub-window in the video, then each 30 s
            (0..31).forEach { k -> add(line(DRIFT_START + 30.0 * k, String.format(Locale.ROOT, "@progress drift %.3f", minOf(0.999, 0.04 + 0.959 * k / 31)))) }
        } else {
            add(line(1355.0, "@progress best3 0.900"))
            add(line(1358.0, "@progress drift 0.950"))
        }
        val end = courtEnd(moved)
        add(line(end, "@stage court done ${end - 339.7}"))
        add(line(end, "@stage court2 start"))
        addAll(lines("court2", end, end + 757.0, 93))
        add(line(end + 757.0, "@stage court2 done 757.5"))
        add(line(end + 758.0, "@stage ball start"))
        add(line(end + 818.0, "@progress ball 0.010"))
    }

    private fun courtEnd(moved: Boolean) = if (moved) 2354.0 else 1362.0

    /** A plan for the run of [courtRun]: the times of a run with a fixed camera on this computer. */
    private val courtPlan = DetectPlan.parse(
        listOf(
            """@plan {"stage": "media", "step": "media", "state": "missing", "reason": "new", "after": null, "seconds": 300.0}""",
            """@plan {"stage": "audio", "step": "audio", "state": "missing", "reason": "new", "after": null, "seconds": 40.0}""",
            """@plan {"stage": "court", "step": "court", "state": "missing", "reason": "new", "after": null, "seconds": 1060.0}""",
            """@plan {"stage": "court2", "step": "court", "state": "missing", "reason": "new", "after": null, "seconds": 300.0}""",
            """@plan {"stage": "ball", "step": "ball", "state": "missing", "reason": "new", "after": null, "seconds": 5300.0}""",
            """@plan {"stage": "flights", "step": "flights", "state": "missing", "reason": "new", "after": null, "seconds": 160.0}""",
            """@plan {"stage": "pose", "step": "pose", "state": "missing", "reason": "new", "after": null, "seconds": 1140.0}""",
            """@plan {"stage": "rallies", "step": "rallies", "state": "missing", "reason": "new", "after": null, "seconds": 1.0}""",
            """@plan {"stage": "winners", "step": "winners", "state": "missing", "reason": "new", "after": null, "seconds": 14.0}""",
            """@plan-end {"videoSeconds": 6688, "range": [0, 6688], "seconds": 8315.0, "unknown": []}""",
        ),
    )

    @Test
    fun `the best3 and drift lines move the court bar in their order, and a fixed camera does not wait for them`() {
        for (plan in listOf(null, courtPlan)) {
            val what = if (plan == null) "no plan" else "plan"
            val moved = DetectReplay.run(courtRun(moved = true), plan, 6688.0)
            val fixed = DetectReplay.run(courtRun(moved = false), plan, 6688.0)
            for ((name, samples) in listOf("moved" to moved, "fixed" to fixed)) {
                val end = courtEnd(name == "moved")
                val court = samples.filter { it.atS >= 345.0 && it.atS < end + 757.0 }
                assertTrue(court.all { it.step == 4 }, "$what, $name: the court step")
                // the bars never go back and never stand longer than a minute
                court.zipWithNext().forEach { (a, b) -> assertTrue(b.stepPart!! >= a.stepPart!! - 1e-9, "$what, $name: the step bar at ${b.atS} s") }
                samples.zipWithNext().forEach { (a, b) -> assertTrue(b.totalPart >= a.totalPart - 1e-9, "$what, $name: the total bar at ${b.atS} s") }
                assertTrue(DetectReplay.longestStand(court) { it.stepPart } <= 60.0, "$what, $name: step bar")
            }
            // The drift step moves the step bar (2026-12-29: it stood for 16 min)
            val atDrift = { s: Double -> moved.first { it.atS == s }.stepPart!! }
            assertTrue(atDrift(2350.0) - atDrift(DRIFT_START) >= 0.1, "$what: the drift slot")
            // During the drift step the time left counts down
            moved.filter { it.atS in (DRIFT_START + 180)..(courtEnd(true) - 90) }.forEach { s ->
                val later = moved.first { it.atS == s.atS + 60 }
                assertTrue(later.leftS!! < s.leftS!!, "$what: ${s.leftS} s left at ${s.atS} s, ${later.leftS} s a minute later")
            }
            // A fixed camera: the time left does not jump at the end of the court windows and at the start of court2
            fixed.filter { it.atS in 1300.0..1372.0 }.zipWithNext().forEach { (a, b) ->
                assertTrue(kotlin.math.abs(b.leftS!! - a.leftS!!) <= 0.08 * a.leftS, "$what: ${a.leftS} s left at ${a.atS} s, ${b.leftS} s at ${b.atS} s")
            }
            // The drift time is not a speed of the computer: after it, the time left of the later stages is that of a fixed camera
            val movedLeft = moved.first { it.atS == courtEnd(true) + 10 }.leftS!!
            val fixedLeft = fixed.first { it.atS == courtEnd(false) + 10 }.leftS!!
            assertTrue(kotlin.math.abs(movedLeft - fixedLeft) <= 0.1 * fixedLeft, "$what: $movedLeft s left after the drift, $fixedLeft s with a fixed camera")
        }
    }

    @Test
    fun `a best3 line after the drift step started does not send the bar back`() {
        val lines = courtRun(moved = true).filter { it.first <= 1_500_000 } + listOf(line(1500.0, "@progress best3 0.900"))
        val before = DetectReplay.stateAt(lines.dropLast(1), null, 6688.0, 1500.0)
        val after = DetectReplay.stateAt(lines, null, 6688.0, 1500.0)
        assertEquals("drift", after.subStage)
        assertEquals(before.progress, after.progress)
    }

    private companion object {
        const val DRIFT_START = 1403.0
    }
}
