package org.litvin.autodetect

import org.litvin.points.AutoKind
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A197: the lab part of DetectImportTest (lab files only; the release tree has no such file). */
class DetectImportLabTest {
    private var next = 0
    private val ids: () -> String = { "id${next++}" }

    private fun rally(start: Double, end: Double, winner: String? = "P1", confidence: Double? = 0.9, fault: Double? = null, kind: String = "rally") =
        DetectedRally(start = start, end = end, kind = kind, winner = winner, confidence = confidence, fault = fault?.let { DetectedFault(it) })

    private fun result(vararg rallies: DetectedRally) = DetectResult(videoSeconds = 600, rallies = rallies.toList())

    @Test
    fun `each run has the fixed threshold and no short-point step, whatever the saved settings`() {
        // A149: no "fewer rallies" and no "short points" choice; the short-point step is off (the user, 2026-12-09).
        val runner = DetectRunner(DetectLab("python", "detect.py", "work"), Files.createTempDirectory("detect-runner").toFile())
        val json = runner.settingsJson(DetectSettings(ballPass = false), null)
        assertEquals(mapOf<String, Any>("ballPass" to false, "level" to "basic", "threshold" to 0.5, "shortPoints" to false), json)
    }

    @Test
    fun `the player question uses the first rally inside the trim that knows the ends`() {
        val detected = result(
            rally(10.0, 20.0).copy(p1Near = true),
            rally(30.0, 31.0, kind = "short").copy(p1Near = false),
            rally(40.0, 50.0).copy(p1Near = false),
        )

        assertEquals(10.0, DetectImportLab.questionRally(detected, null)?.start)
        assertEquals(40.0, DetectImportLab.questionRally(detected, 25_000L..60_000L)?.start)
        assertNull(DetectImportLab.questionRally(result(rally(10.0, 20.0)), null))
    }

    @Test
    fun `the player question prefers a rally with a picture of the two players`() {
        val view = RallyView(45, near = listOf(800.0, 500.0, 1000.0, 1000.0), far = listOf(900.0, 300.0, 950.0, 400.0))
        val detected = result(rally(10.0, 20.0).copy(p1Near = true), rally(40.0, 50.0).copy(p1Near = false, view = view))

        assertEquals(40.0, DetectImportLab.questionRally(detected, null)?.start)
    }

    @Test
    fun `the players are swapped when player 1 of the detection is not player 1 of the project`() {
        val near = rally(10.0, 20.0).copy(p1Near = true)
        val far = rally(10.0, 20.0).copy(p1Near = false)

        assertEquals(false, DetectImportLab.isSwapped(near, nearPlayer = 1))
        assertEquals(true, DetectImportLab.isSwapped(near, nearPlayer = 2))
        assertEquals(true, DetectImportLab.isSwapped(far, nearPlayer = 1))
        assertEquals(false, DetectImportLab.isSwapped(far, nearPlayer = 2))
    }

    /** A115: two looks of the players (a clothes change at 100 s); each look has its own answer of the user. */
    private fun twoLooks() = DetectResult(
        videoSeconds = 600,
        rallies = listOf(
            rally(10.0, 20.0, "P1").copy(p1Near = true, look = 0),
            rally(30.0, 40.0, "P1").copy(p1Near = false, look = 0),
            rally(110.0, 120.0, "P1").copy(p1Near = true, look = 1),
            rally(130.0, 140.0, "P2").copy(p1Near = false, look = 1),
        ),
        looks = listOf(LookSegment(0.0, 100.0), LookSegment(100.0, 600.0)),
    )

    @Test
    fun `the dialog asks once for each look with a rally of that look`() {
        val detected = twoLooks()
        assertEquals(listOf(0 to 10.0, 1 to 110.0), DetectImportLab.questionRallies(detected, null).map { it.first to it.second.start })
        // A trim that starts after the change: only the second look has a rally to ask about.
        assertEquals(listOf(1 to 110.0), DetectImportLab.questionRallies(detected, 105_000L..600_000L).map { it.first to it.second.start })
        // One look: one question, as before.
        val one = detected.copy(looks = detected.looks.take(1))
        assertEquals(listOf(null to 10.0), DetectImportLab.questionRallies(one, null).map { it.first to it.second.start })
        assertEquals(listOf(null to 10.0), DetectImportLab.questionRallies(detected.copy(looks = emptyList()), null).map { it.first to it.second.start })
    }

