package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.litvin.ScoreboardComponent
import org.litvin.ScoreboardTimelineBuilder
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectResult
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardLayouts
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.ScoreboardSceneImage
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Off-screen pictures of the review window on the detection of the iPhone project (A82), for a check by eye. The test
 * runs only when the property `detect.snapshot` (or DETECT_SNAPSHOT) names a folder and the lab work folder is there.
 * A key frame of the detection stands in for the video, and the scoreboard is drawn with Java2D (the app draws the
 * same scene with libass). The player names are test names.
 */
class ReviewIphoneSnapshotTest {
    private val work = File("D:/bananashot-lab/app/iPhone 2026-03-17 (auto)-00bf91bf")
    private val players = ScorePlayers("Anna", "Bea")
    private val style = ScoreboardSettingsV1()

    private class Host(
        val list: List<PointV1>,
        val rallies: Map<String, org.litvin.autodetect.DetectedRally>,
        val winners: MutableMap<String, Outcome>,
        override val players: ScorePlayers,
        val board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>?,
    ) : ReviewHost {
        override fun points() = list
        override fun winnerOf(pointId: String) = winners[pointId] ?: Outcome.NONE
        override fun nearPlayerOf(pointId: String) = list.firstOrNull { it.id == pointId }?.auto?.nearPlayer
        override fun setWinner(pointId: String, winner: Outcome) {
            winners[pointId] = winner
        }
        override fun setBounds(pointId: String, startMs: Long, endMs: Long) = false
        override fun deletePoint(pointId: String) = Unit
        override fun addPoint(startMs: Long, endMs: Long): String? = null
        override fun markChecked(pointIds: Collection<String>) = Unit
        override fun swapWinners(pointIds: Set<String>) = Unit
        override fun detectionOf(pointId: String) = rallies[pointId]
        override fun reviewTab() = ReviewTab.USER.name
        override fun scoreboardAt(timeMs: Long) = board(timeMs)
    }

    /** A player that shows the key frame of the play time, and the scoreboard of the host over it. */
    private class Player(val frames: List<Pair<Double, File>>, val board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>?) : SwingMediaPlayer {
        var timeMs = 0L
        override val component: Component = object : JPanel() {
            override fun paintComponent(g: Graphics) {
                val g2 = g as Graphics2D
                g2.color = Palette.VIDEO_BG
                g2.fillRect(0, 0, width, height)
                val t = timeMs / 1000.0
                val file = frames.lastOrNull { it.first <= t }?.second ?: return
                val image = ImageIO.read(file) ?: return
                val scale = min(width.toDouble() / image.width, height.toDouble() / image.height)
                val w = image.width * scale
                val h = image.height * scale
                val x = (width - w) / 2
                val y = (height - h) / 2
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g2.drawImage(image, x.roundToInt(), y.roundToInt(), w.roundToInt(), h.roundToInt(), null)
                board(timeMs)?.let { (scene, style) ->
                    val place = ScoreboardAss.place(scene, style, x, y, w, h)
                    ScoreboardSceneImage.draw(g2, scene, place.x, place.y, place.scale)
                }
            }
        }
        override var onReady: (() -> Unit)? = null
        override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
        override var onTimeChanged: ((Long) -> Unit)? = null
        override fun load(file: File) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seek(ms: Long) { timeMs = ms }
        override fun setRate(rate: Float) = Unit
        override fun status() = PlayerStatus.PAUSED
        override fun currentTimeMs() = timeMs
        override fun totalDurationMs() = 5_546_000L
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
        override fun close() = Unit
    }

