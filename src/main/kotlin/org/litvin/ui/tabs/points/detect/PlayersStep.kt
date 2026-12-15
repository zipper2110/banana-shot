package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.autodetect.DetectSettings
import org.litvin.i18n.tr
import org.litvin.ui.commons.ColorPickerDialog
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.SwatchButton
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.tabs.points.ui.MaxLengthFilter
import org.litvin.ui.tabs.points.ui.ScoreSettingsDialog
import java.awt.BorderLayout
import java.awt.Color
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
    private val formatChoice = SegmentedChoice(
        "detect-format",
        listOf(
            SegmentedChoice.Option(DetectSettings.FORMAT_SINGLES, tr("detect.players.singles")),
            SegmentedChoice.Option(DetectSettings.FORMAT_DOUBLES, tr("detect.players.doubles")),
        ),
    ).apply {
        selected = initialFormat?.takeIf { it == DetectSettings.FORMAT_SINGLES || it == DetectSettings.FORMAT_DOUBLES }
        onChange {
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

    private val guide = WrapText(guideText(), UiKit.font(13.5f), Palette.FG, 1.4f, TEXT_WIDTH).apply { name = "detect-players-guide" }
    private lateinit var p1Label: JLabel
    private lateinit var p2Label: JLabel

    /** S6: the guide text in the guide column ([Split]), the choices in the work column. */
    val component: JComponent = Split(
        Stack(pad = java.awt.Insets(4, 0, 0, 0)).apply { add(guide) },
        Stack(gap = 12).apply {
            add(DialogGroup(tr("detect.players.title"), Material2MZ.PEOPLE).apply {
                row(tr("detect.players.format"), formatRow())
                p1Label = row(side(1), playerRow(p1Swatch, p1Name))
                p2Label = row(side(2), playerRow(p2Swatch, p2Name))
            })
            settings?.let { add(it) }
        },
    ).apply { name = "detect-players" }

    init {
        showFormat()
    }

    private val doubles: Boolean get() = format == DetectSettings.FORMAT_DOUBLES

    private fun guideText() = if (doubles) tr("detect.players.guideTeams") else tr("detect.players.guide")

    /** The texts of the picked format: the guide, the row labels and the hint of the name fields. */
    private fun showFormat() {
        guide.runs = listOf(TextRun(guideText(), guide.runs.first().font, guide.runs.first().color))
        p1Label.text = side(1)
        p2Label.text = side(2)
        val hint = if (doubles) tr("detect.players.teamHint") else null
        listOf(p1Name, p2Name).forEach { it.putClientProperty("JTextField.placeholderText", hint); it.repaint() }
        component.revalidate()
        component.repaint()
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

    private fun swatch(id: String, color: Color, player: Int) = SwatchButton(color).apply {
        name = id
        toolTipText = tr("detect.players.colorTip")
        addActionListener {
            val chosen = ColorPickerDialog.pick(this, side(player), this.color) ?: return@addActionListener
            this.color = chosen
        }
    }

    /** The format choice at its own width, at the left of its row. */
    private fun formatRow() = JPanel(BorderLayout()).apply {
        isOpaque = false
        formatChoice.preferredSize = java.awt.Dimension(FORMAT_WIDTH, formatChoice.preferredSize.height)
        add(formatChoice, BorderLayout.WEST)
    }

    private fun playerRow(swatch: SwatchButton, field: JTextField) = JPanel(BorderLayout(8, 0)).apply {
        isOpaque = false
        add(swatch, BorderLayout.WEST)
        add(DialogKit.inputBox(field), BorderLayout.CENTER)
    }

    private companion object {
        const val TEXT_WIDTH = WizardLayout.BODY_WIDTH - 60
        const val NAME_COLUMNS = 18
        const val FORMAT_WIDTH = 240
    }
}
