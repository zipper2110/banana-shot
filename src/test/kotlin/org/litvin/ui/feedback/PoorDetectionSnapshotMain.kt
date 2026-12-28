package org.litvin.ui.feedback

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.ui.tabs.points.detect.PoorDetection
import org.litvin.ui.tabs.points.detect.PoorDetection.Moment
import org.litvin.ui.tabs.points.detect.WizardFit
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.ceil
import kotlin.system.exitProcess

/**
 * B-87: PNGs of the poor-detection window from the real Swing panel, off the screen: before the review (A), no points,
 * after the review (B), the review left early, and the state with "Don't show again" (with the share switch on and the
 * email error). It writes `<out>/poor-<state>-<lang>.png`, prints the fit problems, and exits with 1 on a problem.
 * Usage: PoorDetectionSnapshotMain <out>; -Dwizard.languages=en,de (one JVM each for ja, zh-Hans, zh-Hant).
 */
object PoorDetectionSnapshotMain {
    private val before = PoorDetection.Facts(Moment.DETECTED, 12, 95 * 60)
    private val reviewed = PoorDetection.Facts(Moment.REVIEWED, 90, 95 * 60, detected = 120, declined = 38, back = 2, added = 6, kept = 82, moved = 11)
    private val left = PoorDetection.Facts(Moment.LEFT, 31, 95 * 60, detected = 44, declined = 16, back = 0, added = 3, kept = 28, moved = 5)

    /** A failed detection with the text of the failed page in the language of now. */
    private fun failed(count: Int, raw: String = "bad-video IMG_2041.MOV"): PoorDetection.Facts {
        val video = File(System.getProperty("user.home"), "Movies/IMG_2041.MOV")
        return PoorDetection.Failure.of(File("project"), raw, org.litvin.ui.tabs.points.detect.DetectTexts.error(raw), null, listOf(video)).copy(count = count).facts
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        val languages = (System.getProperty("wizard.languages") ?: "en").split(",").map(String::trim)
        SwingUtilities.invokeAndWait {
            org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT)
            org.litvin.ui.commons.AppLook.installBaseFont()
        }
        var problems = 0
        for (code in languages) {
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            val states = listOf<Triple<String, PoorDetection.Facts, (PoorDetectionPanel) -> Unit>>(
                Triple("A-before-review", before, { }),
                Triple("A-no-points", before.copy(points = 0), { }),
                Triple("B-review-done", reviewed, { }),
                Triple("B-review-left", left, { }),
                Triple("C-failed-1", failed(1), { }),
                Triple("C-failed-2", failed(2), { }),
                Triple("C-failed-long", failed(14, "Error code - ORT_FAIL - message: " + "Load model from C:/Program Files/BananaShot/app/models/rally.onnx failed. ".repeat(8)), { }),
                Triple("C-failed-no-log", failed(2), { p ->
                    p.setAttach(false)
                    p.email.text = "wrong"
                    p.check()
                }),
                Triple("dont-show-again", before, { p ->
                    p.setShare(true)
                    p.check()
                }),
            )
            for ((state, facts, setUp) in states) {
                SwingUtilities.invokeAndWait {
                    val owner = JFrame().apply { setSize(1536, 824) }
                    val dialog = PoorDetectionDialog(owner, facts, savedEmail = "", showStop = state == "dont-show-again" || state == "C-failed-long") { _, _ -> }
                    setUp(dialog.panel)
                    dialog.pack()
                    dialog.addNotify()
                    dialog.validate()
                    fun lay(c: Component) {
                        c.doLayout()
                        if (c is Container) c.components.forEach(::lay)
                    }
                    repeat(2) { lay(dialog) }
                    val found = (WizardFit.fitProblems(dialog.contentPane as Container) + WizardFit.fractionalCuts(dialog.contentPane as Container, anywhere = true)).toMutableList()
                    if (dialog.height > 700) found += "the window is ${dialog.height} px high (the work area can be 700 px)"
                    val scale = dialog.graphicsConfiguration.defaultTransform.scaleX
                    val root = dialog.rootPane
                    val image = BufferedImage(ceil(root.width * scale).toInt(), ceil(root.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
                    val g = image.createGraphics()
                    g.scale(scale, scale)
                    root.printAll(g)
                    g.dispose()
                    ImageIO.write(image, "png", File(out, "poor-$state-$code.png"))
                    println("$state $code: window ${dialog.width}x${dialog.height}; " + if (found.isEmpty()) "fits" else found.joinToString("; "))
                    problems += found.size
                    dialog.dispose()
                    owner.dispose()
                }
            }
        }
        println(if (problems == 0) "THE WINDOW FITS" else "$problems FIT PROBLEMS")
        exitProcess(if (problems == 0) 0 else 1)
    }
}
