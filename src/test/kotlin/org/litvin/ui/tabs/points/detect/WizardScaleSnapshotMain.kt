package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.TrimRange
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectFeed
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.VideoIdentity
import org.litvin.autodetect.rough.OnnxRoughRunner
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
 * A197 (S2, the manager 2026-12-13): the release wizard at the size that it has on the user's screen (80 % of the work
 * area 1536x912) at the display scale of this JVM. Start it once with -Dsun.java2d.uiScale=1.0 and once with 1.25.
 * No window shows on the screen. It paints each page at the scale of the display (as the screen does), and it lists
 * the texts that do not fit: [WizardFit.fitProblems], and each label or button narrower than its text.
 *
 * Usage: WizardScaleSnapshotMain <out folder> [work area width] [work area height]. The default work area is 1536x912
 * (Windows with the taskbar). The Mac 1440x900 with the Dock has 1440x780. Each page line also says if the page scrolls.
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
    }

    private class Host(override val projectDir: File, override val video: File) : DetectHost {
        override val videoSeconds: Double? = 600.0
        override val trimRangeMs: LongRange? = null
        override val advancedScoring = false
        override val players = ScorePlayers("Anna", "Bea")
        override fun autoPoints() = emptyList<PointV1>()
        override fun openReview() {}
        override fun openRangeVideo(): RangeVideo? = null
        override fun applyMatchRange(range: TrimRange, durationMs: Long) {}
        override fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>?): ImportPlan? = null
    }

    private const val PROBE_WAIT_MS = 14_000L

    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        val areaWidth = args.getOrNull(1)?.toInt() ?: 1536
        val areaHeight = args.getOrNull(2)?.toInt() ?: 912
        val root = File(out, "work-${System.nanoTime()}").apply { mkdirs() }
        val project = File(root, "project").apply { mkdirs() }
        val video = File(root, "match.mp4").apply { writeBytes(ByteArray(4096) { (it % 251).toByte() }) }
        val engine = Engine()
        val host = Host(project, video)
        var problems = 0
        lateinit var wizard: RoughWizard
        lateinit var frame: JFrame
        var tag = ""
        fun page(name: String) {
            frame.validate()
            lay(frame.contentPane)
            val found = WizardFit.fitProblems(frame.contentPane) + narrowTexts(frame.contentPane)
            problems += found.size
            println("$name: ${scrollState(frame.contentPane)}; ${if (found.isEmpty()) "all texts fit" else found.joinToString("; ")}")
            snapshot(frame, File(out, "wizard-$tag-$name.png"))
        }
        SwingUtilities.invokeAndWait {
            // The real computer check of the release view (A197): it reads this computer on a thread of its own.
            wizard = RoughWizard(
                JPanel(), engine, host, root,
                workDir = { dir, v -> File(root, VideoIdentity.workName(dir, v)) },
                loadSettings = { DetectSettings() },
                saveSettings = {},
                confirmErase = { true },
            )
            frame = wizard.build()
            frame.addNotify()
            // The size of RoughWizard.placeOnScreen in the work area
            val bounds = WizardLayout.window(java.awt.Rectangle(0, 0, areaWidth, areaHeight))
            frame.setBounds(0, 0, bounds.width, bounds.height)
            val scale = frame.graphicsConfiguration.defaultTransform.scaleX
            tag = "${areaWidth}x$areaHeight-${(scale * 100).toInt()}"
            println("display scale $scale, window ${frame.width}x${frame.height}")
        }
        // The probe starts short commands (nvidia-smi, reg, PowerShell) with time limits of 4 and 8 s.
        Thread.sleep(PROBE_WAIT_MS)
        SwingUtilities.invokeAndWait {
            page("notice")
            wizard.show(RoughWizard.Step.RANGE)
            frame.contentPane.find("detect-full")?.let { (it as JButton).doClick() }
            page("players")                                         // A197 item 21
            frame.contentPane.find("detect-format-1")?.let { (it as JButton).doClick() }   // doubles: the team texts
            page("players-doubles")
            frame.contentPane.find("detect-format-0")?.let { (it as JButton).doClick() }   // the user picks singles or doubles
            frame.contentPane.find("detect-next")?.let { (it as JButton).doClick() }
            page("check-and-start")
            engine.feed.begin(DetectState.Running(project, videoSeconds = 600.0, ballPass = false, weights = OnnxRoughRunner.STAGE_SECONDS))
            engine.feed.line("@stage image start")
            engine.feed.line("@progress image 0.310")
            wizard.show(RoughWizard.Step.PROGRESS)
            page("progress")
            wizard.resultCount = 23                                   // A197 item 13: the Result step
            wizard.show(RoughWizard.Step.RESULT)
            page("result")
            // The longest Result page: the found format and the mismatch warning in the guide column (singles chosen,
            // the video looks like doubles)
            wizard.resultFormat = org.litvin.autodetect.ResultFormat("singles", "doubles", 0.8, 40)
            wizard.show(RoughWizard.Step.RESULT)
            page("result-mismatch")
            wizard.resultFormat = null
            wizard.show(RoughWizard.Step.FAILED)
            page("failed")
            frame.dispose()
        }
        root.deleteRecursively()
        println(if (problems == 0) "ALL TEXTS FIT" else "$problems TEXT PROBLEMS")
        System.exit(0)
    }

    /** The shown labels and buttons with a plain text that is wider than the label (Swing would cut it with "..."). */
    private fun narrowTexts(root: Container): List<String> = root.descendants().filter { it.isShowingInTree() }.mapNotNull { c ->
        val text = (c as? JLabel)?.text ?: (c as? AbstractButton)?.text ?: return@mapNotNull null
        if (text.isBlank() || text.startsWith("<html", ignoreCase = true)) return@mapNotNull null
        val need = c.getFontMetrics(c.font).stringWidth(text) + ((c as? JLabel)?.insets?.let { it.left + it.right } ?: 0)
        if (c is JLabel && c.width < need) "\"$text\" needs $need px, has ${c.width} px" else null
    }

    /** "fits" or "SCROLLS": the height that the page needs, and the height that the window gives it. */
    private fun scrollState(root: Container): String {
        val scroll = root.descendants().filterIsInstance<javax.swing.JScrollPane>().firstOrNull() ?: return "no scroll pane"
        val view = scroll.viewport.view ?: return "no page"
        val need = org.litvin.ui.commons.heightAtWidth(view, scroll.viewport.width)
        val has = scroll.viewport.height
        return "${if (need > has) "SCROLLS" else "fits"} (page ${need} px, view ${has} px, window ${root.width}x${root.height})"
    }

    private fun Component.isShowingInTree(): Boolean {
        var c: Component? = this
        while (c != null) {
            if (!c.isVisible) return false
            c = c.parent
        }
        return width > 0 && height > 0
    }

    private fun Component.descendants(): List<Component> =
        listOf(this) + if (this is Container) components.flatMap { it.descendants() } else emptyList()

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
