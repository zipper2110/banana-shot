package org.litvin.export.narrator

import org.litvin.export.scoreboard.BoardPlacement
import org.litvin.export.scoreboard.Corners
import org.litvin.export.scoreboard.INTER
import org.litvin.export.scoreboard.INTER_BLACK
import org.litvin.export.scoreboard.SceneItem
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardFonts
import org.litvin.export.scoreboard.TextAnchor
import org.litvin.export.scoreboard.WHITE
import org.litvin.export.scoreboard.centered
import org.litvin.narration.NarrationLine
import org.litvin.scoring.NarratorPopupStyle
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardSettingsV1
import kotlin.math.max

/**
 * The pop-up of a narrator line (B-71): its parts, in the drawing order, and its size. One unit is one pixel of a 1080p
 * frame. [place] gives the place in a frame.
 */
class NarratorPopup private constructor(val parts: List<AnimatedPart>, val width: Double, val height: Double, private val style: NarratorPopupStyle) {
    /** True when the animation of a part plays at the time of [clock]. */
    fun isMoving(clock: MotionClock): Boolean = parts.any { it.motion.isMoving(clock) }

    /**
     * The place of the pop-up in a frame. The bar is at the bottom left, and the card is at the right side. The pop-up
     * goes to a different corner when the scoreboard is there ([board]).
     */
    fun place(board: ScoreboardPosition, x: Double, y: Double, width: Double, height: Double): BoardPlacement {
        val scale = frameScale(width, height)
        val fullWidth = this.width * scale
        val fullHeight = this.height * scale
        val margin = MARGIN * scale
        return when (style) {
            NarratorPopupStyle.TV_BAR -> {
                val top = board == ScoreboardPosition.BOTTOM_LEFT
                BoardPlacement(x + margin, if (top) y + margin else y + height - margin - fullHeight, scale)
            }
            NarratorPopupStyle.NUMBER_CARD -> {
                val left = onLeft(board)
                BoardPlacement(if (left) x + margin else x + width - margin - fullWidth, y + height - CARD_BOTTOM * scale - fullHeight, scale)
            }
        }
    }

    fun events(place: BoardPlacement, clock: MotionClock?): List<String> = parts.flatMap { AnimatedPartAss.events(it, place, clock) }

