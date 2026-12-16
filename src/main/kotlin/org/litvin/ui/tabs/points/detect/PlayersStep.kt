package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectSettings
import org.litvin.i18n.tr
import org.litvin.ui.commons.ColorPickerDialog
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.SwatchButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.tabs.points.ui.MaxLengthFilter
import org.litvin.ui.tabs.points.ui.ScoreSettingsDialog
import java.awt.BorderLayout
import java.awt.Color
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.text.AbstractDocument

/**
 * A197 item 21 (the user, 2026-12-13): the players step of the release wizard. The names and the colors of the players,
 * with the parts and the texts of the "Players and score" step of the lab wizard (PlayersScoreStep). The release has no
 * shirt color check (it needs the ball stages) and no final score field (it has the rules checks of the lab).
 * [save] writes through [DetectHost.savePlayersScore], as the lab step does: the final score of the project stays.
 *
 * The user (2026-12-14, "Singles or doubles, no names (user)"): the step asks if the match is singles or doubles
 * ([format]). The names never give a default; only a saved choice of the project shows selected ([initialFormat]).
 * Else the user picks one before Next ([onFormat] tells the wizard).
 *
 * The manager (2026-12-15, "Doubles: 2 teams"): with doubles picked, the rows are "Team 1" and "Team 2", the guide asks
 * for the names of the two teams, and the name fields show the hint "Name / Name". The score, the review and the serve
 * check work per side, so a doubles match has 2 teams, not 4 players. Singles, or no pick yet, keeps the player texts.
 *
 * Option B (the user, 2026-12-16): the step is a focus card. Its top ([hero]) has a court with the players of the
 * format ([art]), the question, the guide and the format choice. Its main part ([main]) has a card for each side and
 * the settings.
 *
 * Component IDs: detect-players, detect-players-guide, detect-format (detect-format-0 singles, detect-format-1
 * doubles), detect-player-1-name, detect-player-2-name, detect-player-1-color, detect-player-2-color.
 */
