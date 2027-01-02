package org.litvin.export.scoreboard

import org.litvin.export.narrator.NarratorTag
import org.litvin.i18n.DisplayFormats
import org.litvin.ScoreboardComponent
import org.litvin.ScoreboardDisplay
import org.litvin.scoring.NarratorTagStyle
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.ScoreboardStyleId
import kotlin.math.max

/** The default colors of a style. The settings can change the accent color and the background opacity. */
data class ScoreboardStyleDefaults(
    val accentRgb: Int,
    val backgroundOpacityPercent: Int,
)

/** Builds the [ScoreboardScene] of each scoreboard style. */
object ScoreboardLayouts {
    fun defaults(style: ScoreboardStyleId): ScoreboardStyleDefaults = when (style) {
        ScoreboardStyleId.BROADCAST -> ScoreboardStyleDefaults(accentRgb = 0xC4FF4D, backgroundOpacityPercent = 84)
        ScoreboardStyleId.CENTER_COURT -> ScoreboardStyleDefaults(accentRgb = 0xD7FF3F, backgroundOpacityPercent = 96)
        ScoreboardStyleId.COMPACT -> ScoreboardStyleDefaults(accentRgb = 0xC4FF4D, backgroundOpacityPercent = 72)
        ScoreboardStyleId.GRASS_COURT -> ScoreboardStyleDefaults(accentRgb = 0xD9C27A, backgroundOpacityPercent = 92)
        ScoreboardStyleId.CLAY_COURT -> ScoreboardStyleDefaults(accentRgb = 0xFFE0A3, backgroundOpacityPercent = 94)
        ScoreboardStyleId.HARD_COURT -> ScoreboardStyleDefaults(accentRgb = 0xE9F24A, backgroundOpacityPercent = 92)
        ScoreboardStyleId.LED_BOARD -> ScoreboardStyleDefaults(accentRgb = 0xFFB000, backgroundOpacityPercent = 95)
        ScoreboardStyleId.MINIMAL -> ScoreboardStyleDefaults(accentRgb = 0xC4FF4D, backgroundOpacityPercent = 30)
        ScoreboardStyleId.TILES -> ScoreboardStyleDefaults(accentRgb = 0xC4FF4D, backgroundOpacityPercent = 88)
        ScoreboardStyleId.TICKER -> ScoreboardStyleDefaults(accentRgb = 0xC4FF4D, backgroundOpacityPercent = 88)
        ScoreboardStyleId.RETRO -> ScoreboardStyleDefaults(accentRgb = 0xF2C14E, backgroundOpacityPercent = 94)
        ScoreboardStyleId.BOLD_BLOCK -> ScoreboardStyleDefaults(accentRgb = 0xFFD000, backgroundOpacityPercent = 97)
        ScoreboardStyleId.NEXT_GEN -> ScoreboardStyleDefaults(accentRgb = 0xC6FF00, backgroundOpacityPercent = 94)
        ScoreboardStyleId.VIOLET -> ScoreboardStyleDefaults(accentRgb = 0xD6267F, backgroundOpacityPercent = 96)
        ScoreboardStyleId.CHALKBOARD -> ScoreboardStyleDefaults(accentRgb = 0xF7E07A, backgroundOpacityPercent = 96)
        ScoreboardStyleId.SUNSET -> ScoreboardStyleDefaults(accentRgb = 0xFFB347, backgroundOpacityPercent = 94)
        // The yellow of a padel ball.
        ScoreboardStyleId.PADEL_GLASS -> ScoreboardStyleDefaults(accentRgb = 0xF2E33D, backgroundOpacityPercent = 92)
        // The blue of tour TV graphics.
        ScoreboardStyleId.STADIUM -> ScoreboardStyleDefaults(accentRgb = 0x006CD9, backgroundOpacityPercent = 94)
        ScoreboardStyleId.STADIUM_COMPACT -> ScoreboardStyleDefaults(accentRgb = 0x1F22E8, backgroundOpacityPercent = 94)
        // The orange of a table tennis ball.
        ScoreboardStyleId.TABLE_TENNIS -> ScoreboardStyleDefaults(accentRgb = 0xFF8A1F, backgroundOpacityPercent = 94)
    }

