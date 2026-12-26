package org.litvin.ui.flow.hotkeys

import org.litvin.ui.commons.AppShortcuts
import org.litvin.media.MediaScreen
import org.litvin.media.MediaScreen.ADJUST_VIDEO
import org.litvin.media.MediaScreen.EXPORT_PREVIEW
import org.litvin.media.MediaScreen.POINTS
import org.litvin.media.MediaScreen.REPLAY_EDITOR
import org.litvin.media.MediaScreen.SHARE
import java.time.Duration

/**
 * B-88 part 2: the checks of the hotkeys, as data. The Hotkeys*UiFlowIT classes run the plans with key events to the
 * real focus owner (KeyEventSwingDriver).
 * HotkeyInventoryTest checks that each row of the inventory has a check here, or a reason in its `noRobot` field.
 */
internal object HotkeyRobotChecks {
    /** The row id of a check that is not a hotkey, for example text in a text field. */
    const val TEXT = "(text)"

    private fun key(rowId: String, stroke: String, effect: Effect) = KeyCheck(rowId, stroke, effect)

    // ---- Effects that the plans use more than one time ----

    private fun toggle(screen: MediaScreen) = Effects.toggle(screen)

    private fun seeks(rowShort: String, rowLong: String, screen: MediaScreen, short: Long = 1_000, long: Long = 5_000) = listOf(
        key(rowShort, "LEFT", Effects.seek(screen, -short)),
        key(rowShort, "RIGHT", Effects.seek(screen, short)),
        key(rowLong, "shift LEFT", Effects.seek(screen, -long)),
        key(rowLong, "shift RIGHT", Effects.seek(screen, long)),
    )

    private val help = key("help-key", "F1", MoreEffects.helpOpens())

    private fun nav(swing: HotkeySwing, button: String, shows: String) {
        swing.click(button)
        swing.require(shows)
    }

    /** A sidebar click on another tab, and then on [button]. */
    private fun returnFrom(other: String, otherShows: String, button: String, shows: String) =
        Arrival("a sidebar click from $other") { swing ->
            if (otherShows == "stats-table") {
                // With no counted points, the Statistics tab shows its empty view in place of the table
                swing.click(other)
                check(swing.waitFor { swing.isShowing("stats-table") || swing.isShowing("stats-empty") }) { "the Statistics tab does not show" }
            } else {
                nav(swing, other, otherShows)
            }
            nav(swing, button, shows)
        }

    private val helpClosed = { shows: String ->
        Arrival("the Help window closed with Esc") { swing ->
            swing.press("F1")
            swing.require("help-content")
            swing.requireFocusInWindowOf("help-content")
            swing.press("ESCAPE")
            swing.require("help-content", showing = false)
            swing.require(shows)
        }
    }

    /** The playhead of the Points tab moves to [ms]. */
    private fun at(swing: HotkeySwing, ms: Long) {
        swing.seekPlayer(POINTS, ms)
        check(swing.waitFor { swing.positionMs(POINTS) == ms }) { "the Points playhead did not move to $ms" }
    }

    private fun count(swing: HotkeySwing) = swing.text("points-point-count")

    /** Starts a point at 7 s with Enter, and moves the playhead to its end. */
    private fun pending(swing: HotkeySwing) {
        at(swing, 7_000)
        val label = swing.text("points-current-point-label")
        swing.press("ENTER")
        check(swing.waitFor { swing.text("points-current-point-label") != label }) {
            "Enter did not start a point; label '$label'; focus: ${swing.focusOwner()}; windows ${swing.windowNames()}"
        }
        at(swing, 7_400)
    }

    /** Deletes the point at the playhead with the Delete key and a yes in the question. */
    private fun deleteAt(swing: HotkeySwing, countBefore: String?) {
        swing.context.dialogs.answerNextConfirmation(true)
        swing.press("DELETE")
        check(swing.waitFor { count(swing) == countBefore }) { "Delete did not remove the new point: ${count(swing)}" }
    }

    /** The key ends the pending point: the number of points changes. The undo deletes the new point. */
    /**
     * [ace]: the key is the ace of one player, and only the server can make an ace. When the key does not end the
     * point, the check presses S (the other player serves) and the key again.
     */
    private fun endsPoint(escapeAfter: Boolean = false, ace: String? = null) = Effect { swing ->
        val before = count(swing)
        pending(swing)
        if (ace != null) {
            swing.press(ace)
            if (!swing.waitFor(Duration.ofSeconds(1)) { count(swing) != before }) {
                swing.press("S")
                swing.press(ace)
            }
        }
        Expectation("the point count changes from '$before'", { count(swing) != before }, { "'${count(swing)}'" }, press = ace == null, undo = {
            // An ending can ask the kind of the error. Esc closes the question.
            if (escapeAfter) swing.press("ESCAPE")
            deleteAt(swing, before)
        }, cleanup = {
            // A pending point that the key did not end stops the next checks: Esc cancels it
            if (count(swing) == before) repeat(2) { swing.press("ESCAPE") }
        })
    }

    // ---- The Points tab (exportReadyProject: point-1 0.5–2.5 s, favorite; point-2 4–6 s) ----

