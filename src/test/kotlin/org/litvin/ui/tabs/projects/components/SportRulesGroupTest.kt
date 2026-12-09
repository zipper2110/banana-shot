package org.litvin.ui.tabs.projects.components

import org.litvin.scoring.DeuceRule
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Sport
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
    fun `only padel has a rules group`() {
        // Table tennis has no rules group since 2026-12-08: a new project gets games with no match end.
        assertEquals(setOf(Sport.PADEL), SportRulesGroup.SPORTS)
        assertFailsWith<IllegalArgumentException> { SportRulesGroup(Sport.TENNIS, MatchRulesV1()) }
        assertFailsWith<IllegalArgumentException> { SportRulesGroup(Sport.TABLE_TENNIS, Sport.TABLE_TENNIS.defaultRules()) }
    }

    @Test
    fun `a new table tennis project gets games to 11 with no match end`() {
        assertEquals(MatchRulesV1.rallyGames(bestOf = MatchRulesV1.NO_MATCH_END), Sport.TABLE_TENNIS.defaultRules())
        assertFalse(Sport.TABLE_TENNIS.defaultRules().hasMatchEnd())
        assertEquals(11, Sport.TABLE_TENNIS.defaultRules().tiebreakPoints)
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