    fun scene(display: ScoreboardDisplay, settings: ScoreboardSettingsV1): ScoreboardScene {
        val normalized = settings.normalized()
        val defaults = defaults(normalized.style)
        val look = Look(
            title = normalized.videoTitle().takeIf { normalized.showTitle && it.isNotBlank() },
            accentRgb = ScoreboardComponent.parseHexRgbOrDefault(normalized.accentColorHex, defaults.accentRgb),
            opacity = (normalized.backgroundOpacityPercent ?: defaults.backgroundOpacityPercent) / 100.0,
            credit = ScoreboardSettingsV1.APP_CREDIT.takeIf { normalized.showAppCredit },
            playerColors = normalized.showPlayerColors,
            serve = normalized.showServe,
        )
        // The font that the user chose replaces the fonts of the style, also in the badge (B-13, step 10).
        return ScoreboardFonts.withChosenFamily(normalized.font.family) {
            val board = board(display, look, normalized.style)
            val tabs = listOfNotNull(
                display.badge?.takeIf { normalized.showDecidingPoint }?.let { ScoreboardBadge.Tab(it, look.accentRgb) },
                display.serveMark?.let { ScoreboardBadge.Tab(it, ScoreboardBadge.MARK_RGB, ScoreboardBadge.MARK_OPACITY) },
            )
            val tag = display.tag
            when {
                tag == null -> ScoreboardBadge.add(board, tabs, normalized.position)
                normalized.narratorTag == NarratorTagStyle.TAB -> ScoreboardBadge.add(
                    board, tabs, normalized.position, narration = ScoreboardBadge.Tab(NarratorTag.oneLine(tag), look.accentRgb),
                )
                else -> {
                    val playerRgb = when {
                        !look.playerColors -> null
                        tag.player == 1 -> display.player1Rgb
                        tag.player == 2 -> display.player2Rgb
                        else -> null
                    }
                    // The narrator tag is at the board, and the other tabs are after it.
                    val tagged = NarratorTag.add(
                        board, tag, normalized.narratorTag, normalized.position, look.accentRgb, playerRgb, rowMiddle(board, display, tag.player),
                    )
                    ScoreboardBadge.add(tagged, tabs, normalized.position)
                }
            }
        }
    }

    /**
     * The middle of the row of [player] on [board]: the middle of the capital letters of the name. The middle of the two
     * rows when the tag has no player.
     */
    private fun rowMiddle(board: ScoreboardScene, display: ScoreboardDisplay, player: Int): Double {
        val labels = board.items.filterIsInstance<SceneItem.Label>()
        fun middle(label: SceneItem.Label?): Double? = label?.let {
            val ascent = ScoreboardFonts.ascentShare(it.font, it.bold) * it.size
            it.y - it.size / 2 + ascent - ScoreboardFonts.capHeight(it.font, it.bold, it.size) / 2
        }
        // Two players can have the same name: then the first label is player 1, and the last label is player 2.
        val first = middle(labels.firstOrNull { it.text == display.player1Name })
        val second = middle(labels.lastOrNull { it.text == display.player2Name })
        return when {
            first == null || second == null -> board.height / 2
            player == 1 -> first
            player == 2 -> second
            else -> (first + second) / 2
        }
    }

