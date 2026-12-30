package org.litvin.ui.tabs.points.detect

import com.fasterxml.jackson.module.kotlin.readValue
import org.litvin.JsonFileIO
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectPlan
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.ImportRecord
import org.litvin.autodetect.PlanStage
import org.litvin.autodetect.PlanState
import org.litvin.autodetect.ResultRunTime
import org.litvin.autodetect.ScriptLine
import java.io.File

/**
 * A147: the facts of an earlier detection run of a project, for step 0 of the wizard and for the summary of the failed
 * step (the user's wizard feedback (7), (9), 2026-12-09).
 *
 * The facts come from the files: `run.log`, `stage_times.json` and `settings.json` of the work folder of the run, and
 * the newest result file and the import records in the `autodetect` folder of the project.
 *
 * A152: the done steps are the steps that are valid in the cache for the code and the settings of now. The plan of
 * `detect.py --plan` ([withPlan]) gives them; it uses the same keys as the run. Without a plan, the done steps are the
 * steps that ended in the log of the last run. Rally detection and winners run in each run, so an unfinished run never
 * has them as done steps ("9 of 9" with "Not finished" was the bug of the user's app test).
 */
internal data class EarlierRun(
    /** The work folder of the run, or null when it is not there (for example a project with no single video file). */
    val work: File?,
    /** The newest result file of the project, or null. */
    val result: File?,
    /** True when the last run ended with a result. */
    val finished: Boolean,
    /** The error line of the last run, or null (no error, or a run that was stopped). */
    val error: String?,
    /** The stage that did not end in the last run (a failed or stopped run), or null. */
    val openStage: DetectStage?,
    /** The stages that are done (in the cache of the work folder), in run order. */
    val doneStages: List<DetectStage>,
    /** The run time of the done stages in seconds, or null when no stage time is known. */
    val runSeconds: Long?,
    /** The rallies of the result, or null when the run has no result. */
    val rallies: Int?,
    /** True when the result is partial (the run failed after the rally stage). */
    val partial: Boolean,
    /** True when the points of [result] were added to the project. */
    val imported: Boolean,
    /** The match range of the last run in ms (its settings file), or null for the full video. */
    val rangeMs: LongRange?,
    /** The first step that is not done (the run continues there), or null when all steps are done. */
    val nextStage: DetectStage? = DetectStage.LAB.firstOrNull { it !in doneStages },
    /** A152: the steps that run again although the last run did them, each with the reason code of its plan stage. */
    val runAgain: List<Pair<DetectStage, PlanStage>> = emptyList(),
    /** The script stage that started and did not end in the log (for example "netmask"), or null. */
    val openCode: String? = null,
    /** True when [doneStages] come from a plan of `detect.py --plan`. */
    val fromPlan: Boolean = false,
    /**
     * B-83: the choice "Look for missed points" of the run (its settings file), or null for a run of before (with no
     * key): such a run continues with the deep search.
     */
    val deepSearch: Boolean? = null,
) {
    /** True when the last run did not end with a result: it can continue from its cache. */
    val unfinished: Boolean get() = !finished

    /** B-83: the run had the deep search step (the step started in the log). */
    val hadDeep: Boolean get() = DetectStage.DEEP in doneStages || openStage == DetectStage.DEEP

    /**
     * B-83: the steps of this run show the deep search step: the run had it, or the run is not finished and "Continue the
     * run" runs it. The deep search has the model files of the serve step, so [serve] (the runner has the serve step) is
     * also the deep search of the runner.
     */
    fun showsDeep(serve: Boolean): Boolean = hadDeep || (serve && !finished && deepSearch != false)

    /** True when the last run failed with an error (not a stop). */
    val failed: Boolean get() = !finished && error != null

    /**
     * A152: these facts with the plan of `detect.py --plan`. The done steps are the valid steps (and, for a finished
     * run, rally detection and winners, which run in each run). The run time stays the time of the last run (manager,
     * 2026-12-10: the recorded times of all valid stages add up older runs; the iPhone run of 15 min showed 2 h 31 min).
     * "Runs again" has the steps that the run does again for another reason than "always".
     */
    fun withPlan(plan: DetectPlan): EarlierRun {
        val always = plan.stages.filter { it.reason == PlanStage.Reason.ALWAYS }.mapNotNull { it.step }.toSet()
        val valid = plan.validSteps
        val done = if (finished) DetectStage.entries.filter { it in valid || it in always } else valid
        val again = DetectStage.entries.filter { it !in always && plan.stepState(it) == PlanState.RERUN }.mapNotNull { step ->
            val run = plan.runStages(step)
            (run.firstOrNull { it.reason != PlanStage.Reason.FOLLOWS } ?: run.firstOrNull())?.let { step to it }
        }
        // S5 (12-10): the step of a stage is the "step" of its plan line, the same step as the progress of the run.
        val open = openCode?.let { code -> plan.stages.firstOrNull { it.stage == code }?.step } ?: openStage
        return copy(
            openStage = open,
            doneStages = done,
            nextStage = DetectStage.entries.firstOrNull { it !in done && plan.stepState(it) != PlanState.NONE },
            runAgain = again,
            fromPlan = true,
        )
    }

    companion object {
        /**
         * The stages of the script after the flights stage that the app shows in the flights step. The other sub-stages
         * (court2, netmask, netband) are in [DetectProgress.SUB_STAGES], so the summary names the same step as the
         * progress of the run (S5, 12-10: netmask is in "Ball detection", not in "Ball flights").
         */
        private val FLIGHT_STAGES = setOf("netevents", "wasbf")

        /** The step of the app that shows the stage [code] of the script, for a run with no plan. */
        fun stage(code: String): DetectStage? = DetectStage.of(code) ?: DetectProgress.SUB_STAGES[code]?.parent
            ?: DetectStage.FLIGHTS.takeIf { code in FLIGHT_STAGES }

        /** The steps that run in each run (the plan has them as "always"). */
        private val EACH_RUN = setOf(DetectStage.RALLIES, DetectStage.WINNERS)

        /**
         * The earlier run of the project in [projectDir], with the work folder [work] (null when the project has no
         * work folder). Null when there is no earlier run: no work folder with a log or a done stage, and no result
         * file in the project.
         */
        fun read(projectDir: File, work: File?): EarlierRun? {
            val folder = work?.takeIf { it.isDirectory }
            val log = folder?.let { File(it, "run.log") }?.takeIf { it.isFile }
            val times = folder?.let { readTimes(File(it, "stage_times.json")) } ?: emptyMap()
            val result = DetectImport.latestResult(projectDir)
            if (log == null && times.isEmpty() && result == null) return null
            val read = result?.let { file -> runCatching { DetectResult.read(file) }.getOrNull() }

            var error: String? = null
            var gotResult = false
            val started = LinkedHashSet<String>()
            val ended = LinkedHashSet<String>()
            val ran = LinkedHashSet<String>()
            log?.let { file ->
                runCatching {
                    file.forEachLine { line ->
                        val script = ScriptLine.parse(line) ?: return@forEachLine
                        when (script.kind) {
                            "@stage" -> {
                                val code = script.args.getOrNull(0) ?: return@forEachLine
                                when (script.args.getOrNull(1)) {
                                    "start" -> started += code
                                    "done" -> { ended += code; ran += code }
                                    "skip" -> ended += code
                                }
                            }
                            "@result" -> gotResult = true
                            "@error" -> error = DetectTexts.error(script.text)       // A134: the disk code gets its text
                        }
                    }
                }
            }
            // A work folder with no log (for example a lab run) is finished when it has its result file.
            val finished = when {
                log != null -> gotResult && error == null
                folder != null && File(folder, "result.json").isFile -> true
                else -> read != null
            }
            val openCode = if (finished) null else started.lastOrNull { it !in ended }
            val open = openCode?.let(::stage)
            // A152: the stage times can be of an older run (all stages), so a run with a log counts the stages that
            // ended in its log. A step of more stages is done when all its started stages ended.
            val doneCodes = if (log != null) ended.filter { stage(it) != null } else times.keys
            val done = DetectStage.entries.filter { s ->
                doneCodes.any { stage(it) == s } && s != open && started.none { stage(it) == s && it !in ended } &&
                    (finished || s !in EACH_RUN)
            }
            // S5 (12-10): with no plan, the run time is the time of the stages that ran in the last run ("done" in its
            // log), not the sum of all keys of stage_times.json, which has the times of older runs.
            val logSeconds = when {
                times.isNotEmpty() && log != null -> ran.sumOf { times[it] ?: 0.0 }
                times.isNotEmpty() -> times.values.sum()
                read != null -> read.stageSeconds.values.sum()
                else -> null
            }
            // Auto-detect (the user's Oksana run, 2026-12-30): the work folder is that of the Basic part. A finished
            // Advanced run has the time of the Basic part and of the lab script (ResultRunTime).
            val seconds = if (finished && read != null && ResultRunTime.advanced(read)) {
                ResultRunTime.advancedSeconds(projectDir, read) { logSeconds }
            } else {
                logSeconds
            }?.toLong()?.takeIf { it > 0 }
            return EarlierRun(
                work = folder,
                result = result,
                finished = finished,
                error = error,
                openStage = open,
                doneStages = done,
                runSeconds = seconds,
                rallies = read?.rallies?.size?.takeIf { finished },
                partial = read?.partial == true && finished,
                imported = result != null && imported(projectDir, result),
                rangeMs = folder?.let { readRange(File(it, "settings.json")) },
                openCode = openCode,
                deepSearch = folder?.let { readDeepSearch(File(it, "settings.json")) },
            )
        }

        /**
         * Step 0 of a project that cannot start a run (the author, 2026-12-27: another sport than tennis): [run], or an
         * empty run when the files of the run are gone, as a finished run. Thus step 0 offers no "Continue the run", and
         * goes to the review. A finished result that is not in the project keeps its "Add the points".
         */
        fun reviewOnly(run: EarlierRun?): EarlierRun {
            val base = run ?: EarlierRun(
                work = null, result = null, finished = true, error = null, openStage = null, doneStages = emptyList(),
                runSeconds = null, rallies = null, partial = false, imported = true, rangeMs = null,
            )
            return base.copy(
                finished = true, error = null, openStage = null, runAgain = emptyList(),
                runSeconds = base.runSeconds.takeIf { base.finished },
                imported = base.imported || base.result == null,
            )
        }

        private fun readTimes(file: File): Map<String, Double> = runCatching {
            if (!file.isFile) return emptyMap()
            DetectJson.mapper.readValue<Map<String, Any?>>(file)
                .mapNotNull { (k, v) -> (v as? Number)?.toDouble()?.let { k to it } }
                .toMap()
        }.getOrDefault(emptyMap())

        /** B-83: the "deepSearch" choice of a run settings file, or null (no file or no key). */
        private fun readDeepSearch(file: File): Boolean? = runCatching {
            if (!file.isFile) return null
            DetectJson.mapper.readValue<Map<String, Any?>>(file)["deepSearch"] as? Boolean
        }.getOrNull()

        private fun readRange(file: File): LongRange? = runCatching {
            if (!file.isFile) return null
            val range = DetectJson.mapper.readValue<Map<String, Any?>>(file)["range"] as? List<*> ?: return null
            val (a, b) = range.map { (it as Number).toDouble() }
            (a * 1000).toLong()..(b * 1000).toLong()
        }.getOrNull()

        /** True when an import record of the project names [result]. */
        /** True when the project has an import record of the result file [result]. */
        fun imported(projectDir: File, result: File): Boolean {
            val records = File(projectDir, DetectImport.FOLDER)
                .listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") } ?: return false
            return records.any { file ->
                runCatching { DetectJson.mapper.readValue(file, ImportRecord::class.java).resultFile == result.name }.getOrDefault(false)
            }
        }

        /**
         * Deletes the work folder [work] (the cache of the run) for "Erase the run results and start over". Only a folder directly in [workRoot]
         * is deleted. Returns false when the folder is not there after the call.
         */
        fun clearWork(workRoot: File, work: File): Boolean {
            val root = workRoot.canonicalFile
            val target = work.canonicalFile
            if (target.parentFile != root) return false
            target.deleteRecursively()
            return !target.exists()
        }
    }
}

/**
 * A147 (10): the open player question of a result, kept in the project, so that "Detect points" opens the same
 * question again after an app exit. [answers]: the look (or null) and the swap of each answer so far.
 */
internal data class PendingPlayers(val resultFile: String = "", val answers: List<PendingAnswer> = emptyList()) {
    data class PendingAnswer(val look: Int? = null, val swapped: Boolean = false)

    companion object {
        const val FILE_NAME = "players-pending.json"

        private fun file(projectDir: File) = File(File(projectDir, DetectImport.FOLDER), FILE_NAME)

        fun read(projectDir: File): PendingPlayers? = runCatching {
            val f = file(projectDir)
            if (!f.isFile) return null
            DetectJson.mapper.readValue(f, PendingPlayers::class.java)
        }.getOrNull()

        fun write(projectDir: File, pending: PendingPlayers) {
            runCatching {
                val f = file(projectDir).apply { parentFile.mkdirs() }
                JsonFileIO.writeAtomically(DetectJson.mapper, f.absolutePath, pending)
            }
        }

        fun clear(projectDir: File) {
            file(projectDir).delete()
        }
    }
}
