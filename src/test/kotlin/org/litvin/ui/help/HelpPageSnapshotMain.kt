package org.litvin.ui.help

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.ui.commons.AppLook
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.heightAtWidth
import java.awt.Dimension
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JScrollPane
import javax.swing.SwingUtilities

/**
 * Makes PNGs of a page of the Help window, with no window on the screen (S3, 2026-12-16: the page of the Detect tab).
 *
 * Usage: HelpPageSnapshotMain <out folder> [page] [width] [height] [scale]. The defaults: DETECT, 900 x 560 logical px
 * (the Help window on a screen of 1280 x 700 at 125 %), scale 1.25. The system property `help.languages` gives the
 * languages ("en,ru"). For each language, the tool writes the window as the user sees it, and a tall PNG with all of
 * the page.
 */
object HelpPageSnapshotMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        val page = HelpPage.valueOf(args.getOrNull(1) ?: "DETECT")
        val width = args.getOrNull(2)?.toInt() ?: 900
        val height = args.getOrNull(3)?.toInt() ?: 560
        val scale = args.getOrNull(4)?.toDouble() ?: 1.25
        val languages = System.getProperty("help.languages")?.split(",")?.map(String::trim) ?: listOf("en")
        var problems = 0
        languages.forEach { code ->
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            SwingUtilities.invokeAndWait {
                AppLook.start(AppTheme.DEFAULT)
                val name = "help-${page.name.lowercase()}-$code"
                snapshot(page, width, height, scale, File(out, "$name-${width}x$height.png"))
                // All of the page: the window as high as the page
                val panel = HelpPanel(onTellUs = {}).apply { currentTab = page; selectPage(page) }
                val frame = frame(panel, width, height)
                val scroll = findScroll(panel)
                val full = height + heightAtWidth(scroll.viewport.view, scroll.viewport.width) - scroll.viewport.height
                frame.dispose()
                snapshot(page, width, full, scale, File(out, "$name-full.png"))
                // A199 (S2): the texts that do not fit at the window size, and a horizontal scroll
                val check = HelpPanel(onTellUs = {}).apply { currentTab = page; selectPage(page) }
                val checkFrame = frame(check, width, height)
                val checkScroll = findScroll(check)
                checkScroll.verticalScrollBar.value = 0
                check.size = Dimension(checkFrame.contentPane.width, checkFrame.contentPane.height)
                check.validate()
                val found = org.litvin.ui.tabs.points.detect.WizardFit.fitProblems(check) + org.litvin.ui.tabs.points.detect.WizardFit.htmlCuts(check) +
                    org.litvin.ui.tabs.points.detect.WizardFit.fractionalCuts(check, anywhere = true) +
                    listOfNotNull("the page scrolls to the side".takeIf { checkScroll.horizontalScrollBar.isVisible })
                checkFrame.dispose()
                problems += found.size
                println("$code: ${File(out, "$name-${width}x$height.png")}; ${if (found.isEmpty()) "all fits" else found.joinToString("; ")}")
            }
        }
        println(if (problems == 0) "ALL PAGES FIT" else "$problems FIT PROBLEMS")
        System.exit(if (problems == 0) 0 else 1)
    }

    private fun frame(panel: HelpPanel, width: Int, height: Int) = JFrame().apply {
        contentPane = panel
        setSize(width, height)
        addNotify()
        validate()
    }

    private fun findScroll(panel: HelpPanel): JScrollPane =
        generateSequence(listOf<java.awt.Component>(panel)) { level ->
            level.flatMap { (it as? java.awt.Container)?.components?.toList().orEmpty() }.takeIf { it.isNotEmpty() }
        }.flatten().filterIsInstance<JScrollPane>().first()

    private fun snapshot(page: HelpPage, width: Int, height: Int, scale: Double, file: File) {
        val panel = HelpPanel(onTellUs = {}).apply { currentTab = page; selectPage(page) }
        val frame = frame(panel, width, height)
        // The page sets its scroll position later on the event queue: the snapshot shows the top
        findScroll(panel).verticalScrollBar.value = 0
        panel.size = Dimension(frame.contentPane.width, frame.contentPane.height)
        panel.validate()
        val image = BufferedImage((panel.width * scale).toInt(), (panel.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.scale(scale, scale)
        panel.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
        frame.dispose()
    }
}
