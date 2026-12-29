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

    /** The gap items are off in the release ([GapItems.enabled]); the tests of their code turn them on. */
    @org.junit.jupiter.api.BeforeEach
    fun gapItemsOn() {
        GapItems.enabled = true
    }

    @org.junit.jupiter.api.AfterEach
    fun gapItemsOff() {
        GapItems.enabled = false
    }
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
    fun `winners off gives clips with no winner`() {
        val plan = DetectImport.plan(result(rally(10.0, 20.0)), emptyList(), advanced = false, DetectSettings(addWinners = false), ids)

        // A197 window check: no outcome is written for a clip with no winner; the score reads it as NONE
        assertEquals(emptyMap(), plan.outcomes)
        assertEquals(1, plan.points.size)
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

        assertEquals(listOf(Outcome.P2, Outcome.P1, null), plan.points.map { plan.outcomes[it.id] })
    }

    @Test
    fun `a rally that is not fully inside the trim is skipped`() {
        val detected = result(rally(10.0, 20.0), rally(30.0, 40.0), rally(55.0, 65.0))
        val plan = DetectImport.plan(detected, emptyList(), advanced = false, DetectSettings(), ids, rangeMs = 25_000L..60_000L)

        assertEquals(listOf(30_000), plan.points.map { it.startMs })
        assertEquals(listOf(SkipReason.OUTSIDE_TRIM, null, SkipReason.OUTSIDE_TRIM), plan.rows.map { it.skipped })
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
    fun `the warnings come from the result of the newest import`() {
        val dir = Files.createTempDirectory("detect-warn").toFile()
        try {
            assertEquals(emptyList(), DetectImport.latestImportWarnings(dir))
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            DetectJson.mapper.writeValue(File(folder, "result-1.json"), result(rally(10.0, 20.0)).copy(warnings = listOf("old")))
            DetectJson.mapper.writeValue(File(folder, "result-2.json"), result(rally(10.0, 20.0)).copy(warnings = listOf("No court")))
            DetectJson.mapper.writeValue(File(folder, "import-1.json"), ImportRecord("1", "result-1.json", DetectSettings(), emptyList()))
            DetectJson.mapper.writeValue(File(folder, "import-2.json"), ImportRecord("2", "result-2.json", DetectSettings(), emptyList()))

            assertEquals(listOf("No court"), DetectImport.latestImportWarnings(dir))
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
        // Step 4 (auto-detect): only the paid app reads an Advanced result as Advanced; the free app reads it as Basic
        val paid = System.getProperty(org.litvin.shared.util.Edition.PROPERTY)
        System.setProperty(org.litvin.shared.util.Edition.PROPERTY, "true")
        try {
            val file = File(File(dir, DetectImport.FOLDER).apply { mkdirs() }, "result-1.json")
            DetectJson.mapper.writeValue(file, result(rally(10.0, 20.0)).copy(settings = mapOf("ballPass" to true, "level" to "advanced")))
            DetectImport.apply(dir, file, DetectSettings())
            val id = EdlIO.readForProjectDir(dir.absolutePath).points.single().id
            assertEquals(DetectLevel.ADVANCED, DetectImport.detectionsOfRecords(dir).getValue(id).level)
            System.setProperty(org.litvin.shared.util.Edition.PROPERTY, "false")
            assertEquals(DetectLevel.BASIC, DetectImport.detectionsOfRecords(dir).getValue(id).level)
        } finally {
            dir.deleteRecursively()
            if (paid == null) System.clearProperty(org.litvin.shared.util.Edition.PROPERTY) else System.setProperty(org.litvin.shared.util.Edition.PROPERTY, paid)
        }
    }

    @Test
    fun `Medium and Advanced are always Precise, and Basic is Rough by default`() {
        assertEquals(DetectMode.ROUGH to false, DetectSettings(level = DetectLevel.BASIC).normalized().let { it.mode to it.ballPass })
        assertEquals(DetectMode.PRECISE to true, DetectSettings(level = DetectLevel.BASIC, mode = DetectMode.PRECISE).normalized().let { it.mode to it.ballPass })
        assertEquals(DetectMode.PRECISE, DetectSettings(level = DetectLevel.MEDIUM, mode = DetectMode.ROUGH).normalized().mode)
        assertEquals(DetectMode.ROUGH, DetectSettings(ballPass = false).effectiveMode)        // a settings file of before
    }

    // ---- A197 item 32: the server end and side of the Rough runner, and its removed rows ----

    private fun roughResult(vararg rallies: DetectedRally, removed: List<RemovedRow> = emptyList()) = DetectResult(
        videoSeconds = 600, rallies = rallies.toList(), removedRows = removed,
        settings = mapOf("level" to "basic", "mode" to "rough", "ballPass" to false),
    )

    @Test
    fun `a Rough result keeps the server end and the serve side of each row, and its clips stay upgradable`() {
        val row = DetectedRally(start = 10.0, end = 20.0, prob = 0.9, serverNear = true, serveSide = "ad", serveSure = true)
        val read = DetectImport.importRallies(roughResult(row)).single()
        assertEquals(Triple(true, "ad", true), Triple(read.serverNear, read.serveSide, read.serveSure))
        // The server end alone does not give a server player (the release has no near player)
        assertNull(DetectImport.serverPlayer(read, swapped = false))
        val point = PointV1(id = "p", startMs = 10_000, endMs = 20_000, auto = org.litvin.points.AutoMarkV1(AutoKind.RALLY))
        val detection = PointDetection(read, swapped = false, level = DetectLevel.BASIC)
        assertEquals(setOf("p"), DetectImport.upgradableClips(listOf(point), ScoreV1(), mapOf("p" to detection)))
        // A Medium row with the server end is not a rallies-only row
        assertEquals(emptySet(), DetectImport.upgradableClips(listOf(point), ScoreV1(), mapOf("p" to detection.copy(level = DetectLevel.MEDIUM))))
    }

    @Test
    fun `a removed row becomes a declined clip between the clips, and not over a clip, out of the range, or twice`() {
        val removed = listOf(
            RemovedRow(start = 22.0, end = 27.0, prob = 0.6, reason = "fault", next = 1),       // between the two rallies
            RemovedRow(start = 9.0, end = 12.0, prob = 0.5, reason = "fault", next = 0),        // over the first rally
            RemovedRow(start = 500.0, end = 505.0, prob = 0.5, reason = "fault"),               // out of the range
        )
        val result = roughResult(DetectedRally(start = 10.0, end = 20.0), DetectedRally(start = 30.0, end = 40.0), removed = removed)
        val settings = DetectSettings(padBeforeMs = 2_000, padAfterMs = 2_000)
        val plan = DetectImport.plan(result, emptyList(), advanced = false, settings, ids, rangeMs = 0L..400_000L)
        // The rallies are 8-22 s and 28-42 s; the removed row gets 22-28 s (its padding stops at the clips)
        assertEquals(listOf(8_000 to 22_000, 28_000 to 42_000), plan.points.map { it.startMs to it.endMs })
        val clip = plan.removed.single()
        assertEquals(22_000 to 28_000, clip.pointStartMs to clip.pointEndMs)
        assertEquals(Triple("fault", DeclinedPoint.REMOVED_BY_RULE, true), Triple(clip.reason, clip.removedBy, clip.openRemoved))
        assertEquals(Triple(22.0, 27.0, 0.6), Triple(clip.rallyStart, clip.rallyEnd, clip.rallyProb))
        assertEquals(listOf(ImportRow(0, pointId = clip.pointId)), plan.removedRows)
        // A second import: the declined clip is there, so no second record
        val again = DetectImport.plan(result, plan.points, advanced = false, settings, ids, rangeMs = 0L..400_000L, declined = plan.removed)
        assertEquals(emptyList(), again.removed)
    }

    @Test
    fun `the gap items come from the rows of the run, inside the range, and a second import adds none at an item`() {
        // Inner gaps 10, 10, 10 and 70 s (median 10 s): the 70 s gap is an item; the start edge (10 s) is not; the end
        // edge goes to the range end (160-300 s)
        val rallies = listOf(10 to 20, 30 to 40, 50 to 60, 70 to 80, 150 to 160).map { (a, b) -> DetectedRally(start = a.toDouble(), end = b.toDouble()) }
        val fault = RemovedRow(start = 100.0, end = 105.0, prob = 0.6, reason = "fault", next = 4)
        val result = roughResult(*rallies.toTypedArray(), removed = listOf(fault))
        val plan = DetectImport.plan(result, emptyList(), advanced = false, DetectSettings(), ids, rangeMs = 0L..300_000L)
        assertEquals(listOf(80_000 to 150_000, 160_000 to 300_000), plan.gapItems.map { it.pointStartMs to it.pointEndMs })
        plan.gapItems.forEach { item ->
            assertEquals(Triple(DeclinedPoint.REASON_GAP, DeclinedPoint.REMOVED_BY_RULE, true), Triple(item.reason, item.removedBy, item.openRemoved))
            assertTrue(item.gapItem)
        }
        // A second import: no new item at an item; a gap item does not block the fault row in its gap
        val again = DetectImport.plan(result, plan.points, advanced = false, DetectSettings(), ids, rangeMs = 0L..300_000L, declined = plan.gapItems)
        assertEquals(emptyList(), again.gapItems)
        assertEquals(listOf(100_000), again.removed.map { (it.rallyStart!! * 1000).toInt() })
    }

    @Test
    fun `a gap item does not cross a file boundary, and the edges of each file are gaps`() {
        // File 1: 0-100 s with rows 10-20, 30-40, 50-60 (median 10 s); file 2: 100-300 s with the row 200-210
        val result = roughResult(
            DetectedRally(start = 10.0, end = 20.0), DetectedRally(start = 30.0, end = 40.0),
            DetectedRally(start = 50.0, end = 60.0), DetectedRally(start = 200.0, end = 210.0),
        ).copy(videoSeconds = 300, parts = listOf(ResultPart("a.mp4", 0L, 100_000L), ResultPart("b.mp4", 100_000L, 200_000L)))
        val plan = DetectImport.plan(result, emptyList(), advanced = false, DetectSettings(), ids)
        assertEquals(
            listOf(60_000 to 100_000, 100_000 to 200_000, 210_000 to 300_000),
            plan.gapItems.map { it.pointStartMs to it.pointEndMs },
        )
    }

    @Test
    fun `apply records the removed rows as declined clips, and a clip that the user brings back has its row`() {
        val dir = Files.createTempDirectory("detect-import").toFile()
        try {
            val file = File(File(dir, DetectImport.FOLDER).apply { mkdirs() }, "result-1.json")
            DetectJson.mapper.writeValue(file, roughResult(
                DetectedRally(start = 10.0, end = 20.0), DetectedRally(start = 30.0, end = 40.0),
                removed = listOf(RemovedRow(start = 22.0, end = 27.0, prob = 0.6, reason = "fault", next = 1)),
            ))

            DetectImport.apply(dir, file, DetectSettings())

            val declined = DetectDeclined.read(dir).single { !it.gapItem }
            val record = File(dir, DetectImport.FOLDER).listFiles { f -> f.name.startsWith("import-") }!!.single()
            assertEquals("result-1.json" to record.name, declined.resultFile to declined.importFile)
            assertTrue(declined.openRemoved)
            assertEquals(2, EdlIO.readForProjectDir(dir.absolutePath).points.size)       // not a point of the project
            val detection = DetectImport.detectionsOfRecords(dir).getValue(declined.pointId)
            assertEquals(22.0 to 27.0, detection.rally.start to detection.rally.end)
            // The gap item of the run (40-600 s), and the rule in the record
            val gap = DetectDeclined.read(dir).single { it.gapItem }
            assertEquals(Triple(40_000, 600_000, "result-1.json"), Triple(gap.pointStartMs, gap.pointEndMs, gap.resultFile))
            assertTrue(DetectImport.hasGapItems(dir))
            DetectImport.apply(dir, file, DetectSettings())                               // a second import adds nothing
            assertEquals(2, DetectDeclined.read(dir).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `with the gap items off, the import makes no gap record and no gap rule, and the fault rows stay`() {
        GapItems.enabled = false
        val dir = Files.createTempDirectory("detect-import").toFile()
        try {
            val file = File(File(dir, DetectImport.FOLDER).apply { mkdirs() }, "result-1.json")
            DetectJson.mapper.writeValue(file, roughResult(
                DetectedRally(start = 10.0, end = 20.0), DetectedRally(start = 30.0, end = 40.0),
                removed = listOf(RemovedRow(start = 22.0, end = 27.0, prob = 0.6, reason = "fault", next = 1)),
            ))
            val plan = DetectImport.apply(dir, file, DetectSettings())
            assertEquals(emptyList(), plan.gapItems)
            assertEquals(listOf(22_000), DetectDeclined.read(dir).map { it.pointStartMs })   // the fault row only
            assertTrue(DetectDeclined.read(dir).none { it.gapItem })
            assertTrue(!DetectImport.hasGapItems(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the settings file of the app does not keep the match format, and an old file with a format still loads`() {
        val root = Files.createTempDirectory("detect-format").toFile()
        try {
            DetectSettings.save(root, DetectSettings(format = "doubles", court = listOf(listOf(1.0, 2.0))))
            assertEquals(null to null, DetectSettings.load(root).let { it.format to it.court })
            // An old file with a format loads; the wizard does not use that format (only the choice of the players step)
            File(root, DetectSettings.FILE_NAME).writeText("""{"padBeforeMs":1000,"format":"doubles"}""")
            assertEquals(1000, DetectSettings.load(root).padBeforeMs)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `the singles or doubles choice is saved in the project, and a project of before has none`() {
        val dir = Files.createTempDirectory("format-choice").toFile()
        try {
            assertNull(MatchFormatChoice.read(dir))                                         // a project of before: the user picks
            MatchFormatChoice.write(dir, DetectSettings.FORMAT_DOUBLES)
            assertEquals("doubles", MatchFormatChoice.read(dir))
            MatchFormatChoice.write(dir, DetectSettings.FORMAT_SINGLES)
            assertEquals("singles", MatchFormatChoice.read(dir))
            File(File(dir, DetectImport.FOLDER), MatchFormatChoice.FILE_NAME).writeText("""{"format":"mixed"}""")
            assertNull(MatchFormatChoice.read(dir))                                         // not a known format
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the result file has the match format of the run, and a mismatch is a seen format that is not the chosen one`() {
        val json = """{"version":2,"rallies":[],"format":{"chosen":"singles","seen":"doubles","share":0.8,"rows":40}}"""
        val format = assertNotNull(DetectJson.mapper.readValue(json, DetectResult::class.java).format)
        assertEquals(ResultFormat("singles", "doubles", 0.8, 40), format)
        assertTrue(format.mismatch)
        assertTrue(!format.copy(seen = "singles").mismatch)
        assertTrue(!format.copy(seen = null).mismatch)
        assertNull(DetectJson.mapper.readValue("""{"version":2,"rallies":[]}""", DetectResult::class.java).format)
        // A short run: fewer than 10 checked rows, so the runner does not know the format (seen null)
        val short = """{"version":2,"rallies":[],"format":{"chosen":"doubles","seen":null,"share":0.5,"rows":4}}"""
        val unknown = assertNotNull(DetectJson.mapper.readValue(short, DetectResult::class.java).format)
        assertEquals(ResultFormat("doubles", null, 0.5, 4), unknown)
        assertTrue(!unknown.mismatch)
    }
}