    private fun board(display: ScoreboardDisplay, look: Look, style: ScoreboardStyleId): ScoreboardScene =
        when (style) {
            ScoreboardStyleId.BROADCAST -> broadcast(display, look)
            ScoreboardStyleId.CENTER_COURT -> centerCourt(display, look)
            ScoreboardStyleId.COMPACT -> compact(display, look)
            ScoreboardStyleId.GRASS_COURT -> ScoreboardMoreLayouts.grassCourt(display, look)
            ScoreboardStyleId.CLAY_COURT -> ScoreboardMoreLayouts.clayCourt(display, look)
            ScoreboardStyleId.HARD_COURT -> ScoreboardMoreLayouts.hardCourt(display, look)
            ScoreboardStyleId.LED_BOARD -> ScoreboardMoreLayouts.ledBoard(display, look)
            ScoreboardStyleId.MINIMAL -> ScoreboardMoreLayouts.minimal(display, look)
            ScoreboardStyleId.TILES -> ScoreboardMoreLayouts.tiles(display, look)
            ScoreboardStyleId.TICKER -> ScoreboardMoreLayouts.ticker(display, look)
            ScoreboardStyleId.RETRO -> ScoreboardMoreLayouts.retro(display, look)
            ScoreboardStyleId.BOLD_BLOCK -> ScoreboardMoreLayouts.boldBlock(display, look)
            ScoreboardStyleId.NEXT_GEN -> ScoreboardTourLayouts.nextGen(display, look)
            ScoreboardStyleId.VIOLET -> ScoreboardTourLayouts.violet(display, look)
            ScoreboardStyleId.CHALKBOARD -> ScoreboardTourLayouts.chalkboard(display, look)
            ScoreboardStyleId.SUNSET -> ScoreboardTourLayouts.sunset(display, look)
            ScoreboardStyleId.PADEL_GLASS -> ScoreboardTourLayouts.padelGlass(display, look)
            ScoreboardStyleId.STADIUM -> ScoreboardTourLayouts.stadium(display, look)
            ScoreboardStyleId.STADIUM_COMPACT -> ScoreboardTourLayouts.stadiumCompact(display, look)
            ScoreboardStyleId.TABLE_TENNIS -> ScoreboardTourLayouts.tableTennis(display, look)
        }

