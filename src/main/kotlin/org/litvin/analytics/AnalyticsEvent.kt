package org.litvin.analytics

import java.util.Locale

/**
 * The facts that features record. Features never see counter keys: [EnabledAnalytics] changes each event into counter
 * changes (`docs/analytics/design.md`, "Counters"). Feature packages can import only [Analytics] and this class with
 * its nested types.
 */
sealed class AnalyticsEvent {
    /**
     * The current tab changed. [byUser] is true only for a click on a sidebar button. A null [tab] is a tab that is
     * not counted (the Test tab).
     */
    data class TabShown(val tab: Tab?, val byUser: Boolean) : AnalyticsEvent()

    /** The main window became the active window, or stopped being it. `active_s` counts only while it is active. */
    data class WindowActive(val active: Boolean) : AnalyticsEvent()

    data object UncaughtError : AnalyticsEvent()
    data object HelpOpened : AnalyticsEvent()
    data object ProjectCreated : AnalyticsEvent()
    data object ProjectOpened : AnalyticsEvent()
    data object VideoOpenFailed : AnalyticsEvent()
    data object PointAdded : AnalyticsEvent()
    data object PointDeleted : AnalyticsEvent()
    data object PointFavorited : AnalyticsEvent()
    data object CommentAdded : AnalyticsEvent()
    data object ScoreRecorded : AnalyticsEvent()
    data object ColorChanged : AnalyticsEvent()
    data object CropRotateChanged : AnalyticsEvent()

    /**
     * The current settings of the app. The app records them at the start and after each change. They are session
     * attributes (`docs/analytics/design.md`, "Attributes"): the summary has the values at the time of the send.
     * [language] is the language of the app interface, not the language of the operating system.
     */
    data class Settings(val theme: Theme, val accent: Accent, val language: Language) : AnalyticsEvent()

    /** The user works with a project of [sport]: a project was created or opened, or the sport of a project changed. */
    data class SportUsed(val sport: Sport) : AnalyticsEvent()

    /** An export job started to run. A job cancelled while it waits in the queue does not start. */
    data class ExportStarted(val encoder: Encoder, val options: Set<ExportOption>, val resolution: Resolution) : AnalyticsEvent()

    /** A started export ended. */
    data class ExportFinished(val encoder: Encoder, val outcome: ExportOutcome) : AnalyticsEvent()

    /**
     * A196: a detection run started. [length] is the length of video that the run detects (the match range, or the full
     * video), or null when the app does not know it. The detection runs on the CPU on all computers, so the event has no
     * hardware class (the author, 2026-12-18).
     */
    data class DetectStarted(val length: DetectLength?) : AnalyticsEvent()

    /** A196: a started detection run ended. */
    data class DetectFinished(val outcome: DetectOutcome) : AnalyticsEvent()

    /**
     * The user finished the review of a detection run (the rule is in the review, `RoughReview`). Each percent is
     * 100 × part ÷ whole of the exact counts ([ReviewAccuracy.percent]), or null when the whole is 0. Only the buckets
     * of the percents go out, never the counts.
     * - [keptPercent]: the detected points that the user kept, of the detected points.
     * - [servePercent]: the sure serve reads that agree with the score, of the sure serve reads ("the serve read agrees
     *   with the score", not "the read is the true server").
     * - [backPercent]: the points brought back from the removed rows or the gap rows, of the final points.
     * - [addedPercent]: the points that the user added by hand, of the final points.
     * - [boundsPercent]: the kept points with a start or end moved by more than 1 s, of the kept points.
     * - [activeSeconds]: detection steps (extended): the active seconds of all opens of the review, or null.
     */
    data class DetectReviewDone(
        val sport: Sport,
        val doubles: Boolean,
        val keptPercent: Double?,
        val servePercent: Double?,
        val backPercent: Double?,
        val addedPercent: Double?,
        val boundsPercent: Double?,
        val activeSeconds: Long? = null,
    ) : AnalyticsEvent() {
        companion object {
            /**
             * The event from the exact counts of the review. The percents come from [ReviewAccuracy.percent] here, so a
             * feature package needs only this facade (`AnalyticsDependencyTest`).
             */
            fun fromCounts(
                sport: Sport,
                doubles: Boolean,
                detected: Int,
                kept: Int,
                serveReads: Int,
                serveMatched: Int,
                final: Int,
                back: Int,
                added: Int,
                moved: Int,
                activeSeconds: Long? = null,
            ) = DetectReviewDone(
                sport = sport,
                doubles = doubles,
                keptPercent = ReviewAccuracy.percent(kept, detected),
                servePercent = ReviewAccuracy.percent(serveMatched, serveReads),
                backPercent = ReviewAccuracy.percent(back, final),
                addedPercent = ReviewAccuracy.percent(added, final),
                boundsPercent = ReviewAccuracy.percent(moved, kept),
                activeSeconds = activeSeconds,
            )
        }
    }

