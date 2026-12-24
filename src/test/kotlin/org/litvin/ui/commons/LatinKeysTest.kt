package org.litvin.ui.commons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.litvin.ui.commons.LatinKeys.KeySystem
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.JPanel

/** B-89: the rule of the letter hotkeys with each keyboard layout. */
class LatinKeysTest {
    private val ext = 0x01000000

    private fun latin(keyCode: Int, extended: Int, char: Char, raw: Int? = null, scan: Int? = null, system: KeySystem = KeySystem.MAC) =
        LatinKeys.latinKeyCode(keyCode, extended, char, raw, scan, system)

    @Test
    fun `a standard Windows event with the Russian layout keeps its key code`() {
        // Windows gives VK_A for the key of ф, and the Cyrillic letter as the extended key code
        assertNull(latin(KeyEvent.VK_A, ext + 'ф'.code, 'ф', raw = KeyEvent.VK_A, scan = 0x1E, system = KeySystem.WINDOWS))
        assertNull(latin(KeyEvent.VK_Z, ext + 'я'.code, '\u001a', scan = 0x2C, system = KeySystem.WINDOWS))
        // A key on the place of a US punctuation key keeps its key code too (ж is on the place of ;)
        assertNull(latin(KeyEvent.VK_SEMICOLON, ext + 'ж'.code, 'ж', scan = 0x27, system = KeySystem.WINDOWS))
    }

    @Test
    fun `the Latin layouts keep their letters`() {
        // AZERTY: the key on the place of the US Q gives a, and Java gives VK_A
        assertNull(latin(KeyEvent.VK_A, KeyEvent.VK_A, 'a', raw = 0x0C))
        // QWERTZ: the key on the place of the US Y gives z
        assertNull(latin(KeyEvent.VK_Z, KeyEvent.VK_Z, 'z', raw = 0x10))
        // A Latin letter with an extended key code follows the letter, not the place
        assertEquals(KeyEvent.VK_Q, latin(KeyEvent.VK_UNDEFINED, KeyEvent.VK_Q, 'q', raw = 0x00))
    }

    @Test
    fun `an extended key code of a Russian letter follows the place of the key`() {
        // The key code 0x01000000 + the character, with the hardware key code of macOS
        assertEquals(KeyEvent.VK_A, latin(ext + 'ф'.code, ext + 'ф'.code, 'ф', raw = 0x00))
        assertEquals(KeyEvent.VK_Q, latin(ext + 'й'.code, ext + 'й'.code, 'й', raw = 0x0C))
        // VK_UNDEFINED with the extended key code of the letter, and the scan code of Windows
        assertEquals(KeyEvent.VK_R, latin(KeyEvent.VK_UNDEFINED, ext + 'к'.code, 'к', scan = 0x13, system = KeySystem.WINDOWS))
        // The X key code of Linux
        assertEquals(KeyEvent.VK_Z, latin(KeyEvent.VK_UNDEFINED, ext + 'я'.code, 'я', raw = 52, system = KeySystem.LINUX))
    }

    @Test
    fun `with no raw key code the letter table gives the place`() {
        val russian = "йцукенгшщзфывапролдячсмить".zip("QWERTYUIOPASDFGHJKLZXCVBNM")
        for ((letter, us) in russian) {
            assertEquals(KeyEvent.VK_A + (us - 'A'), latin(KeyEvent.VK_UNDEFINED, ext + letter.code, letter, system = KeySystem.WINDOWS), "$letter")
        }
        // Capital letters (Shift) give the same key
        assertEquals(KeyEvent.VK_Q, latin(KeyEvent.VK_UNDEFINED, ext + 'й'.code, 'Й', system = KeySystem.WINDOWS))
        assertEquals(KeyEvent.VK_Q, latin(KeyEvent.VK_UNDEFINED, KeyEvent.VK_UNDEFINED, 'Й', system = KeySystem.WINDOWS))
    }

    @Test
    fun `Ukrainian and Greek letters follow the place of the key`() {
        assertEquals(KeyEvent.VK_S, latin(KeyEvent.VK_UNDEFINED, ext + 'і'.code, 'і', system = KeySystem.WINDOWS))
        assertEquals(KeyEvent.VK_F, latin(KeyEvent.VK_UNDEFINED, ext + 'а'.code, 'а', system = KeySystem.WINDOWS))
        assertEquals(KeyEvent.VK_E, latin(KeyEvent.VK_UNDEFINED, ext + 'ε'.code, 'ε', system = KeySystem.LINUX))
        assertEquals(KeyEvent.VK_Z, latin(KeyEvent.VK_UNDEFINED, ext + 'ζ'.code, 'ζ', system = KeySystem.LINUX))
        // A Greek letter with the hardware key code of macOS
        assertEquals(KeyEvent.VK_L, latin(ext + 'λ'.code, ext + 'λ'.code, 'λ', raw = 0x25))
    }

    @Test
    fun `keys that are not letters keep their key code`() {
        assertNull(latin(KeyEvent.VK_UNDEFINED, ext + 'ж'.code, 'ж', system = KeySystem.WINDOWS))
        assertNull(latin(KeyEvent.VK_UNDEFINED, KeyEvent.VK_UNDEFINED, '1', system = KeySystem.WINDOWS))
        assertNull(latin(KeyEvent.VK_UNDEFINED, KeyEvent.VK_UNDEFINED, KeyEvent.CHAR_UNDEFINED, system = KeySystem.WINDOWS))
        assertNull(latin(KeyEvent.VK_SPACE, KeyEvent.VK_SPACE, ' '))
    }

    @Test
    fun `a key event with Ctrl, Shift or Cmd gets the key code and keeps its modifiers`() {
        val source = JPanel()
        for (modifiers in listOf(0, InputEvent.CTRL_DOWN_MASK, InputEvent.SHIFT_DOWN_MASK, InputEvent.META_DOWN_MASK)) {
            for (id in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
                val event = KeyEvent(source, id, 0L, modifiers, KeyEvent.VK_UNDEFINED, 'я')
                LatinKeys.latinize(event)
                assertEquals(KeyEvent.VK_Z, event.keyCode, "id $id, modifiers $modifiers")
                assertEquals(modifiers, event.modifiersEx)
            }
        }
    }

    @Test
    fun `a KEY_TYPED event and a standard event do not change`() {
        val source = JPanel()
        val typed = KeyEvent(source, KeyEvent.KEY_TYPED, 0L, 0, KeyEvent.VK_UNDEFINED, 'я')
        LatinKeys.latinize(typed)
        assertEquals(KeyEvent.VK_UNDEFINED, typed.keyCode)
        assertEquals('я', typed.keyChar)
        val standard = KeyEvent(source, KeyEvent.KEY_PRESSED, 0L, InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_Z, '\u001a')
        LatinKeys.latinize(standard)
        assertEquals(KeyEvent.VK_Z, standard.keyCode)
    }
}
