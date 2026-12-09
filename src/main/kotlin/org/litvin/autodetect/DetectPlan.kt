package org.litvin.autodetect

import com.fasterxml.jackson.module.kotlin.readValue
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A152: what a run of `detect.py` would do with the cache of a work folder. `detect.py --plan` writes it. It uses the
 * functions of the run (the stage keys, the ball tag and the cache rules), so "valid" here means the same as in the run.
 * The plan reads the work folder and writes nothing into it.
 *
 * The lines of `--plan` (one JSON object after the word, in run order):
 * ```
 * @plan {"stage": "court", "step": "court", "state": "rerun", "reason": "key", "after": null, "seconds": 220.1}
 * @plan-end {"videoSeconds": 5546, "range": [1184, 5546], "seconds": 1290.4}
 * ```
 */
enum class PlanState(val code: String) {
    /** The cache is good for this code and these settings: the run does not do the stage ("@stage ... skip"). */
    VALID("valid"),

    /** The outputs are there, but the run makes them again ([PlanStage.reason]). */
    RERUN("rerun"),

    /** An output is not there: the run makes it. */
    MISSING("missing"),

    /** The run does not do the stage (no ball pass, a court problem, or the net band is off). */
    NONE("none"),
    ;

    companion object {
        fun of(code: String): PlanState? = entries.firstOrNull { it.code == code }
    }
}

/**
 * One stage of the script in a [DetectPlan]. [stage] is the name of the script (also court2, netmask, netband,
 * netevents, wasbf); [step] is the step of the app that shows it. [reason]: see [Reason]. [after] is the stage before it
 * that runs again (reason [Reason.FOLLOWS]). [seconds] is the expected time of the stage in this run (0 for a valid
 * stage), or null when the work folder has no time of the stage.
 */
data class PlanStage(
    val stage: String,
    val step: DetectStage?,
    val state: PlanState,
    val reason: String,
    val after: String? = null,
    val seconds: Double? = null,
) {
    /** The reasons of the plan lines. */
    object Reason {
        /** Valid: the recorded key is the key of now, and the outputs are there. */
        const val CACHE = "cache"

        /** Valid: the ball file of the match range is cut from the valid ball file of the full video (seconds). */
        const val CUT = "cut"

        /** Missing: an output file is not there. */
        const val NO_FILE = "nofile"

        /** Rerun: the key changed (the code, a model or a setting of the stage). */
        const val KEY = "key"

        /** Rerun: the match range changed (the stages that use only the range). */
        const val RANGE = "range"

        /** Rerun: a stage before it ([PlanStage.after]) runs again, so its inputs change. */
        const val FOLLOWS = "follows"

        /** Rerun: the stage runs in each run (rallies, winners). */
        const val ALWAYS = "always"

        /** Rerun: the run has --force. */
        const val FORCE = "force"

        /** None: the settings have no ball pass. */
        const val NO_BALL = "noBall"

        /** None: the court model of the cache has a problem, so the ball stages do not run. */
        const val COURT_PROBLEM = "courtProblem"

        /** None: the net band is off in the settings. */
        const val NET_OFF = "netOff"
    }
}

/**
 * The plan of a run: [stages] in run order, [videoSeconds] of the video (null when the media stage is not in the cache),
 * [range] (start s, end s) of the run or null, and [seconds], the sum of the known stage times of this run.
 */
