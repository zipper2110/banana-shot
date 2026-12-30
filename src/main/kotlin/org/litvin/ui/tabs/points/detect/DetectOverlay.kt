package org.litvin.ui.tabs.points.detect

/**
 * The sizes, the font and the court lines of the court image of the review ([ReviewCourtOverlay]). They were the
 * constants of the detection overlay of the old lab review window (auto-detect, 2026-12-30: that window is deleted).
 */
internal object DetectOverlay {
    /** The sizes of the marks are for a video that shows this wide, and they scale with the video. */
    const val REFERENCE_WIDTH = 1280.0

    /** The height of the shot panel of the old overlay: the court image is below it ([ReviewCourtOverlay] underPanel). */
    const val PANEL_HEIGHT = 160.0

    /** The court diagram: its width, and the half sizes of its view in m (the court is 10.97 x 23.77 m). */
    const val DIAGRAM_WIDTH = 150.0
    const val DIAGRAM_HALF_X = 8.0
    const val DIAGRAM_HALF_Y = 15.5
    private const val COURT_DOUBLES = 5.485
    private const val COURT_SINGLES = 4.115
    private const val COURT_BASE = 11.885
    private const val COURT_SERVICE = 6.40

    /** The lines of a tennis court in m: x1, y1, x2, y2. */
    val COURT_LINES = listOf(
        listOf(-COURT_DOUBLES, -COURT_BASE, COURT_DOUBLES, -COURT_BASE), listOf(-COURT_DOUBLES, COURT_BASE, COURT_DOUBLES, COURT_BASE),
        listOf(-COURT_DOUBLES, -COURT_BASE, -COURT_DOUBLES, COURT_BASE), listOf(COURT_DOUBLES, -COURT_BASE, COURT_DOUBLES, COURT_BASE),
        listOf(-COURT_SINGLES, -COURT_BASE, -COURT_SINGLES, COURT_BASE), listOf(COURT_SINGLES, -COURT_BASE, COURT_SINGLES, COURT_BASE),
        listOf(-COURT_SINGLES, -COURT_SERVICE, COURT_SINGLES, -COURT_SERVICE), listOf(-COURT_SINGLES, COURT_SERVICE, COURT_SINGLES, COURT_SERVICE),
        listOf(0.0, -COURT_SERVICE, 0.0, COURT_SERVICE),
    )

    /** The box behind a text is black with this opacity (0 to 255): 90 %. */
    const val LABEL_BOX_ALPHA = 230
    const val FONT = "Arial"
}

/**
 * A part of the detection overlay. The court image of the review replaces [DIAGRAM] and [DIAGRAM_BALL]
 * ([ReviewCourtOverlay]).
 */
internal enum class OverlayLayer {
    COURT,
    BALL,
    BALL_OTHER,
    LANDINGS,
    EVENTS,
    SERVES,
    POSES,
    SHOTS,
    OUTCOME,
    DIAGRAM,
    DIAGRAM_BALL,
}
