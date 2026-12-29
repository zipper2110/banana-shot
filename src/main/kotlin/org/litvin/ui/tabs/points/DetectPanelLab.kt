package org.litvin.ui.tabs.points

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.media.SwingMediaPlayer
import org.litvin.points.PointV1
import org.litvin.ui.tabs.points.detect.ReviewView
import java.awt.Window
import java.io.File

/**
 * The lab parts of the detection in the Points tab (A197): the lab review window and the lab records of the review
 * (the declined points, the notes). The lab setup gives it ([org.litvin.ui.tabs.points.detect.DetectSetup.panelLab]).
 * The release has none: then the Points tab opens the release review.
 */
internal interface DetectPanelLab {
    /** The user declined the automatic clip [point] (a false rally) in the review. Called before the clip is deleted. */
    fun pointDeclined(point: PointV1)

    /** The clip with [pointId] came back (Undo of a decline). */
    fun pointRestored(pointId: String)

    /** Step 5 of the advanced plan: true with the lab tools (decision 5: Expert, evidence texts and notes). */
    val labTools: Boolean get() = false

    /** The note of the user about the detection of the clip (lab data). */
    fun noteOf(pointId: String): String = ""

    fun setNote(pointId: String, text: String) {}

    /** All clips of the project were erased. */
    fun erased()

    /**
     * Opens the lab review window on the video [videoFile] of the project in [projectDir], with [player], or returns
     * null for the release review (the lab switch off).
     */
    fun openReview(
        owner: Window?,
        player: SwingMediaPlayer,
        videoFile: File,
        projectDir: File,
        adjustments: AdjustmentsV1,
        selectId: String?,
        onClosed: () -> Unit,
    ): ReviewView?
}
