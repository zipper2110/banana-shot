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
 * With -Dsnapshot.mode=serverQuestion it writes `<out>/server-question-<lang>.png` instead: the review of a run with no
 * sure serve read (the Set 3 case), with the question "Who serves at point 1?".
 *
 * -Dsnapshot.area=1280x700 sets the work area (default 1536x912); the file names then have the area. A third image
 * shows the next hint after the hint of the possible point (for example "Hide the list" in a narrow area).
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
        if (System.getProperty("snapshot.mode") == "serverQuestion") {
            serverQuestion(out, code)
            System.exit(0)
        }
        // DRAFT (the manager, 2026-12-19): the rating dialog over the review; -Drating.state=stars or typed
        if (System.getProperty("snapshot.mode") == "rating") {
            serverQuestion(out, code, System.getProperty("rating.state") ?: "stars")
            System.exit(0)
        }
        val area = System.getProperty("snapshot.area")
        val (areaW, areaH) = (area ?: "1536x912").split("x").map(String::toInt)
        val suffix = area?.let { "-$it" } ?: ""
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
                    setSize(areaW - 95, areaH - 67)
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
            shot(frame!!, File(out, "hint-review-play$suffix-$code.png"), hints)
            // The fit of the hint under the video: its balloon must not cover the playback bar
            SwingUtilities.invokeAndWait {
                val root = (frame as javax.swing.JFrame).rootPane
                val bar = with(ReviewOptionBSnapshotMain) { review!!.descendants() }.first { it is org.litvin.ui.tabs.points.ui.PlaybackBar }
                val barRect = SwingUtilities.convertRectangle(bar.parent, bar.bounds, root)
                val origin = root.locationOnScreen
                frame!!.ownedWindows.filter { it.isShowing && it.name == HintBalloon.HOST_NAME }.forEach { b ->
                    val rect = java.awt.Rectangle(b.locationOnScreen.x - origin.x, b.locationOnScreen.y - origin.y, b.width, b.height)
                    println("FIT review-play: balloon $rect, playback bar $barRect, " +
                        if (rect.intersects(barRect)) "COVERS THE PLAYBACK BAR" else "the playback bar is free")
                }
            }
            SwingUtilities.invokeAndWait { hints.dismiss(HintId.REVIEW_PLAY) }
            settle()
            shot(frame!!, File(out, "hint-review-accept$suffix-$code.png"), hints)
            // The user closes the first hint: the next hint in the queue shows
            SwingUtilities.invokeAndWait { hints.dismiss(HintId.REVIEW_ACCEPT) }
            settle()
            shot(frame!!, File(out, "hint-review-candidate$suffix-$code.png"), hints)
            SwingUtilities.invokeAndWait { hints.shownHint?.let(hints::dismiss) }
            settle()
            shot(frame!!, File(out, "hint-review-next$suffix-$code.png"), hints)
            SwingUtilities.invokeAndWait { hints.shownHint?.let(hints::dismiss) }
            settle()
            shot(frame!!, File(out, "hint-review-last$suffix-$code.png"), hints)
            SwingUtilities.invokeAndWait {
                val names = listOf("review-previous", "review-delete", "review-add", "review-accept", "review-side-hide")
                with(ReviewOptionBSnapshotMain) { review!!.descendants() }.filter { it.name in names }.forEach {
                    println("${it.name}: '${(it as javax.swing.JButton).text}' ${it.bounds}")
                }
            }
        } finally {
            SwingUtilities.invokeAndWait {
                review?.close()
                frame?.dispose()
            }
            dir.deleteRecursively()
        }
        System.exit(0)
    }

    /** The review of a run with rows and no sure serve read: the server question at point 1. */
    private fun serverQuestion(out: File, code: String, rating: String? = null) {
        val dir = Files.createTempDirectory("server-question").toFile()
        var frame: JFrame? = null
        var review: RoughReview? = null
        try {
            SwingUtilities.invokeAndWait {
                val points = ReviewOptionBSnapshotMain.points()
                ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
                val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
                if (rating != null) EndsRecord.write(dir, EndsRecord(skipped = true))
                val rows = points.indices.filter { it % 2 == 0 }
                DetectJson.mapper.writeValue(File(folder, "result-1.json"), DetectResult(
                    settings = mapOf("level" to "basic", "mode" to "rough"),
                    rallies = rows.map { i ->
                        org.litvin.autodetect.DetectedRally(start = points[i].startMs / 1000.0, end = points[i].endMs / 1000.0, serverNear = true, serveSide = "deuce", serveSure = false)
                    },
                ))
                DetectJson.mapper.writeValue(File(folder, "import-1.json"), org.litvin.autodetect.ImportRecord(
                    "2026-12-18T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    rows.mapIndexed { k, i -> org.litvin.autodetect.ImportRow(k, pointId = points[i].id) },
                ))
                val scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
                review = RoughReview(
                    FakeMediaPlayer(MediaScreen.REPLAY_EDITOR), File("video.mp4"), AdjustmentsV1(), ReviewOptionBSnapshotMain.Host(points, scoring), "p1", dir,
                    labelMode = false,
                ) {}.apply {
                    stepLabel = org.litvin.i18n.tr("detect.review.step", "n" to 6, "of" to 6, "step" to WizardTexts.ROW_REVIEW)
                }
                println("server question at ${review!!.endsAskId}")
                val area = System.getProperty("snapshot.area")
                val (areaW, areaH) = (area ?: "1536x912").split("x").map(String::toInt)
                frame = JFrame().apply {
                    contentPane = review
                    setSize(areaW - 95, areaH - 67)
                    setLocation(0, 0)
                    isVisible = true
                }
            }
            settle()
            if (rating == null) {
                shot(frame!!, File(out, "server-question-$code.png"), HintController.NONE)
                return
            }
            var dialog: org.litvin.ui.feedback.RatingDialog? = null
            SwingUtilities.invokeAndWait {
                dialog = org.litvin.ui.feedback.RatingDialog(
                    frame, "contact@banana-shot-editor.app", "2.0.0 · Windows 11 10.0 · Java 25.0.2", "",
                ) { _, _ -> }.also { d -> SwingUtilities.invokeLater { d.isVisible = true } }
            }
            settle()
            if (rating == "typed") {
                SwingUtilities.invokeAndWait {
                    dialog!!.panel.rate(4)
                }
                settle()
                SwingUtilities.invokeAndWait {
                    dialog!!.panel.text.text = if (code == "ru") "Нашёл почти все розыгрыши. Несколько коротких розыгрышей у сетки пропущено, а два перерыва отмечены как розыгрыши." else "It found almost all points. Some short points at the net were missing, and two breaks were marked as points."
                    dialog!!.panel.email.text = "anna.player@example.com"
                }
                settle()
            }
            val scale = frame!!.graphicsConfiguration.defaultTransform.scaleX
            shot(frame!!, File(out, "rating-$rating-${System.getProperty("snapshot.area") ?: "1536x912"}-${(scale * 100).toInt()}-$code.png"), HintController.NONE)
            SwingUtilities.invokeAndWait { dialog?.dispose() }
        } finally {
            SwingUtilities.invokeAndWait {
                review?.close()
                frame?.dispose()
            }
            dir.deleteRecursively()
        }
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
            val balloons = window.ownedWindows.filter { it.isShowing && (it.name == HintBalloon.HOST_NAME || it.name == "rating-dialog") }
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
