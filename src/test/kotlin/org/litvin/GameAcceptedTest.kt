package org.litvin

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.KotlinModule
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.points.components.PointsDispatcher
import org.litvin.points.reviewed
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The manager (2026-12-30): the mark "accepted with its game" ([AutoMarkV1.gameAccepted]) of the points of a game that
 * fits the score. The project file keeps it, a file with no field is as before, and the released app 2.1.0 opens a
 * file with the field.
 */
class GameAcceptedTest {
    private fun point(id: String, start: Int, mark: AutoMarkV1?) = PointV1(id = id, startMs = start, endMs = start + 5_000, auto = mark)

    private fun <T> inTempDir(block: (File) -> T): T {
        val dir = Files.createTempDirectory("game-accepted").toFile()
        try {
            return block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the project file keeps the mark, and writes the field only when it is true`() = inTempDir { dir ->
        val edl = EdlV1(
            listOf(
                point("a", 0, AutoMarkV1(AutoKind.RALLY, 80, checked = false, nearPlayer = 1, gameAccepted = true)),
                point("b", 10_000, AutoMarkV1(AutoKind.RALLY, 70)),
                point("c", 20_000, AutoMarkV1(AutoKind.RALLY, 90, checked = true)),
            ),
            1,
        )
        EdlIO.writeForProjectDir(dir.absolutePath, edl)
        val text = File(EdlIO.edlFilePath(dir.absolutePath)).readText()
        assertEquals(1, Regex("\"gameAccepted\"").findAll(text).count(), text)
        val read = EdlIO.readForProjectDir(dir.absolutePath).points.associateBy { it.id }
        assertTrue(read.getValue("a").auto!!.gameAccepted)
        assertFalse(read.getValue("a").auto!!.checked, "the lab truth stays: the user did not check it")
        assertFalse(read.getValue("b").auto!!.gameAccepted)
        assertEquals(listOf(true, false, true), listOf("a", "b", "c").map { read.getValue(it).auto!!.reviewed })
    }

    @Test
    fun `an old project with no field opens as before`() = inTempDir { dir ->
        File(EdlIO.edlFilePath(dir.absolutePath)).writeText(
            """{"version":1,"points":[{"id":"a","startMs":0,"endMs":5000,"auto":{"kind":"RALLY","winnerPercent":80,"checked":false}},""" +
                """{"id":"b","startMs":9000,"endMs":14000,"auto":{"kind":"RALLY","checked":true}}]}""",
        )
        val read = EdlIO.readForProjectDir(dir.absolutePath).points
        assertEquals(listOf(false, false), read.map { it.auto!!.gameAccepted })
        assertEquals(listOf(false, true), read.map { it.auto!!.reviewed })
    }

    /** The mark of the released app 2.1.0 (tag v2.1.0, EdlIO.kt): no gameAccepted field. */
    private data class AutoMark210(
        val kind: AutoKind = AutoKind.RALLY,
        val winnerPercent: Int? = null,
        val checked: Boolean = false,
        val nearPlayer: Int? = null,
    )

    @Test
    fun `the released app 2_1_0 opens a project with the field and ignores the field`() = inTempDir { dir ->
        EdlIO.writeForProjectDir(dir.absolutePath, EdlV1(listOf(point("a", 0, AutoMarkV1(winnerPercent = 75, nearPlayer = 2, gameAccepted = true))), 1))
        // The reader of 2.1.0 (EdlIO.mapper at tag v2.1.0): the Kotlin module, and no failure on an unknown field
        val mapper210 = ObjectMapper()
            .registerModule(KotlinModule.Builder().build())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE, true)
        val tree = mapper210.readTree(File(EdlIO.edlFilePath(dir.absolutePath)))
        val mark = mapper210.treeToValue(tree["points"][0]["auto"], AutoMark210::class.java)
        assertEquals(AutoMark210(AutoKind.RALLY, 75, checked = false, nearPlayer = 2), mark)
        // The reader of today also opens a file with a field that it does not know
        val future = File(EdlIO.edlFilePath(dir.absolutePath)).readText().replace("\"gameAccepted\"", "\"someLaterField\"")
        File(EdlIO.edlFilePath(dir.absolutePath)).writeText(future)
        assertFalse(EdlIO.readForProjectDir(dir.absolutePath).points.single().auto!!.gameAccepted)
    }

    @Test
    fun `the dispatcher sets the mark only on automatic points that the user did not check`() {
        val d = PointsDispatcher()
        d.setPoints(
            listOf(
                point("a", 0, AutoMarkV1()),
                point("b", 10_000, AutoMarkV1(checked = true)),
                point("c", 20_000, null),
                point("d", 30_000, AutoMarkV1()),
            ),
        )
        var changes = 0
        d.onPointsChanged = { changes++ }
        assertEquals(setOf("a"), d.setGameAccepted(setOf("a", "b", "c"), true))
        assertEquals(1, changes)
        assertEquals(emptySet(), d.setGameAccepted(setOf("a"), true), "no change: no event")
        assertEquals(1, changes)
        val now = d.getCompletedPoints().associateBy { it.id }
        assertTrue(now.getValue("a").auto!!.gameAccepted)
        assertFalse(now.getValue("a").auto!!.checked)
        assertFalse(now.getValue("b").auto!!.gameAccepted)
        assertFalse(now.getValue("d").auto!!.gameAccepted)
        assertEquals(setOf("a"), d.setGameAccepted(setOf("a", "d"), false))
        assertFalse(d.getCompletedPoints().first { it.id == "a" }.auto!!.gameAccepted)
    }
}
