package org.litvin.ui.tabs.points.ui

import org.junit.jupiter.api.Test
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScorePairV1
import org.litvin.scoring.SetGamesV1
import java.awt.Color
import java.awt.Container
import javax.swing.AbstractButton
import javax.swing.JTextField
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OverrideScoreDialogTest {
    private val computed = ComputedScore(
        sets = listOf(SetGamesV1(7, 6, 7, 4)),
        games = ScorePairV1(2, 1),
        points = ScorePairV1(2, 1),
    )

    private fun dialog(
        current: ScoreOverrideV1 = ScoreOverrideV1(),
        tiebreakOf: (ScoreOverrideV1) -> Boolean = { false },
        computed: ComputedScore = this.computed,
    ) =
        OverrideScoreDialog(
            null,
            OverrideScoreInput(
                pointNumber = 12,
                computed = computed,
                current = current,
                p1Name = "Vika",
                p2Name = "Dima",
                p1Color = Color.BLUE,
                p2Color = Color.GREEN,
                tiebreakOf = tiebreakOf,
            ),
        )

    @Test
    fun withoutChangesTheOverrideIsEmpty() {
        SwingUtilities.invokeAndWait {
            val dialog = dialog()
            assertTrue(dialog.buildOverride().isEmpty())
            assertFalse(dialog.gamesPart.typed)
            dialog.dispose()
        }
    }

    @Test
    fun aChangedPartIsTypedAndTheOtherPartsStayAuto() {
        SwingUtilities.invokeAndWait {
            val dialog = dialog()
            dialog.gamesFields.first.text = "5"

            val override = dialog.buildOverride()
            assertEquals(ScorePairV1(5, 1), override.games)
            assertEquals(null, override.sets)
            assertEquals(null, override.points)
            dialog.dispose()
        }
    }

    @Test
    fun aSetKeepsItsTiebreakWhileItsGamesStayTheSame() {
        SwingUtilities.invokeAndWait {
            val dialog = dialog()
            dialog.setFields[0].first.text = "7"
            assertEquals(listOf(SetGamesV1(7, 6, 7, 4)), dialog.buildOverride().sets)

            dialog.setFields[0].second.text = "5"
            assertEquals(listOf(SetGamesV1(7, 5)), dialog.buildOverride().sets)
            dialog.dispose()
        }
    }

    @Test
    fun theDialogShowsTheCurrentOverride() {
        SwingUtilities.invokeAndWait {
            val dialog = dialog(current = ScoreOverrideV1(games = ScorePairV1(4, 4)))
            assertTrue(dialog.gamesPart.typed)
            assertEquals("4", dialog.gamesFields.first.text)
            assertEquals(ScoreOverrideV1(games = ScorePairV1(4, 4)), dialog.buildOverride())
            dialog.dispose()
        }
    }

    @Test
    fun gamesThatStartATiebreakGiveNumberPoints() {
        SwingUtilities.invokeAndWait {
            val dialog = dialog(tiebreakOf = { it.games == ScorePairV1(6, 6) })
            assertFalse(dialog.tiebreakPoints)
            dialog.gamesFields.first.text = "6"
            dialog.gamesFields.second.text = "6"
            assertTrue(dialog.tiebreakPoints)
            dialog.dispose()
        }
    }

    @Test
    fun theTeamNamesStayVisibleWithFiveSets() {
        SwingUtilities.invokeAndWait {
            val fiveSets = computed.copy(sets = List(5) { SetGamesV1(6, 4) })
            val dialog = dialog(computed = fiveSets)
            val names = sideLabels(dialog)
            assertEquals(2, names.size)
            names.forEach { assertTrue(it.width >= 70, "A team name has a width of ${it.width} px") }
            dialog.dispose()
        }
    }

    private val tableTennis = ComputedScore(
        sets = listOf(SetGamesV1(11, 7), SetGamesV1(9, 11)),
        games = ScorePairV1(0, 0),
        points = ScorePairV1(5, 3),
    )

    private fun tableTennisDialog(current: ScoreOverrideV1 = ScoreOverrideV1(), maxGames: Int = 7) =
        OverrideScoreDialog(
            null,
            OverrideScoreInput(
                pointNumber = 40,
                computed = tableTennis,
                current = current,
                p1Name = "Vika",
                p2Name = "Dima",
                p1Color = Color.BLUE,
                p2Color = Color.GREEN,
                showSets = true,
                showGames = false,
                maxSets = maxGames,
                // The engine leaves the game phase at the end of the match. The dialog still shows numbers.
                tiebreakOf = { false },
                rallyGames = true,
            ),
        )

    @Test
    fun tableTennisShowsTheFinishedGamesAndPlainPoints() {
        SwingUtilities.invokeAndWait {
            val dialog = tableTennisDialog()
            assertTrue(dialog.tiebreakPoints)
            assertEquals(listOf("11", "7", "9", "11"), dialog.setFields.flatMap { listOf(it.first.text, it.second.text) })
            assertEquals("5", (find(dialog, "override-points-number-1") as JTextField).text)
            assertEquals(null, find(dialog, "override-games-1"))
            assertEquals(null, find(dialog, "override-points-1"))
            assertTrue(dialog.buildOverride().isEmpty())
            dialog.dispose()
        }
    }

    @Test
    fun aTypedTableTennisGameGivesTheGamePointsAsASet() {
        SwingUtilities.invokeAndWait {
            val dialog = tableTennisDialog()
            dialog.setFields[1].first.text = "13"
            (find(dialog, "override-points-number-2") as JTextField).text = "4"

            val override = dialog.buildOverride()
            assertEquals(listOf(SetGamesV1(11, 7), SetGamesV1(13, 11)), override.sets)
            assertEquals(ScorePairV1(5, 4), override.points)
            assertEquals(null, override.games)
            dialog.dispose()
        }
    }

    @Test
    fun aTableTennisMatchOfSevenGamesAcceptsSevenFinishedGames() {
        SwingUtilities.invokeAndWait {
            val dialog = tableTennisDialog()
            val add = find(dialog, "override-add-set") as AbstractButton
            repeat(6) { add.doClick() }
            assertEquals(7, dialog.setFields.size)
            assertFalse(add.isEnabled)
            assertEquals(7, dialog.buildOverride().sets?.size)
            dialog.dispose()
        }
    }

    @Test
    fun aPracticeWithManyGamesScrollsAndKeepsTheDialogOnTheScreen() {
        SwingUtilities.invokeAndWait {
            // A table tennis practice with no match end: 20 finished games.
            val many = tableTennis.copy(sets = List(20) { SetGamesV1(11, it % 10) })
            val dialog = OverrideScoreDialog(
                null,
                OverrideScoreInput(
                    pointNumber = 300,
                    computed = many,
                    current = ScoreOverrideV1(),
                    p1Name = "Lena",
                    p2Name = "Mia",
                    p1Color = Color.RED,
                    p2Color = Color.GREEN,
                    showSets = true,
                    showGames = false,
                    maxSets = 99,
                    tiebreakOf = { false },
                    rallyGames = true,
                ),
            )
            val add = find(dialog, "override-add-set") as AbstractButton
            assertEquals(20, dialog.setFields.size)
            assertTrue(add.isEnabled)
            add.doClick()
            assertEquals(21, dialog.buildOverride().sets?.size)
            assertTrue(dialog.width <= 900 + 40, "The dialog has a width of ${dialog.width} px")
            assertTrue(find(dialog.contentPane, "override-set-21-1") != null)
            dialog.dispose()
        }
    }

    private fun find(root: java.awt.Component, name: String): java.awt.Component? {
        if (root.name == name) return root
        if (root is Container) root.components.forEach { child -> find(child, name)?.let { return it } }
        return null
    }

    private fun sideLabels(root: Container): List<java.awt.Component> = root.components.flatMap { child ->
        val own = if (child.javaClass.simpleName == "SideLabel") listOf(child) else emptyList()
        own + if (child is Container) sideLabels(child) else emptyList()
    }
}