    private val pointsKeys: List<KeyCheck> = listOf(
        key("points-play", "SPACE", toggle(POINTS)),
    ) + seeks("points-seek", "points-seek-long", POINTS) + listOf(
        key("points-speed", "UP", Effects.call(POINTS, "set-rate") { it.press("DOWN") }.withSetup { it.click("fake-media-points") }),
        key("points-speed", "DOWN", Effects.call(POINTS, "set-rate") { it.press("UP") }.withSetup { it.click("fake-media-points") }),
        key("points-frame-step", "F", Effects.selectionToggles("points-frame-step", "F")),
        key("points-favorite", "A", Effects.textChanges("points-favorite-count") { it.press("A") }.withSetup { at(it, 4_500) }),
        key("points-switch-serve", "S", MoreEffects.tooltipChanges("points-serve") { it.press("S") }),
        // R and Shift+R play the next and the previous point: the player goes to the start of that point
        key("points-next", "R", Effects.call(POINTS, "seek").withSetup { at(it, 1_000) }),
        key("points-previous", "shift R", Effects.call(POINTS, "seek").withSetup { at(it, 7_000) }),
        key("points-start", "ENTER", Effects.textChanges("points-current-point-label") { it.press("ESCAPE") }.withSetup { at(it, 7_000) }),
        key("points-start-c", "C", Effects.textChanges("points-current-point-label") { it.press("ESCAPE") }.withSetup { at(it, 7_000) }),
        key("points-cancel", "ESCAPE", Effect { swing ->
            pending(swing)
            Effects.textChanges("points-current-point-label").start(swing)
        }),
        key("points-score", "Q", endsPoint()),
        key("points-score", "W", endsPoint()),
        key("points-score", "E", endsPoint()),
        key("points-delete", AppShortcuts.DELETE.keyStroke, Effect { swing ->
            val before = count(swing)
            pending(swing)
            swing.press("Q")
            check(swing.waitFor { count(swing) != before }) { "Q did not end the point" }
            val withPoint = count(swing)
            swing.context.dialogs.answerNextConfirmation(true)
            Expectation("the point count changes from '$withPoint' back to '$before'", { count(swing) == before }, { "'${count(swing)}'" })
        }),
        help,
    )


    private val pointsProbes = listOf(
        key("points-play", "SPACE", toggle(POINTS)),
        key("points-seek", "LEFT", Effects.seek(POINTS, -1_000)),
        key("points-seek-long", "shift RIGHT", Effects.seek(POINTS, 5_000)),
    )

    val points = ScreenPlan(
        screen = "Points",
        arrivals = listOf(
            Arrival("the open of the project") { swing ->
                org.litvin.ui.flow.screens.ApplicationScreen(swing.context).projects.open().openRecent(swing.project!!.manifest.id)
                swing.require("points-point-start")
            },
            returnFrom("nav-stats", "stats-table", "nav-points", "points-point-start"),
            returnFrom("nav-projects", "projects-import-match", "nav-points", "points-point-start"),
            Arrival("the Score settings dialog closed with Esc") { swing ->
                swing.click("points-score-settings")
                swing.require("score-settings-dialog")
                swing.press("ESCAPE")
                swing.require("score-settings-dialog", showing = false)
            },
            helpClosed("points-point-start"),
            Arrival("the replay editor closed with Enter") { swing ->
                openReplay(swing)
                swing.press("ENTER")
                swing.require("replay-editor", showing = false)
            },
        ),
        keys = pointsKeys,
        actions = listOf(
            UsualAction("a click on the video") { it.click("fake-media-points") },
            UsualAction("a click on Play") { swing ->
                swing.click("points-play-pause")
                swing.click("points-play-pause")
            },
            UsualAction("a click on the seek button +1 s") { it.click("points-seek-forward-1s") },
            UsualAction("two clicks on the Frame step switch") { swing ->
                swing.click("points-frame-step")
                swing.click("points-frame-step")
            },
            UsualAction("a click on the button of player 1") { swing ->
                at(swing, 4_500)
                swing.click("points-player-1-point")
            },
        ),
        probes = pointsProbes,
    )

    /** A modal dialog over the Points tab: no key of the tab may run. Esc or Enter closes the dialog. */
    private fun pointsDialog(title: String, opener: String, dialog: String, rowId: String, closeKey: String, setup: (HotkeySwing) -> Unit = {}) = ScreenPlan(
        screen = "Points with the $title dialog open",
        arrivals = listOf(Arrival("a click on $opener") { swing ->
            setup(swing)
            swing.click(opener)
            swing.require(dialog)
        }),
        // Space can press the focused button of the dialog and close it, as in all Swing dialogs. So Space is the last
        // key before the close key, and the close key opens the dialog again when Space closed it.
        keys = listOf(
            key(TEXT, "RIGHT", Effects.nothing(POINTS, "points-point-count")),
            key(TEXT, "Q", Effects.nothing(POINTS, "points-point-count")),
            key(TEXT, "SPACE", Effects.nothing(POINTS, "points-point-count")),
            key(rowId, closeKey, Effects.showing(dialog, showing = false).withSetup { swing ->
                if (!swing.isShowing(dialog)) {
                    setup(swing)
                    swing.click(opener)
                    swing.require(dialog)
                }
            }),
        ),
    )

