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
 * A152: with the plan of the run ([DetectState.Running.plan], `detect.py --plan`), each step expects the time of the
 * plan: 0 for a step that is valid in the cache, the time of its last run on this computer for a step that runs again.
 * The weights stay for a run with no plan and for a step with no time in the plan.
 */
data class DetectProgress(val step: Int, val steps: Int, val stepPart: Double?, val totalPart: Double, val leftSeconds: Long?) {
    /** A sub-stage of the script: it runs in [parent], and it takes about [share] of the time of [parent]. */
    data class SubStage(val parent: DetectStage, val share: Double)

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
        )

        /** The sub-stages of the script and the part of the time of their stage (E312: court2 243 s of 2003 s). */
        val SUB_STAGES = mapOf(
            "court2" to SubStage(DetectStage.COURT, 0.12),
            "netband" to SubStage(DetectStage.BALL, 0.01),
            "netmask" to SubStage(DetectStage.BALL, 0.01),
        )

        /** The part of the bar of [stage] for its own progress lines: the rest is for its sub-stages (court: 0.88). */
        fun ownShare(stage: DetectStage): Double = 1 - SUB_STAGES.values.filter { it.parent == stage }.sumOf { it.share }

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

        fun stages(ballPass: Boolean): List<DetectStage> = if (ballPass) DetectStage.entries else FAST

        fun weight(stage: DetectStage) = WEIGHT.getValue(stage)

        /**
         * A152: the expected seconds of [stage] in the run [state] before the speed factor: the time of the plan, else
         * [weight] times the video seconds; null when neither is known. [running]: the stage runs now, so a plan time of
         * 0 (the plan expected the cache) gives the weight time.
         */
        fun expectedSeconds(state: DetectState.Running, stage: DetectStage, running: Boolean = false): Double? {
            val video = state.videoSeconds?.takeIf { it > 0 }
            val planned = state.plan?.takeIf { it.stepState(stage) != null }?.stepSeconds(stage)
            val byWeight = video?.let { weight(stage) * it }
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
            val stages = stages(state.ballPass)
            val stage = state.stage
            // A stage that is not in the list of this run (the script decides) counts as the nearest stage before it.
            val index = if (stage == null) -1 else stages.indexOfLast { it.ordinal <= stage.ordinal }
            val factor = state.speedFactor ?: 1.0
            // The size of each stage in seconds before the factor (A152: from the plan). With no known seconds, the
            // weights give the size of the stages in the bar, and only a measured speed gives a time.
            val known = stages.all { expectedSeconds(state, it) != null }
            val base = { s: DetectStage -> if (known) expectedSeconds(state, s, s == stage)!! else weight(s) }
            if (index < 0) {
                val left = if (known) (stages.sumOf(base) * factor).toLong() else null
                return DetectProgress(1, stages.size, null, 0.0, left)
            }
            val current = stages[index]
            val own = base(current).coerceAtLeast(1e-6)
            val total = stages.sumOf(base).coerceAtLeast(1e-6)
            val done = stages.take(index).sumOf(base)
            val later = stages.drop(index + 1).sumOf(base)
            val elapsed = ((nowMs - state.stageStartedAtMs) / 1000.0).coerceAtLeast(0.0)
            val expected = if (known) factor else null       // the expected seconds for one second of base
            val reported = state.progress
            // The part of the stage that this run did (E119: a stopped run did the parts before progressAtStart).
            val doneNow = reported?.let { it - (state.progressAtStart ?: 0.0) }
            val sub = state.subStage?.let { SUB_STAGES[it] }?.takeIf { it.parent == current }

            // The seconds for one second of base: the expected value, corrected by the measured speed of this stage.
            val measured = doneNow?.takeIf { it >= MIN_MEASURED_PART && sub == null }?.let { elapsed / (own * it) }
            val speed = when {
                measured != null && expected != null -> measured.coerceIn(expected / MAX_SPEED_FACTOR, expected * MAX_SPEED_FACTOR)
                measured != null -> measured
                else -> expected
            }
            val stepPart = when {
                reported != null && sub == null -> maxOf(reported + ahead(state, doneNow!!, nowMs), state.floor)
                reported != null -> reported
                sub != null && expected != null -> {
                    val subElapsed = ((nowMs - state.subStartedAtMs) / 1000.0).coerceAtLeast(0.0)
                    state.floor + (1 - state.floor) * timedPart(subElapsed / (own * expected * sub.share))
                }
                expected != null -> timedPart(elapsed / (own * expected))
                else -> null
            }?.coerceIn(0.0, 1.0)
            val left = speed?.let { s ->
                val stepLeft = if (measured != null) {
                    elapsed / doneNow!! * (1 - stepPart!!)
                } else {
                    own * s * (1 - (stepPart ?: 0.0))
                }
                (stepLeft + later * s).toLong().coerceAtLeast(0)
            }
            val totalPart = ((done + own * (stepPart ?: 0.0)) / total).coerceIn(0.0, 1.0)
            return DetectProgress(index + 1, stages.size, stepPart, totalPart, left)
        }

        /**
         * The part that the stage did since its last progress line, at the speed of the lines so far. At most 1.5 mean
         * steps (or [MIN_AHEAD]), so that the bar never runs far ahead of the next line, and never to 100 %.
         */
        private fun ahead(state: DetectState.Running, doneNow: Double, nowMs: Long): Double {
            val at = state.progressAtMs ?: return 0.0
            val reported = state.progress ?: return 0.0
            if (doneNow < MIN_MEASURED_PART || state.reports < 2) return 0.0
            val measuredS = (at - state.stageStartedAtMs) / 1000.0
            if (measuredS <= 0) return 0.0
            val rate = doneNow / measuredS
            val since = ((nowMs - at) / 1000.0).coerceAtLeast(0.0)
            val cap = maxOf(MIN_AHEAD, 1.5 * doneNow / state.reports)
            return minOf(rate * since, cap, (0.999 - reported).coerceAtLeast(0.0))
        }
    }
}
