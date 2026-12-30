package org.litvin.autodetect

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Judges one point of an Advanced result again after the user moved a bound (the user, 2026-12-30: "the shots outside
 * the point should be not considered for the point and should not influence the outcome"). It runs the lab script
 * `one_clip.py` beside `detect.py`: the same rules as the winners stage, on the saved files of the work folder of the
 * run. The script reads no picture and writes no file. One call takes about 1.3 s.
 *
 * [judge] never blocks: the script runs on its own thread. When the user moves a bound of the same point again, the
 * older call stops, and only the answer of the newest request of each point comes ([isNewest]).
 */
class ClipJudge(
    private val lab: DetectLab,
    private val launch: (List<String>, File, Map<String, String>) -> Process = ::start,
    private val limitMs: Long = LIMIT_MS,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * The point, the result row and the new bounds. [padBeforeMs] and [padAfterMs]: the clip time that the import put
     * before and after the rally.
     */
    data class Request(
        val pointId: String,
        val work: File,
        val resultFile: File,
        val rally: Int,
        val startMs: Long,
        val endMs: Long,
        val padBeforeMs: Long,
        val padAfterMs: Long = 0L,
    )

    sealed interface Answer {
        val request: Request

        /** The new values of the row ([rally]: the values of a result row, see [merge]). */
        data class Judged(override val request: Request, val rally: DetectedRally, val seconds: Double?) : Answer

        /** No new values: the script is not there, it failed, or it took more than the time limit. */
        data class Failed(override val request: Request, val reason: String) : Answer
    }

    /** The script, or null when the lab has none. */
    val script: File? get() = File(File(lab.script).parentFile, SCRIPT).takeIf { it.isFile }

    private val newest = ConcurrentHashMap<String, Request>()
    private val running = ConcurrentHashMap<String, Process>()

    /** True when [request] is the newest request of its point: an older answer is of old bounds. */
    fun isNewest(request: Request): Boolean = newest[request.pointId] === request

    /**
     * Starts the judge of [request] on a new thread and returns at once. [onAnswer] gets the answer on that thread,
     * only when [request] is still the newest of its point. The caller checks [isNewest] again on its own thread.
     */
    fun judge(request: Request, onAnswer: (Answer) -> Unit) {
        newest[request.pointId] = request
        running.remove(request.pointId)?.destroyForcibly()
        thread(name = "clip-judge", isDaemon = true) {
            val answer = run(request)
            if (isNewest(request)) onAnswer(answer)
        }
    }

    /** Stops all calls (the review closes). No answer comes after this. */
    fun close() {
        newest.clear()
        running.values.forEach { it.destroyForcibly() }
        running.clear()
    }

    /** Runs the script for [request] and waits for its end. Call it from a background thread. */
    fun run(request: Request): Answer {
        val script = script ?: return Answer.Failed(request, "no $SCRIPT")
        val command = listOf(
            lab.python, "-u", script.absolutePath,
            "--work", request.work.absolutePath,
            "--result", request.resultFile.absolutePath,
            "--index", request.rally.toString(),
            "--start", seconds(request.startMs),
            "--end", seconds(request.endMs),
            "--pad-before", seconds(request.padBeforeMs),
            "--pad-after", seconds(request.padAfterMs),
        )
        var p: Process? = null
        return try {
            val proc = launch(command, script.parentFile, lab.environment)
            p = proc
            running[request.pointId] = proc
            // A newer request of the same point came during the start: this answer is not needed
            if (newest[request.pointId].let { it != null && it !== request }) proc.destroyForcibly()
            val lines = ArrayList<String>()
            val reader = thread(name = "clip-judge-out", isDaemon = true) {
                runCatching { proc.inputStream.bufferedReader().forEachLine { synchronized(lines) { lines += it } } }
            }
            if (!proc.waitFor(limitMs, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
                return Answer.Failed(request, "more than $limitMs ms")
            }
            reader.join(READER_WAIT_MS)
            val all = synchronized(lines) { lines.toList() }
            all.lastOrNull { it.startsWith(CLIP_PREFIX) }?.let { parse(it.removePrefix(CLIP_PREFIX)) }?.let { (rally, s) ->
                Answer.Judged(request, rally, s)
            } ?: Answer.Failed(request, all.lastOrNull { it.startsWith(ERROR_PREFIX) }?.removePrefix(ERROR_PREFIX) ?: "no answer")
        } catch (t: Exception) {
            logger.warn(t) { "One clip judge failed" }
            Answer.Failed(request, t.message ?: t.javaClass.simpleName)
        } finally {
            p?.let { running.remove(request.pointId, it) }
        }
    }

    companion object {
        /** The script, in the folder of `detect.py`. */
        const val SCRIPT = "one_clip.py"

        /** The time limit of one call. A call on a cold disk took 10 s; a normal call takes 1.3 s. */
        const val LIMIT_MS = 30_000L

        private const val READER_WAIT_MS = 2_000L
        private const val CLIP_PREFIX = "@clip "
        private const val ERROR_PREFIX = "@error "

        private fun start(command: List<String>, dir: File, environment: Map<String, String>): Process =
            ProcessBuilder(command).directory(dir).redirectErrorStream(true).apply { environment().putAll(environment) }.start()

        private fun seconds(ms: Long): String = String.format(java.util.Locale.ROOT, "%.3f", ms / 1000.0)

        /** The row values and the seconds of the JSON of an "@clip" line, or null when it does not parse. */
        fun parse(json: String): Pair<DetectedRally, Double?>? = runCatching {
            val rally = DetectJson.mapper.readValue(json, DetectedRally::class.java)
            val seconds = DetectJson.mapper.readTree(json).path("seconds").takeIf { it.isNumber }?.asDouble()
            rally to seconds
        }.getOrNull()

        /**
         * The detected row [old] with the new values of [judged]: the winner, its probability and level, the shots and
         * the shot chain. The server, the serve side, the near player and the other values stay as the result has them.
         */
        fun merge(old: DetectedRally, judged: DetectedRally): DetectedRally = old.copy(
            winner = judged.winner,
            pNearWins = judged.pNearWins,
            pBall = judged.pBall,
            confidence = judged.confidence,
            confidentLevel = judged.confidentLevel,
            confident = judged.confident,
            shots = judged.shots,
            lastShot = judged.lastShot,
            chain = judged.chain,
            serveSpeedKmh = judged.serveSpeedKmh ?: old.serveSpeedKmh,
        )
    }
}
