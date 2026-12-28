package org.litvin.ui.flow.hotkeys

import org.litvin.media.MediaScreen
import java.time.Duration

/**
 * The expected effect of one key press. [start] runs before the press: it reads the state and returns the check.
 */
internal fun interface Effect {
    fun start(swing: HotkeySwing): Expectation
}

/**
 * @property description the effect in words, for the failure text.
 * @property met true when the effect happened.
 * @property actual the state for the failure text.
 * @property undo puts the screen back after a met effect, so that the next key starts from the same state.
 * @property tab the sidebar button of the tab after the key. Null: the open tab must not change.
 * @property press false when the check found that the key does not apply now. Then the runner does not press it.
 */
internal data class Expectation(
    val description: String,
    val met: () -> Boolean,
    val actual: () -> String = { "" },
    val undo: () -> Unit = {},
    val tab: String? = null,
    val press: Boolean = true,
    /** Runs after the check, also when the effect did not come: it closes what the check opened. */
    val cleanup: () -> Unit = {},
)

/** One key of a row of the inventory, and its effect on a screen. */
internal data class KeyCheck(val rowId: String, val stroke: String, val effect: Effect)

/** A way to arrive on the screen: a sidebar click, Next, Back, the return from another tab, a closed dialog. */
internal data class Arrival(val name: String, val go: (HotkeySwing) -> Unit)

/** A usual action on the screen. After it, the probe keys of the screen must work again. */
internal data class UsualAction(val name: String, val run: (HotkeySwing) -> Unit)

/**
 * The plan of one screen. The runner does each arrival, and after it presses each key of [keys]. After each usual
 * action, it presses the keys of [probes] again.
 */
internal data class ScreenPlan(
    val screen: String,
    val arrivals: List<Arrival>,
    val keys: List<KeyCheck>,
    val actions: List<UsualAction> = emptyList(),
    val probes: List<KeyCheck> = keys.take(3),
)

/**
 * A known app fault: the check with this label fails now. The runner reports it, and fails when the check passes,
 * so that the entry goes away with the fix.
 */
/**
 * A fault of the app that the suite knows. [onMac] and [onWindows] tell the systems where the fault occurs: the look
 * and feel and the focus rules differ, so a check can pass on one system and fail on the other.
 */
private val IS_MAC = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

internal data class KnownFault(val label: String, val fault: String, val onMac: Boolean = true, val onWindows: Boolean = true) {
    val here: Boolean get() = if (IS_MAC) onMac else onWindows
}

/**
 * Runs the plans and collects the failures. One failure does not stop the other checks. With [basic], the runner
 * presses only the probe keys (Space and the seek keys) after each arrival and each usual action: this is the kind of
 * fault that the user found (B-88).
 */
