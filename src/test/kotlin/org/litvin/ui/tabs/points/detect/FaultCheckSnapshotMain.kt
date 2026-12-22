package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.EndsRecord
import org.litvin.autodetect.ImportRecord
import org.litvin.autodetect.ImportRow
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.media.MediaScreen
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.tabs.points.PointsScoring
import org.litvin.ui.tabs.points.ui.ScoreSettingsEditor
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities

/**
 * The fault check of the review (the user, 2026-12-22) on a saved run: the review of a temporary project with the points
 * of the run (read only from the result file), the list of the marks (point number and time), and a picture of the
 * review with the mark at [args] 2 (seconds of the video) selected, at the size of the Detect tab of a maximized window
 * on a work area of 1536x912.
 *
 * Usage: FaultCheckSnapshotMain <result.json> <out> <seconds of the selected mark> [<name>]; -Dwizard.languages=en,de.
 */
object FaultCheckSnapshotMain {
    private const val AREA_W = 1536
    private const val AREA_H = 912
    private const val SIDEBAR = 95
    private const val FRAME_Y = 67

    @JvmStatic
    fun main(args: Array<String>) {
        SwingUtilities.invokeAndWait { org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT) }
        val result = DetectResult.read(File(args[0]))
        val out = File(args[1]).apply { mkdirs() }
        val at = args[2].toDouble()
        val name = args.getOrNull(3) ?: "run"
        val languages = System.getProperty("wizard.languages")?.split(",")?.map(String::trim) ?: listOf("en")
        for ((n, code) in languages.withIndex()) {
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            page(result, out, at, name, code, list = n == 0)
        }
        System.exit(0)
    }

    private fun time(ms: Int): String {
        val s = ms / 1000
        return String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    }

    private fun page(result: DetectResult, out: File, at: Double, name: String, code: String, list: Boolean) {
        val dir = Files.createTempDirectory("fault-check").toFile()
        try {
            val rallies = result.rallies
            val points = rallies.mapIndexed { i, r ->
                PointV1(id = "p${i + 1}", startMs = Math.round(r.start * 1000).toInt(), endMs = Math.round(r.end * 1000).toInt(),
                    auto = AutoMarkV1(AutoKind.RALLY, null, false))
            }
            ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            DetectJson.mapper.writeValue(File(folder, "result-1.json"), result)
            DetectJson.mapper.writeValue(File(folder, "import-1.json"), ImportRecord("2026-12-22T10:00:00", "result-1.json",
                DetectSettings(format = result.format?.chosen), points.indices.map { ImportRow(it, pointId = points[it].id) }))
            EndsRecord.write(dir, EndsRecord(skipped = true))
            SwingUtilities.invokeAndWait {
                val scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
                val host = ReviewOptionBSnapshotMain.Host(points, scoring)
                val fake = FakeMediaPlayer(MediaScreen.REPLAY_EDITOR)
                val review = RoughReview(fake, File("video.mp4"), AdjustmentsV1(), host, "p1", dir, labelMode = false) {}
                val text = org.litvin.i18n.tr("detect.review.faultCheck")
                val marks = review.warningsForTest.filterValues { it == text }.keys
                val others = review.warningsForTest.keys - marks
                if (list) {
                    println("$name: ${marks.size} marks, ${others.size} other warnings, ${points.size} points, ${result.removedRows.size} removed rows")
                    points.withIndex().filter { it.value.id in marks }.forEach { (i, p) ->
                        val next = points[i + 1]
                        println("  point ${i + 1} at ${time(p.startMs)} (${(p.endMs - p.startMs) / 1000} s), next point ${i + 2} at ${time(next.startMs)}, " +
                            "gap ${(next.startMs - p.endMs) / 1000} s")
                    }
                }
                val target = points.filter { it.id in marks }.minByOrNull { kotlin.math.abs(it.startMs / 1000.0 - at) } ?: points.first()
                review.selectPoint(target.id)
                val frame = JFrame().apply {
                    contentPane = review
                    setSize(AREA_W - SIDEBAR, AREA_H - FRAME_Y)
                    addNotify()
                    validate()
                }
                fun lay(c: Container) {
                    c.doLayout()
                    c.components.filterIsInstance<Container>().forEach(::lay)
                }
                lay(review)
                frame.validate()
                val problems = WizardFit.fitProblems(review)
                println("$name $code: point ${points.indexOf(target) + 1} at ${time(target.startMs)} selected; " +
                    if (problems.isEmpty()) "all fits" else problems.joinToString("; "))
                val scale = frame.graphicsConfiguration.defaultTransform.scaleX
                val image = BufferedImage((review.width * scale).toInt(), (review.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                g.scale(scale, scale)
                review.printAll(g)
                g.dispose()
                ImageIO.write(image, "png", File(out, "fault-check-$name-$code.png"))
                review.close()
                frame.dispose()
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
