package org.litvin.analytics

/**
 * The session summary (`docs/analytics/design.md`, "Wire format" and "Counters"). The Worker has the same closed key
 * lists. A test checks both lists against `analytics-contract/v1/counter-keys.json`.
 */
object AnalyticsSchema {
    /**
     * Version 2 adds the `level` field. The Worker refuses version 1 with 410. Version 3 adds `attributes`. Version 4
     * adds `os_language`, and the essential level sends the language attributes (B-11 E2). Version 5: the essential
     * level sends the detection run counts ([DETECT_ESSENTIAL_KEYS], A196).
     */
    const val SCHEMA_VERSION = 5
    /**
     * Version 2 tells about the attributes. Version 3 tells about the language attributes on the essential level.
     * Version 4 tells about the detection run counts on the essential level (A196). The Worker accepts notice version 4
     * only with schema version 5. The checks in `Build-AppImage.ps1`, `Validate-AppImage.ps1`, `build-app-image.sh` and
     * the GitHub variable `ANALYTICS_NOTICE_VERSION` have the same value.
     */
    const val NOTICE_VERSION = 4
    const val MAX_COUNTER_VALUE = 1_000_000
    /** 7 days. `duration_s` and `active_s` are clamped to this value. */
    const val MAX_SECONDS = 604_800
    const val MAX_SNAPSHOT = 1_000_000

    const val UNCLEAN_EXIT = "unclean_exit"
    const val UNCAUGHT_ERROR = "uncaught_error"

    /**
     * A196: the keys of the detection runs (`docs/analytics/design.md`, "Detection"). [DETECT_ESSENTIAL_KEYS] is the
     * one place in the app that gives the level of a detection key.
     */
    val DETECT_KEYS: Set<String> = buildSet {
        listOf("started", "completed", "failed", "cancelled", "interrupted", "run_s", "video_s").forEach { result ->
            AnalyticsEvent.Hardware.entries.forEach { add("detect_${result}_${it.key}") }
        }
        addAll(listOf("detect_rallies", "detect_found_none", "detect_cpu_fallback"))
        AnalyticsEvent.DetectFailReason.entries.forEach { add("detect_fail_${it.key}") }
        AnalyticsEvent.DetectLength.entries.forEach { add("detect_len_${it.key}") }
        addAll(DETECT_REVIEW_KEYS)
    }

    /**
     * The detection accuracy of each finished review (the user, 2026-12-15), in the buckets of [ReviewAccuracy]. All
     * these keys are on the essential level: [DETECT_ESSENTIAL_KEYS] has them. Schema version 5, notice version 4.
     */
    val DETECT_REVIEW_KEYS: Set<String>
        get() = buildSet {
            AnalyticsEvent.Sport.entries.forEach { sport -> listOf("singles", "doubles").forEach { add("detect_rev_done_${sport.key}_$it") } }
            listOf("kept", "serve").forEach { kind -> ReviewAccuracy.PERCENT_KEYS.forEach { add("detect_rev_${kind}_$it") } }
            listOf("back", "added", "bounds").forEach { kind -> ReviewAccuracy.SHARE_KEYS.forEach { add("detect_rev_${kind}_$it") } }
        }

    /**
     * A196: the detection keys of the essential level (the user, 2026-12-12: "we should have at least something for
     * the essential analytics level to see how much people use it"): the runs started, completed and failed of each
     * hardware class, and the review accuracy ([DETECT_REVIEW_KEYS], 2026-12-15). The other detection keys stay extended. A change of this list needs the same change in
     * `essentialCounterKeys` of `analytics-contract/v1/counter-keys.json` and in the Worker list, a new
     * [NOTICE_VERSION], and the privacy texts (`docs/analytics/design.md`, "Levels").
     */
    val DETECT_ESSENTIAL_KEYS: Set<String> = buildSet {
        listOf("started", "completed", "failed").forEach { result ->
            AnalyticsEvent.Hardware.entries.forEach { add("detect_${result}_${it.key}") }
        }
        addAll(DETECT_REVIEW_KEYS)
    }

    /** The keys of the essential level. All other keys need the extended level. */
    val ESSENTIAL_KEYS: Set<String> = buildSet {
        add(UNCLEAN_EXIT)
        add(UNCAUGHT_ERROR)
        listOf("1", "2_5", "6_20", "21p").forEach { add("session_n_$it") }
        // The crash of the previous session (B-67).
        AnalyticsCrash.Kind.entries.forEach { add(crashKind(it)) }
        AnalyticsCrash.Library.entries.forEach { add(crashLibrary(it)) }
        AnalyticsCrash.Activity.entries.forEach { add(crashActivity(it)) }
        addAll(DETECT_ESSENTIAL_KEYS)
    }

    fun crashKind(kind: AnalyticsCrash.Kind) = "crash_${kind.key}"
    fun crashLibrary(library: AnalyticsCrash.Library) = "crash_lib_${library.key}"
    fun crashActivity(activity: AnalyticsCrash.Activity) = "crash_at_${activity.key}"

