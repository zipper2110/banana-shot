package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.TrimRange
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.relativeSeekDeltaMs
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import org.litvin.ui.commons.NoticeBox
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.TrimEditor
import org.litvin.ui.commons.TrimEnd
import org.litvin.ui.commons.TrimEndCard
import org.litvin.ui.commons.TrimTimeline
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Insets
import java.io.File
import kotlin.math.max
import javax.swing.JComponent
import javax.swing.JPanel

/** The note in place of the video of the Points tab while the match range step of the wizard has the video. */
internal val BEFORE_DETECTION_BUSY get() = tr("detect.range.busy")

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
    /** The range at the open. The Detect tab sets the range of the user again when the user comes back (S6). */
    var initial: TrimRange?,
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
 * A range shorter than [minRangeMs] (the shortest range of the runner) shows the note detect-range-short above the
 * video, and the wizard disables Next (the user, 2026-12-16).
 *
 * Component IDs: before-detect, before-detect-video, trim-note (the reason), the IDs of the trim editor
 * (trim-timeline, trim-start-card, trim-end-card, trim-reset, ...) and of its playback bar (detect-range-play-pause,
 * detect-range-seek-back-5s, ...).
 */
internal class BeforeDetection(private val source: RangeVideo, private val minRangeMs: Long = 0L) {
    private val player = source.player
    private val durationMs = source.durationMs

    private var startMs = (source.initial?.startMs ?: 0L).coerceIn(0L, durationMs)
    private var endMs = (source.initial?.endMs ?: durationMs).coerceIn(startMs, durationMs)

    internal val editor: TrimEditor = TrimEditor(
        namePrefix = "detect-range",
        barName = "detect-range-transport",
        // S6 (the user, 2026-12-15): the reason and the hint show above the video, so that the side panel is low
        // enough for a low window. There they take room from the video only, which shrinks.
        hintInPanel = false,
        // The yellow banner (the range cuts off points) too: with it, the side panel was too high for 1280x700.
        bannerInPanel = false,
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

    /**
     * True when the range is shorter than [minRangeMs]: the detection cannot run on it. The step then shows
     * [shortNote], and the wizard disables Next (the user, 2026-12-16).
     */
    internal val tooShort: Boolean get() = endMs - startMs < minRangeMs

    /** Runs after each change of the range. The wizard sets its Next button here. */
    internal var onChange: () -> Unit = {}

    /** The note above the video while the range is too short for the detection. */
    internal val shortNote = NoticeBox(
        text = { WizardTexts.rangeTooShort((minRangeMs / 1000).toInt()) },
        ikon = Material2OutlinedMZ.WARNING,
    ).apply {
        name = "detect-range-short"
        isVisible = false
    }

    /** The view of the step. The first use loads the video at the start of the range. */
    val component: JComponent by lazy { build() }

    private fun build(): JComponent {
        val picture = JPanel(BorderLayout()).apply {
            name = "before-detect-video"
            isOpaque = true
            background = Palette.VIDEO_BG
            add(player.component, BorderLayout.CENTER)
        }
        val texts = Stack(pad = Insets(10, 16, 10, 16), gap = 4).apply {
            isOpaque = true
            background = Palette.BG
            add(WrapText(REASON, UiKit.font(13f), Palette.FG_2).apply { name = "trim-note" })
            add(WrapText(tr("adjust.trim.hint"), UiKit.font(12f), Palette.FG_3).apply { name = "trim-hint" })
            add(editor.controls.outsideBanner)
            add(shortNote)
        }
        // S6 (the user, 2026-12-15): the video shrinks on a low window, so that the range bar and the play controls
        // under it always show. The player keeps the aspect of the video in its area.
        val video = object : JPanel(BorderLayout()) {
            override fun getMinimumSize() = Dimension(0, heightAtWidth(texts, width.coerceAtLeast(VIDEO_WIDTH)) + VIDEO_MIN_HEIGHT)
        }.apply {
            isOpaque = false
            preferredSize = Dimension(VIDEO_WIDTH, VIDEO_HEIGHT)
            add(texts, BorderLayout.NORTH)
            add(picture, BorderLayout.CENTER)
        }
        val editorView = editor.layout(video)
        val column = (editorView.layout as BorderLayout).getLayoutComponent(BorderLayout.CENTER)
        // The page takes the free height of the wizard: the video column and the side panel must both fit.
        val body = FillPage(editorView) { max(column.minimumSize.height, editor.controls.preferredSize.height) }
            .apply { name = "before-detect" }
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
        if (shortNote.isVisible != tooShort) {
            shortNote.isVisible = tooShort
            shortNote.parent?.revalidate()
        }
        onChange()
    }

    internal companion object {
        val REASON get() = tr("detect.range.reason")

        /** The video of the step: 16:9, so that the step with the side panel fits on a screen of 1536 x 912. */
        const val VIDEO_WIDTH = 720
        const val VIDEO_HEIGHT = VIDEO_WIDTH * 9 / 16

        /** The lowest video area: on a low window the video shrinks to this height before the page scrolls. */
        const val VIDEO_MIN_HEIGHT = 160
    }
}
