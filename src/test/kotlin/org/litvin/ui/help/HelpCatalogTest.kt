package org.litvin.ui.help

import org.litvin.ui.commons.AppShortcuts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HelpCatalogTest {
    @Test
    fun pagesFollowApplicationWorkflowOrder() {
        assertEquals(
            listOf(
                HelpPage.OVERVIEW,
                HelpPage.PROJECTS,
                HelpPage.COLORS,
                HelpPage.CROP,
                HelpPage.DETECT,
                HelpPage.POINTS,
                HelpPage.ADVANCED_SCORING,
                HelpPage.STATISTICS,
                HelpPage.EXPORT,
                HelpPage.SHARE,
            ),
            HelpCatalog.pages.map { it.page },
        )
    }

    @Test
    fun everyPageHasWorkflowActionsGoodToKnowAndContextHelpShortcut() {
        HelpCatalog.pages.forEach { page ->
            assertTrue(page.summary.isNotBlank(), "${page.page} needs a summary")
            assertTrue(page.workflow.isNotEmpty(), "${page.page} needs workflow steps")
            assertTrue(page.actions.isNotEmpty(), "${page.page} needs actions")
            assertTrue(page.goodToKnow.isNotEmpty(), "${page.page} needs good-to-know items")
            assertTrue(
                page.shortcuts.any { it.shortcut == AppShortcuts.HELP },
                "${page.page} needs the shared F1 shortcut",
            )
        }
    }

    @Test
    fun editingPagesUseSharedShortcutDefinitions() {
        val points = HelpCatalog.content(HelpPage.POINTS).shortcuts.map { it.shortcut }
        val crop = HelpCatalog.content(HelpPage.CROP).shortcuts.map { it.shortcut }

        assertTrue(AppShortcuts.POINT_START in points)
        assertTrue(AppShortcuts.SHIFT_LEFT in points)
        assertTrue(AppShortcuts.SCORE_PLAYER_1 in points)
        assertTrue(AppShortcuts.TOGGLE_FRAME_STEP in points)
        assertTrue(AppShortcuts.SHIFT_UP in crop)
    }

    @Test
    fun `the Points help lists the zoom keys of the timeline`() {
        // The zoom keys are not AppShortcuts: the rows give the key chips. "Ctrl" and "+", or "⌘+" on macOS.
        val zoom = HelpCatalog.content(HelpPage.POINTS).shortcuts.filter { it.shortcut == null }
        assertEquals(listOf("+", "-", "0"), zoom.map { it.keys.last().takeLast(1) })
        zoom.forEach { row ->
            assertTrue(row.action.isNotBlank())
            assertTrue(row.keys.none { it.isBlank() }, "${row.keys}")
        }
    }
}
