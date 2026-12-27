package org.litvin.ui.tabs.adjustments

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.ColorTimeline
import org.litvin.adjustments.TrimRange
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.relativeSeekDeltaMs
import org.litvin.ui.commons.TrimEditor
import org.litvin.ui.commons.TrimEnd
import org.litvin.ui.commons.CardColumn
import org.litvin.ui.commons.ChangePointsCard
import org.litvin.ui.commons.MessageDialog
import org.litvin.ui.commons.MessageKind
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SIDE_PANEL_WIDTH
import org.litvin.ui.commons.SharedPlayhead
import org.litvin.ui.commons.HeaderTabs
import org.litvin.ui.commons.UiKit
import org.litvin.ui.tabs.adjustments.presenter.AdjustSection
import org.litvin.ui.tabs.adjustments.presenter.AdjustVideoIntent
import org.litvin.ui.tabs.adjustments.presenter.AdjustVideoPresenter
import org.litvin.ui.tabs.adjustments.presenter.AdjustVideoView
import org.litvin.ui.tabs.adjustments.presenter.AdjustVideoViewEffect
import org.litvin.ui.tabs.adjustments.presenter.AdjustVideoViewState
import org.litvin.ui.tabs.adjustments.presenter.DefaultAdjustVideoPresenter
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Graphics
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingUtilities
import org.litvin.i18n.tr

/**
 * The Colors & Transform tab: a strip of large sub-tabs across the top (Trim, Colors and Transform), the video with
 * the playback bar on the left, and the right panel with the controls of the open sub-tab. Each sub-tab has its own
 * header with "Reset all". The change points card is under the
 * sub-tabs. It shows the change points of the open sub-tab, because each sub-tab has its own change points (B-47).
 * The trim has no change points, so the Trim sub-tab hides the card. On the Trim sub-tab, the [TrimTimeline] under
 * the video replaces the seek bar: it shows the whole source with drag handles for the trim and the points (B-62).
 * With a trim, the seek bar of the Colors and Transform sub-tabs shows only the trimmed part, as the Points timeline
 * does (the user, 2026-12-28). The seeks stay in it, and the playhead moves into it when such a sub-tab opens.
 *
 * On the Colors sub-tab, the video shows the result. While the user holds the left mouse button on the video,
 * the preview shows the original colors. On the Transform sub-tab, the player shows the rotated full frame, and
 * [CropEditorOverlay] draws the crop rectangle and the handles over it.
 * The controls edit the last change point at or before the playhead. The preview shows its values without the blend.
 * Component IDs: adjust-root, adjust-left, adjust-right, adjust-viewport, adjust-transport, adjust-section
 */
