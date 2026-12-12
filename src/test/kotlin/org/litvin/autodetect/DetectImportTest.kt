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

class DetectImportTest {
    private var next = 0
    private val ids: () -> String = { "id${next++}" }

    private fun rally(start: Double, end: Double, winner: String? = "P1", confidence: Double? = 0.9, fault: Double? = null, kind: String = "rally") =
        DetectedRally(start = start, end = end, kind = kind, winner = winner, confidence = confidence, fault = fault?.let { DetectedFault(it) })

    private fun result(vararg rallies: DetectedRally) = DetectResult(videoSeconds = 600, rallies = rallies.toList())

    @Test
    fun `a rally becomes a clip with the detected winner and the automatic mark`() {
        val plan = DetectImport.plan(result(rally(10.0, 20.0, "P2", 0.83)), emptyList(), advanced = false, DetectSettings(), ids)

        val point = plan.points.single()
        assertEquals(10_000 to 20_000, point.startMs to point.endMs)
        assertEquals(Outcome.P2, plan.outcomes[point.id])
        assertEquals(AutoKind.RALLY, point.auto?.kind)
        assertEquals(83, point.auto?.winnerPercent)
        assertEquals(listOf(ImportRow(0, pointId = point.id)), plan.rows)
    }

    @Test
    fun `the padding stops at the middle of the gap to the next rally`() {
        val settings = DetectSettings(padBeforeMs = 3_000, padAfterMs = 3_000)
        val plan = DetectImport.plan(result(rally(10.0, 20.0), rally(22.0, 30.0)), emptyList(), advanced = false, settings, ids)

        assertEquals(listOf(7_000 to 21_000, 21_000 to 33_000), plan.points.map { it.startMs to it.endMs })
    }

    @Test
    fun `a negative padding makes the clip shorter`() {
        val settings = DetectSettings(padBeforeMs = -500, padAfterMs = -1_000)
        val plan = DetectImport.plan(result(rally(10.0, 20.0)), emptyList(), advanced = false, settings, ids)

        assertEquals(10_500 to 19_000, plan.points.single().let { it.startMs to it.endMs })
    }

    @Test
    fun `a rally at the time of a clip of the project is skipped`() {
        val existing = listOf(PointV1(id = "mine", startMs = 12_000, endMs = 18_000))
        val plan = DetectImport.plan(result(rally(10.0, 20.0), rally(30.0, 40.0)), existing, advanced = false, DetectSettings(), ids)

        assertEquals(1, plan.points.size)
        assertEquals(SkipReason.OVERLAP, plan.rows[0].skipped)
        assertNotNull(plan.rows[1].pointId)
    }

    @Test
    fun `the import sets each decided winner`() {
        // A149 (the user, 2026-12-09): no winner limit option; the fixed limit keeps each decided winner.
        val plan = DetectImport.plan(result(rally(10.0, 20.0, "P1", 0.62)), emptyList(), advanced = false, DetectSettings(), ids)

        val point = plan.points.single()
        assertEquals(Outcome.P1, plan.outcomes[point.id])
        assertEquals(62, point.auto?.winnerPercent)
        assertEquals(50, DetectSettings.MIN_WINNER_PERCENT)
    }

    @Test
    fun `the clip times go up to 6 seconds`() {
        // A147, A149: the drop-downs of the wizard go to 6 s in 0.5 s steps.
        assertEquals(6_000 to 6_000, DetectSettings(padBeforeMs = 6_000, padAfterMs = 6_000).normalized().let { it.padBeforeMs to it.padAfterMs })
        assertEquals(6_000, DetectSettings(padAfterMs = 9_000).normalized().padAfterMs)
    }

    @Test
    fun `each run has the fixed threshold and no short-point step, whatever the saved settings`() {
        // A149: no "fewer rallies" and no "short points" choice; the short-point step is off (the user, 2026-12-09).
        val runner = DetectRunner(DetectLab("python", "detect.py", "work"), Files.createTempDirectory("detect-runner").toFile())
        val json = runner.settingsJson(DetectSettings(ballPass = false), null)
        assertEquals(mapOf<String, Any>("ballPass" to false, "level" to "basic", "threshold" to 0.5, "shortPoints" to false), json)
    }