    /** R selects the next point. Override score needs a selected point. */
    private fun selectPoint(swing: HotkeySwing) {
        if (swing.isEnabled("points-override-score")) return
        at(swing, 1_000)
        swing.press("R")
        check(swing.waitFor { swing.isEnabled("points-override-score") }) { "R did not select a point" }
    }

    val pointsDialogs: List<ScreenPlan> = listOf(
        pointsDialog("Score settings", "points-score-settings", "score-settings-dialog", "dialog-score-keys", "ESCAPE"),
        pointsDialog("Score settings", "points-score-settings", "score-settings-dialog", "dialog-score-keys", "ENTER"),
        pointsDialog("Scoreboard settings", "points-scoreboard-style", "scoreboard-settings-dialog", "dialog-score-keys", "ESCAPE"),
        pointsDialog("Scoreboard settings", "points-scoreboard-style", "scoreboard-settings-dialog", "dialog-score-keys", "ENTER"),
        pointsDialog("Override score", "points-override-score", "override-score-dialog", "dialog-score-keys", "ESCAPE") { selectPoint(it) },
        pointsDialog("Override score", "points-override-score", "override-score-dialog", "dialog-score-keys", "ENTER") { selectPoint(it) },
        // No Edit point dialog: its button shows only while the mouse is over the row. The Comment dialog checks the
        // same keys (dialog-point-keys).
        ScreenPlan(
            screen = "Points with the Comment dialog open",
            arrivals = listOf(Arrival("a click on Add comment") { swing ->
                at(swing, 8_000)
                swing.click("points-add-comment")
                swing.require("points-comment-save")
            }),
            keys = listOf(
                key(TEXT, "DELETE", MoreEffects.typedAsText("points-comment-text", "qwe ac 1", POINTS, "points-point-count")),
                key(TEXT, "SPACE", Effects.nothing(POINTS, "points-point-count")),
                key("dialog-point-keys", "ENTER", Effects.showing("points-comment-save", showing = false).withSetup { it.click("points-comment-duration") }),
            ),
        ),
        ScreenPlan(
            screen = "Points with the Comment dialog open",
            arrivals = listOf(Arrival("a second click on Add comment") { swing ->
                at(swing, 9_000)
                swing.click("points-add-comment")
                swing.require("points-comment-save")
            }),
            keys = listOf(key("dialog-point-keys", "ESCAPE", Effects.showing("points-comment-save", showing = false))),
        ),
        ScreenPlan(
            screen = "Points with the Comment dialog open",
            arrivals = listOf(Arrival("a third click on Add comment") { swing ->
                at(swing, 9_500)
                swing.click("points-add-comment")
                swing.require("points-comment-save")
            }),
            keys = listOf(
                key("dialog-color-picker-keys", "ENTER", Effect { swing ->
                    swing.click("points-comment-color")
                    swing.require("color-picker")
                    Expectation("color-picker hides", { !swing.isShowing("color-picker") }, { "showing=${swing.isShowing("color-picker")}" },
                        cleanup = {
                            if (swing.isShowing("color-picker")) swing.click("color-picker-cancel")
                            if (swing.isShowing("points-comment-save")) swing.press("ESCAPE")
                        })
                }),
            ),
        ),
    )

    // ---- The replay editor (opened from the Points tab with the playhead in point-1) ----

    private fun openReplay(swing: HotkeySwing) {
        at(swing, 1_000)
        swing.click("points-replay")
        swing.require("replay-editor")
    }

    /** Moves the playhead of the replay editor, so that "start here" and "end here" change a time. */
    private fun replayNudge(swing: HotkeySwing) {
        val ms = swing.positionMs(REPLAY_EDITOR)
        swing.seekPlayer(REPLAY_EDITOR, ms + 300)
        swing.waitFor { swing.positionMs(REPLAY_EDITOR) == ms + 300 }
    }

