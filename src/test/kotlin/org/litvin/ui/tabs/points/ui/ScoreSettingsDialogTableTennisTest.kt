package org.litvin.ui.tabs.points.ui

import org.junit.jupiter.api.extension.ExtendWith
import org.litvin.scoring.MatchFormatPreset
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Sport
import org.litvin.shared.util.PaidEdition
import java.awt.Component
import java.awt.Container
import javax.swing.AbstractButton
import javax.swing.JComboBox
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Scoring rules dialog of a table tennis project (B-79, TT-5). */
@ExtendWith(PaidEdition::class)
class ScoreSettingsDialogTableTennisTest {
    private fun settings(sport: Sport, rules: MatchRulesV1 = sport.defaultRules()) = ScoreSettings(
        player1Name = "Vika",
        player2Name = "Dima",
        player1ColorHex = "#FF0000",
        player2ColorHex = "#0000FF",
        rules = rules,
        sport = sport,
    )

    private fun onDialog(initial: ScoreSettings, block: (ScoreSettingsDialog) -> Unit) {
        SwingUtilities.invokeAndWait {
            val dialog = ScoreSettingsDialog(null, initial)
            try {
                block(dialog)
            } finally {
                dialog.dispose()
            }
        }
    }

    private val tableTennisIndex = Sport.entries.indexOf(Sport.TABLE_TENNIS)
    private val tennisIndex = Sport.entries.indexOf(Sport.TENNIS)

    @Test
    fun `table tennis shows the table tennis formats`() = onDialog(settings(Sport.TABLE_TENNIS)) { dialog ->
        val format = dialog.find("score-settings-format") as JComboBox<*>
        val shown = (0 until format.itemCount).map { format.getItemAt(it).toString() }
        assertEquals(MatchFormatPreset.forSport(Sport.TABLE_TENNIS).map { it.title(Sport.TABLE_TENNIS) }, shown)
        assertEquals(MatchFormatPreset.TT_BEST_OF_5.title(Sport.TABLE_TENNIS), format.selectedItem.toString())
    }

    @Test
    fun `table tennis hides the tennis rules, manual scoring, and the scoring mode`() =
        onDialog(settings(Sport.TABLE_TENNIS)) { dialog ->
            dialog.button("score-settings-custom-rules").doClick()
            assertFalse(dialog.find("score-settings-deuce")!!.isShowingInTree())
            listOf("score-settings-sets", "score-settings-games-per-set", "score-settings-set-tiebreak",
                "score-settings-tiebreak-points", "score-settings-final-set", "score-settings-total-points",
                "score-settings-serve-turn").forEach { assertFalse(dialog.find(it)!!.isShowingInTree(), it) }
            assertTrue(dialog.find("score-settings-tt-best-of")!!.isShowingInTree())
            assertTrue(dialog.find("score-settings-tt-game-points")!!.isShowingInTree())
            assertFalse(dialog.find("score-settings-manual-group")!!.isVisible)
            // Only tennis has advanced mode.
            assertFalse(dialog.find("score-settings-mode-group")!!.isVisible)
        }

    @Test
    fun `the custom table tennis rows give best of 7 games to 21 points`() = onDialog(settings(Sport.TABLE_TENNIS)) { dialog ->
        dialog.button("score-settings-custom-rules").doClick()
        dialog.button("score-settings-tt-best-of-${MatchRulesV1.RALLY_BEST_OF_OPTIONS.indexOf(7)}").doClick()
        dialog.button("score-settings-tt-game-points-${MatchRulesV1.RALLY_GAME_POINTS_OPTIONS.indexOf(21)}").doClick()
        dialog.button("score-settings-save").doClick()
        val rules = dialog.result!!.rules
        assertEquals(MatchRulesV1.rallyGames(bestOf = 7, gamePoints = 21), rules)
        assertEquals(5, rules.serveTurnPoints)
    }

    @Test
    fun `each choice of the table tennis rows shows its full text`() = onDialog(settings(Sport.TABLE_TENNIS)) { dialog ->
        dialog.button("score-settings-custom-rules").doClick()
        dialog.pack()
        dialog.validate()
        for (row in listOf("score-settings-tt-best-of", "score-settings-tt-game-points")) {
            val choices = (dialog.find(row) as Container).components.filterIsInstance<AbstractButton>()
            assertTrue(choices.isNotEmpty(), row)
            choices.forEach { choice ->
                assertTrue(choice.width >= choice.preferredSize.width, "\"${choice.text}\" in $row: ${choice.width} < ${choice.preferredSize.width}")
            }
        }
    }

    @Test
    fun `a change to table tennis and back resets the rules to the defaults of the sport`() =
        onDialog(settings(Sport.TENNIS, MatchRulesV1(bestOfSets = 5, manualScoring = true))) { dialog ->
            dialog.button("score-settings-sport-$tableTennisIndex").doClick()
            assertFalse(dialog.find("score-settings-deuce")!!.isShowingInTree())
            dialog.button("score-settings-save").doClick()
            assertEquals(Sport.TABLE_TENNIS, dialog.result!!.sport)
            assertEquals(Sport.TABLE_TENNIS.defaultRules(), dialog.result!!.rules)

            dialog.button("score-settings-sport-$tennisIndex").doClick()
            assertTrue(dialog.find("score-settings-deuce")!!.isShowingInTree())
            assertTrue(dialog.find("score-settings-manual-group")!!.isVisible)
            dialog.button("score-settings-save").doClick()
            assertEquals(Sport.TENNIS.defaultRules(), dialog.result!!.rules)
        }

    /** True when the component and all its parents up to the dialog are visible. */
    private fun Component.isShowingInTree(): Boolean {
        var c: Component? = this
        while (c != null && c !is ScoreSettingsDialog) {
            if (!c.isVisible) return false
            c = c.parent
        }
        return true
    }

    private fun Container.button(name: String): AbstractButton = find(name) as AbstractButton

    private fun Component.find(name: String): Component? {
        if (this.name == name) return this
        if (this is Container) components.forEach { child -> child.find(name)?.let { return it } }
        return null
    }
}
