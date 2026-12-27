package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.DeclinedPoint
import org.litvin.autodetect.DeepFind
import org.litvin.autodetect.DeepSearchRecord
import org.litvin.autodetect.DetectDeclined
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.EndsRecord
import org.litvin.autodetect.GapItems
import org.litvin.autodetect.ImportRecord
import org.litvin.autodetect.ImportRow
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
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JList
import javax.swing.SwingUtilities

/**
 * The cards of the rows to check in the review list (the user, 2026-12-27, design/review-possible-point/final.html),
 * painted by the real review: a possible point (a find of the deep search), a point that the fault rule removed, and a
 * long gap of the run. For each language it writes `<out>/cards-<lang>-<theme>-<scale>.png`: three copies of the part
 * of the list with the cards, with the possible point, the removed point, and the long gap selected. The scales are
 * 100 % and 125 %.
 *
 * Usage: ReviewCardSnapshotMain <out>; -Dcard.theme=dark|light (default dark), -Dcard.languages=en,ru (default),
 * -Dcard.width=<px> (the width of the list, default 360).
 */
object ReviewCardSnapshotMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val theme = AppTheme.entries.first { it.id == (System.getProperty("card.theme") ?: "dark") }
        // The app chooses its semibold font for the language at the start: the first language comes before the look.
        // A later language of the same JVM can show boxes for its letters in the buttons (not a fault of the app).
        val languages = (System.getProperty("card.languages") ?: "en,ru").split(",").map(String::trim)
        I18n.install(Messages.of(AppLanguage.ofCode(languages.first())!!))
        SwingUtilities.invokeAndWait { AppLook.start(theme) }
        GapItems.enabled = true
        val out = File(args[0]).apply { mkdirs() }
        val width = System.getProperty("card.width")?.toInt() ?: 360
        for (code in languages) {
            I18n.install(Messages.of(AppLanguage.ofCode(code)!!))
            SwingUtilities.invokeAndWait { render(out, code, theme, width) }
        }
        System.exit(0)
    }

    private fun render(out: File, code: String, theme: AppTheme, listWidth: Int) {
        val dir = Files.createTempDirectory("review-cards").toFile()
        val points = ReviewOptionBSnapshotMain.points()
        ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
        val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
        val seen = listOf(0, 4, 8).map { i -> DetectedRally(start = points[i].startMs / 1000.0, end = points[i].endMs / 1000.0, serverNear = i != 4, serveSide = "deuce", serveSure = true) }
        // A find of the deep search in the gap between point 1 and point 2: a possible point of 5 s
        val find = (points[0].endMs + 9_000) / 1000.0
        DetectJson.mapper.writeValue(File(folder, "result-1.json"), DetectResult(
            settings = mapOf("level" to "basic", "mode" to "rough"), rallies = seen,
            deepSearch = DeepSearchRecord(ran = true, engine = "fake", gaps = 1, finds = listOf(DeepFind(toss = find, end = find + 5))),
        ))
        DetectJson.mapper.writeValue(
            File(folder, "import-1.json"),
            ImportRecord("2026-12-27T10:00:00", "result-1.json", DetectSettings(), seen.indices.map { k -> ImportRow(k, pointId = points[listOf(0, 4, 8)[k]].id) }),
        )
        // After point 2: a point that the fault rule removed (12 s), then a long gap of the run (16 s)
        val removedStart = points[1].endMs + 3_000
        val gapStart = removedStart + 14_000
        DetectDeclined.addAll(dir, listOf(
            DeclinedPoint(
                pointId = "r1", pointStartMs = removedStart, pointEndMs = removedStart + 12_000, kind = "RALLY",
                rallyStart = removedStart / 1000.0, rallyEnd = (removedStart + 12_000) / 1000.0,
                reason = DeclinedPoint.REASON_FAULT, removedBy = DeclinedPoint.REMOVED_BY_RULE,
            ),
            DeclinedPoint(
                pointId = "gap1", pointStartMs = gapStart, pointEndMs = gapStart + 16_000,
                reason = DeclinedPoint.REASON_GAP, removedBy = DeclinedPoint.REMOVED_BY_RULE,
            ),
        ))
        EndsRecord.write(dir, EndsRecord(skipped = true))
        val scoring = PointsScoring(
            onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
            onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
        )
        scoring.load(dir.path)
        scoring.setPoints(points)
        val review = RoughReview(FakeMediaPlayer(MediaScreen.REPLAY_EDITOR), File("video.mp4"), AdjustmentsV1(), ReviewOptionBSnapshotMain.Host(points, scoring), "p1", dir, labelMode = false) {}
        val frame = JFrame().apply {
            contentPane = review
            setSize(1440, 860)
            addNotify()
            validate()
        }
        val list = descendants(review).first { it.name == "review-list" } as JList<*>
        list.setSize(listWidth, list.preferredSize.height)
        list.fixedCellHeight = 10
        list.fixedCellHeight = -1
        list.setSize(listWidth, list.preferredSize.height)
        fun index(match: (String) -> Boolean) = (0 until list.model.size).first { match(list.model.getElementAt(it).toString()) }
        val kinds = listOf(
            index { it.startsWith("RemovedItem") && "candidate" in it },
            index { it.startsWith("RemovedItem") && "pointId=r1," in it },
            index { it.startsWith("RemovedItem") && "pointId=gap1," in it },
        )
        val first = (kinds.min() - 1).coerceAtLeast(0)
        val last = (kinds.max() + 1).coerceAtMost(list.model.size - 1)
        for (scale in listOf(1.0, 1.25)) {
            val shots = kinds.map { selected ->
                list.selectedIndex = selected
                list.setSize(listWidth, list.preferredSize.height)
                val area = list.getCellBounds(first, last)
                shot(list, area, scale)
            }
            val gap = (16 * scale).toInt()
            val image = BufferedImage(shots.sumOf { it.width } + gap * (shots.size + 1), shots.maxOf { it.height } + 2 * gap, BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.color = Palette.BG
            g.fillRect(0, 0, image.width, image.height)
            var x = gap
            shots.forEach { g.drawImage(it, x, gap, null); x += it.width + gap }
            g.dispose()
            val file = File(out, "cards-$code-${theme.id}-${(scale * 100).toInt()}.png")
            ImageIO.write(image, "png", file)
            println("wrote $file")
        }
        frame.dispose()
        review.close()
        dir.deleteRecursively()
    }

    private fun shot(list: JList<*>, area: Rectangle, scale: Double): BufferedImage {
        val image = BufferedImage((area.width * scale).toInt(), (area.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.scale(scale, scale)
        g.translate(-area.x, -area.y)
        g.clip = area
        list.printAll(g)
        g.dispose()
        return image
    }

    private fun descendants(c: Component): List<Component> =
        listOf(c) + ((c as? Container)?.components?.flatMap { descendants(it) } ?: emptyList())
}
