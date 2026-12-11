package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectRunner
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.GpuKind
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.ImportRow
import org.litvin.autodetect.LoadSample
import org.litvin.autodetect.MachineFacts
import org.litvin.autodetect.SkipReason
import org.litvin.adjustments.TrimRange
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.FinalScoreV1
import org.litvin.scoring.SetResultV1
import org.litvin.ui.commons.UiKit
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JViewport
import javax.swing.SwingUtilities
import javax.swing.text.JTextComponent
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A153: each step of the detection wizard fits in the smallest wizard window (960 x 600, [DetectWizard.MIN_WIDTH] and
 * [DetectWizard.MIN_HEIGHT]) and in the app guide size 1200 x 800 (B-11 E4-T8). No text is cut, no control is outside
 * its parent or on another control, the step row labels do not touch, and the buttons are in view. The wizard texts
 * are catalog texts, so the test runs in each app language and in `qps`.
 *
 * The window frame of Windows takes [FRAME_WIDTH] x [FRAME_HEIGHT] of the window size, so the content gets the rest.
 * With the property `detect.snapshot` (a folder), the test writes a picture of each step, size and language to
 * `<folder>/a153/<language>/<size>/<step>.png`. No window shows on the screen.
 */
class DetectWizardFitTest {
    private class Host(override val projectDir: File?, override val video: File? = null) : DetectHost {
        var plan = ImportPlan(listOf(auto("a", 10_000)), emptyMap(), emptyMap(), listOf(ImportRow(0, pointId = "a")))
        var rangeVideo: RangeVideo? = null
        override val videoSeconds: Double? = 5_546.0
        override var trimRangeMs: LongRange? = null
        override val advancedScoring = false
        override val players = ScorePlayers("Anna", "Bea")
        override val playersScore: PlayersScore
            get() = PlayersScore(
                "Anna-Katharina", "Beatrix", Color(237, 223, 231), Color(79, 142, 202),
                FinalScoreV1(listOf(SetResultV1(6, 4), SetResultV1(6, 7, 5, 7), SetResultV1(3, 2))),
            )
        override fun autoPoints() = emptyList<PointV1>()
        override fun openReview() {}
        override fun openRangeVideo(): RangeVideo? = rangeVideo
        override fun applyMatchRange(range: TrimRange, durationMs: Long) {}
        override fun importResult(
            resultFile: File,
            settings: DetectSettings,
            swapped: Boolean,
            rangeMs: LongRange?,
            lookSwaps: List<Boolean>?,
        ): ImportPlan? = plan
    }

    private class Root(val root: File) {
        val project = File(root, "project").apply { mkdirs() }
        val workRoot = File(root, "work").apply { mkdirs() }
        val runner = DetectRunner(DetectLab("python", "detect.py", workRoot.path), File(root, "appdata").apply { mkdirs() })
        val video = File(root, "match.mp4").apply { writeBytes(ByteArray(4096) { (it % 251).toByte() }) }
        val work get() = File(workRoot, DetectRunner.workName(project, video))

        fun result(json: String): File =
            File(project, DetectImport.FOLDER).apply { mkdirs() }.resolve("result-20261209-010203.json").apply { writeText(json) }

        fun state(state: DetectState) {
            DetectRunner::class.java.getDeclaredField("state").apply { isAccessible = true }.set(runner, state)
        }

        fun publish(state: DetectState) {
            DetectRunner::class.java.getDeclaredMethod("publish", DetectState::class.java).apply { isAccessible = true }.invoke(runner, state)
        }
    }

    /** One wizard page of the check: its name and how the test gets the wizard to it. */
    private class Case(val name: String, val open: (Root) -> Pair<DetectWizard, JFrame>)

    private val weak = MachineFacts("Windows", 6_100, 1_200, 3 * 1024L, "C:/work", "Intel(R) UHD Graphics 620", GpuKind.OTHER, "Intel(R) Core(TM) i5-8250U CPU @ 1.60GHz")

