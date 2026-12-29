package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.EndsRecord
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.media.MediaScreen
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.ui.commons.AppLook
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.Palette
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.tabs.points.PointsScoring
import org.litvin.ui.tabs.points.ui.ScoreSettingsEditor
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities

/**
 * The row under the video when the review list is collapsed (the user, 2026-12-28: Delete and "Add point after" were 2
 * times higher than the other buttons), painted by the real review: a point to review, a point with a warning (Dismiss),
 * and all points reviewed. It writes `<out>/dock-<lang>-<theme>-<window width>-<scale>.png`.
 *
 * Usage: ReviewDockSnapshotMain <out>; -Dcard.language=ru (default), -Dcard.theme=dark|light (default dark),
 * -Dcard.scale=1.25 (default), -Dcard.windows=1600,1000 (the widths of the review, default 1600 and 1000).
 */
object ReviewDockSnapshotMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val code = System.getProperty("card.language") ?: "ru"
        val theme = AppTheme.entries.first { it.id == (System.getProperty("card.theme") ?: "dark") }
        val scale = System.getProperty("card.scale")?.toDouble() ?: 1.25
        val widths = (System.getProperty("card.windows") ?: "1600,1000").split(',').map { it.trim().toInt() }
        // The text settings of the app (SwingMainApp): antialiased text with fractional widths
        System.setProperty("swing.aatext", "true")
        System.setProperty("awt.useSystemAAFontSettings", "on")
        System.setProperty("sun.java2d.fractionalmetrics", "on")
        I18n.install(Messages.of(AppLanguage.ofCode(code)!!))
        SwingUtilities.invokeAndWait { AppLook.start(theme) }
        val out = File(args[0]).apply { mkdirs() }
        widths.forEach { w -> SwingUtilities.invokeAndWait { render(out, code, theme, scale, w) } }
        System.exit(0)
    }

    private fun render(out: File, code: String, theme: AppTheme, scale: Double, windowWidth: Int) {
        val dir = Files.createTempDirectory("review-dock").toFile()
        val points = ReviewOptionBSnapshotMain.points()
        ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
        EndsRecord.write(dir, EndsRecord(skipped = true))
        val scoring = PointsScoring(
            onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
            onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
        )
        scoring.load(dir.path)
        scoring.setPoints(points)
        val host = ReviewOptionBSnapshotMain.Host(points, scoring)
        val review = RoughReview(FakeMediaPlayer(MediaScreen.REPLAY_EDITOR), File("video.mp4"), AdjustmentsV1(), host, "p1", dir, labelMode = false) {}
        fun key(k: String) = review.actionMap.get("review.$k").actionPerformed(null)
        repeat(8) { key("Q"); key("R") }
        scoring.setServerOf("p1", 1)
        scoring.setServerOf("p3", 2)
        review.pointsChanged()
        val frame = JFrame().apply {
            contentPane = review
            setSize(windowWidth, 820)
            addNotify()
            validate()
        }
        // The head of the open side with the warning of the run (2026-12-28: the warning was cut at the right edge)
        if (System.getProperty("card.head") == "true") {
            val warning = descendants(review).first { it.name == "review-warning" } as javax.swing.JLabel
            val side = descendants(review).first { it.name == "review-side" }
            val fm = warning.getFontMetrics(warning.font)
            println(
                "warning: bounds ${warning.bounds}, parent ${warning.parent.width}, side ${side.width}, text width " +
                    "${fm.stringWidth(warning.text)}, painted ${org.litvin.ui.commons.UiKit.textWidth(warning.text, warning.font)}",
            )
            val view = java.awt.Rectangle(0, 0, warning.width, warning.height)
            val clipped = javax.swing.SwingUtilities.layoutCompoundLabel(
                warning, fm, warning.text, warning.icon, warning.verticalAlignment, warning.horizontalAlignment,
                warning.verticalTextPosition, warning.horizontalTextPosition, view, java.awt.Rectangle(), java.awt.Rectangle(), warning.iconTextGap,
            )
            println("  ui ${warning.ui.javaClass.name}, html ${warning.getClientProperty("html")}, clipped '$clipped', text '${warning.text}'")
            var c: Component? = warning
            while (c != null && c !== review) { println("  ${c.javaClass.name.substringAfterLast('.')} ${c.name} ${c.bounds}"); c = c.parent }
            val area = javax.swing.SwingUtilities.convertRectangle(warning.parent.parent, warning.parent.bounds, review)
            val image = BufferedImage(((side.width + 20) * scale).toInt(), ((area.y + area.height + 10) * scale).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.scale(scale, scale)
            review.printAll(g)
            g.dispose()
            val file = File(out, "head-$code-${theme.id}-$windowWidth-${(scale * 100).toInt()}.png")
            ImageIO.write(image, "png", file)
            println("wrote $file")
        }
        // As in the app: the side is open first (its pair of Delete and Add can be one over the other), then collapsed
        review.setSideCollapsed(true)
        frame.validate()
        val dock = descendants(review).first { it.name == "review-dock" }
        fun shot(): BufferedImage {
            frame.validate()
            val image = BufferedImage((dock.width * scale).toInt(), (dock.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.scale(scale, scale)
            dock.printAll(g)
            g.dispose()
            return image
        }
        val shots = mutableListOf<BufferedImage>()
        review.selectPoint("p10")
        shots += shot()                                                     // a point to review
        review.gameWarningIds.firstOrNull()?.let { review.selectPoint(it); shots += shot() }  // a warning: Dismiss
        repeat(points.size) { key("R") }
        shots += shot()                                                     // all points reviewed
        val gap = (14 * scale).toInt()
        val image = BufferedImage(shots.maxOf { it.width } + 2 * gap, shots.sumOf { it.height } + gap * (shots.size + 1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Palette.BG
        g.fillRect(0, 0, image.width, image.height)
        var y = gap
        shots.forEach { g.drawImage(it, gap, y, null); y += it.height + gap }
        g.dispose()
        val file = File(out, "dock-$code-${theme.id}-$windowWidth-${(scale * 100).toInt()}.png")
        ImageIO.write(image, "png", file)
        println("wrote $file (dock height ${dock.height})")
        frame.dispose()
        review.close()
        dir.deleteRecursively()
    }

    private fun descendants(c: Component): List<Component> =
        listOf(c) + ((c as? Container)?.components?.flatMap { descendants(it) } ?: emptyList())
}