internal class PlayersStep(
    private val initial: PlayersScore,
    private val onSave: (PlayersScore) -> Unit,
    initialFormat: String? = null,
    private val onFormat: () -> Unit = {},
    /** The settings under the players in the work column (the clip times), or null. */
    settings: JComponent? = null,
) {
    private val formatChoice = FormatChoice(
        listOf(
            Triple(DetectSettings.FORMAT_SINGLES, tr("detect.players.singles"), Material2OutlinedMZ.PERSON),
            Triple(DetectSettings.FORMAT_DOUBLES, tr("detect.players.doubles"), org.kordamp.ikonli.material2.Material2OutlinedAL.GROUP),
        ),
    ).apply {
        selected = initialFormat?.takeIf { it == DetectSettings.FORMAT_SINGLES || it == DetectSettings.FORMAT_DOUBLES }
        onChange = {
            showFormat()
            onFormat()
        }
    }

    /** The match format that the user chose ([DetectSettings.FORMAT_SINGLES] or [DetectSettings.FORMAT_DOUBLES]), or null. */
    val format: String? get() = formatChoice.selected

    private val p1Name = nameField("detect-player-1-name", initial.p1Name)
    private val p2Name = nameField("detect-player-2-name", initial.p2Name)
    private val p1Swatch = swatch("detect-player-1-color", initial.p1Color, 1)
    private val p2Swatch = swatch("detect-player-2-color", initial.p2Color, 2)

    // Option B: only the sentence about singles and doubles (13/1.5, --fg-2). The fields show what to enter.
    private val guide = WrapText(tr("detect.focus.players.lede"), UiKit.font(13f), Palette.FG_2, 1.5f, TEXT_WIDTH).apply { name = "detect-players-guide" }
    private val p1Label = SideLabel(Palette.PLAYER_1)
    private val p2Label = SideLabel(Palette.PLAYER_2)

    /** The court with the players of the format, their colors and their names. */
    val art = CourtArt()

    /** The top of the card: the court, the question, the guide and the format choice. */
    val hero = FocusHero(
        art, tr("detect.wiz.row.playersSettings"), tr("detect.focus.players.title"), null,
        extras = listOf(guide, leftOf(formatChoice)),
        pictureAspect = art.aspect,
        titleSize = 22f,
        textGap = 12,
        textColumn = TEXT_WIDTH,
    )

    /** The main part of the card: a card for each side, then [settings]. */
    val main: JComponent = Stack(gap = FocusLayout.PART_GAP).apply {
        name = "detect-players"
        add(TileRow(listOf(sideCard(1, p1Label, p1Swatch, p1Name), sideCard(2, p2Label, p2Swatch, p2Name)), gap = 12))
        settings?.let { add(it) }
    }

    init {
        showFormat()
        listOf(p1Name, p2Name).forEach { field ->
            field.document.addDocumentListener(object : javax.swing.event.DocumentListener {
                override fun insertUpdate(e: javax.swing.event.DocumentEvent?) = showArt()
                override fun removeUpdate(e: javax.swing.event.DocumentEvent?) = showArt()
                override fun changedUpdate(e: javax.swing.event.DocumentEvent?) = showArt()
            })
        }
    }

    /** The court shows the format, the names and the colors of now. */
    private fun showArt() {
        art.doubles = format?.let { it == DetectSettings.FORMAT_DOUBLES }
        // No format yet: the tags show the sides ("Player 1"), as in the mockup
        art.near = if (format == null) side(1) else p1Name.text.trim().ifBlank { side(1) }
        art.far = if (format == null) side(2) else p2Name.text.trim().ifBlank { side(2) }
        art.nearColor = p1Swatch.color
        art.farColor = p2Swatch.color
        art.repaint()
    }

    private val doubles: Boolean get() = format == DetectSettings.FORMAT_DOUBLES


    /** The texts of the picked format: the guide, the row labels and the hint of the name fields. */
    private fun showFormat() {
        p1Label.text = side(1)
        p2Label.text = side(2)
        val hint = if (doubles) tr("detect.players.teamHint") else null
        listOf(p1Name, p2Name).forEach { it.putClientProperty("JTextField.placeholderText", hint); it.repaint() }
        showArt()
        hero.revalidate()
        main.revalidate()
        main.repaint()
    }

    /** The names and the colors of the page. A blank name keeps the name of the project. */
    fun value(): PlayersScore = initial.copy(
        p1Name = p1Name.text.trim().ifBlank { initial.p1Name },
        p2Name = p2Name.text.trim().ifBlank { initial.p2Name },
        p1Color = p1Swatch.color,
        p2Color = p2Swatch.color,
    )

    /** Writes the names and the colors into the project. */
    fun save() = onSave(value())

    /** "Player 1", or "Team 1" for doubles. */
    private fun side(n: Int) = if (doubles) tr("detect.players.team", "n" to n) else tr("detect.players.player", "n" to n)

    private fun nameField(id: String, text: String) = JTextField(text, NAME_COLUMNS).apply {
        name = id
        (document as? AbstractDocument)?.documentFilter = MaxLengthFilter(ScoreSettingsDialog.MAX_NAME_LENGTH)
    }

    private fun swatch(id: String, color: Color, player: Int) = SwatchButton(color, java.awt.Dimension(32, 32), square = true).apply {
        name = id
        toolTipText = tr("detect.players.colorTip")
        addActionListener {
            val chosen = ColorPickerDialog.pick(this, side(player), this.color) ?: return@addActionListener
            this.color = chosen
            showArt()
        }
    }

    /** .pcard .lbl: a 10 px dot in the color of the side, then the side (12 px, 600, .04em, upper case, --fg-2). */
    private class SideLabel(private val dot: Color) : JLabel() {
        init {
            font = UiKit.trackedFont(12f, 0.04, UiKit.Weight.SEMIBOLD)
            foreground = Palette.FG_2
            iconTextGap = 7
            icon = object : javax.swing.Icon {
                override fun getIconWidth() = 10
                override fun getIconHeight() = 10
                override fun paintIcon(c: java.awt.Component?, g: java.awt.Graphics, x: Int, y: Int) {
                    val g2 = UiKit.smooth(g)
                    try {
                        g2.color = dot
                        g2.fill(java.awt.geom.Ellipse2D.Float(x.toFloat(), y.toFloat(), 10f, 10f))
                    } finally {
                        g2.dispose()
                    }
                }
            }
        }

        override fun setText(text: String?) = super.setText(text?.let { org.litvin.i18n.DisplayFormats.upper(it) })
    }

    /** .pcard: the side ("PLAYER 1"), the color button and the name field; padding 12 14, a gap of 8, --panel-dim. */
    private fun sideCard(n: Int, label: JLabel, swatch: SwatchButton, field: JTextField): JComponent =
        object : Stack(pad = java.awt.Insets(13, 15, 13, 15), gap = 8) {
            override fun paintComponent(g: java.awt.Graphics) {
                val g2 = UiKit.smooth(g)
                try {
                    UiKit.paintBox(g2, 0, 0, width - 1, height - 1, FocusLayout.BOX_RADIUS, Palette.PANEL_DIM, Palette.LINE)
                } finally {
                    g2.dispose()
                }
            }
        }.apply {
            name = "detect-player-$n"
            add(label)
            add(JPanel(BorderLayout(8, 0)).apply {
                isOpaque = false
                add(swatch, BorderLayout.WEST)
                add(DialogKit.inputBox(field, boxHeight = 32), BorderLayout.CENTER)
            })
        }

    private companion object {
        /** The text column of the top (.b3-hero: 330 px). */
        const val TEXT_WIDTH = 330
        const val NAME_COLUMNS = 18
    }
}

