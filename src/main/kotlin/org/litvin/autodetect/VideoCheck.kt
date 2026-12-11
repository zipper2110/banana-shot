package org.litvin.autodetect

import com.fasterxml.jackson.databind.JsonNode
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A169: one check of the video check of A168 (S5, contract version 1 in `side-session-notes/s5-a168-video-check-contract.md`
 * and docs/auto-analysis/video-check.md). [status] is the status of the level of the run; [statusByLevel] has the
 * status of each level when it changes with the level (a side view is bad for Medium and ok for Basic).
 */
data class VideoCheckItem(
    val id: String,
    val status: String,
    /** A number, a text (for "hdr" and "view"), or null when the check could not measure. */
    val value: Any?,
    val unit: String = "",
    val tipId: String? = null,
    /** The level keys for which the check counts in the score. */
    val levels: List<String> = emptyList(),
    val statusByLevel: Map<String, String> = emptyMap(),
) {
    /** The status of this check for the level [key]: "ok" for a level where the check does not count. */
    fun statusFor(key: String): String = statusByLevel[key] ?: if (levels.isEmpty() || key in levels) status else OK

    companion object {
        const val OK = "ok"
        const val WARN = "warn"
        const val BAD = "bad"
        const val UNSURE = "unsure"
    }
}

/** A169: the result of the video check: the score of each level and the checks. */
data class VideoCheckResult(
    /** The level key of the run that the check was for: "basic-rough", "basic-precise", "medium" or "advanced". */
    val key: String,
    val score: String,
    val scores: Map<String, String>,
    val checks: List<VideoCheckItem>,
    val seconds: Double? = null,
) {
    /** The score of the level [key]: "good", "so-so" or "poor", or null when the result has no score for it. */
    fun scoreFor(key: String): String? = scores[key] ?: score.takeIf { key == this.key }

    /** The found problems for the level [key]: the bad checks first, then the warnings, in the order of the checks. */
    fun problems(key: String): List<VideoCheckItem> =
        checks.filter { it.statusFor(key) == VideoCheckItem.BAD } + checks.filter { it.statusFor(key) == VideoCheckItem.WARN }

    /** The checks that could not tell for the level [key] (no lab evidence, or no time for them). */
    fun unsure(key: String): List<VideoCheckItem> =
        checks.filter { it.statusFor(key) == VideoCheckItem.UNSURE && (it.levels.isEmpty() || key in it.levels) }

    companion object {
        const val GOOD = "good"
        const val SO_SO = "so-so"
        const val POOR = "poor"

        /** The level keys from the best level to the simplest. */
        val KEYS = listOf("advanced", "medium", "basic-precise", "basic-rough")

        /** The level key of [settings], as the check script names it. */
        fun keyOf(settings: DetectSettings): String = when (settings.effectiveLevel) {
            DetectLevel.BASIC -> "basic-" + settings.effectiveMode.code
            else -> settings.effectiveLevel.code
        }

        /** The result in the JSON [node] of the script, or null when it has an error or no checks. */
        fun parse(node: JsonNode): VideoCheckResult? {
            if (node.path("kind").asText() != "bananashot-video-check") return null
            if (node.hasNonNull("error")) return null
            val level = node.path("level").asText()
            val key = if (level == DetectLevel.BASIC.code) "basic-" + node.path("mode").asText(DetectMode.ROUGH.code) else level
            fun texts(n: JsonNode): Map<String, String> = n.fields().asSequence().associate { it.key to it.value.asText() }
            val checks = node.path("checks").mapNotNull { c ->
                val id = c.path("id").asText().ifEmpty { return@mapNotNull null }
                val v = c.path("value")
                VideoCheckItem(
                    id = id,
                    status = c.path("status").asText(VideoCheckItem.UNSURE),
                    value = when {
                        v.isNumber -> v.asDouble()
                        v.isTextual -> v.asText()
                        else -> null
                    },
                    unit = c.path("unit").asText(""),
                    tipId = c.path("tipId").takeIf { it.isTextual }?.asText(),
                    levels = c.path("levels").map { it.asText() },
                    statusByLevel = texts(c.path("statusByLevel")),
                )
            }
            return VideoCheckResult(
                key = key,
                score = node.path("score").asText(POOR),
                scores = texts(node.path("scores")),
                checks = checks,
                seconds = node.path("seconds").takeIf { it.isNumber }?.asDouble(),
            )
        }
    }
}

/** What a video check gives. */
sealed interface VideoCheckOutcome {
    data class Done(val result: VideoCheckResult) : VideoCheckOutcome

    /** The check failed or the video could not be read: [message] tells why, when it is known. */
    data class Failed(val message: String?) : VideoCheckOutcome

