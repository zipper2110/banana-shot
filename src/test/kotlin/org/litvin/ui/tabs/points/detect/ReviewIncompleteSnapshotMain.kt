package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.ui.commons.ReviewIncompleteDialogs
import org.litvin.ui.tabs.points.ui.ReviewIncompleteLine
import org.litvin.ui.tabs.points.ui.TableColumns
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JToolTip
import javax.swing.SwingUtilities

/**
 * The fit check of the dialogs for a detection review that is not complete (the author, 2026-12-18): the dialog of the
 * Points tab, its confirmation step, the check before an export, the tooltip of the "?" mark, and the line at the top
 * of the points list, in each language of -Dwizard.languages. Each page is a PNG in args[0]. A dialog must fit in each
 * screen area of the arguments (for example 1536x912), and no text may be cut.
 *
 * Run with -Dsun.java2d.uiScale=1.25 for the scale of the test screens.
 */
object ReviewIncompleteSnapshotMain {
    private const val OPEN = 9
    private const val TOTAL = 12

    @JvmStatic
    fun main(args: Array<String>) {
        SwingUtilities.invokeAndWait { org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT) }
        val out = File(args[0]).apply { mkdirs() }
        val areas = args.drop(1).map { a -> a.split('x').let { it[0].toInt() to it[1].toInt() } }.ifEmpty { listOf(1536 to 912) }
        val languages = System.getProperty("wizard.languages")?.split(",")?.map(String::trim) ?: listOf("en")
        var problems = 0
        for (code in languages) {
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            SwingUtilities.invokeAndWait { problems += pages(out, code, areas) }
        }
        println(if (problems == 0) "ALL PAGES FIT" else "$problems FIT PROBLEMS")
        System.exit(if (problems == 0) 0 else 1)
    }

    private fun all(root: Component): List<Component> =
        listOf(root) + ((root as? Container)?.components?.flatMap { all(it) } ?: emptyList())

    private fun pages(out: File, code: String, areas: List<Pair<Int, Int>>): Int {
        var found = 0
        fun check(page: String, root: JComponent, width: Int, height: Int) {
            val problems = (WizardFit.fitProblems(root) + WizardFit.fractionalCuts(root, anywhere = true)).toMutableList()
            for ((w, h) in areas) {
                if (width > w || height > h - 80) problems += "the page is ${width}x$height, larger than the area ${w}x$h"
            }
            println("$code $page: ${width}x$height; " + if (problems.isEmpty()) "all fits" else problems.joinToString("; "))
            found += problems.size
            write(root, File(out, "incomplete-$code-$page.png"))
        }

        val points = ReviewIncompleteDialogs.buildPoints(null, OPEN, TOTAL) { }
        check("points", points.contentPane as JComponent, points.width, points.height)
        val help = all(points.contentPane).first { it.name == "review-incomplete-accept-help" } as JComponent
        val tip = JToolTip().apply { tipText = help.toolTipText }
        JFrame().apply {
            contentPane.add(tip)
            pack()
        }
        tip.size = tip.preferredSize
        check("tooltip", tip, tip.width, tip.height)
        (all(points.contentPane).first { it.name == "review-incomplete-accept" } as AbstractButton).doClick()
        check("confirm", points.contentPane as JComponent, points.width, points.height)
        points.dispose()

        val export = ReviewIncompleteDialogs.buildExport(null, OPEN, TOTAL) { }
        check("export", export.contentPane as JComponent, export.width, export.height)
        export.dispose()

        val line = ReviewIncompleteLine(TableColumns.SIDE_COLUMN_WIDTH) { }.apply { show(OPEN) }
        val frame = JFrame().apply {
            contentPane.add(line)
            pack()
        }
        line.setSize(TableColumns.SIDE_COLUMN_WIDTH, line.preferredSize.height)
        line.doLayout()
        all(line).filterIsInstance<Container>().forEach { it.doLayout() }
        check("line", line, line.width, line.height)
        frame.dispose()
        return found
    }

    private fun write(root: JComponent, file: File) {
        val scale = root.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        val image = BufferedImage((root.width * scale).toInt().coerceAtLeast(1), (root.height * scale).toInt().coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.scale(scale, scale)
        g.color = org.litvin.ui.commons.Palette.BG
        g.fillRect(0, 0, root.width, root.height)
        root.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
    }
}
