package org.litvin.ui.tabs.points.detect

import org.litvin.ApplicationLayout
import org.litvin.adjustments.TrimRange
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.VideoIdentity
import org.litvin.autodetect.rough.OnnxRoughRunner
import org.litvin.points.EdlIO
import org.litvin.points.PointV1
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * A191 (S5, the integration run with S2): the release wizard [RoughWizard] with the real in-app runner
 * [OnnxRoughRunner] on a short lab clip. No window shows on the screen. It writes only into [out].
 *
 * Run 1: the start, the progress, and the stop in the image stage. (a) A new wizard shows the stopped run at step 0,
 * and "Continue" runs it to the end; the result goes into an empty project with the real [DetectImport.apply]. (b) A
 * new wizard after the import has no "Continue". (c) A run with a match range: the import and step 0 keep the range.
 * It prints the states, the times and "CHECK pass/FAIL" lines; snapshots of the steps go to `out/snap`.
 *
 * Usage: RoughWizardRunMain <video> <out folder> <model folder> [stop part, default 0.2]
 */
object RoughWizardRunMain {
    private fun log(text: String) = println("%8.1f s  %s".format((System.nanoTime() - T0) / 1e9, text))
    private val T0 = System.nanoTime()

    private class Host(override val projectDir: File, override val video: File, override val videoSeconds: Double?) : DetectHost {
        @Volatile var reviews = 0
        @Volatile var plan: ImportPlan? = null
        override var trimRangeMs: LongRange? = null
        override val advancedScoring = false
        override val players = ScorePlayers("A", "B")
        override fun autoPoints(): List<PointV1> = EdlIO.readForProjectDir(projectDir.absolutePath).points.filter { it.auto != null }
        override fun openReview() {
            reviews++
        }
        override fun openRangeVideo(): RangeVideo? = null
        override fun applyMatchRange(range: TrimRange, durationMs: Long) {}
        override fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>?): ImportPlan? =
            DetectImport.apply(projectDir, resultFile, settings, swapped, rangeMs, lookSwaps).also { plan = it }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val models = File(args[2])
        val stopAt = args.getOrNull(3)?.toDouble() ?: 0.2
        val snap = File(out, "snap").apply { mkdirs() }
        val project = File(out, "project").apply { mkdirs() }
        val workRoot = File(out, "work").apply { mkdirs() }
        val layout = ApplicationLayout.current()
        val engine = OnnxRoughRunner(models, workRoot, layout.ffmpegExecutable, layout.ffprobeExecutable)
        val host = Host(project, video, probeSeconds(layout.ffprobeExecutable, video))
        log("video ${video.name}, ${host.videoSeconds} s, threads ${Runtime.getRuntime().availableProcessors()}")
        val states = ArrayList<String>()
        engine.listen { s ->
            val line = when (s) {
                is DetectState.Running -> "running ${s.stage?.code} ${"%.2f".format(s.progress ?: -1.0)}"
                is DetectState.Finished -> "finished ${s.resultFile.name}"
                is DetectState.Failed -> "failed message=${s.message} log=${s.logFile?.name}"
                DetectState.Idle -> "idle"
            }
            synchronized(states) {
                if (states.lastOrNull() != line) {
                    states += line
                    log("state: $line")
                }
            }
        }
        var saved = DetectSettings()
        fun wizard(h: Host = host): Pair<RoughWizard, JFrame> {
            lateinit var w: RoughWizard
            lateinit var f: JFrame
            edt {
                w = RoughWizard(
                    JPanel(), engine, h, workRoot,
                    workDir = { dir, v -> File(workRoot, VideoIdentity.workName(dir, v)) },
                    loadSettings = { saved },
                    saveSettings = { saved = it },
                    computerCheckPart = null,
                    confirmErase = { true },
                )
                f = w.build()
                f.setSize(1200, 800)
            }
            return w to f
        }
        fun earlier(w: RoughWizard) = w.earlierRun?.let {
            "finished=${it.finished} imported=${it.imported} error=${it.error} open=${it.openStage} done=${it.doneStages} " +
                "seconds=${it.runSeconds} rallies=${it.rallies} range=${it.rangeMs}"
        }
        fun check(name: String, ok: Boolean) = log("CHECK ${if (ok) "pass" else "FAIL"}: $name")

