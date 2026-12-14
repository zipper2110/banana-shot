package org.litvin.app

import org.litvin.ActiveQueueSnapshot
import org.litvin.CompletedRender
import org.litvin.RenderJob
import org.litvin.adjustments.AdjustmentsSession
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.rough.OnnxRoughRunner
import org.litvin.export.CompletedRendersRepository
import org.litvin.export.RenderService
import org.litvin.license.AllowNewWork
import org.litvin.license.TestExpiry
import org.litvin.media.MediaPlayerFactory
import org.litvin.media.MediaScreen
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.points.EdlIO
import org.litvin.projects.FileProjectsRepository
import org.litvin.ui.commons.FilePicker
import org.litvin.ui.commons.UserDialogService
import org.litvin.ui.tabs.points.SwingPointsPanel
import org.litvin.ui.tabs.points.detect.DetectBar
import org.litvin.ui.tabs.points.detect.DetectHost
import org.litvin.ui.tabs.points.detect.DetectSetup
import org.litvin.ui.tabs.points.detect.DetectSetups
import org.litvin.ui.tabs.points.detect.ReviewPoints
import org.litvin.ui.tabs.points.detect.RoughReview
import org.litvin.ui.tabs.points.detect.RoughSetup
import org.litvin.ui.tabs.points.detect.RoughWizard
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.prefs.AbstractPreferences
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * A197 (S2, the manager 2026-12-13): one run of the release detection through the app factory, with no lab setup on
 * the class path (run it on the release trial tree). No window shows on the screen: the app frame is made with
 * `show = false` and gets a peer only for the fonts ([JFrame.addNotify]).
 *
 * It checks that [DetectSetups.load] in [SwingApplicationFactory] picks the in-app runner ([OnnxRoughRunner]), then
 * runs the release wizard ([RoughWizard], made by the setup) on the host of the Points tab: the start, the progress,
 * the import into the Points tab, and the release review ([RoughReview], on the clips of the Points tab). It prints
 * "CHECK pass/FAIL" lines and writes snapshots to `out/snap`. It writes only into [out].
 *
 * The run gives no model folder: the app finds the model files by its own lookup ([OnnxRoughRunner.defaultModelDir]:
 * `natives/<platform>/models` of the app folder, else `target/native/<platform>/models` of the working folder, which
 * Get-NativeDependencies.ps1 fills). Start it in the folder of the tree.
 *
 * Usage: RoughAppRunMain <video> <out folder>
 */
