package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.ui.commons.UiKit
import javax.accessibility.AccessibleState
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The user (2026-12-22, option C): the "More options" block of step 3 with the clip times, closed by default. */
class OptionsGroupTest {
    @AfterTest
    fun tearDown() {
        I18n.install(Messages.english())
    }

    private fun group(beforeMs: Int = 500, afterMs: Int = 0) =
        OptionsGroup(WizardPages.padChoice("detect-pad-before", beforeMs), WizardPages.padChoice("detect-pad-after", afterMs))

    private fun edt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun OptionsGroup.find(name: String) = components.first { it.name == name }

    @Test
    fun `the block is closed by default and its first row has one entry for both clip times`() = edt {
        val group = group()
        assertFalse(group.open)
        assertEquals("More options", group.head.text)
        assertFalse(group.find("detect-pad-before").isVisible)
        assertFalse(group.find("detect-pad-after").isVisible)
        assertFalse(group.find("detect-clip-diagram").isVisible)
        assertEquals("Add time before and after the rally: 0.5 s / 0 s", group.head.summaryText)
    }

    @Test
    fun `a click, Enter or Space opens and closes the block, and an open block shows no rows in its head`() = edt {
        val group = group()
        val closedHeight = group.heightForWidth(836)
        group.head.doClick()
        assertTrue(group.open)
        assertTrue(group.find("detect-pad-before").isVisible && group.find("detect-pad-after").isVisible)
        assertTrue(group.heightForWidth(836) > closedHeight)
        val openHead = group.head.heightForWidth(834)
        group.head.open = false
        assertTrue(openHead < group.head.heightForWidth(834), "the open head has no rows")
        group.head.open = true
        // Enter has its own key binding; Space is the key of each button
        group.head.actionMap.get("detect-options-toggle").actionPerformed(null)
        assertFalse(group.open)
        assertFalse(group.find("detect-pad-before").isVisible)
    }

    @Test
    fun `line 2 changes with the clip times`() = edt {
        val group = group()
        @Suppress("UNCHECKED_CAST")
        (group.find("detect-pad-after") as javax.swing.JComboBox<Int>).selectedItem = 1500
        assertEquals("Add time before and after the rally: 0.5 s / 1.5 s", group.head.summaryText)
    }

    @Test
    fun `the closed head has each setting on its own row, also in German and Russian`() = edt {
        for (language in listOf(AppLanguage.SOURCE, AppLanguage.GERMAN, AppLanguage.RUSSIAN)) {
            I18n.install(Messages.of(language))
            val group = group()
            val head = group.head
            assertEquals(1, head.summaryLines(836).size)
            val oneRow = head.heightForWidth(836)
            // The 3 entries of the user: the clip times, and later the missed points and the GPU
            head.items = head.items + listOf("Look for missed points" to "on", "Use the GPU" to "on")
            val lines = head.summaryLines(836)
            assertEquals(head.items.map { (n, v) -> "$n: $v" }, lines, "$language")
            assertTrue(lines.none { "·" in it }, "$language: $lines")
            assertTrue(head.heightForWidth(836) > oneRow)
            // A narrow head wraps a long row between its words; no part is lost
            val narrow = head.summaryLines(OptionsHead.TEXT_X + 16 + 140)
            assertTrue(narrow.size > 3, "$language: $narrow")
            assertEquals(lines.joinToString(" "), narrow.joinToString(" "), "$language")
        }
    }

    @Test
    fun `the open block shows the recommended clip times, stronger when a value is different`() = edt {
        val group = group(beforeMs = 500, afterMs = 1000)
        group.open = true
        val before = group.find("detect-pad-before-recommended") as RecommendedLabel
        val after = group.find("detect-pad-after-recommended") as RecommendedLabel
        assertTrue(before.isVisible && after.isVisible)
        // The values of a new user: one place in the code
        assertEquals("Recommended: ${WizardTexts.seconds(org.litvin.autodetect.DetectSettings.NEW_USER_PAD_BEFORE_MS / 1000.0)}", before.text)
        assertEquals("Recommended: 0.5 s", before.text)
        assertEquals("Recommended: 0 s", after.text)
        assertFalse(before.changed)
        assertTrue(after.changed)
        assertEquals(org.litvin.ui.commons.Palette.FG_3, before.foreground)
        assertEquals(org.litvin.ui.commons.Palette.FG, after.foreground)
        assertEquals("Recommended: 0 s", group.find("detect-pad-after").accessibleContext.accessibleDescription)
        @Suppress("UNCHECKED_CAST")
        (group.find("detect-pad-after") as javax.swing.JComboBox<Int>).selectedItem = 0
        assertFalse(after.changed)
        assertEquals(org.litvin.ui.commons.Palette.FG_3, after.foreground)
        // The closed block has no recommended values
        group.open = false
        assertFalse(before.isVisible || after.isVisible)
    }

