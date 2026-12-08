package org.litvin.ui.tabs.projects.components

import org.litvin.scoring.DeuceRule
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Sport
import org.litvin.ui.commons.SegmentedChoice
import java.awt.Component
import java.awt.Container
import javax.swing.AbstractButton
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The rules group of each sport in the "New project" dialog. */
class SportRulesGroupTest {
    @Test
    fun `only padel and table tennis have a rules group`() {
        assertEquals(setOf(Sport.PADEL, Sport.TABLE_TENNIS), SportRulesGroup.SPORTS)
        assertFailsWith<IllegalArgumentException> { SportRulesGroup(Sport.TENNIS, MatchRulesV1()) }
    }

    @Test
    fun `the table tennis group offers best of 3, 5, and 7 games and no end, and starts with best of 5`() = onEdt {
        val group = SportRulesGroup(Sport.TABLE_TENNIS, Sport.TABLE_TENNIS.defaultRules())
        assertEquals(listOf(3, 5, 7, MatchRulesV1.NO_MATCH_END), SportRulesGroup.TABLE_TENNIS_BEST_OF)
        assertEquals(MatchRulesV1.rallyGames(bestOf = 5), group.rules)
        assertNotNull(group.component.find("new-project-table-tennis-best-of-3"))
        assertNull(group.component.find("new-project-table-tennis-best-of-4"))
        // Table tennis shows no padel rows.
        assertNull(group.component.find("new-project-padel-deuce"))
    }

    @Test
    fun `a click on best of 7 gives table tennis rules of 7 games`() = onEdt {
        val group = SportRulesGroup(Sport.TABLE_TENNIS, Sport.TABLE_TENNIS.defaultRules())
        group.component.button("new-project-table-tennis-best-of-2").doClick()
        assertEquals(MatchRulesV1.rallyGames(bestOf = 7), group.rules)
        group.component.button("new-project-table-tennis-best-of-0").doClick()
        assertEquals(MatchRulesV1.rallyGames(bestOf = 3), group.rules)
    }

    @Test
    fun `a click on no end gives table tennis games with no match end`() = onEdt {
        val group = SportRulesGroup(Sport.TABLE_TENNIS, Sport.TABLE_TENNIS.defaultRules())
        group.component.button("new-project-table-tennis-best-of-3").doClick()
        assertEquals(MatchRulesV1.rallyGames(bestOf = MatchRulesV1.NO_MATCH_END), group.rules)
        assertFalse(group.rules.hasMatchEnd())
    }

    @Test
    fun `remembered rules with no match end select no end`() = onEdt {
        val group = SportRulesGroup(Sport.TABLE_TENNIS, MatchRulesV1.rallyGames(bestOf = MatchRulesV1.NO_MATCH_END))
        val bestOf = group.component.find("new-project-table-tennis-best-of") as SegmentedChoice<*>
        assertEquals(MatchRulesV1.NO_MATCH_END, bestOf.selected)
    }

    @Test
    fun `a new best of keeps games to 21 points`() = onEdt {
        val group = SportRulesGroup(Sport.TABLE_TENNIS, MatchRulesV1.rallyGames(bestOf = 5, gamePoints = 21))
        group.component.button("new-project-table-tennis-best-of-0").doClick()
        assertEquals(MatchRulesV1.rallyGames(bestOf = 3, gamePoints = 21), group.rules)
        assertEquals(5, group.rules.serveTurnPoints)
    }

    @Test
    fun `rules of another sport give the default rules of the group sport`() {
        assertEquals(Sport.TABLE_TENNIS.defaultRules(), SportRulesGroup.startRules(Sport.TABLE_TENNIS, MatchRulesV1()))
        assertEquals(Sport.PADEL.defaultRules(), SportRulesGroup.startRules(Sport.PADEL, MatchRulesV1.rallyGames()))
        val goldenPoint = Sport.PADEL.defaultRules().copy(deuce = DeuceRule.NO_AD)
        assertEquals(goldenPoint, SportRulesGroup.startRules(Sport.PADEL, goldenPoint))
    }

    @Test
    fun `the padel group keeps its rows`() = onEdt {
        val group = SportRulesGroup(Sport.PADEL, Sport.PADEL.defaultRules())
        listOf("new-project-padel-format", "new-project-padel-deuce", "new-project-padel-total-points", "new-project-padel-serve-turn")
            .forEach { assertNotNull(group.component.find(it), it) }
        assertNull(group.component.find("new-project-table-tennis-best-of"))
    }

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun Container.button(name: String): AbstractButton = find(name) as AbstractButton

    private fun Component.find(name: String): Component? {
        if (this.name == name) return this
        if (this is Container) components.forEach { child -> child.find(name)?.let { return it } }
        return null
    }
}
