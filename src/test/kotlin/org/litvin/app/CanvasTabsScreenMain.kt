package org.litvin.app

import org.litvin.adjustments.AdjustmentsSession
import org.litvin.license.AllowNewWork
import org.litvin.license.TestExpiry
import org.litvin.media.MediaPlayerFactory
import org.litvin.media.MediaScreen
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.productionMediaPlayerFactory
import org.litvin.projects.FileProjectsRepository
import org.litvin.scoring.ScoreIO
import org.litvin.ui.tabs.projects.SwingProjectsPanel
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.Rectangle
import java.awt.Robot
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.sqrt

/**
 * S2 (the manager, 2026-12-18): the check of the video canvas fix (62fb66bf) in the real main window of the app, with
 * real mpv players and a real video, on the screen. The canvas of a player must show only while its tab shows: on
 * macOS, the canvas of the Points tab stayed black over the Detect tab after "Create and detect points".
 *
 * It uses a project in [out] only, memory preferences (not the preferences of the user's app) and no analytics. The
 * detection must be available (the model files, see `-Dbananashot.roughModels`), so that the app has the Detect tab.
 * The steps: "Create and detect points" (the open of the project and the start of the detection in one step, as the
 * New project window does), step 1, Next to the match range, Back; tab switches; playback across a tab switch; and
 * a minimize and a restore on each tab. After each step it writes a screen capture of the window to [out] and logs the
 * state of the canvas of each player. A step fails when a canvas is visible while its player panel does not show.
 *
 * Usage: CanvasTabsScreenMain <video> <out folder>
 */
object CanvasTabsScreenMain {
    private val players = ArrayList<Pair<MediaScreen, SwingMediaPlayer>>()
    private var failures = 0
    private lateinit var frame: JFrame
    private lateinit var out: File
    private var shot = 0

    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        out = File(args[1]).apply { mkdirs() }
        val appData = File(out, "appdata").apply { mkdirs() }
        val repository = FileProjectsRepository(File(out, "projects"), newWork = AllowNewWork)
        val project = repository.createProject(video.absolutePath, "canvas-tabs-check")
        val manifest = File(project.path).let { if (it.isFile) it else File(it, "project.json") }
        val dir = manifest.parentFile.absolutePath
        ScoreIO.writeForProjectDir(dir, ScoreIO.readForProjectDir(dir).copy(scoreSettingsReviewed = true))
        val real = productionMediaPlayerFactory()
        val factory = object : MediaPlayerFactory {
            override fun create(screen: MediaScreen): SwingMediaPlayer =
                real.create(screen).also { synchronized(players) { players += screen to it } }
            override fun close() = real.close()
        }
        val services = AppServices(
            paths = AppDataPaths(appData),
            preferences = PreferencesProvider { RoughAppRunMain.MemoryPreferences() },
            executors = RoughAppRunMain.Executors(),
            mediaPlayers = factory,
            renderService = RoughAppRunMain.NoOpRenderService,
            filePicker = RoughAppRunMain.NoOpFilePicker,
            dialogs = RoughAppRunMain.LogDialogs,
            projectsRepository = repository,
            completedRenders = RoughAppRunMain.NoRenders,
            adjustments = AdjustmentsSession(ScheduledThreadPoolExecutor(1), 60_000),
            expiry = TestExpiry.controller(appData),
        )
        val handle = onEdt { SwingApplicationFactory.create(services) }
        frame = handle.frame
        edt { frame.extendedState = JFrame.MAXIMIZED_BOTH }
        Thread.sleep(2_000)
        // The sidebar shows the Detect button only with an open project, so the check looks for the hidden button too
        if (onEdt { frame.contentPane.descendants().none { it.name == "nav-detect" } }) {
            println("FAIL no Detect tab: the app has no detection (model files?)")
            edt { handle.close() }
            System.exit(2)
        }

        // The first start opens the Help overview over the window: close it, so the captures show the tabs
        edt { java.awt.Window.getWindows().filter { it !== frame && it.isShowing }.forEach { println("closes the window ${(it as? java.awt.Dialog)?.title}"); it.dispose() } }

        // The project opens in the Points tab first: steps 2 to 4 need the Points video with its canvas (the Mac
        // black area was this canvas over Detect step 1). The range step of step 1 takes the video from the Points tab.
        edt {
            val projects = frame.contentPane.descendants().filterIsInstance<SwingProjectsPanel>().first()
            projects.onProjectOpened?.invoke(manifest.absolutePath)
        }
        Thread.sleep(3_000)

        // 2. Tab switches
        repeat(3) { round ->
            click("nav-points")
            step("2.${round + 1}a Points tab")
            click("nav-detect")
            step("2.${round + 1}b Detect tab")
        }

        // 3. Playback on the Points tab across a tab switch
        click("nav-points")
        Thread.sleep(1_500)
        val points = players.last { it.first == MediaScreen.POINTS }.second
        edt { points.play() }
        Thread.sleep(3_000)
        val before = points.currentTimeMs()
        step("3a Points tab, playing", wait = 0)
        click("nav-detect")
        step("3b Detect tab while the Points video was playing", wait = 2_000)
        click("nav-points")
        Thread.sleep(2_000)
        val back = points.currentTimeMs()
        val statusBack = points.status()
        edt { if (points.status() != PlayerStatus.PLAYING) points.play() }
        Thread.sleep(3_000)
        val after = points.currentTimeMs()
        step("3c Points tab again, playing", wait = 0)
        val plays = after - back > 1_500
        if (!plays) failures++
        println("${if (plays) "OK  " else "FAIL"} 3 playback: $before ms before the switch; back on Points at $back ms ($statusBack); " +
            "3 s of play later at $after ms")
        edt { points.pause() }