internal class HotkeyRunner(
    private val swing: HotkeySwing,
    private val knownFaults: List<KnownFault> = emptyList(),
    private val basic: Boolean = false,
) {
    private val failures = mutableListOf<String>()
    private val failedLabels = mutableSetOf<String>()
    /** The labels of all checks that ran. A known fault counts as fixed only when its check ran and passed. */
    private val ranLabels = mutableSetOf<String>()
    private var checks = 0

    fun run(plan: ScreenPlan) {
        for (arrival in plan.arrivals) {
            val where = "${plan.screen} after ${arrival.name}"
            if (!attempt("$where: arrive") { arrival.go(swing) }) continue
            checkFocus(where)
            (if (basic) plan.probes else plan.keys).forEach { check(where, it) }
            for (action in plan.actions) {
                val afterAction = "$where, then ${action.name}"
                if (!attempt("$afterAction: action") { action.run(swing) }) continue
                checkFocus(afterAction)
                plan.probes.forEach { check(afterAction, it) }
            }
        }
    }

    /** A check that is not a key press, for example "the letters are text in a text field". */
    fun expect(label: String, effect: Effect, action: () -> Unit) {
        checks++
        val tab = swing.openTab()
        val expectation = effect.start(swing)
        action()
        result(label, expectation, tab)
    }

    /** Fails the test with all failures, and with each known fault that does not fail now. */
    fun finish() {
        val unknown = failures.filter { failure -> knownFaults.none { failure.startsWith(it.label) } }
        val fixed = knownFaults.filter { known -> known.label !in failedLabels && ranLabels.any { it.startsWith(known.label) } }
        val text = buildString {
            if (unknown.isNotEmpty()) appendLine("${unknown.size} hotkey checks failed (of $checks):").also { unknown.forEach { appendLine("- $it") } }
            if (fixed.isNotEmpty()) appendLine("Known faults that do not fail now (remove them from the list):").also { fixed.forEach { appendLine("- ${it.label}") } }
        }
        val known = failures.size - unknown.size
        println("Hotkey suite: $checks checks, ${unknown.size} failures, $known known faults")
        knownFaults.filter { it.label in failedLabels }.forEach { println("Known fault: ${it.label}: ${it.fault}") }
        if (text.isNotEmpty()) throw AssertionError(text.trimEnd())
    }

    private fun check(where: String, key: KeyCheck) {
        checks++
        val label = "$where: ${key.stroke} (${key.rowId})"
        ranLabels += label
        // A plan presses the keys of this system: Cmd+Z on macOS, not Ctrl+Z
        val row = org.litvin.ui.hotkeys.HotkeyInventory.ROWS.firstOrNull { it.id == key.rowId }
        val keysHere = row?.let { if (IS_MAC) it.mac else it.keys }
        if (keysHere != null && key.stroke !in keysHere) return fail(label, "${key.stroke} is not a key of the row on this system: $keysHere")
        val tab = swing.openTab()
        val expectation = try {
            key.effect.start(swing)
        } catch (failure: Throwable) {
            fail(label, "the check could not start: $failure")
            return
        }
        if (expectation.press) swing.press(key.stroke)
        result(label, expectation, tab)
    }

    private fun result(label: String, expectation: Expectation, tab: String?) {
        val met = swing.waitFor(EFFECT_TIMEOUT) { expectation.met() }
        if (!met) {
            fail(label, "expected: ${expectation.description}; actual: ${runCatching(expectation.actual).getOrElse { it.toString() }}; " +
                "focus: ${swing.focusOwner()}; windows: ${swing.windowNames()}")
        }
        val tabAfter = swing.openTab()
        val expectedTab = expectation.tab ?: tab
        if (tabAfter != expectedTab) fail(label, "the open tab is $tabAfter, expected $expectedTab")
        if (met) runCatching(expectation.undo).exceptionOrNull()?.let { fail(label, "the undo failed: $it") }
        runCatching(expectation.cleanup).exceptionOrNull()?.let { fail(label, "the cleanup failed: $it") }
    }

    private fun checkFocus(where: String) {
        checks++
        if (swing.focusIsOnSidebar()) fail("$where: focus", "the focus is on the sidebar button ${swing.focusOwner()}")
    }

    private fun attempt(label: String, action: () -> Unit): Boolean = try {
        action()
        true
    } catch (failure: Throwable) {
        fail(label, failure.message ?: failure.toString())
        false
    }

    private fun fail(label: String, text: String) {
        knownFaults.firstOrNull { label.startsWith(it.label) }?.let { failedLabels += it.label }
        failures += "$label: $text"
        // The CI log shows each failure at once, with no download of the artifacts
        println("HOTKEY FAILURE: $label: $text")
    }

    companion object {
        val EFFECT_TIMEOUT: Duration = Duration.ofSeconds(2)
    }
}

/** The usual effects. */
internal object Effects {
    /** Space: a play or a pause call. The undo presses the key again and waits for the opposite call. */
    fun toggle(screen: MediaScreen, stroke: String = "SPACE") = Effect { swing ->
        val from = swing.calls.size
        fun toggles() = swing.callsSince(from, screen).filter { it.action == "play" || it.action == "pause" }
        Expectation(
            description = "a play or pause call on $screen",
            met = { toggles().isNotEmpty() },
            actual = { "calls ${swing.callsSince(from, screen)}" },
            undo = {
                val first = toggles().first().action
                val again = swing.calls.size
                swing.press(stroke)
                val opposite = if (first == "play") "pause" else "play"
                check(swing.waitFor { swing.callsSince(again, screen).any { it.action == opposite } }) {
                    "the second press made no $opposite call: ${swing.callsSince(again, screen)}"
                }
            },
        )
    }

