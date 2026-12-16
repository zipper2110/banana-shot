package org.litvin.app

import org.litvin.adjustments.AdjustmentsSession
import org.litvin.license.AllowNewWork
import org.litvin.license.TestExpiry
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.PointV1
import org.litvin.projects.FileProjectsRepository
import org.litvin.autodetect.rough.RoughPipeline
import org.litvin.scoring.ScoreIO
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
import javax.swing.JFrame
import javax.swing.JScrollPane
import javax.swing.SwingUtilities

/**
 * S2 (the manager, 2026-12-16): the Detect tab in the real main window of the app ([SwingApplicationFactory]), on the
 * screen, maximized, at the display scale of this JVM (start it with -Dsun.java2d.uiScale=1.25). It uses a project in
 * [out] only, memory preferences (not the preferences of the user's app), no analytics and media players with no video.
 *
 * It opens the project, clicks Detect in the sidebar, shows the wizard steps that need no run (the start, the match
 * range, the players), and then the review of 40 detected points. For each page it writes the window (with the title
 * bar of the app as a text line in the log) to `<out>/<name>.png` at the scale of the display, and it lists the texts
 * that do not fit ([WizardFit.fitProblems]) and the parts that scroll. The steps of a run (progress, result) are in
 * WizardScaleSnapshotMain. The window closes at the end.
 *
 * Usage: DetectTabScreenMain <video> <out folder>
 */
object DetectTabScreenMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val appData = File(out, "appdata").apply { mkdirs() }
        // The Detect tab shows only when the model files are there. The check runs no detection: empty files are enough.
        val models = File(out, "models").apply { mkdirs() }
        listOf(RoughPipeline.DINO_FILE, RoughPipeline.RALLY_FILE).forEach { File(models, it).writeText("") }
        System.setProperty("bananashot.roughModels", models.absolutePath)
        val repository = FileProjectsRepository(File(out, "projects"), newWork = AllowNewWork)
        val project = repository.createProject(video.absolutePath, "detect-tab-screen")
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
            mediaPlayers = RoughAppRunMain.Players(3_600_000.0),
            renderService = RoughAppRunMain.NoOpRenderService,
            filePicker = RoughAppRunMain.NoOpFilePicker,
            dialogs = RoughAppRunMain.LogDialogs,
            projectsRepository = repository,
            completedRenders = RoughAppRunMain.NoRenders,
            adjustments = AdjustmentsSession(ScheduledThreadPoolExecutor(1), 60_000),
            expiry = TestExpiry.controller(appData),
        )
        val handle = onEdt { SwingApplicationFactory.create(services) }
        var problems = 0
        val frame = handle.frame
        fun page(name: String, scrolls: Boolean = true) {
            Thread.sleep(700)
            edt {
                frame.validate()
                val tab = frame.contentPane.descendants().first { it.name == "detect-tab" } as Container
                val found = WizardFit.fitProblems(tab) + if (scrolls) scrolling(tab) else emptyList()
                problems += found.size
                println("$name: title \"${frame.title}\"; tab ${tab.width}x${tab.height}; ${if (found.isEmpty()) "all fits" else found.joinToString("; ")}")
                snapshot(frame, File(out, "$name.png"))
            }
        }
        edt {
            frame.extendedState = JFrame.MAXIMIZED_BOTH
            val scale = frame.graphicsConfiguration.defaultTransform.scaleX
            println("display scale $scale, screen ${frame.graphicsConfiguration.bounds}")
        }
        Thread.sleep(1500)
        edt { click(frame, "projects-open-${project.id}") }
        Thread.sleep(1500)
        edt { click(frame, "nav-detect") }
        val tab = onEdt { frame.contentPane.descendants().filterIsInstance<SwingPointsPanel>().single().detectTab!! }
        val wizard = onEdt { tab.wizard!! }
        page("screen-1-start")
        edt { wizard.show(RoughWizard.Step.RANGE) }
        page("screen-2-range")
        edt { wizard.show(RoughWizard.Step.PLAYERS) }
        page("screen-3-players")
        edt { wizard.onReview() }
        page("screen-4-review", scrolls = false)
        edt { click(frame, "nav-points") }
        Thread.sleep(500)
        println("points tab: title \"${onEdt { frame.title }}\"")
        edt { click(frame, "nav-detect") }
        page("screen-5-review-again", scrolls = false)
        edt { handle.close() }
        println(if (problems == 0) "ALL PAGES FIT" else "$problems FIT PROBLEMS")
        System.exit(if (problems == 0) 0 else 1)
    }

    /** The scroll panes of the wizard page that show a bar: the page does not fit. */
    private fun scrolling(tab: Container): List<String> = tab.descendants().filterIsInstance<JScrollPane>()
        .filter { it.isShowing && (it.verticalScrollBar.isVisible || it.horizontalScrollBar.isVisible) }
        .map { "scrolls: ${it.name ?: it.viewport.view?.name ?: it.javaClass.simpleName} (${it.viewport.view?.preferredSize?.height} > ${it.viewport.height})" }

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
