package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JButton
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A197 (way B): the review window of the first release ([RoughReview]) on [ReviewPoints] only. No window shows on the
 * screen. With -Ddetect.snapshot=<folder> the test writes a picture of the window.
 */
class RoughReviewTest {
    private class Host(var list: List<PointV1>) : ReviewPoints {
        override val players = ScorePlayers("Anna", "Bea")
        val winners = mutableMapOf<String, Outcome>()
        var warningList = emptyList<String>()
        var layers = emptySet<String>()
        val declined = mutableListOf<String>()
        private var next = 0

        override fun points() = list.sortedBy { it.startMs }
        override fun winnerOf(pointId: String) = winners[pointId] ?: Outcome.NONE
        override fun setBounds(pointId: String, startMs: Long, endMs: Long): Boolean {
            if (endMs <= startMs) return false
            list = list.map { if (it.id == pointId) it.copy(startMs = startMs.toInt(), endMs = endMs.toInt()) else it }
            return true
        }
        override fun deletePoint(pointId: String) {
            list = list.filter { it.id != pointId }
        }
        override fun declinePoint(pointId: String) {
            declined += pointId
            deletePoint(pointId)
        }
        override fun restorePoint(point: PointV1, winner: Outcome): Boolean {
            list = list + point
            winners[point.id] = winner
            return true
        }
        override fun addPoint(startMs: Long, endMs: Long): String = "new${next++}".also { id ->
            list = list + PointV1(id = id, startMs = startMs.toInt(), endMs = endMs.toInt())
        }
        override fun markChecked(pointIds: Collection<String>) {
            list = list.map { if (it.id in pointIds && it.auto != null) it.copy(auto = it.auto.copy(checked = true)) else it }
        }
        override fun warnings() = warningList
        override fun overlayLayers() = layers
        override fun setOverlayLayers(layers: Set<String>) {
            this.layers = layers
        }

        fun open() = list.filter { it.auto?.checked == false }.map { it.id }
    }

    private class Player : SwingMediaPlayer {
        override val component: Component = JPanel()
        override var onReady: (() -> Unit)? = null
        override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
        override var onTimeChanged: ((Long) -> Unit)? = null
        var timeMs = 0L
        var playing = false
        var closed = false
        override fun load(file: File) = Unit
        override fun play() { playing = true }
        override fun pause() { playing = false }
        override fun seek(ms: Long) { timeMs = ms }
        override fun setRate(rate: Float) = Unit
        override fun status() = if (playing) PlayerStatus.PLAYING else PlayerStatus.PAUSED
        override fun currentTimeMs() = timeMs
        override fun totalDurationMs() = 600_000L
        override fun isAdjustSupported() = true
        override fun applyColorAdjustments(adj: AdjustmentsV1) = Unit
        override fun applyGeometryAdjustments(adj: AdjustmentsV1) = true
        override fun applyPreviewAdjustments(adj: AdjustmentsV1) = Unit
        override fun applyPreviewRotation(rotationDeg: Float, reason: String) = Unit
        override fun setPreviewOverlay(overlay: VideoOverlay?) = Unit
        override fun stepFrameForward(maximumTimeMs: Long): Long { timeMs += 33; return timeMs }
        override fun stepFrameBackward(minimumTimeMs: Long): Long { timeMs -= 33; return timeMs }
        override fun nextFrame() = Unit
        override fun setSubtitleFile(file: File) = true
        override fun activatePreview(reason: String) = Unit
        override fun deactivatePreview(reason: String) = Unit
        override fun close() { closed = true }
    }

    private class Opened(val window: RoughReview, val host: Host, val player: Player) {
        var closedCalls = 0
        fun click(name: String) = (window.contentPane.find(name) as JButton).doClick()
        fun key(key: String) = window.rootPane.actionMap.get("review.$key").actionPerformed(null)
        fun text(name: String) = (window.contentPane.find(name) as JLabel).text
        fun shown(name: String) = window.contentPane.find(name)?.isVisible == true
        val list get() = window.contentPane.find("review-list") as javax.swing.JList<*>
    }

    private fun review(vararg points: PointV1, setup: Host.() -> Unit = {}, block: Opened.() -> Unit) {
        SwingUtilities.invokeAndWait {
            val host = Host(points.toList()).apply(setup)
            val player = Player()
            lateinit var opened: Opened
            val window = RoughReview(null, player, File("video.mp4"), AdjustmentsV1(), host, null) { opened.closedCalls++ }
            opened = Opened(window, host, player)
            try {
                opened.block()
            } finally {
                window.close()
            }
        }
    }

