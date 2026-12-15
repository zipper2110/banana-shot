package org.litvin.media.mpv

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Platform
import io.github.oshai.kotlinlogging.KotlinLogging

/**
 * On macOS, libmpv 0.41.0 puts its own icon into the Dock. The macOS video context of the app (gpu-context macvk)
 * calls `MacCommon.config` at each video configuration: at the start of the window and at each new file. `config`
 * calls `Common.setAppIcon`, which sets `NSApp.applicationIconImage` to the mpv icon. Only the environment variable
 * `MPVBUNDLE=true` stops it (`AppHub.isBundle`). No mpv option stops it.
 *
 * For a program that embeds libmpv, `MPVBUNDLE` changes nothing else: the other uses of `isBundle` (the PATH of the
 * process, the mpv menu bar, the activation policy) need the mpv application object, which a host program does not
 * have. mpv reads the variable at each call, so it is sufficient to set it before the first mpv instance.
 */
internal object MpvMacDockIcon {
    private val logger = KotlinLogging.logger {}

    const val VARIABLE = "MPVBUNDLE"

    private interface CLibrary : Library {
        fun getenv(name: String): String?
        fun setenv(name: String, value: String, overwrite: Int): Int
    }

    private val libc: CLibrary? by lazy {
        runCatching { Native.load(Platform.C_LIBRARY_NAME, CLibrary::class.java) }
            .onFailure { logger.warn(it) { "Cannot load the C library to set $VARIABLE." } }
            .getOrNull()
    }

    /** The value of the variable in the C environment of the process, or null when it is not set or not on macOS. */
    fun current(): String? = if (Platform.isMac()) libc?.getenv(VARIABLE) else null

    /** Sets `MPVBUNDLE=true` before mpv starts, so that mpv keeps the BananaShot icon in the Dock. Only on macOS. */
    fun ensure() {
        if (!Platform.isMac()) return
        val c = libc ?: return
        if (c.getenv(VARIABLE) == "true") return
        val result = c.setenv(VARIABLE, "true", 1)
        if (result == 0) {
            logger.info { "Set $VARIABLE=true, so that mpv does not put its icon into the Dock." }
        } else {
            logger.warn { "Cannot set $VARIABLE=true (setenv: $result). mpv can put its icon into the Dock." }
        }
    }
}