    @Test
    fun `winners off gives clips with no winner`() {
        val plan = DetectImport.plan(result(rally(10.0, 20.0)), emptyList(), advanced = false, DetectSettings(addWinners = false), ids)

        assertEquals(Outcome.NONE, plan.outcomes.values.single())
    }

    @Test
    fun `a fault candidate becomes a serve fault clip in advanced mode and no clip in basic mode`() {
        // A84 (the user, 2026-12-08); A149 (the user, 2026-12-09): the simple mode has no serve faults, also with
        // the basic switch of before on.
        val detected = result(rally(30.0, 40.0, fault = 20.0))
        val faults = DetectSettings(advancedFaults = true)
        val basic = DetectImport.plan(detected, emptyList(), advanced = false, faults, ids)
        val advanced = DetectImport.plan(detected, emptyList(), advanced = true, faults, ids)

        assertEquals(2, advanced.points.size)
        val fault = advanced.points.first { it.auto?.kind == AutoKind.FAULT }
        assertEquals(19_000 to 22_500, fault.startMs to fault.endMs)
        assertEquals(Ending.SERVE_FAULT, advanced.details[fault.id]?.ending)
        assertEquals(fault.id, advanced.rows.single().faultPointId)

        assertEquals(1, basic.points.size)
        assertTrue(basic.points.none { it.auto?.kind == AutoKind.FAULT })
        assertNull(basic.rows.single().faultPointId)
    }

    @Test
    fun `fault clips are off by default in basic mode and on in advanced mode`() {
        // A84 (the user, 2026-12-08): replaces the default off for the two modes (33556e75).
        val detected = result(rally(30.0, 40.0, fault = 20.0))
        val basic = DetectImport.plan(detected, emptyList(), advanced = false, DetectSettings(), ids)
        val advanced = DetectImport.plan(detected, emptyList(), advanced = true, DetectSettings(), ids)

        assertNull(basic.rows.single().faultPointId)
        assertEquals(1, basic.points.size)
        assertNotNull(advanced.rows.single().faultPointId)
        assertEquals(2, advanced.points.size)
    }

