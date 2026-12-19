package org.litvin.ui.commons

import java.awt.AWTEvent
import java.awt.Dialog
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.WindowEvent
import javax.swing.JComponent
import javax.swing.SwingUtilities

/**
 * Shows the one-time hints as [HintBalloon]s. The author's rule (2026-12-18): never more than one hint on the screen
 * in the whole app.
 * - One balloon at a time. A hint that comes while another balloon is on the screen waits in a queue. It shows after
 *   the other balloon goes, if its anchor is still on the screen.
 * - No balloon while a modal dialog or a toast ([toast], [notice]) is on the screen. A balloon on the screen goes back
 *   to the front of the queue when a modal dialog or a toast opens, and shows again after it closes. A balloon that
 *   points at a part of the modal dialog itself can show (for example, in the New project window).
 * - A hint with an `after` hint waits until the user closed that hint (for example, the review hints after the first
 *   review hint).
 * A hint that goes off the screen without a click on its close button (for example, because the user opened a
 * different tab) shows again at its next trigger. Call all functions on the EDT.
 */
class HintController(private val registry: HintRegistry) {
    private class Request(
        val hint: HintId,
        val anchor: JComponent,
        val message: String,
        val placement: HintBalloon.Placement,
        val area: Rectangle?,
        val within: JComponent?,
        val after: HintId?,
        val onClose: () -> Unit,
        /** The hint goes before the other hints ([show] with first = true). */
        val first: Boolean = false,
    )

    private class Shown(val request: Request, val balloon: HintBalloon)

    private var shown: Shown? = null
    private val waiting = ArrayDeque<Request>()

    /**
     * True while a modal dialog other than [own] (the window of the anchor) shows. Tests replace it. The default looks
     * at all windows, so the dialogs of all parts of the app count.
     */
    internal var dialogShowing: (own: Window?) -> Boolean = { own ->
        Window.getWindows().any { it is Dialog && it.isModal && it.isShowing && it !== own }
    }

    // A modal dialog that opens takes the balloon off the screen (not a balloon in that dialog); a dialog that closes
    // lets the queue go on.
    private val windowListener = AWTEventListener { event ->
        val window = (event as? WindowEvent)?.window as? Dialog ?: return@AWTEventListener
        if (!window.isModal) return@AWTEventListener
        when (event.id) {
            WindowEvent.WINDOW_OPENED, WindowEvent.WINDOW_ACTIVATED ->
                if (shown?.request?.anchor?.let(SwingUtilities::getWindowAncestor) !== window) suspendShown()
            WindowEvent.WINDOW_CLOSED, WindowEvent.WINDOW_DEACTIVATED -> SwingUtilities.invokeLater(::showNext)
        }
    }

    init {
        if (registry !== HintRegistry.NONE) {
            runCatching { Toolkit.getDefaultToolkit().addAWTEventListener(windowListener, AWTEvent.WINDOW_EVENT_MASK) }
        }
    }

    // The toast on the screen and its hint (null for a notice). A toast does not wait in the queue: a new toast replaces it.
    private var toast: Pair<HintId?, HintToast>? = null

    /** The hint of the toast on the screen, or null. */
    val shownToast: HintId?
        get() = toast?.first

    /** True while a notice (see [notice]) is on the screen. */
    val isNoticeShown: Boolean
        get() = toast.let { it != null && it.first == null }

    /** The hint on the screen, or null. */
    val shownHint: HintId?
        get() = shown?.request?.hint

    fun isDismissed(hint: HintId): Boolean = registry.isDismissed(hint)

    /**
     * Shows [hint] next to [anchor], or puts it in the queue while another hint, a modal dialog or a toast is on the
     * screen, or while the hint [after] is not closed. Does nothing for a closed hint. A hint that is already on the
     * screen at a different anchor or area moves there. With an [area], the balloon points at that area of [anchor]
     * (see [HintBalloon.showAt]). With [within], the balloon stays inside that component (for example, the list column
     * beside the video). [onClose] runs after the user clicks the close button. With [first], the hint goes before
     * the other hints: a balloon on the screen goes back to the front of the queue, and shows after this one.
     */
    fun show(
        hint: HintId,
        anchor: JComponent,
        message: String,
        placement: HintBalloon.Placement = HintBalloon.Placement.RIGHT,
        area: Rectangle? = null,
        within: JComponent? = null,
        after: HintId? = null,
        first: Boolean = false,
        onClose: () -> Unit = {},
    ) {
        if (registry.isDismissed(hint)) return
        val request = Request(hint, anchor, message, placement, area, within, after, onClose, first)
        val current = shown
        if (current != null && current.request.hint != hint && first && ready(request) && !blocked(request)) {
            // The balloon on the screen waits: this hint goes first
            suspendShown()
        }
        val now = shown
        if (now != null) {
            if (now.request.hint != hint) {
                enqueue(request, first)
                return
            }
            if (now.request.anchor === anchor && now.request.area == area) return
            // The anchor changed, for example because the rows were built again. Move the balloon before the queue.
            shown = null
            now.balloon.hideBalloon()
        }
        if (blocked(request) || !ready(request)) {
            enqueue(request, first)
            return
        }
        // A hint with first = true waits in the queue (for example after a dialog): it shows before this one
        if (!first && waiting.any { it.first && it.hint != hint && ready(it) && !blocked(it) }) {
            enqueue(request)
            showNext()
            return
        }
        if (!display(request)) showNext()
    }

    private fun enqueue(request: Request, first: Boolean = false) {
        waiting.removeAll { it.hint == request.hint }
        if (first) waiting.addFirst(request) else waiting.addLast(request)
    }

