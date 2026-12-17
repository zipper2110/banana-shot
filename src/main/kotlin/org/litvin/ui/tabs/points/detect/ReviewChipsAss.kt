package org.litvin.ui.tabs.points.detect

import org.litvin.export.comments.CommentAss
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardFonts
import org.litvin.shared.util.BundledFonts
import org.litvin.shared.util.DrawnText
import org.litvin.ui.commons.Palette
import java.awt.Color
import java.awt.geom.Rectangle2D
import java.util.Locale
import kotlin.math.roundToInt

/**
 * A chip over the video of the review (the user, 2026-12-17, option B of
 * design/detect-wizard-redesign/step-6-review.html, `.vid .over`): "Point 5 of 38" in lime, the serve side on black
 * (72 %), or the title of a row to check in yellow.
 */
internal data class VideoChip(val text: String, val kind: Kind) {
    enum class Kind { POINT, SIDE, CHECK }

    val fill: Color
        get() = when (kind) {
            Kind.POINT -> Palette.LIME
            Kind.SIDE -> Palette.PURE_BLACK
            Kind.CHECK -> Palette.YELLOW
        }

    val fillOpacity: Double get() = if (kind == Kind.SIDE) ReviewChipsAss.SIDE_OPACITY else 1.0

    val ink: Color get() = if (kind == Kind.SIDE) Palette.PURE_WHITE else Palette.ON_LIME
}

/**
 * The chips of the review as ASS events of the video overlay. The video is a native mpv surface, so a Swing label
 * cannot show over it; the scoreboard and the REPLAY badge use the same overlay. The chips are at the top right of the
 * video, [MARGIN] px from the edges and [GAP] px apart, in the order of the list from left to right. The sizes are
 * component pixels; [scale] converts them to overlay pixels ([org.litvin.media.SwingMediaPlayer.overlayScale]).
 */
internal object ReviewChipsAss {
    const val MARGIN = 12.0
    const val GAP = 6.0
    const val HEIGHT = 22.0
    const val PAD_X = 10.0

    /** The ASS font size: about a 12 px semibold text of the design. */
    const val FONT_SIZE = 14.0
    const val SIDE_OPACITY = 0.72
    private const val FONT = BundledFonts.LIBERATION_SANS

    /** A chip and its box in overlay pixels. */
    data class Placed(val chip: VideoChip, val x: Double, val y: Double, val width: Double, val height: Double, val fontSize: Double, val family: String)

    /** The boxes of [chips] in the video [area] (overlay pixels). */
    fun place(chips: List<VideoChip>, area: Rectangle2D.Double, scale: Double = 1.0): List<Placed> {
        val height = HEIGHT * scale
        val fontSize = FONT_SIZE * scale
        val top = area.y + MARGIN * scale
        var right = area.x + area.width - MARGIN * scale
        return chips.filter { it.text.isNotBlank() }.asReversed().map { chip ->
            val family = ScoreboardFonts.family(FONT, chip.text)
            val width = ScoreboardFonts.textWidth(chip.text, family, true, fontSize) + 2 * PAD_X * scale
            Placed(chip, right - width, top, width, height, fontSize, family).also { right -= width + GAP * scale }
        }.asReversed()
    }

    /** For each chip: the pill box, then its text. */
    fun events(chips: List<VideoChip>, area: Rectangle2D.Double, scale: Double = 1.0): List<String> = place(chips, area, scale).flatMap { box ->
        val chip = box.chip
        val pill = "{\\an7\\pos(${fmt(box.x)},${fmt(box.y)})\\bord0\\shad0\\blur0\\fscx100\\fscy100\\frz0" +
            "\\1c${ScoreboardAss.color(chip.fill.rgb and 0xFFFFFF)}\\1a${ScoreboardAss.alpha(chip.fillOpacity)}\\p1}" +
            CommentAss.roundedRect(box.width.roundToInt(), box.height.roundToInt(), (box.height / 2).roundToInt()) + "{\\p0}"
        val centerY = ScoreboardFonts.middleYForCapCenter(box.y + box.height / 2.0, box.family, true, box.fontSize)
        val label = "{\\an5\\pos(${fmt(box.x + box.width / 2.0)},${fmt(centerY)})\\q2" +
            "\\fn${box.family}\\fs${fmt(box.fontSize)}\\b1\\i0\\u0\\s0\\fsp0\\fscx100\\fscy100\\frz0" +
            "\\1c${ScoreboardAss.color(chip.ink.rgb and 0xFFFFFF)}\\1a${ScoreboardAss.alpha(1.0)}\\bord0\\shad0\\blur0}" +
            DrawnText.ass(chip.text)
        listOf(pill, label)
    }

    private fun fmt(value: Double): String = String.format(Locale.US, "%.1f", value)
}