    @Test
    fun `the missed points switch - a closed row, the recommended value at the bottom right, and no overlap in German and Russian`() = edt {
        for (language in listOf(AppLanguage.SOURCE, AppLanguage.GERMAN, AppLanguage.RUSSIAN)) {
            I18n.install(Messages.of(language))
            val box = org.litvin.ui.commons.SwitchBox("").apply { isSelected = true }
            val group = OptionsGroup(WizardPages.padChoice("detect-pad-before", 500), WizardPages.padChoice("detect-pad-after", 0), box)
            val on = WizardTexts.onOff(true)
            assertEquals(2, group.head.summaryLines(836).size, "$language")
            assertEquals("${WizardTexts.DEEP_SEARCH}: $on", group.head.summaryLines(836)[1])
            group.open = true
            val row = group.find("detect-deep-search-row") as SwitchRow
            assertTrue(row.isVisible)
            assertEquals(WizardTexts.recommended(on), row.recommendedLabel.text)
            assertFalse(row.recommendedLabel.changed)
            assertEquals(WizardTexts.DEEP_SEARCH, box.accessibleContext.accessibleName)
            assertTrue(box.accessibleContext.accessibleDescription.endsWith(row.recommendedLabel.text))
            box.doClick()
            assertTrue(row.recommendedLabel.changed)
            assertEquals(org.litvin.ui.commons.Palette.FG, row.recommendedLabel.foreground)
            group.open = false
            assertEquals("${WizardTexts.DEEP_SEARCH}: ${WizardTexts.onOff(false)}", group.head.summaryLines(836)[1])
            // The layout at a narrow width: the switch at the top right, the label at the bottom right, no overlap
            for (width in listOf(300, 560)) {
                row.setSize(width, row.heightForWidth(width))
                row.doLayout()
                val help = row.components.first { it is org.litvin.ui.commons.WrapText && it.y > box.y + box.height - 1 }
                val label = row.recommendedLabel
                assertEquals(width, box.x + box.width, "$language $width: the switch is at the right")
                assertEquals(width, label.x + label.width, "$language $width: the label is at the right")
                assertEquals(help.y + help.height, label.y + label.height, "$language $width: the label ends with the help text")
                assertTrue(help.x + help.width <= label.x, "$language $width: the help text runs into the label")
                assertTrue(row.height >= label.y + label.height)
            }
        }
    }

    @Test
    fun `B-83 - an unfinished run with the switch off shows no deep step, a run of before continues with it`() {
        val run = EarlierRun(null, null, finished = false, error = null, openStage = null, doneStages = emptyList(), runSeconds = null,
            rallies = null, partial = false, imported = false, rangeMs = null, deepSearch = false)
        assertFalse(run.showsDeep(serve = true))
        assertTrue(run.copy(deepSearch = true).showsDeep(serve = true))
        assertTrue(run.copy(deepSearch = null).showsDeep(serve = true))
    }

    @Test
    fun `a screen reader gets the title, the rows and the state`() = edt {
        val group = group()
        val context = group.head.accessibleContext
        assertEquals("More options", context.accessibleName)
        assertEquals(group.head.summaryText, context.accessibleDescription)
        assertTrue(context.accessibleStateSet.contains(AccessibleState.COLLAPSED))
        group.head.doClick()
        assertTrue(context.accessibleStateSet.contains(AccessibleState.EXPANDED))
        assertEquals("Add time before the rally", group.find("detect-pad-before").accessibleContext.accessibleName)
        assertEquals("Add time after the rally", group.find("detect-pad-after").accessibleContext.accessibleName)
    }
}