object RoughAppRunMain {
    private val T0 = System.nanoTime()
    private fun log(text: String) = println("%8.1f s  %s".format((System.nanoTime() - T0) / 1e9, text))
    private var fails = 0
    private fun check(name: String, ok: Boolean) {
        if (!ok) fails++
        log("CHECK ${if (ok) "pass" else "FAIL"}: $name")
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val snap = File(out, "snap").apply { mkdirs() }
        val appData = File(out, "appdata").apply { mkdirs() }
        val seconds = probeSeconds(org.litvin.ApplicationLayout.current().ffprobeExecutable, video)
        log("video ${video.name}, $seconds s")

        check("no lab setup on the class path", runCatching { Class.forName(DetectSetups.LAB_CLASS) }.isFailure)
        val layout = org.litvin.ApplicationLayout.current()
        val models = OnnxRoughRunner.defaultModelDir(layout)
        log("app folder natives ${layout.nativeRoot}; model folder ${models.absolutePath}: ${models.list()?.sorted()}")
        check("no model folder is given by hand", System.getProperty("bananashot.roughModels") == null)

        val repository = FileProjectsRepository(File(out, "projects"), newWork = AllowNewWork)
        val project = repository.createProject(video.absolutePath, "rough-app-run")
        val services = AppServices(
            paths = AppDataPaths(appData),
            preferences = PreferencesProvider { MemoryPreferences() },
            executors = Executors(),
            mediaPlayers = Players((seconds ?: 0.0) * 1000),
            renderService = NoOpRenderService,
            filePicker = NoOpFilePicker,
            dialogs = LogDialogs,
            projectsRepository = repository,
            completedRenders = NoRenders,
            adjustments = AdjustmentsSession(ScheduledThreadPoolExecutor(1), 60_000),
            expiry = TestExpiry.controller(appData),
        )
        val handle = onEdt { SwingApplicationFactory.create(services, show = false).also { it.frame.addNotify() } }
        check("the app frame is not on the screen", !onEdt { handle.frame.isShowing })
        edt { (handle.frame.descendants().first { it.name == "projects-open-${project.id}" } as AbstractButton).doClick() }
        Thread.sleep(1000)

        val panel = onEdt { handle.frame.descendants().filterIsInstance<SwingPointsPanel>().single() }
        val setup = panel.field<DetectSetup?>("detect")
        log("setup ${setup?.javaClass?.simpleName}, engine ${setup?.engine?.javaClass?.simpleName}, roughOnly ${setup?.roughOnly}")
        check("the factory picks the release setup with the in-app runner", setup is RoughSetup && setup.engine is OnnxRoughRunner && setup.roughOnly)
        check("the release setup has no lab parts for the Points tab", panel.lazyField<Any?>("detectLab") == null)
        val bar = onEdt { handle.frame.descendants().filterIsInstance<DetectBar>().singleOrNull() }
        check("the Points tab has the Detect points button", bar != null && onEdt { bar.descendants().any { it.name == "points-detect" } })
        setup as RoughSetup
        bar!!

        val tabHost = panel.field<DetectHost>("detectHost")
        log("host: project ${tabHost.projectDir?.name}, video ${tabHost.video?.name}, ${tabHost.videoSeconds} s")
        check("the host of the Points tab has the project video", tabHost.video?.canonicalFile == video.canonicalFile)
        var reviews = 0
        val host = object : DetectHost by tabHost {
            // The app opens the release review here; this run makes it off the screen below.
            override fun openReview() {
                reviews++
            }
        }
        lateinit var wizard: RoughWizard
        lateinit var frame: JFrame
        edt {
            wizard = setup.wizard(bar, host)
            frame = wizard.build().apply { setSize(1200, 800) }
            log("wizard at ${wizard.step}")
            wizard.show(RoughWizard.Step.RANGE)
            frame.button("detect-full").doClick()
            // The user (2026-12-14): the players step waits for singles or doubles (-Ddetect.format=doubles for doubles)
            frame.button("detect-format-${if (System.getProperty("detect.format") == "doubles") 1 else 0}").doClick()
            frame.button("detect-next").doClick()                   // A197 item 21: the players step
        }
        waitFor(20_000) { onEdt { wizard.runSeconds != null } }
        edt {
            log("estimate ${wizard.runSeconds} s")
            snapshot(frame, snap, "app-1-check-start")
            frame.button("detect-start").doClick()
            check("the start goes to the detection step", wizard.step == RoughWizard.Step.PROGRESS)
        }
        val start = System.nanoTime()
        waitFor(3_600_000) { (setup.engine.state as? DetectState.Running)?.let { it.stage?.code == "image" && (it.progress ?: 0.0) >= 0.3 } == true }
        edt {
            snapshot(frame, snap, "app-2-progress")
            bar.refresh()
            snapshot(bar, snap, "app-2-bar-running", 520)
            log("progress: ${setup.engine.state}")
        }
        waitFor(3_600_000) { reviews > 0 || setup.engine.state is DetectState.Failed || onEdt { wizard.step == RoughWizard.Step.FAILED || wizard.step == RoughWizard.Step.NO_POINTS } }
        log("run: ${"%.0f".format((System.nanoTime() - start) / 1e9)} s, state ${setup.engine.state}, wizard ${onEdt { wizard.step }}")
        Thread.sleep(1000)
        val autoPoints = tabHost.autoPoints()
        val saved = EdlIO.readForProjectDir(tabHost.projectDir!!.absolutePath).points.filter { it.auto != null }
        log("automatic points: tab ${autoPoints.size}, project file ${saved.size}; first ${autoPoints.take(3).map { "${it.startMs}-${it.endMs}" }}")
        check("the import adds the points to the Points tab and the review opens", autoPoints.isNotEmpty() && reviews == 1)
        check("the release points have no winner and no near end", autoPoints.all { it.auto?.winnerPercent == null && it.auto?.nearPlayer == null })
        if (onEdt { frame.isDisplayable }) edt { frame.dispose() }
        edt {
            bar.refresh()
            check("the button shows the done look", bar.look == DetectBar.Look.DONE)
            snapshot(bar, snap, "app-3-bar-done", 520)
            handle.frame.setSize(1400, 900)
            handle.frame.validate()
            snapshot(handle.frame, snap, "app-3-points-tab")
        }

        val points = panel.field<ReviewPoints>("reviewPoints")
        edt {
            val review = RoughReview(handle.frame, Players.Fake(0.0), video, AdjustmentsV1(), points, null) {}
            review.setSize(1300, 780)
            review.addNotify()
            review.validate()
            check("the release review lists the points of the Points tab", points.points().count { it.auto != null } == autoPoints.size)
            snapshot(review, snap, "app-4-release-review")
            review.dispose()
        }
        log("snapshots in $snap: ${snap.list()?.sorted()}")
        edt { handle.close() }
        log(if (fails == 0) "ALL CHECKS PASS" else "$fails CHECKS FAIL")
        System.exit(if (fails == 0) 0 else 1)
    }

    private fun probeSeconds(ffprobe: String, video: File): Double? = runCatching {
        val p = ProcessBuilder(ffprobe, "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", video.absolutePath).start()
        p.inputStream.bufferedReader().readText().trim().toDouble().also { p.waitFor() }
    }.getOrNull()

    @Suppress("UNCHECKED_CAST")
    private fun <T> Any.field(name: String): T = javaClass.getDeclaredField(name).let { it.isAccessible = true; it.get(this) as T }

    @Suppress("UNCHECKED_CAST")
    private fun <T> Any.lazyField(name: String): T = field<Lazy<T>>("$name\$delegate").value

    private fun edt(action: () -> Unit) = SwingUtilities.invokeAndWait(action)

