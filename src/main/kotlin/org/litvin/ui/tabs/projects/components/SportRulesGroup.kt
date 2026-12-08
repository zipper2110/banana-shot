package org.litvin.ui.tabs.projects.components

import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.scoring.DeuceRule
import org.litvin.scoring.MatchFormatPreset
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.Sport
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.Component
import javax.swing.JComboBox
import javax.swing.JLabel
import org.litvin.i18n.tr

/**
 * The match rules of one sport in the "New project" dialog. Only the sports in [SPORTS] have a rules group:
 * - Padel: the match format, the deuce rule, and the points of an Americano match.
 * - Table tennis: one row, best of 3, 5, or 7 games, or games with no match end.
 *
 * The Scoring settings show the same rules, and the user can change them there later.
 * A padel rule that the selected format does not use stays visible, but dim, so the dialog does not change its height.
 */
internal class SportRulesGroup(val sport: Sport, initial: MatchRulesV1) {
    init {
        require(sport in SPORTS) { "No rules group for $sport" }
    }

    /** The card with the rules. */
    val component = when (sport) {
        Sport.TABLE_TENNIS -> DialogGroup(tr("projects.tableTennis.title"), Material2MZ.RULE, "new-project-table-tennis")
        else -> DialogGroup(tr("projects.padel.title"), Material2MZ.RULE, "new-project-padel")
    }

    /** The rules that the controls show. */
    var rules: MatchRulesV1 = startRules(sport, initial)
        private set

    private var updating = false
    private val labels = mutableMapOf<Component, JLabel>()

    /** Sets the controls from [rules]. Each sport has its own controls. */
    private val sync: () -> Unit

    init {
        component.aside.text = tr("projects.padel.later")
        component.aside.toolTipText = tr("projects.padel.later.tooltip")
        sync = if (sport == Sport.TABLE_TENNIS) tableTennisRows() else padelRows()
        refresh()
    }

    /**
     * The table tennis row: best of 3, 5, or 7 games, or no match end (the players play games until they stop). The
     * points of a game stay as they are (11 or 21).
     */
    private fun tableTennisRows(): () -> Unit {
        val bestOf = SegmentedChoice(
            "new-project-table-tennis-best-of",
            TABLE_TENNIS_BEST_OF.map { games ->
                val label = if (games == MatchRulesV1.NO_MATCH_END) {
                    tr("scoreSettings.sets.noEnd")
                } else {
                    tr("rules.tt.bestOf", "count" to games)
                }
                SegmentedChoice.Option(games, label)
            },
        )
        component.row(tr("rules.tt.games"), bestOf)
        bestOf.onChange { value -> update { MatchRulesV1.rallyGames(bestOf = value, gamePoints = it.tiebreakPoints) } }
        return { bestOf.selected = rules.bestOfSets }
    }

    /** The padel rows: the format, the deuce rule, and the points of an Americano match. */
    private fun padelRows(): () -> Unit {
        val format = JComboBox<Choice>().apply {
            name = "new-project-padel-format"
            MatchFormatPreset.forSport(Sport.PADEL).forEach { addItem(Choice(it, it.title(Sport.PADEL))) }
            DialogKit.styleCombo(this)
        }
        val formatDescription = WrapText("", UiKit.font(12f), Palette.FG_2, 1.5f).apply {
            name = "new-project-padel-format-description"
        }
        val deuce = SegmentedChoice(
            "new-project-padel-deuce",
            Sport.PADEL.deuceRules(DeuceRule.STAR_POINT).map { rule ->
                SegmentedChoice.Option(
                    rule,
                    Sport.PADEL.deuceTitle(rule),
                    Sport.PADEL.deuceShortDescription(rule),
                    tooltip = Sport.PADEL.deuceDescription(rule),
                )
            },
        )
        val totalPoints = SegmentedChoice(
            "new-project-padel-total-points",
            MatchRulesV1.TOTAL_POINTS_OPTIONS.map { SegmentedChoice.Option(it, "$it") },
        )
        val serveTurn = SegmentedChoice(
            "new-project-padel-serve-turn",
            MatchRulesV1.SERVE_TURN_POINTS_OPTIONS.map { SegmentedChoice.Option(it, tr("rules.serveTurn.points", "count" to it)) },
        )

        labels[format] = component.row(tr("rules.format"), format)
        component.text(formatDescription, indent = true)
        labels[deuce] = component.row(tr("rules.deuce"), deuce)
        labels[totalPoints] = component.row(tr("rules.totalPoints"), totalPoints)
        labels[serveTurn] = component.row(tr("rules.serveTurn"), serveTurn)

        format.addActionListener {
            val preset = (format.selectedItem as? Choice)?.value ?: return@addActionListener
            update { preset.applyTo(it) }
        }
        deuce.onChange { value -> update { it.copy(deuce = value) } }
        totalPoints.onChange { value -> update { it.copy(totalPoints = value) } }
        serveTurn.onChange { value -> update { it.copy(serveTurnPoints = value) } }

        return {
            val preset = MatchFormatPreset.of(rules, Sport.PADEL)
            for (i in 0 until format.itemCount) {
                if (format.getItemAt(i).value == preset && format.selectedIndex != i) format.selectedIndex = i
            }
            formatDescription.runs = listOf(TextRun(preset.description(Sport.PADEL), UiKit.font(12f), Palette.FG_2))
            deuce.selected = rules.deuce
            totalPoints.selected = rules.totalPoints
            serveTurn.selected = rules.serveTurnPoints

            val games = rules.structure == MatchStructure.SETS || rules.structure == MatchStructure.GAMES_ONLY
            val americano = rules.structure == MatchStructure.TOTAL_POINTS
            setEnabled(deuce, games)
            setEnabled(totalPoints, americano)
            setEnabled(serveTurn, americano)
        }
    }

    /** A combo box item with a display text. */
    private data class Choice(val value: MatchFormatPreset, val label: String) {
        override fun toString(): String = label
    }

    private fun update(change: (MatchRulesV1) -> MatchRulesV1) {
        if (updating) return
        rules = change(rules).normalized()
        refresh()
    }

    private fun refresh() {
        updating = true
        try {
            sync()
        } finally {
            updating = false
        }
    }

    private fun setEnabled(component: Component, enabled: Boolean) {
        component.isEnabled = enabled
        labels[component]?.foreground = if (enabled) Palette.FG_2 else Palette.FG_3
    }

    companion object {
        /** The sports that have a rules group. The other sports get their default rules. */
        val SPORTS: Set<Sport> = setOf(Sport.PADEL, Sport.TABLE_TENNIS)

        /** The match lengths of the table tennis row, in games. [MatchRulesV1.NO_MATCH_END] gives games with no match end. */
        val TABLE_TENNIS_BEST_OF = listOf(3, 5, 7, MatchRulesV1.NO_MATCH_END)

        /**
         * The rules that the group of [sport] starts with. Table tennis needs table tennis rules: other rules give the
         * default rules of table tennis.
         */
        fun startRules(sport: Sport, initial: MatchRulesV1): MatchRulesV1 {
            val rules = initial.normalized()
            return when {
                sport == Sport.TABLE_TENNIS && !rules.isRallyGames -> sport.defaultRules()
                sport != Sport.TABLE_TENNIS && rules.isRallyGames -> sport.defaultRules()
                else -> rules
            }
        }
    }
}
