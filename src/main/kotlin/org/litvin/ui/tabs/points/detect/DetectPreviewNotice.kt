package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.util.prefs.Preferences

/**
 * A195 (the user, 2026-12-12: the first release is Basic Rough as a free preview): the popup at the first use of the
 * detection in the release view. It tells the user that the feature is a preview, that it gives no winners, and asks
 * for feedback, as the popup of an experimental sport does ([org.litvin.ui.tabs.points.ExperimentalSportNotice]).
 */
interface DetectPreviewNotice {
    /**
     * Shows the popup once. Returns true when the user chose "Send feedback": the feedback window opens, and the
     * caller does not open the wizard.
     */
    fun showOnce(parent: Component?): Boolean

    companion object {
        /** Shows nothing. Tests and the standalone panel use it. */
        val NONE: DetectPreviewNotice = object : DetectPreviewNotice {
            override fun showOnce(parent: Component?) = false
        }
    }
}

/**
 * Keeps the "shown" flag in the user preferences. "Send feedback" closes the popup and runs [onFeedback] with the start
 * of the feedback message.
 */
class PreferencesDetectPreviewNotice(
    private val preferences: Preferences,
    private val dialogs: UserDialogService,
    private val onFeedback: (message: String) -> Unit,
) : DetectPreviewNotice {
    override fun showOnce(parent: Component?): Boolean {
        if (preferences.getBoolean(KEY, false)) return false
        // Set the flag first, so that the popup does not show again after an error.
        preferences.putBoolean(KEY, true)
        val send = dialogs.confirm(
            parent = parent,
            message = tr("detect.preview.text"),
            title = tr("detect.preview.title"),
            confirmLabel = tr("detect.preview.feedback"),
            cancelLabel = tr("common.close"),
        )
        if (send) onFeedback(tr("detect.preview.report") + " ")
        return send
    }

    private companion object {
        const val KEY = "detect-preview-notice"
    }
}
