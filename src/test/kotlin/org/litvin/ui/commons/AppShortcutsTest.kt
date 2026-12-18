package org.litvin.ui.commons

import javax.swing.KeyStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** B-68 E3b: the key names of Ctrl+R and Cmd+R, and the key strokes of the pack keys. */
class AppShortcutsTest {
    @Test
    fun `the key name shows Shift, Ctrl, and Cmd`() {
        // The names of Windows and Linux; macOS shows the symbols of its menus (the last test)
        assertEquals("Shift+R", AppShortcuts.displayName("shift R", mac = false))
        assertEquals("Ctrl+R", AppShortcuts.displayName("ctrl R", mac = false))
        assertEquals("Ctrl+Shift+R", AppShortcuts.displayName("ctrl shift R", mac = false))
        assertEquals("Cmd+R", AppShortcuts.displayName("meta R", mac = false))
        assertEquals("Cmd+Shift+R", AppShortcuts.displayName("meta shift R", mac = false))
        assertEquals("Ctrl+Left", AppShortcuts.displayName("ctrl LEFT", mac = false))
    }

    @Test
    fun `the pack keys are Ctrl+R and Ctrl+Shift+R, or Cmd on macOS, and are not R`() {
        val mac = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)
        // macOS shows the symbols of its menus: ⌘R and ⇧⌘R
        assertEquals(if (mac) "\u2318R" else "Ctrl+R", AppShortcuts.NEXT_PACK.display)
        assertEquals(if (mac) "\u21e7\u2318R" else "Ctrl+Shift+R", AppShortcuts.PREVIOUS_PACK.display)
        val strokes = listOf(AppShortcuts.NEXT_POINT, AppShortcuts.PREVIOUS_POINT, AppShortcuts.NEXT_PACK, AppShortcuts.PREVIOUS_PACK)
            .map { assertNotNull(KeyStroke.getKeyStroke(it.keyStroke), it.keyStroke) }
        assertTrue(strokes.toSet().size == 4, "Each key stroke must be different: $strokes")
    }

    @Test
    fun `the delete actions use Backspace and Delete on macOS, and Delete elsewhere (the user, 2026-12-18)`() {
        assertEquals(listOf("BACK_SPACE", "DELETE"), AppShortcuts.deleteStrokes(mac = true))
        assertEquals(listOf("DELETE"), AppShortcuts.deleteStrokes(mac = false))
        (AppShortcuts.deleteStrokes(true) + AppShortcuts.deleteStrokes(false)).forEach { assertNotNull(KeyStroke.getKeyStroke(it), it) }
        // The key hints: the macOS symbol of the delete key on macOS, the usual names elsewhere
        assertEquals("\u232b", AppShortcuts.MAC_DELETE)
        assertEquals(AppShortcuts.MAC_DELETE, AppShortcuts.deleteBadge(mac = true))
        assertEquals("Del", AppShortcuts.deleteBadge(mac = false))
        assertEquals(AppShortcuts.MAC_DELETE, AppShortcuts.displayName("BACK_SPACE", mac = true))
        // A key with Cmd has the symbols of the macOS menus (S6 Mac check, 2026-12-18: undo is ⌘Z)
        assertEquals("⌘Z", AppShortcuts.displayName("meta Z", mac = true))
        assertEquals("⇧⌘R", AppShortcuts.displayName("meta shift R", mac = true))
        assertEquals("Ctrl+Z", AppShortcuts.displayName("ctrl Z", mac = false))
        assertEquals(AppShortcuts.MAC_DELETE, AppShortcuts.displayName("DELETE", mac = true))
        assertEquals("Shift+${AppShortcuts.MAC_DELETE}", AppShortcuts.displayName("shift BACK_SPACE", mac = true))
        assertEquals(org.litvin.i18n.tr("key.delete"), AppShortcuts.displayName("DELETE", mac = false))
        // The shortcut of this system and its other key stroke give the same list
        assertEquals(AppShortcuts.deleteStrokes(), listOf(AppShortcuts.DELETE.keyStroke) + AppShortcuts.alsoBound(AppShortcuts.DELETE))
    }
}
