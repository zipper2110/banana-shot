package org.litvin.ui.hotkeys

import org.litvin.ui.help.HelpPage

/**
 * B-88 (the user, 2026-12-23): the table of all hotkeys of the app. Each row is one effect of one or more keys on one
 * screen or window. [HotkeyInventoryTest] keeps the table equal to the code and to the Help, and the robot suite
 * (HotkeysUiFlowIT) presses the keys of each row in the real window.
 */
internal enum class HotkeyScreen(val helpPages: Set<HelpPage>) {
    /** All tabs of the main window. */
    MAIN_WINDOW(HelpPage.entries.toSet()),

    /** The match range step of the Detect wizard (and the same step while another window has the video). */
    DETECT_RANGE(setOf(HelpPage.DETECT)),

    /** Step 3 of the Detect wizard: the head of "More options". */
    DETECT_OPTIONS(setOf(HelpPage.DETECT)),

    /** The review of a detection in the Detect tab. */
    DETECT_REVIEW(setOf(HelpPage.DETECT)),

    /** The Points tab. The Advanced scoring page also names Q and E. */
    POINTS(setOf(HelpPage.POINTS, HelpPage.ADVANCED_SCORING)),

    /** The Points tab in advanced scoring (the paid edition). The Points page names the pack keys. */
    POINTS_ADVANCED(setOf(HelpPage.ADVANCED_SCORING, HelpPage.POINTS)),

    /** The timeline of the Points tab. */
    POINTS_TIMELINE(setOf(HelpPage.POINTS)),

    /** The Colors & Transform tab: the sub-tabs Trim, Colors and Transform. */
    ADJUST(setOf(HelpPage.COLORS, HelpPage.CROP)),

    /** The Thumbnail tab. */
    THUMBNAIL(setOf(HelpPage.SHARE)),

    /** A number field of the Statistics tab. */
    STATISTICS_FIELD(setOf(HelpPage.STATISTICS)),

    /** The value field next to a slider (Colors, Transform, Thumbnail). */
    SLIDER_FIELD(emptySet()),

    /** The preview window of the Export tab. */
    EXPORT_PREVIEW(setOf(HelpPage.EXPORT)),

    /** The replay editor window of a point. */
    REPLAY_EDITOR(setOf(HelpPage.POINTS)),

    /** A dialog. The Help has no page for the dialogs. */
    DIALOG(emptySet()),
}

/**
 * One row of the table.
 *
 * @property keys the key strokes on Windows and Linux, in the form of `KeyStroke.getKeyStroke`.
 * @property mac the key strokes on macOS. The default is [keys].
 * @property noRobot null when the robot suite checks the row, else the reason why it does not.
 * @property notInHelp null when the Help page of [screen] names the keys, else the reason why it does not.
 */
internal data class HotkeyRow(
    val id: String,
    val screen: HotkeyScreen,
    val keys: List<String>,
    val effect: String,
    val mac: List<String> = keys,
    val noRobot: String? = null,
    val notInHelp: String? = null,
)

internal object HotkeyInventory {
    /** The reason why the UI flow suite does not press the zoom keys. */
    const val ZOOM_FAKE_VIDEO =
        "the fake video of the UI flow is 10 s, the shortest view of the timeline, so no zoom can change it; TimelineZoomKeysTest presses the keys"

    private const val NO_HELP_PAGE = "the screen has no Help page"
    private const val LABEL_MODE = "label mode is a lab tool: it needs a label folder of the author"

    /** Branch auto-detect: the old lab windows are lab tools, and the Detect tab replaces them. */
    private const val LAB_WINDOWS = "the old lab wizard and review windows are lab tools that the Detect tab replaces"
    private const val G4 = "G4: no Help text for the preview window (the manager, 2026-12-24); its buttons show the keys in tooltips"
    private const val G5 = "G5: no Help text for the replay editor (the manager, 2026-12-24); the window shows its keys next to the buttons"
    private const val STARTUP = "the dialog shows only at the start of the app, before the robot suite can arrive"

    private fun digits(vararg n: Int) = n.flatMap { listOf("$it", "NUMPAD$it", "shift $it") }

