package org.litvin.ui.commons

import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.KeyEventDispatcher
import java.awt.KeyEventPostProcessor
import java.awt.KeyboardFocusManager
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.text.JTextComponent

/**
 * B-89: the letter hotkeys work with each keyboard layout. The bindings of the app use the key codes VK_A..VK_Z.
 * When the layout gives a Latin letter for a key, the hotkey follows that letter (AZERTY, QWERTZ and Dvorak do not
 * change). When it gives a letter that is not Latin (Russian, Ukrainian, Greek), the hotkey follows the place of the
 * key on the US keyboard.
 *
 * Windows gives VK_A..VK_Z by the place of the key for these layouts, so its events do not change. A key event with
 * the key code VK_UNDEFINED or an extended key code (0x01000000 + the character) gets the key code of its Latin
 * letter: from the raw key code of the system (the place of the key), and only without one from a table of the
 * characters of the Russian, Ukrainian and Greek layouts. One [KeyEventDispatcher] changes the key code of the event
 * before Swing reads the bindings, for all windows and dialogs. KEY_TYPED events do not change, so typing does not
 * change, and no action fires two times.
 *
 * With the property `bananashot.keyLog=true`, a key log writes each key press to the app log (a tool for the dev
 * run). It writes nothing while a text component has the focus.
 */
internal object LatinKeys {
    private val logger = KotlinLogging.logger {}

    /** The system that made the raw key code of an event. */
    enum class KeySystem { WINDOWS, MAC, LINUX }

    const val KEY_LOG_PROPERTY = "bananashot.keyLog"

    private const val EXTENDED = 0x01000000

    @Volatile
    private var installed = false

    private val system: KeySystem = System.getProperty("os.name").orEmpty().let {
        when {
            it.startsWith("Windows", ignoreCase = true) -> KeySystem.WINDOWS
            it.startsWith("Mac", ignoreCase = true) -> KeySystem.MAC
            else -> KeySystem.LINUX
        }
    }

    /** Installs the change of the key codes, and the key log when its property is true. Later calls do nothing. */
    @Synchronized
    fun install() {
        if (installed) return
        installed = true
        val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        manager.addKeyEventDispatcher(KeyEventDispatcher { event ->
            latinize(event)
            false
        })
        if (System.getProperty(KEY_LOG_PROPERTY).toBoolean()) {
            logger.info { "The key log is on ($KEY_LOG_PROPERTY): it writes no key while a text component has the focus" }
            manager.addKeyEventPostProcessor(KeyEventPostProcessor { event ->
                logKey(event)
                false
            })
        }
    }

    /** Gives [event] the key code of its Latin letter by the rule of [LatinKeys], when it needs one. */
    fun latinize(event: KeyEvent) {
        if (event.id == KeyEvent.KEY_TYPED) return
        val params = event.paramString()
        val raw = RAW_CODE.find(params)?.groupValues?.get(1)?.toIntOrNull()
        val scan = SCAN_CODE.find(params)?.groupValues?.get(1)?.toLongOrNull()?.toInt()
        latinKeyCode(event.keyCode, event.extendedKeyCode, event.keyChar, raw, scan, system)?.let { event.keyCode = it }
    }

    /**
     * The key code VK_A..VK_Z for a key event of [system], or null when the event keeps its key code. [rawCode] is
     * the raw key code of the event (on macOS the hardware key code, on Linux the X key code), and [scanCode] the
     * scan code of Windows; null or 0 when the event has none.
     */
    fun latinKeyCode(keyCode: Int, extendedKeyCode: Int, keyChar: Char, rawCode: Int?, scanCode: Int?, system: KeySystem): Int? {
        // A key code of a key (a letter, a digit, an arrow) is already right: Windows and the Latin layouts
        if (keyCode != KeyEvent.VK_UNDEFINED && keyCode < EXTENDED) return null
        val character = when {
            extendedKeyCode >= EXTENDED -> (extendedKeyCode - EXTENDED).toChar()
            keyCode >= EXTENDED -> (keyCode - EXTENDED).toChar()
            keyChar != KeyEvent.CHAR_UNDEFINED && keyChar.code >= 32 -> keyChar
            else -> return null
        }.lowercaseChar()
        if (!character.isLetter()) return null
        if (character in 'a'..'z') return KeyEvent.VK_A + (character - 'a')
        val byPlace = when (system) {
            KeySystem.WINDOWS -> scanCode?.takeIf { it > 0 }?.let { WINDOWS_SCAN_CODES[it] }
            // 0 is the A key of macOS, and also the raw code of an event that the app makes: see below
            KeySystem.MAC -> rawCode?.takeIf { it > 0 }?.let { MAC_KEY_CODES[it] }
            KeySystem.LINUX -> rawCode?.takeIf { it > 0 }?.let { X_KEY_CODES[it] }
        }
        val letter = byPlace ?: CHARACTER_PLACES[character]
            ?: 'A'.takeIf { system == KeySystem.MAC && rawCode == 0 }
            ?: return null
        return KeyEvent.VK_A + (letter - 'A')
    }

