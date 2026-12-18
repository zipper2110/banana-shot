package org.litvin.ui.commons

import org.litvin.i18n.tr

/**
 * A keyboard shortcut. [keyStroke] is the form of `KeyStroke.getKeyStroke`. [display] is the key name for the user,
 * in the app language ("Space", "Espacio"). The letter keys stay the same in all languages (B-11 plan, section 8).
 */
data class AppShortcut(
    val keyStroke: String,
) {
    val display: String get() = AppShortcuts.displayName(keyStroke)
}

object AppShortcuts {
    private val isMac: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

    val HELP = AppShortcut("F1")

    /** The Help key of macOS apps, in the Help menu of the menu bar. F1 also works. */
    const val MAC_HELP = "⌘?"

    /** The key of the Help texts: [MAC_HELP] on macOS, else F1. */
    val helpKey: String get() = if (isMac) MAC_HELP else "F1"

    /**
     * The name of the delete key of a Mac keyboard (it sends Backspace): the symbol of the macOS menus. On macOS, all key
     * hints of the delete actions show it: the key names, the button badges and the Help (the user, 2026-12-18).
     */
    const val MAC_DELETE = "⌫"
    val PLAY_PAUSE = AppShortcut("SPACE")
    /**
     * Enter starts a point. It is the only point start key that the app shows. [alsoBound] keeps C, the old key, so
     * that it still works for users who know it. No text names C.
     */
    val POINT_START = AppShortcut("ENTER")
    val CANCEL_PENDING = AppShortcut("ESCAPE")
    val TOGGLE_FAVORITE = AppShortcut("A")
    /**
     * The key labeled "delete" on a Mac keyboard sends Backspace. A Mac keyboard has no forward Delete key, or only
     * Fn+delete. Thus on macOS the shortcut is Backspace, and [alsoBound] keeps the forward Delete key (B-13).
     */
    val DELETE = AppShortcut(if (isMac) "BACK_SPACE" else "DELETE")
    val LEFT = AppShortcut("LEFT")
    val RIGHT = AppShortcut("RIGHT")
    val UP = AppShortcut("UP")
    val DOWN = AppShortcut("DOWN")
    val SHIFT_LEFT = AppShortcut("shift LEFT")
    val SHIFT_RIGHT = AppShortcut("shift RIGHT")
    val SHIFT_UP = AppShortcut("shift UP")
    val SHIFT_DOWN = AppShortcut("shift DOWN")
    val SCORE_PLAYER_1 = AppShortcut("Q")
    val SCORE_NO_POINT = AppShortcut("W")
    val SCORE_PLAYER_2 = AppShortcut("E")
    val NEXT_POINT = AppShortcut("R")
    val SWITCH_SERVE = AppShortcut("S")
    val PREVIOUS_POINT = AppShortcut("shift R")

    /**
     * Ctrl+R and Ctrl+Shift+R (Cmd on macOS) go to the first clip of the next and the previous pack (B-68). The key
     * stroke has the modifier, so the binding of R does not fire for it. On macOS, the menu bar has no item with Cmd+R.
     */
    val NEXT_PACK = AppShortcut(if (isMac) "meta R" else "ctrl R")
    val PREVIOUS_PACK = AppShortcut(if (isMac) "meta shift R" else "ctrl shift R")
    val TOGGLE_FRAME_STEP = AppShortcut("F")

    /** Undo in the review: Ctrl+Z, and Cmd+Z on macOS, as in the other Mac apps (S6 Mac check, 2026-12-18). */
    val UNDO = AppShortcut(if (isMac) "meta Z" else "ctrl Z")

    /** Advanced mode (B-68): X ends the pending point as a serve fault, and L as a let. */
    val SERVE_FAULT = AppShortcut("X")
    val LET = AppShortcut("L")

    /**
     * The ending keys of advanced mode (B-68). The keys 1 to 4 give the point to player 1, and the keys 0 to 7 give it
     * to player 2. The outer keys are the winners, so the keys mirror the two sides. [alsoBound] adds the numpad digit
     * and the Shift form: on an AZERTY keyboard, the digits of the top row need Shift.
     */
    val ENDING_P1_WINNER = AppShortcut("1")
    val ENDING_P2_FORCED_ERROR = AppShortcut("2")
    val ENDING_P2_UNFORCED_ERROR = AppShortcut("3")
    val ENDING_P1_ACE = AppShortcut("4")
    val ENDING_P2_ACE = AppShortcut("7")
    val ENDING_P1_UNFORCED_ERROR = AppShortcut("8")
    val ENDING_P1_FORCED_ERROR = AppShortcut("9")
    val ENDING_P2_WINNER = AppShortcut("0")

