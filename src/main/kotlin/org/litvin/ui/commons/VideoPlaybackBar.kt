package org.litvin.ui.commons

import com.formdev.flatlaf.ui.FlatSliderUI
import org.kordamp.ikonli.feather.Feather
import org.litvin.i18n.tr
import org.litvin.shared.util.Timecode
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import javax.swing.*
import kotlin.math.max

/**
 * The playback bar under the video of the Colors & Transform tab, in two rows. The top row has the seek buttons and
 * the play button as on the Points tab, in the center. The bottom row has the current time, the seek bar and the
 * video length.
 * The components are named "<namePrefix>-play-pause", "-current-time", "-total-time", "-seek",
 * "-seek-back-5s", "-seek-back-1s", "-seek-forward-1s" and "-seek-forward-5s".
 * Without [onNudge], the bar has no seek buttons. Without the seek row ([seekRowVisible] is false), the bar is
 * one row, and the times show as "0:42:10 / 1:32:40" on the left of the buttons. When the buttons do not fit on the
 * right of the times (a narrow bar, A153), the times go to a second row under the buttons.
 * With a window ([setWindow]), the seek bar shows only that part of the video, for example the trim, and the end time is
 * the end of that part. The times stay the times of the source video, as on the Points tab.
 */
internal class VideoPlaybackBar(
    namePrefix: String,
    barName: String,
    onTogglePlay: () -> Unit,
    private val onSeek: (targetMs: Long) -> Unit,
    onNudge: ((deltaMs: Long) -> Unit)? = null,
) : JPanel(null), HeightForWidth {

    val playButton = PlayButton(PlayButtonStyle.COMPACT).apply {
        name = "$namePrefix-play-pause"
        getAccessibleContext().accessibleName = tr("playback.playPause")
    }

    /** The -5s and -1s buttons on the left of the play button, and the +1s and +5s buttons on its right. */
    private val seekButtons: List<SeekButton> = if (onNudge == null) emptyList() else listOf(
        SeekButton(seekLabel(-5), -5_000, listOf("⇧", "←"), Feather.CHEVRONS_LEFT, seekTip("points.seekBack.tooltip", 5, tr("key.withShift", "key" to tr("key.left"))), "$namePrefix-seek-back-5s"),
        SeekButton(seekLabel(-1), -1_000, listOf("←"), Feather.CHEVRON_LEFT, seekTip("points.seekBack.tooltip", 1, tr("key.left")), "$namePrefix-seek-back-1s"),
        SeekButton(seekLabel(1), 1_000, listOf("→"), Feather.CHEVRON_RIGHT, seekTip("points.seekForward.tooltip", 1, tr("key.right")), "$namePrefix-seek-forward-1s"),
        SeekButton(seekLabel(5), 5_000, listOf("⇧", "→"), Feather.CHEVRONS_RIGHT, seekTip("points.seekForward.tooltip", 5, tr("key.withShift", "key" to tr("key.right"))), "$namePrefix-seek-forward-5s"),
    )

    private val nowLabel = JLabel(format(0)).apply {
        name = "$namePrefix-current-time"
        font = UiKit.font(13f)
        foreground = Palette.FG
        toolTipText = tr("playback.currentTime")
    }
    private val totalLabel = JLabel(format(0), SwingConstants.RIGHT).apply {
        name = "$namePrefix-total-time"
        font = UiKit.font(13f)
        foreground = Palette.FG_3
        toolTipText = tr("playback.videoLength")
    }
    private val timeSlash = JLabel("/").apply {
        font = UiKit.font(13f)
        foreground = Palette.FG_3
        isVisible = false
    }
    private val seekUi = SeekSliderUI()

    val seekSlider: JSlider = JSlider(0, SEEK_STEPS, 0).apply {
        name = "$namePrefix-seek"
        toolTipText = tr("playback.seek")
        isOpaque = false
        // Space must stay the play hotkey, so the seek bar never keeps the focus.
        isFocusable = false
        setUI(seekUi)
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    }

    private var totalMs = 0L
    private var updatingFromPlayer = false
    private var markersMs: List<Long> = emptyList()

    /** The part of the video that the seek bar shows, or null for the full video. */
    private var window: LongRange? = null

    /** The last time of [setTime]: a new window moves the knob to it. */
    private var shownMs = 0L

    init {
        name = barName
        isOpaque = true
        background = Palette.OVERLAY
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(PAD_Y, PAD_X, PAD_Y, PAD_X),
        )
        seekButtons.forEach { add(it) }
        add(playButton)
        add(nowLabel)
        add(seekSlider)
        add(totalLabel)
        add(timeSlash)
        playButton.addActionListener { onTogglePlay() }
        if (onNudge != null) seekButtons.forEach { button -> button.addActionListener { onNudge(button.deltaMs) } }
        seekSlider.addChangeListener {
            if (updatingFromPlayer || totalMs <= 0) return@addChangeListener
            val target = timeAt(seekSlider.value)
            nowLabel.text = format(target)
            onSeek(target)
        }
        setPlaying(false)
    }

    fun setPlaying(playing: Boolean) {
        playButton.playing = playing
    }

    /** A seek hotkey briefly gives the matching button a lime border. */
    fun flashSeek(deltaMs: Long) {
        seekButtons.firstOrNull { it.deltaMs == deltaMs }?.flash()
    }

    /** A seek tooltip, for example "Seek back 5 seconds [Shift+Left]". */
    private fun seekTip(key: String, seconds: Int, keyName: String) = tr(key, "seconds" to seconds, "key" to keyName)

    private fun seekLabel(seconds: Int) =
        if (seconds < 0) tr("playback.seekBack.label", "seconds" to -seconds) else tr("playback.seekForward.label", "seconds" to seconds)

    /** The width of the seek buttons and the play button with the gaps between them. */
    private fun transportWidth(direction: Boolean, keys: Boolean = true): Int {
        val play = playButton.preferredSize.width
        if (seekButtons.isEmpty()) return play
        return seekButtons.sumOf { it.preferredWidth(direction, keys) } + SEEK_GAP * 2 + (SEEK_GAP + PLAY_MARGIN) * 2 + play
    }

    /** Shows marks on the seek bar at these times, for example the change points of the Colors & Transform tab. */
    fun setMarkers(timesMs: List<Long>) {
        if (markersMs == timesMs) return
        markersMs = timesMs
        updateMarkers()
    }

    /** False hides the seek row, for example when another timeline under the video seeks. */
    var seekRowVisible: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            seekSlider.isVisible = value
            timeSlash.isVisible = !value
            revalidate()
            repaint()
        }

    /**
     * Shows only [window] of the video on the seek bar (the user, 2026-12-28: the trim on the Colors and Transform
     * sub-tabs), or the full video for null. A drag and a click seek only in it, and the marks outside it do not show.
     */
    fun setWindow(window: LongRange?) {
        if (this.window == window) return
        this.window = window
        totalLabel.toolTipText = tr(if (window == null) "playback.videoLength" else "adjust.trim.end")
        updateMarkers()
        setTime(shownMs, totalMs)
    }

    /** The first time of the seek bar: the window start, or 0. */
    private fun barStartMs(): Long = window?.first?.coerceIn(0L, max(0L, totalMs - 1)) ?: 0L

    /** The last time of the seek bar: the window end, or the video length. */
    private fun barEndMs(): Long {
        val start = barStartMs()
        return window?.last?.coerceIn(start + 1, max(start + 1, totalMs)) ?: totalMs
    }

    /** The seek bar value of [ms]. A time outside the bar gives the nearest end. */
    private fun valueAt(ms: Long): Int {
        if (totalMs <= 0) return 0
        val start = barStartMs()
        val end = barEndMs()
        return (SEEK_STEPS * ((ms.coerceIn(start, end) - start).toDouble() / (end - start))).toInt()
    }

    /** The time of the seek bar value [value]: in the bar, and before the end of the video. */
    private fun timeAt(value: Int): Long {
        val start = barStartMs()
        val end = barEndMs()
        return (start + (end - start) * value / SEEK_STEPS).coerceIn(start, max(start, minOf(end, totalMs - 1)))
    }

    private fun updateMarkers() {
        val start = barStartMs()
        val end = barEndMs()
        val shown = if (window == null) markersMs else markersMs.filter { it in start..end }
        val values = if (totalMs > 0) shown.map(::valueAt) else emptyList()
        if (seekUi.markers == values) return
        seekUi.markers = values
        seekSlider.repaint()
    }

    /** Shows the playhead time and moves the seek bar. It does not call the seek callback. */
    fun setTime(currentMs: Long, totalMs: Long) {
        shownMs = currentMs
        if (this.totalMs != max(0, totalMs)) {
            this.totalMs = max(0, totalMs)
            updateMarkers()
        }
        // The time at the right end of the seek bar (the user, 2026-12-28: with a trim it was the video length)
        val total = format(barEndMs())
        if (totalLabel.text != total) totalLabel.text = total
        // While the user drags the seek bar, the drag controls the time label.
        if (seekSlider.valueIsAdjusting) return
        val now = format(currentMs)
        if (nowLabel.text != now) nowLabel.text = now
        val value = valueAt(currentMs)
        updatingFromPlayer = true
        try {
            seekSlider.value = value
        } finally {
            updatingFromPlayer = false
        }
    }

    /** Clears the time labels and the seek bar, for example before a video is loaded. */
    fun reset() = setTime(0, 0)

    override fun getPreferredSize(): Dimension {
        val insets = insets
        return Dimension(
            insets.left + insets.right + max(transportWidth(direction = true), TIME_WIDTH * 2 + GAP * 2 + 200),
            if (width > 0) heightForWidth(width) else heightOf(timesBelow = false),
        )
    }

    override fun heightForWidth(width: Int): Int = heightOf(timesBelow(width))

    private fun heightOf(timesBelow: Boolean): Int {
        val insets = insets
        val second = when {
            seekRowVisible -> ROW_GAP + SEEK_ROW
            timesBelow -> ROW_GAP + TIME_LINE
            else -> 0
        }
        return insets.top + insets.bottom + playButton.preferredSize.height + second
    }

    /** In one row, true when the buttons (without their direction icons) do not fit on the right of the times. */
    private fun timesBelow(width: Int): Boolean {
        if (seekRowVisible || width <= 0) return false
        val inner = width - insets.left - insets.right
        return transportWidth(direction = false) > inner - timesWidth() - GAP
    }

    /** The row mode of the last layout: a change asks the parent for a new height. */
    private var laidOutTimesBelow = false

    override fun getMinimumSize(): Dimension = Dimension(0, preferredSize.height)

    /**
     * Two rows. The top row has the buttons in the center. The bottom row is the grid "auto 1fr auto" of the design:
     * the seek bar gets the free width. When the buttons do not fit, they hide their direction icons, as on the
     * Points tab.
     */
    override fun doLayout() {
        val insets = insets
        val inner = width - insets.left - insets.right
        // In one row, the times are on the left: the buttons use the width on their right (A138, a narrow video).
        // When the buttons do not fit there, the times go under the buttons (A153).
        val timesBelow = timesBelow(width)
        if (timesBelow != laidOutTimesBelow) {
            laidOutTimesBelow = timesBelow
            // The parents are in their layout now: a change of their size cache shows only after it. So the new height
            // asks for a new layout when this one ends.
            SwingUtilities.invokeLater { revalidate(); repaint() }
        }
        val times = if (seekRowVisible || timesBelow) 0 else timesWidth() + GAP
        val showDirection = transportWidth(direction = true) <= inner - times
        // Still too wide without the direction icons and with the times under them: no key chips (the tooltips name the keys).
        val showKeys = showDirection || transportWidth(direction = false) <= inner - times
        seekButtons.forEach {
            it.showDirection = showDirection
            it.showKeys = showKeys
        }

        // The top row: -5s, -1s, play, +1s, +5s.
        val play = playButton.preferredSize
        val buttonsTop = insets.top
        fun placeButton(component: java.awt.Component, x: Int, size: Dimension) =
            component.setBounds(x, buttonsTop + (play.height - size.height) / 2, size.width, size.height)
        var x = insets.left + max(times, (inner - transportWidth(showDirection, showKeys)) / 2)
        if (seekButtons.isEmpty()) placeButton(playButton, x, play)
        seekButtons.forEachIndexed { index, button ->
            if (index == 2) {
                x += PLAY_MARGIN
                placeButton(playButton, x, play)
                x += play.width + PLAY_MARGIN + SEEK_GAP
            }
            val size = button.preferredSize
            placeButton(button, x, size)
            x += size.width + SEEK_GAP
        }

        if (!seekRowVisible) {
            // One row: "0:42:10 / 1:32:40" on the left of the buttons.
            fun placeTime(component: java.awt.Component, x: Int): Int {
                val w = timeWidth(component)
                component.setBounds(x, buttonsTop + (play.height - TIME_LINE) / 2, w, TIME_LINE)
                return x + w
            }
            if (timesBelow) {
                // The second row: the times in the center, under the buttons.
                val top = buttonsTop + play.height + ROW_GAP
                var tx = insets.left + max(0, (inner - timesWidth()) / 2)
                for ((index, label) in listOf(nowLabel, timeSlash, totalLabel).withIndex()) {
                    val w = timeWidth(label)
                    label.setBounds(tx, top, w, TIME_LINE)
                    tx += w + if (index < 2) 4 else 0
                }
                return
            }
            x = placeTime(nowLabel, insets.left) + 4
            x = placeTime(timeSlash, x) + 4
            placeTime(totalLabel, x)
            return
        }

        // The bottom row: the current time, the seek bar and the video length.
        val rowTop = buttonsTop + play.height + ROW_GAP
        fun place(component: java.awt.Component, x: Int, w: Int, h: Int) =
            component.setBounds(x, rowTop + (SEEK_ROW - h) / 2, w, h)
        x = insets.left
        val nowWidth = max(TIME_WIDTH, nowLabel.preferredSize.width + 2)
        place(nowLabel, x, nowWidth, TIME_LINE)
        x += nowWidth + GAP
        val totalWidth = max(TIME_WIDTH, totalLabel.preferredSize.width + 2)
        val right = width - insets.right
        place(totalLabel, right - totalWidth, totalWidth, TIME_LINE)
        place(seekSlider, x, max(0, right - totalWidth - GAP - x), SEEK_HEIGHT)
    }

    private fun timeWidth(component: java.awt.Component) = component.preferredSize.width + 2

    /** The width of "0:42:10 / 1:32:40" in one row. */
    private fun timesWidth() = timeWidth(nowLabel) + 4 + timeWidth(timeSlash) + 4 + timeWidth(totalLabel)

    private companion object {
        const val PAD_X = 16
        const val PAD_Y = 6
        const val GAP = 14
        const val TIME_WIDTH = 62
        const val TIME_LINE = 18
        const val SEEK_HEIGHT = 20
        const val SEEK_STEPS = 10_000
        const val SEEK_GAP = 6
        const val PLAY_MARGIN = 8
        const val ROW_GAP = 6
        const val SEEK_ROW = 20

        /** hh:mm:ss, as in the design. */
        fun format(ms: Long): String = Timecode.format(max(0, ms)).substring(0, 8)
    }
}