    /**
     * Detection steps (the author, 2026-12-18; `docs/analytics/design.md`, "Detection steps"): the wizard step that
     * shows on the screen now, or null when no wizard step shows (the review shows, or the Detect tab does not show).
     * [left] is true when the user goes to another tab: the step that showed counts as left. The app close also leaves
     * the step; [EnabledAnalytics] handles it.
     */
    data class DetectWizardStep(val step: DetectStep?, val left: Boolean = false) : AnalyticsEvent()

    /** Detection steps: the user clicked Back on [step]. */
    data class DetectWizardBack(val step: DetectStep) : AnalyticsEvent()

    /** Detection steps: a run starts; [level] is the worst level of the computer check of the wizard. */
    data class DetectRunCheck(val level: DetectCheckLevel) : AnalyticsEvent()

    /** Detection steps: the action on the Result page. */
    data class DetectResultAction(val action: DetectResultChoice) : AnalyticsEvent()

    /**
     * Detection steps: the review opened ([shown] true), or it closed. The review closes when the user goes to another
     * tab, and opens again on the return.
     */
    data class DetectReviewShown(val shown: Boolean) : AnalyticsEvent()

    /** Detection steps: an action of the user in the review. */
    data class DetectReviewAction(val action: DetectReviewAct) : AnalyticsEvent()

    /** Detection steps: the review shows a warning of [kind] at a point (once for each point and kind in an open). */
    data class DetectReviewWarning(val kind: DetectReviewWarn) : AnalyticsEvent()

    /** Detection steps: the first-server question of the review: answered, or skipped. */
    data class DetectReviewServer(val answered: Boolean) : AnalyticsEvent()

    /**
     * Detection steps: a review that is not finished closed (another tab, or the project or the app closed).
     * [lookedPercent] is 100 × looked-at points ÷ detected points, or null with no detected points.
     */
    data class DetectReviewLeft(val lookedPercent: Double?) : AnalyticsEvent()

    /** Detection steps: the steps of the wizard (`RoughWizard.Step`). */
    enum class DetectStep(internal val key: String) {
        EARLIER("earlier"), NOTICE("notice"), RANGE("range"), PLAYERS("setup"), PROGRESS("progress"),
        RESULT("result"), FAILED("failed"), NO_POINTS("no_points"),
    }

    /** Detection steps: the computer check at the run start: OK, below the minimum, or not known (no check yet). */
    enum class DetectCheckLevel(internal val key: String) { OK("ok"), BAD("bad"), UNKNOWN("unknown") }

    /** Detection steps: the actions of the Result page. */
    enum class DetectResultChoice(internal val key: String) { REVIEW("review"), AGAIN("again") }

    /** Detection steps: the review actions. */
    enum class DetectReviewAct(internal val key: String) {
        ACCEPT("accept"), MOVED("moved"), DELETED("deleted"), ADDED("added"),
        RESTORED_DECLINED("restored_declined"), RESTORED_RULE("restored_rule"), RESTORED_GAP("restored_gap"),
        GAP_CLOSED("gap_closed"), DISMISSED("dismissed"),
    }

    /** Detection steps: the warnings of the review (`ReviewGameMarks.ServeProblem`, and the ends changed). */
    enum class DetectReviewWarn(internal val key: String) { SIDE("side"), END("end"), ENDS_CHANGED("ends_changed") }

    /** Detection steps: the passes of a run (the keys of `stageSeconds` in result.json). */
    enum class DetectPass(internal val key: String) {
        MEDIA("media"), AUDIO("audio"), IMAGE("image"), RALLIES("rallies"), SERVE("serve");

        companion object {
            fun ofKey(key: String): DetectPass? = entries.firstOrNull { it.key == key }
        }
    }

    /** Detection steps: the warnings of a run (result.json "warnings"). */
    enum class DetectRunWarning(internal val key: String) {
        NO_SOUND("no_sound"), NO_COURT("no_court"), FEW_COURTS("few_courts"), SERVE_FAILED("serve_failed"),
    }

