package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.i18n.tr
import org.litvin.points.PointV1
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.Color
import java.awt.Font
import java.awt.FontMetrics
import java.awt.Graphics
import java.awt.Rectangle
import javax.swing.Icon

/**
 * The review list of an Advanced result grouped by games (the user, 2026-12-30, design/review-games/games-list.html).
 * A game starts where the detected server changes ([ReviewGameFit]). A game whose winners end it at the change of the
 * server "fits": it is closed and green, and it shows no rows to check. The other games are open and yellow, or gray
 * when no check is possible (for example the last game of the video).
 */
internal object ReviewGameGroups {
    /** A game of the list. [key]: the id of its first point; it names the open choice of the user. [number] counts from 1. */
    data class Group(val key: String, val number: Int, val game: ReviewGameFit.Game) {
        val fits: Boolean get() = game.state == ReviewGameFit.State.FITS

        /** The user typed the score in this game ([ReviewGameFit.Reason.SCORE_SET]): the app does not check it. */
        val scoreSet: Boolean get() = game.state == ReviewGameFit.State.NOT_CHECKED && game.reason == ReviewGameFit.Reason.SCORE_SET

        /**
         * The manager (2026-12-30): the game needs no look. It fits, or the user typed its score: no warning, no suspect,
         * no row to check, it is closed, and its points are accepted with the game.
         */
        val done: Boolean get() = fits || scoreSet
    }

    /** The games of the list, and the game of each point. */
    class Layout(val groups: List<Group>, private val index: Map<String, Int>) {
        /** The game of the point [id], or null when the list has no such point. */
        fun groupOf(id: String): Group? = index[id]?.let(groups::getOrNull)

        /** The ids of the points of [group], in list order. */
        fun idsOf(group: Group): List<String> = index.filterValues { it == group.number - 1 }.keys.toList()
    }

    /**
     * The games of the points [ids] (list order). A point goes into the game of [games] that has it. A point that no game
     * has goes into the game of the point before it, or into the first game. Games with no point of [ids] do not show.
     */
    fun layout(ids: List<String>, games: List<ReviewGameFit.Game>): Layout {
        val gameOf = HashMap<String, Int>()
        games.forEachIndexed { index, game -> game.pointIds.forEach { gameOf.putIfAbsent(it, index) } }
        val raw = ArrayList<Int>()
        ids.forEach { id -> raw += gameOf[id] ?: raw.lastOrNull() ?: ids.firstNotNullOfOrNull { gameOf[it] } ?: 0 }
        val used = raw.distinct().sorted()
        val groups = used.mapIndexed { number, game ->
            val first = ids[raw.indexOf(game)]
            Group(first, number + 1, games.getOrNull(game) ?: ReviewGameFit.Game(emptyList(), null, ReviewGameFit.State.NOT_CHECKED))
        }
        val index = LinkedHashMap<String, Int>()
        ids.forEachIndexed { i, id -> index[id] = used.indexOf(raw[i]) }
        return Layout(groups, index)
    }

    /**
     * The game of a row to check (a possible point, a removed point, a long gap) that starts at [startMs]: the game of the
     * first point that starts at that time or later, or the last game. [starts]: the start and the id of each point, in
     * list order.
     */
    fun groupAt(startMs: Long, starts: List<Pair<Long, String>>, layout: Layout): Group? =
        (starts.firstOrNull { it.first >= startMs } ?: starts.lastOrNull())?.let { layout.groupOf(it.second) }

    /**
     * The open games. With no choice of the user, a game that fits is closed and the other games are open. A choice of
     * the user stays while the state of the game stays the same: a game that starts to fit closes.
     */
    class Opened {
        private val choices = HashMap<String, Pair<ReviewGameFit.State, Boolean>>()

        fun isOpen(group: Group): Boolean =
            choices[group.key]?.takeIf { it.first == group.game.state }?.second ?: !group.done

        fun set(group: Group, open: Boolean) {
            choices[group.key] = group.game.state to open
        }
    }

    /** The keys of the games of [now] that fit, and that did not fit in [before] (the header says "Score fits now"). */
    fun nowFitting(before: Layout?, now: Layout): Set<String> {
        before ?: return emptySet()
        val was = before.groups.associate { it.key to it.fits }
        return now.groups.filter { it.fits && was[it.key] == false }.map { it.key }.toSet()
    }

