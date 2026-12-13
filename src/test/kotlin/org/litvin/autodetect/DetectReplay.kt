package org.litvin.autodetect

import java.io.File
import java.util.Locale

/**
 * A152: a replay of the script lines of a run at their times, through [DetectFeed] and [DetectProgress], as the dialog
 * shows them. The user's rule (2026-12-10): the bars move as close to linear as possible from 0 to 100 %.
 */
internal object DetectReplay {
    /** The bars at [atS] seconds after the start. [leftS]: the estimate of the time left, or null. */
    data class Sample(val atS: Double, val step: Int, val stepPart: Double?, val totalPart: Double, val leftS: Long?)

    /** The bars each [everyS] s of the run of [lines] (ms after the start, line), with the plan [plan] and the length [videoSeconds]. */
    fun run(lines: List<Pair<Long, String>>, plan: DetectPlan?, videoSeconds: Double?, everyS: Double = 5.0): List<Sample> {
        var now = 0L
        val runner = DetectFeed().apply {
            nowMs = { now }
            begin(DetectState.Running(File("project"), startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = videoSeconds, plan = plan))
        }
        val end = lines.maxOf { it.first }
        val out = ArrayList<Sample>()
        var next = 0
        var t = 0.0
        while (t * 1000 <= end) {
            val ms = (t * 1000).toLong()
            while (next < lines.size && lines[next].first <= ms) {
                now = lines[next].first
                runner.line(lines[next].second)
                next++
            }
            now = ms
            val state = runner.state as DetectState.Running
            val p = DetectProgress.of(state, ms)
            out += Sample(t, p.step, p.stepPart, p.totalPart, p.leftSeconds)
            t += everyS
        }
        return out
    }

    /** The longest time in s in which the value of [part] did not grow by [eps] (from the first sample with a value). */
    /** The state of the runner at [atS] seconds of the replay of [lines] (the lines up to that time are fed). */
    fun stateAt(lines: List<Pair<Long, String>>, plan: DetectPlan?, videoSeconds: Double?, atS: Double): DetectState.Running {
        var now = 0L
        val runner = DetectFeed().apply {
            nowMs = { now }
            begin(DetectState.Running(File("project"), startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = videoSeconds, plan = plan))
        }
        for ((ms, line) in lines.takeWhile { it.first <= atS * 1000 }) {
            now = ms
            runner.line(line)
        }
        return runner.state as DetectState.Running
    }

    fun longestStand(samples: List<Sample>, eps: Double = 0.001, part: (Sample) -> Double?): Double {
        var longest = 0.0
        var since: Sample? = null
        var last: Double? = null
        var step = -1
        for (s in samples) {
            val v = part(s) ?: continue
            if (last == null || s.step != step || v > last + eps) {
                since = s
                last = v
                step = s.step
            } else {
                longest = maxOf(longest, s.atS - since!!.atS)
            }
        }
        return longest
    }

    /** The lines "<ms> <line>" of a file (a replay file), or run.log with run.times beside it. */
    fun read(file: File): List<Pair<Long, String>> {
        // The lab runner writes run.times beside run.log (A152): [TIMES_FILE] of the lab, here by its name.
        val times = File(file.parentFile, "run.times")
        if (file.name == "run.log" && times.isFile) {
            return times.readLines().filter { it.isNotBlank() }.map { it.trim().toLong() }.zip(file.readLines())
        }
        return file.readLines().filter { it.isNotBlank() }.map { line ->
            val i = line.indexOf(' ')
            line.substring(0, i).toLong() to line.substring(i + 1)
        }
    }

    fun format(s: Sample): String = String.format(
        Locale.ROOT, "%6.0f s  step %d  %5s  total %5.1f %%  left %s", s.atS, s.step,
        s.stepPart?.let { String.format(Locale.ROOT, "%.1f", it * 100) } ?: "-", s.totalPart * 100,
        s.leftS?.let { "%d min %02d s".format(it / 60, it % 60) } ?: "-",
    )
}

/**
 * The replay of a run file: `DetectReplayMain <lines file> [plan file] [video seconds]`. The lines file has "<ms> <line>"
 * lines (or it is run.log with run.times beside it). The plan file has the output of `detect.py --plan`.
 */
fun main(args: Array<String>) {
    val lines = DetectReplay.read(File(args[0]))
    val plan = args.getOrNull(1)?.takeIf { it != "-" }?.let { DetectPlan.parse(File(it).readLines()) }
    val video = args.getOrNull(2)?.toDoubleOrNull()
    val samples = DetectReplay.run(lines, plan, video)
    val endS = lines.maxOf { it.first } / 1000.0
    samples.filter { it.atS % 30.0 == 0.0 }.forEach { s ->
        val error = s.leftS?.let { (s.atS + it - endS) / 60 }
        println(DetectReplay.format(s) + (error?.let { String.format(Locale.ROOT, "  (end error %+.1f min)", it) } ?: ""))
    }
    println(String.format(Locale.ROOT, "run %.0f s; longest stand: step bar %.0f s, total bar %.0f s",
        endS, DetectReplay.longestStand(samples) { it.stepPart }, DetectReplay.longestStand(samples) { it.totalPart }))
}
