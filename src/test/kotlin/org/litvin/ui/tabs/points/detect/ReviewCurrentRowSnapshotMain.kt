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
import javax.swing.JList
import javax.swing.SwingUtilities

/**
 * The current point row of the review list (the user, 2026-12-27, look D of design/review-current-row), painted by the
 * real review: a normal current row, a current row with a warning, a reviewed current row, and a current row with a
 * star, each with the row before and after it. It writes `<out>/current-row-<lang>-<theme>-<scale>.png`.
 *
 * Usage: ReviewCurrentRowSnapshotMain <out>; -Dcard.language=ru (default), -Dcard.theme=dark|light (default dark),
 * -Dcard.scale=1.25 (default), -Dcard.width=<px> (the width of the list, default 360).
 */
object ReviewCurrentRowSnapshotMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val code = System.getProperty("card.language") ?: "ru"
        val theme = AppTheme.entries.first { it.id == (System.getProperty("card.theme") ?: "dark") }
        val scale = System.getProperty("card.scale")?.toDouble() ?: 1.25
        val width = System.getProperty("card.width")?.toInt() ?: 360
        I18n.install(Messages.of(AppLanguage.ofCode(code)!!))
        SwingUtilities.invokeAndWait { AppLook.start(theme) }
        val out = File(args[0]).apply { mkdirs() }
        SwingUtilities.invokeAndWait { render(out, code, theme, scale, width) }
        System.exit(0)
    }

    private fun render(out: File, code: String, theme: AppTheme, scale: Double, listWidth: Int) {
        val dir = Files.createTempDirectory("review-current-row").toFile()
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
        // The first 8 points: player 1 wins each (2 games), and the user checks them (R)
        repeat(8) { key("Q"); key("R") }
        // Player 1 serves at point 1; player 2 at point 3 gives the warning "the server changes inside the game"
        scoring.setServerOf("p1", 1)
        scoring.setServerOf("p3", 2)
        review.pointsChanged()
        val frame = JFrame().apply {
            contentPane = review
            setSize(1440, 860)
            addNotify()
            validate()
        }
        val list = descendants(review).first { it.name == "review-list" } as JList<*>
        val warned = review.gameWarningIds.firstOrNull()
        println("warning rows: ${review.gameWarningIds}")
        // A normal current row, a row with a warning, a reviewed row, a row with a star
        val shots = listOfNotNull("p10", warned, "p5", "p11").map { id ->
            review.selectPoint(id)
            list.setSize(listWidth, list.preferredSize.height)
            val index = list.selectedIndex
            val area = list.getCellBounds((index - 1).coerceAtLeast(0), (index + 1).coerceAtMost(list.model.size - 1))
            val image = BufferedImage((area.width * scale).toInt(), (area.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.scale(scale, scale)
            g.translate(-area.x, -area.y)
            g.clip = area
            list.printAll(g)
            g.dispose()
            image
        }
        val gap = (14 * scale).toInt()
        val image = BufferedImage(shots.maxOf { it.width } + 2 * gap, shots.sumOf { it.height } + gap * (shots.size + 1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Palette.BG
        g.fillRect(0, 0, image.width, image.height)
        var y = gap
        shots.forEach { g.drawImage(it, gap, y, null); y += it.height + gap }
        g.dispose()
        val file = File(out, "current-row-$code-${theme.id}-${(scale * 100).toInt()}.png")
        ImageIO.write(image, "png", file)
        println("wrote $file")
        frame.dispose()
        review.close()
        dir.deleteRecursively()
    }

    private fun descendants(c: Component): List<Component> =
        listOf(c) + ((c as? Container)?.components?.flatMap { descendants(it) } ?: emptyList())
}
