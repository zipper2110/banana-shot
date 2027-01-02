package org.litvin.export.narrator

import org.litvin.export.scoreboard.Corners
import org.litvin.export.scoreboard.INTER
import org.litvin.export.scoreboard.INTER_BLACK
import org.litvin.export.scoreboard.SceneItem
import org.litvin.export.scoreboard.ScoreboardBadge
import org.litvin.export.scoreboard.ScoreboardFonts
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.export.scoreboard.TextAnchor
import org.litvin.export.scoreboard.WHITE
import org.litvin.export.scoreboard.centered
import org.litvin.narration.NarrationLine
import org.litvin.scoring.NarratorTagStyle
import org.litvin.scoring.ScoreboardPosition
import kotlin.math.max

/** Adds the tag of the narrator (B-71) to a scoreboard. The tag is on the side of the board away from the video edge. */
internal object NarratorTag {
    /** The color of a number when the line is for the two players, or when the board shows no player colors. */
    const val NEUTRAL_RGB = 0xFFD23E
    const val DARK_RGB = 0x0A0E0C
    const val DARK_OPACITY = 0.94
    const val DARK_TEXT = 0x111111
    private const val GOOD_RGB = 0x5BE38F
    private const val MOVE_MS = 400L
    private const val FADE_MS = 250L

    private const val STRIP_HEIGHT = 46.0
    private const val STRIP_PAD = 22.0
    private const val FLAG_HEIGHT = 44.0
    private const val FLAG_PAD = 18.0
    private const val FLAG_RADIUS = 8.0
    private const val BOX_HEIGHT = 40.0
    private const val BOX_GAP = 8.0
    private const val BOX_RADIUS = 8.0
    private const val BOX_PAD = 16.0
    private const val SPACING = 1.5

    /** The motion of the small tab ([NarratorTagStyle.TAB]). [ScoreboardBadge] draws it in the row of the badges. */
    val TAB_MOTION = PartMotion(fadeInMs = FADE_MS)

    /** The text and the number in one line, for the small tab. */
    fun oneLine(line: NarrationLine): String = listOfNotNull(line.text, line.value).joinToString(" ")

    /**
     * [board] with the tag of [line]. [playerRgb] is the color of the player, or null. [rowY] is the middle of the row of
     * the player on the board.
     */
    fun add(
        board: ScoreboardScene,
        line: NarrationLine,
        style: NarratorTagStyle,
        position: ScoreboardPosition,
        accentRgb: Int,
        playerRgb: Int?,
        rowY: Double,
    ): ScoreboardScene {
        val right = position == ScoreboardPosition.TOP_RIGHT || position == ScoreboardPosition.BOTTOM_RIGHT
        val bottom = position == ScoreboardPosition.BOTTOM_LEFT || position == ScoreboardPosition.BOTTOM_RIGHT
        return when (style) {
            NarratorTagStyle.TAB -> board
            NarratorTagStyle.STRIP -> strip(board, line, right, bottom, accentRgb)
            NarratorTagStyle.FLAG -> flag(board, line, right, accentRgb, rowY)
            NarratorTagStyle.BOX -> box(board, line, right, bottom, playerRgb)
        }
    }

    /** The libass size of a text with the em size [em]. */
    private fun size(em: Double, font: String = INTER) = ScoreboardFonts.face(font, true).let { ScoreboardFonts.assSize(it.family, it.bold, em) }

    private fun width(text: String, size: Double, spacing: Double = SPACING, font: String = INTER) =
        ScoreboardFonts.textWidth(text, font, true, size, spacing)

    /** [board] and a part of [width] × [height] at the edge of the board. */
    private fun stacked(
        board: ScoreboardScene,
        right: Boolean,
        bottom: Boolean,
        width: Double,
        height: Double,
        gap: Double,
        part: (x: Double, y: Double) -> AnimatedPart,
    ): ScoreboardScene {
        val full = max(board.width, width)
        val boardX = if (right) full - board.width else 0.0
        val boardY = if (bottom) height + gap else 0.0
        return ScoreboardScene(
            width = full,
            height = board.height + gap + height,
            items = board.items.map { it.moved(boardX, boardY) },
            part = part(if (right) full - width else 0.0, if (bottom) 0.0 else board.height + gap),
        )
    }

    private fun strip(board: ScoreboardScene, line: NarrationLine, right: Boolean, bottom: Boolean, rgb: Int): ScoreboardScene {
        val textSize = size(22.0)
        val value = line.value.orEmpty()
        val natural = STRIP_PAD * 2 + width(line.text, textSize) + if (value.isEmpty()) 0.0 else 24.0 + width(value, textSize, 0.0)
        val stripWidth = max(board.width, natural)
        val textRgb = ScoreboardBadge.textRgbOn(rgb)
        return stacked(board, right, bottom, stripWidth, STRIP_HEIGHT, 0.0) { x, y ->
            val corners = if (bottom) Corners(10.0, 10.0, 0.0, 0.0) else Corners(0.0, 0.0, 10.0, 10.0)
            val middle = y + STRIP_HEIGHT / 2
            val items = mutableListOf<SceneItem>(SceneItem.Box(x, y, stripWidth, STRIP_HEIGHT, rgb, 1.0, corners))
            items += centered(x + STRIP_PAD, middle, line.text, INTER, textSize, textRgb, TextAnchor.MIDDLE_LEFT, spacing = SPACING)
            if (value.isNotEmpty()) items += centered(x + stripWidth - STRIP_PAD, middle, value, INTER, textSize, textRgb, TextAnchor.MIDDLE_RIGHT)
            // The strip slides out of the board. The clip area hides it behind the board, which is a little transparent.
            AnimatedPart(
                items,
                PartMotion(
                    dy = if (bottom) STRIP_HEIGHT else -STRIP_HEIGHT, moveMs = MOVE_MS,
                    clip = PartRect(x, y, stripWidth, STRIP_HEIGHT),
                ),
            )
        }
    }

