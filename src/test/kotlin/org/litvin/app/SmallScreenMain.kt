package org.litvin.app

import org.litvin.adjustments.AdjustmentsSession
import org.litvin.autodetect.rough.RoughPipeline
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.license.AllowNewWork
import org.litvin.license.TestExpiry
import org.litvin.media.productionMediaPlayerFactory
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.PointV1
import org.litvin.projects.FileProjectsRepository
import org.litvin.scoring.ScoreIO
import org.litvin.ui.commons.AppLook
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.tabs.points.SwingPointsPanel
import org.litvin.ui.tabs.points.detect.RoughWizard
import org.litvin.ui.tabs.points.detect.WizardFit
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.JComboBox
import javax.swing.JFrame
import javax.swing.JScrollBar
import javax.swing.JScrollPane
import javax.swing.SwingUtilities
import javax.swing.text.JTextComponent

/**
 * A199 (S2, the manager 2026-12-17): the small-screen check in the real main window of the app, on the screen. The
 * window is not maximized: it has the size of the work area of the target ([WizardScaleSnapshotMain.AREAS] of the
 * detect package: 1280x700 and 1366x728 at -Dsun.java2d.uiScale=1.0, 1536x824 at 1.25). It uses a project in [out]
 * only, memory preferences (not the preferences of the user's app), no analytics, and real mpv players with a real
 * video.
 *
 * The pages: the Detect tab (start, match range, players, the review of 40 points), the Points tab, and the
 * Colors & Transform tab with its sub-tabs Trim, Colors and Transform. For each page it writes the window to
 * `<out>/<language>-<page>.png` at the scale of the display, and it lists the problems: a text that does not fit
 * ([WizardFit.fitProblems], [WizardFit.htmlCuts]), a button out of the window, a wizard page that scrolls, and a
 * wizard control that the Tab key does not reach. Each wizard page line gives the focus order. The window closes at
 * the end. The exit code is 1 when a page has a problem.
 *
 * Usage: SmallScreenMain <video> <out folder> <work area WxH> <language code>
 */
object SmallScreenMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val (areaWidth, areaHeight) = args[2].split('x').map(String::toInt)
        val code = args[3]
        I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
        SwingUtilities.invokeAndWait { AppLook.start(AppTheme.DEFAULT) }
        val work = File(out, "work-$code").apply { deleteRecursively(); mkdirs() }
        val appData = File(work, "appdata").apply { mkdirs() }
        // The Detect tab shows only when the model files are there. The check runs no detection: empty files are enough.
        val models = File(work, "models").apply { mkdirs() }
        listOf(RoughPipeline.DINO_FILE, RoughPipeline.RALLY_FILE).forEach { File(models, it).writeText("") }
        System.setProperty("bananashot.roughModels", models.absolutePath)
        val repository = FileProjectsRepository(File(work, "projects"), newWork = AllowNewWork)
        val project = repository.createProject(video.absolutePath, "small-screen")
        // 40 detected points, 2 of them reviewed, for the review
        val dir = File(project.path).let { if (it.isDirectory) it else it.parentFile }.absolutePath
        val edl = EdlIO.readForProjectDir(dir)
        EdlIO.writeForProjectDir(dir, edl.copy(points = (0 until 40).map { i ->
            PointV1(id = "p$i", startMs = 20_000 + i * 45_000, endMs = 32_000 + i * 45_000, auto = AutoMarkV1(AutoKind.RALLY, null, i < 2))
        }))
        // The user has seen the score settings: the Points tab opens no dialog.
        ScoreIO.writeForProjectDir(dir, ScoreIO.readForProjectDir(dir).copy(scoreSettingsReviewed = true))
        val services = AppServices(
            paths = AppDataPaths(appData),
            preferences = PreferencesProvider { RoughAppRunMain.MemoryPreferences() },
            executors = RoughAppRunMain.Executors(),
            mediaPlayers = productionMediaPlayerFactory(),
            renderService = RoughAppRunMain.NoOpRenderService,
            filePicker = RoughAppRunMain.NoOpFilePicker,
            dialogs = RoughAppRunMain.LogDialogs,
            projectsRepository = repository,
            completedRenders = RoughAppRunMain.NoRenders,
            adjustments = AdjustmentsSession(ScheduledThreadPoolExecutor(1), 60_000),
            expiry = TestExpiry.controller(appData),
        )
        val handle = onEdt { SwingApplicationFactory.create(services) }
        val frame = handle.frame
        var problems = 0
        fun page(name: String, wait: Long = 1_200, wizard: Boolean = false, scrolls: Boolean = wizard) {
            Thread.sleep(wait)
            edt {
                frame.validate()
                val pane = frame.contentPane
                val tab = pane.descendants().firstOrNull { it.name == "detect-tab" && it.isShowing } as Container?
                // The tabs: all fit checks. The sidebar: only the place of each button. Its buttons paint their own
                // labels under the icon, so the text checks of Swing labels do not apply to them.
                val cards = pane.descendants().filterIsInstance<SwingPointsPanel>().single().parent
                val sidebar = pane.descendants().first { it.name == "nav-projects" }.parent as Container
                val found = WizardFit.fitProblems(cards) + WizardFit.htmlCuts(cards) + WizardFit.fractionalCuts(cards) + WizardFit.buttonsOutOfView(pane) +
                    WizardFit.fitProblems(sidebar).filter { "outside its parent" in it } +
                    (if (scrolls && tab != null) scrolling(tab) else emptyList()) +
                    (if (wizard && tab != null) unreachable(frame, tab) else emptyList())
                problems += found.size
                val order = if (wizard && tab != null) "; focus order: " + focusOrder(frame, tab).joinToString(" > ") { it.name ?: it.javaClass.simpleName } else ""
                println("$code $name: window ${frame.width}x${frame.height}; ${if (found.isEmpty()) "all fits" else found.joinToString("; ")}$order")
                snapshot(frame, File(out, "$code-$name.png"))
            }
        }
        // The window of the target: the content of a window maximized in the work area of the target. The tool measures
        // the title bar of a maximized window on this screen, and then it gives a normal window that content size.
        edt { frame.extendedState = JFrame.MAXIMIZED_BOTH }
        Thread.sleep(1_500)
        val titleBar = onEdt {
            val config = frame.graphicsConfiguration
            val insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(config)
            val workHeight = config.bounds.height - insets.top - insets.bottom
            frame.extendedState = JFrame.NORMAL
            workHeight - frame.contentPane.height
        }
        Thread.sleep(1_000)
        // The borders of a normal window are known only after the change from the maximized state. The content of
        // the window is the parts of the window less its borders and its menu bar: the tool sets the window size
        // from the content size that it measures, in two steps.
        repeat(2) {
            edt {
                val pane = frame.contentPane
                frame.setSize(frame.width + areaWidth - pane.width, frame.height + (areaHeight - titleBar) - pane.height)
                frame.setLocation(-frame.insets.left, 0)
                frame.validate()
            }
            Thread.sleep(700)
        }
        edt {
            val config = frame.graphicsConfiguration
            println("display scale ${config.defaultTransform.scaleX}, screen ${config.bounds}, title bar $titleBar px, window ${frame.bounds}, content ${frame.contentPane.width}x${frame.contentPane.height}")
        }
        Thread.sleep(1_000)
        edt { click(frame, "projects-open-${project.id}") }
        Thread.sleep(2_000)
        edt { click(frame, "nav-detect") }
        val tab = onEdt { frame.contentPane.descendants().filterIsInstance<SwingPointsPanel>().single().detectTab!! }
        val wizard = onEdt { tab.wizard!! }
        // The computer check of step 1 starts short commands (nvidia-smi, reg, PowerShell) with time limits of 4 and 8 s.
        page("detect-1-start", wait = 10_000, wizard = true)
        edt { wizard.show(RoughWizard.Step.RANGE) }
        page("detect-2-range", wait = 3_000, wizard = true)
        edt { wizard.show(RoughWizard.Step.PLAYERS) }
        page("detect-3-players", wizard = true)
        edt { wizard.onReview() }
        page("detect-6-review", wait = 3_000)
        edt { click(frame, "nav-points") }
        page("points", wait = 3_000)
        edt { click(frame, "nav-adjust-video") }
        listOf("trim", "colors", "transform").forEach { section ->
            edt { click(frame, "adjust-section-$section") }
            page("adjust-$section", wait = 2_000)
        }
        edt { handle.close() }
        println(if (problems == 0) "$code ALL PAGES FIT" else "$code $problems FIT PROBLEMS")
        System.exit(if (problems == 0) 0 else 1)
    }

    /** The scroll panes of the wizard page that show a bar: the page does not fit. */
    private fun scrolling(tab: Container): List<String> = tab.descendants().filterIsInstance<JScrollPane>()
        .filter { it.isShowing && (it.verticalScrollBar.isVisible || it.horizontalScrollBar.isVisible) }
        .map { "scrolls: ${it.name ?: it.viewport.view?.name ?: it.javaClass.simpleName} (${it.viewport.view?.preferredSize?.height} > ${it.viewport.height})" }

    /** The order in which the Tab key goes through the shown controls of [tab], from the first control of the window. */
    private fun focusOrder(frame: JFrame, tab: Container): List<Component> {
        val policy = frame.focusTraversalPolicy ?: return emptyList()
        val first = policy.getFirstComponent(frame) ?: return emptyList()
        val seen = LinkedHashSet<Component>()
        var c: Component? = first
        while (c != null && seen.add(c) && seen.size < 400) c = policy.getComponentAfter(frame, c)
        return seen.filter { SwingUtilities.isDescendingFrom(it, tab) }
    }

    /** The shown, enabled controls of the wizard page that the Tab key does not reach, less [WizardFit.KNOWN_NO_FOCUS]. */
    private fun unreachable(frame: JFrame, tab: Container): List<String> {
        val order = focusOrder(frame, tab).toSet()
        fun inControl(c: Component) = generateSequence(c.parent) { it.parent }.any { it is JScrollBar || it is JComboBox<*> }
        return tab.descendants().filter { c ->
            c.isShowing && c.isEnabled && c.width > 0 && !inControl(c) &&
                (c is AbstractButton || c is JComboBox<*> || (c is JTextComponent && c.isEditable))
        }.filter { it !in order && it.name !in WizardFit.KNOWN_NO_FOCUS }.map { "${WizardFit.describe(it)} is not in the focus order" }
    }

    private fun click(frame: JFrame, name: String) =
        (frame.contentPane.descendants().first { it.name == name } as AbstractButton).doClick()

    /** The content of [frame] at the scale of the display, as the screen shows it. */
    private fun snapshot(frame: JFrame, file: File) {
        val scale = frame.graphicsConfiguration.defaultTransform.scaleX
        val pane = frame.contentPane
        val image = BufferedImage((pane.width * scale).toInt().coerceAtLeast(1), (pane.height * scale).toInt().coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.scale(scale, scale)
        pane.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
    }

    private fun edt(action: () -> Unit) = SwingUtilities.invokeAndWait(action)

    private fun <T> onEdt(get: () -> T): T {
        var value: Any? = null
        SwingUtilities.invokeAndWait { value = get() }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    private fun Component.descendants(): List<Component> =
        listOf(this) + if (this is Container) components.flatMap { it.descendants() } else emptyList()
}
