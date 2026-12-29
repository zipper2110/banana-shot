package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2AL
import org.litvin.i18n.tr
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.FontMetrics
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Rectangle

/** The actions of a gap row (A92). */
internal enum class ReviewGapAction {
    PLAY,
    ADD,
    CLOSE;

    val text: String
        get() = when (this) {
            PLAY -> tr("detect.review.gap.play")
            ADD -> tr("detect.review.gap.add")
            CLOSE -> tr("detect.review.gap.close")
        }

    val tip: String
        get() = when (this) {
            PLAY -> tr("detect.review.gap.playTip")
            ADD -> trUndo("detect.review.gap.addTip")
            CLOSE -> tr("detect.review.gap.closeTip")
        }
}

/**
 * The card of a row to check in the review list: a possible point, a point that a rule removed, a long gap, or a row of
 * label mode (the user, 2026-12-27, design/review-possible-point/final.html). A rounded card with a round play button
 * at the left. Line 1: the title and the length. Line 2: the start time and the reason; it wraps. Under them the two
 * buttons in one line, or one below the other when they do not fit. The selected card has a lime frame, a filled main
 * button, and the keys of the two buttons.
 *
 * The height of a card does not change with the selection: the choice of one line or two lines of buttons uses the
 * widths with the keys. So the list keeps its row heights, its scroll place and its selection.
 */
internal object ReviewGapRows {
    /** The space around the card in its list cell. */
    const val CELL_Y = 7
    const val CELL_X = 8
    const val BORDER = 1
    const val PAD = 10
    const val ARC = 16
    const val DISC = 28
    const val DISC_GAP = 9
    const val HEAD_GAP = 9
    const val LINE = 16
    const val BUTTON_HEIGHT = 28
    const val BUTTON_GAP = 8
    const val BUTTON_PAD = 7
    const val BUTTON_ARC = 8
    const val ICON = 14
    const val ICON_GAP = 5
    const val KEY_HEIGHT = 16
    const val KEY_PAD = 4
    const val KEY_ARC = 6

    val TITLE_FONT: Font get() = UiKit.font(13f, UiKit.Weight.BOLD)
    val TEXT_FONT: Font get() = UiKit.font(12f)
    val BUTTON_FONT: Font get() = UiKit.font(12.5f, UiKit.Weight.SEMIBOLD)
    val KEY_FONT: Font get() = UiKit.font(10f, UiKit.Weight.SEMIBOLD)

    /**
     * The texts of a card: [title] and [length] in line 1, [time] and [why] in line 2, the texts of the two buttons,
     * and the names of their keys ([addKey], [closeKey]).
     */
    data class Card(
        val title: String,
        val length: String,
        val time: String,
        val why: String,
        val add: String,
        val close: String,
        val addKey: String,
        val closeKey: String,
    ) {
        /** The name of the card for a screen reader. */
        val accessibleName: String get() = "$title, $length. $time, $why"

        fun text(action: ReviewGapAction): String = when (action) {
            ReviewGapAction.PLAY -> ReviewGapAction.PLAY.text
            ReviewGapAction.ADD -> add
            ReviewGapAction.CLOSE -> close
        }

        fun key(action: ReviewGapAction): String = if (action == ReviewGapAction.ADD) addKey else closeKey
    }

    /** A piece of line 1: a word of the title, or the [muted] length with the small font. */
    data class Piece(val text: String, val muted: Boolean)

    /** The places of the parts of a card in its cell. [buttons]: the play button and the two buttons. */
    data class Layout(
        val card: Rectangle,
        val titleLines: List<List<Piece>>,
        val textLines: List<String>,
        val textX: Int,
        val textY: Int,
        val buttons: List<Pair<ReviewGapAction, Rectangle>>,
        val stacked: Boolean,
    ) {
        /** The height of the list cell. */
        val height: Int get() = card.y + card.height + CELL_Y
    }

    /** The metrics of a font: the picture and the hit test of the list use the same metrics. */
    fun interface Measure {
        fun of(font: Font): FontMetrics
    }

    private val ACTIONS = listOf(ReviewGapAction.ADD, ReviewGapAction.CLOSE)