    private fun flag(board: ScoreboardScene, line: NarrationLine, right: Boolean, rgb: Int, rowY: Double): ScoreboardScene {
        val textSize = size(21.0)
        val value = line.value.orEmpty()
        val textWidth = width(line.text, textSize)
        val valueWidth = if (value.isEmpty()) 0.0 else width(value, textSize, 0.0) + 2 * FLAG_PAD - 4
        val flagWidth = FLAG_PAD * 2 + textWidth + valueWidth
        val textRgb = ScoreboardBadge.textRgbOn(rgb)
        val x = if (right) 0.0 else board.width
        val y = (rowY - FLAG_HEIGHT / 2).coerceIn(0.0, max(0.0, board.height - FLAG_HEIGHT))
        val middle = y + FLAG_HEIGHT / 2
        val corners = if (right) Corners(FLAG_RADIUS, 0.0, 0.0, FLAG_RADIUS) else Corners(0.0, FLAG_RADIUS, FLAG_RADIUS, 0.0)
        val items = mutableListOf<SceneItem>(SceneItem.Box(x, y, flagWidth, FLAG_HEIGHT, rgb, 1.0, corners))
        items += centered(x + FLAG_PAD, middle, line.text, INTER, textSize, textRgb, TextAnchor.MIDDLE_LEFT, spacing = SPACING)
        if (value.isNotEmpty()) {
            val valueX = x + flagWidth - valueWidth
            items += SceneItem.Box(valueX, y + 9, 2.0, FLAG_HEIGHT - 18, textRgb, 0.35)
            items += centered(valueX + valueWidth / 2, middle, value, INTER, textSize, textRgb, TextAnchor.CENTER)
        }
        return ScoreboardScene(
            width = board.width + flagWidth,
            height = board.height,
            items = board.items.map { it.moved(if (right) flagWidth else 0.0, 0.0) },
            part = AnimatedPart(
                items,
                PartMotion(dx = if (right) flagWidth else -flagWidth, moveMs = MOVE_MS, clip = PartRect(x, y, flagWidth, FLAG_HEIGHT)),
            ),
        )
    }

    private fun box(board: ScoreboardScene, line: NarrationLine, right: Boolean, bottom: Boolean, playerRgb: Int?): ScoreboardScene {
        val textSize = size(20.0)
        val valueSize = size(24.0, INTER_BLACK)
        val value = line.value.orEmpty()
        val rgb = playerRgb ?: NEUTRAL_RGB
        // Without a number, a bar shows the color of the player.
        val bar = if (value.isEmpty() && playerRgb != null) 12.0 else 0.0
        val valueWidth = if (value.isEmpty()) 0.0 else max(BOX_HEIGHT, width(value, valueSize, 0.0, INTER_BLACK) + 20.0)
        val boxWidth = bar + BOX_PAD + width(line.text, textSize) + BOX_PAD + valueWidth
        return stacked(board, right, bottom, boxWidth, BOX_HEIGHT, BOX_GAP) { x, y ->
            val middle = y + BOX_HEIGHT / 2
            val items = mutableListOf<SceneItem>(SceneItem.Box(x, y, boxWidth, BOX_HEIGHT, DARK_RGB, DARK_OPACITY, Corners.all(BOX_RADIUS)))
            if (bar > 0) items += SceneItem.Box(x, y, bar, BOX_HEIGHT, rgb, 1.0, Corners(BOX_RADIUS, 0.0, 0.0, BOX_RADIUS))
            val textRgb = if (line.good) GOOD_RGB else WHITE
            items += centered(x + bar + BOX_PAD, middle, line.text, INTER, textSize, textRgb, TextAnchor.MIDDLE_LEFT, spacing = SPACING)
            if (value.isNotEmpty()) {
                val valueX = x + boxWidth - valueWidth
                items += SceneItem.Box(valueX, y, valueWidth, BOX_HEIGHT, rgb, 1.0, Corners(0.0, BOX_RADIUS, BOX_RADIUS, 0.0))
                items += centered(valueX + valueWidth / 2, middle, value, INTER_BLACK, valueSize, ScoreboardBadge.textRgbOn(rgb), TextAnchor.CENTER)
            }
            AnimatedPart(items, PartMotion(dy = if (bottom) 10.0 else -10.0, moveMs = FADE_MS, fadeInMs = FADE_MS))
        }
    }
}