    val replayEditor: List<ScreenPlan> = listOf(
        ScreenPlan(
            screen = "Replay editor",
            arrivals = listOf(Arrival("a click on Replay of the Points tab") { openReplay(it) }),
            keys = listOf(
                key("replay-preview", "SPACE", Effects.textChanges("replay-preview") { it.press("SPACE") }),
                key("replay-step", "LEFT", Effects.call(REPLAY_EDITOR, "seek")),
                key("replay-step", "RIGHT", Effects.call(REPLAY_EDITOR, "seek")),
                key("replay-step-long", "shift LEFT", Effects.call(REPLAY_EDITOR, "seek")),
                key("replay-step-long", "shift RIGHT", Effects.call(REPLAY_EDITOR, "seek")),
                key("replay-marks", "O", Effects.textChanges("replay-end").withSetup { replayNudge(it) }),
                key("replay-marks", "I", Effects.textChanges("replay-start").withSetup { swing ->
                    swing.seekPlayer(REPLAY_EDITOR, swing.positionMs(REPLAY_EDITOR) - 300)
                }),
                key(TEXT, "DELETE", MoreEffects.typedAsText("replay-label", "iof 1", REPLAY_EDITOR, "replay-start", "replay-end")),
                key("replay-marks", "F", Effect { swing ->
                    // The label field has the focus after the text check. A click on the video takes it.
                    swing.click("fake-media-replay_editor")
                    val before = swing.isSelected("replay-freeze-on")
                    Expectation("replay-freeze-on is selected", { swing.isSelected("replay-freeze-on") == true && before != true },
                        { "before=$before, now=${swing.isSelected("replay-freeze-on")}" })
                }),
                key("replay-delete-comment", "DELETE", Effect { swing ->
                    swing.click("replay-comment-add")
                    swing.require("replay-comment-save")
                    // A comment needs a text before Enter saves it
                    swing.context.driver.setText("replay-comment-text", "A replay comment")
                    swing.click("replay-comment-duration")
                    swing.press("ENTER")
                    if (!swing.waitFor { !swing.isShowing("replay-comment-save") }) {
                        swing.press("ESCAPE")
                        error("Enter did not save the comment of the replay editor")
                    }
                    check(swing.waitFor { swing.namesStartingWith("replay-comment-row-").isNotEmpty() }) { "no comment row" }
                    // The new comment is selected: a click on its row would select no comment
                    val row = swing.namesStartingWith("replay-comment-row-").first()
                    Expectation("the comment row $row hides", { !swing.isShowing(row) }, { swing.namesStartingWith("replay-comment-row-").toString() })
                }),
                key("replay-save", "ENTER", Effects.showing("replay-editor", showing = false)),
            ),
        ),
        ScreenPlan(
            screen = "Replay editor",
            arrivals = listOf(Arrival("a second click on Replay of the Points tab") { openReplay(it) }),
            keys = listOf(
                // Esc closes the editor, or asks about the changes in a message dialog
                key("replay-cancel", "ESCAPE", MoreEffects.anyOf(
                    "the replay editor closes, or a question about the changes shows",
                    { !it.isShowing("replay-editor") }, { it.isShowing("message-dialog") },
                )),
                key("dialog-message-keys", "ESCAPE", Effect { swing ->
                    if (!swing.isShowing("message-dialog")) {
                        Expectation("(the editor closed with no question)", { true }, press = false)
                    } else {
                        Expectation("the question closes", { !swing.isShowing("message-dialog") }, { "windows ${swing.windowNames()}" })
                    }
                }),
                key("replay-save", "ENTER", Effect { swing ->
                    if (!swing.isShowing("replay-editor")) Expectation("(the editor is closed)", { true }, press = false)
                    else Expectation("the replay editor closes", { !swing.isShowing("replay-editor") })
                }),
            ),
        ),
    )

    // ---- The Colors & Transform tab ----

    private val adjustKeys = listOf(key("adjust-play", "SPACE", toggle(ADJUST_VIDEO))) + seeks("adjust-seek", "adjust-seek-long", ADJUST_VIDEO) + help

    val adjust = ScreenPlan(
        screen = "Colors & Transform",
        arrivals = listOf(
            Arrival("a sidebar click from Points") { nav(it, "nav-adjust-video", "adjust-root") },
            Arrival("a click on the sub-tab Colors") { nav(it, "adjust-section-colors", "colors-brightness") },
            Arrival("a click on the sub-tab Transform") { nav(it, "adjust-section-transform", "crop-zoom") },
            Arrival("a click on the sub-tab Trim") { nav(it, "adjust-section-trim", "trim-panel") },
            returnFrom("nav-stats", "stats-table", "nav-adjust-video", "adjust-root"),
            helpClosed("adjust-root"),
        ),
        keys = adjustKeys,
        actions = listOf(
            UsualAction("a click on the video") { it.click("fake-media-adjust_video") },
            UsualAction("a click on Reset all of Trim") { swing -> nav(swing, "adjust-section-trim", "trim-reset"); swing.click("trim-reset") },
            UsualAction("a click on Reset all of Colors") { swing -> nav(swing, "adjust-section-colors", "colors-reset"); swing.click("colors-reset") },
            UsualAction("Enter in the value field of Brightness") { swing ->
                nav(swing, "adjust-section-colors", "colors-brightness-value")
                swing.click("colors-brightness-value")
                swing.press("ENTER")
            },
        ),
        probes = listOf(key("adjust-play", "SPACE", toggle(ADJUST_VIDEO)), key("adjust-seek", "LEFT", Effects.seek(ADJUST_VIDEO, -1_000)),
            key("adjust-seek-long", "shift RIGHT", Effects.seek(ADJUST_VIDEO, 5_000))),
    )

    val sliderField = ScreenPlan(
        screen = "The value field of Brightness",
        arrivals = listOf(Arrival("a click in the field") { swing ->
            nav(swing, "adjust-section-colors", "colors-brightness-value")
            swing.click("colors-brightness-value")
        }),
        keys = listOf(
            key("slider-field-step", "UP", Effects.textChanges("colors-brightness-value") { it.press("DOWN") }),
            key("slider-field-step", "DOWN", Effects.textChanges("colors-brightness-value") { it.press("UP") }),
            // Space types a space into the field (SliderValueRow), but it must not play the video
            key("slider-field-space", "SPACE", Effects.nothing(ADJUST_VIDEO)),
        ),
    )

