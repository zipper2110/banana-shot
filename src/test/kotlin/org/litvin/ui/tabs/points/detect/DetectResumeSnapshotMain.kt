package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectPlan
import org.litvin.autodetect.DetectReplay
import org.litvin.autodetect.DetectRunner
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.points.PointV1
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Container
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * A152: pictures of the progress step of the detection wizard at points in time of a replayed run (no window shows on
 * the screen). Arguments: the replay file ("<ms> <line>"), the plan file or "-", the video seconds, the output folder,
 * then the seconds of the pictures. Each picture is `<folder>/progress-<seconds>s-<plan|noplan>.png` at 1200 x 800.
 */
fun main(args: Array<String>) {
    val lines = DetectReplay.read(File(args[0]))
    val plan = args[1].takeIf { it != "-" }?.let { DetectPlan.parse(File(it).readLines()) }
    val video = args[2].toDouble()
    val out = File(args[3]).apply { mkdirs() }
    val root = Files.createTempDirectory("detect-snap").toFile()
    try {
        for (atS in args.drop(4).map { it.toDouble() }) {
            val project = File(root, "project").apply { mkdirs() }
            val runner = DetectRunner(DetectLab("python", "detect.py", File(root, "work").path), File(root, "appdata").apply { mkdirs() })
            // The wizard reads the clock: the state moves to now, so the picture shows the replay at atS
            val replay = DetectReplay.stateAt(lines, plan, video, atS)
            val shift = System.currentTimeMillis() - (atS * 1000).toLong()
            val state = replay.copy(
                projectDir = project,
                startedAtMs = replay.startedAtMs + shift,
                stageStartedAtMs = replay.stageStartedAtMs + shift,
                subStartedAtMs = replay.subStartedAtMs + shift,
                progressAtMs = replay.progressAtMs?.plus(shift),
            )
            DetectRunner::class.java.getDeclaredField("state").apply { isAccessible = true }.set(runner, state)
            val host = SnapHost(project, video)
            SwingUtilities.invokeAndWait {
                val wizard = DetectWizard(JPanel(), runner, host, null, null, null, null)
                val dialog = wizard.build()
                try {
                    dialog.minimumSize = java.awt.Dimension(0, 0)
                    dialog.setSize(1200 - DetectWizardFitTest.FRAME_WIDTH, 800 - DetectWizardFitTest.FRAME_HEIGHT)
                    dialog.validate()
                    (dialog.contentPane as JComponent).revalidate()
                    dialog.validate()
                    val name = "progress-${atS.toInt()}s-${if (plan == null) "noplan" else "plan"}.png"
                    write(dialog.contentPane as Container, File(out, name))
                    println("$name: ${DetectReplay.format(DetectReplay.run(lines, plan, video, everyS = atS).first { it.atS == atS })}")
                } finally {
                    dialog.dispose()
                }
            }
        }
    } finally {
        root.deleteRecursively()
    }
}

private fun write(content: Container, file: File) {
    val scale = content.graphicsConfiguration?.defaultTransform ?: AffineTransform()
    val image = BufferedImage(
        kotlin.math.ceil(content.width * scale.scaleX).toInt().coerceAtLeast(1),
        kotlin.math.ceil(content.height * scale.scaleY).toInt().coerceAtLeast(1),
        BufferedImage.TYPE_INT_RGB,
    )
    val g = image.createGraphics()
    g.transform(AffineTransform.getScaleInstance(scale.scaleX, scale.scaleY))
    content.printAll(g)
    g.dispose()
    ImageIO.write(image, "png", file)
}

private class SnapHost(override val projectDir: File?, override val videoSeconds: Double?) : DetectHost {
    override val video: File? = null
    override var trimRangeMs: LongRange? = null
    override val advancedScoring = false
    override val players = ScorePlayers("Anna", "Bea")
    override fun autoPoints() = emptyList<PointV1>()
    override fun openReview() {}
    override fun openRangeVideo(): RangeVideo? = null
    override fun applyMatchRange(range: org.litvin.adjustments.TrimRange, durationMs: Long) {}
    override fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>?): ImportPlan? = null
}
