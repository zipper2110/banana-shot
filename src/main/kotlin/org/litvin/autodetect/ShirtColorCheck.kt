package org.litvin.autodetect

import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.Color
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A150 (gap-program.md decisions (4) and (14)): a short check of the shirt colors of the two players before the
 * detection run. It runs the lab script `shirt_colors.py` next to `detect.py`. The script reads some pictures of the
 * start of the match range and gives the torso color of the near and of the far player. Player 1 is the player at the
 * near end at the start of the match (the rule of the detection), so the near color is the color of player 1.
 *
 * The check stops after [limitMs] (about 1 min, decision (14)): then the players keep the default colors.
 */
class ShirtColorCheck(private val lab: DetectLab, private val limitMs: Long = LIMIT_MS) : ShirtColorSource {
    private val logger = KotlinLogging.logger {}

    @Volatile
    private var process: Process? = null

    @Volatile
    private var cancelled = false

    /** What the check gives. */
    sealed interface Outcome {
        /** The shirt colors of the near and of the far player, and their distance in the Lab colors of OpenCV. */
        data class Colors(val near: Color, val far: Color, val distance: Double) : Outcome

        /** The script did not find both players in enough pictures, or it failed. */
        data object NotFound : Outcome

        /** The check took more than the time limit. */
        data object TooSlow : Outcome

        /** The user left the step before the end of the check. */
        data object Cancelled : Outcome
    }

    /**
     * Runs the check for the match range [rangeMs] of [video] (null: the full video) and waits for its end. Call it
     * from a background thread.
     */
    override fun run(video: File, rangeMs: LongRange?): Outcome {
        val script = File(File(lab.script).parentFile, SCRIPT)
        if (!script.isFile) return Outcome.NotFound
        val command = buildList {
            add(lab.python)
            add("-u")
            add(script.absolutePath)
            add("--video")
            add(video.absolutePath)
            add("--budget")
            add((limitMs * BUDGET_PART / 1000).toString())
            if (rangeMs != null) {
                add("--start")
                add((rangeMs.first / 1000.0).toString())
                add("--end")
                add((rangeMs.last / 1000.0).toString())
            }
        }
        return try {
            val builder = ProcessBuilder(command).directory(script.parentFile).redirectErrorStream(true)
            builder.environment().putAll(lab.environment)
            val p = builder.start()
            process = p
            if (cancelled) p.destroyForcibly()
            val lines = ArrayList<String>()
            val reader = Thread({ p.inputStream.bufferedReader().forEachLine { synchronized(lines) { lines += it } } }, "shirt-colors-out")
                .apply { isDaemon = true; start() }
            val ended = p.waitFor(limitMs, TimeUnit.MILLISECONDS)
            if (!ended) {
                p.destroyForcibly()
                return if (cancelled) Outcome.Cancelled else Outcome.TooSlow
            }
            reader.join(READER_WAIT_MS)
            if (cancelled) return Outcome.Cancelled
            val last = synchronized(lines) { lines.lastOrNull { it.trimStart().startsWith("{") } }
            last?.let(::parse) ?: Outcome.NotFound
        } catch (t: Exception) {
            logger.warn(t) { "Shirt color check failed" }
            if (cancelled) Outcome.Cancelled else Outcome.NotFound
        } finally {
            process = null
        }
    }

    /** Stops a running check: [run] then gives [Outcome.Cancelled]. */
    override fun cancel() {
        cancelled = true
        process?.destroyForcibly()
    }

    companion object {
        /** The script, in the folder of `detect.py`. */
        const val SCRIPT = "shirt_colors.py"

        /** The time limit of the check (decision (14): "less than about 1 min"). */
        const val LIMIT_MS = 60_000L

        /** The part of the limit that the script reads pictures. The rest is for its start and its end. */
        private const val BUDGET_PART = 0.75

        private const val READER_WAIT_MS = 2_000L

        /**
         * Two shirts nearer than this (Lab distance of OpenCV, 0 to 255 for each axis) look alike: then the players keep
         * the default colors (decision (14)). A white and a light grey shirt are about 15 to 25 apart; the sample
         * PXL_20261021_1 (white and blue) gave 90.6.
         */
        const val ALIKE_DISTANCE = 30.0

        /** The [Outcome] of the JSON [line] of the script, or null when the line does not parse. */
        fun parse(line: String): Outcome? {
            val node = runCatching { DetectJson.mapper.readTree(line) }.getOrNull() ?: return null
            if (!node.path("ok").asBoolean(false)) return Outcome.NotFound
            fun color(key: String): Color? {
                val rgb = node.path(key)
                if (!rgb.isArray || rgb.size() != 3) return null
                val values = (0 until 3).map { rgb[it].asInt(-1) }
                if (values.any { it !in 0..255 }) return null
                return Color(values[0], values[1], values[2])
            }
            val near = color("near") ?: return Outcome.NotFound
            val far = color("far") ?: return Outcome.NotFound
            return Outcome.Colors(near, far, node.path("distance").asDouble(0.0))
        }

        /**
         * The default colors of player 1 and player 2 from [outcome]: the near and the far shirt, or null when the
         * players keep the default colors (no colors, or two shirts that look alike).
         */
        fun playerColors(outcome: Outcome): Pair<Color, Color>? {
            val colors = outcome as? Outcome.Colors ?: return null
            if (colors.distance < ALIKE_DISTANCE) return null
            return colors.near to colors.far
        }
    }
}

/** A source of the shirt colors of the players: [ShirtColorCheck], or a fake in the tests. */
interface ShirtColorSource {
    /** The shirt colors in the match range [rangeMs] of [video] (null: the full video). It blocks until the end. */
    fun run(video: File, rangeMs: LongRange?): ShirtColorCheck.Outcome

    /** Stops a running [run]. */
    fun cancel()
}
