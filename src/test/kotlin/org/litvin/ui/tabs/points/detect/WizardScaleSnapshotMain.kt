package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.TrimRange
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectFeed
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.VideoIdentity
import org.litvin.autodetect.rough.OnnxRoughRunner
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.points.PointV1
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.ceil

/**
 * A197 (S2, the manager 2026-12-13): the release wizard at the size that it has on the user's screen at the display
 * scale of this JVM. Start it once with -Dsun.java2d.uiScale=1.0 and once with 1.25. S6 (the user, 2026-12-15): the
 * wizard and the review are in the Detect tab, so the tool shows the main window (maximized in the work area, with the
 * sidebar) with the Detect tab at each step, and the review.
 * No window shows on the screen. It paints each page at the scale of the display (as the screen does), and it lists
 * the texts that do not fit: [WizardFit.fitProblems], and each label or button narrower than its text.
 *
 * Usage: WizardScaleSnapshotMain <out folder> [work area WxH]... The default work areas are [AREAS]: 1536x912
 * (Windows with the taskbar), 1440x780 (the Mac 1440x900 with the menu bar and the Dock, measured 2026-12-15) and
 * 1280x700. Each page line says if the page scrolls. A page that scrolls, or a control that is cut, is a problem too.
 * The exit code is 1 when a page has a problem.
 * -Dwizard.languages=en,de,ja (the codes of [AppLanguage]) makes the pages in each language; the default is English.
 * A199 (S2): UiKit and UiFonts keep the fonts of the first language of the JVM. Japanese and Chinese have fonts of
 * their own, so start one JVM for each of them (else their semibold texts show empty boxes).
 * -Dwizard.compare=<folder of the mock PNGs> (S3, 2026-12-17: the exact copy of option B): the window has the tab only,
 * and the tool puts each page next to the option B mockup of the same state (side-<page>.png). Use it with the work
 * area 1202x754 at -Dsun.java2d.uiScale=1.0: the tab is then 1202x724, as the tab of the mockup at 1280x800.
 */
object WizardScaleSnapshotMain {
    private class Engine : DetectEngine {
        val feed = DetectFeed()
        override val state: DetectState get() = feed.state
        override fun listen(listener: (DetectState) -> Unit) = feed.listen(listener)
        override fun start(projectDir: File, workName: String, video: File, settings: DetectSettings, videoSeconds: Double?, rangeMs: LongRange?) = false
        override fun stop() {}
        override fun reset() {}
        override fun estimateSeconds(video: File, rangeMs: LongRange?) = 180.0

        /** True: the runner has the pose models, so the runs have the 5th step "Server and serve side". */
        var serve = false
        // The serve step for one second of video: 0.105 s, OnnxRoughRunner.serveSecondsFor with 4 logical processors.
        override val stageWeights: Map<org.litvin.autodetect.DetectStage, Double>?
            get() = if (serve) OnnxRoughRunner.STAGE_SECONDS + (org.litvin.autodetect.DetectStage.SERVE to 0.105)
            else if (deep) mapOf(org.litvin.autodetect.DetectStage.DEEP to 0.42) else null

        /** B-83: the runner has the deep search, so "More options" has "Look for missed points" (the player pages only). */
        var deep = false

        // B-85: the runner tells a GPU, so "More options" has "Use the GPU" and "Runs on"
        override fun gpuPreview() = java.util.concurrent.CompletableFuture.completedFuture(
            org.litvin.autodetect.rough.OrtSelector.Preview("NVIDIA GeForce RTX 3060", true, null, "snapshot"))

        // B-83: without the deep search the run takes about half the time
        override fun estimateSeconds(video: org.litvin.autodetect.DetectVideo, rangeMs: LongRange?, deepSearch: Boolean) =
            if (deepSearch) 180.0 else 95.0
    }

