package org.litvin.ui.tabs.points

import org.junit.jupiter.api.Test
import org.litvin.i18n.tr
import org.litvin.scoring.Sport
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.util.prefs.AbstractPreferences
import kotlin.test.assertEquals

/** The popup of the first table tennis project (docs/table-tennis.md, review of 2026-12-08). */
class ExperimentalSportNoticeTest {
    private class Dialogs(private val answer: Boolean) : UserDialogService {
        val titles = mutableListOf<String>()
        override fun showInfo(parent: Component?, message: String, title: String) = Unit
        override fun showError(parent: Component?, message: String, title: String) = Unit
        override fun confirm(parent: Component?, message: String, title: String): Boolean = answer.also { titles += title }
        override fun confirm(
            parent: Component?,
            message: String,
            title: String,
            confirmLabel: String,
            cancelLabel: String,
            destructive: Boolean,
            confirmKeys: Boolean,
        ): Boolean = answer.also { titles += title }
    }

    @Test
    fun `the popup shows once, only for table tennis`() {
        val dialogs = Dialogs(answer = false)
        val sent = mutableListOf<String>()
        val notice = PreferencesExperimentalSportNotice(MemoryPreferences(), dialogs) { sent += it }

        listOf(Sport.TENNIS, Sport.PADEL, Sport.BEACH_TENNIS).forEach { notice.showOnce(null, it) }
        assertEquals(emptyList(), dialogs.titles)

        notice.showOnce(null, Sport.TABLE_TENNIS)
        notice.showOnce(null, Sport.TABLE_TENNIS)
        assertEquals(listOf(tr("tableTennis.notice.title")), dialogs.titles)
        // Close does not open the feedback form.
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `send feedback opens the form with the start of the message`() {
        val sent = mutableListOf<String>()
        val notice = PreferencesExperimentalSportNotice(MemoryPreferences(), Dialogs(answer = true)) { sent += it }

        notice.showOnce(null, Sport.TABLE_TENNIS)

        assertEquals(listOf(tr("tableTennis.notice.report")), sent)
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
