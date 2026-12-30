package org.litvin.autodetect

/**
 * The progress of a run for the two progress bars of the dialog.
 * - [step], [steps]: the number of the stage that runs (from 1), and the count of the stages of this run.
 * - [stepPart]: the part of the stage that is done, 0 to 1. Null when it is not known.
 * - [totalPart]: the part of the run that is done, 0 to 1.
 * - [leftSeconds]: the estimate of the time to the end of the run. Null when there is no estimate yet.
 *
 * A148 (the user, 2026-12-09, item 8: "the progress bars must move steadily; now they stop at 95 % for a long time"):
 * - The weights are the stage times of the full Misha run on the new code (E312).
 * - The stages that ended give a speed factor of this computer ([DetectState.Running.speedFactor]): a stage with no
 *   progress lines then expects its time on this computer, not on the reference PC.
 * - Between two progress lines, the bar moves on at the measured speed (a stage such as the ball stage reports each
 *   minute or so).
 * - A stage with no progress lines moves on the time, and after [KNEE] of its expected time the bar goes on more and
 *   more slowly to 100 %: it never stops at a fixed value.
 * - The sub-stages of the script (court2, netband, netmask: [SUB_STAGES]) continue the bar of their stage from where it
 *   was; before A148 they let the bar go back to the time part.
 *
 * 2026-12-28: a runner with its own stage times ([DetectState.Running.weights], the in-app runner) has no speed factor. The
 * measured speed of a stage gives the time left of that stage only; the later stages keep their plan. In 6 full runs on 2
 * PCs the time left was then within 4 min half way through the picture stage; with the speed for all stages, it was up to
 * 36 min wrong. The lab runner keeps the factor: its weights are the times of
 * another PC.
 *
 * Gap program (S2, 2026-12-30): the court stage has the best3 and drift steps after its windows ([SubStage.variable]). On
 * the Oksana run the bar stood for 16 min in the drift step. Now their lines move the bar in their own slots. These slots
 * have no expected time: when the camera does not move, the time left does not wait for them.
 *
 * A152: with the plan of the run ([DetectState.Running.plan], `detect.py --plan`), each step expects the time of the
 * plan: 0 for a step that is valid in the cache, the time of its last run on this computer for a step that runs again.
 * The weights stay for a run with no plan and for a step with no time in the plan.
 */
data class DetectProgress(val step: Int, val steps: Int, val stepPart: Double?, val totalPart: Double, val leftSeconds: Long?) {
    /**
     * A sub-stage of the script: it runs in [parent], and it takes about [share] of the time of [parent]. [variable]: the
     * main step of [parent] does it, and its work comes from the video, not from the speed of the computer (best3, drift:
     * 0 to 16 min). It has [share] of the bar of [parent], but no expected time ([timePart]); its own lines give its time.
     */
    data class SubStage(val parent: DetectStage, val share: Double, val variable: Boolean = false)

