package org.litvin.ui.intro

import org.litvin.media.PlayerStatus
import org.litvin.media.ReplaySound
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.adjustments.AdjustmentsV1
import java.awt.Component
import java.io.File
import javax.swing.JPanel

/** A player that keeps the calls of the intro window. */
internal class IntroFakePlayer(override val component: Component = JPanel()) : SwingMediaPlayer {
    override var onReady: (() -> Unit)? = null
    override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
    override var onTimeChanged: ((Long) -> Unit)? = null
    val calls = mutableListOf<String>()
    var sound: ReplaySound? = null
    var subtitles: File? = null
    override fun load(file: File) {
        calls += "load ${file.name}"
    }
    override fun play() {
        calls += "play"
    }
    override fun pause() {
        calls += "pause"
    }
    override fun seek(ms: Long) {
        calls += "seek $ms"
    }
    override fun setReplaySound(sound: ReplaySound?) {
        this.sound = sound
    }
    override fun setRate(rate: Float) = Unit
    override fun status() = PlayerStatus.UNKNOWN
    override fun currentTimeMs() = 0L
    override fun totalDurationMs() = 20_000L
    override fun isAdjustSupported() = true
    override fun applyColorAdjustments(adj: AdjustmentsV1) = Unit
    override fun applyGeometryAdjustments(adj: AdjustmentsV1) = true
    override fun applyPreviewAdjustments(adj: AdjustmentsV1) = Unit
    override fun applyPreviewRotation(rotationDeg: Float, reason: String) = Unit
    override fun setPreviewOverlay(overlay: VideoOverlay?) = Unit
    override fun stepFrameForward(maximumTimeMs: Long) = 0L
    override fun stepFrameBackward(minimumTimeMs: Long) = 0L
    override fun nextFrame() = Unit
    override fun setSubtitleFile(file: File): Boolean {
        subtitles = file
        return true
    }
    override fun activatePreview(reason: String) = Unit
    override fun deactivatePreview(reason: String) = Unit
    override fun close() {
        calls += "close"
    }
}
