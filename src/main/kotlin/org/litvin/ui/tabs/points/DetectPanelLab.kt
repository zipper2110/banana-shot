package org.litvin.ui.tabs.points

import org.litvin.points.PointV1

/**
 * The lab parts of the detection in the Points tab (A197): the lab records of the review (the declined points, the
 * notes). The lab setup gives it ([org.litvin.ui.tabs.points.detect.DetectSetup.panelLab]). The release has none.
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
}
