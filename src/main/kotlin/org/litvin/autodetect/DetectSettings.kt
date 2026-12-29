package org.litvin.autodetect

import org.litvin.JsonFileIO
import java.io.File

/**
 * The settings of a detection run and of the import of its result.
 *
 * A149 (the user, 2026-12-09, gap-program.md "M2 UX, the user's wizard feedback" (5)): the wizard sets only
 * [ballPass], [padBeforeMs] and [padAfterMs]. The run uses the fixed values [RUN_THRESHOLD] and [RUN_SHORT_POINTS],
 * the import the fixed winner limit [MIN_WINNER_PERCENT], and the basic (simple) scoring mode has no serve fault clips.
 * A settings file of before can have the keys "threshold", "shortPoints", "minWinnerPercent", "basicFaults",
 * "trimOnly" and "addFaults": the load ignores them.
 *
 * - [level] (A159, the user, 2026-12-10): what the run detects ([DetectLevel]). Null in a settings file of before:
 *   then [ballPass] gives the level ([effectiveLevel]).
 * - [mode] (the user, 2026-12-10, gap-program.md "Basic has 2 modes", "Mode names"): how the rallies are found
 *   ([DetectMode]). Only Basic has a choice; Medium and Advanced are always [DetectMode.PRECISE] ([effectiveMode]).
 * - [ballPass]: false skips the ball stage, the slow one. Then the result has only the boundaries of the rallies.
 *   [normalized] sets it from the mode: only [DetectMode.ROUGH] has no ball stage.
 * - [padBeforeMs], [padAfterMs]: the time that the import adds before the start and after the end of a detected
 *   rally. The rally model learned the boundaries from marked projects, so 0 gives clips like those marks.
 * - [addWinners]: the import gives a point the detected winner.
 * - [advancedFaults]: the import adds a serve fault clip for a first-serve fault candidate in the advanced scoring
 *   mode (A84, the user, 2026-12-08). On by default; the wizard has no switch (A149).
 * - [format] (A197 item 32): [FORMAT_SINGLES], [FORMAT_DOUBLES], or null (not known: the runner uses singles). The
 *   release wizard sets it only from the choice of the user on the players step ([MatchFormatChoice]; the user,
 *   2026-12-14: not from the names). The Rough runner finds the server and the serve side with it.
 * - [court] (A197 item 32): the 4 corners of the service boxes in the picture (where the service lines meet the singles
 *   side lines; always in the picture, also with a low doubles camera), [x, y] in pixels of the picture scaled to
 *   1920 px wide: near left, near right, far right, far left. Optional: the Rough runner finds the court in the
 *   video by itself (E472); a given court is only its start court. The app gives none.
 * - [deepSearch] (B-83, the user, 2026-12-22): the run looks for missed points between the rows (the deep search
 *   stage, "Look for missed points" in "More options"). It finds about 1 more point in 100, but it almost doubles the
 *   run time with no GPU. A file without the key (of before) reads [NEW_USER_DEEP_SEARCH].
 * - [detectGpu] (B-85, the user, 2026-12-22): the detection may use the GPU ("Use the GPU" in "More options"). The app
 *   gives it to [org.litvin.autodetect.rough.OrtSelector.allowGpu], which reads it at each model open, so a change works
 *   at the next run. A file without the key reads [NEW_USER_DETECT_GPU].
 */
