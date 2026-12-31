package org.litvin.stats

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectLab
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Makes the facts file ([DetectionFacts]) of an Advanced result that has none, for example a result of a run before the
 * runner copied the facts (the manager, 2026-12-30). It runs the lab script `stats_facts.py` beside `detect.py` on the
 * saved files of the work folder of the run, as [org.litvin.autodetect.ClipJudge] runs `one_clip.py`. The script reads
 * no picture and takes about 3 s. It writes its file outside the project; only the finished file goes into the
 * autodetect folder of the project ([DetectionFacts.pathOf]). No other file of the project changes.
 */
class StatsFactsMaker(
    private val lab: DetectLab,
    private val launch: (List<String>, File, Map<String, String>) -> Process = ::start,
    private val limitMs: Long = LIMIT_MS,
) {
    private val logger = KotlinLogging.logger {}

    /** Why the project has no facts after [make]. */
    enum class Missing {
        /** The project has no import of a detection result. */
        NO_RESULT,

        /** The work folder of the run is not on this computer. */
        NO_WORK,

        /** The lab has no `stats_facts.py`. */
        NO_SCRIPT,

        /** The script failed, gave no file, or took more than the time limit. */
        FAILED,
    }

    sealed interface Outcome {
        data class Made(val file: File) : Outcome

        data class Failed(val missing: Missing, val detail: String) : Outcome
    }

    /** The script, or null when the lab has none. */
    val script: File? get() = File(File(lab.script).parentFile, SCRIPT).takeIf { it.isFile }

    /**
     * Starts [make] for [projectDir] on its own thread and returns at once. [onDone] gets the outcome on that thread.
     */
    fun makeLater(projectDir: File, onDone: (Outcome) -> Unit) {
        thread(name = "stats-facts", isDaemon = true) { onDone(make(projectDir)) }
    }

    /**
     * Makes the facts file of the newest import of [projectDir], when it is not there or comes from another result.
     * Call it from a background thread. Only an Advanced result has the ball files that the script needs.
     */
    fun make(projectDir: File): Outcome {
        val (record, result) = DetectImport.newestRun(projectDir) ?: return Outcome.Failed(Missing.NO_RESULT, "no import")
        val target = File(File(projectDir, DetectImport.FOLDER), DetectionFacts.nameOf(record.resultFile))
        // A file of another result (S2's stale check) is made again
        if (target.isFile && DetectionFacts.isCurrent(target, result)) return Outcome.Made(target)
        val work = result.work?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory }
            ?: return Outcome.Failed(Missing.NO_WORK, "no work folder: ${result.work}")
        val script = script ?: return Outcome.Failed(Missing.NO_SCRIPT, "no $SCRIPT")
        val resultFile = File(File(projectDir, DetectImport.FOLDER), record.resultFile)
        val out = File.createTempFile("facts-", ".json")
        try {
            out.delete()
            val command = listOf(
                // -B: no __pycache__ in the tools folder (S2's call details)
                lab.python, "-B", "-u", script.absolutePath,
                "--work", work.absolutePath,
                "--result", resultFile.absolutePath,
                "--out", out.absolutePath,
            )
            val proc = launch(command, script.parentFile, lab.environment)
            val lines = ArrayList<String>()
            val reader = thread(name = "stats-facts-out", isDaemon = true) {
                runCatching { proc.inputStream.bufferedReader().forEachLine { synchronized(lines) { lines += it } } }
            }
            if (!proc.waitFor(limitMs, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
                return Outcome.Failed(Missing.FAILED, "more than $limitMs ms")
            }
            reader.join(READER_WAIT_MS)
            val all = synchronized(lines) { lines.toList() }
            val error = all.lastOrNull { it.startsWith(ERROR_PREFIX) }?.removePrefix(ERROR_PREFIX)
            if (proc.exitValue() != 0 || error != null || !out.isFile || DetectionFacts.read(out) == null) {
                return Outcome.Failed(Missing.FAILED, error ?: "exit ${proc.exitValue()}, no facts file")
            }
            // A second call can have made the file meanwhile: keep that one
            if (target.isFile && DetectionFacts.isCurrent(target, result)) return Outcome.Made(target)
            val part = File(target.parentFile, target.name + ".part")
            Files.copy(out.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING)
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            logger.info { "Stats facts made: ${target.absolutePath}" }
            return Outcome.Made(target)
        } catch (t: Exception) {
            logger.warn(t) { "Stats facts not made for $projectDir" }
            return Outcome.Failed(Missing.FAILED, t.message ?: t.javaClass.simpleName)
        } finally {
            out.delete()
        }
    }

    companion object {
        /** The script, in the folder of `detect.py`. */
        const val SCRIPT = "stats_facts.py"

        /** The time limit of one call. A call on Oksana took 3 s. */
        const val LIMIT_MS = 60_000L

        private const val READER_WAIT_MS = 2_000L
        private const val ERROR_PREFIX = "@error "

        private fun start(command: List<String>, dir: File, environment: Map<String, String>): Process =
            ProcessBuilder(command).directory(dir).redirectErrorStream(true).apply { environment().putAll(environment) }.start()
    }
}
