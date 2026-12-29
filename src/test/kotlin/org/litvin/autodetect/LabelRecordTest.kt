package org.litvin.autodetect

import org.junit.jupiter.api.Test
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A197 item 31: the rows, the file and the switch of the hidden label mode ([LabelRecord], [LabelMode]). */
class LabelRecordTest {
    private fun auto(id: String, startS: Int, endS: Int) =
        PointV1(id = id, startMs = startS * 1000, endMs = endS * 1000, auto = AutoMarkV1(AutoKind.RALLY, null, false))

    private fun manual(id: String, startS: Int, endS: Int) = PointV1(id = id, startMs = startS * 1000, endMs = endS * 1000)

    @Test
    fun `a gap is long over 1,5 x the match median and over 20 s, and the start and the end of the video are rows`() {
        // Gaps 10, 10, 10, 16, 40 s: median 10 s. 16 s is over 1.5 x but not over 20 s; 40 s is a long gap.
        val points = listOf(auto("a", 5, 15), auto("b", 25, 35), auto("c", 45, 55), auto("d", 65, 75), auto("e", 91, 100), auto("f", 140, 150))
        val rows = LabelRecord.rows(points, 600_000L, null)
        assertEquals(listOf("start:|a", "long:e|f", "end:f|"), rows.map { it.key })
        assertEquals(listOf(0L to 5_000L, 100_000L to 140_000L, 150_000L to 600_000L), rows.map { it.startMs to it.endMs })
        assertTrue(rows.all { it.state == LabelItem.STATE_OPEN })
        // A point that the user added does not split a gap, and the video length 0 (not known yet) gives no end row.
        assertEquals(listOf("start:|a", "long:e|f"), LabelRecord.rows(points + manual("m", 110, 120), 0L, null).map { it.key })
        // No automatic point: one row over the whole video.
        assertEquals(listOf("start:|"), LabelRecord.rows(listOf(manual("m", 10, 20)), 60_000L, null).map { it.key })
    }

    @Test
    fun `with a match range the rows use only the time inside it (F5)`() {
        // The range 30-500 s of a 600 s video; the points of the run are inside it
        val points = listOf(auto("a", 40, 50), auto("b", 60, 70), auto("c", 80, 90))
        val prob = MutableList<Double?>(600) { 0.0 }
        prob[10] = 0.2; prob[11] = 0.2                       // 10-12 s: before the range
        prob[29] = 0.2; prob[30] = 0.2; prob[31] = 0.2       // 29-32 s: across the range start, cut to 30-32 s
        prob[520] = 0.2; prob[521] = 0.2                     // after the range
        val curve = ResultCurve(1.0, listOf(CurvePart(0L, prob)))
        val rows = LabelRecord.rows(points, 600_000L, curve, 30_000L..500_000L)
        assertEquals(
            listOf("weak:29" to (30_000L to 32_000L), "start:|a" to (30_000L to 40_000L), "end:c|" to (90_000L to 500_000L)),
            rows.map { it.key to (it.startMs to it.endMs) },
        )
        // A point that starts at the range start gives no start row; no automatic point: one row over the range
        assertEquals(listOf("end:c|"), LabelRecord.rows(listOf(auto("a", 30, 50), auto("c", 80, 90)), 600_000L, null, 30_000L..500_000L).map { it.key })
        assertEquals(listOf(30_000L to 500_000L), LabelRecord.rows(emptyList(), 600_000L, null, 30_000L..500_000L).map { it.startMs to it.endMs })
        // A range run (S5, 628de0c2): the curve starts at the read window (the range start minus a margin), so prob[i]
        // is the second offset + i. A weak place in the margin (25-27 s) is outside the range; one at 33-35 s stays.
        val window = MutableList<Double?>(80) { 0.0 }.apply { this[0] = 0.2; this[1] = 0.2; this[8] = 0.2; this[9] = 0.2 }
        val read = ResultCurve(1.0, listOf(CurvePart(25_000L, window)))
        assertEquals(listOf("weak:33" to (33_000L to 35_000L)), LabelRecord.rows(points, 600_000L, read, 30_000L..500_000L)
            .filter { it.kind == LabelItem.KIND_WEAK }.map { it.key to (it.startMs to it.endMs) })
        // A range end after the video end stops at the video end
        assertEquals(600_000L, LabelRecord.rows(points, 600_000L, null, 30_000L..900_000L).last().endMs)
    }

