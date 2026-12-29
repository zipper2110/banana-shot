package org.litvin.ui.feedback

import org.litvin.ui.commons.HintController
import java.util.prefs.Preferences
import javax.swing.JComponent

/** Keeps that the app asked for the rating of the detection. "Show all hints again" does not reset it. */
interface RatingMemory {
    fun isAsked(): Boolean
    fun asked()
}

class PreferencesRatingMemory(private val preferences: Preferences) : RatingMemory {
    override fun isAsked() = preferences.getBoolean(KEY, false)

    override fun asked() = preferences.putBoolean(KEY, true)

    private companion object {
        const val KEY = "rating.detection.asked"
    }
}

/**
 * The request for a rating of the detection (release 2.0.0, the author 2026-12-19). It opens once: after the first
 * detection review that the user finished or left with at least one point looked at. It waits while a hint, a toast or
 * a modal dialog is on the screen ([HintController.whenFree]), and it does not open while [canShow] is false (for
 * example during a detection run). The first time it opens, [memory] keeps it: Send, "Not now" and the close button all
 * end it for good.
 */
internal class RatingPrompt(
    private val memory: RatingMemory,
    private val hints: HintController,
    private val canShow: () -> Boolean,
    private val open: () -> Unit,
) {
    /** A detection review closed; [looked] is the count of points that the user looked at (accepted) in it. */
    fun reviewEnded(looked: Int, owner: JComponent) {
        if (looked <= 0 || memory.isAsked()) return
        hints.whenFree(owner) {
            if (!memory.isAsked() && canShow()) {
                memory.asked()
                open()
            }
        }
    }
}
