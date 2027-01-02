package org.litvin.ui.tabs.points.ui

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.ScoreboardDisplay
import org.litvin.export.narrator.MotionClock
import org.litvin.export.narrator.NarratorPopup
import org.litvin.export.scoreboard.SceneItem
import org.litvin.export.scoreboard.ScoreboardLayouts
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.I18n
import org.litvin.i18n.tr
import org.litvin.narration.Narration
import org.litvin.narration.NarrationLine
import org.litvin.scoring.NarratorLevel
import org.litvin.scoring.NarratorPopupStyle
import org.litvin.scoring.NarratorTagStyle
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.ScoringMode
import org.litvin.scoring.Sport
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.ScoreboardSceneImage
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.AlphaComposite
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.GradientPaint
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GridLayout
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The "Narrator" tab of the "Scoreboard settings" dialog (B-71): the level, the style of the tags and the style of the
 * pop-ups. [side] goes in the side panel, and [gallery] goes under the preview. [paint] draws the narrator in the preview:
 * it plays some sample moments of a match, as the video shows them.
 */
internal class NarratorSettingsPage(
    private val sample: ScoreboardDisplay,
    private val sport: Sport,
    private val videoLanguage: AppLanguage,
    private val change: ((ScoreboardSettingsV1) -> ScoreboardSettingsV1) -> Unit,
) {
    private var settings = ScoreboardSettingsV1()

    /** One moment of the preview: a tag, and a pop-up of the Narrator level. */
    private class Moment(val tag: NarrationLine, val popup: NarrationLine?)

    private val moments: List<Moment> = I18n.inVideo(videoLanguage) {
        fun tag(key: String, vararg args: Pair<String, Any?>) = DisplayFormats.upper(tr(key, *args))
        val row = NarrationLine(tr("video.narrator.pointsInRow", "count" to 5), DisplayFormats.integer(5), sample.player2Name, 2)
        if (sport.usesRallyScoring) {
            listOf(
                Moment(NarrationLine(tag("video.badge.gamePoint"), "2", player = 1), null),
                Moment(NarrationLine(tag("video.narrator.game", "number" to 2), "11–7", player = 2), row),
            )
        } else {
            listOf(
                Moment(NarrationLine(tag("video.narrator.breakPoint"), "2", player = 2), null),
                Moment(
                    NarrationLine(tag("video.narrator.break"), player = 2, good = true),
                    NarrationLine(tr("video.narrator.gamesInRow", "count" to 3), DisplayFormats.integer(3), sample.player2Name, 2),
                ),
                Moment(NarrationLine(tag("video.narrator.deuce"), "3"), row),
                Moment(NarrationLine(tag("video.narrator.setPoint"), "2", player = 1), null),
            )
        }
    }

    private val levels = NarratorLevel.entries.associateWith { LevelRow(it) }
    private val tags = NarratorTagStyle.entries.associateWith { style ->
        LookCard("narrator-tag-${style.name.lowercase()}", style.title, { settings.narratorTag == style }, { change { it.copy(narratorTag = style) } }) { g, w, h ->
            paintTag(g, w, h, style)
        }
    }
    private val popups = NarratorPopupStyle.entries.associateWith { style ->
        LookCard(
            "narrator-popup-${style.name.lowercase().replace('_', '-')}", style.title, { settings.narratorPopup == style },
            { change { it.copy(narratorPopup = style) } },
        ) { g, w, h -> paintPopup(g, w, h, style) }
    }
    private val popupGroup = DialogGroup(tr("narrator.popups"), Material2AL.CHAT, "narrator-popup-group")

    val side: JComponent = Stack().apply {
        add(
            DialogGroup(tr("narrator.level"), Material2MZ.RECORD_VOICE_OVER, "narrator-level-group").apply {
                levels.values.forEach { custom(it) }
            },
            gapAfter = 12,
        )
        // The free version has no advanced scoring, so the note does not name it there.
        val advanced = sport.hasAdvancedMode && ScoringMode.ADVANCED.available
        val note = listOfNotNull(tr("narrator.note"), tr("narrator.note.advanced").takeIf { advanced }).joinToString(" ")
        if (!sport.usesRallyScoring) add(WrapText(note, UiKit.font(11.5f), Palette.FG_3, 1.45f, 312))
    }

    val gallery: JComponent = JPanel(GridLayout(1, 2, 12, 0)).apply {
        isOpaque = false
        add(DialogGroup(tr("narrator.tags"), Material2AL.LABEL, "narrator-tag-group").apply { fill(cards(tags.values, 2)) })
        add(popupGroup.apply { fill(cards(popups.values, 1)) })
    }

    private fun cards(cards: Collection<JComponent>, columns: Int): JComponent = JPanel(GridLayout(0, columns, 8, 8)).apply {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(4, 12, 8, 12)
        cards.forEach { add(it) }
    }

    /** Shows [next] in the controls. */
    fun sync(next: ScoreboardSettingsV1) {
        settings = next
        val level = next.narratorLevel.orAvailable()
        levels.forEach { (value, row) -> row.isSelected = value == level }
        tags.values.forEach { it.isEnabled = level.hasTags }
        popups.values.forEach { it.isEnabled = level.hasPopups }
        popupGroup.aside.text = if (level.hasPopups) "" else tr("narrator.popups.level", "level" to NarratorLevel.NARRATOR.title)
        (levels.values + tags.values + popups.values).forEach { it.repaint() }
    }

    /** True when the preview has something to play. */
    val isPlaying: Boolean get() = settings.narratorLevel != NarratorLevel.OFF

    private fun momentAt(timeMs: Long): Pair<Moment, Long> =
        moments[(timeMs / MOMENT_MS % moments.size).toInt()] to timeMs % MOMENT_MS

    /** The tag of the preview at [timeMs] of the playback, and its clock. */
    fun tagAt(timeMs: Long): Pair<NarrationLine, MotionClock>? {
        if (!settings.narratorLevel.hasTags) return null
        val (moment, at) = momentAt(timeMs)
        return if (at < TAG_MS) moment.tag to MotionClock(at, TAG_MS) else null
    }

    /** Draws the pop-up of the preview at [timeMs] in a frame of [width] × [height]. */
    fun paintPopup(g2: Graphics2D, width: Double, height: Double, timeMs: Long) {
        if (!settings.narratorLevel.orAvailable().hasPopups) return
        val (moment, at) = momentAt(timeMs)
        val line = moment.popup ?: return
        val elapsed = at - Narration.POPUP_DELAY_MS
        if (elapsed < 0 || elapsed >= POPUP_MS) return
        val popup = NarratorPopup.of(line, settings, sample.player1Rgb, sample.player2Rgb)
        val place = popup.place(settings.position, 0.0, 0.0, width, height)
        popup.parts.forEach { ScoreboardSceneImage.draw(g2, it, place.x, place.y, place.scale, MotionClock(elapsed, POPUP_MS)) }
    }

    /** The tag of a style card: the part of the board with the tag, in a larger size than the board cards. */
    private fun paintTag(g2: Graphics2D, width: Double, height: Double, style: NarratorTagStyle) {
        val look = settings.copy(narratorTag = style, sizePercent = 100)
        val display = sample.copy(badge = null, serveMark = null, tag = moments.first().tag)
        val scene = I18n.inVideo(videoLanguage) { ScoreboardLayouts.scene(display, look) }
        val area = scene.part?.let { part ->
            part.items.filterIsInstance<SceneItem.Box>().firstOrNull()
        } ?: return
        val scale = min(CARD_SCALE, (width - 16) / (area.width + 24))
        // The tag is in the middle of the card, and the board goes out of the card.
        val x = width / 2 - (area.x + area.width / 2) * scale
        val below = area.y >= scene.height / 2
        val y = when {
            style == NarratorTagStyle.FLAG -> height / 2 - (area.y + area.height / 2) * scale
            below -> height - 10 - (area.y + area.height) * scale
            else -> 10 - area.y * scale
        }
        ScoreboardSceneImage.draw(g2, scene, x, y, scale)
    }

    private fun paintPopup(g2: Graphics2D, width: Double, height: Double, style: NarratorPopupStyle) {
        val line = moments.firstNotNullOf { it.popup }
        val popup = NarratorPopup.of(line, settings.copy(narratorPopup = style), sample.player1Rgb, sample.player2Rgb)
        val scale = min((width - 20) / popup.width, (height - 12) / popup.height)
        val x = (width - popup.width * scale) / 2
        val y = (height - popup.height * scale) / 2
        popup.parts.forEach { ScoreboardSceneImage.draw(g2, it, x, y, scale, null) }
    }

    /** A level: a round mark, the name, and what the level adds. A level of the paid version has a mark and no click. */
    private inner class LevelRow(private val level: NarratorLevel) : JButton(level.title), HeightForWidth {
        private val hint = WrapText(level.hint, UiKit.font(12f), Palette.FG_3, 1.4f, 280)
        private val locked = !level.available

        init {
            name = "narrator-level-${level.name.lowercase()}"
            layout = null
            isContentAreaFilled = false
            isBorderPainted = false
            isFocusPainted = false
            isOpaque = false
            isRolloverEnabled = true
            isEnabled = !locked
            if (!locked) cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            getAccessibleContext().accessibleDescription = level.hint
            add(hint)
            addActionListener { change { it.copy(narratorLevel = level) } }
        }

        private val hintTop get() = 10 + 18 + if (locked) PILL_HEIGHT + 8 else 2

        override fun heightForWidth(width: Int): Int = hintTop + hint.heightForWidth(width - TEXT_X - 14) + 10
        override fun getPreferredSize() = Dimension(300, heightForWidth(if (width > 0) width else 320))
        override fun doLayout() {
            val w = width - TEXT_X - 14
            hint.setBounds(TEXT_X, hintTop, w, hint.heightForWidth(w))
        }

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                if (isSelected || model.isRollover && !locked) {
                    UiKit.paintBox(g2, 4, 1, width - 8, height - 2, 6, if (isSelected) Palette.LIME_ROW else Palette.OVERLAY, null)
                }
                if (isFocusOwner) UiKit.paintBox(g2, 4, 1, width - 8, height - 2, 6, null, Palette.LIME_LINE)
                g2.color = if (isSelected) Palette.LIME else Palette.LINE_3
                g2.draw(Ellipse2D.Double(14.5, 12.5, 14.0, 14.0))
                if (isSelected) g2.fill(Ellipse2D.Double(18.0, 16.0, 7.5, 7.5))
                val font = UiKit.font(13f, UiKit.Weight.SEMIBOLD)
                UiKit.drawText(g2, level.title, font, if (locked) Palette.FG_3 else Palette.FG, TEXT_X.toFloat(), 10f, 18f)
                if (locked) {
                    val pill = tr("narrator.level.pro.later")
                    val pillFont = UiKit.font(11f, UiKit.Weight.SEMIBOLD)
                    val w = UiKit.textWidth(pill, pillFont).roundToInt() + 16
                    UiKit.paintBox(g2, TEXT_X, 31, w, PILL_HEIGHT, PILL_HEIGHT / 2, Palette.LIME_TINT, Palette.LIME_LINE)
                    UiKit.drawText(g2, pill, pillFont, Palette.LIME, TEXT_X + 8f, 31f, PILL_HEIGHT.toFloat())
                }
            } finally {
                g2.dispose()
            }
        }
    }

    /** A card with the picture of a look on a green court, and its name, as the style cards of the scoreboard. */
    private inner class LookCard(
        componentName: String,
        private val title: String,
        private val chosen: () -> Boolean,
        private val choose: () -> Unit,
        private val picture: (Graphics2D, Double, Double) -> Unit,
    ) : JButton(title) {
        init {
            name = componentName
            isContentAreaFilled = false
            isBorderPainted = false
            isFocusPainted = false
            isOpaque = false
            isRolloverEnabled = true
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addActionListener { choose() }
        }

        override fun getPreferredSize() = Dimension(150, 90)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                if (!isEnabled) g2.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.4f)
                val selected = chosen()
                val fill = when {
                    selected -> Palette.LIME_ROW
                    model.isRollover && isEnabled -> Palette.OVERLAY
                    else -> Palette.PANEL_DIM
                }
                UiKit.paintBox(g2, 0, 0, width, height, 6, fill, if (selected) Palette.LIME else Palette.LINE)
                if (selected) UiKit.paintBox(g2, 1, 1, width - 2, height - 2, 5, null, Palette.LIME)
                if (isFocusOwner && !selected) UiKit.paintBox(g2, 0, 0, width, height, 6, null, Palette.LIME_LINE)
                val w = width - 12
                val h = max(20, height - 6 - LABEL_HEIGHT)
                val area = RoundRectangle2D.Double(6.0, 6.0, w.toDouble(), h.toDouble(), 8.0, 8.0)
                g2.paint = GradientPaint(0f, 6f, Palette.COURT_GRASS, 0f, 6f + h, Palette.COURT_GRASS_DARK)
                g2.fill(area)
                // The picture is an image, so that a disabled card is transparent as a whole.
                val image = image(w, h)
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g2.drawImage(image, 6, 6, w, h, null)
                val font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
                val label = UiKit.ellipsize(title, font, width - 12f)
                UiKit.drawText(g2, label, font, if (selected) Palette.FG else Palette.FG_2, (width - UiKit.textWidth(label, font)) / 2f, 6f + h + 3f, 16f)
            } finally {
                g2.dispose()
            }
        }

        private fun image(w: Int, h: Int): BufferedImage {
            val scale = 2
            val image = BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_ARGB)
            val g = image.createGraphics()
            try {
                g.scale(scale.toDouble(), scale.toDouble())
                picture(g, w.toDouble(), h.toDouble())
            } finally {
                g.dispose()
            }
            return image
        }
    }

    companion object {
        private const val TEXT_X = 40
        private const val PILL_HEIGHT = 20
        private const val LABEL_HEIGHT = 24
        private const val CARD_SCALE = 0.55

        /** The time of one moment of the preview, of its tag, and of its pop-up. */
        const val MOMENT_MS = 4_600L
        private const val TAG_MS = 4_200L
        private const val POPUP_MS = 3_600L
    }
}
