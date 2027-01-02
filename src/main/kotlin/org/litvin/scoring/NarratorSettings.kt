package org.litvin.scoring

import com.fasterxml.jackson.annotation.JsonEnumDefaultValue
import org.litvin.i18n.tr
import org.litvin.shared.util.Edition

/**
 * How much the narrator says in the video (B-71). Each level has all the lines of the levels before it. The markup of
 * the project sets which lines are possible.
 */
enum class NarratorLevel(
    /** True for a level of the paid version. The free version shows it, but the user cannot select it. */
    val paid: Boolean = false,
) {
    /** No narrator. A value from a newer build that this build does not know also gives it. */
    @JsonEnumDefaultValue
    OFF,

    /** The events of TV graphics, as tags next to the scoreboard: break point, set point, deuce, break, ace. */
    BASIC,

    /** The story of the score, as pop-ups: points and games in a row, comebacks, break points won. */
    NARRATOR,

    /** Why it happens: also the lines from the advanced markup. */
    PRO(paid = true),
    ;

    val title: String
        get() = when (this) {
            OFF -> tr("narrator.level.off")
            BASIC -> tr("narrator.level.basic")
            NARRATOR -> tr("narrator.level.narrator")
            PRO -> tr("narrator.level.pro")
        }

    /** One or two sentences that tell what the level adds. */
    val hint: String
        get() = when (this) {
            OFF -> tr("narrator.level.off.hint")
            BASIC -> tr("narrator.level.basic.hint")
            NARRATOR -> tr("narrator.level.narrator.hint")
            PRO -> tr("narrator.level.pro.hint")
        }

    /** True when this edition of the app has the level. */
    val available: Boolean get() = !paid || Edition.isPaid

    /** This level, or [NARRATOR] for the paid level in the free version. */
    fun orAvailable(): NarratorLevel = if (available) this else NARRATOR

    val hasTags: Boolean get() = this != OFF
    val hasPopups: Boolean get() = this == NARRATOR || this == PRO
}

/** The look of the narrator tags next to the scoreboard (B-71). */
enum class NarratorTagStyle {
    /** A small tab in the accent color, as the badge of a golden point. */
    TAB,

    /** A strip in the accent color over the full width of the board. */
    STRIP,

    /** A flag in the accent color at the row of the player. */
    FLAG,

    /** A dark box. The number is in a box in the color of the player. */
    @JsonEnumDefaultValue
    BOX,
    ;

    val title: String
        get() = when (this) {
            TAB -> tr("narrator.tag.tab")
            STRIP -> tr("narrator.tag.strip")
            FLAG -> tr("narrator.tag.flag")
            BOX -> tr("narrator.tag.box")
        }
}

/** The look of the narrator pop-ups (B-71). */
enum class NarratorPopupStyle {
    /** A bar at the bottom, as in TV broadcasts: the line, and a second line under it. */
    @JsonEnumDefaultValue
    TV_BAR,

    /** A card at the side with a large number. */
    NUMBER_CARD,
    ;

    val title: String
        get() = when (this) {
            TV_BAR -> tr("narrator.popup.tvBar")
            NUMBER_CARD -> tr("narrator.popup.numberCard")
        }
}