    /**
     * Detection steps: the facts of a completed run from its result.json. Only counts go out, never a name or a time in
     * the video. [passSeconds]: the run time of each pass. [rows]: the rows. [courtRows] and [courtFound]: the rows that
     * the serve step checked and those with a court found, or null when the result does not tell it. [sureRows]: the
     * rows with a sure serve. [formatMismatch]: the format that the people show is not the chosen one. [resumed]: the run
     * continued after a stop. [files]: the number of video files.
     */
    data class DetectRunFacts(
        val passSeconds: Map<DetectPass, Double> = emptyMap(),
        val rows: Int = 0,
        val courtRows: Int? = null,
        val courtFound: Int? = null,
        val sureRows: Int = 0,
        val warnings: Set<DetectRunWarning> = emptySet(),
        val formatMismatch: Boolean = false,
        val resumed: Boolean = false,
        val files: Int = 1,
    )

    sealed interface DetectOutcome {
        /**
         * [runMs] is the run time. [videoS] is the length of video that the run detected. [rallies] is the number of
         * rallies that the run found, or null when the app could not read the result. [facts]: the facts of the
         * detection steps, or null when the app could not read the result.
         */
        data class Completed(val runMs: Long, val videoS: Long, val rallies: Int?, val facts: DetectRunFacts? = null) : DetectOutcome
        /** B-87: [kind] is the kind of the error, and [step] the step of the run in which it came (null: a step with no key). */
        data class Failed(val reason: DetectFailReason, val kind: DetectErrorKind? = null, val step: DetectErrorStep? = null) : DetectOutcome
        /** The user stopped the run. */
        data object Cancelled : DetectOutcome
        /** The run was active when the app closed. */
        data object Interrupted : DetectOutcome
    }

    enum class DetectFailReason(internal val key: String) {
        /** The run sent no message for the time limit (the watchdog stopped it). */
        NO_MESSAGE("no_message"),
        /** The detection script reported an error. The app never sends the text of the error. */
        SCRIPT("script"),
        OTHER("other"),
    }

    /**
     * B-87 (the author, 2026-12-27): the kind of the error of a failed detection run, from the codes of `DetectErrors`.
     * A closed list: the app never sends the text of the error, a file name or a path.
     */
    enum class DetectErrorKind(internal val key: String) {
        CPP_RUNTIME("cpp_runtime"),
        ORT_LOAD("ort_load"),
        TOOL_START("tool_start"),
        /** An App Control policy of Windows blocked ffmpeg or ffprobe. */
        TOOL_BLOCKED("tool_blocked"),
        BAD_VIDEO("bad_video"),
        NO_PICTURES("no_pictures"),
        NO_SOUND("no_sound"),
        NO_MODELS("no_models"),
        WORK_FOLDER("work_folder"),
        MEMORY("memory"),
        DISK("disk"),
        /** The match range is outside the video or too short. */
        RANGE("range"),
        OTHER("other"),
    }

    /** B-87: the step in which a detection run failed. [START]: before the first step. */
    enum class DetectErrorStep(internal val key: String) {
        START("start"), MEDIA("media"), AUDIO("audio"), IMAGE("image"), RALLIES("rallies"), SERVE("serve"), DEEP("deep")
    }

    /** A196: the length of video that a detection run detects. */
    enum class DetectLength(internal val key: String, private val maxSeconds: Double) {
        LT15M("lt15m", 15 * 60.0), M15_45("15_45m", 45 * 60.0), M45_90("45_90m", 90 * 60.0),
        M90_150("90_150m", 150 * 60.0), M150P("150mp", Double.MAX_VALUE);

        companion object {
            /** The range of [seconds]: an upper limit belongs to the range below it. Null for null or a value under 0. */
            fun ofSeconds(seconds: Double?): DetectLength? =
                seconds?.takeIf { it >= 0 }?.let { s -> entries.first { s < it.maxSeconds || it == M150P } }
        }
    }

    sealed interface ExportOutcome {
        /** [runMs] is the run time of the job. [videoS] is the length of the output video. */
        data class Completed(val runMs: Long, val videoS: Long) : ExportOutcome
        /** [kind] is the kind of the error when FFmpeg did not start or stopped with an error. */
        data class Failed(val reason: FailReason, val kind: ExportErrorKind? = null) : ExportOutcome
        /** The user cancelled the running export. */
        data object Cancelled : ExportOutcome
        /** The export was running when the app closed. */
        data object Interrupted : ExportOutcome
    }

