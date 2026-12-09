package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.TrimRange
import org.litvin.media.SwingMediaPlayer
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.TrimEnd
import org.litvin.ui.commons.TrimEndCard
import org.litvin.ui.commons.TrimTimeline
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.GridLayout
import java.io.File
import javax.swing.JComponent
import javax.swing.JPanel

/** The note in place of the video of the Points tab while the match range step of the wizard has the video. */
internal const val BEFORE_DETECTION_BUSY = "The detection window uses the video."

/** The choice of the match range step (A81). */
internal sealed interface MatchRangeChoice {
    /** The detection runs only on [range]. The project trim becomes this range: the trim of the export too. */
    data class Range(val range: TrimRange) : MatchRangeChoice

    /** The detection runs on the full video. The trim of the project does not change. */
    data object FullVideo : MatchRangeChoice
}

/**
 * The video of the match range step (A136), from the Points tab. The tab stops its own video until [close].
 * [player] is a player of its own for [video]; [initial] is the trim of the project, or null for the full video.
 */
internal class RangeVideo(
    val player: SwingMediaPlayer,
    val video: File,
    val durationMs: Long,
    val initial: TrimRange?,
    val adjustments: AdjustmentsV1 = AdjustmentsV1(),
    private val onClose: () -> Unit = {},
) {
    private var closed = false

    /** Closes the player and gives the video back to the tab. A second call does nothing. */
    fun close() {
        if (closed) return
        closed = true
        player.onTimeChanged = null
        player.close()
        onClose()
    }
}

/**
 * The match range step of the detection wizard (A81, A136): the user sets where the match starts and ends, with the
 * trim timeline and the two end cards of the Adjust tab and a video of its own. The detection then runs only on that
 * range: it is faster, and it finds no warm-up points.
 *
 * Component IDs: before-detect, before-detect-reason, before-detect-video, and the IDs of the timeline
 * (trim-timeline) and of the end cards (trim-start-card, trim-end-card, ...).
 */
internal class BeforeDetection(private val source: RangeVideo) {
    private val player = source.player
    private val durationMs = source.durationMs

    private var startMs = (source.initial?.startMs ?: 0L).coerceIn(0L, durationMs)
    private var endMs = (source.initial?.endMs ?: durationMs).coerceIn(startMs, durationMs)

    internal val timeline = TrimTimeline(
        onSeek = { ms -> player.seek(ms) },
        onCommit = { end, ms -> setEnd(end, ms) },
    )

    internal val cards: Map<TrimEnd, TrimEndCard> = TrimEnd.entries.associateWith { end ->
        TrimEndCard(end, onSet = { setEnd(end, player.currentTimeMs()) }, onGoTo = { goTo(end) })
    }

    /** The range that the step shows now. */
    internal val range: TrimRange get() = TrimRange(startMs, endMs)

    /** The view of the step. The first use loads the video at the start of the range. */
    val component: JComponent by lazy { build() }

    private fun build(): JComponent {
        val reason = WrapText(REASON, UiKit.font(13f), Palette.FG_2).apply { name = "before-detect-reason" }
        val video = JPanel(BorderLayout()).apply {
            name = "before-detect-video"
            isOpaque = true
            background = Palette.BG
            preferredSize = Dimension(VIDEO_WIDTH, VIDEO_HEIGHT)
            add(player.component, BorderLayout.CENTER)
        }
        val ends = JPanel(GridLayout(1, 2, 10, 0)).apply {
            isOpaque = false
            TrimEnd.entries.forEach { add(cards.getValue(it)) }
        }
        val body = Stack(gap = 10).apply {
            name = "before-detect"
            add(reason)
            add(video)
            add(timeline)
            add(ends)
        }
        player.onTimeChanged = { t -> EventQueue.invokeLater { timeline.setPlayhead(t) } }
        player.load(source.video)
        player.pause()
        player.applyPreviewAdjustments(source.adjustments)
        render()
        player.seek(startMs)
        timeline.setPlayhead(startMs)
        return body
    }

    /** Sets [end] of the range to [ms]. The range keeps at least [TrimRange.MIN_LENGTH_MS]. */
    internal fun setEnd(end: TrimEnd, ms: Long) {
        when (end) {
            TrimEnd.START -> startMs = ms.coerceIn(0L, (endMs - TrimRange.MIN_LENGTH_MS).coerceAtLeast(0L))
            TrimEnd.END -> endMs = ms.coerceIn((startMs + TrimRange.MIN_LENGTH_MS).coerceAtMost(durationMs), durationMs)
        }
        render()
    }

    /** Stops the video of the step, for example when the user goes to another step. */
    fun pause() = player.pause()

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

    internal companion object {
        const val REASON = "Set where the match starts and ends. The detection is then faster, and it finds no " +
            "warm-up points."
        const val VIDEO_WIDTH = 640

        /** A136: a little lower than 16:9, so that the step with the step row fits on a screen of 912 px height. */
        const val VIDEO_HEIGHT = VIDEO_WIDTH * 9 / 16 - 40
    }
}
