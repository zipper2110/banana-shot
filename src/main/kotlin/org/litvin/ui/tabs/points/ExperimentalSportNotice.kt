package org.litvin.ui.tabs.points

import org.litvin.i18n.tr
import org.litvin.scoring.Sport
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.util.prefs.Preferences

/**
 * A popup for the first project of an experimental sport (the author's review of 2026-12-08 in
 * docs/table-tennis.md). It tells the user that the support of the sport is experimental, and asks for feedback.
 * Only table tennis is experimental now. The popup shows once for each sport.
 */
interface ExperimentalSportNotice {
    /** Shows the popup for [sport] if the sport is experimental and the popup did not show yet. */
    fun showOnce(parent: Component?, sport: Sport)

    companion object {
        /** Shows nothing. Tests and the standalone panel use it. */
        val NONE: ExperimentalSportNotice = object : ExperimentalSportNotice {
            override fun showOnce(parent: Component?, sport: Sport) = Unit
        }

        /** The sports with experimental support. */
        val EXPERIMENTAL: Set<Sport> = setOf(Sport.TABLE_TENNIS)
    }
}

/**
 * Keeps the "shown" flag of each sport in the user preferences. "Send feedback" closes the popup and runs
 * [onFeedback] with the start of the feedback message, for example "Table tennis: ".
 */
class PreferencesExperimentalSportNotice(
    private val preferences: Preferences,
    private val dialogs: UserDialogService,
    private val onFeedback: (message: String) -> Unit,
) : ExperimentalSportNotice {
    override fun showOnce(parent: Component?, sport: Sport) {
        if (sport !in ExperimentalSportNotice.EXPERIMENTAL) return
        val key = key(sport)
        if (preferences.getBoolean(key, false)) return
        // Set the flag first, so that the popup does not show again after an error.
        preferences.putBoolean(key, true)
        val send = dialogs.confirm(
            parent = parent,
            message = tr("tableTennis.notice.text"),
            title = tr("tableTennis.notice.title"),
            confirmLabel = tr("tableTennis.notice.feedback"),
            cancelLabel = tr("common.close"),
        )
        if (send) onFeedback(tr("tableTennis.notice.report"))
    }

    private companion object {
        fun key(sport: Sport): String = "experimental-sport-notice-${sport.name.lowercase()}"
    }
}
