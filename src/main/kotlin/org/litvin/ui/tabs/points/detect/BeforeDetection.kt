package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.TrimRange
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.relativeSeekDeltaMs
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.TrimEditor
import org.litvin.ui.commons.TrimEnd
import org.litvin.ui.commons.TrimEndCard
import org.litvin.ui.commons.TrimTimeline
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.EventQueue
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
 * [points] are the start and end times of the points of the project: the step marks them, as the Trim sub-tab does.
 */
internal class RangeVideo(
    val player: SwingMediaPlayer,
    val video: File,
    val durationMs: Long,
    val initial: TrimRange?,
    val adjustments: AdjustmentsV1 = AdjustmentsV1(),
    val points: List<Pair<Long, Long>> = emptyList(),
    private val onClose: () -> Unit = {},
) {
    private var closed = false

    /** Closes the player and gives the video back to the tab. A second call does nothing. */
    fun close() {
        if (closed) return
        closed = true
        player.onTimeChanged = null
        player.onStatusChanged = null
        player.close()
        onClose()
    }
}

/**
 * The match range step of the detection wizard (A81, A136, A138): the user sets where the match starts and ends, with
 * the trim editor of the Trim sub-tab ([TrimEditor]) and a video of its own. Only the note on the right (why the
 * wizard asks) is new. The detection then runs only on that range: it is faster, and it finds no warm-up points.
 * When the detection starts, the range becomes the trim of the project.
 *
 * As on the Trim sub-tab: "Reset all" gives the full video, and the yellow banner shows when the range cuts off
 * points of the project (the points stay in the project).
 *
 * Component IDs: before-detect, before-detect-video, trim-note (the reason), the IDs of the trim editor
 * (trim-timeline, trim-start-card, trim-end-card, trim-reset, ...) and of its playback bar (detect-range-play-pause,
 * detect-range-seek-back-5s, ...).
 */
internal class BeforeDetection(private val source: RangeVideo) {
    private val player = source.player
    private val durationMs = source.durationMs

    private var startMs = (source.initial?.startMs ?: 0L).coerceIn(0L, durationMs)
    private var endMs = (source.initial?.endMs ?: durationMs).coerceIn(startMs, durationMs)

    internal val editor: TrimEditor = TrimEditor(
        namePrefix = "detect-range",
        barName = "detect-range-transport",
        note = REASON,
        actions = object : TrimEditor.Actions {
            override fun setEnd(end: TrimEnd) = setEnd(end, player.currentTimeMs())
            override fun goTo(end: TrimEnd) = this@BeforeDetection.goTo(end)
            override fun commit(end: TrimEnd, ms: Long) = setEnd(end, ms)
            override fun reset() {
                startMs = 0L
                endMs = durationMs
                render()
            }
            override fun seek(ms: Long) = seekTo(ms)
            override fun togglePlay() {
                if (player.status() == PlayerStatus.PLAYING) player.pause() else player.play()
                editor.setPlaying(player.status() == PlayerStatus.PLAYING)
            }
            override fun nudge(deltaMs: Long) {
                val playing = player.status() == PlayerStatus.PLAYING
                seekTo(player.currentTimeMs() + relativeSeekDeltaMs(deltaMs, playing))
            }
        },
    )

    internal val timeline: TrimTimeline get() = editor.timeline
    internal val cards: Map<TrimEnd, TrimEndCard> get() = editor.controls.cards

    /** The range that the step shows now. */
    internal val range: TrimRange get() = TrimRange(startMs, endMs)

    /** The view of the step. The first use loads the video at the start of the range. */
    val component: JComponent by lazy { build() }

    private fun build(): JComponent {
        val video = JPanel(BorderLayout()).apply {
            name = "before-detect-video"
            isOpaque = true
            background = Palette.VIDEO_BG
            preferredSize = Dimension(VIDEO_WIDTH, VIDEO_HEIGHT)
            add(player.component, BorderLayout.CENTER)
        }
        val body = editor.layout(video).apply { name = "before-detect" }
        editor.installKeys(body, "detectRange")
        player.onTimeChanged = { t -> EventQueue.invokeLater { editor.setPlayhead(t) } }
        player.onStatusChanged = { _ -> EventQueue.invokeLater { editor.setPlaying(player.status() == PlayerStatus.PLAYING) } }
        player.load(source.video)
        player.pause()
        player.applyPreviewAdjustments(source.adjustments)
        render()
        player.seek(startMs)
        editor.setPlayhead(startMs)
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
    fun pause() {
        player.pause()
        editor.setPlaying(false)
    }

    private fun goTo(end: TrimEnd) {
        player.pause()
        editor.setPlaying(false)
        seekTo(if (end == TrimEnd.START) startMs else (endMs - 1).coerceAtLeast(startMs))
    }

    private fun seekTo(ms: Long) {
        val target = ms.coerceIn(0L, (durationMs - 1).coerceAtLeast(0L))
        player.seek(target)
        editor.setPlayhead(target)
    }

    /** The range as a trim: an end at the end of the video is no trim at that end, as on the Trim sub-tab. */
    private fun render() {
        val trim = source.adjustments.copy(
            trimStartMs = startMs.takeIf { it > 0L },
            trimEndMs = endMs.takeIf { it < durationMs },
        )
        editor.render(trim, durationMs, source.points)
    }

    internal companion object {
        const val REASON = "Set where the match starts and ends. The detection is then faster, and it finds no " +
            "warm-up points."

        /** The video of the step: 16:9, so that the step with the side panel fits on a screen of 1536 x 912. */
        const val VIDEO_WIDTH = 720
        const val VIDEO_HEIGHT = VIDEO_WIDTH * 9 / 16
    }
}
