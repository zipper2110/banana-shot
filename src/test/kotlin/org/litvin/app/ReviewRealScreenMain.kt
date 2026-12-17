package org.litvin.app

import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.PointV1
import org.litvin.adjustments.AdjustmentsSession
import org.litvin.license.AllowNewWork
import org.litvin.license.TestExpiry
import org.litvin.media.productionMediaPlayerFactory
import org.litvin.projects.FileProjectsRepository
import org.litvin.scoring.ScoreIO
import org.litvin.ui.tabs.points.SwingPointsPanel
import org.litvin.ui.tabs.points.detect.RoughReview
import org.litvin.ui.tabs.projects.SwingProjectsPanel
import java.awt.Component
import java.awt.Container
import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.JFrame
import javax.swing.SwingUtilities

/**
 * S2 (the manager, 2026-12-18): screen captures of the release review in the real main window of the app (FlatLaf,
 * real mpv players, a real video), to see the speed control as the user sees it. The Points tab, the review with the
 * list, and the review with the list collapsed. For each one it also writes a capture of the speed control
 * (`*-speed.png`). It uses a project in [out] only, memory preferences and no analytics.
 *
 * Usage: ReviewRealScreenMain <video> <out folder>
 */
object ReviewRealScreenMain {
    private lateinit var frame: JFrame
    private lateinit var out: File

    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        out = File(args[1]).apply { mkdirs() }
        val appData = File(out, "appdata").apply { mkdirs() }
        val repository = FileProjectsRepository(File(out, "projects"), newWork = AllowNewWork)
        val project = repository.createProject(video.absolutePath, "review-real-check")
        val manifest = File(project.path).let { if (it.isFile) it else File(it, "project.json") }
        val dir = manifest.parentFile.absolutePath
        ScoreIO.writeForProjectDir(dir, ScoreIO.readForProjectDir(dir).copy(scoreSettingsReviewed = true))
        // Automatic points to review: 12 clips of 5 s
        val points = (0 until 12).map { i ->
            PointV1(id = "p$i", startMs = 500 + i * 6_000, endMs = 5_500 + i * 6_000, auto = AutoMarkV1(AutoKind.RALLY, null, false))
        }
        EdlIO.writeForProjectDir(dir, EdlIO.readForProjectDir(dir).copy(points = points))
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
        // The look of the app, as SwingMainApp sets it before the factory makes the window
        edt { org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT) }
        val handle = onEdt { SwingApplicationFactory.create(services) }
        frame = handle.frame
        edt { frame.extendedState = JFrame.MAXIMIZED_BOTH }
        Thread.sleep(2_000)
        edt { java.awt.Window.getWindows().filter { it !== frame && it.isShowing }.forEach { it.dispose() } }
        edt {
            val projects = frame.contentPane.descendants().filterIsInstance<SwingProjectsPanel>().first()
            projects.onProjectOpened?.invoke(manifest.absolutePath)
        }
        Thread.sleep(3_000)
        click("nav-points")
        capture("1-points-tab")
        // The review opens as the Detect tab opens it: the private opener of the Points tab
        edt {
            val panel = frame.contentPane.descendants().filterIsInstance<SwingPointsPanel>().first()
            val open = SwingPointsPanel::class.java.declaredMethods.first { it.name == "openDetectReview" && it.parameterCount == 1 }
            open.isAccessible = true
            open.invoke(panel, null)
        }
        Thread.sleep(1_000)
        click("nav-detect")
        capture("2-review")
        edt { frame.contentPane.descendants().filterIsInstance<RoughReview>().first().setSideCollapsed(true) }
        capture("3-review-collapsed")
        edt { frame.contentPane.descendants().filterIsInstance<RoughReview>().first().setSideCollapsed(false) }
        edt { handle.close() }
        println("DONE")
        System.exit(0)
    }

    /** Waits, then writes a capture of the window and of the speed control that shows. */
    private fun capture(name: String) {
        Thread.sleep(2_500)
        edt { frame.toFront() }
        Thread.sleep(300)
        var bounds = Rectangle()
        var speed: Rectangle? = null
        var look = ""
        edt {
            bounds = Rectangle(frame.locationOnScreen, frame.size)
            val control = frame.contentPane.descendants().firstOrNull { it is org.litvin.ui.commons.SpeedControl && it.isShowing }
            speed = control?.let { Rectangle(it.locationOnScreen, it.size) }
            look = "${javax.swing.UIManager.getLookAndFeel().name}; speed list UI " +
                ((control as? org.litvin.ui.commons.SpeedControl)?.combo?.ui?.javaClass?.simpleName ?: "none")
        }
        // The window as Swing paints it, also when the screen is locked (no video: mpv draws on its own canvas)
        edt {
            val root = frame.rootPane
            val scale = frame.graphicsConfiguration.defaultTransform.scaleX
            val image = java.awt.image.BufferedImage((root.width * scale).toInt(), (root.height * scale).toInt(), java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.scale(scale, scale)
            root.printAll(g)
            g.dispose()
            ImageIO.write(image, "png", File(out, "$name-paint.png"))
        }
        val robot = Robot()
        ImageIO.write(robot.createScreenCapture(bounds), "png", File(out, "$name.png"))
        speed?.let { r ->
            val wide = Rectangle(r.x - 140, r.y - 12, r.width + 180, r.height + 24)
            ImageIO.write(robot.createScreenCapture(wide), "png", File(out, "$name-speed.png"))
        }
        println("$name: $look, speed at $speed")
    }

    private fun click(name: String) {
        edt {
            val button = frame.contentPane.descendants().firstOrNull { it.name == name && it.isShowing } as? AbstractButton
                ?: error("No showing button $name")
            button.doClick()
        }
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