    /**
     * The unreturned serve (B-76). It always gives the point to the server, so one key is sufficient: Z selects the
     * button of the server. With no known server, Z does nothing, as the ace keys.
     */
    val ENDING_UNRETURNED_SERVE = AppShortcut("Z")
    private val ENDING_ALSO_BOUND = mapOf(
        ENDING_P1_WINNER to listOf("NUMPAD1", "shift 1"),
        ENDING_P2_FORCED_ERROR to listOf("NUMPAD2", "shift 2"),
        ENDING_P2_UNFORCED_ERROR to listOf("NUMPAD3", "shift 3"),
        ENDING_P1_ACE to listOf("NUMPAD4", "shift 4"),
        ENDING_P2_ACE to listOf("NUMPAD7", "shift 7"),
        ENDING_P1_UNFORCED_ERROR to listOf("NUMPAD8", "shift 8"),
        ENDING_P1_FORCED_ERROR to listOf("NUMPAD9", "shift 9"),
        ENDING_P2_WINNER to listOf("NUMPAD0", "shift 0"),
    )

    /**
     * The key strokes of the delete actions on macOS ([mac]) or on another system: on macOS Backspace (the delete key of
     * a Mac keyboard) and the forward Delete key of an external keyboard; else Delete.
     */
    fun deleteStrokes(mac: Boolean = isMac): List<String> = if (mac) listOf("BACK_SPACE", "DELETE") else listOf("DELETE")

    /** The short key name of the delete actions on a button badge: [MAC_DELETE] on macOS ([mac]), else "Del". */
    fun deleteBadge(mac: Boolean = isMac): String = if (mac) MAC_DELETE else "Del"

    /** The other key strokes of [shortcut] that the app also binds. */
    fun alsoBound(shortcut: AppShortcut): List<String> = when {
        shortcut == DELETE && isMac -> listOf("DELETE")
        shortcut == POINT_START -> listOf("C")
        else -> ENDING_ALSO_BOUND[shortcut].orEmpty()
    }

    /**
     * The key name of [keyStroke] from the catalog. The app does not use `KeyEvent.getKeyText`, because the JDK gives
     * that name in the language of Windows, not in the app language. The modifiers "shift", "ctrl", and "meta" (Cmd on
     * macOS) come first, in the order of [keyStroke]: "meta shift R" gives "Cmd+Shift+R".
     */
    fun displayName(keyStroke: String): String = displayName(keyStroke, isMac)

    /** [displayName] on macOS ([mac]) or on another system. */
    internal fun displayName(keyStroke: String, mac: Boolean): String {
        // On macOS, a key with Cmd has the symbols of the macOS menus: "meta Z" gives "⌘Z", "meta shift R" gives "⇧⌘R"
        if (mac && "meta" in keyStroke.split(' ')) return macSymbols(keyStroke)
        if (keyStroke.startsWith("shift ")) return tr("key.withShift", "key" to displayName(keyStroke.removePrefix("shift "), mac))
        if (keyStroke.startsWith("ctrl ")) return tr("key.withCtrl", "key" to displayName(keyStroke.removePrefix("ctrl "), mac))
        if (keyStroke.startsWith("meta ")) return tr("key.withCmd", "key" to displayName(keyStroke.removePrefix("meta "), mac))
        return when (keyStroke) {
            "SPACE" -> tr("key.space")
            "DELETE", "BACK_SPACE" -> if (mac) MAC_DELETE else tr("key.delete")
            // Most Mac keyboards need Fn for F1. On macOS, the Help menu has Cmd+? (B-13, MacIntegration).
            "F1" -> if (mac) MAC_HELP else "F1"
            "LEFT" -> tr("key.left")
            "RIGHT" -> tr("key.right")
            "UP" -> tr("key.up")
            "DOWN" -> tr("key.down")
            "ENTER" -> tr("key.enter")
            "ESCAPE" -> tr("key.escape")
            else -> keyStroke
        }
    }

    /** [keyStroke] with Cmd in the form of the macOS menus: the modifier symbols in the order ⌃⌥⇧⌘, then the key. */
    private fun macSymbols(keyStroke: String): String {
        val parts = keyStroke.split(' ')
        val modifiers = parts.dropLast(1).toSet()
        val symbols = listOf("ctrl" to "⌃", "alt" to "⌥", "shift" to "⇧", "meta" to "⌘").filter { it.first in modifiers }.joinToString("") { it.second }
        return symbols + displayName(parts.last(), true)
    }
}
