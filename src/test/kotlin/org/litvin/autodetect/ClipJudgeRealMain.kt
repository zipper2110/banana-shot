package org.litvin.autodetect

import java.io.File

/**
 * Step B: one real call of [ClipJudge] (the app code) to `one_clip.py` on a COPY of a work folder of a run, with its
 * time. It reads no project and writes no file. The paths come from the arguments: they are private and never go into
 * git (the manager, 2026-12-30: never the user's project or work folder).
 *
 * Usage: ClipJudgeRealMain <python> <detect.py> <work copy> <result.json> <row> <padBeforeMs> <padAfterMs> <startMs>:<endMs>...
 */
object ClipJudgeRealMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val lab = DetectLab(python = args[0], script = args[1], workRoot = File(args[2]).parent)
        val judge = ClipJudge(lab)
        val row = args[4].toInt()
        val result = DetectJson.mapper.readValue(File(args[3]), DetectResult::class.java).rallies[row]
        println("row $row: ${result.start} to ${result.end}, winner ${result.winner}, pNearWins ${result.pNearWins}, level ${result.confidentLevel}")
        args.drop(7).forEach { pair ->
            val (startMs, endMs) = pair.split(":").map { it.toLong() }
            val request = ClipJudge.Request("p", File(args[2]), File(args[3]), row, startMs, endMs, args[5].toLong(), args[6].toLong())
            val t = System.nanoTime()
            val answer = judge.run(request)
            val wallMs = (System.nanoTime() - t) / 1_000_000
            when (answer) {
                is ClipJudge.Answer.Judged -> println(
                    "bounds $startMs..$endMs: winner ${answer.rally.winner}, pNearWins ${answer.rally.pNearWins}, level " +
                        "${answer.rally.confidentLevel}, case ${answer.rally.chain?.case}, last shot ${answer.rally.chain?.last}, " +
                        "script ${answer.seconds} s, wall $wallMs ms",
                )
                is ClipJudge.Answer.Failed -> println("bounds $startMs..$endMs: FAILED ${answer.reason} (wall $wallMs ms)")
            }
        }
        judge.close()
    }
}