    /**
     * Broadcast: a dark glass panel with a title bar, set columns with thin rules
     * and a highlighted point column. This is the default style.
     */
    private fun broadcast(display: ScoreboardDisplay, look: Look): ScoreboardScene {
        val rows = rows(display, look)
        val title = look.title?.let(DisplayFormats::upper)
        val radius = 10.0
        val padX = 22.0
        val headerH = if (title != null) 46.0 else 0.0
        val rowH = 60.0
        val nameSize = 27.0
        val setSize = 28.0
        val pointSize = 38.0
        val titleSize = 20.0
        val titleSpacing = 1.6
        val square = 12.0
        val nameX = if (look.playerColors) padX + square + 14.0 else padX
        val setColW = 54.0
        val pointColW = pointColumnWidth(display, 88.0)
        val columns = display.completedSets.size + 1
        val serveW = serveColumnWidth(display, look, 30.0)

        val contentW = nameX + nameWidth(rows, INTER, nameSize, 150.0) + 24.0 + serveW + columns * setColW + pointColW
        val titleW = if (title != null) {
            padX + 10.0 + 12.0 + ScoreboardFonts.textWidth(title, INTER, true, titleSize, titleSpacing) + padX
        } else {
            0.0
        }
        val width = max(contentW, titleW)
        val rowsBottom = headerH + 2 * rowH
        val footerH = if (look.credit != null) 32.0 else 0.0
        val height = rowsBottom + footerH
        // The point column reaches the bottom corner only when there is no credit line.
        val bottomRadius = if (look.credit != null) 0.0 else radius
        val pointX = width - pointColW
        val setsX = pointX - columns * setColW
        val rule = 0xFFFFFF
        val items = mutableListOf<SceneItem>()

        items += SceneItem.Box(0.0, 0.0, width, height, 0x0A0E0C, look.opacity, Corners.all(radius))
        if (title != null) {
            items += SceneItem.Box(0.0, 0.0, width, headerH, BLACK, look.opacity * 0.28, Corners(radius, radius, 0.0, 0.0))
            items += SceneItem.Box(padX, headerH / 2 - 5.0, 10.0, 10.0, look.accentRgb, 1.0, Corners.all(5.0))
            items += centered(padX + 22.0, headerH / 2, title, INTER, titleSize, look.accentRgb, TextAnchor.MIDDLE_LEFT, spacing = titleSpacing)
            items += SceneItem.Box(0.0, headerH - 1.0, width, 1.0, rule, 0.10)
        }
        // The point column is a little darker, and the leading player's cell has an accent tint.
        if (pointColW > 0.0) items += SceneItem.Box(pointX, headerH, pointColW, 2 * rowH, BLACK, 0.22, Corners(0.0, if (title == null) radius else 0.0, bottomRadius, 0.0))
        rows.forEachIndexed { index, row ->
            if (!row.leading || pointColW == 0.0) return@forEachIndexed
            val top = headerH + index * rowH
            val corners = Corners(
                topLeft = 0.0,
                topRight = if (index == 0 && title == null) radius else 0.0,
                bottomRight = if (index == 1) bottomRadius else 0.0,
                bottomLeft = 0.0,
            )
            items += SceneItem.Box(pointX, top, pointColW, rowH, look.accentRgb, 0.16, corners)
        }
        items += SceneItem.Box(0.0, headerH + rowH - 0.5, width, 1.0, rule, 0.08)
        // Without the point column, no rule is at the right edge.
        val lastRule = if (pointColW > 0.0) columns else columns - 1
        for (column in 0..lastRule) {
            items += SceneItem.Box(setsX + column * setColW - 0.5, headerH, 1.0, 2 * rowH, rule, 0.08)
        }

        rows.forEachIndexed { index, row ->
            val cy = headerH + index * rowH + rowH / 2
            if (look.playerColors) items += SceneItem.Box(padX, cy - square / 2, square, square, row.rgb, 1.0, Corners.all(2.5))
            items += centered(nameX, cy, row.name, INTER, nameSize, 0xF4F6F5, TextAnchor.MIDDLE_LEFT)
            if (row.serving) items += serveBall(setsX - serveW / 2, cy, 13.0, look.accentRgb)
            // The winner of a completed set is bright and bold. The loser is dim.
            row.sets.forEachIndexed { setIndex, games ->
                val won = row.wonSets[setIndex]
                items += centered(
                    setsX + setIndex * setColW + setColW / 2, cy, games.toString(), INTER, setSize,
                    if (won) 0xF4F6F5 else 0x6E7571, TextAnchor.CENTER, bold = won,
                )
            }
            items += centered(setsX + row.sets.size * setColW + setColW / 2, cy, row.games.toString(), INTER, setSize, 0xDDE2DF, TextAnchor.CENTER)
            val pointRgb = when {
                row.leading -> look.accentRgb
                row.trailing -> 0x8A918D
                else -> 0xF4F6F5
            }
            if (pointColW > 0.0) items += centered(pointX + pointColW / 2, cy, row.points, INTER, pointSize, pointRgb, TextAnchor.CENTER)
        }
        if (look.credit != null) {
            items += SceneItem.Box(0.0, rowsBottom - 0.5, width, 1.0, rule, 0.10)
            items += centered(width / 2, rowsBottom + footerH / 2, look.credit, INTER, 19.2, 0x8A918D, TextAnchor.CENTER, bold = false, spacing = 0.6)
        }
        return ScoreboardScene(width, height, items)
    }

