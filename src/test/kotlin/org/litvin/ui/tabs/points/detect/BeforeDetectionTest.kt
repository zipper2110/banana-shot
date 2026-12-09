package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.TrimRange
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.ui.commons.TrimClock
import org.litvin.ui.commons.TrimEnd
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests of the "Before the detection" window (A81). */
class BeforeDetectionTest {
    private class Player : SwingMediaPlayer {
        override val component: Component = JPanel()
        override var onReady: (() -> Unit)? = null
        override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
        override var onTimeChanged: ((Long) -> Unit)? = null
        override var onVideoBoundsChanged: (() -> Unit)? = null
        override var onPlaybackRestart: (() -> Unit)? = null
        var timeMs = 0L
        var loaded: File? = null
        var closed = false
        override fun load(file: File) { loaded = file }
        override fun play() = Unit
        override fun pause() = Unit
        override fun seek(ms: Long) { timeMs = ms }
        override fun setRate(rate: Float) = Unit
        override fun status() = PlayerStatus.PAUSED
        override fun currentTimeMs() = timeMs
        override fun totalDurationMs() = DURATION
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

    private fun window(initial: TrimRange? = null, player: Player = Player()) =
        BeforeDetection(JPanel(), player, File("match.mov"), DURATION, initial)

    private fun Container.find(name: String): Component? {
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }

    @Test
    fun `the window starts with the trim of the project and shows it on the cards`() {
        val player = Player()
        SwingUtilities.invokeAndWait {
            val before = window(TrimRange(554_000, 5_320_000), player)
            val dialog = before.build()
            try {
                assertEquals(File("match.mov"), player.loaded)
                assertEquals(TrimRange(554_000, 5_320_000), before.range)
                assertEquals(TrimClock.clock(554_000), before.cards.getValue(TrimEnd.START).timeText)
                assertEquals(554_000, player.timeMs)                          // the video shows the match start
                assertTrue(dialog.contentPane.find("before-detect-reason") != null)
                assertTrue(dialog.contentPane.find("before-detect-load")?.isVisible == true)  // A135: the load note
                snapshot(dialog, "before-detection")
            } finally {
                dialog.dispose()
            }
        }
        SwingUtilities.invokeAndWait { }                                      // the window-closed event
        assertTrue(player.closed)                                             // the window owns the player
    }

    @Test
    fun `the end cards set the range at the playhead, and Detect gives the range`() {
        SwingUtilities.invokeAndWait {
            val player = Player()
            val before = window(player = player)
            val dialog = before.build()
            try {
                assertEquals(TrimRange(0, DURATION), before.range)            // no trim: the full video
                player.timeMs = 1_200_000
                before.cards.getValue(TrimEnd.START).setButton.doClick()
                player.timeMs = 5_000_000
                before.cards.getValue(TrimEnd.END).setButton.doClick()
                (dialog.contentPane.find("before-detect-start") as JButton).doClick()
            } finally {
                dialog.dispose()
            }
            assertEquals(MatchRangeChoice.Range(TrimRange(1_200_000, 5_000_000)), before.choice)
        }
    }

    @Test
    fun `an end cannot pass the other end`() {
        SwingUtilities.invokeAndWait {
            val before = window(TrimRange(100_000, 200_000))
            val dialog = before.build()
            try {
                before.setEnd(TrimEnd.START, 300_000)
                assertEquals(200_000 - TrimRange.MIN_LENGTH_MS, before.range.startMs)
                before.setEnd(TrimEnd.END, 10_000_000)
                assertEquals(DURATION, before.range.endMs)
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `Use the full video gives the full video, and Cancel gives nothing`() {
        SwingUtilities.invokeAndWait {
            val full = window(TrimRange(100_000, 200_000))
            val dialog = full.build()
            (dialog.contentPane.find("before-detect-full") as JButton).doClick()
            dialog.dispose()
            assertEquals(MatchRangeChoice.FullVideo, full.choice)

            val cancel = window()
            val second = cancel.build()
            (second.contentPane.find("before-detect-cancel") as JButton).doClick()
            second.dispose()
            assertNull(cancel.choice)
        }
    }

    /** With the environment variable DETECT_SNAPSHOT (a folder), writes a PNG of the window content. */
    private fun snapshot(dialog: javax.swing.JDialog, name: String) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        val content = dialog.contentPane
        content.setSize(content.preferredSize)
        content.doLayout()
        layoutAll(content)
        val image = BufferedImage(content.width.coerceAtLeast(1), content.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        content.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }

    private fun layoutAll(c: Container) {
        c.doLayout()
        c.components.filterIsInstance<Container>().forEach { layoutAll(it) }
    }

    private companion object {
        const val DURATION = 5_546_000L
    }
}