    val ROWS: List<HotkeyRow> = listOf(
        // The main window
        HotkeyRow("help-key", HotkeyScreen.MAIN_WINDOW, listOf("F1"), "opens the Help page of the open tab",
            mac = listOf("F1", "meta shift SLASH")),

        // The Detect wizard
        HotkeyRow("range-play", HotkeyScreen.DETECT_RANGE, listOf("SPACE"), "plays or pauses the video"),
        HotkeyRow("range-seek", HotkeyScreen.DETECT_RANGE, listOf("LEFT", "RIGHT"), "seeks 1 s back or forward"),
        HotkeyRow("range-seek-long", HotkeyScreen.DETECT_RANGE, listOf("shift LEFT", "shift RIGHT"), "seeks 5 s back or forward"),
        HotkeyRow("options-toggle", HotkeyScreen.DETECT_OPTIONS, listOf("ENTER"),
            "opens or closes More options when its head has the focus (Space is the key of the button)",
            notInHelp = "a key of a focused button: Enter and Space work as on each button"),

        // The review of the Detect tab
        HotkeyRow("review-play", HotkeyScreen.DETECT_REVIEW, listOf("SPACE"), "plays or pauses the point"),
        HotkeyRow("review-accept", HotkeyScreen.DETECT_REVIEW, listOf("R"), "accepts the point if it is not reviewed, and plays the next point"),
        HotkeyRow("review-accept-enter", HotkeyScreen.DETECT_REVIEW, listOf("ENTER"), "accepts the point if it is not reviewed, and plays the next point"),
        HotkeyRow("review-previous", HotkeyScreen.DETECT_REVIEW, listOf("shift R"), "plays the previous point"),
        HotkeyRow("review-seek", HotkeyScreen.DETECT_REVIEW, listOf("LEFT", "RIGHT"), "seeks a short step back or forward"),
        HotkeyRow("review-seek-long", HotkeyScreen.DETECT_REVIEW, listOf("shift LEFT", "shift RIGHT"),
            "seeks a long step back or forward"),
        HotkeyRow("review-speed", HotkeyScreen.DETECT_REVIEW, listOf("UP", "DOWN"), "makes the speed lower or higher"),
        HotkeyRow("review-frame-step", HotkeyScreen.DETECT_REVIEW, listOf("F"), "turns the frame step on or off"),
        HotkeyRow("review-start-here", HotkeyScreen.DETECT_REVIEW, listOf("I"), "moves the start of the point to the playhead"),
        HotkeyRow("review-end-here", HotkeyScreen.DETECT_REVIEW, listOf("O"), "moves the end of the point to the playhead"),
        HotkeyRow("review-add-after", HotkeyScreen.DETECT_REVIEW, listOf("N"), "adds a point after the selected one"),
        HotkeyRow("review-next-gap", HotkeyScreen.DETECT_REVIEW, listOf("G"), "plays the next row to check"),
        HotkeyRow("review-delete", HotkeyScreen.DETECT_REVIEW, listOf("DELETE"), "deletes the point or closes the row",
            mac = listOf("BACK_SPACE", "DELETE")),
        HotkeyRow("review-delete-fault", HotkeyScreen.DETECT_REVIEW, listOf("shift DELETE"),
            "deletes the clip as a fault serve (label mode)", mac = listOf("shift BACK_SPACE", "shift DELETE"),
            noRobot = LABEL_MODE, notInHelp = LABEL_MODE),
        HotkeyRow("review-undo", HotkeyScreen.DETECT_REVIEW, listOf("ctrl Z"), "undoes the last change", mac = listOf("meta Z")),
        HotkeyRow("review-close", HotkeyScreen.DETECT_REVIEW, listOf("ESCAPE"), "closes the review (review later)"),
        HotkeyRow("review-score", HotkeyScreen.DETECT_REVIEW, listOf("Q", "W", "E"), "gives the winner of the point"),
        HotkeyRow("review-switch-serve", HotkeyScreen.DETECT_REVIEW, listOf("S"), "switches the server"),
        HotkeyRow("review-favorite", HotkeyScreen.DETECT_REVIEW, listOf("A"), "turns the favorite of the selected point on or off"),
        HotkeyRow("review-court", HotkeyScreen.DETECT_REVIEW, listOf("C"), "shows or hides the court image of a point of an Advanced result",
            noRobot = "the court image shows only for an Advanced result in the paid app; the robot projects have Basic results (RoughReviewTest presses C)",
            notInHelp = "the Advanced level has no Help text yet (step 6 of docs/auto-analysis/advanced-tab-plan.md); the button shows the key"),
        HotkeyRow("review-endings", HotkeyScreen.DETECT_REVIEW, digits(1, 2, 3, 4, 7, 8, 9, 0) + listOf("Z", "X", "L"),
            "gives the ending of the point (advanced scoring)",
            noRobot = "the same ScoringKeys as the Points tab (points-endings), which the robot checks",
            notInHelp = "the Advanced scoring page names these keys"),

        // The Points tab
        HotkeyRow("points-play", HotkeyScreen.POINTS, listOf("SPACE"), "plays or pauses the video"),
        HotkeyRow("points-start", HotkeyScreen.POINTS, listOf("ENTER"), "starts a point at the playhead"),
        HotkeyRow("points-start-c", HotkeyScreen.POINTS, listOf("C"), "starts a point at the playhead (the old key)",
            notInHelp = "hidden on purpose: no text names C (AppShortcuts.alsoBound)"),
        HotkeyRow("points-cancel", HotkeyScreen.POINTS, listOf("ESCAPE"), "cancels the pending point, or closes the error question"),
        HotkeyRow("points-favorite", HotkeyScreen.POINTS, listOf("A"), "turns the favorite of the selected point on or off"),
        HotkeyRow("points-delete", HotkeyScreen.POINTS, listOf("DELETE"), "deletes the selected point",
            mac = listOf("BACK_SPACE", "DELETE")),
        HotkeyRow("points-seek", HotkeyScreen.POINTS, listOf("LEFT", "RIGHT"), "seeks 1 s back or forward"),
        HotkeyRow("points-seek-long", HotkeyScreen.POINTS, listOf("shift LEFT", "shift RIGHT"), "seeks 5 s back or forward"),
        HotkeyRow("points-speed", HotkeyScreen.POINTS, listOf("UP", "DOWN"), "makes the speed higher or lower"),
        HotkeyRow("points-frame-step", HotkeyScreen.POINTS, listOf("F"), "turns the frame step on or off"),
        HotkeyRow("points-score", HotkeyScreen.POINTS, listOf("Q", "W", "E"), "ends the point with its winner"),
        HotkeyRow("points-next", HotkeyScreen.POINTS, listOf("R"), "goes to the next point and plays it"),
        HotkeyRow("points-previous", HotkeyScreen.POINTS, listOf("shift R"), "goes to the previous point and plays it"),
        HotkeyRow("points-switch-serve", HotkeyScreen.POINTS, listOf("S"), "switches the server"),
        HotkeyRow("points-pack", HotkeyScreen.POINTS_ADVANCED, listOf("ctrl R", "ctrl shift R"),
            "goes to the first clip of the next or the previous pack", mac = listOf("meta R", "meta shift R"),
            noRobot = "the UI flow fixtures have no packs of serve clips (no test presses the pack keys now)"),
        HotkeyRow("points-endings", HotkeyScreen.POINTS_ADVANCED, listOf("1", "2", "3", "4", "7", "8", "9", "0"),
            "ends the point with an ending (the outer keys are the winners); 1, 2 and 3 also answer the error question"),
        HotkeyRow("points-endings-other", HotkeyScreen.POINTS_ADVANCED,
            listOf(1, 2, 3, 4, 7, 8, 9, 0).flatMap { listOf("NUMPAD$it", "shift $it") }, "the same as the digits of the top row",
            noRobot = "the robot presses the top-row digits; the NumLock state of the PC changes the numpad keys; PointsScoringEndingsTest presses the numpad keys",
            notInHelp = "the numpad digits and the Shift forms (the digits of an AZERTY keyboard) are other forms of the same keys"),
        HotkeyRow("points-unreturned", HotkeyScreen.POINTS_ADVANCED, listOf("Z"), "ends the point as an unreturned serve"),
        HotkeyRow("points-fault", HotkeyScreen.POINTS_ADVANCED, listOf("X"), "ends the pending point as a serve fault"),
        HotkeyRow("points-let", HotkeyScreen.POINTS_ADVANCED, listOf("L"), "ends the pending point as a let"),
        HotkeyRow("timeline-zoom-in", HotkeyScreen.POINTS_TIMELINE, listOf("ctrl EQUALS"), "zooms the timeline in",
            mac = listOf("meta EQUALS"), noRobot = ZOOM_FAKE_VIDEO),
        HotkeyRow("timeline-zoom-out", HotkeyScreen.POINTS_TIMELINE, listOf("ctrl MINUS"), "zooms the timeline out",
            mac = listOf("meta MINUS"), noRobot = ZOOM_FAKE_VIDEO),
        HotkeyRow("timeline-zoom-fit", HotkeyScreen.POINTS_TIMELINE, listOf("ctrl 0"), "zooms the timeline to fit the video",
            mac = listOf("meta 0"), noRobot = ZOOM_FAKE_VIDEO),
        HotkeyRow("timeline-zoom-other", HotkeyScreen.POINTS_TIMELINE,
            listOf("ctrl shift EQUALS", "ctrl PLUS", "ctrl shift PLUS", "ctrl ADD", "ctrl SUBTRACT", "ctrl NUMPAD0"),
            "the same zoom as the keys + (=), - and 0",
            noRobot = "the robot presses the main forms; java.awt.Robot cannot press VK_PLUS on most layouts; TimelineZoomKeysTest checks the strokes",
            mac = listOf("meta shift EQUALS", "meta PLUS", "meta shift PLUS", "meta ADD",
                "meta SUBTRACT", "meta NUMPAD0"),
            notInHelp = "other forms of the keys +, - and 0: a keyboard with its own + key, and the numpad"),

        // The Colors & Transform tab
        HotkeyRow("adjust-play", HotkeyScreen.ADJUST, listOf("SPACE"), "plays or pauses the video"),
        HotkeyRow("adjust-seek", HotkeyScreen.ADJUST, listOf("LEFT", "RIGHT"), "seeks 1 s back or forward"),
        HotkeyRow("adjust-seek-long", HotkeyScreen.ADJUST, listOf("shift LEFT", "shift RIGHT"), "seeks 5 s back or forward"),

        // The Thumbnail and Statistics tabs and the value fields
        HotkeyRow("thumbnail-frame", HotkeyScreen.THUMBNAIL, listOf("LEFT", "RIGHT"), "moves one frame back or forward"),
        HotkeyRow("statistics-field-step", HotkeyScreen.STATISTICS_FIELD, listOf("UP", "DOWN"),
            "adds 1 to or takes 1 from the number of the focused field",
            notInHelp = "a key of a focused number field, as in each number field"),
        HotkeyRow("slider-field-step", HotkeyScreen.SLIDER_FIELD, listOf("UP", "DOWN"), "steps the value of the focused field"),
        HotkeyRow("slider-field-space", HotkeyScreen.SLIDER_FIELD, listOf("SPACE"),
            "does nothing in the focused field: the video does not play"),

        // The Export preview window
        HotkeyRow("export-play", HotkeyScreen.EXPORT_PREVIEW, listOf("SPACE"), "plays or pauses the preview", notInHelp = G4),
        HotkeyRow("export-seek", HotkeyScreen.EXPORT_PREVIEW, listOf("LEFT", "RIGHT"), "seeks 1 s back or forward", notInHelp = G4),
        HotkeyRow("export-seek-long", HotkeyScreen.EXPORT_PREVIEW, listOf("shift LEFT", "shift RIGHT"), "seeks 5 s back or forward",
            notInHelp = G4),
        HotkeyRow("export-item", HotkeyScreen.EXPORT_PREVIEW, listOf("PAGE_UP", "PAGE_DOWN", "UP", "DOWN"),
            "goes to the previous or the next clip", notInHelp = G4),
        HotkeyRow("export-close", HotkeyScreen.EXPORT_PREVIEW, listOf("ESCAPE"), "closes the window", notInHelp = G4),

        // The replay editor window
        HotkeyRow("replay-preview", HotkeyScreen.REPLAY_EDITOR, listOf("SPACE"), "plays the replay preview (in the frame pick: play)",
            notInHelp = G5),
        HotkeyRow("replay-marks", HotkeyScreen.REPLAY_EDITOR, listOf("I", "O", "F"), "sets the start, the end or the freeze here",
            notInHelp = G5),
        HotkeyRow("replay-step", HotkeyScreen.REPLAY_EDITOR, listOf("LEFT", "RIGHT"), "seeks a step (in the frame pick: one frame)",
            notInHelp = G5),
        HotkeyRow("replay-step-long", HotkeyScreen.REPLAY_EDITOR, listOf("shift LEFT", "shift RIGHT"), "seeks a long step",
            notInHelp = G5),
        HotkeyRow("replay-delete-comment", HotkeyScreen.REPLAY_EDITOR, listOf("DELETE"), "deletes the selected comment",
            mac = listOf("BACK_SPACE", "DELETE"), notInHelp = G5),
        HotkeyRow("replay-save", HotkeyScreen.REPLAY_EDITOR, listOf("ENTER"), "saves and closes (in the frame pick: uses the frame)",
            notInHelp = G5),
        HotkeyRow("replay-cancel", HotkeyScreen.REPLAY_EDITOR, listOf("ESCAPE"), "closes without a save", notInHelp = G5),

        // The dialogs
        HotkeyRow("dialog-help-esc", HotkeyScreen.DIALOG, listOf("ESCAPE"), "closes the Help window"),
        HotkeyRow("dialog-feedback-keys", HotkeyScreen.DIALOG, listOf("ESCAPE", "ENTER"),
            "Esc closes the feedback form (and its data window); Enter clicks the default button"),
        HotkeyRow("dialog-poor-detection-esc", HotkeyScreen.DIALOG, listOf("ESCAPE"), "closes the window after a poor detection"),
        HotkeyRow("dialog-whats-new-esc", HotkeyScreen.DIALOG, listOf("ESCAPE"), "closes What's new",
            noRobot = "the window needs the update runner of the expiry check and a release page; no cheap way opens it in a test"),
        HotkeyRow("dialog-expired-esc", HotkeyScreen.DIALOG, listOf("ESCAPE"), "closes the window of an expired build",
            noRobot = "the window needs an expired build (ExpiryModeUiFlowIT); no test presses Esc on it now"),
        HotkeyRow("dialog-consent-esc", HotkeyScreen.DIALOG, listOf("ESCAPE"), "chooses the essential analytics only",
            noRobot = STARTUP),
        HotkeyRow("dialog-score-keys", HotkeyScreen.DIALOG, listOf("ESCAPE", "ENTER"),
            "Esc closes and Enter saves: Override score, Score settings and Scoreboard settings (Esc = Cancel)"),
        HotkeyRow("dialog-project-keys", HotkeyScreen.DIALOG, listOf("ESCAPE", "ENTER"),
            "Esc closes; Enter clicks the default button: New project (Create), Rename (Rename), Delete (Cancel), Videos (Close)"),
        HotkeyRow("dialog-point-keys", HotkeyScreen.DIALOG, listOf("ESCAPE", "ENTER"),
            "Esc closes; Enter saves: Edit point and Comment (DialogKit.modal)"),
        HotkeyRow("dialog-review-incomplete-keys", HotkeyScreen.DIALOG, listOf("ESCAPE", "ENTER", "SPACE"),
            "Esc dismisses or cancels; Enter clicks the main button; Space on the tip shows the tip"),
        HotkeyRow("dialog-review-finish-keys", HotkeyScreen.DIALOG, listOf("ESCAPE", "ENTER"),
            "the window at the end of the review: Esc goes to the possible points; Enter does nothing (it also accepts the last point)",
            noRobot = "the window needs a review with all points reviewed and open possible points; ReviewFinishTest checks both keys"),
        HotkeyRow("dialog-message-keys", HotkeyScreen.DIALOG, listOf("ESCAPE", "ENTER", "DELETE"),
            "Esc closes; Enter clicks the default button; Delete clicks the delete button (a held key does not)",
            mac = listOf("ESCAPE", "ENTER", "BACK_SPACE", "DELETE")),
        HotkeyRow("dialog-rating-keys", HotkeyScreen.DIALOG, listOf("1", "2", "3", "4", "5", "NUMPAD1", "NUMPAD5", "ESCAPE", "ENTER"),
            "1 to 5 give the stars (not in a text field); Esc closes; Enter sends"),
        HotkeyRow("dialog-intro-keys", HotkeyScreen.DIALOG, listOf("ESCAPE", "ENTER", "SPACE"),
            "Esc closes the intro; Enter clicks Got it; Space on the video plays it"),
        HotkeyRow("dialog-color-picker-keys", HotkeyScreen.DIALOG, listOf("LEFT", "RIGHT", "UP", "DOWN", "ENTER"),
            "the arrows change the hue of the focused hue bar; Enter clicks OK"),
        // Branch auto-detect only: the old lab wizard window and the old lab review window. The Detect tab replaces them
        // (step 4 of the advanced detection plan); this row goes with the windows.
        HotkeyRow("lab-old-windows", HotkeyScreen.DIALOG, listOf("ESCAPE", "SPACE", "DELETE", "ENTER", "ctrl Z"),
            "the keys of the old lab wizard and review windows (lab only)", noRobot = LAB_WINDOWS),
    )

