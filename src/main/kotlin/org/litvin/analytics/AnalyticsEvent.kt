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

    /** The main window became the active window, or stopped being it. Only active time counts in `active_s`. */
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
     * A196: a detection run started. [hardware] is the class of the computer. [length] is the length of video that the
     * run detects (the match range, or the full video), or null when the app does not know it.
     */
    data class DetectStarted(val hardware: Hardware, val length: DetectLength?) : AnalyticsEvent()

    /** A196: a started detection run ended. */
    data class DetectFinished(val hardware: Hardware, val outcome: DetectOutcome) : AnalyticsEvent()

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
     */
    data class DetectReviewDone(
        val sport: Sport,
        val doubles: Boolean,
        val keptPercent: Double?,
        val servePercent: Double?,
        val backPercent: Double?,
        val addedPercent: Double?,
        val boundsPercent: Double?,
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
            ) = DetectReviewDone(
                sport = sport,
                doubles = doubles,
                keptPercent = ReviewAccuracy.percent(kept, detected),
                servePercent = ReviewAccuracy.percent(serveMatched, serveReads),
                backPercent = ReviewAccuracy.percent(back, final),
                addedPercent = ReviewAccuracy.percent(added, final),
                boundsPercent = ReviewAccuracy.percent(moved, kept),
            )
        }
    }

    sealed interface DetectOutcome {
        /**
         * [runMs] is the run time. [videoS] is the length of video that the run detected. [rallies] is the number of
         * rallies that the run found, or null when the app could not read the result. [cpuFallback] is true when the
         * run moved stages to the CPU after a fault of the GPU.
         */
        data class Completed(val runMs: Long, val videoS: Long, val rallies: Int?, val cpuFallback: Boolean) : DetectOutcome
        data class Failed(val reason: DetectFailReason) : DetectOutcome
        /** The user stopped the run. */
        data object Cancelled : DetectOutcome
        /** The run was active when the app closed. */
        data object Interrupted : DetectOutcome
    }

    /** A196: the class of the computer for the detection. Only the class, never the name of the GPU. */
    enum class Hardware(internal val key: String) {
        /** An NVIDIA GPU with CUDA, or an Apple chip. */
        GPU("gpu"),
        /** No GPU that the detection can use. */
        CPU("cpu"),
    }

    enum class DetectFailReason(internal val key: String) {
        /** The run sent no message for the time limit (the watchdog stopped it). */
        NO_MESSAGE("no_message"),
        /** The detection script reported an error. The app never sends the text of the error. */
        SCRIPT("script"),
        OTHER("other"),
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
        data class Failed(val reason: FailReason) : ExportOutcome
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