    // ---- The Thumbnail tab ----

    /**
     * Left and Right move the moment of the thumbnail one frame: the time under the frame changes. The setup first
     * clicks the other frame button, so that the moment is not at the end of the point.
     */
    /** The moment and the point of the Thumbnail tab, read from its private fields. For the failure reports. */
    private fun sharePanelState(swing: HotkeySwing): String = runCatching {
        swing.onEdt {
            val panel = swing.find("share-panel") ?: return@onEdt "no share-panel"
            fun field(name: String) = panel.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(panel)
            "settings ${field("settings")}; project ${field("project")?.let { "set" } ?: "null"}"
        }
    }.getOrElse { "no state: $it" }

    private fun thumbnailStep(stroke: String, otherStroke: String) = key("thumbnail-frame", stroke, Effect { swing ->
        val before = swing.text("share-moment-time")
        // The time shows truncated tenths of a second, and a frame is 33 ms: four presses (132 ms) always change the
        // text. The texts after each press go into the report of a failure.
        val seen = (1..4).map { swing.press(stroke); swing.text("share-moment-time") }
        Expectation("the text of share-moment-time changes from '$before' after 4 presses", {
            swing.text("share-moment-time").let { it != null && it != before }
        }, { "texts after each press $seen; now '${swing.text("share-moment-time")}'; $stroke goes to ${swing.bindingsOf(stroke)}; ${sharePanelState(swing)}" }, cleanup = {
            // The next check starts from the same moment, also after a failure
            repeat(4) { swing.press(otherStroke) }
        }, press = false)
    })

    val thumbnail = ScreenPlan(
        screen = "Thumbnail",
        arrivals = listOf(
            Arrival("a sidebar click from Colors & Transform") { nav(it, "nav-share", "share-panel") },
            returnFrom("nav-stats", "stats-table", "nav-share", "share-panel"),
            helpClosed("share-panel"),
        ),
        keys = listOf(
            thumbnailStep("RIGHT", "LEFT"),
            thumbnailStep("LEFT", "RIGHT"),
            help,
            // The style of the thumbnail decides which text fields show: the check types into the first one
            key(TEXT, "DELETE", Effect { swing ->
                val field = swing.namesStartingWith("share-field-").first()
                val typed = MoreEffects.typedAsText(field, "qr 1", SHARE).start(swing)
                // The focus leaves the field, as after a click on the frame: a text field keeps the arrow keys
                typed.copy(cleanup = { swing.onEdt { swing.find("share-panel")?.requestFocusInWindow() } })
            }),
            key(TEXT, "LEFT", Effects.nothing(SHARE)),
        ),
        actions = listOf(
            UsualAction("a click on the next frame button") { it.click("share-frame-next") },
            UsualAction("a click on the next point button") {
                // At the last point, Next is off: then the click goes to Previous
                it.click(if (it.isEnabled("share-next-point")) "share-next-point" else "share-prev-point")
            },
        ),
        probes = listOf(
            thumbnailStep("RIGHT", "LEFT"),
            thumbnailStep("LEFT", "RIGHT"),
        ),
    )

    // ---- The Statistics tab ----

    val statistics = ScreenPlan(
        screen = "Statistics",
        arrivals = listOf(Arrival("a click in the short point field") { swing ->
            nav(swing, "nav-stats", "stats-short-point-limit-field")
            swing.click("stats-short-point-limit-field")
        }),
        keys = listOf(
            key("statistics-field-step", "UP", Effects.textChanges("stats-short-point-limit-field") { it.press("DOWN") }),
            key("statistics-field-step", "DOWN", Effects.textChanges("stats-short-point-limit-field") { it.press("UP") }),
            help,
        ),
    )

    // ---- The Export preview window ----

    val exportPreview = ScreenPlan(
        screen = "Export preview",
        arrivals = listOf(Arrival("a click on Preview of the Export tab") { swing ->
            nav(swing, "nav-export", "export-initialize")
            swing.context.driver.setSelected("export-content-points", true)
            swing.click("export-preview-open")
            swing.require("export-preview")
        }),
        keys = listOf(
            key("export-play", "SPACE", toggle(EXPORT_PREVIEW)),
            key("export-seek", "RIGHT", Effects.call(EXPORT_PREVIEW, "seek")),
            key("export-seek", "LEFT", Effects.call(EXPORT_PREVIEW, "seek")),
            key("export-seek-long", "shift RIGHT", Effects.call(EXPORT_PREVIEW, "seek")),
            key("export-seek-long", "shift LEFT", Effects.call(EXPORT_PREVIEW, "seek")),
            key("export-item", "PAGE_DOWN", Effects.call(EXPORT_PREVIEW, "seek")),
            key("export-item", "PAGE_UP", Effects.call(EXPORT_PREVIEW, "seek")),
            key("export-item", "DOWN", Effects.call(EXPORT_PREVIEW, "seek")),
            key("export-item", "UP", Effects.call(EXPORT_PREVIEW, "seek")),
            key("export-close", "ESCAPE", Effects.showing("export-preview", showing = false)),
        ),
    )

    // ---- Dialogs of the Projects tab, the feedback form and the Help ----