    private fun <T> onEdt(get: () -> T): T {
        var value: Any? = null
        SwingUtilities.invokeAndWait { value = get() }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    private fun waitFor(ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            if (System.currentTimeMillis() > until) {
                log("TIMEOUT after $ms ms")
                return
            }
            Thread.sleep(500)
        }
    }

    private fun Component.descendants(): List<Component> =
        listOf(this) + if (this is Container) components.flatMap { it.descendants() } else emptyList()

    private fun JFrame.button(name: String) = contentPane.descendants().first { it.name == name } as JButton

    private fun snapshot(frame: JFrame, folder: File, name: String) {
        frame.validate()
        snapshotOf(frame.contentPane, folder, name)
    }

    private fun snapshot(component: Container, folder: File, name: String, width: Int) {
        component.setSize(width, component.preferredSize.height)
        fun lay(c: Container) {
            c.doLayout()
            c.components.filterIsInstance<Container>().forEach(::lay)
        }
        lay(component)
        snapshotOf(component, folder, name)
    }

    private fun snapshotOf(component: Component, folder: File, name: String) {
        val image = BufferedImage(component.width.coerceAtLeast(1), component.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        component.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }

    private class Executors : ExecutorProvider {
        private val executors = mutableListOf<ExecutorService>()
        override fun createExecutor(name: String): ExecutorService = DirectExecutorService().also(executors::add)
        override fun createScheduledExecutor(name: String): ScheduledExecutorService = ScheduledThreadPoolExecutor(1).also(executors::add)
        override fun close() = executors.forEach(ExecutorService::shutdownNow)
    }

    private class DirectExecutorService : AbstractExecutorService() {
        private var shutdown = false
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() { shutdown = true }
        override fun shutdownNow(): MutableList<Runnable> { shutdown = true; return mutableListOf() }
        override fun isShutdown(): Boolean = shutdown
        override fun isTerminated(): Boolean = shutdown
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = shutdown
    }

    /** Media players with no video (no mpv window): the length of the video is [durationMs]. */
    private class Players(private val durationMs: Double) : MediaPlayerFactory {
        override fun create(screen: MediaScreen): SwingMediaPlayer = Fake(durationMs)
        override fun close() = Unit

        class Fake(private val durationMs: Double) : SwingMediaPlayer {
            override val component: Component = JPanel()
            override var onReady: (() -> Unit)? = null
            override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
            override var onTimeChanged: ((Long) -> Unit)? = null
            override fun load(file: File) = Unit
            override fun play() = Unit
            override fun pause() = Unit
            override fun seek(ms: Long) = Unit
            override fun setRate(rate: Float) = Unit
            override fun status() = PlayerStatus.UNKNOWN
            override fun currentTimeMs() = 0L
            override fun totalDurationMs() = durationMs.toLong()
            override fun isAdjustSupported() = true
            override fun applyColorAdjustments(adj: AdjustmentsV1) = Unit
            override fun applyGeometryAdjustments(adj: AdjustmentsV1) = true
            override fun applyPreviewAdjustments(adj: AdjustmentsV1) = Unit
            override fun applyPreviewRotation(rotationDeg: Float, reason: String) = Unit
            override fun setPreviewOverlay(overlay: VideoOverlay?) = Unit
            override fun stepFrameForward(maximumTimeMs: Long) = 0L
            override fun stepFrameBackward(minimumTimeMs: Long) = 0L
            override fun nextFrame() = Unit
            override fun setSubtitleFile(file: File) = true
            override fun activatePreview(reason: String) = Unit
            override fun deactivatePreview(reason: String) = Unit
            override fun close() = Unit
        }
    }

    private object NoOpRenderService : RenderService {
        override fun enqueue(job: RenderJob) = Unit
        override fun cancelCurrent() = Unit
        override fun cancelQueued(jobId: String) = false
        override fun observe(observer: (ActiveQueueSnapshot) -> Unit) = AutoCloseable { }
        override fun close() = Unit
    }

    private class MemoryPreferences : AbstractPreferences(null, "") {
        private val values = mutableMapOf<String, String>()
        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String): String? = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun removeNodeSpi() = Unit
        override fun keysSpi(): Array<String> = values.keys.toTypedArray()
        override fun childrenNamesSpi(): Array<String> = emptyArray()
        override fun childSpi(name: String) = MemoryPreferences()
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }

    private object NoOpFilePicker : FilePicker {
        override fun chooseSourceVideo(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?) = null
        override fun chooseExportDestination(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?) = null
    }

    /** No dialog shows: the messages go to the log. A question gets "no". */
    private object LogDialogs : UserDialogService {
        override fun showInfo(parent: Component?, message: String, title: String) = log("dialog info: $title: $message")
        override fun showError(parent: Component?, message: String, title: String) = log("dialog error: $title: $message")
        override fun confirm(parent: Component?, message: String, title: String): Boolean = false.also { log("dialog question: $title: $message") }
    }

    private object NoRenders : CompletedRendersRepository {
        override fun loadAll() = emptyList<CompletedRender>()
        override fun append(job: RenderJob) = Unit
        override fun clear() = Unit
    }
}