    /**
     * A seek by [deltaMs] from the playhead. The check first moves the playhead to [startMs], so that the seek is
     * inside the video and inside a trim range.
     */
    /**
     * A seek of [deltaMs] from [startMs]. The default start keeps the target away from the ends of the 10 s video.
     * With [clamped], a seek in the direction of [deltaMs] and not farther is also correct: the review keeps the
     * player in the range of its point.
     */
    fun seek(
        screen: MediaScreen,
        deltaMs: Long,
        startMs: Long = 5_000L - deltaMs / 2,
        toleranceMs: Long = 100L,
        clamped: Boolean = false,
    ) = Effect { swing ->
        swing.seekPlayer(screen, startMs)
        swing.waitFor { swing.positionMs(screen) == startMs }
        val from = swing.calls.size
        // A back seek while the video plays goes 0.5 s farther (RelativeSeek.kt)
        val playing = swing.player(screen)?.status() == org.litvin.media.PlayerStatus.PLAYING
        val target = startMs + org.litvin.media.relativeSeekDeltaMs(deltaMs, playing)
        Expectation(
            description = "a seek on $screen to about $target ms",
            met = {
                swing.callsSince(from, screen).any {
                    val to = it.detail?.toLongOrNull() ?: return@any false
                    it.action == "seek" && (kotlin.math.abs(to - target) <= toleranceMs ||
                        clamped && to != startMs && (to - startMs) * deltaMs > 0 && kotlin.math.abs(to - startMs) <= kotlin.math.abs(deltaMs) + toleranceMs)
                }
            },
            actual = { "calls ${swing.callsSince(from, screen)}" },
        )
    }

    /** A call of [action] on [screen], for example "set-rate" or "step-forward". */
    fun call(screen: MediaScreen, action: String, undo: (HotkeySwing) -> Unit = {}) = Effect { swing ->
        val from = swing.calls.size
        Expectation(
            description = "a $action call on $screen",
            met = { swing.callsSince(from, screen).any { it.action == action } },
            actual = { "calls ${swing.callsSince(from, screen)}" },
            undo = { undo(swing) },
        )
    }

    /** The text of the component [name] changes. */
    fun textChanges(name: String, undo: (HotkeySwing) -> Unit = {}) = Effect { swing ->
        val before = swing.text(name)
        Expectation(
            description = "the text of $name changes from '$before'",
            met = { swing.text(name).let { it != null && it != before } },
            actual = { "'${swing.text(name)}'" },
            undo = { undo(swing) },
        )
    }

    /** The component [name] shows (or hides when [showing] is false). */
    fun showing(name: String, showing: Boolean = true, undo: (HotkeySwing) -> Unit = {}) = Effect { swing ->
        Expectation(
            description = "$name ${if (showing) "shows" else "hides"}",
            met = { swing.isShowing(name) == showing },
            actual = { "showing=${swing.isShowing(name)}" },
            undo = { undo(swing) },
        )
    }

    /** The selected state of the button [name] changes. The undo presses the key again. */
    fun selectionToggles(name: String, stroke: String) = Effect { swing ->
        val before = swing.isSelected(name)
        Expectation(
            description = "$name selected changes from $before",
            met = { swing.isSelected(name).let { it != null && it != before } },
            actual = { "selected=${swing.isSelected(name)}" },
            undo = {
                swing.press(stroke)
                check(swing.waitFor { swing.isSelected(name) == before }) { "the second press did not change $name back" }
            },
        )
    }

    /** No call on [screen] and no change of the text of [watched]: the key is text or is consumed. */
    fun nothing(screen: MediaScreen, vararg watched: String) = Effect { swing ->
        val from = swing.calls.size
        val before = watched.associateWith { swing.text(it) }
        Expectation(
            description = "no play, pause, seek or rate call on $screen, and no change of ${watched.toList()}",
            met = {
                // The effect is "nothing", so the check waits a short time before it looks
                Thread.sleep(QUIET_MS)
                swing.callsSince(from, screen).none { it.action in setOf("play", "pause", "seek", "set-rate") } &&
                    watched.all { swing.text(it) == before[it] }
            },
            actual = { "calls ${swing.callsSince(from, screen)}; texts ${watched.associateWith { swing.text(it) }}" },
        )
    }

    private const val QUIET_MS = 400L
}

/** More effects of the hotkey suite. */
internal object MoreEffects {
    /** The tooltip of [name] changes, for example the server of "points-serve". */
    fun tooltipChanges(name: String, undo: (HotkeySwing) -> Unit = {}) = Effect { swing ->
        val before = swing.tooltip(name)
        Expectation("the tooltip of $name changes from '$before'", { swing.tooltip(name).let { it != null && it != before } },
            { "'${swing.tooltip(name)}'" }, { undo(swing) })
    }

    /** The view of the timeline changes. [prepare] runs first, for example a zoom in before a zoom out. */
    fun timelineChanges(prepare: (HotkeySwing) -> Unit = {}, undo: (HotkeySwing) -> Unit = {}) = Effect { swing ->
        prepare(swing)
        val before = swing.timelineView()
        Expectation("the timeline view changes from $before", { swing.timelineView().let { it != null && it != before } },
            { "${swing.timelineView()}" }, { undo(swing) })
    }

