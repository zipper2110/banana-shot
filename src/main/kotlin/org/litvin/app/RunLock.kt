package org.litvin.app

import org.litvin.i18n.tr
import org.litvin.ui.UiStyles

/**
 * The run lock (the user, 2026-12-17): while a detection runs (a run of any project), only the tab [openCard] (Detect),
 * Help and Feedback work. The [buttons] of the other tabs are locked: grey, with a small lock, and they do nothing when
 * clicked. [allows] keeps the app from showing a locked tab, so no shortcut, menu item or "Open the Points tab" button
 * opens one. The tab that shows when the run starts stays.
 */
internal class RunLock(private val openCard: String, private val buttons: () -> List<UiStyles.SidebarButton>) {
    /** True while a detection runs. */
    var on: Boolean = false
        private set

    /** Locks the buttons ([value] true) or opens them. */
    fun set(value: Boolean) {
        if (value == on) return
        on = value
        val tip = tr("nav.locked.tooltip")
        buttons().forEach { it.lock(value, tip) }
    }

    /** True when the app can show [card] while [current] shows. */
    fun allows(card: String, current: String?): Boolean = !on || card == openCard || card == current
}