    /** Center Court: a light card with a navy title bar and a navy point column. */
    private fun centerCourt(display: ScoreboardDisplay, look: Look): ScoreboardScene {
        val rows = rows(display, look)
        val navy = 0x13233F
        val title = look.title?.let(DisplayFormats::upper)
        val radius = 8.0
        val headerH = if (title != null) 40.0 else 0.0
        val rowH = 56.0
        val nameSize = 26.0
        val setSize = 27.0
        val pointSize = 34.0
        val titleSize = 18.0
        val titleSpacing = 1.4
        val nameX = if (look.playerColors) 26.0 else 18.0
        val setColW = 50.0
        val pointColW = pointColumnWidth(display, 80.0)
        val columns = display.completedSets.size + 1
        val serveW = serveColumnWidth(display, look, 28.0)

        val contentW = nameX + nameWidth(rows, INTER, nameSize, 150.0) + 22.0 + serveW + columns * setColW + pointColW
        val titleW = if (title != null) 18.0 + ScoreboardFonts.textWidth(title, INTER, true, titleSize, titleSpacing) + 18.0 else 0.0
        val width = max(contentW, titleW)
        val rowsBottom = headerH + 2 * rowH
        val footerH = if (look.credit != null) 32.0 else 0.0
        val height = rowsBottom + footerH
        val bottomRadius = if (look.credit != null) 0.0 else radius
        val pointX = width - pointColW
        val setsX = pointX - columns * setColW
        val items = mutableListOf<SceneItem>()

        items += SceneItem.Box(0.0, 0.0, width, height, WHITE, look.opacity, Corners.all(radius))
        if (title != null) {
            items += SceneItem.Box(0.0, 0.0, width, headerH, navy, look.opacity, Corners(radius, radius, 0.0, 0.0))
            items += SceneItem.Box(0.0, headerH - 3.0, width, 3.0, look.accentRgb, 1.0)
            items += centered(18.0, (headerH - 3.0) / 2, title, INTER, titleSize, WHITE, TextAnchor.MIDDLE_LEFT, spacing = titleSpacing)
        }
        if (pointColW > 0.0) {
            items += SceneItem.Box(pointX, headerH, pointColW, 2 * rowH, navy, look.opacity, Corners(0.0, if (title == null) radius else 0.0, bottomRadius, 0.0))
            items += SceneItem.Box(pointX, headerH + rowH - 0.5, pointColW, 1.0, WHITE, 0.14)
        }
        items += SceneItem.Box(0.0, headerH + rowH - 0.5, pointX, 1.0, 0xD9DEE7, 1.0)

        rows.forEachIndexed { index, row ->
            val top = headerH + index * rowH
            val cy = top + rowH / 2
            val barCorners = Corners(
                topLeft = if (index == 0 && title == null) radius else 0.0,
                bottomLeft = if (index == 1) bottomRadius else 0.0,
            )
            if (look.playerColors) items += SceneItem.Box(0.0, top, 7.0, rowH, row.rgb, 1.0, barCorners)
            items += centered(nameX, cy, row.name, INTER, nameSize, navy, TextAnchor.MIDDLE_LEFT)
            // The accent color is light, so a navy ring makes the ball visible on the white board.
            if (row.serving) items += serveBall(setsX - serveW / 2, cy, 15.0, look.accentRgb, ringRgb = navy)
            // The winner of a completed set is navy and bold. The loser is light gray.
            row.sets.forEachIndexed { setIndex, games ->
                val won = row.wonSets[setIndex]
                items += centered(
                    setsX + setIndex * setColW + setColW / 2, cy, games.toString(), INTER, setSize,
                    if (won) navy else 0xA3AAB7, TextAnchor.CENTER, bold = won,
                )
            }
            items += centered(setsX + row.sets.size * setColW + setColW / 2, cy, row.games.toString(), INTER, setSize, navy, TextAnchor.CENTER)
            val pointRgb = if (row.leading) look.accentRgb else WHITE
if (pointColW > 0.0) items += centered(pointX + pointColW / 2, cy, row.points, INTER, pointSize, pointRgb, TextAnchor.CENTER, opacity = if (row.trailing) 0.7 else 1.0)
        }
        if (look.credit != null) {
            items += SceneItem.Box(0.0, rowsBottom, width, footerH, 0xEEF1F5, look.opacity, Corners(0.0, 0.0, radius, radius))
            items += SceneItem.Box(0.0, rowsBottom - 0.5, width, 1.0, 0xD9DEE7, 1.0)
            items += centered(width / 2, rowsBottom + footerH / 2, look.credit, INTER, 19.2, 0x5E6878, TextAnchor.CENTER, bold = false, spacing = 0.6)
        }
        return ScoreboardScene(width, height, items)
    }

