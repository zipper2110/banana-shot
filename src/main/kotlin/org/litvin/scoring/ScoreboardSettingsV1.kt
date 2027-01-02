package org.litvin.scoring

import com.fasterxml.jackson.annotation.JsonEnumDefaultValue
import com.fasterxml.jackson.annotation.JsonInclude
import org.litvin.i18n.tr
import org.litvin.i18n.I18n
import org.litvin.i18n.TextFit
import org.litvin.shared.util.BundledFonts

/** The look of the scoreboard. The scoring preview and the export use the same style. */
enum class ScoreboardStyleId {
    @JsonEnumDefaultValue
    BROADCAST,
    CENTER_COURT,
    COMPACT,
    GRASS_COURT,
    CLAY_COURT,
    HARD_COURT,
    LED_BOARD,
    MINIMAL,
    TILES,
    TICKER,
    RETRO,
    BOLD_BLOCK,
    NEXT_GEN,
    VIOLET,
    CHALKBOARD,
    SUNSET,
    PADEL_GLASS,
    STADIUM,
    STADIUM_COMPACT,

    /** The style for table tennis (TT-24): it also shows the points of each finished game. */
    TABLE_TENNIS,
    ;

    val title: String
        get() = when (this) {
            BROADCAST -> tr("style.broadcast")
            CENTER_COURT -> tr("style.centerCourt")
            COMPACT -> tr("style.compact")
            GRASS_COURT -> tr("style.grassCourt")
            CLAY_COURT -> tr("style.clayCourt")
            HARD_COURT -> tr("style.hardCourt")
            LED_BOARD -> tr("style.ledBoard")
            MINIMAL -> tr("style.minimal")
            TILES -> tr("style.tiles")
            TICKER -> tr("style.ticker")
            RETRO -> tr("style.retro")
            BOLD_BLOCK -> tr("style.boldBlock")
            NEXT_GEN -> tr("style.nextGen")
            VIOLET -> tr("style.violet")
            CHALKBOARD -> tr("style.chalkboard")
            SUNSET -> tr("style.sunset")
            PADEL_GLASS -> tr("style.padelGlass")
            STADIUM -> tr("style.stadium")
            STADIUM_COMPACT -> tr("style.stadiumCompact")
            TABLE_TENNIS -> tr("style.tableTennis")
        }
}

/**
 * The font of all text on the scoreboard (B-13, step 10). [STYLE] keeps the fonts of the style. The other values
 * are bundled fonts with a regular and a bold face, so that the bold text of each style stays bold.
 */
enum class ScoreboardFont(
    /** The family name of the font, or null for [STYLE]. */
    val family: String?,
) {
    /** A value from a newer build that this build does not know also gives the fonts of the style. */
    @JsonEnumDefaultValue
    STYLE(null),
    INTER(BundledFonts.INTER),
    LIBERATION_SANS(BundledFonts.LIBERATION_SANS),
    OPEN_SANS(BundledFonts.OPEN_SANS),
    FIRA_SANS(BundledFonts.FIRA_SANS),
    GELASIO(BundledFonts.GELASIO),
    CASCADIA_MONO(BundledFonts.CASCADIA_MONO),
    CAVEAT(BundledFonts.CAVEAT),
    ;

    /** The text in the font list. A family name is the same in all languages. */
    val title: String
        get() = family ?: tr("scoreboard.font.style")
}

/** The corner of the video that shows the scoreboard. */
enum class ScoreboardPosition {
    @JsonEnumDefaultValue
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    ;

    val title: String
        get() = when (this) {
            TOP_LEFT -> tr("position.topLeft")
            TOP_RIGHT -> tr("position.topRight")
            BOTTOM_LEFT -> tr("position.bottomLeft")
            BOTTOM_RIGHT -> tr("position.bottomRight")
        }
}

/** When the scoreboard comes into a "Full video" export and the Points tab preview (B-63). */
enum class ScoreboardStart {
    /** At the start of the first point, with a fade. */
    @JsonEnumDefaultValue
    FIRST_POINT,

    /** At the video start (the trim start), with no fade. */
    VIDEO_START,

    /** At [ScoreboardSettingsV1.startMs] of the source video, with a fade. A fixed start at 0 has no fade. */
    FIXED_TIME,
    ;

    val title: String
        get() = when (this) {
            FIRST_POINT -> tr("scoreboard.start.firstPoint")
            VIDEO_START -> tr("scoreboard.start.videoStart")
            FIXED_TIME -> tr("scoreboard.time.fixed")
        }
}

