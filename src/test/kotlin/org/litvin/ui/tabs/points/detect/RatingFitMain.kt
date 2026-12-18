package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.ui.feedback.RatingDialog
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JScrollPane
import javax.swing.SwingUtilities
import kotlin.math.ceil
import kotlin.system.exitProcess

/**
 * The fit of the rating request (release 2.0.0) in each language: the form with 4 stars, a text and an email, at each
 * work area. A text that is cut, a scrolled form, or a window higher than the work area is a problem. It writes
 * `<out>/rating-fit-<area>-<scale>-<lang>.png` and exits with 1 on a problem.
 * Usage: RatingFitMain <out> [WxH]...; -Dwizard.languages=en,de (one JVM each for ja, zh-Hans, zh-Hant).
 */
object RatingFitMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        val areas = args.drop(1).ifEmpty { listOf("1280x700", "1366x728", "1536x824") }
        val languages = (System.getProperty("wizard.languages") ?: "en").split(",").map(String::trim)
        SwingUtilities.invokeAndWait {
            org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT)
            org.litvin.ui.commons.AppLook.installBaseFont()
        }
        var problems = 0
        for (code in languages) {
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            for (area in areas) {
                val (w, h) = area.split("x").map(String::toInt)
                SwingUtilities.invokeAndWait {
                    val owner = JFrame().apply { setSize(w, h) }
                    val dialog = RatingDialog(owner, "contact@banana-shot-editor.app", "2.0.0 · Windows 11 10.0 · Java 25.0.2", "anna.player@example.com") { _, _ -> }
                    dialog.panel.rate(4)
                    dialog.panel.text.text = "It found almost all points. Some short points at the net were missing."
                    dialog.pack()
                    dialog.addNotify()
                    dialog.validate()
                    fun lay(c: Component) {
                        c.doLayout()
                        if (c is Container) c.components.forEach(::lay)
                    }
                    repeat(2) { lay(dialog) }
                    val found = WizardFit.fitProblems(dialog.contentPane as Container).toMutableList()
                    fun all(c: Component): List<Component> = listOf(c) + ((c as? Container)?.components?.flatMap(::all) ?: emptyList())
                    all(dialog.contentPane).filterIsInstance<JScrollPane>().filter { it.verticalScrollBar.isVisible }.forEach {
                        found += "the form scrolls (${it.viewport.view?.preferredSize?.height} px in ${it.viewport.height} px)"
                    }
                    if (dialog.height > h) found += "the window is ${dialog.height} px high in a work area of $h px"
                    val scale = dialog.graphicsConfiguration.defaultTransform.scaleX
                    val root = dialog.rootPane
                    val image = BufferedImage(ceil(root.width * scale).toInt(), ceil(root.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
                    val g = image.createGraphics()
                    g.scale(scale, scale)
                    root.printAll(g)
                    g.dispose()
                    ImageIO.write(image, "png", File(out, "rating-fit-$area-${(scale * 100).toInt()}-$code.png"))
                    println("$area $code: window ${dialog.width}x${dialog.height}; " + if (found.isEmpty()) "fits" else found.joinToString("; "))
                    problems += found.size
                    dialog.dispose()
                    owner.dispose()
                }
            }
        }
        println(if (problems == 0) "THE RATING FORM FITS" else "$problems FIT PROBLEMS")
        exitProcess(if (problems == 0) 0 else 1)
    }
}