    // ---- The mark "accepted with its game" ------------------------------------------------------------

    /**
     * The ids of the open automatic clips of the games that fit in [layout], or of the game [only]: the clips that
     * "Accept all points of this game" and the end of the review mark ([org.litvin.points.AutoMarkV1.gameAccepted]).
     */
    fun toAccept(layout: Layout, points: List<PointV1>, only: Group? = null): Set<String> =
        points.filter { point ->
            val mark = point.auto ?: return@filter false
            val group = layout.groupOf(point.id) ?: return@filter false
            !mark.checked && !mark.gameAccepted && group.done && (only == null || group.key == only.key)
        }.map { it.id }.toSet()

    /**
     * The manager (2026-12-30): the ids of the clips that lose the mark, because their game fitted in [before] and does
     * not fit [now] any more (a change of a winner, a server or a point). Else the review skips a game that needs a look.
     * A game that did not fit before keeps its marks: a change in the Points tab after the end of the review does not
     * open the review again.
     */
    fun toUnaccept(before: Layout?, now: Layout, points: List<PointV1>): Set<String> {
        before ?: return emptySet()
        return points.filter { point ->
            val mark = point.auto ?: return@filter false
            mark.gameAccepted && !mark.checked && before.groupOf(point.id)?.done == true && now.groupOf(point.id)?.done != true
        }.map { it.id }.toSet()
    }

    // ---- The message of a game to check ---------------------------------------------------------------

    /** A button of the message: its [text]; [main] has the accent look. */
    data class NoteButton(val text: String, val main: Boolean)

    /** The places of the parts of a message in its cell: the text lines and the buttons. */
    class NoteLayout(val lines: List<String>, val buttons: List<Rectangle>, val height: Int)

    private const val NOTE_X = 18
    private const val NOTE_Y = 8
    private const val NOTE_LINE = 17
    private const val NOTE_GAP = 6
    private const val NOTE_BUTTON_HEIGHT = 26
    private const val NOTE_BUTTON_PAD = 9
    private const val NOTE_ARC = 8
    val NOTE_FONT: Font get() = UiKit.font(12.5f)
    val NOTE_BUTTON_FONT: Font get() = UiKit.font(12.5f, UiKit.Weight.SEMIBOLD)

    /**
     * The layout of a message of a game to check in a cell of [width] px (the mockup: the text, then the buttons in one
     * line; a button that does not fit goes to the next line). [metrics] gives the metrics of a font.
     */
    fun noteLayout(text: String, buttons: List<NoteButton>, width: Int, metrics: (Font) -> FontMetrics): NoteLayout {
        val inner = (width - 2 * NOTE_X).coerceAtLeast(60)
        val lines = wrap(text, metrics(NOTE_FONT), inner)
        var y = NOTE_Y + lines.size * NOTE_LINE + NOTE_GAP
        var x = NOTE_X
        val font = metrics(NOTE_BUTTON_FONT)
        val boxes = buttons.map { button ->
            val w = (font.stringWidth(button.text) + 2 * NOTE_BUTTON_PAD).coerceAtMost(inner)
            if (x > NOTE_X && x + w > NOTE_X + inner) {
                x = NOTE_X
                y += NOTE_BUTTON_HEIGHT + NOTE_GAP
            }
            Rectangle(x, y, w, NOTE_BUTTON_HEIGHT).also { x += w + NOTE_GAP }
        }
        val bottom = if (boxes.isEmpty()) y else y + NOTE_BUTTON_HEIGHT
        return NoteLayout(lines, boxes, bottom + NOTE_Y + 2)
    }

    /** The lines of [text] in [width] px: at the spaces, or at any character for a text with no spaces. */
    private fun wrap(text: String, metrics: FontMetrics, width: Int): List<String> {
        val words = if (' ' in text) text.split(' ').map { "$it " } else text.map(Char::toString)
        val lines = ArrayList<String>()
        var line = ""
        words.forEach { word ->
            if (line.isNotEmpty() && metrics.stringWidth((line + word).trimEnd()) > width) {
                lines += line.trimEnd()
                line = ""
            }
            line += word
        }
        if (line.isNotBlank()) lines += line.trimEnd()
        return lines
    }