    private const val HELPER = "(helper)"

    /**
     * The binding sites of the code: "<file>: <line>" (the spaces made single), and the rows of each site.
     * [HELPER] marks a line of a helper function that the other sites of the file use. HotkeyInventoryTest finds the
     * sites with [HotkeyInventoryTest.SITE]. A new site fails the test until it has a row here.
     */
    val SITES: Map<String, List<String>> = mapOf(
        // Branch auto-detect: the old lab windows (they go with the windows)
        "DetectWizard.kt: rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(\"ESCAPE\"), \"detect-escape\")" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"DELETE\") { deleteSelected() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"DOWN\") { changeSpeedBy(1) }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"ENTER\") { acceptAndNext() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"ESCAPE\") { close() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"F\") { toggleFrameStep() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"G\") { nextLongGap() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"I\") { setStartHere() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"LEFT\") { playbackBar.flashSeek(-STEP_MS); nudge(-STEP_MS) }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"N\") { addAfterSelected() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"O\") { setEndHere() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"R\") { acceptAndNext() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"RIGHT\") { playbackBar.flashSeek(STEP_MS); nudge(STEP_MS) }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"SPACE\") { togglePlay() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"UP\") { changeSpeedBy(-1) }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"V\") { if (expert && overlayRow.isVisible && overlayMaster.isEnabled) overlayMaster.doClick() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"ctrl Z\") { undoLast() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"shift LEFT\") { playbackBar.flashSeek(-LONG_STEP_MS); nudge(-LONG_STEP_MS) }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: bind(\"shift RIGHT\") { playbackBar.flashSeek(LONG_STEP_MS); nudge(LONG_STEP_MS) }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: if (!roughOnly) bind(\"S\") { switchServer() }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: if (!roughOnly) markup.keys().forEach { key -> bind(key.stroke) { key.action() } }" to listOf("lab-old-windows"),
        "ReviewWindow.kt: installKeys()" to listOf("lab-old-windows"),
        "ReviewWindow.kt: root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), id)" to listOf(HELPER),
        "AnalyticsConsentDialog.kt: DialogKit.onEscape(dialog) { choose(Choice.ESSENTIAL) }" to listOf("dialog-consent-esc"),
        "BeforeDetection.kt: editor.installKeys(body, \"detectRange\")" to listOf("range-play", "range-seek", "range-seek-long"),
        "ColorPickerDialog.kt: addKeyListener(object : KeyAdapter() {" to listOf("dialog-color-picker-keys"),
        "ColorPickerDialog.kt: dialog.rootPane.defaultButton = ok" to listOf("dialog-color-picker-keys"),
        "CommentDialog.kt: dialog.rootPane.defaultButton = saveButton" to listOf("dialog-point-keys"),
        "DeleteProjectDialog.kt: DialogKit.onEscape(this) { dispose() }" to listOf("dialog-project-keys"),
        "DeleteProjectDialog.kt: rootPane.defaultButton = cancelButton" to listOf("dialog-project-keys"),
        "DetectIntro.kt: DialogKit.onEscape(this) { close() }" to listOf("dialog-intro-keys"),
        "DetectIntro.kt: getInputMap(WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke(\"SPACE\"), \"intro-play\")" to listOf("dialog-intro-keys"),
        "DetectIntro.kt: rootPane.defaultButton = gotIt" to listOf("dialog-intro-keys"),
        "DialogKit.kt: dialog.rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(\"ESCAPE\"), \"dialog-escape\")" to listOf(HELPER),
        "DialogKit.kt: onEscape(this) { dispose() }" to
            listOf("dialog-point-keys", "dialog-message-keys", "dialog-review-incomplete-keys", "dialog-review-finish-keys"),
        "EditPointDialog.kt: dialog.rootPane.defaultButton = save" to listOf("dialog-point-keys"),
        "ExpiredDialog.kt: DialogKit.onEscape(this) { onClose() }" to listOf("dialog-expired-esc"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_DOWN, 0, \"export-preview-next-down\") { drive { it.nextItem() } }" to listOf("export-item"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_ESCAPE, 0, \"export-preview-close\") { close() }" to listOf("export-close"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_LEFT, 0, \"export-preview-back-1s\") { nudge(-1_000) }" to listOf("export-seek"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_LEFT, InputEvent.SHIFT_DOWN_MASK, \"export-preview-back-5s\") { nudge(-5_000) }" to listOf("export-seek-long"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_PAGE_DOWN, 0, \"export-preview-next\") { drive { it.nextItem() } }" to listOf("export-item"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_PAGE_UP, 0, \"export-preview-previous\") { drive { it.previousItem() } }" to listOf("export-item"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_RIGHT, 0, \"export-preview-forward-1s\") { nudge(1_000) }" to listOf("export-seek"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_RIGHT, InputEvent.SHIFT_DOWN_MASK, \"export-preview-forward-5s\") { nudge(5_000) }" to listOf("export-seek-long"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_SPACE, 0, \"export-preview-play\") { togglePlay() }" to listOf("export-play"),
        "ExportPreviewWindow.kt: bind(KeyEvent.VK_UP, 0, \"export-preview-previous-up\") { drive { it.previousItem() } }" to listOf("export-item"),
        "ExportPreviewWindow.kt: installKeys()" to listOf(HELPER),
        "ExportPreviewWindow.kt: root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key, modifiers), id)" to listOf(HELPER),
        "FeedbackDialog.kt: DialogKit.onEscape(this) { dispose() }" to listOf("dialog-feedback-keys"),
        "FeedbackDialog.kt: DialogKit.onEscape(this) { isVisible = false }" to listOf("dialog-feedback-keys"),
        "FeedbackDialog.kt: SwingUtilities.getRootPane(this)?.defaultButton = when {" to listOf("dialog-feedback-keys"),
        "FocusOptions.kt: getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), \"detect-options-toggle\")" to listOf("options-toggle"),
        "HelpDialog.kt: DialogKit.onEscape(this) { isVisible = false }" to listOf("dialog-help-esc"),
        "Keybindings.kt: bind(AppShortcuts.CANCEL_PENDING.keyStroke, \"points.cancelPending\") { actions.cancelPending() }" to listOf("points-cancel"),
        "Keybindings.kt: bind(AppShortcuts.DELETE.keyStroke, \"points.delete\") { actions.deleteSelected() }" to listOf("points-delete"),
        "Keybindings.kt: bind(AppShortcuts.DOWN.keyStroke, \"points.speedDown\") { actions.speedDown() }" to listOf("points-speed"),
        "Keybindings.kt: bind(AppShortcuts.LEFT.keyStroke, \"points.seekLeft\") { actions.nudge(-1_000) }" to listOf("points-seek"),
        "Keybindings.kt: bind(AppShortcuts.PLAY_PAUSE.keyStroke, \"points.toggle\") { actions.toggle() }" to listOf("points-play"),
        "Keybindings.kt: bind(AppShortcuts.POINT_START.keyStroke, \"points.pointStart\") { actions.startAtPlayhead() }" to listOf("points-start"),
        "Keybindings.kt: bind(AppShortcuts.RIGHT.keyStroke, \"points.seekRight\") { actions.nudge(+1_000) }" to listOf("points-seek"),
        "Keybindings.kt: bind(AppShortcuts.SHIFT_LEFT.keyStroke, \"points.seekLeftBig\") { actions.nudge(-5_000) }" to listOf("points-seek-long"),
        "Keybindings.kt: bind(AppShortcuts.SHIFT_RIGHT.keyStroke, \"points.seekRightBig\") { actions.nudge(+5_000) }" to listOf("points-seek-long"),
        "Keybindings.kt: bind(AppShortcuts.TOGGLE_FAVORITE.keyStroke, \"points.toggleFavorite\") { actions.toggleFavoriteSelected() }" to listOf("points-favorite"),
        "Keybindings.kt: bind(AppShortcuts.UP.keyStroke, \"points.speedUp\") { actions.speedUp() }" to listOf("points-speed"),
        "Keybindings.kt: bind(stroke, \"points.delete.\$index\") { actions.deleteSelected() }" to listOf("points-delete"),
        "Keybindings.kt: bind(stroke, \"points.pointStart.\$index\") { actions.startAtPlayhead() }" to listOf("points-start-c"),
        "MacIntegration.kt: KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher { event ->" to listOf("help-key"),
        "MacIntegration.kt: accelerator = KeyStroke.getKeyStroke(Character.valueOf('?'), InputEvent.META_DOWN_MASK)" to listOf("help-key"),
        "MessageDialog.kt: dialog.rootPane.defaultButton = swingButtons.getOrNull(defaultIndex)" to listOf("dialog-message-keys"),
        "MessageDialog.kt: inputs.put(KeyStroke.getKeyStroke(code, 0, false), \"message.delete.pressed\")" to listOf("dialog-message-keys"),
        "MessageDialog.kt: inputs.put(KeyStroke.getKeyStroke(code, 0, true), \"message.delete.released\")" to listOf("dialog-message-keys"),
        "NewProjectDialog.kt: DialogKit.onEscape(this) { dispose() }" to listOf("dialog-project-keys"),
        "NewProjectDialog.kt: rootPane.defaultButton = createButton" to listOf("dialog-project-keys"),
        "OverrideScoreDialog.kt: DialogKit.onEscape(this) { dispose() }" to listOf("dialog-score-keys"),
        "OverrideScoreDialog.kt: rootPane.defaultButton = saveButton" to listOf("dialog-score-keys"),
        "PointsScoring.kt: ).forEach { bind(it.stroke, it.name, it.action) }" to
            listOf("points-score", "points-endings", "points-endings-other", "points-unreturned", "points-fault", "points-let"),
        "PointsScoring.kt: bind(AppShortcuts.NEXT_PACK.keyStroke, \"points.nextPack\") { goToPack(+1) }" to listOf("points-pack"),
        "PointsScoring.kt: bind(AppShortcuts.NEXT_POINT.keyStroke, \"points.nextPoint\") {" to listOf("points-next"),
        "PointsScoring.kt: bind(AppShortcuts.PREVIOUS_PACK.keyStroke, \"points.previousPack\") { goToPack(-1) }" to listOf("points-pack"),
        "PointsScoring.kt: bind(AppShortcuts.PREVIOUS_POINT.keyStroke, \"points.previousPoint\") {" to listOf("points-previous"),
        "PointsScoring.kt: bind(AppShortcuts.SWITCH_SERVE.keyStroke, \"points.switchServe\") { switchServer() }" to listOf("points-switch-serve"),
        "PoorDetectionDialog.kt: DialogKit.onEscape(this) { finish(PoorDetectionOutcome.CLOSED, null, onDone) }" to listOf("dialog-poor-detection-esc"),
        "ProjectVideos.kt: DialogKit.onEscape(this) { dispose() }" to listOf("dialog-project-keys"),
        "ProjectVideos.kt: rootPane.defaultButton = closeButton" to listOf("dialog-project-keys"),
        "RatingDialog.kt: DialogKit.onEscape(this) { dispose() }" to listOf("dialog-rating-keys"),
        "RatingDialog.kt: SwingUtilities.getRootPane(this)?.defaultButton = send" to listOf("dialog-rating-keys"),
        "RatingDialog.kt: getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(\"NUMPAD\$n\"), id)" to listOf("dialog-rating-keys"),
        "RatingDialog.kt: getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(('0' + n).toString()), id)" to listOf("dialog-rating-keys"),
        "RenameProjectDialog.kt: DialogKit.onEscape(this) { dispose() }" to listOf("dialog-project-keys"),
        "RenameProjectDialog.kt: rootPane.defaultButton = renameButton" to listOf("dialog-project-keys"),
        "ReplayEditorWindow.kt: bind(\"ENTER\", \"replay.save\") { if (picking) usePickedFrame() else close(save = true) }" to listOf("replay-save"),
        "ReplayEditorWindow.kt: bind(\"ESCAPE\", \"replay.cancel\") {" to listOf("replay-cancel"),
        "ReplayEditorWindow.kt: bind(\"F\", \"replay.freezeHere\") { if (!picking) setFreezeHere() }" to listOf("replay-marks"),
        "ReplayEditorWindow.kt: bind(\"I\", \"replay.startHere\") { if (!picking) setStartHere() }" to listOf("replay-marks"),
        "ReplayEditorWindow.kt: bind(\"LEFT\", \"replay.back\") { if (picking) stepFrame(-1) else nudge(-STEP_MS) }" to listOf("replay-step"),
        "ReplayEditorWindow.kt: bind(\"O\", \"replay.endHere\") { if (!picking) setEndHere() }" to listOf("replay-marks"),
        "ReplayEditorWindow.kt: bind(\"RIGHT\", \"replay.forward\") { if (picking) stepFrame(1) else nudge(STEP_MS) }" to listOf("replay-step"),
        "ReplayEditorWindow.kt: bind(\"SPACE\", \"replay.preview\") { if (picking) togglePickPlay() else togglePreview() }" to listOf("replay-preview"),
        "ReplayEditorWindow.kt: bind(\"shift LEFT\", \"replay.backLong\") {" to listOf("replay-step-long"),
        "ReplayEditorWindow.kt: bind(\"shift RIGHT\", \"replay.forwardLong\") {" to listOf("replay-step-long"),
        "ReplayEditorWindow.kt: bind(AppShortcuts.DELETE.keyStroke, \"replay.deleteComment\") { if (!picking) selectedCommentId?.let { deleteComment(it) } }" to listOf("replay-delete-comment"),
        "ReplayEditorWindow.kt: bind(stroke, \"replay.deleteComment.\$index\") { if (!picking) selectedCommentId?.let { deleteComment(it) } }" to listOf("replay-delete-comment"),
        "ReplayEditorWindow.kt: installKeys()" to listOf(HELPER),
        "ReplayEditorWindow.kt: root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), id)" to listOf(HELPER),
        "ReviewFinishDialog.kt: DialogKit.onEscape(dialog) {" to listOf("dialog-review-finish-keys"),
        "ReviewFinishDialog.kt: component.getInputMap(condition).put(KeyStroke.getKeyStroke(\"ENTER\"), \"review-finish-ignore\")" to listOf("dialog-review-finish-keys"),
        "ReviewFinishDialog.kt: dialog.rootPane.defaultButton = null" to listOf("dialog-review-finish-keys"),
        "ReviewIncompleteDialogs.kt: DialogKit.onEscape(dialog) { close(ExportReviewChoice.CANCEL) }" to listOf("dialog-review-incomplete-keys"),
        "ReviewIncompleteDialogs.kt: DialogKit.onEscape(dialog) { if (confirmStep) showFirst() else close(ReviewIncompleteChoice.DISMISS) }" to listOf("dialog-review-incomplete-keys"),
        "ReviewIncompleteDialogs.kt: dialog.rootPane.defaultButton = main" to listOf("dialog-review-incomplete-keys"),
        "ReviewIncompleteDialogs.kt: getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(\"SPACE\"), \"show-tip\")" to listOf("dialog-review-incomplete-keys"),
        "RoughReview.kt: bind(\"DOWN\") { changeSpeedBy(1) }" to listOf("review-speed"),
        "RoughReview.kt: bind(\"ENTER\") { acceptAndNext() }" to listOf("review-accept-enter"),
        "RoughReview.kt: bind(\"C\") { toggleCourt() }" to listOf("review-court"),
        "RoughReview.kt: bind(\"ESCAPE\") { close() }" to listOf("review-close"),
        "RoughReview.kt: bind(\"F\") { toggleFrameStep() }" to listOf("review-frame-step"),
        "RoughReview.kt: bind(\"G\") { nextLongGap() }" to listOf("review-next-gap"),
        "RoughReview.kt: bind(\"I\") { setStartHere() }" to listOf("review-start-here"),
        "RoughReview.kt: bind(\"LEFT\") { playbackBar.flashSeek(-STEP_MS); nudge(-STEP_MS) }" to listOf("review-seek"),
        "RoughReview.kt: bind(\"N\") { addAfterSelected() }" to listOf("review-add-after"),
        "RoughReview.kt: bind(\"O\") { setEndHere() }" to listOf("review-end-here"),
        "RoughReview.kt: bind(\"R\") { acceptAndNext() }" to listOf("review-accept"),
        "RoughReview.kt: bind(\"RIGHT\") { playbackBar.flashSeek(STEP_MS); nudge(STEP_MS) }" to listOf("review-seek"),
        "RoughReview.kt: bind(\"SPACE\") { togglePlay() }" to listOf("review-play"),
        "RoughReview.kt: bind(\"UP\") { changeSpeedBy(-1) }" to listOf("review-speed"),
        "RoughReview.kt: bind(\"shift LEFT\") { playbackBar.flashSeek(-LONG_STEP_MS); nudge(-LONG_STEP_MS) }" to listOf("review-seek-long"),
        "RoughReview.kt: bind(\"shift R\") { previousPoint() }" to listOf("review-previous"),
        "RoughReview.kt: bind(\"shift RIGHT\") { playbackBar.flashSeek(LONG_STEP_MS); nudge(LONG_STEP_MS) }" to listOf("review-seek-long"),
        "RoughReview.kt: bind(AppShortcuts.SWITCH_SERVE.keyStroke) { switchServer() }" to listOf("review-switch-serve"),
        "RoughReview.kt: bind(AppShortcuts.TOGGLE_FAVORITE.keyStroke) { toggleFavoriteSelected() }" to listOf("review-favorite"),
        "RoughReview.kt: bind(AppShortcuts.UNDO.keyStroke) { undoLast() }" to listOf("review-undo"),
        "RoughReview.kt: bind(stroke) { deleteSelected() }" to listOf("review-delete"),
        "RoughReview.kt: getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), id)" to listOf(HELPER),
        "RoughReview.kt: if (labelDir != null) bind(\"shift \$stroke\") { deleteSelected(DeclinedPoint.REASON_FAULT) }" to listOf("review-delete-fault"),
        "RoughReview.kt: installKeys()" to listOf(HELPER),
        "RoughReview.kt: m.keys().forEach { key -> bind(key.stroke) { key.action() } }" to listOf("review-score", "review-endings"),
        "ScoreSettingsDialog.kt: DialogKit.onEscape(this) { dispose() }" to listOf("dialog-score-keys"),
        "ScoreSettingsDialog.kt: rootPane.defaultButton = saveButton" to listOf("dialog-score-keys"),
        "ScoreboardSettingsDialog.kt: DialogKit.onEscape(this) { cancel() }" to listOf("dialog-score-keys"),
        "ScoreboardSettingsDialog.kt: rootPane.defaultButton = saveButton" to listOf("dialog-score-keys"),
        "ScoringKeys.kt: add(ScoringKey(AppShortcuts.LET.keyStroke, \"points.let\", onLet))" to listOf("points-let"),
        "ScoringKeys.kt: add(ScoringKey(AppShortcuts.SCORE_NO_POINT.keyStroke, \"points.scoreNone\") { onWinner(Outcome.NONE) })" to listOf("points-score"),
        "ScoringKeys.kt: add(ScoringKey(AppShortcuts.SCORE_PLAYER_1.keyStroke, \"points.scoreP1\") { onWinner(Outcome.P1) })" to listOf("points-score"),
        "ScoringKeys.kt: add(ScoringKey(AppShortcuts.SCORE_PLAYER_2.keyStroke, \"points.scoreP2\") { onWinner(Outcome.P2) })" to listOf("points-score"),
        "ScoringKeys.kt: add(ScoringKey(AppShortcuts.SERVE_FAULT.keyStroke, \"points.serveFault\", onFault))" to listOf("points-fault"),
        "ScoringKeys.kt: add(ScoringKey(stroke, \"\$name.\$index\") { onEnding(choices) })" to listOf("points-endings", "points-endings-other", "points-unreturned"),
        "SliderValueRow.kt: bindStepKey(\"DOWN\", -1)" to listOf("slider-field-step"),
        "SliderValueRow.kt: bindStepKey(\"UP\", 1)" to listOf("slider-field-step"),
        "SliderValueRow.kt: getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(\"SPACE\"), \"valueFieldSpace\")" to listOf("slider-field-space"),
        "SliderValueRow.kt: inputMap.put(KeyStroke.getKeyStroke(\"pressed \$key\"), \"valueFieldStep\$key\")" to listOf(HELPER),
        "SliderValueRow.kt: inputMap.put(KeyStroke.getKeyStroke(\"released \$key\"), \"valueFieldStepEnd\$key\")" to listOf(HELPER),
        "StatsUi.kt: inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), \"stepDown\")" to listOf("statistics-field-step"),
        "StatsUi.kt: inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), \"stepUp\")" to listOf("statistics-field-step"),
        "SwingAdjustVideoPanel.kt: trimEditor.installKeys(this, \"adjust\")" to listOf("adjust-play", "adjust-seek", "adjust-seek-long"),
        "SwingApplicationFactory.kt: .put(KeyStroke.getKeyStroke(AppShortcuts.HELP.keyStroke), \"openContextHelp\")" to listOf("help-key"),
        "SwingPointsPanel.kt: .forEach { getInputMap(it).put(KeyStroke.getKeyStroke(AppShortcuts.TOGGLE_FRAME_STEP.keyStroke), \"points.toggleFrameStep\") }" to listOf("points-frame-step"),
        "SwingPointsPanel.kt: keybindings = Keybindings(this, { isTextEditingFocus() }, object : PointsKeyActions {" to listOf(HELPER),
        "SwingPointsPanel.kt: org.litvin.ui.tabs.points.ui.TimelineZoomKeys.install(this, timeline)" to
            listOf("timeline-zoom-in", "timeline-zoom-out", "timeline-zoom-fit", "timeline-zoom-other"),
        "SwingPointsPanel.kt: scoring.installKeys(this) { isTextEditingFocus() }" to listOf(HELPER),
        "SwingSharePanel.kt: getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key, 0), action)" to listOf("thumbnail-frame"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_0, Action.FIT)" to listOf("timeline-zoom-fit"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_ADD, Action.IN)" to listOf("timeline-zoom-other"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_EQUALS, Action.IN)" to listOf("timeline-zoom-in"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_EQUALS, Action.IN, shift = true)" to listOf("timeline-zoom-other"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_MINUS, Action.OUT)" to listOf("timeline-zoom-out"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_NUMPAD0, Action.FIT)" to listOf("timeline-zoom-other"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_PLUS, Action.IN)" to listOf("timeline-zoom-other"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_PLUS, Action.IN, shift = true)" to listOf("timeline-zoom-other"),
        "TimelineZoomKeys.kt: key(KeyEvent.VK_SUBTRACT, Action.OUT)" to listOf("timeline-zoom-other"),
        "TrimEditor.kt: bind(AppShortcuts.LEFT.keyStroke, \"\$prefix.seekBack\") { seek(-1_000) }" to listOf("range-seek", "adjust-seek"),
        "TrimEditor.kt: bind(AppShortcuts.PLAY_PAUSE.keyStroke, \"\$prefix.playPause\") { actions.togglePlay() }" to listOf("range-play", "adjust-play"),
        "TrimEditor.kt: bind(AppShortcuts.RIGHT.keyStroke, \"\$prefix.seekForward\") { seek(1_000) }" to listOf("range-seek", "adjust-seek"),
        "TrimEditor.kt: bind(AppShortcuts.SHIFT_LEFT.keyStroke, \"\$prefix.seekBackFast\") { seek(-5_000) }" to listOf("range-seek-long", "adjust-seek-long"),
        "TrimEditor.kt: bind(AppShortcuts.SHIFT_RIGHT.keyStroke, \"\$prefix.seekForwardFast\") { seek(5_000) }" to listOf("range-seek-long", "adjust-seek-long"),
        "TrimEditor.kt: target.getInputMap(condition).put(KeyStroke.getKeyStroke(keyStroke), actionName)" to listOf(HELPER),
        "WhatsNewDialog.kt: DialogKit.onEscape(this) { this@WhatsNewDialog.hide() }" to listOf("dialog-whats-new-esc"),
    )

    /** True for a site of a helper function. */
    fun isHelper(rows: List<String>) = rows == listOf(HELPER)

    /**
     * The keys that a Help page names, and the code does not have on that page. Empty since the Help fix of B-88: the
     * Transform Help named arrow keys that move the crop rectangle, and the app has no such keys (G1).
     */
    val HELP_WITHOUT_CODE: Map<HelpPage, Set<String>> = emptyMap()
}