        // ---- Run 1: start, progress, stop.
        val (w1, f1) = wizard()
        edt {
            log("wizard 1 at ${w1.step}")
            w1.show(RoughWizard.Step.RANGE)
            f1.button("detect-full").doClick()
            // The user (2026-12-14): the players step waits for singles or doubles (-Ddetect.format=doubles for doubles)
            f1.button("detect-format-${if (System.getProperty("detect.format") == "doubles") 1 else 0}").doClick()
            f1.button("detect-next").doClick()                      // A197 item 21: the players step
        }
        waitFor(10_000) { onEdt { w1.runSeconds != null } }
        val estimate = onEdt { w1.runSeconds }
        edt {
            log("estimate ${"%.0f".format(estimate)} s, text \"${text(f1, "detect-time-text")}\"")
            snapshot(f1, snap, "1-check-start")
            f1.button("detect-start").doClick()
            check("start goes to the detection step with Stop and Close", w1.step == RoughWizard.Step.PROGRESS && buttons(f1) == setOf("detect-stop", "detect-close"))
        }
        waitFor(3_600_000) { (engine.state as? DetectState.Running)?.let { it.stage?.code == "image" && (it.progress ?: 0.0) >= stopAt } == true }
        edt {
            snapshot(f1, snap, "2-progress")
            log("stop at image ${"%.2f".format((engine.state as? DetectState.Running)?.progress ?: -1.0)}; ffmpeg ${ffmpegCount()}")
            f1.button("detect-stop").doClick()
        }
        val stopClick = System.nanoTime()
        waitFor(60_000) { engine.state is DetectState.Failed }
        log("stopped after ${"%.1f".format((System.nanoTime() - stopClick) / 1e9)} s")
        val failed = engine.state as? DetectState.Failed
        check("the stop gives Failed with no message and the run.log", failed != null && failed.message == null && failed.logFile?.name == "run.log")
        waitFor(5_000) { onEdt { w1.step == RoughWizard.Step.FAILED } }
        Thread.sleep(500)
        edt {
            check("the wizard shows the end step with Try again and Close", w1.step == RoughWizard.Step.FAILED && buttons(f1) == setOf("detect-try-again", "detect-close"))
            snapshot(f1, snap, "3-stopped")
        }
        check("no ffmpeg stays after the stop", ffmpegCount() == 0)
        val work = File(workRoot, VideoIdentity.workName(project, video))
        log("work files ${work.listFiles()?.map { it.name }?.sorted()}; run.log:\n${File(work, "run.log").readLines().filter { !it.startsWith("@progress") }.joinToString("\n")}")
        edt { f1.dispose() }

        // ---- (a) A new wizard shows the stopped run at step 0; Continue runs it to the end.
        val (w2, f2) = wizard()
        edt {
            log("wizard 2 at ${w2.step}, earlier ${earlier(w2)}")
            val e = w2.earlierRun
            check("(a) step 0 shows the stopped run: not finished, no error, open image, done media and audio",
                w2.step == RoughWizard.Step.EARLIER && e != null && !e.finished && e.error == null &&
                    e.openStage?.code == "image" && e.doneStages.map { it.code } == listOf("media", "audio"))
            log("step 0 texts: ${labels(f2).filter { it.isNotBlank() }.take(20)}")
            snapshot(f2, snap, "4-earlier-stopped")
            f2.button("detect-continue").doClick()
            log("after Continue: ${w2.step}")
        }
        val start2 = System.nanoTime()
        waitFor(3_600_000) { host.plan != null || engine.state is DetectState.Failed }
        val real = (System.nanoTime() - start2) / 1e9
        waitFor(30_000) { host.reviews > 0 || onEdt { w2.step == RoughWizard.Step.NO_POINTS || w2.step == RoughWizard.Step.FAILED } }
        Thread.sleep(500)
        val points = host.autoPoints()
        log("run 2: real ${"%.0f".format(real)} s, estimate ${"%.0f".format(estimate)} s (estimate / real ${"%.2f".format((estimate ?: 0.0) / real)})")
        check("the end: the import adds the points, the wizard closes, the review opens",
            host.plan?.points?.isNotEmpty() == true && points.size == host.plan?.points?.size && !onEdt { f2.isDisplayable } && host.reviews == 1)
        log("points ${points.size}, first ${points.take(3).map { "${it.startMs}-${it.endMs}" }}; autodetect ${File(project, DetectImport.FOLDER).list()?.sorted()}")
        log("run.log:\n${File(work, "run.log").readLines().filter { !it.startsWith("@progress") }.joinToString("\n")}")
        log("stage_times.json ${File(work, "stage_times.json").takeIf { it.isFile }?.readText()}")
        if (onEdt { f2.isDisplayable }) edt { f2.dispose() }

