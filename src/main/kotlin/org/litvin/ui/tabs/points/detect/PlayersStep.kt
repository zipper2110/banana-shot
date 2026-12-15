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
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.tabs.points.ui.MaxLengthFilter
import org.litvin.ui.tabs.points.ui.ScoreSettingsDialog
import java.awt.BorderLayout
import java.awt.Color
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.text.AbstractDocument

/**
 * A197 item 21 (the user, 2026-12-13): the players step of the release wizard. The names and the colors of the players,
 * with the parts and the texts of the "Players and score" step of the lab wizard (PlayersScoreStep). The release has no
 * shirt color check (it needs the ball stages) and no final score field (it has the rules checks of the lab).
 * [save] writes through [DetectHost.savePlayersScore], as the lab step does: the final score of the project stays.
 *
 * The user (2026-12-14, "Singles or doubles (user)"): the step asks if the match is singles or doubles ([format]). The
 * names do not show doubles when a doubles match has no team names (E493), so the choice has a default only when the
 * project tells it ([initialFormat]: the format of the last run of the project, or doubles from team names, padel or
 * beach tennis). Else the user picks one before Next ([onFormat] tells the wizard).
 *
 * Component IDs: detect-players, detect-format (detect-format-0 singles, detect-format-1 doubles), detect-player-1-name,
 * detect-player-2-name, detect-player-1-color, detect-player-2-color.
 */
internal class PlayersStep(
    private val initial: PlayersScore,
    private val onSave: (PlayersScore) -> Unit,
    initialFormat: String? = null,
    private val onFormat: () -> Unit = {},
) {
    private val formatChoice = SegmentedChoice(
        "detect-format",
        listOf(
            SegmentedChoice.Option(DetectSettings.FORMAT_SINGLES, tr("detect.players.singles")),
            SegmentedChoice.Option(DetectSettings.FORMAT_DOUBLES, tr("detect.players.doubles")),
        ),
    ).apply {
        selected = initialFormat?.takeIf { it == DetectSettings.FORMAT_SINGLES || it == DetectSettings.FORMAT_DOUBLES }
        onChange { onFormat() }
    }

    /** The match format that the user chose ([DetectSettings.FORMAT_SINGLES] or [DetectSettings.FORMAT_DOUBLES]), or null. */
    val format: String? get() = formatChoice.selected

    private val p1Name = nameField("detect-player-1-name", initial.p1Name)
    private val p2Name = nameField("detect-player-2-name", initial.p2Name)
    private val p1Swatch = swatch("detect-player-1-color", initial.p1Color, 1)
    private val p2Swatch = swatch("detect-player-2-color", initial.p2Color, 2)

    /** S6: the guide text in the guide column ([Split]), the choices in the work column. */
    val component: JComponent = Split(
        Stack(pad = java.awt.Insets(4, 0, 0, 0)).apply {
            add(WrapText(tr("detect.players.guide"), UiKit.font(13.5f), Palette.FG, 1.4f, TEXT_WIDTH).apply { name = "detect-players-guide" })
        },
        Stack(gap = 12).apply {
            add(DialogGroup(tr("detect.players.title"), Material2MZ.PEOPLE).apply {
                row(tr("detect.players.format"), formatRow())
                row(player(1), playerRow(p1Swatch, p1Name))
                row(player(2), playerRow(p2Swatch, p2Name))
            })
        },
    ).apply { name = "detect-players" }

    /** The names and the colors of the page. A blank name keeps the name of the project. */
    fun value(): PlayersScore = initial.copy(
        p1Name = p1Name.text.trim().ifBlank { initial.p1Name },
        p2Name = p2Name.text.trim().ifBlank { initial.p2Name },
        p1Color = p1Swatch.color,
        p2Color = p2Swatch.color,
    )

    /** Writes the names and the colors into the project. */
    fun save() = onSave(value())

    private fun player(n: Int) = tr("detect.players.player", "n" to n)

    private fun nameField(id: String, text: String) = JTextField(text, NAME_COLUMNS).apply {
        name = id
        (document as? AbstractDocument)?.documentFilter = MaxLengthFilter(ScoreSettingsDialog.MAX_NAME_LENGTH)
    }

    private fun swatch(id: String, color: Color, player: Int) = SwatchButton(color).apply {
        name = id
        toolTipText = tr("detect.players.colorTip")
        addActionListener {
            val chosen = ColorPickerDialog.pick(this, player(player), this.color) ?: return@addActionListener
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