/** When the scoreboard goes out of a "Full video" export and the Points tab preview (B-63). */
enum class ScoreboardEnd(
    /** The time that the board shows the final score after the end of the last point, or null for no such time. */
    val afterLastPointMs: Long?,
) {
    AT_ONCE(0L),
    AFTER_5_S(5_000L),
    AFTER_10_S(10_000L),

    @JsonEnumDefaultValue
    AFTER_20_S(20_000L),

    /** At the video end (the trim end), with no fade. */
    VIDEO_END(null),

    /** At [ScoreboardSettingsV1.endMs] of the source video. */
    FIXED_TIME(null),
    ;

    val title: String
        get() = when (this) {
            AT_ONCE -> tr("scoreboard.end.rightAfter")
            AFTER_5_S, AFTER_10_S, AFTER_20_S -> tr("scoreboard.end.after", "seconds" to (afterLastPointMs!! / 1000).toInt())
            VIDEO_END -> tr("scoreboard.end.videoEnd")
            FIXED_TIME -> tr("scoreboard.time.fixed")
        }
}

/**
 * Scoreboard settings of a project. They are stored in score.json.
 *
 * Null values use the default of the selected style.
 */
data class ScoreboardSettingsV1(
    val style: ScoreboardStyleId = ScoreboardStyleId.BROADCAST,
    /**
     * The title above the board. A default title is "not set" (B-11 E3-T18): the file does not keep it, and a read
     * gives [DEFAULT_TITLE] of the app language. An older build then uses its own default title.
     */
    @get:JsonInclude(JsonInclude.Include.CUSTOM, valueFilter = DefaultTitleFilter::class)
    val title: String = DEFAULT_TITLE,
    val showTitle: Boolean = true,
    /** Shows the [APP_CREDIT] line at the bottom of the scoreboard. */
    val showAppCredit: Boolean = true,
    /**
     * Shows the watermark in an exported video with points of the automatic detection (B-101), also with no scoreboard.
     * A project file of an older build has no value: the watermark is on.
     */
    val showWatermark: Boolean = true,
    /** Shows the color marker of each player next to the name. */
    val showPlayerColors: Boolean = true,
    /** Shows a ball next to the player who serves. The board shows it only when the server is known. */
    val showServe: Boolean = true,
    /**
     * Shows a badge such as "GOLDEN POINT" or "STAR POINT" next to the board during a deciding point. In table tennis,
     * it shows the "GAME POINT" and "MATCH POINT" badges.
     */
    val showDecidingPoint: Boolean = true,
    val position: ScoreboardPosition = ScoreboardPosition.TOP_LEFT,
    val sizePercent: Int = 100,
    val backgroundOpacityPercent: Int? = null,
    val accentColorHex: String? = null,
    /** The font of all text on the board. The file does not keep [ScoreboardFont.STYLE], so an older build reads the same file. */
    @get:JsonInclude(JsonInclude.Include.CUSTOM, valueFilter = StyleFontFilter::class)
    val font: ScoreboardFont = ScoreboardFont.STYLE,
    /** When the board comes in (B-63). */
    val start: ScoreboardStart = ScoreboardStart.FIRST_POINT,
    /** The source time of a [ScoreboardStart.FIXED_TIME] start. Null for the other starts. */
    val startMs: Long? = null,
    /** When the board goes out (B-63). */
    val end: ScoreboardEnd = ScoreboardEnd.AFTER_20_S,
    /** The source time of a [ScoreboardEnd.FIXED_TIME] end. Null for the other ends. */
    val endMs: Long? = null,
    /** How much the narrator says (B-71). The file keeps a paid level, and the free version uses the level before it. */
    val narratorLevel: NarratorLevel = NarratorLevel.OFF,
    val narratorTag: NarratorTagStyle = NarratorTagStyle.BOX,
    val narratorPopup: NarratorPopupStyle = NarratorPopupStyle.TV_BAR,
) {
    /**
     * The title in the video. A [DEFAULT_TITLE] of an app language shows in the video language, because the user did
     * not write it (B-11 E5-T3). A function, so that the project file does not get it as a field.
     */
    fun videoTitle(): String = if (isDefaultTitle(title)) DEFAULT_TITLE else title

    /** True when the user did not set a title: the title is blank or a default title of an app language. */
    fun hasDefaultTitle(): Boolean = isDefaultTitle(title)

    /** A copy with [DEFAULT_TITLE] of the app language in place of a default title of any language. */
    fun withDefaultTexts(): ScoreboardSettingsV1 = if (hasDefaultTitle() && title != DEFAULT_TITLE) copy(title = DEFAULT_TITLE) else this

    /** Returns a copy with all values in their allowed ranges. */
    fun normalized(): ScoreboardSettingsV1 = copy(
        title = TextFit.takeWhole(title.trim(), MAX_TITLE_LENGTH),
        sizePercent = sizePercent.coerceIn(MIN_SIZE_PERCENT, MAX_SIZE_PERCENT),
        backgroundOpacityPercent = backgroundOpacityPercent?.coerceIn(MIN_OPACITY_PERCENT, 100),
        accentColorHex = accentColorHex?.let(::normalizeHex),
        start = if (start == ScoreboardStart.FIXED_TIME && startMs == null) ScoreboardStart.FIRST_POINT else start,
        startMs = startMs?.coerceAtLeast(0L)?.takeIf { start == ScoreboardStart.FIXED_TIME },
        end = if (end == ScoreboardEnd.FIXED_TIME && endMs == null) ScoreboardEnd.AFTER_20_S else end,
        endMs = endMs?.coerceAtLeast(0L)?.takeIf { end == ScoreboardEnd.FIXED_TIME },
    )

    /**
     * The settings to keep as the user's default. A fixed time belongs to the video of one project, so the default
     * has the first point in place of a fixed start, and 20 s after the last point in place of a fixed end.
     */
    fun forDefault(): ScoreboardSettingsV1 = normalized().let {
        it.copy(
            start = if (it.start == ScoreboardStart.FIXED_TIME) ScoreboardStart.FIRST_POINT else it.start,
            startMs = null,
            end = if (it.end == ScoreboardEnd.FIXED_TIME) ScoreboardEnd.AFTER_20_S else it.end,
            endMs = null,
        )
    }

    /**
     * The settings of a new project of [sport] when the user saved no default style for [sport]: from the settings of
     * the project, or from the one default of all sports of a version before 2026-12-08. A new table tennis project
     * gets the [ScoreboardStyleId.TABLE_TENNIS] style. A new project of another sport does not get that style: it gets
     * [ScoreboardStyleId.BROADCAST]. The other values stay.
     */
    fun forNewProject(sport: Sport): ScoreboardSettingsV1 = when {
        sport.usesRallyScoring -> copy(style = ScoreboardStyleId.TABLE_TENNIS)
        style == ScoreboardStyleId.TABLE_TENNIS -> copy(style = ScoreboardStyleId.BROADCAST)
        else -> this
    }

    /** True when a fixed start is after a fixed end. The dialog does not save these settings. */
    fun hasFixedStartAfterEnd(): Boolean {
        val from = startMs?.takeIf { start == ScoreboardStart.FIXED_TIME } ?: return false
        val to = endMs?.takeIf { end == ScoreboardEnd.FIXED_TIME } ?: return false
        return from >= to
    }

    companion object {
        /**
         * The title of a new project. A project saves it as a user text. Thus an older project keeps the English text,
         * and a project from a Spanish start keeps the Spanish text (see [defaultTitles]).
         */
        val DEFAULT_TITLE: String get() = tr("video.defaultTitle")

        /** True when [title] is blank or [DEFAULT_TITLE] of an app language. */
        fun isDefaultTitle(title: String): Boolean = title.isBlank() || title.trim() in defaultTitles()

        /** [DEFAULT_TITLE] in all app languages. */
        fun defaultTitles(): Set<String> = I18n.inAllLanguages("video.defaultTitle")

        /** The credit line of the scoreboard. It is the brand text, the same in all languages. */
        const val APP_CREDIT = "BananaShot app"
        const val MAX_TITLE_LENGTH = 40
        const val MIN_SIZE_PERCENT = 50
        const val MAX_SIZE_PERCENT = 200
        const val MIN_OPACITY_PERCENT = 10

        private fun normalizeHex(value: String): String? {
            val clean = value.trim().removePrefix("#")
            if (clean.length != 6 || clean.toIntOrNull(16) == null) return null
            return "#" + clean.uppercase()
        }
    }
}

/** Jackson leaves out a default title, so that the project file keeps "not set" (B-11 E3-T18). */
class DefaultTitleFilter {
    override fun equals(other: Any?): Boolean = other is String && ScoreboardSettingsV1.isDefaultTitle(other)

    override fun hashCode(): Int = 0
}

/** Jackson leaves out [ScoreboardFont.STYLE], the default font. */
class StyleFontFilter {
    override fun equals(other: Any?): Boolean = other == ScoreboardFont.STYLE

    override fun hashCode(): Int = 0
}
