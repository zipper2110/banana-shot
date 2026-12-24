package org.litvin.ui.flow.driver

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

/**
 * B-89: selects a keyboard input source of macOS (Text Input Sources of HIToolbox), for the UI flow tests. The key
 * presses of java.awt.Robot go by the hardware key code, so macOS gives them the characters of the selected source,
 * as for a real keyboard.
 */
internal object MacKeyboard {
    val available: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

    const val RUSSIAN = "com.apple.keylayout.Russian"

    @Suppress("FunctionName")
    private interface Carbon : Library {
        fun TISCreateInputSourceList(properties: Pointer?, includeAllInstalled: Boolean): Pointer?
        fun TISCopyCurrentKeyboardInputSource(): Pointer?
        fun TISGetInputSourceProperty(source: Pointer, key: Pointer): Pointer?
        fun TISSelectInputSource(source: Pointer): Int
        fun TISEnableInputSource(source: Pointer): Int
        fun TISDisableInputSource(source: Pointer): Int
    }

    @Suppress("FunctionName")
    private interface CoreFoundation : Library {
        fun CFArrayGetCount(array: Pointer): Long
        fun CFArrayGetValueAtIndex(array: Pointer, index: Long): Pointer
        fun CFStringGetCString(string: Pointer, buffer: Memory, size: Long, encoding: Int): Boolean
        fun CFBooleanGetValue(value: Pointer): Boolean
        fun CFRetain(value: Pointer): Pointer
        fun CFRelease(value: Pointer)
    }

    private val carbon by lazy { Native.load("Carbon", Carbon::class.java) }
    private val cf by lazy { Native.load("CoreFoundation", CoreFoundation::class.java) }
    private fun constant(name: String): Pointer = NativeLibrary.getInstance("Carbon").getGlobalVariableAddress(name).getPointer(0)

    private fun text(string: Pointer?): String? {
        string ?: return null
        val buffer = Memory(512)
        return if (cf.CFStringGetCString(string, buffer, 512, 0x08000100)) buffer.getString(0, "UTF-8") else null
    }

    private fun idOf(source: Pointer): String? = text(carbon.TISGetInputSourceProperty(source, constant("kTISPropertyInputSourceID")))

    /** The id of the selected keyboard input source, for example "com.apple.keylayout.US". */
    fun current(): String? = carbon.TISCopyCurrentKeyboardInputSource()?.let { source -> idOf(source).also { cf.CFRelease(source) } }

    /** The ids of all installed input sources. */
    fun installed(): List<String> {
        val list = carbon.TISCreateInputSourceList(null, true) ?: return emptyList()
        return try {
            (0 until cf.CFArrayGetCount(list)).mapNotNull { idOf(cf.CFArrayGetValueAtIndex(list, it)) }
        } finally {
            cf.CFRelease(list)
        }
    }

    /**
     * Runs [block] with the input source [id] selected. Then the old source is selected again, and a source that was
     * not enabled before is disabled. It gives null when the system has no source [id].
     */
    fun <T> withSource(id: String, block: () -> T): T? {
        val list = carbon.TISCreateInputSourceList(null, true) ?: return null
        try {
            val source = (0 until cf.CFArrayGetCount(list)).map { cf.CFArrayGetValueAtIndex(list, it) }.firstOrNull { idOf(it) == id }
                ?: return null
            val wasEnabled = carbon.TISGetInputSourceProperty(source, constant("kTISPropertyInputSourceIsEnabled"))?.let { cf.CFBooleanGetValue(it) } ?: false
            val old = carbon.TISCopyCurrentKeyboardInputSource()
            try {
                if (!wasEnabled) check(carbon.TISEnableInputSource(source) == 0) { "macOS does not enable $id" }
                check(carbon.TISSelectInputSource(source) == 0) { "macOS does not select $id" }
                Thread.sleep(300)
                return block()
            } finally {
                old?.let { carbon.TISSelectInputSource(it); cf.CFRelease(it) }
                if (!wasEnabled) carbon.TISDisableInputSource(source)
            }
        } finally {
            cf.CFRelease(list)
        }
    }
}
