package org.litvin.autodetect

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A134: one real run through the app path: [DetectRunner] starts `detect_guard.py` (beside `detect.py`) as the app does.
 * Arguments: python, detect.py, the work root, the video, the range start and end in seconds, the work folder name,
 * and "run" or "stop:<stage>" (stop the run 3 s after the start of the stage, as the Stop button does). It prints the
 * end state, the result file, and the guard lines of run.log. The check of the processes after a stop and the compare
 * with an unguarded run are outside (they need the work folder after the run).
 */
fun main(args: Array<String>) {
    val (python, script, workRoot, video) = args.take(4)
    val range = (args[4].toDouble() * 1000).toLong()..(args[5].toDouble() * 1000).toLong()
    val workName = args[6]
    val stopAt = args[7].removePrefix("stop:").takeIf { args[7].startsWith("stop:") }?.let { DetectStage.of(it) }
    val appData = Files.createTempDirectory("guarded-run").toFile()
    val runner = DetectRunner(DetectLab(python, script, workRoot), appData)
    val ended = CountDownLatch(1)
    var stopping = false
    val t0 = System.currentTimeMillis()
    runner.listen { state ->
        when (state) {
            is DetectState.Running -> if (stopAt != null && state.stage == stopAt && !stopping) {
                stopping = true
                println("stage ${state.stage} at ${(System.currentTimeMillis() - t0) / 1000} s: Stop in 3 s")
                thread(isDaemon = true) {
                    Thread.sleep(3_000)
                    runner.stop()
                }
            }
            is DetectState.Finished, is DetectState.Failed -> ended.countDown()
            else -> {}
        }
    }
    val project = File(workRoot, "project").apply { mkdirs() }
    check(runner.start(project, workName, File(video), DetectSettings(ballPass = true), videoSeconds = null, rangeMs = range)) { "not started" }
    check(ended.await(3, TimeUnit.HOURS)) { "no end in 3 h" }
    val end = runner.state
    println("end after ${(System.currentTimeMillis() - t0) / 1000} s: $end")
    val log = File(File(workRoot, workName), "run.log").readLines()
    println("run.log: ${log.size} lines, ${log.count { it.startsWith("@guard alive") }} '@guard alive', " +
        "${log.count { it.startsWith("@stage") }} '@stage', restarts: ${log.filter { it.startsWith("@guard restart") }}")
    println("first line: ${log.firstOrNull()}")
    if (end is DetectState.Finished) println("result: ${end.resultFile}")
    appData.deleteRecursively()
}
