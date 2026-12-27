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
 * cannot show over it; the scoreboard and the REPLAY badge use the same overlay. The chips are in one row, [MARGIN] px
 * from the edges of the video and [GAP] px apart, in the order of the list from left to right. The row is at the top
 * right of the video. When the scoreboard is there, the row goes to the first free corner of top left, bottom right and
 * bottom left (the user, 2026-12-18: "If the scoreboard is there, move them to the opposite side"). The sizes are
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

    /** The corners of the video for the row of chips, in the order of choice. */
    enum class Corner(val top: Boolean, val right: Boolean) {
        TOP_RIGHT(true, true),
        TOP_LEFT(true, false),
        BOTTOM_RIGHT(false, true),
        BOTTOM_LEFT(false, false),
    }

    /**
     * The boxes of [chips] in the video [area] (overlay pixels). [board] is the box of the scoreboard in the same pixels,
     * or null when the video shows no scoreboard. [watermark] is the box of the watermark (B-101), or null.
     */
    fun place(
        chips: List<VideoChip>,
        area: Rectangle2D.Double,
        scale: Double = 1.0,
        board: Rectangle2D? = null,
        watermark: Rectangle2D? = null,
    ): List<Placed> {
        val shown = chips.filter { it.text.isNotBlank() }
        if (shown.isEmpty()) return emptyList()
        val height = HEIGHT * scale
        val fontSize = FONT_SIZE * scale
        val gap = GAP * scale
        val sized = shown.map { chip ->
            val family = ScoreboardFonts.family(FONT, chip.text)
            Triple(chip, family, ScoreboardFonts.textWidth(chip.text, family, true, fontSize) + 2 * PAD_X * scale)
        }
        val rowWidth = sized.sumOf { it.third } + gap * (sized.size - 1)
        val row = row(corner(area, rowWidth, height, scale, board, watermark), area, rowWidth, height, scale)
        var x = row.x
        return sized.map { (chip, family, width) ->
            Placed(chip, x, row.y, width, height, fontSize, family).also { x += width + gap }
        }
    }

    /**
     * The corner of the row of chips: the first corner of [Corner] where the row does not touch [board] (with a [GAP]
     * around it) or the [watermark]. With no such corner, the first corner that does not touch [board]. With no free
     * corner, the top right.
     */
    internal fun corner(
        area: Rectangle2D.Double,
        rowWidth: Double,
        rowHeight: Double,
        scale: Double,
        board: Rectangle2D?,
        watermark: Rectangle2D? = null,
    ): Corner {
        val gap = GAP * scale
        fun free(corner: Corner, box: Rectangle2D?): Boolean = box == null || box.isEmpty ||
            !row(corner, area, rowWidth, rowHeight, scale)
                .intersects(box.x - gap, box.y - gap, box.width + 2 * gap, box.height + 2 * gap)
        return Corner.entries.firstOrNull { free(it, board) && free(it, watermark) }
            ?: Corner.entries.firstOrNull { free(it, board) }
            ?: Corner.TOP_RIGHT
    }

    private fun row(corner: Corner, area: Rectangle2D.Double, rowWidth: Double, rowHeight: Double, scale: Double): Rectangle2D.Double {
        val margin = MARGIN * scale
        val x = if (corner.right) area.x + area.width - margin - rowWidth else area.x + margin
        val y = if (corner.top) area.y + margin else area.y + area.height - margin - rowHeight
        return Rectangle2D.Double(x, y, rowWidth, rowHeight)
    }

    /**
     * The short warning label over the video while the list is hidden (the author, 2026-12-18: "at the bottom of the
     * video; if the scoreboard is at the bottom, at the top"): a yellow pill in the first corner where it does not touch
     * the scoreboard [board] or the [chips] (with a [GAP] around them). The bottom corners come first, or the top corners
     * when the board is in the lower half of the video. With no free corner, the first corner. Null for a blank [text].
     * The label also keeps away from the [watermark] (B-101), when a corner is free then.
     */
    fun placeWarning(
        text: String,
        area: Rectangle2D.Double,
        scale: Double = 1.0,
        board: Rectangle2D? = null,
        chips: List<Placed> = emptyList(),
        watermark: Rectangle2D? = null,
    ): Placed? {
        if (text.isBlank()) return null
        val height = HEIGHT * scale
        val fontSize = FONT_SIZE * scale
        val family = ScoreboardFonts.family(FONT, text)
        val width = ScoreboardFonts.textWidth(text, family, true, fontSize) + 2 * PAD_X * scale
        val gap = GAP * scale
        val keepOut = (listOfNotNull(board?.takeUnless { it.isEmpty }) + chips.map { Rectangle2D.Double(it.x, it.y, it.width, it.height) })
            .map { Rectangle2D.Double(it.x - gap, it.y - gap, it.width + 2 * gap, it.height + 2 * gap) }
        val boardBelow = board != null && !board.isEmpty && board.centerY > area.centerY
        val order = if (boardBelow) WARNING_CORNERS.sortedBy { !it.top } else WARNING_CORNERS
        val free = order.filter { c -> keepOut.none { row(c, area, width, height, scale).intersects(it) } }
        val corner = free.firstOrNull { c -> watermark == null || !row(c, area, width, height, scale).intersects(watermark) }
            ?: free.firstOrNull() ?: order.first()
        val box = row(corner, area, width, height, scale)
        return Placed(VideoChip(text, VideoChip.Kind.CHECK), box.x, box.y, width, height, fontSize, family)
    }

    /** The corners of the warning label, in the order of choice: the bottom first (the author, 2026-12-18). */
    private val WARNING_CORNERS = listOf(Corner.BOTTOM_LEFT, Corner.BOTTOM_RIGHT, Corner.TOP_LEFT, Corner.TOP_RIGHT)

    /** For each chip: the pill box, then its text. [board] as in [place]. */
    fun events(chips: List<VideoChip>, area: Rectangle2D.Double, scale: Double = 1.0, board: Rectangle2D? = null): List<String> =
        eventsOf(place(chips, area, scale, board))

    /** The ASS events of chips that have their boxes: for each, the pill box, then its text. */
    fun eventsOf(placed: List<Placed>): List<String> = placed.flatMap { box ->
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