    /** Paints a message with its [layout] in a cell of [width] x [height]: a dark yellow band, the text and the buttons. */
    fun paintNote(g: Graphics, buttons: List<NoteButton>, layout: NoteLayout, width: Int, height: Int) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = Palette.GAME_NOTE_ROW
            g2.fillRect(0, 0, width, height)
            g2.color = Palette.YELLOW
            g2.fillRect(0, 0, EDGE, height)
            g2.font = NOTE_FONT
            g2.color = Palette.YELLOW_TEXT
            val text = g2.fontMetrics
            layout.lines.forEachIndexed { i, line ->
                g2.drawString(line, NOTE_X, NOTE_Y + i * NOTE_LINE + (NOTE_LINE + text.ascent - text.descent) / 2)
            }
            g2.font = NOTE_BUTTON_FONT
            val metrics = g2.fontMetrics
            buttons.zip(layout.buttons).forEach { (button, box) ->
                g2.color = Palette.RAISED
                g2.fillRoundRect(box.x, box.y, box.width, box.height, NOTE_ARC, NOTE_ARC)
                g2.color = if (button.main) Palette.LIME else Palette.LINE_5
                g2.drawRoundRect(box.x, box.y, box.width - 1, box.height - 1, NOTE_ARC, NOTE_ARC)
                g2.color = if (button.main) Palette.LIME else Palette.FG
                val shown = UiKit.ellipsize(button.text, NOTE_BUTTON_FONT, (box.width - 2 * NOTE_BUTTON_PAD).toFloat())
                g2.drawString(shown, box.x + (box.width - metrics.stringWidth(shown)) / 2, box.y + (box.height + metrics.ascent - metrics.descent) / 2)
            }
        } finally {
            g2.dispose()
        }
    }

    // ---- The header row ------------------------------------------------------------------------------

    const val HEIGHT = 46
    private const val EDGE = 4
    private const val PAD = 10
    private const val ARROW = 16
    private const val STATE_ICON = 14

    /**
     * The title of the header: "Game 3 · Dima 2–1", "Game 3 · Dima", or "Game 3". [mark]: the game end of the project
     * score after the last point of the game, or null; its games show when it has the winner of the game.
     */
    fun title(group: Group, name: (Int) -> String, mark: ReviewGameMarks.Mark? = null): String {
        // The user (2026-12-30): a game to check with a known winner says it: "Game 4 · Dima won it"
        group.game.gameWinner?.takeIf { group.game.state == ReviewGameFit.State.CHECK }?.let {
            return tr("review.games.titleWon", "number" to group.number, "name" to name(it))
        }
        // A game with a typed score: the score of the project after its last point ("Game 11 · Oksana 2–2")
        if (group.scoreSet && mark != null) {
            return tr("review.games.titleScore", "number" to group.number, "name" to name(mark.winner), "score" to "${mark.won}–${mark.lost}")
        }
        val winner = group.game.winner?.takeIf { group.fits } ?: return tr("review.games.title", "number" to group.number)
        val score = mark?.takeIf { it.winner == winner }?.let { "${it.won}–${it.lost}" }
        return if (score != null) {
            tr("review.games.titleScore", "number" to group.number, "name" to name(winner), "score" to score)
        } else {
            tr("review.games.titleWinner", "number" to group.number, "name" to name(winner))
        }
    }

    /** The second line of the header: "Oksana serves · 6 points", or "6 points" with no known server. */
    fun detail(group: Group, count: Int, name: (Int) -> String): String {
        val points = tr("review.games.points", "count" to count)
        return group.game.server?.let { tr("review.games.serves", "name" to name(it), "points" to points) } ?: points
    }

    /**
     * The state at the right of the header: "Score fits" (or "Score fits now"), "Check" ("1 winner to check" with a known
     * game winner), or "Not checked".
     */
    fun stateText(group: Group, fitsNow: Boolean): String = when (group.game.state) {
        ReviewGameFit.State.FITS -> tr(if (fitsNow) "review.games.fitsNow" else "review.games.fits")
        ReviewGameFit.State.CHECK -> tr(if (group.game.gameWinner != null) "review.games.oneToCheck" else "review.games.check")
        ReviewGameFit.State.NOT_CHECKED -> tr(if (group.scoreSet) "review.games.scoreSet" else "review.games.notChecked")
    }

    /** The text of the header for a screen reader and the tests: title, detail, state, and open or closed. */
    fun accessibleText(title: String, detail: String, state: String, open: Boolean): String =
        listOf(title, detail, state, tr(if (open) "review.games.open" else "review.games.closed")).joinToString(" · ")

    private fun stateColor(group: Group): Color = when (group.game.state) {
        ReviewGameFit.State.FITS -> Palette.GAME_FITS_TEXT
        ReviewGameFit.State.CHECK -> Palette.YELLOW
        ReviewGameFit.State.NOT_CHECKED -> Palette.FG_2
    }

    private val icons = HashMap<Pair<String, Color>, Icon>()
    private fun icon(ikon: org.kordamp.ikonli.Ikon, size: Int, color: Color): Icon =
        icons.getOrPut(ikon.description + size to Color(color.rgb, true)) { UiKit.icon(ikon, size, color) }

    /**
     * Paints the header of [group] in a [width] x [height] area: the band in the color of the state with a bar at the
     * left edge, the arrow (open or closed), the title and the detail, and at the right the state with its sign (a check
     * mark or a warning sign: a player can have the color green too). [selected]: the selected point is in this closed
     * game; the band has a lime edge.
     */
    fun paint(g: Graphics, group: Group, width: Int, height: Int, open: Boolean, title: String, detail: String, state: String, selected: Boolean) {
        val g2 = UiKit.smooth(g)
        try {
            val (fill, edge) = when (group.game.state) {
                ReviewGameFit.State.FITS -> Palette.GAME_FITS_ROW to Palette.GAME_FITS_LINE
                ReviewGameFit.State.CHECK -> Palette.GAME_CHECK_ROW to Palette.YELLOW
                ReviewGameFit.State.NOT_CHECKED -> Palette.PANEL_DIM to Palette.HOVER_LINE
            }
            g2.color = fill
            g2.fillRect(0, 0, width, height)
            g2.color = if (selected) Palette.LIME else edge
            g2.fillRect(0, 0, EDGE, height)
            g2.color = Palette.LINE
            g2.fillRect(0, 0, width, 1)
            val arrow = icon(if (open) Material2AL.KEYBOARD_ARROW_DOWN else Material2AL.KEYBOARD_ARROW_RIGHT, ARROW, Palette.FG_3)
            arrow.paintIcon(null, g2, EDGE + PAD - 4, (height - arrow.iconHeight) / 2)
            // The state at the right, with its sign
            val color = stateColor(group)
            val stateFont = UiKit.font(12f)
            val stateWidth = g2.getFontMetrics(stateFont).stringWidth(state)
            val sign = when (group.game.state) {
                ReviewGameFit.State.FITS -> icon(Material2AL.CHECK, STATE_ICON, color)
                ReviewGameFit.State.CHECK -> icon(Material2MZ.WARNING, STATE_ICON, color)
                ReviewGameFit.State.NOT_CHECKED -> null
            }
            val stateX = width - PAD - stateWidth
            val signX = stateX - (sign?.let { it.iconWidth + 4 } ?: 0)
            sign?.paintIcon(null, g2, signX, (height - STATE_ICON) / 2)
            g2.font = stateFont
            g2.color = color
            g2.drawString(state, stateX, (height + g2.fontMetrics.ascent - g2.fontMetrics.descent) / 2)
            // The title and the detail, cut at the state
            val textX = EDGE + PAD + ARROW
            val room = signX - textX - PAD
            val titleFont = UiKit.font(13.5f, UiKit.Weight.SEMIBOLD)
            val detailFont = UiKit.font(12f)
            g2.font = titleFont
            g2.color = Palette.FG
            g2.drawString(UiKit.ellipsize(title, titleFont, room.toFloat()), textX, height / 2 - 3)
            g2.font = detailFont
            g2.color = Palette.FG_2
            g2.drawString(UiKit.ellipsize(detail, detailFont, room.toFloat()), textX, height / 2 + g2.fontMetrics.ascent + 1)
        } finally {
            g2.dispose()
        }
    }
}
