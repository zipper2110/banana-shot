package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import java.awt.Component
import java.io.File
import javax.swing.JPanel

/** A player with no video for the tests of the match range step: it keeps the time, the file and the close. */
internal class FakeMediaPlayer(private val durationMs: Long) : SwingMediaPlayer {
    override val component: Component = JPanel()
    override var onReady: (() -> Unit)? = null
    override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
    override var onTimeChanged: ((Long) -> Unit)? = null
    override var onVideoBoundsChanged: (() -> Unit)? = null
    override var onPlaybackRestart: (() -> Unit)? = null
    var timeMs = 0L
    var loaded: File? = null
    var closed = false
    private var playing = false
    override fun load(file: File) { loaded = file }
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun seek(ms: Long) { timeMs = ms }
    override fun setRate(rate: Float) = Unit
    override fun status() = if (playing) PlayerStatus.PLAYING else PlayerStatus.PAUSED
    override fun currentTimeMs() = timeMs
    override fun totalDurationMs() = durationMs
    override fun isAdjustSupported() = true
    override fun applyColorAdjustments(adj: AdjustmentsV1) = Unit
    override fun applyGeometryAdjustments(adj: AdjustmentsV1) = true
    override fun applyPreviewAdjustments(adj: AdjustmentsV1) = Unit
    override fun applyPreviewRotation(rotationDeg: Float, reason: String) = Unit
    override fun setPreviewOverlay(overlay: VideoOverlay?) = Unit
    override fun stepFrameForward(maximumTimeMs: Long): Long = timeMs
    override fun stepFrameBackward(minimumTimeMs: Long): Long = timeMs
    override fun nextFrame() = Unit
    override fun setSubtitleFile(file: File) = true
    override fun activatePreview(reason: String) = Unit
    override fun deactivatePreview(reason: String) = Unit
    override fun close() { closed = true }
}
