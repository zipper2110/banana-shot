package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.BoundsOutcomes
import org.litvin.autodetect.ClipJudge
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.PointDetection
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [BoundsJudging]: the new outcome of a point after a move of a bound (step B, the manager's rules). Made-up data only. */
class BoundsJudgingTest {
    private val dir: File = Files.createTempDirectory("bounds-judging").toFile()

    @AfterTest
    fun clean() {
        dir.deleteRecursively()
    }

    /** A script process that prints [line]. */
    private class Answer(line: String, private val gate: CountDownLatch = CountDownLatch(0)) : Process() {
        private val out = ByteArrayInputStream((line + "\n").toByteArray())
        override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
        override fun getInputStream(): InputStream = object : InputStream() {
            override fun read(): Int {
                gate.await(5, TimeUnit.SECONDS)
                return out.read()
            }
        }
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int = 0
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = true
        override fun exitValue(): Int = 0
        override fun destroy() {}
        override fun destroyForcibly(): Process = this
    }

    /** [round]: the host keeps the bounds in steps of 10 ms, as the app (PointsDispatcher.updatePoint). */
    private class Host(var list: List<PointV1>, private val round: Boolean = false) : ReviewPoints {
        override val players = ScorePlayers("Anna", "Bea")
        val winners = mutableMapOf<String, Outcome>()
        val percents = mutableMapOf<String, Int?>()
        override fun points() = list
        override fun winnerOf(pointId: String) = winners[pointId] ?: Outcome.NONE
        override fun setBounds(pointId: String, startMs: Long, endMs: Long): Boolean {
            val s = if (round) org.litvin.shared.util.Timecode.roundTo10ms(startMs) else startMs.toInt()
            val e = if (round) org.litvin.shared.util.Timecode.roundTo10ms(endMs) else endMs.toInt()
            list = list.map { if (it.id == pointId) it.copy(startMs = s, endMs = e) else it }
            return true
        }
        override fun setDetectedWinner(pointId: String, winner: Outcome, percent: Int?) {
            winners[pointId] = winner
            percents[pointId] = percent
        }
        override fun deletePoint(pointId: String) {}
        override fun addPoint(startMs: Long, endMs: Long): String? = null
        override fun markChecked(pointIds: Collection<String>) {
            list = list.map { if (it.id in pointIds) it.copy(auto = it.auto?.copy(checked = true)) else it }
        }
    }

    // Detected: P1 (Anna) wins with 0.9; the import end is 18.0 + 0.5 s
    private val detected = DetectedRally(start = 10.0, end = 18.0, winner = "P1", confidence = 0.9, p1Near = true)
    private val detection = PointDetection(detected, swapped = false, resultFile = "result-1.json", level = DetectLevel.ADVANCED,
        rallyIndex = 0, padBeforeMs = 500, padAfterMs = 500)
    private val point = PointV1(id = "a", startMs = 9_500, endMs = 18_500, auto = AutoMarkV1(nearPlayer = 1))

    private fun setup(answer: String, changed: CountDownLatch = CountDownLatch(1), round: Boolean = false) =
        setup(changed, round = round) { Answer(answer) }

    private fun setup(
        changed: CountDownLatch, round: Boolean = false,
        base: () -> Map<String, PointDetection> = { mapOf("a" to detection) },
        launch: (List<String>) -> Process,
    ): Triple<Host, BoundsJudging, MutableSet<String>> {
        val work = File(dir, "work").apply { mkdirs() }
        File(dir, "autodetect").mkdirs()
        File(dir, "autodetect/" + BoundsOutcomes.FILE).delete()      // each setup is a new project
        File(dir, "autodetect/result-1.json").writeText("""{"work": ${org.litvin.autodetect.DetectJson.mapper.writeValueAsString(work.absolutePath)}}""")
        File(dir, "detect.py").writeText("")
        File(dir, ClipJudge.SCRIPT).writeText("")
        val lab = DetectLab(python = "python", script = File(dir, "detect.py").absolutePath, workRoot = dir.absolutePath)
        val host = Host(listOf(point), round).apply { winners["a"] = Outcome.P1 }
        val changedSet = LinkedHashSet<String>()
        val judging = BoundsJudging(dir, ClipJudge(lab, launch = { command, _, _ -> launch(command) }), host, base,
            changedSet, { it() }) { changed.countDown() }
        return Triple(host, judging, changedSet)
    }

    private val p2Wins = """@clip {"start": 10.0, "end": 16.0, "winner": "P2", "pNearWins": 0.2, "confidence": 0.8, "seconds": 1.0}"""

    @Test
    fun `a new winner is set with the note, saved, and Ctrl+Z brings back the bounds and the old winner`() {
        val done = CountDownLatch(1)
        val (host, judging, changed) = setup(p2Wins, done)
        host.setBounds("a", 9_500, 16_000)
        val step = judging.moved(point, 9_500, 16_000)!!
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(Outcome.P2, host.winnerOf("a"))
        assertEquals(80, host.percents["a"])
        assertEquals(setOf("a"), changed)
        assertEquals(Outcome.P1, judging.changedFrom("a"))
        assertEquals("P2", BoundsOutcomes.read(dir).getValue("a").row.winner)
        assertEquals("P2", judging.detections(host.points()).getValue("a").rally.winner)
        assertTrue(judging.judged("a", 9_500L..16_000L))
        assertFalse(judging.judged("a", 9_500L..17_000L), "a drag to other bounds")
        judging.undo(step)
        assertEquals(9_500 to 18_500, host.list.single().let { it.startMs to it.endMs })
        assertEquals(Outcome.P1, host.winnerOf("a"))
        assertTrue(changed.isEmpty())
        assertTrue(BoundsOutcomes.read(dir).isEmpty())
        assertEquals("P1", judging.detections(host.points()).getValue("a").rally.winner)
    }

    @Test
    fun `a start and then an end moved quickly give the outcome of the newest bounds`() {
        val first = CountDownLatch(1)
        val done = CountDownLatch(1)
        val ends = mutableListOf<String>()
        val (host, judging, changed) = setup(done) { command ->
            val end = command[command.indexOf("--end") + 1].also { synchronized(ends) { ends += it } }
            // The first call (only the start moved) answers after the second call started; it must not count
            if (end == "18.500") Answer("""@clip {"winner": "P1", "confidence": 0.9}""", first)
            else Answer(p2Wins).also { first.countDown() }
        }
        host.setBounds("a", 10_000, 18_500)
        judging.moved(point, 10_000, 18_500)
        val second = host.list.single()
        host.setBounds("a", 10_000, 16_000)
        judging.moved(second, 10_000, 16_000)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        Thread.sleep(300)
        assertEquals(setOf("18.500", "16.000"), synchronized(ends) { ends.toSet() })
        assertEquals(Outcome.P2, host.winnerOf("a"))
        assertEquals(setOf("a"), changed)
        assertTrue(judging.pending.isEmpty())
        assertEquals(10_000L to 16_000L, BoundsOutcomes.read(dir).getValue("a").let { it.startMs to it.endMs })
    }

    @Test
    fun `the same winner gives no note, and an accept or a winner of the user removes the note`() {
        val same = CountDownLatch(1)
        val (host, judging, changed) = setup("""@clip {"winner": "P1", "pNearWins": 0.7, "confidence": 0.7}""", same)
        host.setBounds("a", 9_500, 16_000)
        judging.moved(point, 9_500, 16_000)
        assertTrue(same.await(5, TimeUnit.SECONDS))
        assertTrue(changed.isEmpty())
        assertNull(judging.changedFrom("a"))
        // A note, then the user selects a winner: the note goes
        for (userAct in listOf<(Host) -> Unit>({ it.winners["a"] = Outcome.P1 }, { it.markChecked(listOf("a")) })) {
            val done = CountDownLatch(1)
            val (h, j, c) = setup(p2Wins, done)
            h.setBounds("a", 9_500, 16_000)
            j.moved(point, 9_500, 16_000)
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(setOf("a"), c)
            userAct(h)
            j.sync(h.points())
            assertTrue(c.isEmpty())
            assertNull(j.changedFrom("a"))
        }
    }

    @Test
    fun `an accepted point keeps its winner, and an answer for old bounds is thrown away`() {
        val done = CountDownLatch(1)
        val (host, judging, changed) = setup(p2Wins, done)
        host.markChecked(listOf("a"))
        host.setBounds("a", 9_500, 16_000)
        judging.moved(host.list.single().copy(startMs = 9_500, endMs = 18_500), 9_500, 16_000)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(Outcome.P1, host.winnerOf("a"), "a winner that the user accepted stays")
        assertTrue(changed.isEmpty())

        val late = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val (host2, judging2, changed2) = setup(late) { Answer(p2Wins, gate) }
        host2.setBounds("a", 9_500, 16_000)
        judging2.moved(point, 9_500, 16_000)
        // The project gets other bounds before the answer comes (not through the review)
        host2.list = host2.list.map { it.copy(endMs = 17_000) }
        gate.countDown()
        assertFalse(late.await(1, TimeUnit.SECONDS))
        assertEquals(Outcome.P1, host2.winnerOf("a"))
        assertTrue(changed2.isEmpty())
    }

    @Test
    fun `the bounds of the import keep the outcome of the result, and with the switch off nothing changes`() {
        val (host, judging, _) = setup(p2Wins)
        host.setBounds("a", 9_500, 18_500)
        judging.moved(point.copy(endMs = 16_000), 9_500, 18_500)
        assertTrue(judging.pending.isEmpty())
        // With no judge, a move of a point of an Advanced row keeps the outcome of the old bounds, with the text
        val off = BoundsJudging(dir, null, host, { mapOf("a" to detection) }, LinkedHashSet(), { it() }) {}
        host.setBounds("a", 9_500, 16_000)
        assertNotNull(off.moved(point, 9_500, 16_000))
        assertEquals(setOf("a"), off.failed)
        assertTrue(off.pending.isEmpty())
        // A point with no row of a result is not judged and has no text
        assertNull(off.moved(point.copy(id = "manual"), 9_500, 16_000))
        assertFalse("manual" in off.failed)
    }

    /**
     * The user's project (2026-12-30): the project keeps the bounds in steps of 10 ms, but I, O and the bar give the time
     * of the player. The judge got that time, so its answer was for other bounds than the bounds of the point and was
     * thrown away: no new outcome and no saved file. The judge must get the bounds that the project keeps.
     */
    @Test
    fun `the judge gets the bounds that the project keeps, not the time of the player`() {
        val done = CountDownLatch(1)
        var command: List<String> = emptyList()
        val (host, judging, _) = setup(done, round = true) { command = it; Answer(p2Wins) }
        host.setBounds("a", 9_500, 16_003)
        judging.moved(point, 9_500, 16_003)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals("16.000", command[command.indexOf("--end") + 1])
        assertTrue(judging.pending.isEmpty())
        assertEquals(Outcome.P2, host.winnerOf("a"))
        assertEquals(16_000L, BoundsOutcomes.read(dir).getValue("a").endMs)
    }

    /**
     * The user's project (2026-12-30): its import record is from before step B (import-20261230-115928.json). The
     * detections of the import records ([org.litvin.autodetect.DetectImport.detectionsOfRecords]) give the row and the
     * pads, so a move of a point of that project is judged.
     */
    @Test
    fun `a project with an import record from before step B is judged`() {
        val done = CountDownLatch(1)
        val (host, judging, _) = setup(done, round = true, base = {
            org.litvin.autodetect.DetectImport.detectionsOfRecords(dir, paid = true)
        }) { Answer(p2Wins) }
        val folder = File(dir, "autodetect")
        val result = org.litvin.autodetect.DetectJson.mapper.valueToTree<com.fasterxml.jackson.databind.node.ObjectNode>(
            org.litvin.autodetect.DetectResult(settings = mapOf("level" to "advanced"), rallies = listOf(detected)),
        ).put("work", File(dir, "work").absolutePath)
        org.litvin.autodetect.DetectJson.mapper.writeValue(File(folder, "result-1.json"), result)
        // The fields of the record of the user's project, as the app wrote them at 11:59
        File(folder, "import-20261230-115928.json").writeText(
            """
            {"created": "20261230-115928", "resultFile": "result-1.json",
             "settings": {"ballPass": true, "padBeforeMs": 500, "padAfterMs": 0, "addWinners": true, "advancedFaults": true,
                          "level": "ADVANCED", "mode": "PRECISE", "format": "singles", "deepSearch": true, "detectGpu": true},
             "rows": [{"rally": 0, "pointId": "a", "updated": false}],
             "swapped": false, "rangeStartMs": 0, "rangeEndMs": 60000, "existingPointIds": [], "lookSwaps": [], "removed": []}
            """.trimIndent(),
        )
        val d = org.litvin.autodetect.DetectImport.detectionsOfRecords(dir, paid = true).getValue("a")
        assertEquals(0, d.rallyIndex)
        assertEquals(500L, d.padBeforeMs)
        host.list = listOf(point.copy(endMs = 18_000))
        host.setBounds("a", 9_500, 15_997)
        assertNotNull(judging.moved(point.copy(endMs = 18_000), 9_500, 15_997))
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(Outcome.P2, host.winnerOf("a"))
        assertEquals(16_000L, BoundsOutcomes.read(dir).getValue("a").endMs)
    }
}