    /** The counter keys of [crash]: the kind, the library (if known), and each activity, or `idle`. */
    fun crashKeys(crash: AnalyticsCrash): List<String> = buildList {
        add(crashKind(crash.kind))
        crash.library?.let { add(crashLibrary(it)) }
        val activities = crash.activities.ifEmpty { setOf(AnalyticsCrash.Activity.IDLE) }
        activities.sortedBy { it.ordinal }.forEach { add(crashActivity(it)) }
    }

    val COUNTER_KEYS: Set<String> = buildSet {
        addAll(ESSENTIAL_KEYS)
        AnalyticsEvent.Tab.entries.forEach { add(tabOpened(it)) }
        AnalyticsEvent.Tab.entries.forEach { add(tabSeconds(it)) }
        // The keys of the removed Scoring tab. The app does not send them now. Older app versions still send them,
        // so the Worker must accept them, and the lists keep them.
        addAll(listOf("tab_scoring", "tab_s_scoring"))
        addAll(listOf(
            "project_created", "project_opened", "video_open_failed", "point_added", "point_deleted",
            "point_favorited", "comment_added", "score_recorded", "color_changed", "crop_rotate_changed", "help_opened",
        ))
        listOf("started", "completed", "failed", "cancelled", "interrupted", "run_s", "video_s").forEach { result ->
            AnalyticsEvent.Encoder.entries.forEach { add("export_${result}_${it.key}") }
        }
        AnalyticsEvent.FailReason.entries.forEach { add("export_fail_${it.key}") }
        AnalyticsEvent.ExportOption.entries.forEach { add("export_opt_${it.key}") }
        AnalyticsEvent.Resolution.entries.forEach { add("export_res_${it.key}") }
        addAll(DETECT_KEYS)
    }

    /**
     * The closed lists of the session attributes (`docs/analytics/design.md`, "Attributes"). A test checks the lists
     * against `analytics-contract/v1/attributes.json`.
     */
    val ATTRIBUTE_VALUES: Map<String, List<String>> = linkedMapOf(
        THEME to AnalyticsEvent.Theme.entries.map { it.key },
        ACCENT to AnalyticsEvent.Accent.entries.map { it.key },
        LANGUAGE to AnalyticsEvent.Language.CODES,
        OS_LANGUAGE to AnalyticsEvent.Language.CODES,
        SPORT to AnalyticsEvent.Sport.entries.map { it.key },
    )

    /** Attributes with an array of values. */
    val ARRAY_ATTRIBUTES: Set<String> = setOf(SPORT)

    /** The attributes of the essential level. The extended level sends all attributes. */
    val ESSENTIAL_ATTRIBUTES: Set<String> = setOf(LANGUAGE, OS_LANGUAGE)

    const val THEME = "theme"
    const val ACCENT = "accent"
    /** The language of the app interface. */
    const val LANGUAGE = "language"
    /** The Windows display language. */
    const val OS_LANGUAGE = "os_language"
    const val SPORT = "sport"

    fun tabOpened(tab: AnalyticsEvent.Tab) = "tab_${tab.key}"
    fun tabSeconds(tab: AnalyticsEvent.Tab) = "tab_s_${tab.key}"

    /** The key of the number of this analytics session on this install. */
    fun sessionBucket(number: Int): String = "session_n_" + when {
        number <= 1 -> "1"
        number <= 5 -> "2_5"
        number <= 20 -> "6_20"
        else -> "21p"
    }

    /** The counter key of an event that only adds 1, or null for an event with more data. */
    internal fun simpleKey(event: AnalyticsEvent): String? = when (event) {
        AnalyticsEvent.UncaughtError -> UNCAUGHT_ERROR
        AnalyticsEvent.HelpOpened -> "help_opened"
        AnalyticsEvent.ProjectCreated -> "project_created"
        AnalyticsEvent.ProjectOpened -> "project_opened"
        AnalyticsEvent.VideoOpenFailed -> "video_open_failed"
        AnalyticsEvent.PointAdded -> "point_added"
        AnalyticsEvent.PointDeleted -> "point_deleted"
        AnalyticsEvent.PointFavorited -> "point_favorited"
        AnalyticsEvent.CommentAdded -> "comment_added"
        AnalyticsEvent.ScoreRecorded -> "score_recorded"
        AnalyticsEvent.ColorChanged -> "color_changed"
        AnalyticsEvent.CropRotateChanged -> "crop_rotate_changed"
        is AnalyticsEvent.TabShown, is AnalyticsEvent.WindowActive, is AnalyticsEvent.ExportStarted,
        is AnalyticsEvent.ExportFinished, is AnalyticsEvent.Settings, is AnalyticsEvent.SportUsed,
        is AnalyticsEvent.DetectStarted, is AnalyticsEvent.DetectFinished, is AnalyticsEvent.DetectReviewDone -> null
    }
}