    private fun dialogPlan(screen: String, opener: (HotkeySwing) -> Unit, dialog: String, keys: List<KeyCheck>) = ScreenPlan(
        screen = screen,
        arrivals = listOf(Arrival("a click on its button") { swing ->
            opener(swing)
            swing.require(dialog)
        }),
        keys = keys,
    )

    private fun renameOpener(swing: HotkeySwing) {
        nav(swing, "nav-projects", "projects-current-rename")
        swing.click("projects-current-rename")
    }

    private fun deleteOpener(otherId: () -> String) = { swing: HotkeySwing ->
        nav(swing, "nav-projects", "projects-import-match")
        swing.click("projects-delete-${otherId()}")
    }

    fun dialogs(otherProjectId: () -> String): List<ScreenPlan> = listOf(
        dialogPlan("Rename project", ::renameOpener, "rename-project-dialog", listOf(
            key(TEXT, "DELETE", MoreEffects.typedAsText("rename-project-name", "Match q 1", POINTS)),
            key("dialog-project-keys", "ESCAPE", Effects.showing("rename-project-dialog", showing = false)),
        )),
        dialogPlan("Rename project", ::renameOpener, "rename-project-dialog", listOf(
            key("dialog-project-keys", "ENTER", Effects.showing("rename-project-dialog", showing = false)),
        )),
        dialogPlan("Delete project", deleteOpener(otherProjectId), "delete-project-dialog", listOf(
            key("dialog-project-keys", "ESCAPE", Effects.showing("delete-project-dialog", showing = false)),
        )),
        dialogPlan("Delete project", deleteOpener(otherProjectId), "delete-project-dialog", listOf(
            // Enter clicks Cancel: the project stays
            key("dialog-project-keys", "ENTER", MoreEffects.anyOf("the dialog closes and the project stays",
                { !it.isShowing("delete-project-dialog") && it.isShowing("projects-delete-${otherProjectId()}") })),
        )),
        dialogPlan("Feedback", { it.click("nav-feedback") }, "feedback-dialog", listOf(
            key(TEXT, "DELETE", MoreEffects.typedAsText("feedback-message", "qwe as 12", POINTS)),
            key("dialog-feedback-keys", "ESCAPE", Effects.showing("feedback-data-window", showing = false).withSetup { swing ->
                // "Show the data" needs a topic and a message
                swing.click("feedback-topic-1")
                swing.context.driver.setText("feedback-message", "A test message of the hotkey suite")
                swing.click("feedback-show-data")
                swing.require("feedback-data-window")
            }),
            key("dialog-feedback-keys", "ESCAPE", Effects.showing("feedback-dialog", showing = false)),
        )),
        // The Help of the Detect tab has the button of the intro video
        dialogPlan("Help", { it.click("nav-detect"); it.press("F1") }, "help-content", listOf(
            key("dialog-intro-keys", "ESCAPE", Effects.showing("intro-dialog", showing = false).withSetup { swing ->
                swing.click("help-detect-intro")
                swing.require("intro-dialog")
            }),
            key("dialog-intro-keys", "ENTER", Effects.showing("intro-dialog", showing = false).withSetup { swing ->
                swing.click("help-detect-intro")
                swing.require("intro-dialog")
            }),
            key("dialog-help-esc", "ESCAPE", Effects.showing("help-content", showing = false)),
        )),
    )

    // ---- The Detect wizard (emptyProject) ----

    private val rangeKeys = listOf(key("range-play", "SPACE", toggle(REPLAY_EDITOR))) + seeks("range-seek", "range-seek-long", REPLAY_EDITOR) + help

    /** NOTICE, then Next: the computer check must end before Next is enabled. */
    private fun noticeNext(swing: HotkeySwing) {
        swing.require("detect-notice-card")
        swing.click("detect-next", timeout = Duration.ofSeconds(60))
        swing.require("detect-range-page")
    }

    val detectRange = ScreenPlan(
        screen = "Detect range step",
        arrivals = listOf(
            Arrival("Next from the notice step") { swing ->
                nav(swing, "nav-detect", "detect-notice-card")
                noticeNext(swing)
            },
            Arrival("Back from the players step") { swing ->
                swing.click("detect-next")
                swing.require("detect-players-card")
                swing.click("detect-back")
                swing.require("detect-range-page")
            },
            returnFrom("nav-stats", "stats-table", "nav-detect", "detect-range-page"),
            helpClosed("detect-range-page"),
        ),
        keys = rangeKeys,
        actions = listOf(UsualAction("a click on the video") { it.click("fake-media-replay_editor") }),
        probes = listOf(key("range-play", "SPACE", toggle(REPLAY_EDITOR)), key("range-seek", "LEFT", Effects.seek(REPLAY_EDITOR, -1_000)),
            key("range-seek-long", "shift RIGHT", Effects.seek(REPLAY_EDITOR, 5_000))),
    )

    val detectOptions = ScreenPlan(
        screen = "Detect players step",
        arrivals = listOf(Arrival("Next from the range step, and a click on the head of More options") { swing ->
            swing.click("detect-next")
            swing.require("detect-players-card")
            swing.click("detect-options-head")
        }),
        keys = listOf(
            key("options-toggle", "ENTER", MoreEffects.showingToggles("detect-pad-before", "ENTER")),
            help,
        ),
    )

