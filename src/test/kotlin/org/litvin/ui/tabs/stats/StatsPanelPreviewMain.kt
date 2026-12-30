package org.litvin.ui.tabs.stats

import org.litvin.shared.util.Edition
import org.litvin.ui.commons.AppLook
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.lang.reflect.Proxy
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JScrollPane
import javax.swing.SwingUtilities

/**
 * Renders the Stats tab of a project to PNG files, with no window on the screen. Use it to compare the tab with the
 * mockup (design/stats-advanced/options-3.html) without the app. The paid edition is on.
 *
 * For each size it writes `<w>-window.png` (the tab as the window shows it), `<w>-window-page<n>.png` (the same with
 * the next pages of the card preview) and `<w>-all.png` (the full height of the rows, also the part that the window
 * must scroll to).
 *
 * Run it from the repository root, with the scale 1 so that one image pixel is one Swing pixel:
 * ```
 * mvn -q test-compile exec:java -Dexec.classpathScope=test -Dapp.mainClass=org.litvin.ui.tabs.stats.StatsPanelPreviewMain -Dsun.java2d.uiScale=1 -Dexec.args="<project.trproj> <out folder> 1280x800 2000x1100"
 * ```
 * Use a copy of a project: the tab can write its stats settings and the facts file into the project.
 */
object StatsPanelPreviewMain {
    private const val MAX_PAGES = 8

    @JvmStatic
    fun main(args: Array<String>) {
        val manifest = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val sizes = args.drop(2).ifEmpty { listOf("1280x800") }.map { it.split('x').let { (w, h) -> w.toInt() to h.toInt() } }
        System.setProperty(Edition.PROPERTY, "true")
        // -Dpreview.language=de: the texts of the tab in that language (the card keeps the video language of the project)
        System.getProperty("preview.language")?.let { code ->
            org.litvin.i18n.I18n.install(org.litvin.i18n.Messages.of(org.litvin.i18n.AppLanguage.entries.first { it.code == code }))
        }
        SwingUtilities.invokeAndWait {
            AppLook.start(AppTheme.DARK)
            AppLook.installBaseFont()
        }
        for ((width, height) in sizes) {
            SwingUtilities.invokeAndWait {
                val panel = SwingStatsPanel(noDialogs(), onSwing = { it() })
                val frame = JFrame()
                frame.contentPane.add(panel)
                frame.setSize(width, height)
                frame.addNotify()
                panel.setProjectManifest(manifest.path)
                panel.onActivated()
                frame.validate()
                // The layout that the app makes later with SwingUtilities.invokeLater (StatsTableTop): do it now
                all(panel).filterIsInstance<JScrollPane>().forEach { it.revalidate() }
                frame.validate()
                write(panel, File(out, "$width-window.png"))
                // The other pages of the card preview: "Next page" until it is off
                val next = all(panel).first { it.name == "stats-preview-next" } as javax.swing.AbstractButton
                var page = 2
                while (next.isEnabled && page <= MAX_PAGES) {
                    next.doClick()
                    frame.validate()
                    write(panel, File(out, "$width-window-page$page.png"))
                    page++
                }
                // The full height of the rows: the view of the scroll pane of the table, at the width of the viewport
                val scroll = all(panel).filterIsInstance<JScrollPane>().first { it.viewport.view is StatsTable }
                val view = scroll.viewport.view as StatsTable
                val viewWidth = scroll.viewport.width
                view.setSize(viewWidth, view.preferredSize.height)
                view.doLayout()
                all(view).filterIsInstance<Container>().forEach { it.doLayout() }
                write(view, File(out, "$width-all.png"))
                frame.dispose()
            }
        }
        System.exit(0)
    }

    private fun write(component: Component, file: File) {
        val image = BufferedImage(component.width.coerceAtLeast(1), component.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = component.background
        g.fillRect(0, 0, image.width, image.height)
        component.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
        println("OK ${file.absolutePath} ${image.width}x${image.height}")
    }

    private fun all(container: Container): Sequence<Component> = container.components.asSequence().flatMap { child ->
        sequenceOf(child) + if (child is Container) all(child) else emptySequence()
    }

    private fun noDialogs(): UserDialogService =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(UserDialogService::class.java)) { _, method, _ ->
            error("Unexpected dialog: ${method.name}")
        } as UserDialogService
}