    @Test
    fun `a look with no answer uses the first answer`() {
        assertEquals(listOf(true, true, false), DetectImportLab.lookSwaps(3, listOf(1 to true, 2 to false)))
        assertEquals(listOf(false, true), DetectImportLab.lookSwaps(2, listOf(0 to false, 1 to true)))
        assertNull(DetectImportLab.lookSwaps(0, listOf(null to true)))
    }

    @Test
    fun `the import records give the near player of each look`() {
        val dir = Files.createTempDirectory("detect-looks").toFile()
        try {
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            DetectJson.mapper.writeValue(File(folder, "result-1.json"), twoLooks())
            val rows = (0..3).map { ImportRow(it, pointId = "p$it") }
            val record = ImportRecord("1", "result-1.json", DetectSettings(), rows, swapped = false, lookSwaps = listOf(false, true))
            DetectJson.mapper.writeValue(File(folder, "import-1.json"), record)

            assertEquals(mapOf("p0" to 1, "p1" to 2, "p2" to 2, "p3" to 1), DetectImportLab.nearPlayersOfRecords(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the import records give the player at the near end for the clips of an older import`() {
        val dir = Files.createTempDirectory("detect-near").toFile()
        try {
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            DetectJson.mapper.writeValue(File(folder, "result-1.json"), result(rally(10.0, 20.0).copy(p1Near = true), rally(30.0, 40.0).copy(p1Near = false)))
            val rows = listOf(ImportRow(0, pointId = "a"), ImportRow(1, pointId = "b"))
            DetectJson.mapper.writeValue(File(folder, "import-1.json"), ImportRecord("1", "result-1.json", DetectSettings(), rows, swapped = true))

            assertEquals(mapOf("a" to 2, "b" to 1), DetectImportLab.nearPlayersOfRecords(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a fault clip has the near player of its point and the shots of the fault candidate`() {
        val dir = Files.createTempDirectory("detect-fault").toFile()
        try {
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            val serve = ChainShot(t = 19.8, near = true, how = "first", end = "net", kmh = 120.0)
            val point = rally(30.0, 40.0, fault = 20.0).let {
                it.copy(p1Near = true, server = "P1", serverNear = true, fault = it.fault?.copy(speed = 120.0, chain = ShotChain(shots = listOf(serve))))
            }
            DetectJson.mapper.writeValue(File(folder, "result-1.json"), result(point))
            val rows = listOf(ImportRow(0, pointId = "a", faultPointId = "f"))
            DetectJson.mapper.writeValue(File(folder, "import-1.json"), ImportRecord("1", "result-1.json", DetectSettings(), rows))

            assertEquals(mapOf("a" to 1, "f" to 1), DetectImportLab.nearPlayersOfRecords(dir))
            val fault = DetectImport.detectionsOfRecords(dir).getValue("f").rally
            assertEquals(DetectImport.FAULT_KIND, fault.kind)
            assertEquals(19.0 to 22.5, fault.start to fault.end)
            assertEquals(true, fault.serverNear)
            assertEquals(120.0, fault.serveSpeedKmh)
            assertEquals(listOf(serve), fault.chain?.shots)
            assertEquals(null, fault.winner)
            // A new import writes the near player into the mark of the fault clip.
            val plan = DetectImport.plan(result(point), emptyList(), advanced = true, DetectSettings(), ids)
            assertEquals(1, plan.points.first { it.auto?.kind == AutoKind.FAULT }.auto?.nearPlayer)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** 8 points: player 1 wins the 4 points of game 1, player 2 wins the 4 points of game 2. */
    private val twoGames = (0 until 8).map { PointV1(id = "p$it", startMs = it * 30_000, endMs = it * 30_000 + 10_000) }
    private val twoGamesScore = ScoreV1(outcomes = twoGames.associate { it.id to if (it.startMs < 120_000) Outcome.P1 else Outcome.P2 })

    private fun serversOf(score: ScoreV1) =
        ScoringEngine.timeline(twoGames, score.outcomes, score.rules.normalized(), score.manualMarks(), score.serverMarks).serverOfPoint

    @Test
    fun `a project in a custom projects folder gets the overlay of its import, or the reason why it has none`() {
        // A61: as D:\bananashot-lab\app-demo\projects\20251019_121702, not in AppData\BananaShot\projects.
        val root = Files.createTempDirectory("custom-projects").toFile()
        try {
            val dir = File(root, "20251019_121702").apply { mkdirs() }
            assertNull(DetectImportLab.overlayInfo(dir), "no detection result: no overlay row")

            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            // The run of 2026-11-26 found no court: detect.py wrote no overlay.json, so the app copied no overlay.
            DetectJson.mapper.writeValue(
                File(folder, "result-20261126-000800.json"),
                DetectResult(
                    videoSeconds = 144, created = "2026-11-26T00:07:57", rallies = listOf(rally(10.0, 20.0, winner = null)),
                    warnings = listOf("No tennis court found in the video. The result has only the rally boundaries."),
                ),
            )
            DetectImport.apply(dir, File(folder, "result-20261126-000800.json"), DetectSettings())
            val none = DetectImportLab.overlayInfo(dir)
            assertNotNull(none)
            assertNull(none.file)
            assertEquals(
                "No overlay: The detection run of 2026-11-26 found no tennis court, so it wrote no overlay data. A new run can have it.",
                none.missing,
            )

            // A new run with the court: its overlay has the time stamp of its result.
            DetectJson.mapper.writeValue(File(folder, "result-20261127-123650.json"), result(rally(30.0, 40.0)))
            File(folder, "overlay-20261127-123650.json").writeText("{}")
            DetectImport.apply(dir, File(folder, "result-20261127-123650.json"), DetectSettings())
            assertEquals(File(folder, "overlay-20261127-123650.json"), DetectImportLab.overlayInfo(dir)?.file)
            assertEquals(File(folder, "overlay-20261127-123650.json"), DetectImportLab.overlayOfResult(dir))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `a Precise Basic result gives the clips only, and a Medium import fills them later`() {
        // The user (2026-12-10, "Basic has 2 modes"): Precise runs the ball stages and the winner step, but Basic shows
        // the rallies only. So the import sets no winner, server or fault clip, and the review gets no shots.
        val dir = Files.createTempDirectory("detect-import").toFile()
        try {
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            val full = rally(10.0, 20.0, "P1", fault = 6.0).copy(
                p1Near = true, serverNear = true, chain = ShotChain(shots = listOf(ChainShot(t = 10.5, near = true))),
            )
            val basic = File(folder, "result-1.json")
            DetectJson.mapper.writeValue(basic, result(full).copy(settings = mapOf("ballPass" to true, "level" to "basic")))
            assertNull(DetectImportLab.questionRally(DetectResult.read(basic), null))          // no player question
            val plan = DetectImport.apply(dir, basic, DetectSettings())
            assertEquals(1, plan.rallyCount)
            assertEquals(0, plan.faultCount)
            val id = EdlIO.readForProjectDir(dir.absolutePath).points.single().id
            assertEquals(Outcome.NONE, ScoreIO.readForProjectDir(dir.absolutePath).outcomeOf(id))
            val detection = DetectImport.detectionsOfRecords(dir).getValue(id)
            assertEquals(DetectLevel.BASIC, detection.level)
            assertNull(detection.rally.chain)
            File(folder, "import-19990101-000000.json").also { old ->
                folder.listFiles { f -> f.name.startsWith("import-") && f != old }!!.single().renameTo(old)
            }

            val medium = File(folder, "result-2.json")
            DetectJson.mapper.writeValue(medium, result(full).copy(settings = mapOf("ballPass" to true, "level" to "medium")))
            assertEquals(1, DetectImport.apply(dir, medium, DetectSettings()).updatedCount)
            assertEquals(Outcome.P1, ScoreIO.readForProjectDir(dir.absolutePath).outcomeOf(id))
        } finally {
            dir.deleteRecursively()
        }
    }

}
