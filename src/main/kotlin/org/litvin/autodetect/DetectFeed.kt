package org.litvin.autodetect

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** A148: the speed factor needs ended stages with at least this reference time, and stays in 1/[MAX_FACTOR] to [MAX_FACTOR]. */
private const val MIN_FACTOR_REFERENCE_S = 60.0
private const val MAX_FACTOR = 10.0

/** A148: a sub-stage starts at most at this part of its stage, so that its bar can still move. */
private const val MAX_FLOOR = 0.995

/**
 * A194 (S2 and S5, 2026-12-12): the [DetectState] of a run, made from the events of a runner ([DetectEngine]). The lab
 * runner ([DetectRunner]) gives it the "@" lines of the script ([line]); the in-app Rough runner calls the events
 * ([stageStart], [progress], [stageDone], [warning], [finished], [failed]) directly. Thus the progress bar and the time
 * estimate ([DetectProgress]) are the same for both runners. The rules of the progress are those of A148 and A152 (the
 * bar never goes back; the sub-stages of a stage fill its bar; the speed factor of the ended stages).
 *
 * The listeners get each new state on the thread of the caller.
 */
class DetectFeed {
    private val logger = KotlinLogging.logger {}
    private val listeners = CopyOnWriteArrayList<(DetectState) -> Unit>()

    @Volatile
    var state: DetectState = DetectState.Idle
        private set