        // 4. Minimize and restore on each tab
        for (tab in listOf("nav-points", "nav-detect")) {
            click(tab)
            Thread.sleep(1_500)
            edt { frame.extendedState = JFrame.ICONIFIED }
            Thread.sleep(1_500)
            edt {
                frame.extendedState = JFrame.MAXIMIZED_BOTH
                frame.toFront()
            }
            step("4 ${tab.removePrefix("nav-")} tab after a minimize and a restore", wait = 2_500)
        }

        // 1. "Create and detect points": the New project window opens the project and starts the detection in one step.
        edt {
            val projects = frame.contentPane.descendants().filterIsInstance<SwingProjectsPanel>().first()
            projects.onStartDetection?.invoke()
        }
        step("1a Create and detect points: Detect step 1", wait = 4_000)
        click("detect-next")
        step("1b Next: the match range step", wait = 4_000)
        click("detect-back")
        step("1c Back: step 1", wait = 3_000)

        edt { handle.close() }
        println(if (failures == 0) "ALL STEPS OK" else "$failures STEPS FAILED")
        System.exit(if (failures == 0) 0 else 1)
    }

    /** Waits, captures the window, and checks the canvas of each player. */
    private fun step(name: String, wait: Long = 2_500) {
        if (wait > 0) Thread.sleep(wait)
        edt { frame.toFront() }
        Thread.sleep(300)
        var bad = false
        val lines = ArrayList<String>()
        var bounds = Rectangle()
        var content = Rectangle()
        val videos = ArrayList<Pair<String, Rectangle>>()
        edt {
            bounds = Rectangle(frame.locationOnScreen, frame.size)
            val nav = find("nav-points")!!.parent
            val navRight = SwingUtilities.convertPoint(nav, nav.width, 0, frame).x
            content = Rectangle(navRight, 0, frame.width - navRight, frame.height)
            synchronized(players) {
                players.forEachIndexed { index, (screen, player) ->
                    val host = player.component
                    val canvas = (host as? Container)?.descendants()?.filterIsInstance<Canvas>()?.firstOrNull()
                    val stale = canvas != null && canvas.isVisible && !host.isShowing
                    if (stale) bad = true
                    // A hidden panel: the first hidden part above it, so the log tells why
                    val why = if (host.isShowing) "" else generateSequence(host as Component) { it.parent }
                        .firstOrNull { !it.isVisible }?.let { " (hidden: ${it.name ?: it.javaClass.name.substringAfterLast('.')})" }
                        ?: if (host.parent == null) " (not in a window)" else ""
                    lines += "    player $index $screen: panel ${if (host.isShowing) "shows" else "hidden"}$why, canvas " +
                        "${if (canvas?.isVisible == true) "visible" else "hidden"}${if (stale) "  <-- STALE" else ""}"
                    if (host.isShowing && host.width > 0) {
                        val at = SwingUtilities.convertPoint(host, 0, 0, frame)
                        videos += "$index $screen" to Rectangle(at.x, at.y, host.width, host.height)
                    }
                }
            }
        }
        val image = Robot().createScreenCapture(bounds)
        val file = File(out, "%02d-%s.png".format(++shot, name.substringBefore(' ').replace('.', '_')))
        ImageIO.write(image, "png", file)
        if (bad) failures++
        val scale = image.width.toDouble() / bounds.width
        println("${if (bad) "FAIL" else "OK  "} $name -> ${file.name}; black part of the tab area ${pct(black(image, content, scale))}")
        videos.forEach { (label, r) -> println("    video area of player $label: picture spread ${"%.1f".format(spread(image, r, scale))}") }
        lines.forEach(::println)
    }

    private fun scaled(r: Rectangle, s: Double) = Rectangle((r.x * s).toInt(), (r.y * s).toInt(), (r.width * s).toInt(), (r.height * s).toInt())

    /** The part of the pixels of [r] that are black (each channel below 6). */
    private fun black(image: BufferedImage, r: Rectangle, s: Double): Double {
        val a = scaled(r, s).intersection(Rectangle(0, 0, image.width, image.height))
        var n = 0
        var k = 0
        for (y in a.y until a.y + a.height step 4) for (x in a.x until a.x + a.width step 4) {
            val c = image.getRGB(x, y)
            n++
            if ((c shr 16 and 255) < 6 && (c shr 8 and 255) < 6 && (c and 255) < 6) k++
        }
        return if (n == 0) 0.0 else k.toDouble() / n
    }

    /** The standard deviation of the brightness in [r]: about 0 for a plain black area, high for a video picture. */
    private fun spread(image: BufferedImage, r: Rectangle, s: Double): Double {
        val a = scaled(r, s).intersection(Rectangle(0, 0, image.width, image.height))
        var n = 0
        var sum = 0.0
        var sq = 0.0
        for (y in a.y until a.y + a.height step 4) for (x in a.x until a.x + a.width step 4) {
            val c = image.getRGB(x, y)
            val v = ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 3.0
            n++
            sum += v
            sq += v * v
        }
        if (n == 0) return 0.0
        val mean = sum / n
        return sqrt((sq / n - mean * mean).coerceAtLeast(0.0))
    }

    private fun pct(v: Double) = "%.0f%%".format(v * 100)

    private fun find(name: String): Component? = frame.contentPane.descendants().firstOrNull { it.name == name && it.isShowing }

    private fun click(name: String) {
        edt {
            val button = find(name) as? AbstractButton ?: error("No showing button $name")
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
