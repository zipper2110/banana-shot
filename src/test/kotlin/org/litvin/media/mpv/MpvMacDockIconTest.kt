package org.litvin.media.mpv

import com.sun.jna.Platform
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MpvMacDockIconTest {
    @Test
    @EnabledOnOs(OS.MAC)
    fun onMacOsTheVariableIsTrueBeforeMpvStarts() {
        MpvMacDockIcon.ensure()
        assertEquals("true", MpvMacDockIcon.current())
        // A second call keeps the value.
        MpvMacDockIcon.ensure()
        assertEquals("true", MpvMacDockIcon.current())
    }

    @Test
    fun onOtherSystemsNothingChanges() {
        if (Platform.isMac()) return
        MpvMacDockIcon.ensure()
        assertNull(MpvMacDockIcon.current())
    }
}
