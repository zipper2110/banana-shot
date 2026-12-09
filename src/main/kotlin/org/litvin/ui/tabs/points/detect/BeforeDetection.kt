package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.TrimRange
import org.litvin.media.SwingMediaPlayer
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.TrimEnd
import org.litvin.ui.commons.TrimEndCard
import org.litvin.ui.commons.TrimTimeline
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.GridLayout
import java.awt.Insets
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import javax.swing.JDialog
import javax.swing.JPanel

/** The note in place of the video of the Points tab while the "Before the detection" window is open. */
internal const val BEFORE_DETECTION_BUSY = "The window \"Before the detection\" uses the video."

/** The choice of the "Before the detection" window (A81). */
internal sealed interface MatchRangeChoice {
    /** The detection runs only on [range]. The project trim becomes this range: the trim of the export too. */
    data class Range(val range: TrimRange) : MatchRangeChoice

    /** The detection runs on the full video. The trim of the project does not change. */
    data object FullVideo : MatchRangeChoice
}

/**
 * The "Before the detection" window (A81, the user's decision of 2026-12-08). The start of the auto-detection opens
 * it: the user sets where the match starts and ends, with the trim timeline and the two end cards of the Adjust tab
 * and a video of its own. The detection then runs only on that range: it is faster, and it finds no warm-up points.
 * "Use the full video" starts the detection on the full video and keeps the trim. Cancel starts nothing.
 *
 * The window owns [player] and closes it. [initial] is the trim of the project, or null for the full video.
 * Component IDs: before-detect, before-detect-reason, before-detect-load (A135), before-detect-full, before-detect-start, before-detect-cancel,
 * and the IDs of the timeline (trim-timeline) and of the end cards (trim-start-card, trim-end-card, ...).
 */
internal class BeforeDetection(
    owner: Component,
    private val player: SwingMediaPlayer,
    private val video: File,
    private val durationMs: Long,
    initial: TrimRange?,
    private val adjustments: AdjustmentsV1 = AdjustmentsV1(),
) {
    private val dialog: JDialog = DialogKit.modal(owner, TITLE)

    /** The choice of the user, or null while the window is open and after Cancel. */
    var choice: MatchRangeChoice? = null
        private set

    private var startMs = (initial?.startMs ?: 0L).coerceIn(0L, durationMs)
    private var endMs = (initial?.endMs ?: durationMs).coerceIn(startMs, durationMs)

    internal val timeline = TrimTimeline(
        onSeek = { ms -> player.seek(ms) },
        onCommit = { end, ms -> setEnd(end, ms) },
    )

    internal val cards: Map<TrimEnd, TrimEndCard> = TrimEnd.entries.associateWith { end ->
        TrimEndCard(end, onSet = { setEnd(end, player.currentTimeMs()) }, onGoTo = { goTo(end) })
    }

    private val reason = WrapText(REASON, UiKit.font(13f), Palette.FG_2).apply { name = "before-detect-reason" }
    private val load = WrapText(LOAD_NOTE, UiKit.font(13f), Palette.FG_2).apply { name = "before-detect-load" }
    private val full = UiButton("Use the full video").apply {
        name = "before-detect-full"
        toolTipText = "Detects the points of the full video. The trim of the video does not change."
        addActionListener { finish(MatchRangeChoice.FullVideo) }
    }
    private val start = UiButton("Detect in this range", Material2MZ.PLAY_ARROW, UiButton.Kind.LIME).apply {
        name = "before-detect-start"
        toolTipText = "Detects the points from the match start to the match end. The trim of the video becomes this range."
        addActionListener { finish(MatchRangeChoice.Range(TrimRange(startMs, endMs))) }
    }
    private val cancel = UiButton("Cancel").apply {
        name = "before-detect-cancel"
        addActionListener { dialog.dispose() }
    }

    /** The range that the window shows now. */
    internal val range: TrimRange get() = TrimRange(startMs, endMs)

    /** Opens the window (modal) and returns the choice, or null after Cancel. */
    fun open(): MatchRangeChoice? {
        build()
        dialog.setLocationRelativeTo(dialog.owner)
        DialogKit.showModal(dialog)
        return choice
    }

    /** Builds the packed window without showing it. */
    internal fun build(): JDialog {
        dialog.name = "before-detect"
        val video = JPanel(BorderLayout()).apply {
            isOpaque = true
            background = Palette.BG
            preferredSize = Dimension(VIDEO_WIDTH, VIDEO_WIDTH * 9 / 16)
            add(player.component, BorderLayout.CENTER)
        }
        val ends = JPanel(GridLayout(1, 2, 10, 0)).apply {
            isOpaque = false
            TrimEnd.entries.forEach { add(cards.getValue(it)) }
        }
        val body = Stack(pad = Insets(8, DialogKit.PAD_X, 14, DialogKit.PAD_X), gap = 10).apply {
            add(reason)
            add(video)
            add(timeline)
            add(ends)
            add(load)
        }
        dialog.contentPane = DialogKit.content(
            VIDEO_WIDTH + 2 * DialogKit.PAD_X,
            DialogKit.head(TITLE),
            body,
            DialogKit.footer(left = listOf(full), right = listOf(cancel, start)),
        )
        dialog.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(event: WindowEvent?) {
                player.onTimeChanged = null
                player.close()
            }
        })
        player.onTimeChanged = { t -> EventQueue.invokeLater { timeline.setPlayhead(t) } }
        player.load(this.video)
        player.pause()
        player.applyPreviewAdjustments(adjustments)
        render()
        player.seek(startMs)
        timeline.setPlayhead(startMs)
        DialogKit.packToScreen(dialog)
        return dialog
    }

    /** Sets [end] of the range to [ms]. The range keeps at least [TrimRange.MIN_LENGTH_MS]. */
    internal fun setEnd(end: TrimEnd, ms: Long) {
        when (end) {
            TrimEnd.START -> startMs = ms.coerceIn(0L, (endMs - TrimRange.MIN_LENGTH_MS).coerceAtLeast(0L))
            TrimEnd.END -> endMs = ms.coerceIn((startMs + TrimRange.MIN_LENGTH_MS).coerceAtMost(durationMs), durationMs)
        }
        render()
    }

    private fun goTo(end: TrimEnd) {
        player.pause()
        player.seek(if (end == TrimEnd.START) startMs else (endMs - 1).coerceAtLeast(startMs))
    }

    private fun render() {
        val range = range
        timeline.render(durationMs, range, emptyList())
        cards.getValue(TrimEnd.START).show(range.startMs, changed = range.startMs > 0L)
        cards.getValue(TrimEnd.END).show(range.endMs, changed = range.endMs < durationMs)
    }

    private fun finish(choice: MatchRangeChoice) {
        this.choice = choice
        dialog.dispose()
    }

    internal companion object {
        const val TITLE = "Before the detection"
        const val REASON = "Set where the match starts and ends. The detection is then faster, and it finds no " +
            "warm-up points."

        /** A135: the note on the system load, over the start buttons. */
        const val LOAD_NOTE = "The detection uses a lot of your computer's power. If you can, close the apps you " +
            "don't need, and don't open new ones until the detection ends."
        const val VIDEO_WIDTH = 640
    }
}