    /** Compact: a slim two-row bar with an accent point column and an optional title tab. */
    private fun compact(display: ScoreboardDisplay, look: Look): ScoreboardScene {
        val rows = rows(display, look)
        val title = look.title?.let(DisplayFormats::upper)
        val radius = 6.0
        val tabH = if (title != null) 26.0 else 0.0
        val rowH = 42.0
        val nameSize = 22.0
        val setSize = 22.0
        val pointSize = 25.0
        val titleSize = 15.0
        val titleSpacing = 1.2
        val nameX = if (look.playerColors) 24.0 else 10.0
        val setColW = 38.0
        val pointColW = pointColumnWidth(display, 60.0)
        val columns = display.completedSets.size + 1
        val dark = 0x0B0F0D

        val serveW = serveColumnWidth(display, look, 24.0)
        val width = nameX + nameWidth(rows, INTER, nameSize, 110.0) + 18.0 + serveW + columns * setColW + pointColW
        val tabW = if (title != null) {
            minOf(width, 10.0 + ScoreboardFonts.textWidth(title, INTER, true, titleSize, titleSpacing) + 10.0)
        } else {
            0.0
        }
        val rowsBottom = tabH + 2 * rowH
        val footerH = if (look.credit != null) 25.0 else 0.0
        val height = rowsBottom + footerH
        val bottomRadius = if (look.credit != null) 0.0 else radius
        val pointX = width - pointColW
        val setsX = pointX - columns * setColW
        val items = mutableListOf<SceneItem>()

        if (title != null) {
            items += SceneItem.Box(0.0, 0.0, tabW, tabH, look.accentRgb, 1.0, Corners(radius, radius, 0.0, 0.0))
            items += centered(10.0, tabH / 2, title, INTER, titleSize, dark, TextAnchor.MIDDLE_LEFT, spacing = titleSpacing, maxWidth = width - 20.0)
        }
        val boardCorners = Corners(if (title == null) radius else 0.0, radius, radius, radius)
        items += SceneItem.Box(0.0, tabH, width, 2 * rowH + footerH, BLACK, look.opacity, boardCorners)
        if (pointColW > 0.0) {
            items += SceneItem.Box(pointX, tabH, pointColW, 2 * rowH, look.accentRgb, 1.0, Corners(0.0, radius, bottomRadius, 0.0))
            items += SceneItem.Box(pointX, tabH + rowH - 0.5, pointColW, 1.0, dark, 0.18)
        }
        items += SceneItem.Box(0.0, tabH + rowH - 0.5, pointX, 1.0, WHITE, 0.12)

        rows.forEachIndexed { index, row ->
            val cy = tabH + index * rowH + rowH / 2
            if (look.playerColors) items += SceneItem.Box(10.0, cy - 10.0, 4.0, 20.0, row.rgb, 1.0, Corners.all(2.0))
            items += centered(nameX, cy, row.name, INTER, nameSize, WHITE, TextAnchor.MIDDLE_LEFT)
            if (row.serving) items += serveBall(setsX - serveW / 2, cy, 11.0, look.accentRgb)
            // The winner of a completed set is white and bold. The loser is dim.
            row.sets.forEachIndexed { setIndex, games ->
                val won = row.wonSets[setIndex]
                items += centered(
                    setsX + setIndex * setColW + setColW / 2, cy, games.toString(), INTER, setSize,
                    if (won) WHITE else 0x7F8582, TextAnchor.CENTER, bold = won,
                )
            }
            items += centered(setsX + row.sets.size * setColW + setColW / 2, cy, row.games.toString(), INTER, setSize, WHITE, TextAnchor.CENTER)
if (pointColW > 0.0) items += centered(pointX + pointColW / 2, cy, row.points, INTER, pointSize, dark, TextAnchor.CENTER, opacity = if (row.trailing) 0.55 else 1.0)
        }
        if (look.credit != null) {
            items += centered(width / 2, rowsBottom + footerH / 2, look.credit, INTER, 16.8, WHITE, TextAnchor.CENTER, bold = false, opacity = 0.6, spacing = 0.5)
        }
        return ScoreboardScene(width, height, items)
    }
}
