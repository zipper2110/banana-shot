package org.litvin.ui.tabs.stats

import org.litvin.i18n.tr
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

class ScopeControlTest {
    private val sevenGames = listOf("11-9", "8-11", "11-7", "13-11", "9-11", "11-6", "12-10")

    private fun control(width: Int, games: Boolean, scores: List<String> = sevenGames): ScopeControl {
        lateinit var control: ScopeControl
        SwingUtilities.invokeAndWait {
            control = ScopeControl {}.apply {
                show(scores, 0, games)
                setSize(width, preferredSize.height)
                doLayout()
            }
        }
        return control
    }

    @Test
    fun aTableTennisMatchShowsGamesInPlaceOfSets() {
        val buttons = control(2000, games = true).buttons

        assertEquals(8, buttons.size)
        assertEquals(tr("stats.scope.match"), buttons[0].shownTitle)
        assertEquals(tr("stats.scope.game", "number" to 7), buttons[7].shownTitle)
        assertEquals("${tr("stats.scope.game", "number" to 7)}, 12-10", buttons[7].accessibleContext.accessibleName)
    }

    @Test
    fun withLittleSpaceTheGameButtonsShowShortTitles() {
        // The narrowest scope row: about 60 px for each of the 8 buttons.
        val buttons = control(StatsColumns.MIN_WIDTH - 12, games = true).buttons

        assertEquals(tr("stats.scope.gameShort", "number" to 7), buttons[7].shownTitle)
    }

    @Test
    fun theSetsOfTennisKeepTheirTitles() {
        val buttons = control(StatsColumns.MIN_WIDTH - 12, games = false, scores = listOf("6-4", "3-6", "7-6")).buttons

        assertEquals(tr("override.set", "number" to 3), buttons[3].shownTitle)
    }
}