/**
 * .seg.seg-lg of the mockup: the singles or doubles choice. A box (--inset, --line-2, radius 6, padding 3, gap 3) with a
 * button for each format: an icon (18 px) and the name (14 px, 600), padding 9 22. The selected button has --raised-2 and
 * a line in --lime-line. The buttons are detect-format-0 and detect-format-1.
 */
internal class FormatChoice(options: List<Triple<String, String, org.kordamp.ikonli.Ikon>>) : JPanel(null) {
    /** The selected format, or null. A change from the code does not call [onChange]. */
    var selected: String? = null
        set(value) {
            field = value
            repaint()
        }

    var onChange: (String) -> Unit = {}

    private val buttons = options.mapIndexed { i, (value, label, ikon) -> Segment(value, label, ikon).apply { name = "detect-format-$i" } }

    init {
        name = "detect-format"
        isOpaque = false
        buttons.forEach { add(it) }
    }

    override fun getPreferredSize() = Dimension(
        2 * PAD + buttons.sumOf { it.preferredSize.width } + GAP * (buttons.size - 1),
        2 * PAD + SEGMENT_HEIGHT,
    )

    override fun getMinimumSize() = preferredSize
    override fun getMaximumSize() = preferredSize

    override fun doLayout() {
        var x = PAD
        buttons.forEach { b ->
            b.setBounds(x, PAD, b.preferredSize.width, height - 2 * PAD)
            x += b.preferredSize.width + GAP
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width, height, 6, Palette.INSET, Palette.LINE_2)
        } finally {
            g2.dispose()
        }
    }

    private inner class Segment(val value: String, label: String, private val ikon: org.kordamp.ikonli.Ikon) : JButton(label) {
        init {
            isContentAreaFilled = false
            isBorderPainted = false
            isFocusPainted = false
            isOpaque = false
            isRolloverEnabled = true
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addActionListener {
                if (selected == value) return@addActionListener
                selected = value
                onChange(value)
            }
        }

        private val labelFont get() = UiKit.font(14f, UiKit.Weight.SEMIBOLD)

        override fun getPreferredSize() =
            Dimension(2 * SEG_PAD_X + ICON + ICON_GAP + kotlin.math.ceil(UiKit.textWidth(text, labelFont)).toInt(), SEGMENT_HEIGHT)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val on = selected == value
                val hover = model.isRollover && !on
                when {
                    on -> UiKit.paintBox(g2, 0, 0, width, height, 4, Palette.RAISED_2, Palette.LIME_LINE)
                    hover -> UiKit.paintBox(g2, 0, 0, width, height, 4, Palette.RAISED, null)
                }
                if (isFocusOwner) UiKit.paintBox(g2, 0, 0, width, height, 4, null, Palette.LIME)
                val fg = if (on || hover) Palette.FG else Palette.FG_2
                UiKit.icon(ikon, ICON, fg).paintIcon(this, g2, SEG_PAD_X, (height - ICON) / 2)
                UiKit.drawText(g2, text, labelFont, fg, (SEG_PAD_X + ICON + ICON_GAP).toFloat(), 0f, height.toFloat())
            } finally {
                g2.dispose()
            }
        }
    }

    private companion object {
        const val PAD = 4
        const val GAP = 3
        const val SEG_PAD_X = 22
        const val ICON = 18
        const val ICON_GAP = 6
        /** 9 + 14 x 1.45 + 9 */
        const val SEGMENT_HEIGHT = 38
    }
}
