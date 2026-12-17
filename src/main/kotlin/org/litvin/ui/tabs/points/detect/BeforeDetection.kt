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
import org.kordamp.ikonli.material2.Material2OutlinedAL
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

    /** True when nothing is cut: Next then detects the full video (MatchRangeChoice.FullVideo). */
    internal val isFull: Boolean get() = startMs <= 0L && endMs >= durationMs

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
        val texts = rangeTexts(editor.controls.outsideBanner, shortNote)
        // S6 (the user, 2026-12-15): the video shrinks on a low window, so that the range bar and the play controls
        // under it always show. The player keeps the aspect of the video in its area.
        val video = object : JPanel(BorderLayout()) {
            override fun getMinimumSize() = Dimension(0, heightAtWidth(texts, width.coerceAtLeast(VIDEO_WIDTH)) + VIDEO_MIN_HEIGHT + VIDEO_TOP)
        }.apply {
            isOpaque = false
            border = videoBorder()
            preferredSize = Dimension(VIDEO_WIDTH, VIDEO_HEIGHT)
            add(texts, BorderLayout.NORTH)
            add(picture, BorderLayout.CENTER)
        }
        val editorView = pageLayout(editor, video)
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

        /**
         * The texts above the video (.ra-guide of option B): a lime content_cut icon and the reason (13.5 px), then
         * [notes] (the banners). The mock has no hint line; 14 px to the video.
         */
        fun rangeTexts(vararg notes: JComponent): JComponent = Stack(pad = Insets(0, 0, 14, 0), gap = 10).apply {
            isOpaque = false
            add(JPanel(BorderLayout(12, 0)).apply {
                isOpaque = false
                add(javax.swing.JLabel(UiKit.icon(Material2OutlinedAL.CONTENT_CUT, 20, Palette.LIME)).apply {
                    verticalAlignment = javax.swing.SwingConstants.TOP
                    border = javax.swing.BorderFactory.createEmptyBorder(1, 0, 0, 0)
                }, BorderLayout.WEST)
                add(WrapText(REASON, UiKit.font(13.5f), Palette.FG, 1.45f).apply { name = "trim-note" }, BorderLayout.CENTER)
            })
            notes.forEach { add(it) }
        }

        /** The video of the step: 16:9, so that the step with the side panel fits on a screen of 1536 x 912. */
        const val VIDEO_WIDTH = 720
        const val VIDEO_HEIGHT = VIDEO_WIDTH * 9 / 16

        /** The lowest video area: on a low window the video shrinks to this height before the page scrolls. */
        const val VIDEO_MIN_HEIGHT = 160

        /** .ra-main of option B: the padding is 18 24 16 40. The timeline and the play bar have 16 px of their own. */
        const val VIDEO_TOP = 18
        private const val COLUMN_LEFT = 24
        private const val COLUMN_RIGHT = 8
        private const val VIDEO_SIDE = 16

        fun videoBorder(): javax.swing.border.Border = javax.swing.BorderFactory.createEmptyBorder(VIDEO_TOP, VIDEO_SIDE, 0, VIDEO_SIDE)

        /**
         * The page of step 2 (option B): the video column at the left, and the side panel of the Trim tab at the right,
         * with the list "How to set the range" at its bottom. The list shows only when the panel has room for it.
         */
        fun pageLayout(editor: TrimEditor, video: JComponent): JPanel = JPanel(BorderLayout()).apply {
            isOpaque = true
            background = Palette.BG
            add(editor.videoColumn(video).apply {
                border = javax.swing.BorderFactory.createEmptyBorder(0, COLUMN_LEFT, 0, COLUMN_RIGHT)
            }, BorderLayout.CENTER)
            val drag = WrapText(tr("detect.wiz.range.how.drag"), UiKit.font(12f), Palette.FG_3, 1.45f).apply { name = "detect-range-how-drag" }
            add(editor.sidePanel(SideWithHow(editor.controls, howList(drag), drag)), BorderLayout.EAST)
        }

        /** .how of the mockup: a line over it, the title, the 3 numbered steps and a quiet line (12.5/1.45). */
        private fun howList(drag: JComponent): JComponent = Stack(pad = Insets(15, 20, 18, 20), gap = 9).apply {
            name = "detect-range-how"
            isOpaque = false
            // The line over the list; the Stack places its parts by its pad, not by the border
            border = javax.swing.BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE)
            add(eyebrow(tr("detect.wiz.range.how.title"), Palette.FG_3))
            add(Stack(gap = 8).apply {
                isOpaque = false
                listOf(
                    tr("detect.wiz.range.how.1"),
                    tr("detect.wiz.range.how.2", "button" to tr("adjust.trim.startAtPosition")),
                    tr("detect.wiz.range.how.3", "button" to tr("adjust.trim.endAtPosition")),
                ).forEachIndexed { i, text -> add(howRow(i + 1, text)) }
            })
            add(drag)
        }

        private fun howRow(n: Int, text: String): JComponent = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                add(NumberDisc(n), BorderLayout.NORTH)
            }, BorderLayout.WEST)
            add(WrapText(text, UiKit.font(12.5f), Palette.FG_2, 1.45f), BorderLayout.CENTER)
        }
    }

    /** .how .n: a 20 px ring (--line-5) with the number (11 px, 700, --fg-2), in a 22 px column. */
    private class NumberDisc(private val n: Int) : JComponent() {
        override fun getPreferredSize() = Dimension(22, 20)

        override fun paintComponent(g: java.awt.Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = Palette.LINE_5
                g2.draw(java.awt.geom.Ellipse2D.Float(0.5f, 0.5f, 19f, 19f))
                val font = UiKit.font(11f, UiKit.Weight.BOLD)
                val text = n.toString()
                UiKit.drawText(g2, text, font, Palette.FG_2, (20 - UiKit.textWidth(text, font)) / 2f, 0f, 20f)
            } finally {
                g2.dispose()
            }
        }
    }

    /**
     * The trim controls at the top of the side panel, and [how] at its bottom when it fits under them. When the full
     * list does not fit, the list shows without its last line [drag]: the line over the timeline tells the same.
     */
    private class SideWithHow(private val controls: JComponent, private val how: JComponent, private val drag: JComponent) : JPanel(null) {
        init {
            isOpaque = false
            add(controls)
            add(how)
        }

        override fun getPreferredSize(): Dimension = controls.preferredSize
        override fun getMinimumSize(): Dimension = controls.minimumSize

        override fun doLayout() {
            val ch = controls.preferredSize.height
            drag.isVisible = true
            if (ch + heightAtWidth(how, width) > height) drag.isVisible = false
            val hh = heightAtWidth(how, width)
            how.isVisible = ch + hh <= height
            controls.setBounds(0, 0, width, if (how.isVisible) height - hh else height)
            if (how.isVisible) how.setBounds(0, height - hh, width, hh)
        }
    }
}