    /** Adds a listener. The result removes it. */
    fun listen(listener: (DetectState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    /** The clock of the progress (tests can set it). */
    var nowMs: () -> Long = System::currentTimeMillis

    /** The time of the stages that ended in this run, and their reference time (A148: [DetectState.Running.speedFactor]). */
    private val endedSeconds = HashMap<DetectStage, Double>()
    private val endedReference = HashMap<DetectStage, Double>()

    /**
     * A152: the start (time, part of the bar of the stage) of the part of the stage that is not in [endedSeconds] yet.
     * A sub-stage start closes the part before it; the end of the stage closes the rest. A resumed stage (E119) starts at
     * the part of its "@progress ... start" line.
     */
    private var segmentStartMs = 0L
    private var segmentStartPart = 0.0

    /** The start of a run: [running] is its first state (no stage yet). */
    fun begin(running: DetectState.Running) {
        endedSeconds.clear()
        endedReference.clear()
        segmentStartMs = running.stageStartedAtMs
        segmentStartPart = 0.0
        publish(running)
    }

    /**
     * B-83: the expected [seconds] of [stage] when the runner knows them better during the run (the deep search from
     * the real gaps): the weight of the stage becomes [seconds] / the video seconds of the run. No change with no
     * video seconds.
     */
    fun stageSeconds(stage: DetectStage, seconds: Double) {
        val running = state as? DetectState.Running ?: return
        val video = running.videoSeconds?.takeIf { it > 0 } ?: return
        val weights = running.weights ?: return
        publish(reweighed(running, running.copy(weights = weights + (stage to seconds / video))))
    }

    /**
     * [next] is [running] with other weights. A longer later stage makes the done part of the run smaller, so the total bar
     * would go back (2026-12-28: from 13 to 10 % when the real gaps were 1.5 times the plan). Then the bar goes on from the
     * part that it shows now ([DetectState.Running.totalFrom]).
     */
    private fun reweighed(running: DetectState.Running, next: DetectState.Running): DetectState.Running {
        val now = nowMs()
        val shown = DetectProgress.of(running, now).totalPart
        val plain = next.copy(totalFrom = null)
        val part = DetectProgress.of(plain, now).totalPart
        return if (part < shown) plain.copy(totalFrom = DetectState.TotalFrom(part, shown)) else plain
    }

    /**
     * B-84: the models of the stage [code] are open, and its work starts now. The first load on a GPU (the compile and the
     * self-test) took 31 s on a MacBook Air M1; with this time in the measured speed, the time left went from 8 to 59
     * min. So the clock of the stage speed starts again. The bar keeps its place, and it never goes back. No change when
     * the stage does not run, or when this run did a part of it already (the done part needs the time before too).
     */
    fun loaded(code: String) {
        val running = state as? DetectState.Running ?: return
        if (running.stage == null || DetectStage.of(code) != running.stage || running.subStage != null) return
        if ((running.progress ?: 0.0) > (running.progressAtStart ?: 0.0)) return
        val now = nowMs()
        val shown = DetectProgress.of(running, now).stepPart ?: 0.0
        segmentStartMs = now
        publish(running.copy(stageStartedAtMs = now, progressAtMs = running.progress?.let { now },
            floor = maxOf(running.floor, shown).coerceAtMost(MAX_FLOOR)))
    }

    /**
     * B-84: the [weights] of the stages after a self-test measured the device ([DetectState.Running.weights]). The stages
     * after the present one get them. The present stage and the stages before it keep their size in the bars (the bars
     * never go back). The time left of the present stage uses its new weight ([DetectState.Running.deviceWeight]) until its
     * own speed is measured. The same weights change nothing.
     */
    fun deviceWeights(weights: Map<DetectStage, Double>) {
        val running = state as? DetectState.Running ?: return
        val stage = running.stage ?: return
        val old = running.weights ?: return
        val next = old.mapValues { (s, w) -> if (s.ordinal > stage.ordinal) weights[s] ?: w else w }
        if (next == old) return
        publish(reweighed(running, running.copy(weights = next, deviceWeight = weights[stage].takeIf { stage in old })))
    }

    /**
     * The time of the ended stages divided by their reference time, or the present factor when they are too short. Null for
     * a runner with its own stage times ([DetectState.Running.weights], the in-app runner): they are for this computer, and
     * the speed of one stage does not tell the speed of the next one. 2026-12-28: the picture stage took 2.1 and 1.45 times
     * its plan on a second PC, and the later stages did not.
     */
    private fun speedFactor(running: DetectState.Running): Double? {
        if (running.weights != null) return null
        val reference = endedReference.values.sum()
        if (reference < MIN_FACTOR_REFERENCE_S) return running.speedFactor
        return (endedSeconds.values.sum() / reference).coerceIn(1 / MAX_FACTOR, MAX_FACTOR)
    }

    /** A new plan for the run (A152), while no stage has started yet. */
    fun plan(plan: DetectPlan) {
        (state as? DetectState.Running)?.takeIf { it.stage == null }?.let { publish(it.copy(plan = plan)) }
    }

    /** One line of the lab script: the "@stage" and "@progress" lines change the state; other lines do nothing. */
    fun line(text: String) {
        val script = ScriptLine.parse(text) ?: return
        val args = script.args
        when (script.kind) {
            "@stage" -> stageLine(args)
            // "@progress <stage> <part> start": the part that an earlier run did (E119)
            "@progress" -> progress(args.getOrNull(0).orEmpty(), args.getOrNull(1)?.toDoubleOrNull(), args.getOrNull(2) == "start")
        }
    }

    /** An "@stage <name> start|done|skip" line. */
    private fun stageLine(args: List<String>) {
        val name = args.getOrNull(0).orEmpty()
        when (args.getOrNull(1)) {
            "start" -> stageStart(name)
            "done" -> stageDone(name, args.getOrNull(2)?.toDoubleOrNull())
            "skip" -> stageSkip(name)
        }
    }

    /** A stage whose cache is valid: it does not run (A152 fix: a resumed run skips the main stages). */
    fun stageSkip(code: String) {
        (state as? DetectState.Running)?.takeIf { code !in it.skipped }?.let { publish(it.copy(skipped = it.skipped + code)) }
    }

    /**
     * The end of a stage after [seconds] s. The state does not change: the next stage start closes the time of this
     * stage (the speed factor). A runner calls it for its own record; the lab script prints it as "@stage <name> done".
     */
    @Suppress("UNUSED_PARAMETER")
    fun stageDone(code: String, seconds: Double?) {
    }

    /** A warning of the run for the user. The warnings of a run are in its result file; the state does not change. */
    fun warning(text: String) {
        logger.info { "Detection warning: $text" }
    }

    /** "@stage <name> start": a stage of the app, or a sub-stage of the stage that runs (A148). Other names: no change. */
    fun stageStart(name: String) {
        val running = state as? DetectState.Running ?: return
        val now = nowMs()
        DetectStage.of(name)?.let { stage ->
            if (stage != running.stage) {
                publish(nextStage(running, stage, now))
            } else {
                publish(running.copy(progress = null, stageStartedAtMs = now, progressAtStart = null, progressAtMs = null, reports = 0, subStage = null, floor = 0.0))
            }
            return
        }
        val parent = DetectProgress.SUB_STAGES[name]?.parent ?: return
        // A152: a sub-stage of a later stage moves the app to that stage (the iPhone run of 2026-12-09: "@stage ball
        // skip" after a cut, then netmask; before, the app stayed on the court step). A sub-stage of an earlier stage
        // (a side process) changes nothing.
        val base = when {
            parent == running.stage -> running
            running.stage == null || parent.ordinal > running.stage.ordinal -> nextStage(running, parent, now)
            else -> return
        }
        // The sub-stage continues the bar from the part that it shows now: the bar never goes back. The time of the part
        // before it goes into the speed factor (A152: the estimate keeps the measured speed of the own lines).
        val shown = if (base === running) DetectProgress.of(running, now).stepPart ?: 0.0 else 0.0
        val factor = if (base === running) closeSegment(running, now, DetectProgress.slotStart(running, name)) else base.speedFactor
        publish(base.copy(progress = null, progressAtMs = null, reports = 0, subStage = name, subStartedAtMs = now,
            floor = shown.coerceAtMost(MAX_FLOOR), speedFactor = factor))
    }

    /**
     * "@progress <name> <part> [start]": the part (0 to 1) of a stage of the app, or of a sub-stage of the stage that
     * runs. [start]: the part that an earlier run did (a resumed stage, E119).
     */
    fun progress(name: String, part: Double?, start: Boolean = false) {
        val running = state as? DetectState.Running ?: return
        val p = part?.coerceIn(0.0, 1.0) ?: return
        val now = nowMs()
        val stage = DetectStage.of(name)
        if (stage != null) {
            val base = if (stage != running.stage) nextStage(running, stage, now) else running
            // The bar never goes back: a line below the part that the bar shows now keeps that part as the floor.
            val shown = if (stage == running.stage && !start) DetectProgress.of(running, now).stepPart ?: 0.0 else 0.0
            // The own lines of a stage with sub-stages (court, ball) leave room for the sub-stages after them.
            val own = p * DetectProgress.ownShare(base, stage)
            if (start) {
                segmentStartMs = now
                segmentStartPart = own
            }
            publish(
                base.copy(
                    progress = own,
                    stageStartedAtMs = if (start) now else base.stageStartedAtMs,
                    progressAtStart = if (start) own else base.progressAtStart,
                    progressAtMs = now,
                    reports = if (start) 0 else base.reports + 1,
                    subStage = null,
                    floor = shown.coerceAtMost(MAX_FLOOR),
                ),
            )
            return
        }
        // A sub-stage: its part fills the rest of the bar of its stage after the floor. A sub-stage with no start line
        // (netmask) starts with its first progress line.
        if (running.subStage != name) {
            val next = DetectProgress.SUB_STAGES[name] ?: return
            // A line of a variable sub-stage (best3, drift: no start line) after a later sub-stage of the same stage
            // started: the bar stays in the later slot.
            val currentName = running.subStage
            val current = currentName?.let { DetectProgress.SUB_STAGES[it] }
            if (next.variable && currentName != null && current != null && current.parent == next.parent &&
                DetectProgress.slotStart(running, currentName) > DetectProgress.slotStart(running, name)
            ) {
                return
            }
            stageStart(name)
        }
        val sub = state as? DetectState.Running ?: return
        if (sub.subStage != name) return
        // A152: the part fills the slot of the sub-stage in the bar of its stage
        val value = DetectProgress.slotStart(sub, name) + DetectProgress.subShare(sub, name) * p
        // Before its first line the slot moves on the expected time; a slower sub-stage (court2 at 4 times its weight on
        // the Oksana run) then gives a first line below the shown part. The bar keeps the shown part as its floor (it never
        // goes back); the line keeps its own part, for the measured speed.
        val shown = DetectProgress.of(sub, now).stepPart ?: 0.0
        publish(sub.copy(progress = maxOf(sub.floor, value).coerceAtMost(1.0), progressAtMs = now, floor = maxOf(sub.floor, shown).coerceAtMost(MAX_FLOOR)))
    }

    /** The run ended; [resultFile] is the copy of its result in the project folder. */
    /** A197 item 29: the run reads file [number] of [count] now ("file 2 of 3"). No change when no run is active. */
    fun filePart(number: Int, count: Int) {
        val running = state as? DetectState.Running ?: return
        publish(running.copy(fileNumber = number, fileCount = count))
    }

    fun finished(projectDir: File, resultFile: File) = publish(DetectState.Finished(projectDir, resultFile))

    /** The run failed ([message]) or was stopped (null). [logFile]: the log of the run, or null. [videos]: its video files. */
    fun failed(projectDir: File, message: String?, logFile: File?, videos: List<File> = emptyList()) =
        publish(DetectState.Failed(projectDir, message, logFile, videos))

    /** No run (a finished or failed run is forgotten). */
    fun idle() = publish(DetectState.Idle)

    /** Adds the part of the stage of [running] from the segment start up to [part] to the speed factor; returns the factor. */
    private fun closeSegment(running: DetectState.Running, now: Long, part: Double): Double? {
        val stage = running.stage
        val reference = stage?.let { DetectProgress.expectedSeconds(running, it, running = true) }   // A152: the plan time
        val from = maxOf(segmentStartMs, running.stageStartedAtMs)
        // The share of the expected time of the stage; the time of a variable sub-stage (drift) does not tell the speed
        // of this computer, so it does not go into the factor.
        val share = stage?.let { s ->
            DetectProgress.timePart(running, s, part) - DetectProgress.timePart(running, s, maxOf(segmentStartPart, running.progressAtStart ?: 0.0))
        } ?: 0.0
        val variable = running.subStage?.let { DetectProgress.SUB_STAGES[it] }?.takeIf { it.parent == stage }?.variable == true
        if (stage != null && reference != null && reference > 0 && share > 0 && !variable) {
            endedSeconds.merge(stage, (now - from) / 1000.0, Double::plus)
            endedReference.merge(stage, reference * share, Double::plus)
        }
        segmentStartMs = now
        segmentStartPart = part
        return speedFactor(running)
    }

    /**
     * The state at the start of [stage]: the time of the stage that ended goes into the speed factor. The file of the
     * last stage goes (A197 item 29): the runner gives the file again with [filePart], and a stage over all files has none.
     */
    private fun nextStage(running: DetectState.Running, stage: DetectStage, now: Long): DetectState.Running {
        val factor = closeSegment(running, now, 1.0)
        segmentStartPart = 0.0
        return running.copy(stage = stage, progress = null, stageStartedAtMs = now, progressAtStart = null, progressAtMs = null,
            reports = 0, subStage = null, floor = 0.0, speedFactor = factor, deviceWeight = null, fileNumber = null, fileCount = null)
    }

    /** Sets the state (tests): [notify] false sets it with no call of the listeners. */
    internal fun set(next: DetectState, notify: Boolean) {
        if (notify) publish(next) else state = next
    }

    private fun publish(next: DetectState) {
        state = next
        listeners.forEach { listener -> runCatching { listener(next) }.onFailure { logger.warn(it) { "Detection listener failed" } } }
    }
}
