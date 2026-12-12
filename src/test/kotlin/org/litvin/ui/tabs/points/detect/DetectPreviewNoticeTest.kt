package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.i18n.tr
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.util.prefs.AbstractPreferences
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A195: the popup at the first use of the detection in the release view. */
class DetectPreviewNoticeTest {
    private class Dialogs(private val answer: Boolean) : UserDialogService {
        val shown = mutableListOf<Pair<String, String>>()
        override fun showInfo(parent: Component?, message: String, title: String) = Unit
        override fun showError(parent: Component?, message: String, title: String) = Unit
        override fun confirm(parent: Component?, message: String, title: String): Boolean = answer.also { shown += title to message }
        override fun confirm(
            parent: Component?,
            message: String,
            title: String,
            confirmLabel: String,
            cancelLabel: String,
            destructive: Boolean,
            confirmKeys: Boolean,
        ): Boolean = answer.also { shown += title to confirmLabel }
    }

    @Test
    fun `the popup shows once, and Close opens the wizard and no feedback`() {
        val dialogs = Dialogs(answer = false)
        val sent = mutableListOf<String>()
        val notice = PreferencesDetectPreviewNotice(MemoryPreferences(), dialogs) { sent += it }
        assertFalse(notice.showOnce(null))
        assertFalse(notice.showOnce(null))
        assertEquals(listOf("“Detect points” is a preview" to "Send feedback"), dialogs.shown)
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `send feedback opens the form with the start of the message, and not the wizard`() {
        val sent = mutableListOf<String>()
        val notice = PreferencesDetectPreviewNotice(MemoryPreferences(), Dialogs(answer = true)) { sent += it }
        assertTrue(notice.showOnce(null))
        assertEquals(listOf(tr("detect.preview.report") + " "), sent)
        assertFalse(notice.showOnce(null))
    }

    @Test
    fun `the popup says that the detection gives no winners`() {
        assertTrue(tr("detect.preview.text").contains("does not find the winners"))
    }

    private class MemoryPreferences : AbstractPreferences(null, "") {
        private val values = mutableMapOf<String, String>()
        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String): String? = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun removeNodeSpi() = Unit
        override fun keysSpi(): Array<String> = values.keys.toTypedArray()
        override fun childrenNamesSpi(): Array<String> = emptyArray()
        override fun childSpi(name: String) = MemoryPreferences()
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }
}