    enum class Tab(internal val key: String) {
        PROJECTS("projects"), POINTS("points"), COLORS("colors"), CROP_ROTATE("crop_rotate"),
        STATS("stats"), EXPORT("export"), THUMBNAIL("thumbnail")
    }

    enum class Theme(internal val key: String) { DARK("dark"), MID("mid"), LIGHT("light") }

    /** Only the type of the accent. The app never sends the color. */
    enum class Accent(internal val key: String) { DEFAULT("default"), CUSTOM("custom") }

    /**
     * A language of the fixed list (B-11 E2, `analytics-contract/v1/attributes.json`): the primary language subtag
     * (ISO 639-1) of a Windows display language, or [OTHER]. The app language (`language`) and the Windows display
     * language (`os_language`) use it. It is never a region or a full locale, so it cannot hold free text.
     */
    @JvmInline
    value class Language private constructor(internal val key: String) {
        companion object {
            /** The values of the list. A test checks it against the contract. */
            val CODES: List<String> = listOf(
                "ar", "bg", "ca", "cs", "da", "de", "el", "en", "es", "et", "eu", "fi", "fr", "gl", "he", "hi", "hr",
                "hu", "id", "it", "ja", "ko", "lt", "lv", "ms", "nb", "nl", "pl", "pt", "ro", "ru", "sk", "sl", "sr",
                "sv", "th", "tr", "uk", "vi", "zh", "other",
            )

            val EN = Language("en")
            val OTHER = Language("other")

            /** The old ISO 639 codes that a locale can still have, and the Norwegian macrolanguage. */
            private val REPLACED_CODES = mapOf("iw" to "he", "in" to "id", "ji" to "yi", "no" to "nb")

            /**
             * The value for the primary language of [locale]. A language that is not in the list, an empty
             * language (`und`), and the Windows pseudo-locales (`qps-ploc`) give [OTHER]. It never throws.
             */
            fun of(locale: Locale?): Language = runCatching { ofCode(locale?.language) }.getOrDefault(OTHER)

            /** The value for a primary language subtag, for example "es". Case does not matter. */
            fun ofCode(code: String?): Language {
                // Locale.ROOT: with the default locale tr-TR, the subtag "IT" must give "it", not a dotless i.
                val lower = code?.trim()?.lowercase(Locale.ROOT) ?: return OTHER
                val current = REPLACED_CODES[lower] ?: lower
                return if (current in CODES) Language(current) else OTHER
            }
        }
    }

    enum class Sport(internal val key: String) { TENNIS("tennis"), PADEL("padel"), BEACH_TENNIS("beach_tennis"), TABLE_TENNIS("table_tennis") }

    enum class Encoder(internal val key: String) { SOFTWARE("software"), NVENC("nvenc"), AMF("amf"), QSV("qsv"), VIDEOTOOLBOX("videotoolbox") }

    enum class FailReason(internal val key: String) {
        SOURCE_MISSING("source_missing"), OUTPUT_WRITE("output_write"), PROCESS_START("process_start"),
        FFMPEG_EXIT("ffmpeg_exit"), OTHER("other")
    }

    /**
     * The kind of the error of a failed export (the author, 2027-01-01). A closed list: the app never sends the text of
     * the error, a file name or a path.
     */
    enum class ExportErrorKind(internal val key: String) {
        DISK("disk"), PERMISSION("permission"), MEMORY("memory"), BAD_VIDEO("bad_video"), ENCODER("encoder"),
        ACCESS_LOST("access_lost"), STOPPED("stopped"), BLOCKED("blocked"), OTHER("other")
    }

    enum class ExportOption(internal val key: String) {
        SCOREBOARD("scoreboard"), COMMENTS("comments"), STATS_CARD("stats_card"), FAVORITES_ONLY("favorites_only"),
        IDLE_TRIM("idle_trim")
    }

    enum class Resolution(internal val key: String) {
        P720("720"), P1080("1080"), P1440("1440"), P2160("2160"), OTHER("other");

        companion object {
            /** Uses the short side of the frame: after a 90° rotation, a 1080p export has a height of 1920. */
            fun ofFrame(width: Int, height: Int): Resolution = when (minOf(width, height)) {
                720 -> P720
                1080 -> P1080
                1440 -> P1440
                2160 -> P2160
                else -> OTHER
            }
        }
    }
}
