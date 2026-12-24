package org.litvin.ui.flow.driver

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window

/**
 * B-89: real key presses of the system with a keyboard layout of Windows, for the UI flow tests. The keys go by
 * scan code (the place of the key on the keyboard), as from a real keyboard. Then Windows and Java translate them
 * with the active layout of the window, as for the user.
 */
internal object WindowsKeyboard {
    val available: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    const val US = "00000409"
    const val RUSSIAN = "00000419"

    @Suppress("FunctionName")
    private interface Layouts : StdCallLibrary {
        fun LoadKeyboardLayoutW(id: WString, flags: Int): Pointer?
        fun UnloadKeyboardLayout(hkl: Pointer): Boolean
        fun GetKeyboardLayout(threadId: Int): Pointer?
        fun GetKeyboardLayoutList(count: Int, list: Array<Pointer?>?): Int
        fun MapVirtualKeyExW(code: Int, mapType: Int, hkl: Pointer?): Int
        fun PostMessageW(hwnd: Pointer, message: Int, wParam: Pointer?, lParam: Pointer?): Boolean
        fun GetWindowThreadProcessId(hwnd: Pointer, processId: Pointer?): Int
    }

    private val user32: Layouts by lazy { Native.load("user32", Layouts::class.java) }

    private const val KLF_ACTIVATE = 0x01
    private const val KLF_NOTELLSHELL = 0x80
    private const val KLF_SETFORPROCESS = 0x100
    private const val WM_INPUTLANGCHANGEREQUEST = 0x0050
    private const val MAPVK_VK_TO_VSC = 0
    private const val KEYEVENTF_KEYUP = 0x0002
    private const val KEYEVENTF_SCANCODE = 0x0008
    private const val SCAN_LEFT_SHIFT = 0x2A
    private const val SCAN_LEFT_CTRL = 0x1D

    /** The layouts that the system has loaded now. */
    private fun loaded(): List<Long> {
        val count = user32.GetKeyboardLayoutList(0, null)
        val list = arrayOfNulls<Pointer>(count)
        user32.GetKeyboardLayoutList(count, list)
        return list.map { Pointer.nativeValue(it) }
    }

    /** The active layout of the thread of [window], as a hex text (the low word is the language: 0419 is Russian). */
    fun layoutOf(window: Window): String {
        val hwnd = Native.getWindowPointer(window)
        val thread = user32.GetWindowThreadProcessId(hwnd, null)
        return java.lang.Long.toHexString(Pointer.nativeValue(user32.GetKeyboardLayout(thread)))
    }

    /**
     * Runs [block] with the layout [klid] (for example [RUSSIAN]) active in [window]. Then the window gets its old
     * layout back, and a layout that the system did not have before is unloaded.
     */
    fun <T> withLayout(window: Window, klid: String, block: () -> T): T {
        val hwnd = Native.getWindowPointer(window)
        val thread = user32.GetWindowThreadProcessId(hwnd, null)
        val before = loaded()
        val original = user32.GetKeyboardLayout(thread) ?: error("no keyboard layout for the window")
        val layout = user32.LoadKeyboardLayoutW(WString(klid), KLF_NOTELLSHELL) ?: error("Windows cannot load the layout $klid")
        try {
            switch(hwnd, thread, layout)
            return block()
        } finally {
            runCatching { switch(hwnd, thread, original) }
            if (Pointer.nativeValue(layout) !in before) user32.UnloadKeyboardLayout(layout)
        }
    }

    /**
     * Makes [klid] the active layout of this process before a window shows, as for an app that starts with that
     * layout. It gives the active layout before, as a hex text, and if the system loaded [klid] only now.
     */
    fun activateForProcess(klid: String): Pair<String, Boolean> {
        val before = loaded()
        val old = java.lang.Long.toHexString(Pointer.nativeValue(user32.GetKeyboardLayout(0)))
        val layout = user32.LoadKeyboardLayoutW(WString(klid), KLF_ACTIVATE or KLF_SETFORPROCESS) ?: error("Windows cannot load the layout $klid")
        return old to (Pointer.nativeValue(layout) !in before)
    }

    /** The active layout of the calling thread, as a hex text. */
    fun layoutOfThread(): String = java.lang.Long.toHexString(Pointer.nativeValue(user32.GetKeyboardLayout(0)))

    /** Unloads [klid]. */
    fun unload(klid: String) {
        user32.LoadKeyboardLayoutW(WString(klid), KLF_NOTELLSHELL)?.let { user32.UnloadKeyboardLayout(it) }
    }

    /** Makes [klid] the active layout of [window]. Use it inside [withLayout], which gives the old layout back. */
    fun activate(window: Window, klid: String) {
        val hwnd = Native.getWindowPointer(window)
        val layout = user32.LoadKeyboardLayoutW(WString(klid), KLF_NOTELLSHELL) ?: error("Windows cannot load the layout $klid")
        switch(hwnd, user32.GetWindowThreadProcessId(hwnd, null), layout)
    }

    private fun switch(hwnd: Pointer, thread: Int, layout: Pointer) {
        user32.PostMessageW(hwnd, WM_INPUTLANGCHANGEREQUEST, null, layout)
        val end = System.currentTimeMillis() + 3_000
        while (Pointer.nativeValue(user32.GetKeyboardLayout(thread)) != Pointer.nativeValue(layout)) {
            check(System.currentTimeMillis() < end) {
                "the window did not change its layout to ${java.lang.Long.toHexString(Pointer.nativeValue(layout))}"
            }
            Thread.sleep(20)
        }
    }

    /** The scan code of the key of [virtualKey] on the US keyboard: the place of the key. */
    fun scanCode(virtualKey: Int): Int {
        val us = user32.LoadKeyboardLayoutW(WString(US), KLF_NOTELLSHELL)
        return user32.MapVirtualKeyExW(virtualKey, MAPVK_VK_TO_VSC, us)
    }

    /** Presses and releases the key with [scan], with the left Shift and the left Ctrl when [shift] and [ctrl]. */
    fun press(scan: Int, shift: Boolean = false, ctrl: Boolean = false) {
        val modifiers = listOfNotNull(SCAN_LEFT_CTRL.takeIf { ctrl }, SCAN_LEFT_SHIFT.takeIf { shift })
        val strokes = modifiers.map { it to false } + listOf(scan to false, scan to true) + modifiers.reversed().map { it to true }
        @Suppress("UNCHECKED_CAST")
        val inputs = WinUser.INPUT().toArray(strokes.size) as Array<WinUser.INPUT>
        strokes.forEachIndexed { index, (code, up) ->
            inputs[index].type = WinDef.DWORD(WinUser.INPUT.INPUT_KEYBOARD.toLong())
            inputs[index].input.setType("ki")
            inputs[index].input.ki.wVk = WinDef.WORD(0)
            inputs[index].input.ki.wScan = WinDef.WORD(code.toLong())
            inputs[index].input.ki.dwFlags = WinDef.DWORD((KEYEVENTF_SCANCODE or (if (up) KEYEVENTF_KEYUP else 0)).toLong())
        }
        val sent = User32.INSTANCE.SendInput(WinDef.DWORD(inputs.size.toLong()), inputs, inputs[0].size())
        check(sent.toInt() == inputs.size) { "SendInput sent ${sent.toInt()} of ${inputs.size} inputs" }
    }
}
