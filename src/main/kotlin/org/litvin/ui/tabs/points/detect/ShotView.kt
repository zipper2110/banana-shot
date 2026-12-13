package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.ui.commons.Palette
import java.awt.Color

/**
 * One shot of the shot chain of a rally, as the review window shows it: in the shot panel on the video and on the
 * shot tracks of the timeline.
 *
 * The shot is from [startMs] to [untilMs] (the start of the next shot). The ball was seen until [trackedMs].
 * [endMs] is the time of the bounce or of the net touch, or null when the end was not seen.
 * With [predicted], the end was not seen: [end], [endMs], and [outcome] come from the fit of the flight.
 */
internal data class ShotView(
    val number: Int,
    val startMs: Long,
    val untilMs: Long,
    val trackedMs: Long,
    val endMs: Long?,
    val who: String,
    val color: Color,
    /** How the hitter is known: "first", "hit", "back", "gap", or "net". */
    val how: String?,
    /** The end of the shot: "in", "out", "own", "net", or "none". A predicted end can also be "line": too near to a line for in or out. */
    val end: String?,
    val outcome: String,
    val predicted: Boolean = false,
    /** The shot starts after the end of the rally: the players handle the ball. It is not a shot of the point. */
    val afterPoint: Boolean = false,
    /** The place of the end on the court in m: x across, y along (0 at the net, more than 0 is the far end). Null: not known. */
    val court: List<Double>? = null,
    /** True: the hitter is at the near end. Null: not known. */
    val near: Boolean? = null,
    /** The ball speed of the shot in km/h (for the first shot, the serve speed of the rally when the shot has none). */
    val kmh: Double? = null,
    /** A174: the end was out, but the players played on. */
    val playedOn: Boolean = false,
    /** With [playedOn]: how far out the ball was in m. Null: too close to call (inside the measuring error). */
    val outBy: Double? = null,
    /** With [playedOn]: true when [outBy] is at least the out margin of the detection (a sure out). */
    val sureOut: Boolean = false,
) {
    /** The color of the end of the shot: green for in, red for out, yellow for net. Played on: red for an out call, gray when too close to call. Null: the end was not seen. */
    val endColor: Color?
        get() = if (afterPoint) null else when {
            playedOn -> if (outBy != null) Palette.RED else Palette.FG_2
            else -> endColorOf(end)
        }

    private fun endColorOf(end: String?): Color? =
        when (end) {
            "in" -> Palette.GREEN
            "out", "own" -> Palette.RED
            "net" -> Palette.YELLOW
            "line" -> Palette.FG_2
            else -> null
        }

    /** The color of the track that shows how the hitter is known. */
    val howColor: Color
        get() = if (afterPoint) Palette.FG_3 else when (how) {
            "hit", "first" -> Palette.FG
            "back" -> Palette.BLUE
            else -> Palette.FG_3
        }

    val howText: String
        get() = when (how) {
            "first" -> tr("detect.shot.how.first")
            "hit" -> tr("detect.shot.how.hit")
            "back" -> tr("detect.shot.how.back")
            "gap" -> tr("detect.shot.how.gap")
            "net" -> tr("detect.shot.how.net")
            else -> tr("detect.shot.how.unknown")
        }

    /** One line about the shot, for the tooltip of the timeline. */
    val tip: String
        get() = tr("detect.shot.tip", "number" to number.toString(), "who" to who, "how" to howText, "outcome" to outcome)
}