    // ---- The review of the Detect tab (detectedProject: 3 points, 2 to review) ----

    /** The review keeps the player in the range of the point, so a seek can stop at the end of the range. */
    private fun reviewSeek(delta: Long) = Effects.seek(REPLAY_EDITOR, delta, clamped = true)

    private val reviewKeys = listOf(
        key("review-play", "SPACE", toggle(REPLAY_EDITOR)),
        key("review-seek", "LEFT", reviewSeek(-1_000)), key("review-seek", "RIGHT", reviewSeek(1_000)),
        key("review-seek-long", "shift LEFT", reviewSeek(-5_000)), key("review-seek-long", "shift RIGHT", reviewSeek(5_000)),
    ) + listOf(
        key("review-speed", "UP", Effects.call(REPLAY_EDITOR, "set-rate") { it.press("DOWN") }),
        key("review-speed", "DOWN", Effects.call(REPLAY_EDITOR, "set-rate") { it.press("UP") }),
        key("review-frame-step", "F", Effects.selectionToggles("points-frame-step", "F")),
        // Shift+R plays the previous point: the setup selects the last row, so that a previous point exists
        key("review-previous", "shift R", Effects.call(REPLAY_EDITOR, "play").withSetup { swing ->
            swing.onEdt {
                val list = swing.find("review-list") as javax.swing.JList<*>
                list.selectedIndex = list.model.size - 1
            }
            swing.waitFor(Duration.ofMillis(300)) { false }
        }),
        key("review-score", "Q", MoreEffects.outcomesChange()),
        key("review-score", "E", MoreEffects.outcomesChange()),
        key("review-score", "W", MoreEffects.outcomesChange()),
        key("review-switch-serve", "S", MoreEffects.tooltipChanges("points-serve") { it.press("S") }),
        key("review-favorite", "A", MoreEffects.favoritesChange { it.press("A") }),
        help,
    )

    val review = ScreenPlan(
        screen = "Detect review",
        arrivals = listOf(
            Arrival("a click on Continue review") { swing ->
                swing.require("detect-earlier-card")
                swing.click("detect-earlier-review-open")
                swing.require("review-list")
            },
            returnFrom("nav-stats", "stats-table", "nav-detect", "review-list"),
            helpClosed("review-list"),
        ),
        keys = reviewKeys,
        actions = listOf(
            UsualAction("a click on the video") { it.click("fake-media-replay_editor") },
            UsualAction("a click on Play") { it.click("points-play-pause") },
        ),
        probes = listOf(key("review-play", "SPACE", toggle(REPLAY_EDITOR)), key("review-seek", "LEFT", reviewSeek(-1_000)),
            key("review-seek-long", "shift RIGHT", reviewSeek(5_000))),
    )

    private fun message() = Effects.textChanges("review-message")

    /** The keys that change the points of the review. They run one time, in this order. */
    val reviewEdits = ScreenPlan(
        screen = "Detect review",
        arrivals = listOf(returnFrom("nav-stats", "stats-table", "nav-detect", "review-list")),
        keys = listOf(
            key("review-add-after", "N", message()),
            // The keys of the system: Cmd+Z and Backspace on macOS
            key("review-undo", AppShortcuts.UNDO.keyStroke, message()),
            key("review-delete", AppShortcuts.DELETE.keyStroke, message()),
            key("review-undo", AppShortcuts.UNDO.keyStroke, message()),
            key("review-next-gap", "G", message()),
            // I and O make the point longer: a start before the old start, then an end after the old end. Odd offsets:
            // a new bound that is the same as the old bound changes nothing, and a very short point is not correct.
            key("review-start-here", "I", MoreEffects.boundsChange { swing ->
                swing.seekPlayer(REPLAY_EDITOR, (swing.positionMs(REPLAY_EDITOR) - 300).coerceAtLeast(0))
                swing.waitFor(Duration.ofMillis(500)) { false }
            }),
            key("review-end-here", "O", MoreEffects.boundsChange { swing ->
                swing.seekPlayer(REPLAY_EDITOR, swing.positionMs(REPLAY_EDITOR) + 1_700)
                swing.waitFor(Duration.ofMillis(500)) { false }
            }),
            // R accepts the selected point and plays the next open point. An accepted point does not change the count.
            key("review-accept", "R", Effect { swing ->
                val before = swing.text("review-count")
                val from = swing.calls.size
                Expectation("the count changes from '$before', or the next point plays", {
                    swing.text("review-count") != before || swing.callsSince(from, REPLAY_EDITOR).any { it.action == "play" }
                }, { "count '${swing.text("review-count")}'; calls ${swing.callsSince(from, REPLAY_EDITOR)}" })
            }),
            key("review-close", "ESCAPE", MoreEffects.anyOf("the review closes and the Points tab shows",
                { !it.isShowing("review-list") }, tab = "nav-points")),
        ),
    )