    companion object {
        private const val MARGIN = 60.0
        private const val CARD_BOTTOM = 220.0

        private const val BAR_WIDTH = 12.0
        private const val BAR_PAD = 28.0
        private const val TITLE_HEIGHT = 76.0
        private const val DETAIL_HEIGHT = 46.0
        private const val MAX_BAR_TEXT = 1100.0

        private const val CARD_WIDTH = 410.0
        private const val CARD_PAD = 30.0
        private const val CARD_RADIUS = 18.0
        private const val CARD_LINE = 10.0
        private const val CARD_TEXT_LINE = 40.0

        /** A portrait video is narrow, so its width also limits the size. */
        private fun frameScale(width: Double, height: Double) = minOf(height, width) / ScoreboardAss.REFERENCE_HEIGHT

        private fun onLeft(board: ScoreboardPosition) = board == ScoreboardPosition.BOTTOM_RIGHT

        /** The pop-up of [line] in the style, the font and the colors of [settings]. */
        fun of(line: NarrationLine, settings: ScoreboardSettingsV1, player1Rgb: Int, player2Rgb: Int): NarratorPopup {
            val rgb = when {
                !settings.showPlayerColors -> NarratorTag.NEUTRAL_RGB
                line.player == 1 -> player1Rgb
                line.player == 2 -> player2Rgb
                else -> NarratorTag.NEUTRAL_RGB
            }
            return ScoreboardFonts.withChosenFamily(settings.font.family) {
                when (settings.narratorPopup) {
                    NarratorPopupStyle.TV_BAR -> bar(line, rgb)
                    NarratorPopupStyle.NUMBER_CARD -> card(line, rgb, onLeft(settings.position))
                }
            }
        }

        private fun size(em: Double, font: String = INTER) = ScoreboardFonts.face(font, true).let { ScoreboardFonts.assSize(it.family, it.bold, em) }

        private fun label(x: Double, y: Double, text: String, em: Double, rgb: Int, maxWidth: Double, font: String = INTER, anchor: TextAnchor = TextAnchor.MIDDLE_LEFT, opacity: Double = 1.0) =
            centered(x, y, text, font, size(em, font), rgb, anchor, opacity = opacity, maxWidth = maxWidth)

        private fun drawnWidth(label: SceneItem.Label) = ScoreboardFonts.textWidth(label.text, label.font, label.bold, label.size, label.spacing)

        /** The TV bar: the title opens from the left, and then the second line opens under it. */
        private fun bar(line: NarrationLine, rgb: Int): NarratorPopup {
            val title = label(BAR_WIDTH + BAR_PAD, TITLE_HEIGHT / 2, line.text, 48.0, WHITE, MAX_BAR_TEXT)
            val titleWidth = BAR_WIDTH + BAR_PAD * 2 + drawnWidth(title)
            val detail = line.detail?.takeIf { it.isNotBlank() }?.let {
                label(BAR_WIDTH + BAR_PAD, TITLE_HEIGHT + DETAIL_HEIGHT / 2, it, 27.0, NarratorTag.DARK_TEXT, MAX_BAR_TEXT)
            }
            val height = TITLE_HEIGHT + if (detail != null) DETAIL_HEIGHT else 0.0
            val first = AnimatedPart(
                listOf(
                    SceneItem.Box(0.0, 0.0, BAR_WIDTH, height, rgb),
                    SceneItem.Box(BAR_WIDTH, 0.0, titleWidth - BAR_WIDTH, TITLE_HEIGHT, NarratorTag.DARK_RGB, NarratorTag.DARK_OPACITY),
                    title,
                ),
                PartMotion(clip = PartRect(0.0, 0.0, titleWidth, height), wipeMs = 450, fadeOutMs = 300),
            )
            if (detail == null) return NarratorPopup(listOf(first), titleWidth, height, NarratorPopupStyle.TV_BAR)
            val detailWidth = BAR_PAD * 2 + drawnWidth(detail)
            val second = AnimatedPart(
                listOf(SceneItem.Box(BAR_WIDTH, TITLE_HEIGHT, detailWidth, DETAIL_HEIGHT, WHITE), detail),
                PartMotion(clip = PartRect(BAR_WIDTH, TITLE_HEIGHT, detailWidth, DETAIL_HEIGHT), wipeDelayMs = 180, wipeMs = 350, fadeOutMs = 300),
            )
            return NarratorPopup(listOf(first, second), max(titleWidth, BAR_WIDTH + detailWidth), height, NarratorPopupStyle.TV_BAR)
        }

        /** The number card: it slides in from the side of the video, and the number grows. */
        private fun card(line: NarrationLine, rgb: Int, left: Boolean): NarratorPopup {
            val inner = CARD_WIDTH - 2 * CARD_PAD
            val value = line.value
            val textEm = if (value != null) 31.0 else 42.0
            val rowHeight = if (value != null) CARD_TEXT_LINE else CARD_TEXT_LINE * 1.3
            val rows = wrap(cardText(line), inner) { ScoreboardFonts.textWidth(it, INTER, true, size(textEm)) }
            var y = CARD_PAD
            val texts = mutableListOf<SceneItem>()
            var number: SceneItem.Label? = null
            if (value != null) {
                val capHeight = 100.0
                number = label(CARD_WIDTH / 2, y + capHeight / 2, value, 138.0, WHITE, inner, INTER_BLACK, TextAnchor.CENTER)
                y += capHeight + 22.0
            }
            rows.forEach { row ->
                texts += label(CARD_WIDTH / 2, y + rowHeight / 2, row, textEm, WHITE, inner, anchor = TextAnchor.CENTER)
                y += rowHeight
            }
            line.detail?.takeIf { it.isNotBlank() }?.let {
                texts += label(CARD_WIDTH / 2, y + 20.0, it, 25.0, WHITE, inner, anchor = TextAnchor.CENTER, opacity = 0.75)
                y += 38.0
            }
            val height = y + 20.0 + CARD_LINE
            val card = listOf(
                SceneItem.Box(0.0, 0.0, CARD_WIDTH, height, NarratorTag.DARK_RGB, NarratorTag.DARK_OPACITY, Corners.all(CARD_RADIUS)),
                SceneItem.Box(CARD_RADIUS, height - CARD_LINE, CARD_WIDTH - 2 * CARD_RADIUS, CARD_LINE, rgb, 1.0, Corners(5.0, 5.0, 0.0, 0.0)),
            )
            val slide = PartMotion(dx = (CARD_WIDTH + MARGIN) * if (left) -1 else 1, moveMs = 400, fadeOutMs = 300)
            val parts = listOfNotNull(
                AnimatedPart(card + texts, slide),
                number?.let { AnimatedPart(listOf(it), slide.copy(popFrom = 0.4, popDelayMs = 250, popMs = 300)) },
            )
            return NarratorPopup(parts, CARD_WIDTH, height, NarratorPopupStyle.NUMBER_CARD)
        }

        /** The text under the number. "5 points in a row" gives "points in a row", because the card has the 5 above it. */
        private fun cardText(line: NarrationLine): String {
            val value = line.value ?: return line.text
            val rest = line.text.removePrefix(value).trim()
            return if (line.text.startsWith(value) && rest.isNotEmpty()) rest else line.text
        }

        /** [text] in one or two rows. A text with no spaces, for example in Japanese, stays in one row. */
        internal fun wrap(text: String, maxWidth: Double, width: (String) -> Double): List<String> {
            val words = text.split(' ')
            if (words.size < 2 || width(text) <= maxWidth) return listOf(text)
            // The best break gives the shortest long row.
            val at = (1 until words.size).minBy { max(width(words.take(it).joinToString(" ")), width(words.drop(it).joinToString(" "))) }
            return listOf(words.take(at).joinToString(" "), words.drop(at).joinToString(" "))
        }
    }
}