    private fun build(root: Root, host: Host = Host(root.project, root.video), check: Boolean = false, load: LoadStrip? = null): Pair<DetectWizard, JFrame> {
        val checkPart = if (check) {
            { workRoot: File?, seconds: Double? ->
                ComputerCheckAdapter(ComputerCheckPanel(workRoot, seconds, probe = { weak }, probeNow = false).also { it.show(weak) })
            }
        } else {
            null
        }
        val videoCheck = VideoCheckFixtures.Waiting()
        val wizard = DetectWizard(
            JPanel(), root.runner, host, checkPart,
            { PlayersScoreStep.create(it, it.host, null) },
            load?.let { strip -> { strip } },
            videoCheckPart = { videoCheck },
        )
        return wizard to wizard.build()
    }

    private val cases = listOf(
        Case("0-earlier") { root ->
            val work = root.work.apply { mkdirs() }
            File(work, "run.log").writeText("@stage media start\n@stage media done 5\n@stage ball start\n@progress ball 0.5\n")
            File(work, "stage_times.json").writeText("""{"media": 5.0, "audio": 2.0, "court": 3600.0}""")
            build(root)
        },
        Case("1-notice") { root -> build(root) },
        Case("1-notice-check") { root -> build(root, check = true) },
        Case("2-range") { root ->
            val host = Host(root.project, root.video)
            host.rangeVideo = RangeVideo(FakeMediaPlayer(5_546_000L), root.video, 5_546_000L, TrimRange(554_000, 5_320_000))
            build(root, host).also { (wizard, _) -> wizard.show(DetectWizard.Step.RANGE) }
        },
        Case("3-players-score") { root -> build(root).also { (wizard, _) -> wizard.show(DetectWizard.Step.PLAYERS_SCORE) } },
        Case("4-settings") { root -> build(root).also { (wizard, _) -> wizard.show(DetectWizard.Step.SETTINGS) } },
        Case("4b-video-check") { root ->
            build(root).also { (wizard, _) ->
                wizard.show(DetectWizard.Step.VIDEO_CHECK)
                wizard.showCheckProgress(3, 12)
                wizard.filmingTips.index = FilmingTip.COURT.ordinal                     // the longest tip
            }
        },
        Case("4c-video-check-result") { root ->
            build(root).also { (wizard, _) ->
                wizard.show(DetectWizard.Step.VIDEO_CHECK)
                wizard.applyVideoCheck(org.litvin.autodetect.VideoCheckOutcome.Done(VideoCheckFixtures.poorMedium()))
            }
        },
        Case("5-progress-load") { root ->
            root.state(DetectState.Running(root.project, DetectStage.BALL, 0.4, System.currentTimeMillis() - 600_000, videoSeconds = 5_546.0))
            val strip = LoadStrip { null }
            repeat(30) { i -> strip.add(LoadSample(0.3 + 0.02 * i, 4_000L + 20 * i, 6_100, null)) }
            build(root, load = strip, check = true)
        },
        Case("6-identify") { root ->
            val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true}]}""")
            root.state(DetectState.Finished(root.project, file))
            build(root)
        },
        Case("no-points") { root ->
            val file = root.result("""{"videoSeconds": 600, "rallies": [{"start": 10.0, "end": 20.0, "p1Near": true}]}""")
            root.state(DetectState.Finished(root.project, file))
            val host = Host(root.project, root.video).apply {
                plan = ImportPlan(emptyList(), emptyMap(), emptyMap(), listOf(ImportRow(0, skipped = SkipReason.OVERLAP)))
            }
            build(root, host).also { (_, dialog) -> (dialog.find("detect-near-player-1") as JButton).doClick() }
        },
    )

    /** The wizard at the failed step: the failure comes while the wizard is open, as in a run. */
    private fun failed(root: Root, inside: (DetectWizard, JFrame) -> Unit) {
        val work = root.work.apply { mkdirs() }
        File(work, "run.log").writeText(
            "@stage media start\n@stage media done 5.7\n@stage court start\n@stage court done 72\n" +
                "@stage ball start\n@progress ball 0.300\n@error CUDA out of memory. Tried to allocate 2.00 GiB (GPU 0; 4.00 GiB total capacity)\n",
        )
        root.state(DetectState.Running(root.project, DetectStage.BALL, 0.3))
        lateinit var built: Pair<DetectWizard, JFrame>
        SwingUtilities.invokeAndWait { built = build(root) }
        root.publish(DetectState.Failed(root.project, "CUDA out of memory. Tried to allocate 2.00 GiB", File(work, "run.log")))
        SwingUtilities.invokeAndWait { }
        SwingUtilities.invokeAndWait {
            try {
                inside(built.first, built.second)
            } finally {
                built.second.dispose()
            }
        }
    }

    @Test
    fun `each wizard step fits at 960 x 600 and 1200 x 800 in each language`() {
        val problems = mutableListOf<String>()
        val snapshots = System.getProperty("detect.snapshot") != null || System.getenv("DETECT_SNAPSHOT") != null
        for ((code, messages) in languages()) {
            I18n.install(messages)
            try {
                // The small window is the hard case: each language. The guide size: English, or each language for the snapshots.
                for (size in if (code == "en" || snapshots) SIZES else SIZES.take(1)) {
                    for (case in cases) {
                        withRoot { root ->
                            SwingUtilities.invokeAndWait {
                                val (wizard, dialog) = case.open(root)
                                try {
                                    problems += check(wizard, dialog, size, code, case.name)
                                } finally {
                                    dialog.dispose()
                                }
                            }
                            SwingUtilities.invokeAndWait { }
                        }
                    }
                    withRoot { root -> failed(root) { wizard, dialog -> problems += check(wizard, dialog, size, code, "failed") } }
                }
            } finally {
                I18n.install(Messages.english())
            }
        }
        val open = problems.distinct().filterNot { problem -> KNOWN.any { it.matches(problem) } }
        assertTrue(open.isEmpty(), "${open.size} fit problems:\n" + open.joinToString("\n"))
    }

    /** Sets the window to [size], writes the snapshot, and gives the fit problems of the shown page. */
    private fun check(wizard: DetectWizard, dialog: JFrame, size: Pair<Int, Int>, language: String, name: String): List<String> {
        dialog.minimumSize = java.awt.Dimension(0, 0)
        dialog.setSize(size.first - FRAME_WIDTH, size.second - FRAME_HEIGHT)
        // A shown window lays out again after the wrapped texts know their width: two passes do the same here.
        dialog.validate()
        (dialog.contentPane as JComponent).revalidate()
        dialog.validate()
        val content = dialog.contentPane as Container
        snapshot(content, language, "${size.first}x${size.second}", name)
        val where = "$language ${size.first}x${size.second} $name"
        return (fitProblems(content) + stepRowProblems(wizard.steps) + buttonsOutOfView(content)).map { "$where: $it" }
    }

    private fun withRoot(block: (Root) -> Unit) {
        val dir = Files.createTempDirectory("detect-fit").toFile()
        try {
            block(Root(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun languages(): List<Pair<String, Messages>> =
        AppLanguage.entries.map { it.code to Messages.of(it) } + ("qps" to Messages.of(AppLanguage.ENGLISH, pseudo = true))

    private fun snapshot(content: Container, language: String, size: String, name: String) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        val dir = File(folder, "a153/$language/$size").apply { mkdirs() }
        val scale = content.graphicsConfiguration?.defaultTransform ?: java.awt.geom.AffineTransform()
        val image = BufferedImage(
            kotlin.math.ceil(content.width * scale.scaleX).toInt().coerceAtLeast(1),
            kotlin.math.ceil(content.height * scale.scaleY).toInt().coerceAtLeast(1),
            BufferedImage.TYPE_INT_RGB,
        )
        val g = image.createGraphics()
        g.transform(java.awt.geom.AffineTransform.getScaleInstance(scale.scaleX, scale.scaleY))
        content.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }

    internal companion object {
        /** The smallest wizard window and the app guide size. */
        val SIZES = listOf(DetectWizard.MIN_WIDTH to DetectWizard.MIN_HEIGHT, 1200 to 800)

        /** The window frame of Windows 11 at 100 %: the borders and the title bar. */
        const val FRAME_WIDTH = 16
        const val FRAME_HEIGHT = 39

        fun auto(id: String, startMs: Int) = PointV1(id = id, startMs = startMs, endMs = startMs + 5_000, auto = AutoMarkV1(AutoKind.RALLY, 80, false))

        /**
         * The fit problems in [root]: a label or a button narrower or lower than its text, a component outside its
         * parent (a scrolled view is not), and two shown sibling controls on each other. Hidden parts are not checked.
         */
        fun fitProblems(root: Container): List<String> {
            val out = mutableListOf<String>()
            fun walk(c: Container) {
                val shown = c.components.filter { it.isVisible && it.width > 0 && it.height > 0 }
                for (child in shown) {
                    val label = describe(child)
                    if (c !is JViewport) {
                        val inside = Rectangle(0, 0, c.width, c.height)
                        val r = child.bounds
                        if (r.x < -1 || r.y < -1 || r.x + r.width > inside.width + 1 || r.y + r.height > inside.height + 1) {
                            out += "$label is outside its parent ${describe(c)} ($r in ${c.width}x${c.height})"
                        }
                    }
                    when (child) {
                        is JLabel, is AbstractButton -> {
                            val text = if (child is JLabel) child.text else (child as AbstractButton).text
                            if (!text.isNullOrBlank() && !text.startsWith("<html", ignoreCase = true)) {
                                val pref = child.preferredSize
                                if (child.width < pref.width - 1) out += "$label cuts its text (${child.width} < ${pref.width} px)"
                                if (child.height < pref.height - 1) out += "$label cuts its text height (${child.height} < ${pref.height} px)"
                            }
                        }
                    }
                }
                if (c !is JViewport && c.layout != null) {
                    val controls = shown.filter { it is AbstractButton || it is JTextComponent || it is javax.swing.JComboBox<*> || it is JLabel }
                    for (i in controls.indices) for (j in i + 1 until controls.size) {
                        val a = controls[i]
                        val b = controls[j]
                        if (a.bounds.intersects(b.bounds)) out += "${describe(a)} is on ${describe(b)}"
                    }
                }
                for (child in shown) if (child is Container) walk(child)
            }
            walk(root)
            return out
        }

        /**
         * The open fit problems that the owners know (A153, sent to S2 on 2026-12-09). Remove a line when its fix is in.
         * Each pattern matches the text of one problem.
         */
        val KNOWN = listOf<Regex>(
        )

        /** The shown buttons of the window that are not in the scrolled page must be in the window. */
        fun buttonsOutOfView(content: Container): List<String> {
            val out = mutableListOf<String>()
            fun walk(c: Container) {
                for (child in c.components) {
                    // A scroll bar has arrow buttons of 0 px: they are not buttons of the window.
                    if (!child.isVisible || child is JViewport || child is javax.swing.JScrollBar) continue
                    if (child is JButton && child.width > 0 && child.height > 0) {
                        val r = SwingUtilities.convertRectangle(child.parent, child.bounds, content)
                        if (!Rectangle(0, 0, content.width, content.height).contains(r)) out += "${describe(child)} is out of the window ($r)"
                    }
                    if (child is Container) walk(child)
                }
            }
            walk(content)
            return out
        }

        /**
         * The step row labels touch when a line of a label is wider than its slot (a long label takes two lines), and
         * the second line is cut when the row did not get the height of two lines.
         */
        fun stepRowProblems(row: StepRow): List<String> {
            if (row.labels.isEmpty() || row.width <= 0) return emptyList()
            val slot = row.width / row.labels.size
            val metrics = row.getFontMetrics(UiKit.font(11.5f, UiKit.Weight.SEMIBOLD))
            val wide = row.labels.flatMap { label -> StepRow.lines(label, slot, metrics).filter { metrics.stringWidth(it) > slot - StepRow.LABEL_GAP } }
                .map { "the step row label line \"$it\" (${metrics.stringWidth(it)} px) is wider than its slot ($slot px)" }
            val twoLines = row.labels.any { StepRow.lines(it, slot, metrics).size > 1 }
            val cut = if (twoLines && row.height < StepRow.ROW_HEIGHT + StepRow.LINE_HEIGHT) listOf("the step row has two lines of labels, but only ${row.height} px") else emptyList()
            return wide + cut
        }

        fun describe(c: Component): String {
            val text = (c as? JLabel)?.text ?: (c as? AbstractButton)?.text
            return (c.name ?: c.javaClass.simpleName.ifBlank { c.javaClass.name.substringAfterLast('.') }) +
                (text?.takeIf { it.isNotBlank() }?.let { " \"${it.take(40)}\"" } ?: "")
        }
    }

    private fun Container.find(name: String): Component? {
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }
}