class SwingAdjustVideoPanel(
    private val player: SwingMediaPlayer,
    private val presenter: AdjustVideoPresenter = DefaultAdjustVideoPresenter(),
    /** The last video position of the project, which this tab shares with the Points tab. All sub-tabs use one player. */
    private val sharedPlayhead: SharedPlayhead = SharedPlayhead(),
) : JPanel(BorderLayout()), AdjustVideoView, AutoCloseable {
    private val closed = AtomicBoolean(false)
    private var pendingMediaFile: File? = null
    private var loadedMediaFile: File? = null
    private var state = AdjustVideoViewState()

    /** The sub-tab that the right panel shows, or null before the first render. */
    private var shownSection: AdjustSection? = null

    /** The open sub-tab. */
    val section: AdjustSection get() = shownSection ?: state.section

    // True while the user holds the left mouse button on the video to compare with the original colors.
    private var showingOriginal = false

    // The video size that the presenter knows. A new project resets it.
    private var reportedVideoSize: Dimension? = null

    // True while the view sets the sliders from the state, so the slider listeners do not send it back.
    private var updatingFromState = false

    private val editor = CropEditorOverlay(player, onVideoBoundsChanged = { reportVideoSize() }) { adjustments ->
        presenter.onIntent(AdjustVideoIntent.ChangeTransform(adjustments))
    }

    private val gradePanel = ColorGradePanel(
        liveSupported = try {
            player.isAdjustSupported()
        } catch (_: Throwable) {
            false
        },
    )

    private val transformControls = CropTransformControls(
        onChanged = { adjustments -> presenter.onIntent(AdjustVideoIntent.ChangeTransform(adjustments)) },
        onResetTransform = { presenter.onIntent(AdjustVideoIntent.ResetTransform) },
        onBackgroundChanged = { color -> presenter.onIntent(AdjustVideoIntent.ChangeBackground(color)) },
    )

    /**
     * The trim editor of the Trim sub-tab (A138): the same editor as in the match range step of the detection wizard.
     * Its timeline and playback bar are under the video of all sub-tabs; its side panel is the Trim card.
     */
    private val trimEditor = TrimEditor(
        namePrefix = "adjust",
        barName = "adjust-transport",
        actions = object : TrimEditor.Actions {
            override fun setEnd(end: TrimEnd) = presenter.onIntent(AdjustVideoIntent.SetTrim(end, player.totalDurationMs()))
            override fun goTo(end: TrimEnd) = presenter.onIntent(AdjustVideoIntent.GoToTrim(end, player.totalDurationMs()))
            override fun commit(end: TrimEnd, ms: Long) =
                presenter.onIntent(AdjustVideoIntent.SetTrimAt(end, ms, player.totalDurationMs()))
            override fun reset() = presenter.onIntent(AdjustVideoIntent.ResetTrim)
            override fun seek(ms: Long) = player.seek(ms)
            override fun togglePlay() = togglePlayPause()
            override fun nudge(deltaMs: Long) = this@SwingAdjustVideoPanel.nudge(deltaMs)
        },
    ).apply { trimMode = false }

    private val trimControls get() = trimEditor.controls
    private val trimTimeline get() = trimEditor.timeline
    private val playbackBar get() = trimEditor.playbackBar

    private val changePointsCard = ChangePointsCard(
        namePrefix = "adjust",
        hint = changePointsHint(AdjustSection.TRIM),
        onAdd = { presenter.onIntent(AdjustVideoIntent.AddChangePoint) },
        onRemove = { presenter.onIntent(AdjustVideoIntent.RemoveChangePoint) },
        onPrevious = { presenter.onIntent(AdjustVideoIntent.GoToPreviousChangePoint) },
        onNext = { presenter.onIntent(AdjustVideoIntent.GoToNextChangePoint) },
    )

    /** The sub-tabs, as headings across the top of the tab. Trim is first: the user trims the video first. */
    private val sectionChoice = HeaderTabs(
        "adjust-section",
        listOf(
            HeaderTabs.Option(AdjustSection.TRIM, tr("adjust.trim"), "trim", tr("adjust.trim.sub"), Material2OutlinedAL.CONTENT_CUT),
            HeaderTabs.Option(AdjustSection.COLORS, tr("adjust.colors"), "colors", tr("adjust.colors.sub"), Material2OutlinedMZ.PALETTE),
            HeaderTabs.Option(AdjustSection.TRANSFORM, tr("adjust.transform"), "transform", tr("adjust.transform.sub"), Material2OutlinedAL.CROP),
        ),
    ).apply {
        selected = AdjustSection.TRIM
        onChange { section -> presenter.onIntent(AdjustVideoIntent.SelectSection(section)) }
    }

    private val sectionLayout = CardLayout()
    private val sectionCards = JPanel(sectionLayout).apply {
        isOpaque = true
        background = Palette.BG
        add(gradePanel, AdjustSection.COLORS.name)
        add(transformControls, AdjustSection.TRANSFORM.name)
        add(trimControls, AdjustSection.TRIM.name)
    }

    private val viewportPanel = JPanel(BorderLayout()).apply {
        name = "adjust-viewport"
        isOpaque = true
        background = Palette.VIDEO_BG
        minimumSize = Dimension(640, 360)
        add(player.component, BorderLayout.CENTER)
    }

    private val leftPanel = trimEditor.videoColumn(viewportPanel).apply {
        name = "adjust-left"
        minimumSize = Dimension(640, 360)
    }

    private val changePointsColumn = CardColumn().apply { add(changePointsCard) }

    /** The change points card with a line above it. The Trim sub-tab hides it, because the trim has no change points. */
    private val changePointsArea = JPanel(BorderLayout()).apply {
        isOpaque = false
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(12, 0, 0, 0),
        )
        add(changePointsColumn, BorderLayout.CENTER)
    }

    private val rightPanel = trimEditor.sidePanel(
        JPanel(BorderLayout()).apply {
            isOpaque = false
            add(sectionCards, BorderLayout.CENTER)
            add(
                JPanel(BorderLayout()).apply {
                    isOpaque = false
                    add(changePointsArea, BorderLayout.CENTER)
                    add(SavedFooter(), BorderLayout.SOUTH)
                },
                BorderLayout.SOUTH,
            )
        },
    ).apply { name = "adjust-right" }

    init {
        name = "adjust-root"
        isOpaque = true
        background = Palette.BG
        add(sectionChoice, BorderLayout.NORTH)
        add(leftPanel, BorderLayout.CENTER)
        add(rightPanel, BorderLayout.EAST)

        ColorControl.entries.forEach { control ->
            val slider = gradePanel.slider(control)
            slider.addChangeListener {
                if (!updatingFromState) {
                    presenter.onIntent(AdjustVideoIntent.ChangeColors(slidersToColors(), final = !slider.valueIsAdjusting))
                }
            }
        }
        gradePanel.resetButton.addActionListener { presenter.onIntent(AdjustVideoIntent.ResetColors) }

        installCompareOnHold()
        installPlayerCallbacks()
        installKeyBindings()
    }

    override fun addNotify() {
        super.addNotify()
        presenter.attach(this)
        SwingUtilities.invokeLater { ensurePlayerLoaded() }
    }

    override fun removeNotify() {
        presenter.detach()
        super.removeNotify()
    }

    fun setProjectManifest(path: String) {
        reportedVideoSize = null
        presenter.onIntent(AdjustVideoIntent.LoadProject(path))
    }

    fun onActivated() {
        presenter.onActivated()
        reportDuration()
        ensurePlayerLoaded()
        player.activatePreview("adjust video activated")
        // The user, 2026-12-16: the video shows the frame of the last position of the Points tab, paused
        sharedPlayhead.position?.let(::showPosition)
        // The trim can change in the detection wizard while this tab is closed.
        moveIntoWindow()
        // The nav button keeps the focus after the tab switch and takes Space. The video must have the focus.
        EventQueue.invokeLater { player.component.requestFocusInWindow() }
    }

    fun onDeactivated() {
        setShowingOriginal(false)
        player.pause()
        // The Points tab shows this position (the user, 2026-12-16). A player with no video has no position.
        if (player.totalDurationMs() > 0L) sharedPlayhead.leave(player.currentTimeMs())
        player.deactivatePreview("adjust video deactivated")
        presenter.onDeactivated()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        onDeactivated()
        if (presenter is DefaultAdjustVideoPresenter) presenter.dispose() else presenter.detach()
        player.onTimeChanged = null
        player.onStatusChanged = null
        player.onReady = null
        player.onVideoBoundsChanged = null
        player.close()
    }

    override fun render(state: AdjustVideoViewState) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater { render(state) }
            return
        }
        this.state = state
        showSection(state.section)
        // The controls and the preview show the values of the active change point, without the blend (B-47).
        val editing = state.editing
        renderColors(editing)
        transformControls.render(editing)
        editor.render(editing)
        applyPreview()
        changePointsCard.render(state.changePoints)
        renderWindow()
        playbackBar.setMarkers(state.changePointTimes)
        renderTrim()
        reportVideoSize()
        val source = state.sourceVideo
        if (source != null && source != loadedMediaFile && source != pendingMediaFile) {
            pendingMediaFile = source
            ensurePlayerLoaded()
        }
    }

    override fun renderEffect(effect: AdjustVideoViewEffect) {
        when (effect) {
            // The message is short, so it is the title. The tab behind the box tells where it comes from.
            is AdjustVideoViewEffect.ShowError -> MessageDialog.show(this, MessageKind.WARNING, effect.message, "")
            // The same box as a failed autosave on the Points tab.
            is AdjustVideoViewEffect.AutosaveFailed ->
                MessageDialog.show(this, MessageKind.ERROR, tr("adjust.error.autosave"), effect.message)
            is AdjustVideoViewEffect.TrimCutsPoints -> MessageDialog.show(
                this,
                MessageKind.WARNING,
                tr("adjust.trim.dialog.title"),
                tr("adjust.trim.dialog.message", "count" to effect.count),
            )
            is AdjustVideoViewEffect.SeekTo -> {
                player.seek(effect.ms)
                trimTimeline.setPlayhead(effect.ms)
                val duration = player.totalDurationMs()
                if (duration > 0) playbackBar.setTime(effect.ms, duration)
            }
        }
    }

    /**
     * Seeks to [ms] in the source video, and moves the playhead of the bars there. On the Colors and Transform
     * sub-tabs with a trim, the time is in the trim.
     */
    private fun showPosition(ms: Long) {
        val duration = player.totalDurationMs()
        val target = if (duration > 0L) insideWindow(ms) else SharedPlayhead.clamp(ms, 0L, null)
        if (target == player.currentTimeMs()) return
        player.seek(target)
        trimTimeline.setPlayhead(target)
        if (duration > 0) playbackBar.setTime(target, duration)
        presenter.onIntent(AdjustVideoIntent.PlayheadMoved(target))
    }

    /** Shows the controls of [section]. The Transform sub-tab shows the full frame with the crop editor. */
    private fun showSection(section: AdjustSection) {
        if (section == shownSection) return
        shownSection = section
        sectionChoice.selected = section
        sectionLayout.show(sectionCards, section.name)
        val transform = section == AdjustSection.TRANSFORM
        if (transform) showingOriginal = false
        player.setCropEditing(transform)
        editor.active = transform
        changePointsCard.setHint(changePointsHint(section))
        val trim = section == AdjustSection.TRIM
        changePointsArea.isVisible = !trim
        trimEditor.trimMode = trim
        rightPanel.revalidate()
        leftPanel.revalidate()
        renderTrim()
        renderWindow()
        // After this render: the seek tells the presenter the new playhead, and the presenter renders again.
        if (!trim) EventQueue.invokeLater(::moveIntoWindow)
    }

    /**
     * The part of the video that the seek bar shows: the trim on the Colors and Transform sub-tabs, or null for the
     * full video (the Trim sub-tab, no trim, or a length that the player does not know yet).
     */
    private fun barWindow(): TrimRange? {
        if (section == AdjustSection.TRIM || !TrimRange.isSet(state.adjustments)) return null
        val duration = player.totalDurationMs()
        return if (duration > 0L) TrimRange.of(state.adjustments, duration) else null
    }

    private fun renderWindow() {
        playbackBar.setWindow(barWindow()?.let { it.startMs..it.endMs })
    }

    /** The time nearest to [ms] that the seek bar shows, and before the end of the video. */
    private fun insideWindow(ms: Long): Long {
        val duration = player.totalDurationMs()
        if (duration <= 0L) return ms.coerceAtLeast(0L)
        val inWindow = barWindow()?.nearest(ms) ?: ms
        return inWindow.coerceIn(0L, duration - 1)
    }

    /** Seeks into the trim when the playhead is outside it: before the trim to the start, after it to the end. */
    private fun moveIntoWindow() {
        if (closed.get() || barWindow() == null) return
        val now = player.currentTimeMs()
        val target = insideWindow(now)
        if (target == now) return
        player.seek(target)
        trimTimeline.setPlayhead(target)
        playbackBar.setTime(target, player.totalDurationMs())
        presenter.onIntent(AdjustVideoIntent.PlayheadMoved(target))
    }

    /** Tells the presenter the length of the video, when the player knows it. */
    private fun reportDuration() {
        val duration = player.totalDurationMs()
        if (duration > 0L) presenter.onIntent(AdjustVideoIntent.VideoDurationKnown(duration))
    }

    /**
     * Shows the trim on the Trim sub-tab and on the trim timeline. The source length comes from the player, so the
     * player calls this again when it knows it.
     */
    private fun renderTrim() {
        trimEditor.render(state.adjustments, player.totalDurationMs(), state.points.map { it.startMs.toLong() to it.endMs.toLong() })
    }

    /** The hint of the change points card. Each sub-tab has its own change points and its own question. */
    private fun changePointsHint(section: AdjustSection): String {
        val question = when (section) {
            AdjustSection.COLORS -> tr("adjust.colors.changePoints.question")
            AdjustSection.TRANSFORM -> tr("adjust.transform.changePoints.question")
            AdjustSection.TRIM -> return ""
        }
        return question + "\n" + tr("adjust.changePoints.hint", "seconds" to ColorTimeline.BLEND_MS / 1000)
    }

    private fun renderColors(editing: AdjustmentsV1) {
        updatingFromState = true
        try {
            val values = AdjustmentsUiConverter.modelToSliderValues(editing)
            gradePanel.slider(ColorControl.BRIGHTNESS).value = values.brightness
            gradePanel.slider(ColorControl.CONTRAST).value = values.contrast
            gradePanel.slider(ColorControl.SATURATION).value = values.saturation
            gradePanel.slider(ColorControl.SHADOWS).value = values.shadows
            gradePanel.slider(ColorControl.HIGHLIGHTS).value = values.highlights
            gradePanel.slider(ColorControl.TEMPERATURE).value = values.temperature
        } finally {
            updatingFromState = false
        }
    }

    private fun slidersToColors(): AdjustmentsV1 {
        fun value(control: ColorControl) = gradePanel.slider(control).value
        return AdjustmentsUiConverter.slidersToModel(
            value(ColorControl.BRIGHTNESS),
            value(ColorControl.CONTRAST),
            value(ColorControl.SATURATION),
            value(ColorControl.SHADOWS),
            value(ColorControl.HIGHLIGHTS),
            value(ColorControl.TEMPERATURE),
        )
    }

    /** Shows the values of the active change point. While the user compares, the colors are the original colors. */
    private fun applyPreview() {
        val editing = state.editing
        val defaults = AdjustmentsV1()
        val shown = if (!showingOriginal) editing else editing.copy(
            brightness = defaults.brightness,
            contrast = defaults.contrast,
            saturation = defaults.saturation,
            shadows = defaults.shadows,
            highlights = defaults.highlights,
            whiteBalance = defaults.whiteBalance,
        )
        player.applyPreviewAdjustments(shown)
    }

    private fun ensurePlayerLoaded() {
        val file = pendingMediaFile ?: return
        val window = SwingUtilities.getWindowAncestor(player.component)
        if (!player.component.isDisplayable || window == null || !window.isShowing) return
        player.load(file)
        player.pause()
        pendingMediaFile = null
        loadedMediaFile = file
        applyPreview()
    }

    private var lastTimeUiUpdateAt = 0L

    private fun installPlayerCallbacks() {
        player.onTimeChanged = { ms ->
            EventQueue.invokeLater {
                presenter.onIntent(AdjustVideoIntent.PlayheadMoved(ms))
                trimTimeline.setPlayhead(ms)
                val duration = player.totalDurationMs()
                if (duration > 0) {
                    val now = System.currentTimeMillis()
                    if (now - lastTimeUiUpdateAt >= 80L) {
                        playbackBar.setTime(ms, duration)
                        lastTimeUiUpdateAt = now
                    }
                } else {
                    playbackBar.reset()
                }
                updatePlayPauseUi()
            }
        }
        player.onStatusChanged = { EventQueue.invokeLater { updatePlayPauseUi() } }
        player.onReady = {
            EventQueue.invokeLater {
                val duration = player.totalDurationMs()
                if (duration > 0) playbackBar.setTime(player.currentTimeMs(), duration)
                applyPreview()
                updatePlayPauseUi()
                reportVideoSize()
                renderTrim()
                reportDuration()
                renderWindow()
                // A new video starts at 0. With a trim, the playhead goes to the trim start, as on the Points tab.
                moveIntoWindow()
            }
        }
    }

    /** Tells the presenter the video size, after the current event, when it changed. */
    private fun reportVideoSize() {
        val size = player.videoSize() ?: return
        if (size == reportedVideoSize) return
        reportedVideoSize = size
        EventQueue.invokeLater { presenter.onIntent(AdjustVideoIntent.VideoSizeKnown(size.width, size.height)) }
    }

    /** On the Colors sub-tab, the original colors show while the left mouse button is down on the video. */
    private fun installCompareOnHold() {
        player.component.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(e) && section == AdjustSection.COLORS) setShowingOriginal(true)
            }

            override fun mouseReleased(e: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(e)) setShowingOriginal(false)
            }
        })
    }

    private fun setShowingOriginal(value: Boolean) {
        if (showingOriginal == value) return
        showingOriginal = value
        applyPreview()
    }

    private fun togglePlayPause() {
        if (player.status() == PlayerStatus.PLAYING) player.pause() else player.play()
        updatePlayPauseUi()
        player.component.requestFocusInWindow()
    }

    /** Seeks [deltaMs] from the playhead, as the seek buttons of the Points tab do. The seek stays in the trim. */
    private fun nudge(deltaMs: Long) {
        val playing = player.status() == PlayerStatus.PLAYING
        val duration = player.totalDurationMs()
        val target = insideWindow(maxOf(0L, player.currentTimeMs() + relativeSeekDeltaMs(deltaMs, playing)))
        player.seek(target)
        if (duration > 0) playbackBar.setTime(target, duration)
    }

    private fun updatePlayPauseUi() {
        playbackBar.setPlaying(player.status() == PlayerStatus.PLAYING)
    }

    private fun installKeyBindings() {
        // Left and Right seek 1 second, and with Shift 5 seconds, as on the Points tab. This is the same on all sub-tabs.
        trimEditor.installKeys(this, "adjust")
    }

    /** "Saved to the project. Export uses these values." with a save icon, under a line. */
    private class SavedFooter : JComponent() {
        private val saveIcon = UiKit.icon(Material2OutlinedMZ.SAVE, 15, Palette.FG_3)
        private val textFont = UiKit.font(11.5f)

        init {
            name = "adjust-footer"
            toolTipText = FOOTER_TEXT
        }

        override fun getPreferredSize() = Dimension(SIDE_PANEL_WIDTH, FOOTER_HEIGHT)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = Palette.LINE
                g2.fillRect(0, 0, width, 1)
                val top = 1
                val inner = height - top
                saveIcon.paintIcon(this, g2, PAD_X, top + (inner - saveIcon.iconHeight) / 2)
                UiKit.drawText(g2, FOOTER_TEXT, textFont, Palette.FG_3, (PAD_X + saveIcon.iconWidth + 8).toFloat(), top.toFloat(), inner.toFloat())
            } finally {
                g2.dispose()
            }
        }
    }

    companion object {
        val FOOTER_TEXT: String get() = tr("adjust.footer")

        private const val PAD_X = 16
        private const val FOOTER_HEIGHT = 37
    }
}