    /** The layout of [card] in a cell of [width] px. [selected]: the buttons show their keys. */
    fun layout(card: Card, width: Int, measure: Measure, selected: Boolean): Layout {
        val cardWidth = (width - 2 * CELL_X).coerceAtLeast(120)
        val inner = cardWidth - 2 * (BORDER + PAD)
        val textWidth = (inner - DISC - DISC_GAP).coerceAtLeast(40)
        val titleLines = titleLines(card, textWidth, measure)
        // The reason of a text with no spaces (Japanese, Chinese) wraps at any character, also right after the time
        val textLines = wrap(words("${card.time} · ") + words(card.why), measure.of(TEXT_FONT), textWidth)
        val textHeight = (titleLines.size + textLines.size) * LINE
        val head = maxOf(DISC, textHeight)
        val left = CELL_X + BORDER + PAD
        val top = CELL_Y + BORDER + PAD
        val stacked = ACTIONS.sumOf { buttonWidth(card, it, true, measure) } + BUTTON_GAP > inner
        val buttonsY = top + head + HEAD_GAP
        val boxes = if (stacked) {
            // A text is never cut: the buttons go one below the other, each with the full width
            ACTIONS.mapIndexed { index, action -> action to Rectangle(left, buttonsY + index * (BUTTON_HEIGHT + BUTTON_GAP), inner, BUTTON_HEIGHT) }
        } else {
            // The two columns share the free space, as the "auto auto" grid of the design
            val widths = ACTIONS.map { buttonWidth(card, it, selected, measure) }
            val first = widths[0] + (inner - BUTTON_GAP - widths.sum()) / 2
            listOf(
                ReviewGapAction.ADD to Rectangle(left, buttonsY, first, BUTTON_HEIGHT),
                ReviewGapAction.CLOSE to Rectangle(left + first + BUTTON_GAP, buttonsY, inner - first - BUTTON_GAP, BUTTON_HEIGHT),
            )
        }
        val buttonsHeight = if (stacked) 2 * BUTTON_HEIGHT + BUTTON_GAP else BUTTON_HEIGHT
        val cardHeight = 2 * (BORDER + PAD) + head + HEAD_GAP + buttonsHeight
        val disc = Rectangle(left, top + (head - DISC) / 2, DISC, DISC)
        return Layout(
            card = Rectangle(CELL_X, CELL_Y, cardWidth, cardHeight),
            titleLines = titleLines,
            textLines = textLines,
            textX = left + DISC + DISC_GAP,
            textY = top + (head - textHeight) / 2,
            buttons = listOf(ReviewGapAction.PLAY to disc) + boxes,
            stacked = stacked,
        )
    }

    /** The width of the button of [action]: the icon, the text, and the key when [withKey]. */
    private fun buttonWidth(card: Card, action: ReviewGapAction, withKey: Boolean, measure: Measure): Int {
        val text = measure.of(BUTTON_FONT).stringWidth(card.text(action))
        val key = if (withKey) ICON_GAP + keyWidth(measure.of(KEY_FONT), card.key(action)) else 0
        return 2 * BUTTON_PAD + ICON + ICON_GAP + text + key
    }

    private fun keyWidth(metrics: FontMetrics, key: String) = metrics.stringWidth(key) + 2 * KEY_PAD + 2

    /** Line 1: the words of the title, then " · " and the length (muted). The length does not break. */
    private fun titleLines(card: Card, width: Int, measure: Measure): List<List<Piece>> {
        val bold = measure.of(TITLE_FONT)
        val small = measure.of(TEXT_FONT)
        val lines = ArrayList<MutableList<Piece>>()
        var used = 0
        fun put(piece: Piece) {
            val metrics = if (piece.muted) small else bold
            if (lines.isEmpty() || (used > 0 && used + metrics.stringWidth(piece.text.trimEnd()) > width)) {
                lines += mutableListOf<Piece>()
                used = 0
            }
            val shown = if (used == 0) piece.copy(text = piece.text.trimStart()) else piece
            lines.last() += shown
            used += metrics.stringWidth(shown.text)
        }
        words(card.title.trim()).forEach { put(Piece(it, false)) }
        put(Piece(" · ${card.length}", true))
        return lines.map { line -> line.mapIndexed { index, piece -> if (index == line.lastIndex) piece.copy(text = piece.text.trimEnd()) else piece } }
    }

    /** The words of [text] with their spaces, or its characters for a text with no spaces (Japanese, Chinese). */
    private fun words(text: String): List<String> =
        if (' ' in text) text.split(' ').let { parts -> parts.mapIndexed { i, word -> if (i < parts.lastIndex) "$word " else word } } else text.map(Char::toString)

    /**
     * The lines of the [words] (each with its space) in [width] px. A word
     * that is wider than a line (a Japanese or Chinese text after the time) wraps at any character.
     */
    private fun wrap(words: List<String>, metrics: FontMetrics, width: Int): List<String> {
        val lines = ArrayList<String>()
        var line = ""
        val pieces = words.flatMap { word ->
            if (metrics.stringWidth(word.trimEnd()) <= width) listOf(word) else word.map(Char::toString)
        }
        pieces.forEach { word ->
            if (line.isNotEmpty() && metrics.stringWidth((line + word).trimEnd()) > width) {
                lines += line.trimEnd()
                line = ""
            }
            line += word
        }
        if (line.isNotBlank()) lines += line.trimEnd()
        return lines
    }