    /** The question on the first visit of the Points tab, and Enter on the last open point of the review. */
    val reviewEnd: List<ScreenPlan> = listOf(
        ScreenPlan(
            screen = "Points with the review question",
            arrivals = listOf(Arrival("the first visit of the Points tab") { swing ->
                if (!swing.isShowing("review-incomplete-dialog")) nav(swing, "nav-points", "review-incomplete-dialog")
            }),
            // No Space check here: Space presses the focused button of a dialog, as in all Swing dialogs
            keys = listOf(
                key("dialog-review-incomplete-keys", "ESCAPE", Effects.showing("review-incomplete-dialog", showing = false)),
            ),
        ),
        ScreenPlan(
            screen = "Detect review",
            arrivals = listOf(Arrival("a sidebar click, and a click on Continue review") { swing ->
                // The end of the review in the plan before can open the rating question. Esc closes it.
                if (swing.isShowing("rating-dialog")) {
                    swing.press("ESCAPE")
                    check(swing.waitFor { !swing.isShowing("rating-dialog") }) { "Esc did not close the rating question" }
                }
                nav(swing, "nav-detect", "detect-earlier-review-open")
                swing.click("detect-earlier-review-open")
                swing.require("review-list")
            }),
            keys = listOf(
                key("review-accept-enter", "ENTER", Effect { swing ->
                    val before = swing.text("review-count")
                    Expectation(
                        "the count changes from '$before', or the review of the last point ends",
                        { !swing.isShowing("review-list") || swing.text("review-count") != before },
                        { "count '${swing.text("review-count")}'; windows ${swing.windowNames()}" },
                    )
                }),
            ),
        ),
    )

    // ---- Advanced scoring (the paid edition) ----

    val advanced = ScreenPlan(
        screen = "Points in advanced scoring",
        arrivals = listOf(
            Arrival("the open of the project") { swing ->
                org.litvin.ui.flow.screens.ApplicationScreen(swing.context).projects.open().openRecent(swing.project!!.manifest.id)
                swing.require("points-point-start")
            },
            returnFrom("nav-stats", "stats-table", "nav-points", "points-point-start"),
        ),
        keys = listOf("1", "2", "3", "4", "7", "8", "9", "0").map { key("points-endings", it, endsPoint(escapeAfter = true, ace = it.takeIf { it == "4" || it == "7" })) } + listOf(
            key("points-unreturned", "Z", endsPoint(escapeAfter = true)),
            key("points-fault", "X", MoreEffects.labelEnds()),
            key("points-let", "L", MoreEffects.labelEnds()),
        ),
    )

    // ---- The dialogs that are new or changed in 2.1.0. The test opens them as the app does, over the app window. ----

    private fun appFrame(): java.awt.Window =
        java.awt.Window.getWindows().first { it.name == "app-frame" && it.isShowing }

    private fun openLater(swing: HotkeySwing, dialog: String, open: (java.awt.Window) -> Unit) {
        // The dialogs are modal: setVisible returns only when they close, so they open after this call
        javax.swing.SwingUtilities.invokeLater { open(appFrame()) }
        swing.require(dialog)
    }

    val newDialogs: List<ScreenPlan> = listOf(
        ScreenPlan(
            screen = "Rating request",
            arrivals = listOf(Arrival("the request after the first review") { swing ->
                openLater(swing, "rating-dialog") { frame ->
                    org.litvin.ui.feedback.RatingDialog(frame, "author@example.com", "test", "") { _, _ -> }.isVisible = true
                }
            }),
            keys = listOf(
                // A digit gives the stars, and the form shows the rest of its parts
                key("dialog-rating-keys", "4", Effects.showing("rating-send")),
                key("dialog-rating-keys", "ESCAPE", Effects.showing("rating-dialog", showing = false)),
            ),
        ),
        ScreenPlan(
            screen = "Poor detection",
            arrivals = listOf(Arrival("the window after a poor detection") { swing ->
                openLater(swing, "poor-dialog") { frame ->
                    val facts = org.litvin.ui.tabs.points.detect.PoorDetection.Facts(
                        org.litvin.ui.tabs.points.detect.PoorDetection.Moment.REVIEWED, points = 3, rangeSeconds = 600,
                    )
                    org.litvin.ui.feedback.PoorDetectionDialog(frame, facts, "", showStop = false) { _, _, _ -> }.isVisible = true
                }
            }),
            keys = listOf(
                key(TEXT, "SPACE", Effects.nothing(POINTS, "points-point-count")),
                key("dialog-poor-detection-esc", "ESCAPE", Effects.showing("poor-dialog", showing = false)),
            ),
        ),
    )

    /** All plans. The test of the inventory reads the row ids. */
    val ALL: List<ScreenPlan> = listOf(points) + pointsDialogs + replayEditor + listOf(adjust, sliderField, thumbnail, statistics, exportPreview) +
        dialogs { "" } + newDialogs + listOf(detectRange, detectOptions, review, reviewEdits) + reviewEnd + advanced

    /** The rows of the inventory that a robot check presses. */
    val ROW_IDS: Set<String> = ALL.flatMap { plan -> (plan.keys + plan.probes).map { it.rowId } }.toSet() - TEXT
}

/** Runs [setup] before the effect reads the state. */
internal fun Effect.withSetup(setup: (HotkeySwing) -> Unit) = Effect { swing ->
    setup(swing)
    start(swing)
}
