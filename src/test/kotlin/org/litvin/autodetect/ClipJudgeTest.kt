package org.litvin.autodetect

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [ClipJudge]: one point of an Advanced result judged again after the user moved a bound (the user, 2026-12-30). */
class ClipJudgeTest {
    /** A process that prints [lines] after [gate] opens. */
    private class FakeProcess(private val lines: List<String>, private val gate: CountDownLatch = CountDownLatch(0)) : Process() {
        @Volatile
        var destroyed = false
        private val done = CountDownLatch(1)

        private val out: InputStream by lazy {
            gate.await(5, TimeUnit.SECONDS)
            ByteArrayInputStream(if (destroyed) ByteArray(0) else lines.joinToString("\n", postfix = "\n").toByteArray())
        }

        override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
        override fun getInputStream(): InputStream = object : InputStream() {
            override fun read(): Int = out.read().also { if (it < 0) done.countDown() }
            override fun read(b: ByteArray, off: Int, len: Int): Int = out.read(b, off, len).also { if (it < 0) done.countDown() }
        }
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int { done.await(); return 0 }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = done.await(timeout, unit)
        override fun exitValue(): Int = 0
        override fun destroy() { destroyed = true; gate.countDown(); done.countDown() }
        override fun destroyForcibly(): Process { destroy(); return this }
    }

    private fun lab(withScript: Boolean = true): DetectLab {
        val dir = Files.createTempDirectory("clip-judge").toFile().apply { deleteOnExit() }
        File(dir, "detect.py").writeText("")
        if (withScript) File(dir, ClipJudge.SCRIPT).writeText("")
        return DetectLab(python = "python", script = File(dir, "detect.py").absolutePath, workRoot = dir.absolutePath)
    }

    private fun request(id: String = "a", endMs: Long = 912_000) =
        ClipJudge.Request(id, File("work"), File("result.json"), rally = 5, startMs = 890_500, endMs = endMs, padBeforeMs = 500)

    private val judged = """@clip {"start": 891.0, "end": 912.0, "winner": "P1", "pNearWins": 0.7, "confidence": 0.7, "confidentLevel": 0,
        |"confident": false, "shots": 9, "chain": {"case": "old_in", "shots": [{"t": 909.558, "near": true, "end": "in"}]}, "seconds": 1.11}""".trimMargin().replace("\n", " ")

    @Test
    fun `the script gets the row and the bounds, and its answer gives the new values`() {
        var command: List<String> = emptyList()
        val judge = ClipJudge(lab(), launch = { c, _, _ -> command = c; FakeProcess(listOf("a line of the log", judged)) })
        val answer = judge.run(request())
        assertIs<ClipJudge.Answer.Judged>(answer)
        assertEquals("P1", answer.rally.winner)
        assertEquals(0.7, answer.rally.pNearWins)
        assertEquals("old_in", answer.rally.chain?.case)
        assertEquals(1.11, answer.seconds)
        val args = command.drop(2)
        assertTrue(args.first().endsWith(ClipJudge.SCRIPT))
        assertEquals(listOf("--work", "--result", "--index", "--start", "--end", "--pad-before", "--pad-after"), args.drop(1).filterIndexed { i, _ -> i % 2 == 0 })
        assertEquals(listOf("5", "890.500", "912.000", "0.500"), listOf(args[6], args[8], args[10], args[12]))
    }

    @Test
    fun `an error of the script, and no script, give no new values`() {
        val failed = ClipJudge(lab(), launch = { _, _, _ -> FakeProcess(listOf("@error no flights file")) }).run(request())
        assertEquals("no flights file", (failed as ClipJudge.Answer.Failed).reason)
        val none = ClipJudge(lab(withScript = false), launch = { _, _, _ -> error("no start") })
        assertNull(none.script)
        assertIs<ClipJudge.Answer.Failed>(none.run(request()))
    }

    @Test
    fun `two quick changes of a bound give only the answer of the last one, and the older call stops`() {
        val gate = CountDownLatch(1)
        val slow = FakeProcess(listOf(judged.replace("\"P1\"", "\"P2\"")), gate)
        val processes = LinkedBlockingQueue(listOf<Process>(slow, FakeProcess(listOf(judged))))
        val judge = ClipJudge(lab(), launch = { _, _, _ -> processes.take() })
        val answers = LinkedBlockingQueue<ClipJudge.Answer>()
        val first = request(endMs = 913_000)
        judge.judge(first) { answers.put(it) }
        // the first call runs; then the user moves the bound again
        while (processes.size > 1) Thread.sleep(5)
        val second = request(endMs = 912_000)
        judge.judge(second) { answers.put(it) }
        val answer = answers.poll(5, TimeUnit.SECONDS)
        assertIs<ClipJudge.Answer.Judged>(answer)
        assertEquals(second, answer.request)
        assertEquals("P1", answer.rally.winner)
        assertTrue(slow.destroyed, "the older call stops")
        gate.countDown()
        assertNull(answers.poll(300, TimeUnit.MILLISECONDS), "no answer of the old bounds")
        assertTrue(judge.isNewest(second) && !judge.isNewest(first))
    }

    @Test
    fun `the new values replace the outcome and the shots, and the server and the near player stay`() {
        val old = DetectedRally(
            start = 891.0, end = 917.7, winner = "P2", confidence = 0.97, confidentLevel = 4, server = "P1", serverNear = true,
            serveSide = "ad", p1Near = true, serveSpeedKmh = 60.8, chain = ShotChain(case = "net_hi"),
        )
        val (new, _) = ClipJudge.parse(judged.removePrefix("@clip "))!!
        val merged = ClipJudge.merge(old, new)
        assertEquals(listOf("P1", "old_in", "P1", "ad"), listOf(merged.winner, merged.chain?.case, merged.server, merged.serveSide))
        assertEquals(Triple(891.0, 917.7, true), Triple(merged.start, merged.end, merged.p1Near))
        assertEquals(0, merged.confidentLevel)
        assertEquals(60.8, merged.serveSpeedKmh, "no new serve speed: the old one stays")
    }

    @Test
    fun `the bounds of the import are not moved bounds, and a change of more than 10 ms is`() {
        val d = PointDetection(DetectedRally(start = 891.0, end = 917.7), swapped = false, rallyIndex = 5, padBeforeMs = 500, padAfterMs = 0)
        kotlin.test.assertFalse(d.movedBounds(890_500, 917_700))
        kotlin.test.assertFalse(d.movedBounds(890_510, 917_690))
        assertTrue(d.movedBounds(890_500, 912_000))
        assertTrue(d.movedBounds(891_000, 917_700))
    }
}