    @Test
    fun `the release review has the points and no lab parts, and Accept all marks them and closes`() =
        review(rough("a", 10_000), rough("b", 30_000), setup = { warningList = listOf("No tennis court found in the video.") }) {
            listOf("review-tab", "points-serve", "review-near", "review-server", "review-serve-side", "review-overlay-row",
                "review-court-switch", "review-colors-help", "review-evidence", "review-note", "review-check").forEach {
                assertNull(window.contentPane.find(it), it)
            }
            assertNull(window.rootPane.actionMap.get("review.S"))
            assertNull(window.rootPane.actionMap.get("review.V"))
            assertEquals("To review: 2 of 2 points", text("review-count"))
            assertTrue(text("review-warning").contains("No tennis court found in the video."))
            assertEquals("Point 1 · 00:00:10.0 · 10.0\u00A0s", text("review-point-title"))
            assertEquals(2, list.model.size)
            snapshot(window, "rough-review")
            key("R")                                                              // accept a, and play b
            assertEquals(listOf("b"), host.open())
            assertEquals("Point 2 · 00:00:30.0 · 10.0\u00A0s", text("review-point-title"))
            assertTrue(player.playing)
            click("review-accept-all")
            assertEquals(emptyList(), host.open())
            assertEquals(1, closedCalls)
            assertTrue(player.closed)
        }

    @Test
    fun `delete, add and undo work as in the lab review`() = review(rough("a", 10_000), rough("b", 30_000), rough("c", 50_000)) {
        key("DELETE")                                                             // an automatic point goes with no question
        assertEquals(listOf("a"), host.declined)
        assertEquals(listOf("b", "c"), host.points().map { it.id })
        key("ctrl Z")
        assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
        assertEquals("Point 1 · 00:00:10.0 · 10.0\u00A0s", text("review-point-title"))
        key("N")                                                                  // a point after a, up to b
        val added = host.points().map { it.id } - setOf("a", "b", "c")
        assertEquals(1, added.size)
        assertEquals(4, list.model.size)
        key("ctrl Z")
        assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
    }

    @Test
    fun `I and O move the bounds, and the point is then reviewed`() = review(rough("a", 10_000), rough("b", 30_000)) {
        player.timeMs = 12_000
        key("I")
        assertEquals(12_000, host.points().first().startMs)
        player.timeMs = 19_000
        key("O")
        assertEquals(19_000, host.points().first().endMs)
        assertEquals(listOf("b"), host.open())
    }

    @Test
    fun `a long gap has a gap row with Play, Add and Nothing missing`() {
        val starts = listOf(10_000, 40_000, 70_000, 100_000, 130_000, 160_000, 190_000, 270_000, 300_000, 330_000)
        review(*starts.mapIndexed { i, s -> rough("p$i", s) }.toTypedArray()) {
            assertEquals(listOf("p6|p7"), window.gapKeys)
            assertEquals(11, list.model.size)
            assertTrue(window.contentPane.find("review-next-gap")!!.isEnabled)
            window.setSize(1300, 780)
            window.addNotify()
            window.validate()
            list.setSize(420, list.preferredSize.height)
            assertNotNull(window.gapButtonBounds(7, ReviewGapAction.PLAY))
            snapshot(window, "rough-review-gap")
            key("G")
            assertEquals(190_000L + 10_000, player.timeMs)                        // the gap plays from the end of p6
            assertTrue(player.playing)
            window.gapAction("p6|p7", ReviewGapAction.ADD)
            assertEquals(11, host.points().size)
            key("ctrl Z")
            window.gapAction("p6|p7", ReviewGapAction.CLOSE)
            assertEquals(emptyList(), window.gapKeys)
            assertFalse(window.contentPane.find("review-next-gap")!!.isEnabled)
        }
    }

    @Test
    fun `Fast review keeps its choice with the other saved choices`() = review(rough("a", 10_000), setup = { layers = setOf("COURT_OFF") }) {
        val fast = window.contentPane.find("review-fast") as org.litvin.ui.commons.SwitchBox
        assertFalse(fast.isSelected)
        fast.doClick()
        assertEquals(setOf("COURT_OFF", "FAST_REVIEW"), host.layers)
        fast.doClick()
        assertEquals(setOf("COURT_OFF"), host.layers)
    }

    private fun snapshot(window: RoughReview, name: String, height: Int = 780) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        window.setSize(1300, height)
        window.addNotify()
        window.validate()
        val pane = window.contentPane
        val image = BufferedImage(pane.width.coerceAtLeast(1), pane.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        pane.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }

    private companion object {
        /** A point of a Rough run: a rally with no winner and no near end. */
        fun rough(id: String, startMs: Int) = PointV1(id = id, startMs = startMs, endMs = startMs + 10_000, auto = AutoMarkV1(AutoKind.RALLY, null, false))
    }
}

private fun Container.find(name: String): Component? {
    for (child in components) {
        if (child.name == name) return child
        if (child is Container) child.find(name)?.let { return it }
    }
    return null
}