/**
 * Step 2 while another window (the review) has the video (option B, "busy"): the range page with the range of the
 * project, under a dark cover on the video, and with no input. The cover tells the user to close the other window.
 * keep: the cover has no blurred frame of the video, because the other window has the player.
 */
internal class BusyRange(private val durationMs: Long, initial: TrimRange?) {
    private val editor = TrimEditor(
        namePrefix = "detect-range",
        barName = "detect-range-transport",
        hintInPanel = false,
        bannerInPanel = false,
        actions = object : TrimEditor.Actions {
            override fun setEnd(end: TrimEnd) {}
            override fun goTo(end: TrimEnd) {}
            override fun commit(end: TrimEnd, ms: Long) {}
            override fun reset() {}
            override fun seek(ms: Long) {}
            override fun togglePlay() {}
            override fun nudge(deltaMs: Long) {}
        },
    )
    private val range = initial ?: TrimRange(0L, durationMs)

    val component: JComponent by lazy { build() }

    private fun build(): JComponent {
        // .vid .busy: rgba(0,0,0,.78) on the video, a 40 px yellow videocam_off, and the text 14/1.5 (at most 420 px)
        val cover = JPanel(java.awt.GridBagLayout()).apply {
            name = "detect-range-busy"
            isOpaque = true
            background = Palette.VIDEO_BG
            add(Stack(gap = 10).apply {
                isOpaque = false
                add(javax.swing.JLabel(UiKit.icon(org.kordamp.ikonli.material2.Material2OutlinedMZ.VIDEOCAM_OFF, 40, Palette.YELLOW)).apply {
                    horizontalAlignment = javax.swing.SwingConstants.CENTER
                    alignmentX = 0.5f
                })
                add(WrapText(WizardTexts.NO_VIDEO, UiKit.font(14f), Palette.FG, 1.5f, 420).apply {
                    name = "detect-range-busy-text"
                    centered = true
                })
            })
        }
        val video = JPanel(BorderLayout()).apply {
            isOpaque = false
            preferredSize = Dimension(BeforeDetection.VIDEO_WIDTH, BeforeDetection.VIDEO_HEIGHT)
            border = BeforeDetection.videoBorder()
            add(BeforeDetection.rangeTexts(), BorderLayout.NORTH)
            add(cover, BorderLayout.CENTER)
        }
        val trim = AdjustmentsV1().copy(trimStartMs = range.startMs.takeIf { it > 0L }, trimEndMs = range.endMs.takeIf { it < durationMs })
        editor.render(trim, durationMs, emptyList())
        editor.setPlayhead(range.startMs)
        val view = BeforeDetection.pageLayout(editor, video)
        // No input: all parts are disabled. The parts other than the video show at 40 % (.tl.off, .is-dis, disabled .btn).
        fun disable(c: java.awt.Component) {
            if (c !== video) {
                c.isEnabled = false
                if (c is java.awt.Container) c.components.forEach(::disable)
            }
        }
        disable(view)
        val layer = javax.swing.JLayer(view, object : javax.swing.plaf.LayerUI<JComponent>() {
            override fun paint(g: java.awt.Graphics, c: JComponent) {
                val g2 = g.create() as java.awt.Graphics2D
                try {
                    g2.composite = java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, 0.4f)
                    super.paint(g2, c)
                } finally {
                    g2.dispose()
                }
                // The guide and the video cover at full opacity
                val at = javax.swing.SwingUtilities.convertPoint(video, 0, 0, c)
                val g3 = g.create(at.x, at.y, video.width, video.height)
                try {
                    video.paint(g3)
                } finally {
                    g3.dispose()
                }
            }
        })
        return FillPage(layer) { BeforeDetection.VIDEO_MIN_HEIGHT + editor.controls.preferredSize.height }.apply { name = "before-detect" }
    }
}