    companion object {
        /**
         * The run time of each stage for each second of video, on the PC with the RTX 3060 (E312: the full Misha run,
         * 4K 60 fps, 8758 s, on f84f0624, all stages serial). court has court2 in it; ball has netband in it. The
         * weights give the size of each stage in the total bar and the first time estimate.
         */
        private val WEIGHT = mapOf(
            DetectStage.MEDIA to 0.048,
            DetectStage.AUDIO to 0.005,
            DetectStage.IMAGE to 0.005,
            DetectStage.COURT to 0.229,
            DetectStage.BALL to 1.245,
            DetectStage.FLIGHTS to 0.038,
            DetectStage.POSE to 0.144,
            DetectStage.RALLIES to 0.001,
            DetectStage.WINNERS to 0.002,
            // A197 item 32: only the release runner has this stage, and it gives its own weight
            DetectStage.SERVE to 0.0,
            // B-83: the same for the deep search
            DetectStage.DEEP to 0.0,
        )

        /**
         * The sub-stages of the script, in run order, and the part of the time of their stage with no plan (E312: court2
         * 243 s of 2003 s). Each sub-stage has a slot in the bar of its stage after the own part and the sub-stages
         * before it ([slotStart], [subShare]).
         */
        val SUB_STAGES = linkedMapOf(
            // Gap program (S2, 2026-12-30): the best3 and drift steps of the court stage after its windows. They print
            // "@progress best3|drift <part>" each 30 s (S3, 03cb2d71), with no start line. On the Oksana run of
            // 2026-12-29 (the camera moved): windows 1012 s, best3 51 s, drift 951 s, court2 757 s. A fixed camera has no
            // or almost no drift lines: court2 then starts after the drift slot (the bar goes forward, never back).
            "best3" to SubStage(DetectStage.COURT, 0.02, variable = true),
            "drift" to SubStage(DetectStage.COURT, 0.15, variable = true),
            "court2" to SubStage(DetectStage.COURT, 0.12),
            // The iPhone runs: net masks 343 to 704 s, net band 17 to 26 s for 4362 s of video (ball weight 1.245)
            "netmask" to SubStage(DetectStage.BALL, 0.065),
            "netband" to SubStage(DetectStage.BALL, 0.004),
        )

        /** The part of the bar of [stage] for its own progress lines with no plan: the rest is for its sub-stages (court: 0.71). */
        fun ownShare(stage: DetectStage): Double = 1 - SUB_STAGES.values.filter { it.parent == stage }.sumOf { it.share }

        /** The seconds of the stage [name] of the script in the plan of [state], or null (no plan, or no time). */
        private fun planSeconds(state: DetectState.Running, name: String): Double? =
            state.plan?.stages?.firstOrNull { it.stage == name }?.seconds

        /**
         * A152: the part of the bar of its stage for the sub-stage [name]: with a plan, its plan seconds of the plan
         * seconds of the stage (the iPhone run of 2026-12-09: court2 195 s of 415 s, not 0.12); else the fixed share.
         */
        fun subShare(state: DetectState.Running, name: String): Double {
            val sub = SUB_STAGES[name] ?: return 0.0
            // A variable sub-stage has its fixed share when the main step runs, else none
            if (sub.variable) return if (mainRuns(state, sub.parent)) sub.share else 0.0
            val step = state.plan?.stepSeconds(sub.parent)?.takeIf { it > 0 }
            val own = planSeconds(state, name)
            if (step != null && own != null) return (own / step).coerceIn(0.0, 1.0)
            if (!mainSkipped(state, sub.parent)) return sub.share
            // No plan, and the main stage skipped: its sub-stages share the bar (the skipped ones count 0)
            val running = SUB_STAGES.filter { it.value.parent == sub.parent && !it.value.variable && it.key !in state.skipped }.values.sumOf { it.share }
            return if (name in state.skipped || running <= 0) 0.0 else sub.share / running
        }

        /** A152 fix: the main stage of [stage] printed "skip" in this run, and the run has no plan time for the stage. */
        private fun mainSkipped(state: DetectState.Running, stage: DetectStage) = stage.code in state.skipped

        /** The main step of [stage] runs: it did not print "skip", and the plan (if any) does not keep it from the cache. */
        private fun mainRuns(state: DetectState.Running, stage: DetectStage): Boolean =
            !mainSkipped(state, stage) &&
                (state.plan?.stages?.firstOrNull { it.stage == stage.code }?.let { it.state == PlanState.RERUN || it.state == PlanState.MISSING } ?: true)

        /**
         * The part of the expected time of [stage] at the part [p] of its bar. The slots of the variable sub-stages
         * ([SubStage.variable]) have no expected time; the other parts of the bar share the time in proportion. With no
         * variable slot the result is [p]. The measured speed of the own lines and the time left use it: thus a drift slot
         * that gets no lines (a fixed camera) does not make the time left longer.
         */
        fun timePart(state: DetectState.Running, stage: DetectStage, p: Double): Double {
            val slots = SUB_STAGES.filter { it.value.parent == stage && it.value.variable }.keys
                .map { slotStart(state, it) to subShare(state, it) }.filter { it.second > 0 }
            val total = slots.sumOf { it.second }
            if (slots.isEmpty() || total >= 1) return p
            val passed = slots.sumOf { (start, share) -> (p - start).coerceIn(0.0, share) }
            return ((p - passed) / (1 - total)).coerceIn(0.0, 1.0)
        }

        /**
         * A152 fix: with no plan, the size of [stage] in video seconds: its weight; a stage that printed "skip" counts 0,
         * except its sub-stages that did not skip (the resumed iPhone run: ball skip, then the net masks).
         */
        private fun noPlanWeight(state: DetectState.Running, stage: DetectStage): Double {
            if (!mainSkipped(state, stage)) return weight(state, stage)
            return weight(state, stage) * SUB_STAGES.filter { it.value.parent == stage && !it.value.variable && it.key !in state.skipped }.values.sumOf { it.share }
        }

        /** A152: the part of the bar of [stage] for its own progress lines (with the plan: its own plan seconds). */
        fun ownShare(state: DetectState.Running, stage: DetectStage): Double =
            (1 - SUB_STAGES.filterValues { it.parent == stage }.keys.sumOf { subShare(state, it) }).coerceIn(0.0, 1.0)

        /** A152: the part of the bar of its stage where the slot of the sub-stage [name] starts. */
        fun slotStart(state: DetectState.Running, name: String): Double {
            val parent = SUB_STAGES[name]?.parent ?: return 0.0
            val before = SUB_STAGES.filterValues { it.parent == parent }.keys.takeWhile { it != name }
            return (ownShare(state, parent) + before.sumOf { subShare(state, it) }).coerceIn(0.0, 1.0)
        }

        /** A152: the expected seconds of the sub-stage [name] before the speed factor, or null. */
        private fun subSeconds(state: DetectState.Running, name: String): Double? {
            val parent = SUB_STAGES[name]?.parent ?: return null
            return planSeconds(state, name)?.takeIf { it > 0 }
                ?: state.videoSeconds?.takeIf { it > 0 }?.let { weight(state, parent) * SUB_STAGES.getValue(name).share * it }
        }

        /** The stages of a run without the ball analysis ("Rallies only"). */
        private val FAST = listOf(DetectStage.MEDIA, DetectStage.AUDIO, DetectStage.IMAGE, DetectStage.RALLIES)

        /** A stage reports a usable speed after this part of it. */
        private const val MIN_MEASURED_PART = 0.03

        /** A stage with no progress lines moves in proportion to the time up to this part, then more and more slowly. */
        internal const val KNEE = 0.8

        /** The measured speed corrects the expected speed by this factor at most. */
        private const val MAX_SPEED_FACTOR = 8.0

        /** Between two progress lines the bar moves on by at most this part, or 1.5 times the mean step of the lines. */
        private const val MIN_AHEAD = 0.02

        fun stages(ballPass: Boolean): List<DetectStage> = if (ballPass) DetectStage.LAB else FAST

        /**
         * A197 item 32: the stages of the run [state]; a runner with a weight for [DetectStage.SERVE] has that stage last.
         * B-83: a run with a weight for [DetectStage.DEEP] (the setting is on) has the deep search after it.
         */
        fun stages(state: DetectState.Running): List<DetectStage> =
            state.outer.let { o -> o?.before.orEmpty() + ownStages(state) + o?.after.orEmpty() }

        /** The stages of this part of the run (all the run, but for a run of two parts: [DetectState.Running.outer]). */
        private fun ownStages(state: DetectState.Running): List<DetectStage> =
            stages(state.ballPass) + listOf(DetectStage.SERVE, DetectStage.DEEP).filter { !state.ballPass && state.weights?.containsKey(it) == true }

        fun weight(stage: DetectStage) = WEIGHT.getValue(stage)

        /** A197: the weight of [stage] for the runner of [state] ([DetectState.Running.weights]), else the lab weight. */
        fun weight(state: DetectState.Running, stage: DetectStage) = state.weights?.get(stage) ?: weight(stage)

        /**
         * A152: the expected seconds of [stage] in the run [state] before the speed factor: the time of the plan, else
         * [weight] times the video seconds; null when neither is known. [running]: the stage runs now, so a plan time of
         * 0 (the plan expected the cache) gives the weight time.
         */
        fun expectedSeconds(state: DetectState.Running, stage: DetectStage, running: Boolean = false): Double? {
            val video = state.videoSeconds?.takeIf { it > 0 }
            val planned = state.plan?.takeIf { it.stepState(stage) != null }?.stepSeconds(stage)
            val byWeight = video?.let { noPlanWeight(state, stage) * it }
            return when {
                planned == null -> byWeight
                running && planned <= 0.0 -> byWeight ?: planned
                else -> planned
            }
        }

        /**
         * The part of a stage from the time alone: [x] is the time so far divided by the expected time. Up to [KNEE]
         * the part is x; then it goes on to 1 more and more slowly (the same slope at the knee, so no visible bend):
         * 0.9 at x = 1, 0.97 at x = 2, 0.99 at x = 5.
         */
        fun timedPart(x: Double): Double {
            if (x <= KNEE) return x.coerceAtLeast(0.0)
            val rest = 1 - KNEE
            return 1 - rest / (1 + (x - KNEE) / rest)
        }

        fun of(state: DetectState.Running, nowMs: Long = System.currentTimeMillis()): DetectProgress {
            val own = ofPart(state, nowMs)
            val outer = state.outer ?: return own
            // Step 4 (auto-detect): a run of two parts. The total bar and the time left count both parts; the steps are those of both.
            val ownSeconds = expectedRunSeconds(state) ?: outer.ownSeconds ?: own.leftSeconds?.toDouble() ?: 0.0
            val all = (outer.beforeSeconds + ownSeconds + outer.afterSeconds).coerceAtLeast(1e-6)
            return DetectProgress(
                step = outer.before.size + own.step,
                steps = outer.before.size + own.steps + outer.after.size,
                stepPart = own.stepPart,
                totalPart = ((outer.beforeSeconds + own.totalPart * ownSeconds) / all).coerceIn(0.0, 1.0),
                leftSeconds = own.leftSeconds?.let { it + outer.afterSeconds.toLong() },
            )
        }

        /** The expected seconds of this part of the run [state] on this computer, or null when its stages do not give them. */
        private fun expectedRunSeconds(state: DetectState.Running): Double? {
            val seconds = ownStages(state).map { expectedSeconds(state, it) ?: return null }.sum()
            return seconds * (state.speedFactor ?: 1.0)
        }

        private fun ofPart(state: DetectState.Running, nowMs: Long): DetectProgress {
            val stages = ownStages(state)
            val stage = state.stage
            // A stage that is not in the list of this run (the script decides) counts as the nearest stage before it.
            val index = if (stage == null) -1 else stages.indexOfLast { it.ordinal <= stage.ordinal }
            val factor = state.speedFactor ?: 1.0
            // The size of each stage in seconds before the factor (A152: from the plan). With no known seconds, the
            // weights give the size of the stages in the bar, and only a measured speed gives a time.
            val known = stages.all { expectedSeconds(state, it) != null }
            val base = { s: DetectStage -> if (known) expectedSeconds(state, s, s == stage)!! else noPlanWeight(state, s) }
            if (index < 0) {
                val left = if (known) (stages.sumOf(base) * factor).toLong() else null
                return DetectProgress(1, stages.size, null, 0.0, left)
            }
            val current = stages[index]
            val own = base(current).coerceAtLeast(1e-6)
            val total = stages.sumOf(base).coerceAtLeast(1e-6)
            // B-84: the size of this stage for the times, when a self-test of this run measured the device
            val ownTime = state.deviceWeight?.let { w -> state.videoSeconds?.let { it * w } }?.takeIf { it > 0 } ?: own
            val done = stages.take(index).sumOf(base)
            val later = stages.drop(index + 1).sumOf(base)
            val elapsed = ((nowMs - state.stageStartedAtMs) / 1000.0).coerceAtLeast(0.0)
            val expected = if (known) factor else null       // the expected seconds for one second of base
            val reported = state.progress
            // The part of the stage that this run did (E119: a stopped run did the parts before progressAtStart).
            val doneNow = reported?.let { it - (state.progressAtStart ?: 0.0) }
            val subName = state.subStage?.takeIf { SUB_STAGES[it]?.parent == current }
            val sub = subName?.let { SUB_STAGES[it] }

            // The seconds for one second of base: the expected value, corrected by the measured speed of this stage.
            // A152: a sub-stage with lines measures its own speed (the iPhone run: the net masks at 2.3 times the plan time).
            val subElapsed = ((nowMs - state.subStartedAtMs) / 1000.0).coerceAtLeast(0.0)
            val subOwn = subName?.let { (subSeconds(state, it) ?: own * sub!!.share).coerceAtLeast(1e-6) }
            val subPart = if (subName != null && reported != null) {
                ((reported - slotStart(state, subName)) / subShare(state, subName).coerceAtLeast(1e-6)).coerceIn(0.0, 1.0)
            } else {
                null
            }
            // The time since the last line is in [elapsed], so the part that the bar moved on since then must be in the done
            // part too. Without it, the time left (with all later stages) grew until each line, and then it jumped back.
            val doneAhead = doneNow?.takeIf { sub == null && it >= MIN_MEASURED_PART }
                ?.let { it + ahead(state, it, nowMs, expected?.let { x -> ownTime * x }) }
            // The same part in the expected time of the stage: the variable slots after the own lines have none (timePart)
            val timeOf = { p: Double -> timePart(state, current, p) }
            val doneTime = doneAhead?.let { d -> (state.progressAtStart ?: 0.0).let { from -> timeOf(from + d) - timeOf(from) } }?.takeIf { it > 0 }
            val variable = sub?.variable == true
            val measured = when {
                sub == null -> doneTime?.let { elapsed / (ownTime * it) }
                else -> subPart?.takeIf { it >= MIN_MEASURED_PART && subElapsed > 0 }?.let { subElapsed / (subOwn!! * it) }
            }
            val speed = when {
                measured != null && expected != null -> measured.coerceIn(expected / MAX_SPEED_FACTOR, expected * MAX_SPEED_FACTOR)
                measured != null -> measured
                else -> expected
            }
            val stepPart = when {
                reported != null && sub == null -> maxOf(reported + ahead(state, doneNow!!, nowMs, expected?.let { ownTime * it }), state.floor)
                reported != null -> maxOf(reported, state.floor)
                sub != null && expected != null -> {
                    // A152: the slot of the sub-stage moves on its expected time (the plan time), never below the floor
                    maxOf(state.floor, slotStart(state, subName!!) + subShare(state, subName) * timedPart(subElapsed / (subOwn!! * expected)))
                }
                expected != null -> timedPart(elapsed / (own * expected))
                else -> null
            }?.coerceIn(0.0, 1.0)
            val left = speed?.let { measuredSpeed ->
                // A variable sub-stage: its speed tells nothing of the parts after it; they keep the expected speed
                val s = if (variable) expected ?: measuredSpeed else measuredSpeed
                val stepLeft = when {
                    measured != null && sub == null -> elapsed / doneTime!! * (1 - timeOf(stepPart!!))
                    variable -> {
                        // Its own rest at the pace of its lines (0 before it has a pace), less the time since the last
                        // line (so that it counts down between the lines, each 30 s), then the rest of the stage.
                        val lineS = state.progressAtMs?.let { (it - state.subStartedAtMs) / 1000.0 } ?: 0.0
                        val sinceS = state.progressAtMs?.let { ((nowMs - it) / 1000.0).coerceAtLeast(0.0) } ?: 0.0
                        val ownRest = subPart?.takeIf { it >= MIN_MEASURED_PART && lineS > 0 }
                            ?.let { (lineS / it * (1 - it) - sinceS).coerceAtLeast(0.0) } ?: 0.0
                        val slotEnd = slotStart(state, subName!!) + subShare(state, subName)
                        ownRest + ownTime * s * (1 - timeOf(maxOf(stepPart ?: 0.0, slotEnd)))
                    }
                    else -> ownTime * s * (1 - timeOf(stepPart ?: 0.0))
                }
                // the runner's own times are seconds of this computer; the other weights need the measured speed
                val laterSpeed = if (known && state.weights != null) 1.0 else s
                (stepLeft + later * laterSpeed).toLong().coerceAtLeast(0)
            }
            val donePart = ((done + own * (stepPart ?: 0.0)) / total).coerceIn(0.0, 1.0)
            val totalPart = state.totalFrom?.let { from ->
                from.shown + (1 - from.shown) * ((donePart - from.part) / (1 - from.part).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
            } ?: donePart
            return DetectProgress(index + 1, stages.size, stepPart, totalPart, left)
        }

        /**
         * The part that the stage did since its last progress line, at the speed of the lines so far. At most 1.5 mean
         * steps (or [MIN_AHEAD]), so that the bar never runs far ahead of the next line, and never to 100 %.
         */
        private fun ahead(state: DetectState.Running, doneNow: Double, nowMs: Long, stageSeconds: Double? = null): Double {
            val at = state.progressAtMs ?: return 0.0
            val reported = state.progress ?: return 0.0
            val since = ((nowMs - at) / 1000.0).coerceAtLeast(0.0)
            val room = (0.999 - reported).coerceAtLeast(0.0)
            val measuredS = (at - state.stageStartedAtMs) / 1000.0
            if (doneNow < MIN_MEASURED_PART || state.reports < 1 || measuredS <= 0) {
                // A152: no measured speed (a resumed stage): the rest of the stage moves on its expected time, more and
                // more slowly after it (timedPart), so the bar never stands until the next line.
                val rest = stageSeconds?.let { it * (1 - reported) }?.takeIf { it > 0 } ?: return 0.0
                return room * timedPart(since / rest)
            }
            // At the measured speed, up to the cap; A152: near the cap more and more slowly (timedPart), not a stop.
            val rate = doneNow / measuredS
            val cap = minOf(room, maxOf(MIN_AHEAD, 1.5 * doneNow / state.reports))
            return if (cap <= 0) 0.0 else cap * timedPart(rate * since / cap)
        }
    }
}
