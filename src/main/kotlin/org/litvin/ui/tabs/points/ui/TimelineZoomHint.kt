package org.litvin.ui.tabs.points.ui

import org.litvin.i18n.tr
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId

/**
 * The one-time hint at the zoom buttons of the Points timeline (user request, 2026-12-15). It shows the first time the
 * timeline shows a video that is long enough for the zoom to help. The text names the gestures and the keys of the
 * platform. A close of the balloon, or a zoom or a scroll of the timeline, closes the hint for good.
 */
internal object TimelineZoomHint {
    /** The shortest video that gets the hint. A shorter video fits the timeline well. */
    const val MIN_VIDEO_MS = 10 * 60_000L

    private val isMac: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

    /** The text of the platform: Windows and Linux use Ctrl, macOS uses the trackpad pinch and Cmd. */
    val text: String get() = tr(if (isMac) "timeline.hint.zoom.mac" else "timeline.hint.zoom")

    /** Shows the hint above the zoom buttons of [timeline], when the video of [videoMs] is long enough. */
    fun show(hints: HintController, timeline: SwingTimelineComponent, videoMs: Long) {
        if (videoMs < MIN_VIDEO_MS || !timeline.isShowing) return
        hints.show(HintId.TIMELINE_ZOOM, timeline, text, HintBalloon.Placement.ABOVE, timeline.zoomButtonsArea())
    }
}