data class DetectSettings(
    val ballPass: Boolean = true,
    val padBeforeMs: Int = 0,
    val padAfterMs: Int = 0,
    val addWinners: Boolean = true,
    val advancedFaults: Boolean = true,
    val level: DetectLevel? = null,
    val mode: DetectMode? = null,
    val format: String? = null,
    val court: List<List<Double>>? = null,
    val deepSearch: Boolean = NEW_USER_DEEP_SEARCH,
    val detectGpu: Boolean = NEW_USER_DETECT_GPU,
) {
    /** The level of the run: [level], or for a settings file of before the level of [ballPass]. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val effectiveLevel: DetectLevel get() = level ?: if (ballPass) DetectLevel.MEDIUM else DetectLevel.BASIC

    /** The mode of the run: [DetectMode.PRECISE] above Basic; for Basic [mode], with [DetectMode.ROUGH] as the default. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val effectiveMode: DetectMode get() = if (effectiveLevel != DetectLevel.BASIC) DetectMode.PRECISE else mode ?: DetectMode.ROUGH

    /** The run has the ball stages: all modes but [DetectMode.ROUGH]. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val effectiveBallPass: Boolean get() = effectiveMode == DetectMode.PRECISE

    /** The values inside their limits, with the level, the mode and the ball pass of that mode. */
    fun normalized(): DetectSettings = copy(
        padBeforeMs = padBeforeMs.coerceIn(-MAX_PAD_MS, MAX_PAD_MS),
        padAfterMs = padAfterMs.coerceIn(-MAX_PAD_MS, MAX_PAD_MS),
        level = effectiveLevel,
        mode = effectiveMode,
        ballPass = effectiveBallPass,
    )

    companion object {
        const val FILE_NAME = "autodetect-settings.json"

        const val FORMAT_SINGLES = "singles"
        const val FORMAT_DOUBLES = "doubles"

        /**
         * A149: the value of "threshold" in the result.json "settings" of a run. The value is only a record: the app does
         * not read it. Only the lab detect.py reads "threshold" (its RUN_DEFAULTS, also 0.5). The app Rough rows start at
         * [org.litvin.autodetect.rough.RoughRows.HI] (0.35), and they have their own limits. There is no "fewer rallies"
         * choice.
         */
        const val RUN_THRESHOLD = 0.5

        /**
         * The separate short-point step of detect.py (short points from the serve events of the ball): off for each
         * run (the user, 2026-12-09, gap-program.md "Short points step"). The rally detector finds the same marked
         * points without it (lab LOMO set: recall 98.2 % with and without the step), and the step adds only false
         * clips (22 more short rows on 4 matches, no more marked points; journal E299, E330).
         */
        const val RUN_SHORT_POINTS = false

        /**
         * A149: the import sets each decided winner. On the lab matches (bench a418b87b) a higher limit removes more
         * right winners than wrong ones (60 %: 2.8 % fewer winners for 0.7 fewer wrong winners in 100 points), and the
         * review window marks a winner under 70 % with "check first".
         */
        const val MIN_WINNER_PERCENT = 50

        /** The longest clip time before and after a rally: the drop-downs of the wizard go to 6 s (A147, A149). */
        const val MAX_PAD_MS = 6_000

        /**
         * The clip times of a user with no saved settings (the user, 2026-12-22): 0.5 s before and 0 s after the rally.
         * Only the wizard uses them ([DetectPrefs.loadSettings]). The defaults of the class stay 0, so a file without
         * the keys (an old run, result or import record) still reads 0.
         */
        const val NEW_USER_PAD_BEFORE_MS = 500
        const val NEW_USER_PAD_AFTER_MS = 0

        /**
         * B-83 (the user, 2026-12-22): "Look for missed points" of a new user and of a file of before: on, for everyone,
         * also with no usable GPU ("On for everyone"). It is also the recommended value that the wizard shows.
         */
        const val NEW_USER_DEEP_SEARCH = true

        /** B-85 (the user, 2026-12-22): "Use the GPU" of a new user and of a file of before: on. Also the recommended value. */
        const val NEW_USER_DETECT_GPU = true

        /** The settings that the user used last, or the defaults. */
        fun load(appDataRoot: File): DetectSettings = loadSaved(appDataRoot) ?: DetectSettings()

        /** The settings that the user used last, or null when there is no settings file or it cannot be read. */
        fun loadSaved(appDataRoot: File): DetectSettings? {
            val file = File(appDataRoot, FILE_NAME)
            if (!file.isFile) return null
            return runCatching { DetectJson.mapper.readValue(file, DetectSettings::class.java).normalized() }.getOrNull()
        }

        fun save(appDataRoot: File, settings: DetectSettings) {
            // A197 item 32: the format and the court are of one project, so the file of the app does not keep them
            JsonFileIO.writeAtomically(DetectJson.mapper, File(appDataRoot, FILE_NAME).absolutePath, settings.normalized().copy(format = null, court = null))
        }
    }
}

/**
 * What a detection run detects (A159; the user, 2026-12-10, gap-program.md "Detection levels" and "Levels detail").
 * [code] is the value of the setting "level" of detect.py, so result.json keeps it.
 * - [BASIC]: the rallies only. No ball stage (the rally model "base"): about 2 to 4 % of the time of [MEDIUM], with
 *   more false clips (journal E326).
 * - [MEDIUM]: the rallies and the winners (the full run).
 * - [ADVANCED]: [MEDIUM] and the shots of each rally with their speeds (the shot panel of the review window). The same
 *   run as [MEDIUM] for now; the shot kinds and the winner kind come later.
 */
/**
 * How a run finds the rallies (the user, 2026-12-10, gap-program.md "Basic has 2 modes", "Mode names"). The names say
 * the outcome, not the speed.
 * - [ROUGH]: the base rally model on sound and pictures, with no ball stages. Fast, but some extra clips to delete
 *   and a few missed points. Only for Basic, and its default.
 * - [PRECISE]: the rally model with the ball track. Fewer extra clips and missed points; about as long as Medium.
 *   Medium and Advanced need it for the winners and the shots.
 */
enum class DetectMode(val code: String) {
    ROUGH("rough"),
    PRECISE("precise"),
}

enum class DetectLevel(val code: String) {
    BASIC("basic"),
    MEDIUM("medium"),
    ADVANCED("advanced"),
    ;

    companion object {
        fun of(code: String?): DetectLevel? = entries.firstOrNull { it.code == code }

        /**
         * The level of a result from its settings. A result of before has no level: "ballPass" = false gives [BASIC];
         * "chain" = true (the shot chain ran: the full run, whose shots the review showed before A159) gives [ADVANCED];
         * else [MEDIUM].
         */
        fun ofResult(settings: Map<String, Any?>): DetectLevel =
            of(settings["level"] as? String)
                ?: if (settings["ballPass"] == false) BASIC else if (settings["chain"] == true) ADVANCED else MEDIUM
    }
}