        // ---- (b) A new wizard after the import: step 0 shows the finished run with no Continue.
        val (w3, f3) = wizard()
        edt {
            log("wizard 3 at ${w3.step}, earlier ${earlier(w3)}, buttons ${buttons(f3)}")
            check("(b) after the import step 0 has the finished run and no Continue",
                w3.earlierRun?.finished == true && w3.earlierRun?.imported == true && "detect-continue" !in buttons(f3) && "detect-use-result" !in buttons(f3))
            snapshot(f3, snap, "5-earlier-finished")
            f3.dispose()
        }

        // ---- (c) A run with a match range (no range video here, so the runner gets the range directly); the wizard
        // adds the result of the finished run, and step 0 keeps the range.
        val project2 = File(out, "project2").apply { mkdirs() }
        val host2 = Host(project2, video, host.videoSeconds)
        val range = 120_000L..420_000L
        val start3 = System.nanoTime()
        engine.reset()
        check("the runner starts the range run", engine.start(project2, VideoIdentity.workName(project2, video), video,
            DetectSettings(level = org.litvin.autodetect.DetectLevel.BASIC, mode = org.litvin.autodetect.DetectMode.ROUGH).normalized(),
            host2.videoSeconds, range))
        log("range estimate ${"%.0f".format(engine.estimateSeconds(video, range))} s")
        waitFor(3_600_000) { engine.state is DetectState.Finished || engine.state is DetectState.Failed }
        log("range run: ${engine.state} in ${"%.0f".format((System.nanoTime() - start3) / 1e9)} s")
        val (w4, f4) = wizard(host2)
        waitFor(10_000) { host2.plan != null }
        Thread.sleep(500)
        val pts2 = host2.autoPoints()
        val record = File(project2, DetectImport.FOLDER).listFiles { f -> f.name.startsWith("import-") }?.singleOrNull()?.readText()
        log("range import: points ${pts2.size}, first ${pts2.firstOrNull()?.startMs}, last ${pts2.lastOrNull()?.endMs}; record $record")
        check("(c) the range run imports only points in 120 s to 420 s",
            pts2.isNotEmpty() && pts2.all { it.startMs >= 115_000 && it.endMs <= 425_000 })
        if (onEdt { f4.isDisplayable }) edt { f4.dispose() }
        val (w5, f5) = wizard(host2)
        edt {
            log("wizard 5 at ${w5.step}, earlier ${earlier(w5)}")
            check("(c) step 0 keeps the range", w5.earlierRun?.rangeMs == range)
            f5.dispose()
        }
        log("states: ${synchronized(states) { states.size }}")
        log("DONE")
        System.exit(0)
    }

    private fun probeSeconds(ffprobe: String, video: File): Double? = runCatching {
        val p = ProcessBuilder(ffprobe, "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", video.absolutePath).start()
        p.inputStream.bufferedReader().readText().trim().toDouble().also { p.waitFor() }
    }.getOrNull()

    private fun ffmpegCount(): Int = ProcessHandle.allProcesses().filter { h ->
        h.info().command().map { it.endsWith("ffmpeg.exe", ignoreCase = true) || it.endsWith("ffmpeg", ignoreCase = true) }.orElse(false) &&
            h.parent().map { it.pid() == ProcessHandle.current().pid() }.orElse(false)
    }.count().toInt()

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
            Thread.sleep(200)
        }
    }

    private fun text(frame: JFrame, name: String): String = when (val c = frame.find(name)) {
        is org.litvin.ui.commons.WrapText -> c.text
        is javax.swing.JLabel -> c.text
        null -> "(no $name)"
        else -> c.javaClass.simpleName
    }

    private fun snapshot(frame: JFrame, folder: File, name: String) {
        val component = frame.contentPane
        frame.validate()
        val image = BufferedImage(component.width.coerceAtLeast(1), component.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        component.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }

    private fun JFrame.button(name: String) = find(name) as JButton

    private fun labels(c: Container): List<String> =
        c.components.flatMap { child -> listOfNotNull((child as? javax.swing.JLabel)?.text) + ((child as? Container)?.let(::labels) ?: emptyList()) }

    private fun buttons(frame: JFrame): Set<String> {
        val out = HashSet<String>()
        fun walk(c: Container): Unit = c.components.forEach { child ->
            if (child is JButton && child.isVisible && child.name?.startsWith("detect-") == true) out += child.name
            if (child is Container) walk(child)
        }
        walk(frame.contentPane)
        return out
    }

    private fun Container.find(name: String): Component? {
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }
}