    @Test
    fun `the review window on the iPhone project, with a 2nd serve point and a net event`() {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT")
        assumeTrue(folder != null && File(work, "result.json").isFile && File(work, "overlay.json").isFile)
        val rallies = DetectResult.read(File(work, "result.json")).rallies
        val points = rallies.mapIndexed { index, rally ->
            PointV1(
                id = "r$index", startMs = (rally.start * 1000).roundToInt(), endMs = (rally.end * 1000).roundToInt(),
                auto = AutoMarkV1(
                    if (rally.kind == "short") AutoKind.SHORT else AutoKind.RALLY,
                    rally.confidence?.let { (it * 100).roundToInt() }, false, rally.p1Near?.let { if (it) 1 else 2 },
                ),
            )
        }
        val winners = rallies.indices.associate { index ->
            "r$index" to when (rallies[index].winner) {
                "P1" -> Outcome.P1
                "P2" -> Outcome.P2
                else -> Outcome.NONE
            }
        }.toMutableMap()
        // The spans of the board, as the Points tab builds them (PointsScoring.rebuildSpans).
        val spans = ScoreboardTimelineBuilder.build(
            points = points, outcomes = winners, idleTrim = false, player1Name = players.p1Name, player2Name = players.p2Name,
            fullVideo = true, preview = true,
        )
        val board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>? = { ms ->
            spans.lastOrNull { it.startMs <= ms && ms < it.endMs }?.let { ScoreboardLayouts.scene(ScoreboardComponent.display(it), style) to style }
        }
        val times = File(work, "kf_times.csv").readLines().mapNotNull { it.trim().toDoubleOrNull() }
        val frames = times.mapIndexed { index, t -> t to File(work, "kf/%05d.jpg".format(index + 1)) }
        val host = Host(points, rallies.indices.associate { "r$it" to rallies[it] }, winners, players, board)

        // Rally 16: a first serve into the net before it; the play time is after the third shot lands in.
        // Rally 32: its last shot goes into the net at 1781.0 s.
        val second = shot(host, frames, board, folder!!, "review-iphone-2nd-serve", "r16", 1_248_800)
        assertTrue(second.secondServeShown)
        assertTrue(second.eventText.endsWith("The ball bounced in."), second.eventText)
        val net = shot(host, frames, board, folder, "review-iphone-net", "r32", 1_781_300)
        assertEquals(false, net.secondServeShown)
        assertTrue(net.eventText.endsWith("The ball went into the net."), net.eventText)
    }

    private class Shown(val secondServeShown: Boolean, val eventText: String)

    private fun shot(
        host: Host,
        frames: List<Pair<Double, File>>,
        board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>?,
        folder: String,
        name: String,
        pointId: String,
        timeMs: Long,
    ): Shown {
        val player = Player(frames, board)
        lateinit var window: ReviewWindow
        SwingUtilities.invokeAndWait {
            window = ReviewWindow(null, player, File("D:/IMG_0004.MOV"), AdjustmentsV1(), host, DetectImport.OverlayInfo(File(work, "overlay.json"), null), pointId) {}
        }
        try {
            // A background thread reads the overlay file (14 MB) for the court panel.
            val deadline = System.currentTimeMillis() + 120_000
            var ready = false
            while (!ready && System.currentTimeMillis() < deadline) {
                SwingUtilities.invokeAndWait { ready = window.courtReady }
                if (!ready) Thread.sleep(200)
            }
            assertTrue(ready, "the overlay file is not read")
            player.timeMs = timeMs
            player.onTimeChanged?.invoke(timeMs)
            lateinit var shown: Shown
            SwingUtilities.invokeAndWait {
                window.setSize(1500, 950)
                window.addNotify()
                window.validate()
                val pane = window.contentPane
                val image = BufferedImage(pane.width.coerceAtLeast(1), pane.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                pane.printAll(g)
                g.dispose()
                ImageIO.write(image, "png", File(folder, "$name.png"))
                shown = Shown(window.courtPanel.secondServeShown, window.courtPanel.eventText)
                listOf("review-court", "review-last-event").forEach { part ->
                    assertTrue((window.courtPanel.find(part)?.height ?: 0) > 0, "$part has no height")
                }
            }
            return shown
        } finally {
            SwingUtilities.invokeAndWait { window.close() }
        }
    }
}

private fun java.awt.Container.find(name: String): Component? {
    for (child in components) {
        if (child.name == name) return child
        if (child is java.awt.Container) child.find(name)?.let { return it }
    }
    return null
}
