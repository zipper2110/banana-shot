package org.litvin.ui.commons

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.TrimRange
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.LayoutManager
import java.awt.event.ActionEvent
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.KeyStroke

/**
 * The trim editor (A138): one UI for the Trim sub-tab of the Colors & Transform tab and for the match range step of
 * the detection wizard. The user sets where the video starts and ends.
 *
 * The layout is the layout of the Trim sub-tab: on the left the video, the [TrimTimeline] under it and the
 * [VideoPlaybackBar] without its seek row (play, the seek buttons and the time); on the right the side panel
 * ([TrimControls]) with the summary card and the two end cards. [layout] puts the parts together. The Colors &
 * Transform tab has other sub-tabs on the same video, so it puts [videoColumn] and [controls] in its own panels.
 *
 * The editor only shows the trim. [actions] change it: a caller keeps the trim and calls [render] again.
 * While the user drags a handle, the side panel shows the trim with the dragged time.
 */
internal class TrimEditor(
    namePrefix: String,
    barName: String,
    private val actions: Actions,
    note: String? = null,
    /** False: the hint of the trim panel does not show in the panel ([TrimControls]). */
    hintInPanel: Boolean = true,
    /** False: the yellow banner of the trim panel is not in the panel ([TrimControls]). */
    bannerInPanel: Boolean = true,
) {
    /** What the user can do in the editor. The caller changes the trim or the player. */
    interface Actions {
        /** "Start at the current position" or "End at the current position". */
        fun setEnd(end: TrimEnd)

        /** "Go": the playhead goes to [end]. */
        fun goTo(end: TrimEnd)

        /** The user released a handle of the timeline at [ms]. */
        fun commit(end: TrimEnd, ms: Long)

        /** "Reset all": no trim, the full video. */
        fun reset()

        fun seek(ms: Long)
        fun togglePlay()

        /** A seek button or a seek key: [deltaMs] from the playhead. */
        fun nudge(deltaMs: Long)
    }

    val controls = TrimControls(onSet = actions::setEnd, onGoTo = actions::goTo, onReset = actions::reset, note = note, hintInPanel = hintInPanel, bannerInPanel = bannerInPanel)

    val timeline = TrimTimeline(
        onSeek = { ms ->
            actions.seek(ms)
            if (durationMs > 0) playbackBar.setTime(ms, durationMs)
        },
        onCommit = { end, ms -> actions.commit(end, ms) },
        onPreview = { end, ms ->
            drag = ms?.let { end to it }
            renderControls()
        },
    )

    val playbackBar = VideoPlaybackBar(
        namePrefix = namePrefix,
        barName = barName,
        onTogglePlay = actions::togglePlay,
        onSeek = actions::seek,
        onNudge = actions::nudge,
    ).apply { seekRowVisible = false }

    private var adjustments = AdjustmentsV1()
    private var durationMs = 0L
    private var points: List<Pair<Long, Long>> = emptyList()

    /** The end that the user drags on the timeline, and its time. Null while no drag. */
    private var drag: Pair<TrimEnd, Long>? = null

    /**
     * True shows the timeline and hides the seek row of the playback bar. The Colors & Transform tab sets false on
     * its other sub-tabs: they seek with the seek row.
     */
    var trimMode: Boolean = true
        set(value) {
            field = value
            timeline.isVisible = value
            playbackBar.seekRowVisible = !value
        }

    /**
     * Shows the trim of [adjustments] on a source of [durationMs] (0 or less: not known yet). [points] are the start
     * and end times of the points of the project: the timeline marks them, and the side panel counts the points that
     * the trim cuts off.
     */
    fun render(adjustments: AdjustmentsV1, durationMs: Long, points: List<Pair<Long, Long>>) {
        this.adjustments = adjustments
        this.durationMs = durationMs
        this.points = points
        renderControls()
        val range = if (durationMs > 0) TrimRange.of(adjustments, durationMs) else null
        timeline.render(durationMs.coerceAtLeast(0L), range, points)
    }

    /** Moves the playhead of the timeline and the time of the playback bar. */
    fun setPlayhead(ms: Long) {
        timeline.setPlayhead(ms)
        if (durationMs > 0) playbackBar.setTime(ms, durationMs)
    }

    fun setPlaying(playing: Boolean) = playbackBar.setPlaying(playing)

    private fun renderControls() {
        val shown = when (drag?.first) {
            null -> adjustments
            TrimEnd.START -> adjustments.copy(trimStartMs = drag!!.second)
            TrimEnd.END -> adjustments.copy(trimEndMs = drag!!.second)
        }
        val outside = TrimRange.outside(shown, points, { it.first }, { it.second }).size
        controls.render(shown, durationMs, points.size, outside)
    }

    /** The video with the timeline and the playback bar under it. */
    fun videoColumn(video: JComponent): JPanel = JPanel(VideoColumnLayout(video, listOf(timeline, playbackBar))).apply {
        isOpaque = true
        background = Palette.BG
        add(video)
        add(timeline)
        add(playbackBar)
    }

    /**
     * The video on top, and the [bottom] parts under it in the full width. A part gives its height for the width of the
     * column ([HeightForWidth]): the playback bar is taller when its times go to a second row (A153). So the height is
     * correct in the same layout pass as the new width. Hidden parts take no space.
     */
    private class VideoColumnLayout(private val video: Component, private val bottom: List<Component>) : LayoutManager {
        override fun addLayoutComponent(name: String?, comp: Component) = Unit
        override fun removeLayoutComponent(comp: Component) = Unit

        private fun bottomHeight(width: Int) = bottom.filter { it.isVisible }
            .sumOf { if (it is HeightForWidth) it.heightForWidth(width) else it.preferredSize.height }

        private fun size(parent: Container, videoSize: Dimension): Dimension {
            val insets = parent.insets
            val inner = if (parent.width > 0) parent.width - insets.left - insets.right else 0
            val width = maxOf(videoSize.width, bottom.filter { it.isVisible }.maxOfOrNull { it.preferredSize.width } ?: 0)
            return Dimension(
                width + insets.left + insets.right,
                videoSize.height + bottomHeight(if (inner > 0) inner else width) + insets.top + insets.bottom,
            )
        }

        override fun preferredLayoutSize(parent: Container) = size(parent, video.preferredSize)
        override fun minimumLayoutSize(parent: Container) = size(parent, video.minimumSize)

        override fun layoutContainer(parent: Container) {
            val insets = parent.insets
            val width = parent.width - insets.left - insets.right
            var y = parent.height - insets.bottom
            for (part in bottom.reversed()) {
                if (!part.isVisible) continue
                val h = if (part is HeightForWidth) part.heightForWidth(width) else part.preferredSize.height
                y -= h
                part.setBounds(insets.left, y, width, h)
            }
            video.setBounds(insets.left, insets.top, width, maxOf(0, y - insets.top))
        }
    }

    /** The side panel with its width and the line on its left, as on the Colors & Transform tab. */
    fun sidePanel(content: JComponent = controls): JPanel = JPanel(BorderLayout()).apply {
        isOpaque = true
        background = Palette.BG
        border = BorderFactory.createMatteBorder(0, 1, 0, 0, Palette.LINE)
        preferredSize = Dimension(SIDE_PANEL_WIDTH, 600)
        minimumSize = Dimension(SIDE_PANEL_WIDTH, 360)
        add(content, BorderLayout.CENTER)
    }

    /** The full editor: [videoColumn] with [video] on the left, [sidePanel] on the right. */
    fun layout(video: JComponent): JPanel = JPanel(BorderLayout()).apply {
        isOpaque = true
        background = Palette.BG
        add(videoColumn(video), BorderLayout.CENTER)
        add(sidePanel(), BorderLayout.EAST)
    }

    /**
     * The keys of the Points tab on [target] and its children: Space plays and pauses, Left and Right seek 1 second,
     * and with Shift 5 seconds. A seek key briefly marks its button. [prefix] makes the action names unique.
     */
    fun installKeys(target: JComponent, prefix: String) {
        fun bind(keyStroke: String, actionName: String, action: () -> Unit) {
            for (condition in intArrayOf(JComponent.WHEN_IN_FOCUSED_WINDOW, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)) {
                target.getInputMap(condition).put(KeyStroke.getKeyStroke(keyStroke), actionName)
            }
            target.actionMap.put(actionName, object : AbstractAction() {
                override fun actionPerformed(e: ActionEvent) = action()
            })
        }
        fun seek(deltaMs: Long) {
            playbackBar.flashSeek(deltaMs)
            actions.nudge(deltaMs)
        }
        bind(AppShortcuts.PLAY_PAUSE.keyStroke, "$prefix.playPause") { actions.togglePlay() }
        bind(AppShortcuts.LEFT.keyStroke, "$prefix.seekBack") { seek(-1_000) }
        bind(AppShortcuts.RIGHT.keyStroke, "$prefix.seekForward") { seek(1_000) }
        bind(AppShortcuts.SHIFT_LEFT.keyStroke, "$prefix.seekBackFast") { seek(-5_000) }
        bind(AppShortcuts.SHIFT_RIGHT.keyStroke, "$prefix.seekForwardFast") { seek(5_000) }
    }
}