data class DetectPlan(
    val stages: List<PlanStage>,
    val videoSeconds: Double? = null,
    val range: List<Double>? = null,
    val seconds: Double? = null,
) {
    /** The state of the app step [step]: MISSING or RERUN if one of its stages has that state, NONE if all are NONE. */
    fun stepState(step: DetectStage): PlanState? {
        val own = stages.filter { it.step == step }
        if (own.isEmpty()) return null
        return when {
            own.any { it.state == PlanState.MISSING } -> PlanState.MISSING
            own.any { it.state == PlanState.RERUN } -> PlanState.RERUN
            own.all { it.state == PlanState.NONE } -> PlanState.NONE
            else -> PlanState.VALID
        }
    }

    /** The steps that are valid for this code and these settings (no stage of the step runs), in run order. */
    val validSteps: List<DetectStage> get() = DetectStage.entries.filter { stepState(it) == PlanState.VALID }

    /** The steps that the run does (again), in run order. */
    val runSteps: List<DetectStage>
        get() = DetectStage.entries.filter { stepState(it) == PlanState.RERUN || stepState(it) == PlanState.MISSING }

    /** The stages of [step] that run, with their reasons (for the "Runs again" line). */
    fun runStages(step: DetectStage): List<PlanStage> =
        stages.filter { it.step == step && (it.state == PlanState.RERUN || it.state == PlanState.MISSING) }

    /** The expected seconds of [step] in this run: 0 when valid or none, null when a stage that runs has no time. */
    fun stepSeconds(step: DetectStage): Double? {
        val run = runStages(step)
        if (run.any { it.seconds == null }) return null
        return run.sumOf { it.seconds ?: 0.0 } + stages.filter { it.step == step && it.state == PlanState.VALID }.sumOf { it.seconds ?: 0.0 }
    }

    companion object {
        private val log = KotlinLogging.logger {}

        /** The time limit of `detect.py --plan` (it reads the keys of the code files and runs ffprobe once). */
        const val LIMIT_MS = 60_000L

        /** The plan of the lines of `detect.py --plan`, or null when the lines have no complete plan. */
        fun parse(lines: List<String>): DetectPlan? {
            val stages = ArrayList<PlanStage>()
            var end: Map<String, Any?>? = null
            for (line in lines) {
                val script = ScriptLine.parse(line) ?: continue
                when (script.kind) {
                    "@plan" -> stages += stage(script.text) ?: return null
                    "@plan-end" -> end = runCatching { DetectJson.mapper.readValue<Map<String, Any?>>(script.text) }.getOrNull()
                    "@error" -> return null
                }
            }
            val e = end ?: return null
            return DetectPlan(
                stages = stages,
                videoSeconds = (e["videoSeconds"] as? Number)?.toDouble(),
                range = (e["range"] as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }?.takeIf { it.size == 2 },
                seconds = (e["seconds"] as? Number)?.toDouble(),
            )
        }

        private fun stage(json: String): PlanStage? = runCatching {
            val m = DetectJson.mapper.readValue<Map<String, Any?>>(json)
            PlanStage(
                stage = m["stage"] as String,
                step = (m["step"] as? String)?.let(DetectStage::of),
                state = PlanState.of(m["state"] as String) ?: return null,
                reason = m["reason"] as? String ?: "",
                after = m["after"] as? String,
                seconds = (m["seconds"] as? Number)?.toDouble(),
            )
        }.getOrNull()

        /**
         * Runs `detect.py --plan` for the video [video] and the work folder [work] with the settings of a run
         * ([DetectRunner.settingsJson]). The settings go to a temporary file, not into the work folder. Null when the
         * script fails or takes more than [limitMs]. Call it outside the event thread.
         */
        fun read(lab: DetectLab, video: File, work: File, settings: Map<String, Any>, limitMs: Long = LIMIT_MS): DetectPlan? {
            val file = File.createTempFile("detect-plan-", ".json")
            try {
                DetectJson.mapper.writeValue(file, settings)
                val command = listOf(
                    lab.python, "-u", lab.script, "--video", video.absolutePath, "--work", work.absolutePath,
                    "--settings", file.absolutePath, "--plan",
                )
                val builder = ProcessBuilder(command).directory(File(lab.script).parentFile).redirectErrorStream(true)
                builder.environment().putAll(lab.environment)
                val process = builder.start()
                val lines = ArrayList<String>()
                val reader = Thread {
                    runCatching { process.inputStream.bufferedReader().forEachLine { synchronized(lines) { lines += it } } }
                }.apply { isDaemon = true; start() }
                if (!process.waitFor(limitMs, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    log.warn { "detect.py --plan took more than $limitMs ms" }
                    return null
                }
                reader.join(2_000)
                val plan = synchronized(lines) { parse(lines.toList()) }
                if (plan == null) log.warn { "detect.py --plan gave no plan: ${synchronized(lines) { lines.takeLast(5) }}" }
                return plan
            } catch (e: Exception) {
                log.warn(e) { "detect.py --plan failed" }
                return null
            } finally {
                file.delete()
            }
        }
    }
}
