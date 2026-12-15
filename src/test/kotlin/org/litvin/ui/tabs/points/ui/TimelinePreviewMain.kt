package org.litvin.ui.tabs.points.ui

import org.litvin.points.CommentV1
import org.litvin.points.PointV1
import org.litvin.points.ReplayV1
import java.awt.BorderLayout
import java.awt.RenderingHints
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.JWindow
import javax.swing.SwingUtilities
import org.litvin.ui.commons.AppLook
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.HintRegistry

/**
 * Renders the Points timeline of a long match to PNG files off screen, and measures its paint time. No window shows.
 *
 * The match: 2.5 h of video, 200 points, a replay on every 10th point, 60 comments, the playhead in the middle.
 *
 * Run: `mvn -q test-compile exec:java -Dexec.classpathScope=test
 * -Dapp.mainClass=org.litvin.ui.tabs.points.ui.TimelinePreviewMainKt "-Dexec.args=--out=<folder>"`
 *
 * It writes the fit view and two zoom levels, each at 100 % and 125 %, and prints the paint time of each view.
 *
 * Options: `--out=` (default `target/timeline-preview`), `--width=` (default 1600), `--paints=` (default 100).
 *
 * With `--mode=hint` it writes only `timeline-hint-125.png`: the zoom hint balloon above the timeline, at 125 %, with
 * the look of the app. The balloon needs a real window, so a frame shows for a moment, off screen and with no focus.
 */
fun main(args: Array<String>) {
    val options = args.mapNotNull { arg -> arg.removePrefix("--").split("=", limit = 2).takeIf { it.size == 2 } }
        .associate { (key, value) -> key to value }
    val out = File(options["out"] ?: "target/timeline-preview").apply { mkdirs() }
    val width = options["width"]?.toInt() ?: 1600
    val paints = options["paints"]?.toInt() ?: 100
    if (options["mode"] == "hint") {
        SwingUtilities.invokeAndWait { renderHint(out, width) }
        // The look and feel and the window leave AWT threads. Stop them, so that exec:java ends.
        kotlin.system.exitProcess(0)
    }
    SwingUtilities.invokeAndWait {
        val sample = TimelinePreviewSample()
        val timeline = sample.timeline().apply { setSize(width, preferredSize.height) }
        val middle = sample.timeMs
        // The fit view, then 10 min and 30 s across the track, around the playhead.
        val views = listOf("fit" to null, "zoom-10min" to 300_000L, "zoom-30s" to 15_000L)
        for ((name, half) in views) {
            if (half != null) timeline.showSourceRangeForTest(middle - half, middle + half)
            for (scale in listOf(1.0, 1.25)) {
                val file = File(out, "timeline-$name-${(scale * 100).toInt()}.png")
                ImageIO.write(TimelinePreviewSample.render(timeline, scale), "png", file)
                println("wrote ${file.absolutePath}")
            }
            println(String.format(Locale.ROOT, "paint %s: %.2f ms", name, TimelinePreviewSample.paintMs(timeline, paints)))
        }
    }
}

/** The long match of [main]. */
internal class TimelinePreviewSample {
    val durationMs = 9_000_000L
    val points: List<PointV1> = (0 until 200).map { index ->
        val start = 60_000 + index * 44_000
        val length = 4_000 + (index * 7_919) % 14_000
        val replays = if (index % 10 == 3) listOf(ReplayV1(start + length - 3_000, start + length, speed = 0.5)) else emptyList()
        PointV1("p$index", start, start + length, favorite = index % 17 == 0, replays = replays)
    }
    val comments: List<CommentV1> = (1..60).map { id ->
        CommentV1(id, 90_000 + id * 140_000 + (id % 3) * 2_000, 3_000, "Comment $id", if (id % 2 == 0) "#4FC3F7" else "#FFD54F")
    }
    var timeMs = durationMs / 2

    fun timeline() = SwingTimelineComponent(
        timeProvider = { timeMs },
        durationProvider = { durationMs },
        pointsProvider = { points },
        onSeekRequested = { timeMs = it },
        commentsProvider = { comments },
        selectedPointIdProvider = { "p100" },
    )

    companion object {
        /** The timeline at [scale] (1.25 = a screen at 125 %). */
        fun render(timeline: SwingTimelineComponent, scale: Double): BufferedImage {
            val image = BufferedImage((timeline.width * scale).toInt(), (timeline.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.scale(scale, scale)
            timeline.paint(g)
            g.dispose()
            return image
        }

        /** The mean paint time in ms over [paints] paints, after 20 paints to warm up. */
        fun paintMs(timeline: SwingTimelineComponent, paints: Int): Double {
            val image = BufferedImage(timeline.width, timeline.height, BufferedImage.TYPE_INT_RGB)
            fun once() {
                val g = image.createGraphics()
                timeline.paint(g)
                g.dispose()
            }
            repeat(20) { once() }
            val start = System.nanoTime()
            repeat(paints) { once() }
            return (System.nanoTime() - start) / 1e6 / paints
        }
    }
}

/** Writes the zoom hint balloon above the timeline at 125 %. */
private fun renderHint(out: File, width: Int) {
    AppLook.start(AppTheme.DARK)
    val sample = TimelinePreviewSample()
    val timeline = sample.timeline()
    val frame = JFrame().apply {
        isUndecorated = true
        isAutoRequestFocus = false
        contentPane.add(JPanel(), BorderLayout.CENTER)
        contentPane.add(timeline, BorderLayout.SOUTH)
        setBounds(-10_000, -10_000, width, 260 + timeline.preferredSize.height)
        isVisible = true
        validate()
    }
    val registry = object : HintRegistry {
        override fun isDismissed(hint: HintId) = false
        override fun dismiss(hint: HintId) = Unit
        override fun resetAll() = Unit
    }
    TimelineZoomHint.show(HintController(registry), timeline, sample.durationMs)
    val balloon = Window.getWindows().filterIsInstance<JWindow>().first { it.name == HintBalloon.HOST_NAME && it.isVisible }
    val scale = 1.25
    val image = BufferedImage((frame.width * scale).toInt(), (frame.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.scale(scale, scale)
    frame.rootPane.printAll(g)
    g.translate(balloon.x - frame.x, balloon.y - frame.y)
    balloon.contentPane.printAll(g)
    g.dispose()
    val file = File(out, "timeline-hint-125.png")
    ImageIO.write(image, "png", file)
    println("wrote ${file.absolutePath}")
    balloon.dispose()
    frame.dispose()
}