    @Test
    fun `a settings file of before loads, and the save drops its old keys`() {
        // A149 cleanup: the old keys of the removed options are ignored; the other values stay.
        val root = Files.createTempDirectory("detect-settings").toFile()
        try {
            val file = File(root, DetectSettings.FILE_NAME)
            file.writeText(
                """{"ballPass": false, "threshold": 0.4, "shortPoints": false, "padBeforeMs": 1500, "padAfterMs": 2500,
                   "addWinners": true, "minWinnerPercent": 70, "basicFaults": true, "advancedFaults": false,
                   "trimOnly": true, "addFaults": true}""",
            )
            val loaded = DetectSettings.load(root)
            // A159: the load gives an old file the level and the mode of its ball pass.
            assertEquals(
                DetectSettings(
                    ballPass = false, padBeforeMs = 1_500, padAfterMs = 2_500, advancedFaults = false,
                    level = DetectLevel.BASIC, mode = DetectMode.ROUGH,
                ),
                loaded,
            )
            DetectSettings.save(root, loaded)
            val text = file.readText()
            for (key in listOf("threshold", "shortPoints", "minWinnerPercent", "basicFaults", "trimOnly", "addFaults")) {
                assertTrue("\"$key\"" !in text, key)
            }
            assertEquals(loaded, DetectSettings.load(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `a fault clip ends at the start of its point`() {
        val plan = DetectImport.plan(result(rally(22.0, 30.0, fault = 20.0)), emptyList(), advanced = true, DetectSettings(), ids)

        val fault = plan.points.first { it.auto?.kind == AutoKind.FAULT }
        assertEquals(22_000, fault.endMs)
    }

    @Test
    fun `the clips never overlap`() {
        val settings = DetectSettings(padBeforeMs = 5_000, padAfterMs = 5_000)
        val detected = result(rally(10.0, 20.0, fault = 8.0), rally(21.0, 30.0, fault = 20.5), rally(30.0, 31.0, kind = "short"))
        val plan = DetectImport.plan(detected, emptyList(), advanced = true, settings, ids)

        val sorted = plan.points.sortedBy { it.startMs }
        assertTrue(sorted.zipWithNext().all { (a, b) -> a.endMs <= b.startMs }, sorted.joinToString { "${it.startMs}-${it.endMs}" })
        assertTrue(sorted.all { it.endMs - it.startMs >= 200 })
    }

    @Test
    fun `swapped players give each point the other winner`() {
        val detected = result(rally(10.0, 20.0, "P1"), rally(30.0, 40.0, "P2"), rally(50.0, 60.0, winner = null, confidence = null))
        val plan = DetectImport.plan(detected, emptyList(), advanced = false, DetectSettings(), ids, swapped = true)

        assertEquals(listOf(Outcome.P2, Outcome.P1, Outcome.NONE), plan.points.map { plan.outcomes[it.id] })
    }

    @Test
    fun `a rally that is not fully inside the trim is skipped`() {
        val detected = result(rally(10.0, 20.0), rally(30.0, 40.0), rally(55.0, 65.0))
        val plan = DetectImport.plan(detected, emptyList(), advanced = false, DetectSettings(), ids, rangeMs = 25_000L..60_000L)

        assertEquals(listOf(30_000), plan.points.map { it.startMs })
        assertEquals(listOf(SkipReason.OUTSIDE_TRIM, null, SkipReason.OUTSIDE_TRIM), plan.rows.map { it.skipped })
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

    @Test
    fun `a clip gets the player of the project at the near end`() {
        val detected = result(rally(10.0, 20.0).copy(p1Near = true), rally(30.0, 40.0).copy(p1Near = false), rally(50.0, 60.0))

        val plain = DetectImport.plan(detected, emptyList(), advanced = false, DetectSettings(), ids)
        assertEquals(listOf(1, 2, null), plain.points.map { it.auto?.nearPlayer })
        val swapped = DetectImport.plan(detected, emptyList(), advanced = false, DetectSettings(), ids, swapped = true)
        assertEquals(listOf(2, 1, null), swapped.points.map { it.auto?.nearPlayer })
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
    fun `each look of the players uses its own answer for the names`() {
        val plan = DetectImport.plan(twoLooks(), emptyList(), advanced = false, DetectSettings(), ids, swapped = false, lookSwaps = listOf(false, true))

        assertEquals(listOf(1, 2, 2, 1), plan.points.map { it.auto?.nearPlayer })
        assertEquals(listOf(Outcome.P1, Outcome.P1, Outcome.P2, Outcome.P1), plan.points.map { plan.outcomes[it.id] })
    }

    @Test
    fun `a result with no looks and an import with no look answers work as before`() {
        val old = result(rally(10.0, 20.0, "P1").copy(p1Near = true), rally(30.0, 40.0, "P2").copy(p1Near = false))
        val plan = DetectImport.plan(old, emptyList(), advanced = false, DetectSettings(), ids, swapped = true, lookSwaps = listOf(false, false))
        assertEquals(listOf(2, 1), plan.points.map { it.auto?.nearPlayer })
        assertEquals(listOf(Outcome.P2, Outcome.P1), plan.points.map { plan.outcomes[it.id] })

        val noAnswers = DetectImport.plan(twoLooks(), emptyList(), advanced = false, DetectSettings(), ids, swapped = true)
        assertEquals(listOf(2, 1, 2, 1), noAnswers.points.map { it.auto?.nearPlayer })
        val record = DetectJson.mapper.readValue("""{"created": "1", "resultFile": "r.json", "settings": {}, "rows": [], "swapped": true}""", ImportRecord::class.java)
        assertNull(record.lookSwaps)
        assertTrue(record.swappedOf(twoLooks().rallies[2]))
    }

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
    fun `the warnings come from the result of the newest import`() {
        val dir = Files.createTempDirectory("detect-warn").toFile()
        try {
            assertEquals(emptyList(), DetectImportLab.latestImportWarnings(dir))
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            DetectJson.mapper.writeValue(File(folder, "result-1.json"), result(rally(10.0, 20.0)).copy(warnings = listOf("old")))
            DetectJson.mapper.writeValue(File(folder, "result-2.json"), result(rally(10.0, 20.0)).copy(warnings = listOf("No court")))
            DetectJson.mapper.writeValue(File(folder, "import-1.json"), ImportRecord("1", "result-1.json", DetectSettings(), emptyList()))
            DetectJson.mapper.writeValue(File(folder, "import-2.json"), ImportRecord("2", "result-2.json", DetectSettings(), emptyList()))

            assertEquals(listOf("No court"), DetectImportLab.latestImportWarnings(dir))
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
    fun `the import marks the server of the first clip with a detected server, and the score gives the next servers`() {
        val detected = mapOf("p1" to 1, "p2" to 1, "p3" to 1, "p4" to 2, "p5" to 2, "p6" to 2, "p7" to 2)

        val marks = DetectImport.serverMarks(twoGames, twoGamesScore, detected)

        assertEquals(mapOf("p1" to Outcome.P1), marks)
        assertEquals(listOf(1, 1, 1, 1, 2, 2, 2, 2), serversOf(twoGamesScore.copy(serverMarks = marks)))
    }

    @Test
    fun `a wrong detected server on the first clip does not give a wrong mark`() {
        val detected = mapOf("p0" to 2, "p1" to 1, "p2" to 1, "p3" to 1, "p4" to 2, "p5" to 2, "p6" to 2, "p7" to 2)

        assertEquals(mapOf("p0" to Outcome.P1), DetectImport.serverMarks(twoGames, twoGamesScore, detected))
    }

    @Test
    fun `the import writes no server mark when the score has one, or when the detection has no server`() {
        val marked = twoGamesScore.copy(serverMarks = mapOf("p4" to Outcome.P1))
        assertEquals(emptyMap(), DetectImport.serverMarks(twoGames, marked, mapOf("p0" to 1)))
        assertEquals(emptyMap(), DetectImport.serverMarks(twoGames, twoGamesScore, emptyMap()))
    }

    @Test
    fun `the server of a rally is the player of the project at the server end`() {
        val near = rally(10.0, 20.0).copy(p1Near = true, serverNear = true)
        val far = rally(10.0, 20.0).copy(p1Near = true, serverNear = false)
        val noEnd = rally(10.0, 20.0).copy(server = "P1")

        assertEquals(listOf(1, 2, 1), listOf(near, far, noEnd).map { DetectImport.serverPlayer(it, swapped = false) })
        assertEquals(listOf(2, 1, 2), listOf(near, far, noEnd).map { DetectImport.serverPlayer(it, swapped = true) })
        assertNull(DetectImport.serverPlayer(rally(10.0, 20.0), swapped = false))
    }

    @Test
    fun `apply writes one server mark, so the score has servers after the import`() {
        val dir = Files.createTempDirectory("detect-import").toFile()
        try {
            val file = File(File(dir, DetectImport.FOLDER).apply { mkdirs() }, "result-1.json")
            DetectJson.mapper.writeValue(file, result(
                rally(10.0, 20.0).copy(p1Near = true, serverNear = false),
                rally(30.0, 40.0).copy(p1Near = true, serverNear = false),
            ))

            DetectImport.apply(dir, file, DetectSettings())

            val points = EdlIO.readForProjectDir(dir.absolutePath).points
            val score = ScoreIO.readForProjectDir(dir.absolutePath)
            assertEquals(mapOf(points[0].id to Outcome.P2), score.serverMarks)
        } finally {
            dir.deleteRecursively()
        }
    }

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
    fun `apply writes the clips, the winners, and the record, and a second apply adds nothing`() {
        val dir = Files.createTempDirectory("detect-import").toFile()
        try {
            EdlIO.writeForProjectDir(dir.absolutePath, EdlV1(points = listOf(PointV1(id = "mine", startMs = 100_000, endMs = 110_000))))
            val file = File(File(dir, DetectImport.FOLDER).apply { mkdirs() }, "result-1.json")    // as the app keeps it
            DetectJson.mapper.writeValue(file, result(rally(10.0, 20.0, "P1"), rally(30.0, 40.0, "P2"), rally(101.0, 108.0)))

            val plan = DetectImport.apply(dir, file, DetectSettings())

            assertEquals(2, plan.rallyCount)
            assertEquals(1, plan.skippedCount)
            val points = EdlIO.readForProjectDir(dir.absolutePath).points
            assertEquals(listOf(10_000, 30_000, 100_000), points.map { it.startMs })
            val score = ScoreIO.readForProjectDir(dir.absolutePath)
            assertEquals(listOf(Outcome.P1, Outcome.P2), points.take(2).map { score.outcomeOf(it.id) })
            val records = File(dir, DetectImport.FOLDER).listFiles { f -> f.name.startsWith("import-") }!!
            assertEquals(1, records.size)
            // G11: the record names the clips that were there before the import, and each clip names its result.
            assertEquals(listOf("mine"), DetectJson.mapper.readValue(records[0], ImportRecord::class.java).existingPointIds)
            val detection = DetectImport.detectionsOfRecords(dir).getValue(points[0].id)
            assertEquals("result-1.json" to records[0].name, detection.resultFile to detection.importFile)

            assertEquals(0, DetectImport.apply(dir, file, DetectSettings()).points.size)
            assertEquals(3, EdlIO.readForProjectDir(dir.absolutePath).points.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `an import after a rallies-only import fills the clips that the user did not change`() {
        // A159 (the levels): Basic gives the rallies only; a Medium import later adds the winners and the servers to
        // those clips. A clip with an outcome of the user, or a reviewed clip, stays as it is.
        val dir = Files.createTempDirectory("detect-import").toFile()
        try {
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            val basic = File(folder, "result-1.json")
            DetectJson.mapper.writeValue(basic, result(
                rally(10.0, 20.0, null, null), rally(30.0, 40.0, null, null),
                rally(50.0, 60.0, null, null), rally(70.0, 80.0, null, null),
            ))
            DetectImport.apply(dir, basic, DetectSettings())
            val first = EdlIO.readForProjectDir(dir.absolutePath).points
            assertEquals(4, first.size)
            // The user sets a winner on the second clip and accepts the third clip in the review.
            val score = ScoreIO.readForProjectDir(dir.absolutePath)
            ScoreIO.writeForProjectDir(dir.absolutePath, score.copy(outcomes = score.outcomes + (first[1].id to Outcome.P2)))
            EdlIO.writeForProjectDir(dir.absolutePath, EdlV1(points = first.mapIndexed { i, p ->
                if (i == 2) p.copy(auto = p.auto!!.copy(checked = true)) else p
            }))
            File(folder, "import-19990101-000000.json").also { old ->
                folder.listFiles { f -> f.name.startsWith("import-") && f != old }!!.single().renameTo(old)
            }

            val medium = File(folder, "result-2.json")
            DetectJson.mapper.writeValue(medium, result(
                rally(10.2, 20.1, "P1").copy(p1Near = true, serverNear = true),
                rally(30.0, 40.0, "P1").copy(p1Near = true, serverNear = false),
                rally(50.0, 60.0, "P1").copy(p1Near = true, serverNear = true),
                rally(70.0, 80.0, "P2").copy(p1Near = true, serverNear = false),
                rally(90.0, 95.0, "P1").copy(p1Near = true, serverNear = true),
            ))
            val plan = DetectImport.apply(dir, medium, DetectSettings())

            val points = EdlIO.readForProjectDir(dir.absolutePath).points
            assertEquals(listOf(10_000, 30_000, 50_000, 70_000, 90_000), points.map { it.startMs })
            assertEquals(first.map { it.id }, points.take(4).map { it.id })
            assertEquals(20_000, points[0].endMs)                          // the limits of the clip stay
            val after = ScoreIO.readForProjectDir(dir.absolutePath)
            assertEquals(listOf(Outcome.P1, Outcome.P2, Outcome.NONE, Outcome.P2, Outcome.P1), points.map { after.outcomeOf(it.id) })
            assertEquals(90, points[0].auto?.winnerPercent)
            assertEquals(1, points[0].auto?.nearPlayer)
            assertNull(points[2].auto?.winnerPercent)                      // the reviewed clip
            assertTrue(points[2].auto!!.checked)
            assertEquals(1, plan.rallyCount)
            assertEquals(2, plan.updatedCount)
            assertEquals(2, plan.skippedCount)
            assertEquals(1, after.serverMarks.size)
            // The review window shows the rally of the second import on an updated clip.
            assertEquals("result-2.json", DetectImport.detectionsOfRecords(dir).getValue(points[0].id).resultFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a second import of a result with winners updates nothing`() {
        val first = DetectImport.plan(result(rally(10.0, 20.0, "P1")), emptyList(), false, DetectSettings(), ids)
        val again = DetectImport.plan(result(rally(10.0, 20.0, "P2")), first.points, false, DetectSettings(), ids)
        assertEquals(0, again.updatedCount)
        assertEquals(SkipReason.OVERLAP, again.rows.single().skipped)
    }

    @Test
    fun `an updated clip gets the fault clip of its rally in advanced mode when the time before it is free`() {
        val basic = DetectImport.plan(result(rally(30.0, 40.0, null, null)), emptyList(), true, DetectSettings(), ids)
        val clip = basic.points.single()
        val plan = DetectImport.plan(
            result(rally(30.0, 40.0, "P1", fault = 20.0).copy(p1Near = true)), basic.points, true,
            DetectSettings(advancedFaults = true), ids, upgradable = setOf(clip.id),
        )
        assertEquals(clip.id, plan.updated.single().id)
        assertEquals(Outcome.P1, plan.outcomes[clip.id])
        val fault = plan.points.single()
        assertEquals(AutoKind.FAULT, fault.auto?.kind)
        assertEquals(19_000 to 22_500, fault.startMs to fault.endMs)
        assertEquals(fault.id, plan.rows.single().faultPointId)
    }

    @Test
    fun `the level gives the ball pass, and a settings file of before gets the level of its ball pass`() {
        // A159: Basic has no ball stage; Medium and Advanced are the full run.
        assertEquals(DetectLevel.BASIC, DetectSettings(ballPass = false).effectiveLevel)
        assertEquals(DetectLevel.MEDIUM, DetectSettings().effectiveLevel)
        val advanced = DetectSettings(ballPass = false, level = DetectLevel.ADVANCED).normalized()
        assertEquals(DetectLevel.ADVANCED to true, advanced.level to advanced.ballPass)
        val basic = DetectSettings(level = DetectLevel.BASIC).normalized()
        assertEquals(false, basic.ballPass)
        val text = DetectJson.mapper.writeValueAsString(basic)
        assertTrue("effectiveLevel" !in text, text)
        assertEquals(basic, DetectJson.mapper.readValue(text, DetectSettings::class.java))
        assertEquals(DetectLevel.ADVANCED, DetectLevel.ofResult(mapOf("ballPass" to true, "level" to "advanced")))
        assertEquals(DetectLevel.BASIC, DetectLevel.ofResult(mapOf("ballPass" to false)))
        assertEquals(DetectLevel.MEDIUM, DetectLevel.ofResult(emptyMap()))
    }

    @Test
    fun `the detection of a clip has the level of the run of its result`() {
        val dir = Files.createTempDirectory("detect-import").toFile()
        try {
            val file = File(File(dir, DetectImport.FOLDER).apply { mkdirs() }, "result-1.json")
            DetectJson.mapper.writeValue(file, result(rally(10.0, 20.0)).copy(settings = mapOf("ballPass" to true, "level" to "advanced")))
            DetectImport.apply(dir, file, DetectSettings())
            val id = EdlIO.readForProjectDir(dir.absolutePath).points.single().id
            assertEquals(DetectLevel.ADVANCED, DetectImport.detectionsOfRecords(dir).getValue(id).level)
        } finally {
            dir.deleteRecursively()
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

    @Test
    fun `Medium and Advanced are always Precise, and Basic is Rough by default`() {
        assertEquals(DetectMode.ROUGH to false, DetectSettings(level = DetectLevel.BASIC).normalized().let { it.mode to it.ballPass })
        assertEquals(DetectMode.PRECISE to true, DetectSettings(level = DetectLevel.BASIC, mode = DetectMode.PRECISE).normalized().let { it.mode to it.ballPass })
        assertEquals(DetectMode.PRECISE, DetectSettings(level = DetectLevel.MEDIUM, mode = DetectMode.ROUGH).normalized().mode)
        assertEquals(DetectMode.ROUGH, DetectSettings(ballPass = false).effectiveMode)        // a settings file of before
    }
}