    /** Paints [card] with its [layout] in a cell of [width] x [height]. */
    fun paint(g: Graphics, card: Card, layout: Layout, width: Int, height: Int, selected: Boolean) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = Palette.PANEL
            g2.fillRect(0, 0, width, height)
            val box = layout.card
            g2.color = Palette.YELLOW_CARD
            g2.fillRoundRect(box.x, box.y, box.width, box.height, ARC, ARC)
            g2.color = if (selected) Palette.LIME_LINE else Palette.YELLOW_CARD_LINE
            g2.drawRoundRect(box.x, box.y, box.width - 1, box.height - 1, ARC, ARC)
            layout.buttons.forEach { (action, rect) ->
                if (action == ReviewGapAction.PLAY) {
                    paintPlay(g2, rect)
                } else {
                    paintButton(g2, rect, card.text(action), card.key(action).takeIf { selected }, action == ReviewGapAction.ADD, selected)
                }
            }
            val bold = g2.getFontMetrics(TITLE_FONT)
            layout.titleLines.forEachIndexed { index, line ->
                val baseline = layout.textY + index * LINE + baseline(bold)
                var x = layout.textX
                line.forEach { piece ->
                    g2.font = if (piece.muted) TEXT_FONT else TITLE_FONT
                    g2.color = if (piece.muted) Palette.YELLOW_MUTED else Palette.YELLOW_TEXT
                    g2.drawString(piece.text, x, baseline)
                    x += g2.fontMetrics.stringWidth(piece.text)
                }
            }
            g2.font = TEXT_FONT
            g2.color = Palette.YELLOW_MUTED
            val top = layout.textY + layout.titleLines.size * LINE
            layout.textLines.forEachIndexed { index, line ->
                g2.drawString(line, layout.textX, top + index * LINE + baseline(g2.fontMetrics))
            }
        } finally {
            g2.dispose()
        }
    }

    /** The baseline of a text of [metrics] in a line of [LINE] px. */
    private fun baseline(metrics: FontMetrics) = (LINE - metrics.ascent - metrics.descent) / 2 + metrics.ascent

    private fun paintPlay(g2: Graphics2D, rect: Rectangle) {
        g2.color = Palette.YELLOW
        g2.fillOval(rect.x, rect.y, rect.width, rect.height)
        // The play triangle, 1 px right of the middle, as in the design
        val cx = rect.x + rect.width / 2 + 1
        val cy = rect.y + rect.height / 2
        g2.color = Palette.ON_LIGHT
        g2.fillPolygon(intArrayOf(cx - 4, cx + 5, cx - 4), intArrayOf(cy - 5, cy, cy + 5), 3)
    }

    private fun paintButton(g2: Graphics2D, rect: Rectangle, text: String, key: String?, main: Boolean, selected: Boolean) {
        val filled = main && selected
        val ink: Color = when {
            filled -> Palette.ON_LIME
            main -> Palette.LIME
            else -> Palette.FG
        }
        when {
            filled -> {
                g2.color = Palette.LIME_FILL
                g2.fillRoundRect(rect.x, rect.y, rect.width, rect.height, BUTTON_ARC, BUTTON_ARC)
            }
            main -> {
                g2.color = Palette.LIME
                g2.drawRoundRect(rect.x, rect.y, rect.width - 1, rect.height - 1, BUTTON_ARC, BUTTON_ARC)
            }
            else -> {
                g2.color = Palette.OVERLAY
                g2.fillRoundRect(rect.x, rect.y, rect.width, rect.height, BUTTON_ARC, BUTTON_ARC)
                g2.color = Palette.CARD_QUIET_LINE
                g2.drawRoundRect(rect.x, rect.y, rect.width - 1, rect.height - 1, BUTTON_ARC, BUTTON_ARC)
            }
        }
        val font = g2.getFontMetrics(BUTTON_FONT)
        val keyFont = g2.getFontMetrics(KEY_FONT)
        val keyWidth = key?.let { keyWidth(keyFont, it) } ?: 0
        val content = ICON + ICON_GAP + font.stringWidth(text) + (if (key != null) ICON_GAP + keyWidth else 0)
        var x = rect.x + (rect.width - content) / 2
        val middle = rect.y + rect.height / 2
        val icon = UiKit.icon(if (main) Material2AL.CHECK else Material2AL.CLOSE, ICON, ink)
        icon.paintIcon(null, g2, x, middle - icon.iconHeight / 2)
        x += ICON + ICON_GAP
        g2.font = BUTTON_FONT
        g2.color = ink
        g2.drawString(text, x, middle + (font.ascent - font.descent) / 2)
        x += font.stringWidth(text)
        if (key != null) {
            x += ICON_GAP
            g2.color = if (filled) Palette.ON_LIME_KEY_LINE else Palette.CARD_KEY_LINE
            g2.stroke = BasicStroke(1f)
            g2.drawRoundRect(x, middle - KEY_HEIGHT / 2, keyWidth - 1, KEY_HEIGHT - 1, KEY_ARC, KEY_ARC)
            g2.font = KEY_FONT
            g2.color = ink
            g2.drawString(key, x + 1 + KEY_PAD, middle + (keyFont.ascent - keyFont.descent) / 2)
        }
    }
}