/** The seek bar: a thin track that is lime up to the knob, yellow marks, and a lime knob with a dark ring. */
internal class SeekSliderUI : FlatSliderUI() {
    /** Slider values with a yellow mark on the track. */
    var markers: List<Int> = emptyList()

    override fun getThumbSize(): Dimension = Dimension(KNOB, KNOB)

    override fun paintFocus(g: Graphics) = Unit

    override fun paintTrack(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val y = trackRect.y + trackRect.height / 2.0 - TRACK / 2
            val fill = thumbRect.x + thumbRect.width / 2.0
            g2.color = TRACK_BG
            g2.fill(RoundRectangle2D.Double(0.0, y, slider.width.toDouble(), TRACK, TRACK, TRACK))
            g2.color = Palette.LIME
            g2.fill(RoundRectangle2D.Double(0.0, y, fill, TRACK, TRACK, TRACK))
            g2.color = Palette.YELLOW
            val markTop = trackRect.y + (trackRect.height - MARK_HEIGHT) / 2.0
            markers.forEach { value ->
                val x = xPositionForValue(value) - MARK_WIDTH / 2
                g2.fill(RoundRectangle2D.Double(x, markTop, MARK_WIDTH, MARK_HEIGHT, MARK_WIDTH, MARK_WIDTH))
            }
        } finally {
            g2.dispose()
        }
    }

    override fun paintThumb(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val x = thumbRect.x + (thumbRect.width - KNOB) / 2.0
            val y = thumbRect.y + (thumbRect.height - KNOB) / 2.0
            g2.color = Palette.LIME
            g2.fill(Ellipse2D.Double(x, y, KNOB.toDouble(), KNOB.toDouble()))
            g2.color = Palette.OVERLAY
            g2.fill(Ellipse2D.Double(x + 1, y + 1, KNOB - 2.0, KNOB - 2.0))
            g2.color = Palette.LIME
            g2.fill(Ellipse2D.Double(x + 4, y + 4, KNOB - 8.0, KNOB - 8.0))
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val KNOB = 16
        const val TRACK = 4.0
        const val MARK_WIDTH = 3.0
        const val MARK_HEIGHT = 12.0
        val TRACK_BG get() = Palette.LINE_3
    }
}
