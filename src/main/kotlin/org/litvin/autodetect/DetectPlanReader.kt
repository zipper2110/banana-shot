package org.litvin.autodetect

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.util.concurrent.TimeUnit

/** A197: the plan of a lab run from the lab script (`detect.py --plan`, Python). The plan data is [DetectPlan]. */
object DetectPlanReader {
    private val log = KotlinLogging.logger {}

    /** The time limit of `detect.py --plan` (it reads the keys of the code files and runs ffprobe once). */
    const val LIMIT_MS = 60_000L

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
            val plan = synchronized(lines) { DetectPlan.parse(lines.toList()) }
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