    private fun logKey(event: KeyEvent) {
        if (event.id != KeyEvent.KEY_PRESSED) return
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
        // Names and passwords must not get into a log
        if (owner is JTextComponent || event.component is JTextComponent) return
        val char = event.keyChar.let { if (it == KeyEvent.CHAR_UNDEFINED) "none" else "U+%04X".format(it.code) }
        logger.info {
            "Key: code=0x${Integer.toHexString(event.keyCode)} extended=0x${Integer.toHexString(event.extendedKeyCode)} " +
                "char=$char modifiers=${InputEvent.getModifiersExText(event.modifiersEx).ifEmpty { "none" }} " +
                "focus=${owner?.javaClass?.name} consumed=${event.isConsumed}"
        }
    }

    private val RAW_CODE = Regex("""rawCode=(\d+)""")
    private val SCAN_CODE = Regex("""scancode=(\d+)""")

    private fun places(vararg rows: Pair<Int, String>): Map<Int, Char> =
        rows.flatMap { (first, letters) -> letters.mapIndexed { index, letter -> first + index to letter } }.toMap()

    /** The scan codes of the letter keys of Windows (set 1). */
    private val WINDOWS_SCAN_CODES = places(0x10 to "QWERTYUIOP", 0x1E to "ASDFGHJKL", 0x2C to "ZXCVBNM")

    /** The X key codes of the letter keys on Linux (the evdev code + 8). */
    private val X_KEY_CODES = places(24 to "QWERTYUIOP", 38 to "ASDFGHJKL", 52 to "ZXCVBNM")

    /** The hardware key codes of the letter keys of macOS (kVK_ANSI_*). */
    private val MAC_KEY_CODES = mapOf(
        0x00 to 'A', 0x01 to 'S', 0x02 to 'D', 0x03 to 'F', 0x04 to 'H', 0x05 to 'G', 0x06 to 'Z', 0x07 to 'X',
        0x08 to 'C', 0x09 to 'V', 0x0B to 'B', 0x0C to 'Q', 0x0D to 'W', 0x0E to 'E', 0x0F to 'R', 0x10 to 'Y',
        0x11 to 'T', 0x1F to 'O', 0x20 to 'U', 0x22 to 'I', 0x23 to 'P', 0x25 to 'L', 0x26 to 'J', 0x28 to 'K',
        0x2D to 'N', 0x2E to 'M',
    )

    /**
     * The US letter at the place of each letter of the Russian, Ukrainian and Greek layouts, for an event with no
     * raw key code. The letters on the places of the US punctuation keys (х ъ ж э б ю, ї є) have no US letter.
     */
    private val CHARACTER_PLACES: Map<Char, Char> = buildMap {
        fun row(us: String, layout: String) = us.zip(layout).forEach { (latin, letter) -> put(letter, latin) }
        // Russian (ЙЦУКЕН)
        row("QWERTYUIOP", "йцукенгшщз")
        row("ASDFGHJKL", "фывапролд")
        row("ZXCVBNM", "ячсмить")
        // Ukrainian: the same, with і on the place of the Russian ы
        put('і', 'S')
        // Greek: no letter on the place of Q
        row("WERTYUIOP", "ςερτυθιοπ")
        row("ASDFGHJKL", "ασδφγηξκλ")
        row("ZXCVBNM", "ζχψωβνμ")
    }
}