    /**
     * [cutRange]: the project has 2 points, and the range of the step starts after the first one. The step then shows
     * the yellow banner (the range cuts off points), its highest form.
     */
    private class Host(
        override val projectDir: File,
        override val video: File,
        private val cutRange: Boolean = false,
        /** The range of the user's failed run (2026-12-16): 8 s, shorter than the minimum of the runner. */
        private val shortRange: Boolean = false,
    ) : DetectHost {
        override val videoSeconds: Double? = 600.0
        override val trimRangeMs: LongRange? = null
        override val advancedScoring = false
        override val players = ScorePlayers("M. Espinoza", "Seba H.")  // the names of the mockups

        /** The automatic points of the project: step 0 shows the review state of a run with added points. */
        var auto: List<PointV1> = emptyList()
        override fun autoPoints() = auto
        override fun openReview() {}
        /** True: another window has the video (the busy state of step 2). */
        var busy = false

        // A fake player: the Match range step shows its full page (the video area, the range bar, the play controls)
        override fun openRangeVideo(): RangeVideo? = if (busy) null else RangeVideo(
            org.litvin.ui.flow.fakes.FakeMediaPlayer(org.litvin.media.MediaScreen.POINTS), video, 600_000L,
            initial = if (cutRange) TrimRange(60_000L, 600_000L) else if (shortRange) TrimRange(12_433L, 20_542L) else null,
            points = if (cutRange) listOf(10_000L to 20_000L, 300_000L to 310_000L) else emptyList(),
        )
        override fun applyMatchRange(range: TrimRange, durationMs: Long) {}
        override fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>?): ImportPlan? = null
    }

    private const val PROBE_WAIT_MS = 14_000L

    /** The folder of the mockup PNGs (headless Chrome, 1280x800, ?o=b&t=dark&s=<state>), or null. */
    private val compare: File? = System.getProperty("wizard.compare")?.let(::File)

    /** The mockup state of each app page. */
    private val MOCK_OF = mapOf(
        "0-reviewed" to "step-0-earlier-reviewed", "0-open" to "step-0-earlier-open", "0-fresh" to "step-0-earlier-fresh",
        "0-unused" to "step-0-earlier-unused", "0-stopped" to "step-0-earlier-stopped", "0-stopped-serve" to "step-0-earlier-stopped",
        "1-notice" to "step-1-start-ok", "1-low" to "step-1-start-low", "1-below" to "step-1-start-below",
        "1-checking" to "step-1-start-checking",
        "2-range" to "step-2-range-full", "2-range-cut" to "step-2-range-set", "2-range-busy" to "step-2-range-busy",
        "3-players-none" to "step-3-players-none", "3-players-and-settings" to "step-3-players-singles",
        "3-players-doubles" to "step-3-players-doubles",
        "4-detection" to "step-4-detection-running", "4-starting" to "step-4-detection-starting", "4-late" to "step-4-detection-late",
        "5-result" to "step-5-result-finished", "5-result-mismatch" to "step-5-result-mismatch", "5-failed" to "step-5-result-failed",
        "5-stopped" to "step-5-result-stopped", "5-no-points" to "step-5-result-none",
    )

    /** The tab of the mockup in its 1280x800 PNG: right of the sidebar, under the title bar. */
    private val MOCK_TAB = java.awt.Rectangle(78, 76, 1202, 724)

    /**
     * The logical work areas of the check (the user, 2026-12-17): 1280x720 less the taskbar (also 1920x1080 at 150 % and
     * 1600x900 at 125 %), 1366x768 less the taskbar, and 1920x1080 at 125 %. The smaller logical sizes (1024x560,
     * 1093x614) are no targets.
     */
    val AREAS = listOf(1280 to 700, 1366 to 728, 1536 to 824)

    /** The time limit of one run of the tool: after it, the JVM stops (the Swing threads keep it alive). */
    private const val LIMIT_MS = 10 * 60_000L

    @JvmStatic
    fun main(args: Array<String>) {
        // A fault or a page that does not end must not keep Maven waiting: the tool always stops the JVM
        Thread({
            Thread.sleep(LIMIT_MS)
            System.err.println("TIME LIMIT: the tool stops after ${LIMIT_MS / 60_000} min")
            Runtime.getRuntime().halt(3)
        }, "snapshot-time-limit").apply { isDaemon = true }.start()
        try {
            run(args)
        } catch (e: Throwable) {
            System.err.println("THE TOOL FAILED")
            e.printStackTrace()
            Runtime.getRuntime().halt(2)
        }
    }

    private fun run(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        // The old form "<out> 1440 780" still works.
        val areas = when {
            args.size == 3 && args[1].all(Char::isDigit) -> listOf(args[1].toInt() to args[2].toInt())
            args.size > 1 -> args.drop(1).map { a -> a.split('x').let { it[0].toInt() to it[1].toInt() } }
            else -> AREAS
        }
        val languages = System.getProperty("wizard.languages")?.split(",")?.map(String::trim) ?: listOf("en")
        val problems = languages.sumOf { code ->
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            // The look of the app (FlatLaf, the theme and the fonts of the language), so that the combo boxes and the
            // scroll bars look as in the app
            SwingUtilities.invokeAndWait { org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT) }
            println("language $code")
            areas.sumOf { (w, h) -> check(out, w, h, code) }
        }
        println(if (problems == 0) "ALL PAGES FIT" else "$problems FIT PROBLEMS")
        System.exit(if (problems == 0) 0 else 1)
    }

    /** The clip times before and after the rally: 2000,1500 (the mockups), or -Dwizard.pads=500,0 (S3, 2026-12-23: the
     * defaults of a new user, where the 0.5 s part is narrower than its time). */
    private fun pads(): Pair<Int, Int> = (System.getProperty("wizard.pads") ?: "2000,1500").split(",").let { it[0].trim().toInt() to it[1].trim().toInt() }

    /** The height of the title bar of the main window: the tab gets the work area less this (a maximized window). */
    private const val TITLE_BAR = 30

    /** The points of the review page: a match of 40 points, 2 of them reviewed. */
    private class ReviewHost : ReviewPoints {
        private var list = (0 until 40).map { i ->
            PointV1(id = "p$i", startMs = 20_000 + i * 45_000, endMs = 32_000 + i * 45_000,
                auto = org.litvin.points.AutoMarkV1(org.litvin.points.AutoKind.RALLY, null, i < 2))
        }
        override val players = ScorePlayers("Anna", "Bea")
        override fun points() = list
        override val matchRangeMs: LongRange? = null
        override fun winnerOf(pointId: String) = org.litvin.scoring.Outcome.NONE
        override fun setBounds(pointId: String, startMs: Long, endMs: Long) = true
        override fun deletePoint(pointId: String) {}
        override fun addPoint(startMs: Long, endMs: Long): String? = null
        override fun markChecked(pointIds: Collection<String>) {}
    }

    /**
     * S6 (the user, 2026-12-15): the main window at the work area [areaWidth] x [areaHeight] (maximized), with the
     * sidebar and the Detect tab. The sidebar shows the Detect button as the open tab; [detect] is that button.
     */
    private fun mainWindow(tab: DetectTab, areaWidth: Int, areaHeight: Int): Pair<JFrame, org.litvin.ui.UiStyles.SidebarButton> {
        val keys = listOf("nav.projects", "nav.detect", "nav.points", "nav.stats", "nav.adjust", "nav.thumbnail", "nav.export")
        val sidebar = JPanel().apply {
            org.litvin.ui.UiStyles.styleSidebarContainer(this)
            preferredSize = java.awt.Dimension(org.litvin.ui.UiStyles.sidebarWidth(keys.map { org.litvin.i18n.tr(it) }), 0)
        }
        val icons = listOf(
            org.litvin.ui.UiStyles.folderIcon(), org.litvin.ui.UiStyles.detectIcon(), org.litvin.ui.UiStyles.pointsIcon(),
            org.litvin.ui.UiStyles.statsIcon(), org.litvin.ui.UiStyles.cropRotateIcon(), org.litvin.ui.UiStyles.thumbnailIcon(),
            org.litvin.ui.UiStyles.exportIcon(),
        )
        lateinit var detect: org.litvin.ui.UiStyles.SidebarButton
        val others = ArrayList<org.litvin.ui.UiStyles.SidebarButton>()
        keys.zip(icons).forEach { (key, icon) ->
            val button = org.litvin.ui.UiStyles.sidebarButton(org.litvin.i18n.tr(key), icon) {}.apply {
                alignmentX = 0f
                maximumSize = java.awt.Dimension(Int.MAX_VALUE, maxOf(64, preferredSize.height))
                active = key == "nav.detect"
            }
            if (key == "nav.detect") detect = button else others += button
            if (sidebar.componentCount > 0) sidebar.add(javax.swing.Box.createRigidArea(java.awt.Dimension(0, 6)))
            sidebar.add(button)
        }
        val frame = JFrame()
        frame.contentPane = JPanel(java.awt.BorderLayout()).apply {
            if (compare == null) add(sidebar, java.awt.BorderLayout.WEST)
            add(tab, java.awt.BorderLayout.CENTER)
        }
        frame.addNotify()
        frame.setBounds(0, 0, areaWidth, areaHeight - TITLE_BAR)
        // The run lock of the app (the user, 2026-12-17): the other buttons are locked while a detection runs
        val lock = org.litvin.app.RunLock("detect") { others }
        tab.onRun = { part, text ->
            detect.progress = part
            detect.toolTipText = text
            lock.set(part != null)
        }
        return frame to detect
    }

    /**
     * A failed or stopped run (no [message]) of the 5 steps of the mockup: a work folder with the run [log] and the
     * stage [times]. The wizard shows the end step on the next event.
     */
    private fun failedRun(root: File, project: File, video: File, engine: Engine, wizard: RoughWizard, log: String, times: String?, message: String?) {
        val work = File(root, VideoIdentity.workName(project, video)).apply { mkdirs() }
        File(work, "run.log").writeText(log)
        times?.let { File(work, "stage_times.json").writeText(it) }
        engine.serve = true
        engine.feed.begin(DetectState.Running(project, videoSeconds = 600.0, ballPass = false, weights = engine.stageWeights))
        wizard.show(RoughWizard.Step.PROGRESS)
        engine.feed.failed(project, message, File(work, "run.log"))
    }

    /**
     * The clips picture of the Result step gets the frames and the tags of the mockup (img/strip-02, -08 and -05 of
     * the folder in -Dwizard.clipImages). With no folder, the picture keeps its drawn courts.
     */
    private fun clipFrames(tab: java.awt.Container) {
        val folder = System.getProperty("wizard.clipImages")?.let(::File)?.takeIf { it.isDirectory } ?: return
        val art = tab.descendants().filterIsInstance<ClipsArt>().firstOrNull() ?: return
        art.tags = listOf("0:09", "0:17", "0:12")
        listOf("strip-02", "strip-08", "strip-05").forEachIndexed { i, name ->
            art.setFrame(i, javax.imageio.ImageIO.read(File(folder, "$name.jpg")))
        }
    }

    /** The live load strip of [tab] gets 36 samples near [cpu], with [ramGb] of 15.7 GB used (the load of the mockup). */
    private fun loadSamples(tab: java.awt.Container, cpu: Double, ramGb: Double) {
        val strip = tab.descendants().filterIsInstance<LoadStrip>().firstOrNull() ?: return
        repeat(36) { i ->
            val v = (cpu + kotlin.math.sin(i / 3.0) * 0.10).coerceIn(0.04, 0.96)
            strip.add(org.litvin.autodetect.LoadSample(v, (ramGb * 1024).toLong(), (15.7 * 1024).toLong(), null))
        }
    }

    /** Shows each page in the main window of the work area [areaWidth] x [areaHeight]. Returns the count of problems. */
    private fun check(out: File, areaWidth: Int, areaHeight: Int, code: String = "en"): Int {
        val root = File(out, "work-${System.nanoTime()}").apply { mkdirs() }
        val project = File(root, "project").apply { mkdirs() }
        val video = File(root, "match.mp4").apply { writeBytes(ByteArray(4096) { (it % 251).toByte() }) }
        val engine = Engine()
        val host = Host(project, video)
        var problems = 0
        lateinit var tab: DetectTab
        lateinit var wizard: RoughWizard
        lateinit var frame: JFrame
        var tag = ""
        fun page(name: String, pageScroll: Boolean = true) {
            frame.validate()
            lay(frame.contentPane)
            // The check takes the tab only: the sidebar of this tool is a picture of the sidebar of the app
            val found = WizardFit.fitProblems(tab) + WizardFit.htmlCuts(tab) + WizardFit.fractionalCuts(tab) + narrowTexts(tab) + scrollProblems(tab, pageScroll) + focusProblems(tab)
            problems += found.size
            val density = tab.descendants().filterIsInstance<FocusCard>().joinToString(",") { it.density.name }
            println("$name [$density]: ${if (pageScroll) scrollState(tab) else "the review (its list scrolls)"}; ${if (found.isEmpty()) "all fits" else found.joinToString("; ")}")
            if (compare != null) {
                // The compare mode: the tab at exactly the size of the tab of the mockup, painted at scale 1. The step 1
                // picture shows the time of the mockup renders (3 s), and 4 more frames for the animation check.
                tab.setBounds(0, 0, areaWidth, areaHeight - TITLE_BAR)
                lay(tab)
                // The heights of the card at FULL density, to compare them with the mockup (.b-hero, .b-main, .b-foot)
                tab.descendants().filterIsInstance<FocusCard>().filter { it.isShowingInTree() }.forEach { card ->
                    val shown = card.density
                    card.fit(card.width, Int.MAX_VALUE)
                    val w = card.width - 2
                    val hero = card.hero?.let { org.litvin.ui.commons.heightAtWidth(it, w) } ?: 0
                    val foot = card.foot?.let { org.litvin.ui.commons.heightAtWidth(it, w) } ?: 0
                    val all = card.heightForWidth(card.width)
                    println("  card at FULL: hero $hero, main ${all - 2 - hero - foot}, foot $foot, card $all; card top ${SwingUtilities.convertPoint(card, 0, 0, tab).y} in a tab of ${tab.height} px; shown $shown")
                    lay(tab)
                }
                // Step 2: the room of the list "How to set the range" under the trim controls
                tab.descendants().firstOrNull { it.name == "detect-range-how" }?.let { how ->
                    val side = how.parent
                    val controls = side.components.first { it !== how }
                    println("  range side ${side.width}x${side.height}: controls need ${controls.preferredSize.height}, list needs ${org.litvin.ui.commons.heightAtWidth(how, side.width)}, list shown ${how.isVisible}, last line shown ${tab.descendants().firstOrNull { it.name == "detect-range-how-drag" }?.isVisible}")
                }
                fun paintTab(file: File) {
                    val image = BufferedImage(tab.width, tab.height, BufferedImage.TYPE_INT_RGB)
                    val g = image.createGraphics()
                    tab.printAll(g)
                    g.dispose()
                    ImageIO.write(image, "png", file)
                }
                val arts = tab.descendants().filterIsInstance<LaptopArt>()
                if (name == "1-notice") {
                    for (ms in listOf(0L, 1000L, 2000L, 3000L)) {
                        arts.forEach { it.frozenMs = ms }
                        val file = File(out, "detect-tab-$tag-1-anim-$ms.png")
                        paintTab(file)
                        sideBySide(File(compare, "step-1-start-anim-$ms.png"), file, File(out, "side-1-anim-$ms.png"))
                    }
                }
                arts.forEach { it.frozenMs = 3000L }
                paintTab(File(out, "detect-tab-$tag-$name.png"))
            } else {
                snapshot(frame, File(out, "detect-tab-$tag-$name.png"))
            }
            compare?.let { dir -> MOCK_OF[name]?.let { sideBySide(File(dir, "$it.png"), File(out, "detect-tab-$tag-$name.png"), File(out, "side-$name.png")) } }
        }
        fun makeTab(tabHost: DetectHost, check: ComputerCheckPanel? = null) = DetectTab(
            engine,
            {
                // The real computer check of the release view (A197): it reads this computer on a thread of its own.
                // [check]: a check with fixed facts (option B: the states of step 1).
                RoughWizard(
                    engine, tabHost, root,
                    workDir = { dir, v -> File(root, VideoIdentity.workName(dir, v)) },
                    loadSettings = { pads().let { (b, a) -> DetectSettings(padBeforeMs = b, padAfterMs = a) } },  // the clip times of the mockups
                    saveSettings = {},
                    computerCheckPart = if (check != null) { _, _ -> ComputerCheckAdapter(check) } else { r, s ->
                        ComputerCheckAdapter(ComputerCheckPanel(r, s, roughOnly = true))
                    },
                    confirmErase = { true },
                )
            },
            openReview = {},
        )
        SwingUtilities.invokeAndWait {
            tab = makeTab(host)
            frame = mainWindow(tab, areaWidth, areaHeight).first
            tab.activated()
            wizard = tab.wizard!!
            val scale = frame.graphicsConfiguration.defaultTransform.scaleX
            tag = "${areaWidth}x$areaHeight-${(scale * 100).toInt()}" + if (code == "en") "" else "-$code"
            println("display scale $scale, window content ${frame.contentPane.width}x${frame.contentPane.height}, tab ${tab.width}x${tab.height}")
        }
        // The probe starts short commands (nvidia-smi, reg, PowerShell) with time limits of 4 and 8 s.
        Thread.sleep(PROBE_WAIT_MS)
        SwingUtilities.invokeAndWait {
            page("1-notice")
            host.busy = true
            wizard.show(RoughWizard.Step.RANGE)
            page("2-range-busy")
            host.busy = false
            wizard.show(RoughWizard.Step.NOTICE)
            wizard.show(RoughWizard.Step.RANGE)
            page("2-range")
            engine.deep = true
            frame.contentPane.find("detect-next")?.let { (it as JButton).doClick() }
            page("3-players-none")
            frame.contentPane.find("detect-format-1")?.let { (it as JButton).doClick() }   // doubles: the team texts
            page("3-players-doubles")
            frame.contentPane.find("detect-options-head")?.let { (it as JButton).doClick() }   // "More options" open, doubles
            page("3-players-doubles-options-open")
            frame.contentPane.find("detect-options-head")?.let { (it as JButton).doClick() }
            frame.contentPane.find("detect-format-0")?.let { (it as JButton).doClick() }   // the user picks singles or doubles
            page("3-players-and-settings")                            // the players and the settings are one step (2026-12-15)
            // The user (2026-12-22): the clip times are in "More options", closed by default; the open block
            frame.contentPane.find("detect-options-head")?.let { (it as JButton).doClick() }
            page("3-players-options-open")
            // B-85: a computer with no usable GPU: no GPU row, "Runs on" names the processor and the reason
            (frame.contentPane.find("detect-options") as? OptionsGroup)?.let { options ->
                options.gpuView = GpuView.None
                page("3-players-options-open-nogpu")
                frame.contentPane.find("detect-options-head")?.let { (it as JButton).doClick() }
                page("3-players-options-closed-nogpu")
                frame.contentPane.find("detect-options-head")?.let { (it as JButton).doClick() }
                options.gpuView = GpuView.Gpu("NVIDIA GeForce RTX 3060")
            }
            frame.contentPane.find("detect-options-head")?.let { (it as JButton).doClick() }
            // The user (2026-12-17): an export runs or waits, so Start waits, with the note and "Open Export"
            tab.exportsBusy = true
            page("3-players-export-busy")
            tab.exportsBusy = false
            engine.deep = false
            // The running state of the mockup: 5 steps (with the serve step), the 3rd one at 34 %. The 2.0.0 What's new
            // image: a 50 min video at the speed of the weights. The feed clock replays the lines: the run started 270 s
            // ago (31 s to start, then 43 s for the video and the sound), so the page shows 25 %, about 4 min of run time
            // and about 12 min left (DetectProgress measures the speed from the start of the current step).
            engine.serve = true
            val now = System.currentTimeMillis()
            var clock = now - 270_000
            engine.feed.nowMs = { clock }
            engine.feed.begin(DetectState.Running(project, videoSeconds = 3000.0, ballPass = false, weights = engine.stageWeights,
                startedAtMs = clock))
            clock += 31_000
            engine.feed.line("@stage media start")
            clock += 20_000
            engine.feed.line("@stage media done")
            engine.feed.line("@stage audio start")
            clock += 23_000
            engine.feed.line("@stage audio done")
            engine.feed.line("@stage image start")
            clock = now
            engine.feed.line("@progress image 0.340")
            engine.feed.nowMs = System::currentTimeMillis
        }
        // The tab gives the progress to the sidebar button after the events of the runner
        SwingUtilities.invokeAndWait {
            wizard.show(RoughWizard.Step.PROGRESS)
            // The mockup: the 4th tip, and the load of the running state (CPU about 53 %, 12.9 of 15.7 GB)
            wizard.filmingTips.index = 3
            loadSamples(tab, 0.53, 12.9)
            page("4-detection")
            // Each tip: the card has the same size for all tips, so the page and the foot do not move (2026-12-17)
            FilmingTip.entries.indices.filter { it != 3 }.forEach { i ->
                wizard.filmingTips.index = i
                page("4-detection-tip-${i + 1}")
            }
            engine.feed.begin(DetectState.Running(project, videoSeconds = 600.0, ballPass = false, weights = engine.stageWeights,
                startedAtMs = System.currentTimeMillis() - 4_000))
            engine.feed.line("@stage media start")
            engine.feed.line("@progress media 0.030")
        }
        SwingUtilities.invokeAndWait {
            wizard.filmingTips.index = 0
            loadSamples(tab, 0.08, 12.8)
            page("4-starting")
            engine.feed.begin(DetectState.Running(project, videoSeconds = 600.0, ballPass = false, weights = engine.stageWeights,
                startedAtMs = System.currentTimeMillis() - 300_000))
            for (stage in listOf("media", "audio", "image", "court", "ball", "flights", "pose", "rallies", "winners")) {
                engine.feed.line("@stage $stage start")
                engine.feed.line("@stage $stage done")
            }
            engine.feed.line("@stage serve start")
            engine.feed.line("@progress serve 0.700")
        }
        SwingUtilities.invokeAndWait {
            wizard.filmingTips.index = 1
            loadSamples(tab, 0.61, 13.4)
            page("4-late")
            engine.feed.idle()                                        // the run is done: the buttons of the next pages are on
            // The Result step with the data of the mockup: 38 points, singles confirmed, 7 min
            wizard.resultCount = 38
            wizard.resultRunSeconds = 420
            wizard.resultFormat = org.litvin.autodetect.ResultFormat("singles", "singles", 0.9, 40)
            wizard.show(RoughWizard.Step.RESULT)
            clipFrames(tab)
            page("5-result")
            // The longest Result page: the found format and the mismatch warning (singles chosen, the video looks like doubles)
            wizard.resultFormat = org.litvin.autodetect.ResultFormat("singles", "doubles", 0.8, 40)
            wizard.show(RoughWizard.Step.RESULT)
            clipFrames(tab)
            page("5-result-mismatch")
            // Option B (the user, 2026-12-16): the warnings of the run on the Result card, with the mismatch (the highest page)
            // S5 (the manager, 2026-12-18): the few-courts warning, the longest serve warning. It does not come with the
            // no-serve-models warning (with no serve models the serve step does not run).
            wizard.resultWarnings = listOf(OnnxRoughRunner.NO_SOUND_WARNING + " part-2.mp4", "${OnnxRoughRunner.FEW_COURTS_WARNING} 5 of 49")
            wizard.show(RoughWizard.Step.RESULT)
            clipFrames(tab)
            page("5-result-warnings")
            wizard.resultWarnings = emptyList()
            wizard.resultFormat = null
            wizard.resultRunSeconds = null
            // The failed run of the mockup: "Reading the video" done, "Sound analysis" failed, with the error and the log
            failedRun(root, project, video, engine, wizard, "@stage media start\n@stage media done\n@stage audio start\n" +
                "@error The match range 12.433 s to 20.542 s is shorter than 10 s (the video has 806 s).\n", null,
                "The match range 12.433 s to 20.542 s is shorter than 10 s (the video has 806 s).")
        }
        SwingUtilities.invokeAndWait {
            page("5-failed")
            // B-87: an error with "Try again" and "Send a report", and then with the exports that the start waits for
            failedRun(root, project, video, engine, wizard, "@stage media start\n@stage media done\n@stage audio start\n@stage audio done\n" +
                "@stage image start\n@error bad-video match.mp4\n", "{ \"media\": 40.0, \"audio\": 25.0 }", "bad-video match.mp4")
        }
        SwingUtilities.invokeAndWait {
            page("5-failed-again")
            wizard.exportsBusy = true
            page("5-failed-exports")
            wizard.exportsBusy = false
            PoorDetectionAsk.sent(engine.state)
            page("5-failed-thanks")
            File(root, VideoIdentity.workName(project, video)).deleteRecursively()
            engine.serve = false
            // The import with no new point (the mockup: each of the 38 rallies has a clip already); the project has points
            host.auto = (0 until 38).map { i ->
                PointV1(id = "p$i", startMs = 20_000 + i * 45_000, endMs = 32_000 + i * 45_000,
                    auto = org.litvin.points.AutoMarkV1(org.litvin.points.AutoKind.RALLY, null, false))
            }
            wizard.onPointsTab = {}
            wizard.showNoPoints(ImportPlan(emptyList(), emptyMap(), emptyMap(), (0 until 38).map {
                org.litvin.autodetect.ImportRow(it, skipped = org.litvin.autodetect.SkipReason.OVERLAP)
            }))
            page("5-no-points")
            wizard.onPointsTab = null
            host.auto = emptyList()
            // Step 0 (option B): the earlier run in each state
            fun run(finished: Boolean, imported: Boolean, again: Boolean = false) = EarlierRun(
                work = null, result = if (finished) File(root, "result.json") else null, finished = finished, error = null,
                // The data of the mockup: stopped in "Rally detection" after 4 min, and that step runs again
                openStage = if (finished) null else org.litvin.autodetect.DetectStage.RALLIES,
                doneStages = if (finished) org.litvin.autodetect.DetectStage.ROUGH else listOf(org.litvin.autodetect.DetectStage.MEDIA, org.litvin.autodetect.DetectStage.AUDIO, org.litvin.autodetect.DetectStage.IMAGE),
                runSeconds = if (finished) 420 else 240, rallies = if (finished) 38 else null, partial = false, imported = imported, rangeMs = null,
                runAgain = if (again) listOf(org.litvin.autodetect.DetectStage.RALLIES to org.litvin.autodetect.PlanStage("rallies", org.litvin.autodetect.DetectStage.RALLIES, org.litvin.autodetect.PlanState.RERUN, org.litvin.autodetect.PlanStage.Reason.RANGE)) else emptyList(),
            )
            wizard.showEarlier(run(finished = false, imported = false, again = true))
            page("0-stopped")
            // The runner with the pose models: the 5 steps of the mockup
            engine.serve = true
            wizard.showEarlier(run(finished = false, imported = false, again = true))
            page("0-stopped-serve")
            engine.serve = false
            wizard.showEarlier(run(finished = true, imported = false))
            page("0-unused")
            host.auto = (0 until 38).map { i ->
                PointV1(id = "p$i", startMs = 20_000 + i * 45_000, endMs = 32_000 + i * 45_000,
                    auto = org.litvin.points.AutoMarkV1(org.litvin.points.AutoKind.RALLY, null, false))
            }
            wizard.showEarlier(run(finished = true, imported = true))
            page("0-fresh")
            host.auto = host.auto.mapIndexed { i, p -> p.copy(auto = p.auto?.copy(checked = i < 12)) }
            wizard.showEarlier(run(finished = true, imported = true))
            page("0-open")
            host.auto = host.auto.map { it.copy(auto = it.auto?.copy(checked = true)) }
            wizard.onPointsTab = {}
            wizard.showEarlier(run(finished = true, imported = true))
            page("0-reviewed")
            host.auto = emptyList()
            // The review in the tab (S6): the step row, the video and the list side by side
            val review = RoughReview(org.litvin.ui.flow.fakes.FakeMediaPlayer(org.litvin.media.MediaScreen.REPLAY_EDITOR), video, org.litvin.adjustments.AdjustmentsV1(), ReviewHost(), null) {
                tab.reviewClosed()
            }
            wizard.show(RoughWizard.Step.RESULT)
            tab.showReview(review)
            page("6-review", pageScroll = false)
            review.close()
            tab.close()
            frame.dispose()
            // The range page with the yellow banner: a second tab, because a wizard keeps its range page
            tab = makeTab(Host(project, video, cutRange = true))
            frame = mainWindow(tab, areaWidth, areaHeight).first
            tab.activated()
            tab.wizard!!.show(RoughWizard.Step.RANGE)
            page("2-range-cut")
            tab.close()
            frame.dispose()
            // The range step with a range that is too short (the user, 2026-12-16): the reason above the video, no Next
            tab = makeTab(Host(project, video, shortRange = true))
            frame = mainWindow(tab, areaWidth, areaHeight).first
            tab.activated()
            wizard = tab.wizard!!
            wizard.show(RoughWizard.Step.RANGE)
            page("2-range-short")
            // The failed run of that range: only "Change settings and start over"
            val work = File(root, VideoIdentity.workName(project, video)).apply { mkdirs() }
            File(work, "run.log").writeText("@stage media skip\n@error The match range 12.433 s to 20.542 s is shorter than 10 s (the video has 806 s).\n")
            File(work, "settings.json").writeText("{ \"range\" : [ 12.433, 20.542 ] }")
            engine.feed.begin(DetectState.Running(project, videoSeconds = 8.0, ballPass = false, weights = OnnxRoughRunner.STAGE_SECONDS))
            wizard.show(RoughWizard.Step.PROGRESS)
            engine.feed.failed(project, "The match range 12.433 s to 20.542 s is shorter than 10 s (the video has 806 s).", File(work, "run.log"))
        }
        // The wizard shows the failure on the next event
        SwingUtilities.invokeAndWait {
            page("5-failed-short")
            tab.close()
            frame.dispose()
            File(root, VideoIdentity.workName(project, video)).deleteRecursively()
            // Option B: step 1 while the check runs, below the minimum, and with low free memory
            val check = ComputerCheckPanel(root, 600.0, probeNow = false, roughOnly = true)
            tab = makeTab(host, check)
            frame = mainWindow(tab, areaWidth, areaHeight).first
            tab.activated()
            wizard = tab.wizard!!
            wizard.show(RoughWizard.Step.NOTICE)
            page("1-checking")
            val pc = org.litvin.autodetect.MachineFacts("Windows 11", 16_384, 6_000, 40_000, "C:\\work", null,
                org.litvin.autodetect.GpuKind.NONE, "11th Gen Intel(R) Core(TM) i7-11800H @ 2.30GHz", 16)
            check.show(pc.copy(freeDiskMb = 40))
            page("1-below")
            check.show(pc.copy(freeRamMb = 1_100))
            page("1-low")
            // The stopped run of the mockup: 2 steps done in 1 min, stopped in "Watching the players move"
            failedRun(root, project, video, engine, wizard, "@stage media start\n@stage media done\n@stage audio start\n@stage audio done\n" +
                "@stage image start\n", "{ \"media\": 40.0, \"audio\": 25.0 }", null)
        }
        SwingUtilities.invokeAndWait {
            page("5-stopped")
            File(root, VideoIdentity.workName(project, video)).deleteRecursively()
            engine.serve = false
            // A failed import (S5): the run is done, and the points could not go into the project (the host gives null)
            val result = File(project, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }.resolve("result-20261216-010203.json")
                .apply { writeText("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0}]}""") }
            engine.feed.begin(DetectState.Running(project, videoSeconds = 600.0, ballPass = false, weights = OnnxRoughRunner.STAGE_SECONDS))
            wizard.show(RoughWizard.Step.PROGRESS)
            engine.feed.finished(project, result)
        }
        SwingUtilities.invokeAndWait {
            page("5-import-failed")
            tab.close()
            frame.dispose()
        }
        root.deleteRecursively()
        return problems
    }

    /**
     * A199 (S2): the keyboard order of the page. Each shown, enabled button, combo box and text field of the wizard
     * page must take the focus (the Tab key reaches it). The review is out of this check: its controls use keys of
     * their own. The focus order itself follows the position on the page (LayoutFocusTraversalPolicy of Swing).
     * [WizardFit.KNOWN_NO_FOCUS] are the known items of the open item of step 2.
     */
    private fun focusProblems(root: Container): List<String> {
        if (root.descendants().any { it.javaClass.name.contains("RoughReview") }) return emptyList()
        // The arrow buttons of a scroll bar or a combo box are parts of that control, not controls of the page
        fun inControl(c: Component) = generateSequence(c.parent) { it.parent }.any { it is javax.swing.JScrollBar || it is javax.swing.JComboBox<*> }
        return root.descendants().filter { c ->
            c.isShowingInTree() && c.isEnabled && !inControl(c) &&
                (c is AbstractButton || c is javax.swing.JComboBox<*> || (c is javax.swing.text.JTextComponent && c.isEditable))
        }.filter { !it.isFocusable && it.name !in WizardFit.KNOWN_NO_FOCUS }.map { "${WizardFit.describe(it)} takes no keyboard focus" }
    }

    /** The shown labels and buttons with a plain text that is wider than the label (Swing would cut it with "..."). */
    private fun narrowTexts(root: Container): List<String> = root.descendants().filter { it.isShowingInTree() }.mapNotNull { c ->
        val text = (c as? JLabel)?.text ?: (c as? AbstractButton)?.text ?: return@mapNotNull null
        if (text.isBlank() || text.startsWith("<html", ignoreCase = true)) return@mapNotNull null
        val need = c.getFontMetrics(c.font).stringWidth(text) + ((c as? JLabel)?.insets?.let { it.left + it.right } ?: 0)
        if (c is JLabel && c.width < need) "\"$text\" needs $need px, has ${c.width} px" else null
    }

    /**
     * The problems of the page height: the page needs a vertical scroll, or a shown part (a button, a play control, a
     * text) is not fully in the view or in the window. The user (2026-12-15): all content of each page must fit, with no
     * scroll.
     */
    private fun scrollProblems(root: Container, pageScroll: Boolean = true): List<String> {
        val problems = mutableListOf<String>()
        val scroll = root.descendants().filterIsInstance<javax.swing.JScrollPane>().firstOrNull { it.isShowingInTree() }
        if (scroll != null && pageScroll) {
            val view = scroll.viewport.view
            val need = view?.let { org.litvin.ui.commons.heightAtWidth(it, scroll.viewport.width) } ?: 0
            if (need > scroll.viewport.height) problems += "the page needs a scroll ($need px in a view of ${scroll.viewport.height} px)"
        }
        // Each shown part with no shown parts in it (a button, a play control, a text, the video area): own controls such
        // as PlayButton are not Swing buttons, so the check takes all of them.
        val leaves = root.descendants().filter { c ->
            // The view of a list (the rows of the review) scrolls by design: it is not a part that the window cuts
            c.isShowingInTree() && c !is javax.swing.JScrollBar && c.parent !is javax.swing.JViewport &&
                (c !is Container || c.components.none { it.isShowingInTree() })
        }
        for (c in leaves) {
            // The part must be fully in the view of the scroll pane (when it is in one) and in the window.
            // Each scroll view around the part cuts it: the page view and an inner one, as in the trim side panel.
            val box = SwingUtilities.convertRectangle(c.parent, c.bounds, root)
            var area = java.awt.Rectangle(0, 0, root.width, root.height)
            var up: Container? = c.parent
            while (up != null && up !== root) {
                if (up is javax.swing.JViewport) area = area.intersection(SwingUtilities.convertRectangle(up.parent, up.bounds, root))
                up = up.parent
            }
            if (!area.contains(box)) problems += "${c.name ?: c.javaClass.simpleName} is cut (${box.y}..${box.y + box.height} in ${area.y}..${area.y + area.height})"
        }
        return problems
    }

    /** "fits" or "SCROLLS": the height that the page needs, and the height that the window gives it. */
    private fun scrollState(root: Container): String {
        val scroll = root.descendants().filterIsInstance<javax.swing.JScrollPane>().firstOrNull { it.isShowingInTree() } ?: return "no scroll pane"
        val view = scroll.viewport.view ?: return "no page"
        val need = org.litvin.ui.commons.heightAtWidth(view, scroll.viewport.width)
        val has = scroll.viewport.height
        return "${if (need > has) "SCROLLS" else "fits"} (page ${need} px, view ${has} px, window ${root.width}x${root.height})"
    }

    /**
     * True when this part and its parents up to the content pane are visible and it has a size. The walk stops at the
     * content pane: the window of this tool is never visible.
     */
    private fun Component.isShowingInTree(): Boolean {
        var c: Component? = this
        while (c != null && c !is javax.swing.JRootPane) {
            if (!c.isVisible) return false
            c = c.parent
        }
        return width > 0 && height > 0
    }

    private fun Component.descendants(): List<Component> =
        listOf(this) + if (this is Container) components.flatMap { it.descendants() } else emptyList()

    /** The mockup tab at the left, the app tab at the right, with an 8 px gap. */
    private fun sideBySide(mockFile: File, appFile: File, out: File) {
        if (!mockFile.isFile) return println("no mockup: $mockFile")
        val mock = ImageIO.read(mockFile).getSubimage(MOCK_TAB.x, MOCK_TAB.y, MOCK_TAB.width, MOCK_TAB.height)
        val app = ImageIO.read(appFile)
        val image = BufferedImage(mock.width + 8 + app.width, maxOf(mock.height, app.height), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = java.awt.Color.MAGENTA
        g.fillRect(mock.width, 0, 8, image.height)
        g.drawImage(mock, 0, 0, null)
        g.drawImage(app, mock.width + 8, 0, null)
        g.dispose()
        ImageIO.write(image, "png", out)
    }

    private fun Container.find(name: String): Component? = descendants().firstOrNull { it.name == name }

    private fun lay(c: Container) {
        c.doLayout()
        c.components.filterIsInstance<Container>().forEach(::lay)
    }

    /** Paints the window at the scale of the display, as the screen shows it. */
    private fun snapshot(frame: JFrame, file: File) {
        val pane = frame.contentPane
        val t = frame.graphicsConfiguration?.defaultTransform ?: AffineTransform()
        val image = BufferedImage(ceil(pane.width * t.scaleX).toInt().coerceAtLeast(1), ceil(pane.height * t.scaleY).toInt().coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.transform(AffineTransform.getScaleInstance(t.scaleX, t.scaleY))
        pane.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
    }
}