    /** The app has no check script. */
    data object Unavailable : VideoCheckOutcome

    /** The check took more than its time limit. */
    data object TooSlow : VideoCheckOutcome

    /** The user left the step or started the detection before the end of the check. */
    data object Cancelled : VideoCheckOutcome
}

/** A169: the video check before a run. Tests give a fake. */
interface VideoCheckSource {
    /**
     * Checks [video] for [settings] and waits for the end. [progress] gets the done and the total parts of the check.
     * Call it from a background thread.
     */
    fun run(video: File, settings: DetectSettings, progress: (Int, Int) -> Unit): VideoCheckOutcome

    /** Stops a running check: [run] then gives [VideoCheckOutcome.Cancelled]. */
    fun cancel()
}

/**
 * A169: runs the lab script `video_check.py` (A168, S5) next to `detect.py`. The script reads only samples of the video
 * and writes only its out file, here a temporary file.
 */
class VideoCheck(private val lab: DetectLab, private val limitMs: Long = LIMIT_MS) : VideoCheckSource {
    private val logger = KotlinLogging.logger {}

    @Volatile
    private var process: Process? = null

    @Volatile
    private var cancelled = false

    override fun run(video: File, settings: DetectSettings, progress: (Int, Int) -> Unit): VideoCheckOutcome {
        cancelled = false
        val script = File(File(lab.script).parentFile, SCRIPT)
        if (lab.python.isEmpty() || !script.isFile) return VideoCheckOutcome.Unavailable
        val out = File.createTempFile("bananashot-video-check", ".json")
        val command = buildList {
            add(lab.python)
            add("-u")
            add(script.absolutePath)
            add("--video")
            add(video.absolutePath)
            add("--level")
            add(settings.effectiveLevel.code)
            if (settings.effectiveLevel == DetectLevel.BASIC) {
                add("--mode")
                add(settings.effectiveMode.code)
            }
            add("--out")
            add(out.absolutePath)
        }
        return try {
            val builder = ProcessBuilder(command).directory(script.parentFile).redirectErrorStream(true)
            builder.environment().putAll(lab.environment)
            val p = builder.start()
            process = p
            if (cancelled) p.destroyForcibly()
            val lines = ArrayList<String>()
            val reader = Thread({
                p.inputStream.bufferedReader().forEachLine { line ->
                    progressOf(line)?.let { (done, of) -> progress(done, of) }
                    synchronized(lines) { lines += line; if (lines.size > KEPT_LINES) lines.removeAt(0) }
                }
            }, "video-check-out").apply { isDaemon = true; start() }
            val ended = p.waitFor(limitMs, TimeUnit.MILLISECONDS)
            if (!ended) {
                p.destroyForcibly()
                return if (cancelled) VideoCheckOutcome.Cancelled else VideoCheckOutcome.TooSlow
            }
            reader.join(READER_WAIT_MS)
            if (cancelled) return VideoCheckOutcome.Cancelled
            val node = runCatching { DetectJson.mapper.readTree(out) }.getOrNull()
            val result = node?.let(VideoCheckResult::parse)
            when {
                result != null -> VideoCheckOutcome.Done(result)
                node?.hasNonNull("error") == true -> VideoCheckOutcome.Failed(node.path("error").asText())
                else -> VideoCheckOutcome.Failed(synchronized(lines) { lines.lastOrNull { it.isNotBlank() } })
            }
        } catch (t: Exception) {
            logger.warn(t) { "Video check failed" }
            if (cancelled) VideoCheckOutcome.Cancelled else VideoCheckOutcome.Failed(t.message)
        } finally {
            process = null
            out.delete()
        }
    }

    override fun cancel() {
        cancelled = true
        process?.destroyForcibly()
    }

    companion object {
        /** The script, in the folder of `detect.py`. */
        const val SCRIPT = "video_check.py"

        /** The time limit of the check. The contract says about 1 min on a 1-hour video on the lab PC. */
        const val LIMIT_MS = 5 * 60_000L

        private const val READER_WAIT_MS = 2_000L
        private const val KEPT_LINES = 50

        /** The done and the total parts of a progress line `@check {"step": "fps", "done": 3, "of": 12}`, or null. */
        fun progressOf(line: String): Pair<Int, Int>? {
            val text = line.trim()
            if (!text.startsWith("@check ")) return null
            val node = runCatching { DetectJson.mapper.readTree(text.removePrefix("@check ")) }.getOrNull() ?: return null
            val of = node.path("of").asInt(0)
            if (of <= 0) return null
            return node.path("done").asInt(0).coerceIn(0, of) to of
        }
    }
}
