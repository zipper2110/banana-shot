package org.litvin.autodetect

import java.io.File
import java.time.Duration
import java.time.LocalDateTime

/**
 * The run time of a result for the Detect tab (the Result page, step 0, the status line).
 *
 * An Advanced result (it has [DetectResult.rowsFrom]) has two parts: the Basic part made the Basic result that `rowsFrom`
 * names, and the lab script made this result. The run time of the full run is the sum of the two parts (the user's Oksana
 * run, 2026-12-30: the Result page showed 15 min, the Basic part only; the run took 2 h 58 min).
 *
 * If the Advanced run used a ready Basic result (an earlier run made it), only the lab script ran. The saved files tell
 * this: the Basic result was made more than [SAME_RUN_GAP_SECONDS] before the script started (the time of this result
 * minus its own run time). When the files do not tell it, the time is the sum of the two parts.
 *
 * An Advanced run that failed keeps a copy of the Basic result with [AdvancedRunner.ADVANCED_FAILED_WARNING]. The copy
 * does not tell the time of the failed script part, nor if the Basic part ran in the same run, so it has no run time.
 */
object ResultRunTime {
    /** The longest time in seconds from the end of the Basic part to the start of the lab script in one run. */
    const val SAME_RUN_GAP_SECONDS = 300.0

    /** True when [result] is of an Advanced run: the result of the lab script, or the kept Basic result of a failed run. */
    fun advanced(result: DetectResult): Boolean = result.rowsFrom != null || kept(result)

    /** True when [result] is the kept Basic result of an Advanced run that failed. */
    fun kept(result: DetectResult): Boolean = result.warnings.any { it.startsWith(AdvancedRunner.ADVANCED_FAILED_WARNING) }

    /**
     * The run time in seconds of the Advanced [result] of the project in [projectDir], or null when it is not known.
     * [basicFallback] gives the time of the Basic part when the Basic result file cannot be read (for example the log of
     * the Basic work folder). Do not call it for a Basic result ([advanced] is false).
     */
    fun advancedSeconds(projectDir: File, result: DetectResult, basicFallback: () -> Double? = { null }): Double? {
        if (kept(result)) return null
        val own = result.thisRunSeconds ?: result.stageSeconds.values.sum().takeIf { it > 0 } ?: return null
        val basic = basicResult(projectDir, result)
        if (basic != null && !sameRun(result, own, basic)) return own
        val basicSeconds = basic?.let { it.thisRunSeconds ?: it.stageSeconds.values.sum().takeIf { s -> s > 0 } } ?: basicFallback()
        return own + (basicSeconds ?: 0.0)
    }

    /** The run time in seconds of [result] of the project in [projectDir] (a Basic or an Advanced result), or null. */
    fun seconds(projectDir: File?, result: DetectResult): Double? = when {
        advanced(result) && projectDir != null -> advancedSeconds(projectDir, result)
        kept(result) -> null
        else -> (result.thisRunSeconds ?: result.stageSeconds.values.sum()).takeIf { it > 0 }
    }

    /** The Basic result that [result] names in `rowsFrom`, in the result folder of the project, or null. */
    private fun basicResult(projectDir: File, result: DetectResult): DetectResult? {
        val name = (result.rowsFrom?.get("file") as? String)?.let { File(it.replace('\\', '/')).name } ?: return null
        val file = File(File(projectDir, DetectImport.FOLDER), name).takeIf { it.isFile } ?: return null
        return runCatching { DetectResult.read(file) }.getOrNull()
    }

    /**
     * False when the saved times show that [basic] was made before the run of [result] (a ready Basic result). True when
     * the Basic part ended at most [SAME_RUN_GAP_SECONDS] before the script started, or when a time is not known.
     */
    private fun sameRun(result: DetectResult, own: Double, basic: DetectResult): Boolean {
        val end = parse(result.created) ?: return true
        val basicEnd = parse(basic.created) ?: return true
        val gap = Duration.between(basicEnd, end).toMillis() / 1000.0 - own
        return gap <= SAME_RUN_GAP_SECONDS
    }

    private fun parse(text: String?): LocalDateTime? = text?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
}