    /** The labels under [root] change. [prepare] runs first. */
    fun labelsChange(root: String, prepare: (HotkeySwing) -> Unit = {}) = Effect { swing ->
        prepare(swing)
        val before = swing.labelTexts(root)
        Expectation("a text in $root changes", { swing.labelTexts(root) != before }, { "${swing.labelTexts(root)}" })
    }

    /** The saved outcomes of the project change. */
    fun outcomesChange() = Effect { swing ->
        fun outcomes() = org.litvin.scoring.ScoreIO.readForProjectDir(swing.projectDirectory.toString()).outcomes
        val before = outcomes()
        Expectation("the saved outcomes change from $before", { outcomes() != before }, { "${outcomes()}" })
    }

    /** The saved favorites of the project change. */
    fun favoritesChange(undo: (HotkeySwing) -> Unit = {}) = Effect { swing ->
        fun favorites() = org.litvin.points.EdlIO.readForProjectDir(swing.projectDirectory.toString()).points.filter { it.favorite }.map { it.id }
        val before = favorites()
        Expectation("the saved favorites change from $before", { favorites() != before }, { "${favorites()}" }, { undo(swing) })
    }

    /** The saved start or end of a point changes. [prepare] runs first. */
    fun boundsChange(prepare: (HotkeySwing) -> Unit = {}) = Effect { swing ->
        prepare(swing)
        fun bounds() = org.litvin.points.EdlIO.readForProjectDir(swing.projectDirectory.toString()).points.map { it.startMs to it.endMs }
        val before = bounds()
        Expectation("the saved bounds of a point change from $before", { bounds() != before }, { "${bounds()}" })
    }

    /** The Help window opens. The undo closes it with Esc. */
    fun helpOpens() = Effect { swing ->
        Expectation("the Help window shows", { swing.isShowing("help-content") }, { "windows ${swing.windowNames()}" }, {
            swing.requireFocusInWindowOf("help-content")
            swing.press("ESCAPE")
            check(swing.waitFor { !swing.isShowing("help-content") }) { "Esc did not close the Help window" }
        })
    }

    /** The showing state of [name] changes. The undo presses [stroke] again. */
    fun showingToggles(name: String, stroke: String) = Effect { swing ->
        val before = swing.isShowing(name)
        Expectation("$name showing changes from $before", { swing.isShowing(name) != before }, { "showing=${swing.isShowing(name)}" }, {
            swing.press(stroke)
            check(swing.waitFor { swing.isShowing(name) == before }) { "the second press did not change $name back" }
        })
    }

    /**
     * The key ends the pending point: the label of the current point changes. The undo closes an error question with
     * Esc, and deletes a new point.
     */
    fun labelEnds() = Effect { swing ->
        val before = swing.text("points-point-count")
        swing.seekPlayer(org.litvin.media.MediaScreen.POINTS, 7_000)
        swing.waitFor { swing.positionMs(org.litvin.media.MediaScreen.POINTS) == 7_000L }
        val idle = swing.text("points-current-point-label")
        swing.press("ENTER")
        check(swing.waitFor { swing.text("points-current-point-label") != idle }) { "Enter did not start a point" }
        val pending = swing.text("points-current-point-label")
        swing.seekPlayer(org.litvin.media.MediaScreen.POINTS, 7_400)
        Expectation("the pending point ends", { swing.text("points-current-point-label") != pending }, { "'${swing.text("points-current-point-label")}'" }, {
            swing.press("ESCAPE")
            if (swing.text("points-point-count") != before) {
                swing.context.dialogs.answerNextConfirmation(true)
                swing.press("DELETE")
                check(swing.waitFor { swing.text("points-point-count") == before }) { "Delete did not remove the new point" }
            }
        })
    }

    /** One of [conditions] is true. */
    fun anyOf(description: String, vararg conditions: (HotkeySwing) -> Boolean, tab: String? = null) = Effect { swing ->
        Expectation(description, { conditions.any { it(swing) } }, { "windows ${swing.windowNames()}" }, tab = tab)
    }

    /**
     * Text in a text field: the robot types [typed] into the field [field] (real keys), and then presses Home and
     * Delete. The field must show [typed] without its first character, and no player call and no change of [watched]
     * may happen.
     */
    fun typedAsText(field: String, typed: String, screen: org.litvin.media.MediaScreen, vararg watched: String) = Effect { swing ->
        val nothing = Effects.nothing(screen, *watched).start(swing)
        swing.context.driver.setText(field, typed)
        swing.press("HOME")
        Expectation(
            "the field $field shows '${typed.drop(1)}' after Home and Delete, and ${nothing.description}",
            { swing.text(field) == typed.drop(1) && nothing.met() },
            { "'${swing.text(field)}'; ${nothing.actual()}" },
        )
    }
}
