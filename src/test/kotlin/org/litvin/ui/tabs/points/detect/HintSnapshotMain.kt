package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.CurvePart
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.EndsRecord
import org.litvin.autodetect.ResultCurve
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.media.MediaScreen
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.HintRegistry
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.tabs.points.PointsScoring
import org.litvin.ui.tabs.points.ui.ScoreSettingsEditor
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.RootPaneContainer
import javax.swing.SwingUtilities
import kotlin.math.ceil

/**
 * S2 (the hints of the detection, the author, 2026-12-18): the review in a window of the size of the Detect tab, with
 * the one-time hints on. It writes `<out>/hint-review-accept-<lang>.png` ("Accept, next", the first hint) and
 * `<out>/hint-review-candidate-<lang>.png` (the hint of the first "Possible point" row, after the first hint closed).
 * The balloons are windows of their own: the images show them at their place. It prints the hint on the screen and the
 * hints in the queue.
 *
 * Usage: HintSnapshotMain <out>; -Dwizard.languages=en (one language).
 */
object HintSnapshotMain {
    private class Memory : HintRegistry {
        private val closed = HashSet<HintId>()
        override fun isDismissed(hint: HintId) = hint in closed
        override fun dismiss(hint: HintId) {
            closed += hint
        }
        override fun resetAll() = closed.clear()
    }

    @JvmStatic
    fun main(args: Array<String>) {
        SwingUtilities.invokeAndWait {
            org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT)
            org.litvin.ui.commons.AppLook.installBaseFont()
        }
        val out = File(args[0]).apply { mkdirs() }
        val code = System.getProperty("wizard.languages") ?: "en"
        I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
        val hints = HintController(Memory())
        val dir = Files.createTempDirectory("hint-snapshot").toFile()
        var frame: JFrame? = null
        var review: RoughReview? = null
        try {
            SwingUtilities.invokeAndWait {
                val points = ReviewOptionBSnapshotMain.points()
                ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
                File(dir, DetectImport.FOLDER).mkdirs()
                EndsRecord.write(dir, EndsRecord(skipped = true))
                val scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
                val host = ReviewOptionBSnapshotMain.Host(points, scoring)
                // The winners and the checks of 12 points, as the user does: the serve check of the run needs them
                val first = RoughReview(FakeMediaPlayer(MediaScreen.REPLAY_EDITOR), File("video.mp4"), AdjustmentsV1(), host, "p1", dir, labelMode = false) {}
                fun key(k: String) = first.actionMap.get("review.$k").actionPerformed(null)
                repeat(12) { i -> key(if (i % 3 == 1) "E" else "Q"); key("R") }
                val at = ReviewOptionBSnapshotMain.sideServes(dir, points, scoring)
                first.close()
                // The curve of the run: a stretch in the gap before the point with the warning gives a possible point
                val index = points.indexOfFirst { it.id == at }.coerceAtLeast(1)
                val file = File(File(dir, DetectImport.FOLDER), "result-1.json")
                val prob = MutableList<Double?>(points.last().endMs / 1000 + 10) { 0.0 }
                (points[index - 1].endMs / 1000 + 1 until points[index].startMs / 1000 - 1).forEach { prob[it] = 0.3 }
                val result = DetectJson.mapper.readValue(file, DetectResult::class.java)
                DetectJson.mapper.writeValue(file, result.copy(curve = ResultCurve(1.0, listOf(CurvePart(0, prob)))))
                review = RoughReview(
                    FakeMediaPlayer(MediaScreen.REPLAY_EDITOR), File("video.mp4"), AdjustmentsV1(), host, "p1", dir,
                    labelMode = false, hints = hints,
                ) {}.apply {
                    stepLabel = org.litvin.i18n.tr("detect.review.step", "n" to 6, "of" to 6, "step" to WizardTexts.ROW_REVIEW)
                    selectPoint(at)
                }
                frame = JFrame().apply {
                    contentPane = review
                    setSize(1536 - 95, 912 - 67)
                    setLocation(0, 0)
                    isVisible = true
                }
            }
            settle()
            // The row of the possible point is in view: its hint is first in the queue
            SwingUtilities.invokeAndWait {
                val list = with(ReviewOptionBSnapshotMain) { review!!.descendants() }.first { it.name == "review-list" } as javax.swing.JList<*>
                (0 until list.model.size).firstOrNull { list.model.getElementAt(it).toString().startsWith("RemovedItem") }?.let { row ->
                    list.ensureIndexIsVisible(maxOf(0, row - 1))
                }
            }
            settle()
            shot(frame!!, File(out, "hint-review-accept-$code.png"), hints)
            // The user closes the first hint: the next hint in the queue shows
            SwingUtilities.invokeAndWait { hints.dismiss(HintId.REVIEW_ACCEPT) }
            settle()
            shot(frame!!, File(out, "hint-review-candidate-$code.png"), hints)
        } finally {
            SwingUtilities.invokeAndWait {
                review?.close()
                frame?.dispose()
            }
            dir.deleteRecursively()
        }
        System.exit(0)
    }

    private fun settle() {
        repeat(5) {
            Thread.sleep(200)
            SwingUtilities.invokeAndWait { }
        }
    }

    /** Paints [window] and the hint balloons above it into [file]. */
    private fun shot(window: Window, file: File, hints: HintController) {
        SwingUtilities.invokeAndWait {
            val target = (window as RootPaneContainer).rootPane
            val scale = window.graphicsConfiguration.defaultTransform.scaleX
            val image = BufferedImage(ceil(target.width * scale).toInt(), ceil(target.height * scale).toInt(), BufferedImage.TYPE_INT_ARGB)
            val g = image.createGraphics()
            g.scale(scale, scale)
            target.printAll(g)
            val origin = target.locationOnScreen
            val balloons = window.ownedWindows.filter { it.isShowing && it.name == HintBalloon.HOST_NAME }
            balloons.forEach { balloon ->
                val at = balloon.locationOnScreen
                val part = g.create(at.x - origin.x, at.y - origin.y, balloon.width, balloon.height)
                ((balloon as? RootPaneContainer)?.rootPane ?: balloon).printAll(part)
                part.dispose()
            }
            g.dispose()
            ImageIO.write(image, "png", file)
            println("${file.name}: shown ${hints.shownHint}, balloons ${balloons.size}, waiting ${hints.waitingHints}")
        }
    }
}