    /** True while a toast, or a modal dialog that does not hold the anchor of [request], is on the screen. */
    private fun blocked(request: Request): Boolean =
        toast != null || dialogShowing(SwingUtilities.getWindowAncestor(request.anchor))

    /** True when the hint of [request] can show now: the hint that it waits for ([Request.after]) is closed. */
    private fun ready(request: Request): Boolean = request.after?.let(registry::isDismissed) ?: true

    /** A modal dialog or a toast came: the balloon on the screen goes to the front of the queue. */
    private fun suspendShown() {
        val current = shown ?: return
        shown = null
        current.balloon.onHidden = null
        current.balloon.hideBalloon()
        waiting.removeAll { it.hint == current.request.hint }
        waiting.addFirst(current.request)
    }

    /** The actions of [whenFree] that wait, with their window parts, in order. */
    private val freeActions = ArrayDeque<Pair<JComponent, () -> Unit>>()

    /**
     * Runs [action] once when the screen is free: no hint balloon, no toast and no modal dialog, and [owner] is on the
     * screen. Until then it waits, and it runs after the balloon, the toast or the dialog goes. The rating request
     * (the manager, 2026-12-19) and the intro video at the first start use it: they never open over a hint or another
     * dialog. The actions run one at a time, in the order of the calls; an action that opens a modal dialog stops the
     * next one until the dialog closes.
     */
    fun whenFree(owner: JComponent, action: () -> Unit) {
        freeActions.addLast(owner to action)
        runFree()
    }

    /** For tests: true while an action of [whenFree] waits. */
    internal val freeActionWaits: Boolean get() = freeActions.isNotEmpty()

    private fun runFree() {
        while (true) {
            val (owner, action) = freeActions.firstOrNull() ?: return
            if (shown != null || toast != null || !owner.isShowing || dialogShowing(null)) return
            freeActions.removeFirst()
            action()
        }
    }

    /** For tests: the hints in the queue, in order. */
    internal val waitingHints: List<HintId> get() = waiting.map { it.hint }

    /** The user did the action that the hint teaches. The hint goes off the screen and never shows again. */
    fun dismiss(hint: HintId) {
        if (registry.isDismissed(hint)) return
        registry.dismiss(hint)
        hide(hint)
        // The hints that wait for this one ([Request.after]) can show now
        showNext()
    }

    /**
     * Shows [hint] as a [HintToast] above [anchor] (B-68, "Hints"). The toast closes by itself, does not stop the video,
     * and does not take the focus. Its "Don't show again" closes the hint, as the close button of a balloon. Does
     * nothing for a closed hint. A toast on the screen goes, so that only the newest toast shows.
     */
    fun toast(hint: HintId, anchor: JComponent, message: String) {
        if (registry.isDismissed(hint)) return
        showToast(hint, anchor, HintToast(message) { registry.dismiss(hint) })
    }

    /**
     * Shows [message] as a toast above [anchor], with no "Don't show again". Use it when an action of the user did
     * nothing and the user must know why each time. A toast on the screen goes, so that only the newest toast shows.
     */
    fun notice(anchor: JComponent, message: String) = showToast(null, anchor, HintToast(message, onDontShowAgain = null))

    private fun showToast(hint: HintId?, anchor: JComponent, view: HintToast) {
        toast?.second?.hideToast()
        if (!anchor.isShowing) return
        val entry = hint to view
        view.onHidden = {
            if (toast === entry) {
                toast = null
                showNext()
            }
        }
        // One hint on the screen: the balloon waits while the toast shows
        suspendShown()
        toast = entry
        view.showAbove(anchor)
        if (!view.isShown && toast === entry) {
            toast = null
            showNext()
        }
    }

    /** Takes the hint off the screen and out of the queue. It can show again at its next trigger. */
    fun hide(hint: HintId) {
        toast?.let { (id, view) -> if (id == hint) view.hideToast() }
        waiting.removeAll { it.hint == hint }
        val current = shown ?: return
        if (current.request.hint == hint) current.balloon.hideBalloon()
    }

    /** Makes all hints show again. */
    fun resetAll() = registry.resetAll()

    /** The app closes: the controller stops to follow the dialogs. */
    fun close() {
        freeActions.clear()
        runCatching { Toolkit.getDefaultToolkit().removeAWTEventListener(windowListener) }
    }

    private fun display(request: Request): Boolean {
        if (!request.anchor.isShowing) return false
        val balloon = HintBalloon(request.message, request.placement, request.within) {
            registry.dismiss(request.hint)
            request.onClose()
            // The balloon can go before the close is recorded: the hints that wait for this one can show now
            showNext()
        }
        val entry = Shown(request, balloon)
        balloon.onHidden = {
            if (shown === entry) {
                shown = null
                showNext()
            }
        }
        shown = entry
        balloon.showAt(request.anchor, request.area)
        if (balloon.isShown) return true
        if (shown === entry) shown = null
        return false
    }

    private fun showNext() {
        while (shown == null) {
            waiting.removeAll { registry.isDismissed(it.hint) }
            val next = waiting.firstOrNull { it.first && ready(it) && !blocked(it) }
                ?: waiting.firstOrNull { ready(it) && !blocked(it) } ?: break
            waiting.remove(next)
            display(next)
        }
        // No hint can show now: an action of whenFree can run
        runFree()
    }

    companion object {
        /** Never shows a hint. Tests and the standalone panels use it. */
        val NONE = HintController(HintRegistry.NONE)
    }
}