    @Test
    fun `a weak place starts at 0,15, goes on while 0,10 or more, and must touch no point`() {
        val prob = MutableList<Double?>(60) { 0.0 }
        prob[10] = 0.12; prob[11] = 0.2; prob[12] = 0.11; prob[13] = 0.05   // 10-13 s: one weak place
        prob[20] = 0.3                                                         // inside the point 19-25 s
        prob[30] = 0.12; prob[31] = null                                       // under 0.15: none
        val curve = ResultCurve(1.0, listOf(CurvePart(0L, prob.subList(0, 30)), CurvePart(30_000L, listOf(0.0, 0.5, 0.4))))
        val weak = LabelRecord.weak(listOf(auto("a", 19, 25)), curve)
        assertEquals(listOf("weak:10" to (10_000L to 13_000L), "weak:31" to (31_000L to 33_000L)), weak.map { it.key to (it.startMs to it.endMs) })
    }

    @Test
    fun `the curve of a real result json gives the weak places, with a null second skipped`() {
        // The shape of OnnxRoughRunner.curveJson (S5, 45ede939): a NaN second is null.
        val text = "{\"curve\": {\"stepS\": 1.0, \"parts\": [{\"offsetMs\": 30000, \"prob\": [0.0, null, 0.2, 0.12, 0.0, null]}]}}"
        val result = DetectJson.mapper.readValue(text, DetectResult::class.java)
        val weak = LabelRecord.weak(emptyList(), result.curve)
        assertEquals(listOf("weak:32" to (32_000L to 34_000L)), weak.map { it.key to (it.startMs to it.endMs) })
    }

    @Test
    fun `the saved states stay, an old item stays in the file, and the file is complete only with no open row and no unchecked point`() {
        val dir = Files.createTempDirectory("label-record").toFile()
        try {
            assertNull(LabelRecord.read(dir))
            val rows = listOf(LabelItem("start:|a", "start", 0, 5_000), LabelItem("long:b|c", "long", 50_000, 90_000))
            val first = LabelRecord.merge(LabelFile(items = listOf(LabelItem("weak:7", "weak", 7_000, 8_000, LabelItem.STATE_CLOSED))), rows, allChecked = true)
            assertFalse(first.first.complete)
            assertEquals(listOf("start:|a", "weak:7", "long:b|c"), first.first.items.map { it.key })
            var file = LabelRecord.setState(first.first, "start:|a", LabelItem.STATE_CLOSED, emptyList())
            file = LabelRecord.setState(file, "long:b|c", LabelItem.STATE_ADDED, listOf("new0"))
            LabelRecord.write(dir, file)
            val read = assertNotNull(LabelRecord.read(dir))
            val (merged, current) = LabelRecord.merge(read, rows, allChecked = true)
            assertEquals(listOf(LabelItem.STATE_CLOSED, LabelItem.STATE_ADDED), current.map { it.state })
            assertEquals(listOf("new0"), current[1].pointIds)
            assertTrue(merged.complete)
            assertNotNull(merged.completed)
            assertFalse(LabelRecord.merge(read, rows, allChecked = false).first.complete)
            assertTrue(LabelRecord.file(dir).readText().contains(LabelRecord.RULE))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `label mode is off by default, and on with the property or the marker file`() {
        val dir = Files.createTempDirectory("label-mode").toFile()
        try {
            assertFalse(LabelMode.isOn(null, dir))
            assertFalse(LabelMode.isOn("false", dir))
            assertTrue(LabelMode.isOn("true", null))
            java.io.File(dir, LabelMode.MARKER_FILE).writeText("")
            assertTrue(LabelMode.isOn(null, dir))
        } finally {
            dir.deleteRecursively()
        }
    }
}
