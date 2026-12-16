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
import java.awt.Component
import java.awt.Container
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import javax.swing.AbstractButton
import javax.swing.JFrame
import javax.swing.SwingUtilities

/**
 * S2 (the user, 2026-12-16): the shared video position in the real main window of the app, with real mpv players and a
 * real video, on the screen. It uses a project in [out] only, memory preferences (not the preferences of the user's
 * app) and no analytics.
 *
 * The steps: the Points tab, a seek of its player (as the user does), the Colors & Transform tab and each of its
 * sub-tabs, a seek there, and the Points tab again. After each step it logs the position and the status of each
 * player, and it checks that the shown player is at the expected position and paused. The window closes at the end.
 *
 * Usage: SharedPlayheadScreenMain <video> <out folder>
 */
object SharedPlayheadScreenMain {
    /** The players of the app by screen, to read their positions. */
    private val players = HashMap<MediaScreen, SwingMediaPlayer>()

    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val appData = File(out, "appdata").apply { mkdirs() }
        val repository = FileProjectsRepository(File(out, "projects"), newWork = AllowNewWork)
        val project = repository.createProject(video.absolutePath, "shared-position-check")
        val dir = File(project.path).let { if (it.isDirectory) it else it.parentFile }.absolutePath
        // The user has seen the score settings: the Points tab opens no dialog.
        ScoreIO.writeForProjectDir(dir, ScoreIO.readForProjectDir(dir).copy(scoreSettingsReviewed = true))
        val real = productionMediaPlayerFactory()
        val factory = object : MediaPlayerFactory {
            override fun create(screen: MediaScreen): SwingMediaPlayer = real.create(screen).also { players[screen] = it }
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
        val frame = handle.frame
        var failures = 0
        fun step(name: String, shown: MediaScreen, expectedMs: Long) {
            Thread.sleep(2_500)
            val player = players.getValue(shown)
            val at = player.currentTimeMs()
            val status = player.status()
            val ok = kotlin.math.abs(at - expectedMs) <= 100 && status != PlayerStatus.PLAYING
            if (!ok) failures++
            val all = players.entries.joinToString(", ") { (screen, p) -> "$screen ${p.currentTimeMs()} ms ${p.status()}" }
            println("${if (ok) "OK  " else "FAIL"} $name: the shown player ($shown) is at $at ms, $status (expected $expectedMs ms, paused); $all")
        }
        edt { frame.extendedState = JFrame.MAXIMIZED_BOTH }
        Thread.sleep(1_500)
        edt { click(frame, "projects-open-${project.id}") }
        Thread.sleep(2_000)
        edt { click(frame, "nav-points") }
        Thread.sleep(3_000)
        edt { players.getValue(MediaScreen.POINTS).seek(30_400) }                       // the user seeks on the Points tab
        step("1 Points tab, after a seek to 30.4 s", MediaScreen.POINTS, 30_400)
        edt { click(frame, "nav-adjust-video") }
        step("2 Colors & Transform tab", MediaScreen.ADJUST_VIDEO, 30_400)
        listOf("trim", "colors", "transform").forEach { section ->
            edt { click(frame, "adjust-section-$section") }
            step("3 sub-tab $section", MediaScreen.ADJUST_VIDEO, 30_400)
        }
        edt { players.getValue(MediaScreen.ADJUST_VIDEO).seek(52_800) }                 // the user moves on Transform
        step("4 Transform, after a seek to 52.8 s", MediaScreen.ADJUST_VIDEO, 52_800)
        edt { click(frame, "nav-points") }
        step("5 Points tab again", MediaScreen.POINTS, 52_800)
        edt { click(frame, "nav-stats") }
        Thread.sleep(500)
        edt { click(frame, "nav-adjust-video") }
        step("6 Colors & Transform after the Stats tab", MediaScreen.ADJUST_VIDEO, 52_800)
        edt { handle.close() }
        println(if (failures == 0) "ALL STEPS OK" else "$failures STEPS FAILED")
        System.exit(if (failures == 0) 0 else 1)
    }

    private fun click(frame: JFrame, name: String) =
        (frame.contentPane.descendants().first { it.name == name } as AbstractButton).doClick()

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
