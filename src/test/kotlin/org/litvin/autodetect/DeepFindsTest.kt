package org.litvin.autodetect

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** B-83: the deep search setting of a project and the rules of its finds in the review. */
class DeepFindsTest {
    @Test
    fun `the setting is off for a project of before, and it is saved in the project, not in the app file`(@TempDir dir: File) {
        val project = File(dir, "project")
        assertFalse(DeepSearchChoice.read(project))
        DeepSearchChoice.write(project, true)
        assertTrue(DeepSearchChoice.read(project))
        assertTrue(File(project, "${DetectImport.FOLDER}/${DeepSearchChoice.FILE_NAME}").isFile)
        DeepSearchChoice.write(project, false)
        assertFalse(DeepSearchChoice.read(project))
        File(project, "${DetectImport.FOLDER}/${DeepSearchChoice.FILE_NAME}").writeText("not json")
        assertFalse(DeepSearchChoice.read(project))
        // the app file keeps no project setting
        val app = File(dir, "app").apply { mkdirs() }
        DetectSettings.save(app, DetectSettings(deepSearch = true))
        assertFalse(DetectSettings.load(app).deepSearch)
        // a settings file of before has no key: off
        File(app, DetectSettings.FILE_NAME).writeText("""{"ballPass":false,"padBeforeMs":500}""")
        assertFalse(DetectSettings.load(app).deepSearch)
        assertFalse(DetectSettings().deepSearch)
    }

    @Test
    fun `the start of a found point is the toss - 0,56 s - 1,0 s`() {
        assertEquals(100.0 - 0.56 - 1.0, DeepFinds.pointStart(100.0), 1e-12)
    }

    @Test
    fun `a find shows only where no row, point or other candidate is`() {
        val finds = listOf(DeepFind(25.0, 29.0), DeepFind(44.0, 48.0), DeepFind(70.0, 68.0), DeepFind(1.0, 5.0))
        val shown = DeepFinds.candidates(finds, listOf(40_000L..50_000L))
        // 44 s overlaps the blocked time; 70 s ends before its start; 1 s starts at 0 (not below)
        assertEquals(listOf(0L to 5_000L, 23_440L to 29_000L), shown.map { it.startMs to it.endMs })
        assertEquals("cand:deep:25000", shown[1].id)
        assertEquals(emptyList<DeepFinds.Candidate>(), DeepFinds.candidates(emptyList(), emptyList()))
    }

    @Test
    fun `a find joined to an R1 row is found by the times of that row`() {
        val finds = listOf(DeepFind(41.0, 50.0, r1Start = 42.0, r1End = 47.0), DeepFind(80.0, 90.0))
        assertEquals(41.0, DeepFinds.joined(finds, 42_000, 47_000)?.toss)
        assertNull(DeepFinds.joined(finds, 47_000, 60_000))
        assertNull(DeepFinds.joined(finds, 78_000, 85_000))                                  // no R1 row: not joined
    }

    @Test
    fun `a point made from a sure find has its serve, other records give none`() {
        val made = DeclinedPoint(pointId = "cand-1", pointStartMs = 22_440, pointEndMs = 29_000, rallyStart = 22.44, rallyEnd = 29.0,
            reason = DeclinedPoint.REASON_CANDIDATE, removedBy = DeclinedPoint.REMOVED_BY_RULE, kept = true, addedId = "p1",
            serverNear = false, serveSide = "ad")
        val detections = DetectImport.deepDetections(listOf(made, made.copy(pointId = "cand-2", addedId = null),
            made.copy(pointId = "cand-3", addedId = "p3", serverNear = null, serveSide = null)))
        assertEquals(setOf("p1"), detections.keys)
        val rally = detections.getValue("p1").rally
        assertEquals(Triple(false, "ad", true), Triple(rally.serverNear, rally.serveSide, rally.serveSure))
        assertEquals(22.44, rally.start, 1e-9)
        assertNull(made.copy(reason = null).deepDetection())
    }

    @Test
    fun `the result file keeps the record of the deep search`(@TempDir dir: File) {
        val file = File(dir, "r.json")
        file.writeText("""{"version":2,"deepSearch":{"ran":true,"engine":"e1","gaps":3,"finds":[{"toss":12.5,"end":20.0,"serverNear":true,"serveSide":"deuce","serveSure":true}]}}""")
        val read = DetectResult.read(file)
        assertEquals(true, read.deepSearch?.ran)
        assertEquals(DeepFind(12.5, 20.0, true, "deuce", true), read.deepSearch?.finds?.single())
        file.writeText("""{"version":2}""")
        assertNull(DetectResult.read(file).deepSearch)
    }
}
