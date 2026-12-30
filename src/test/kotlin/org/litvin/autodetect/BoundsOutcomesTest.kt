package org.litvin.autodetect

import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [BoundsOutcomes]: the saved new outcomes of points with moved bounds. Made-up data only. */
class BoundsOutcomesTest {
    private val old = DetectedRally(start = 891.0, end = 917.7, winner = "P2", confidence = 0.97, confidentLevel = 4, server = "P1", p1Near = true)
    private val judged = DetectedRally(start = 891.0, end = 912.0, winner = "P1", confidence = 0.7, confidentLevel = 0, chain = ShotChain(case = "old_in", last = 8))
    private val detection = PointDetection(old, swapped = false, resultFile = "result-1.json", rallyIndex = 5, padBeforeMs = 500)
    private val request = ClipJudge.Request("a", File("w"), File("r"), rally = 5, startMs = 890_500, endMs = 912_000, padBeforeMs = 500)

    @Test
    fun `an entry is saved, read again, and removed, and the file has the agreed format`() {
        val dir = Files.createTempDirectory("bounds-outcomes").toFile()
        try {
            val entry = BoundsOutcomes.entryOf(request, "result-1.json", judged, LocalDateTime.of(2026, 12, 30, 15, 10))
            BoundsOutcomes.put(dir, "a", entry)
            BoundsOutcomes.put(dir, "b", entry.copy(rally = 6))
            assertEquals(mapOf("a" to entry, "b" to entry.copy(rally = 6)), BoundsOutcomes.read(dir))
            val text = File(dir, "autodetect/" + BoundsOutcomes.FILE).readText()
            listOf("\"version\" : 1", "\"resultFile\" : \"result-1.json\"", "\"startMs\" : 890500", "\"endMs\" : 912000",
                "\"created\" : \"2026-12-30T15:10:00\"", "\"winner\" : \"P1\"").forEach { assertTrue(it in text, it) }
            BoundsOutcomes.remove(dir, "a")
            assertEquals(setOf("b"), BoundsOutcomes.read(dir).keys)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a point gets the new outcome only with the same bounds and the same result`() {
        val entry = BoundsOutcomes.entryOf(request, "result-1.json", judged)
        val detections = mapOf("a" to detection)
        fun winner(bounds: LongRange, e: BoundsOutcomes.Entry = entry) =
            BoundsOutcomes.apply(detections, mapOf("a" to bounds), mapOf("a" to e)).getValue("a").rally.winner
        assertEquals("P1", winner(890_500L..912_000L))
        assertEquals("P2", winner(890_500L..917_700L), "an undo: the outcome of the result")
        assertEquals("P2", winner(890_500L..912_000L, entry.copy(resultFile = "result-2.json")), "a newer run")
        val merged = BoundsOutcomes.apply(detections, mapOf("a" to 890_500L..912_000L), mapOf("a" to entry)).getValue("a").rally
        assertEquals(listOf<Any?>("P1", 8, "P1", 891.0, 917.7), listOf(merged.winner, merged.chain?.last, merged.server, merged.start, merged.end))
    }

    @Test
    fun `no file and a file that does not parse give no entries`() {
        val dir = Files.createTempDirectory("bounds-outcomes").toFile()
        try {
            assertEquals(emptyMap(), BoundsOutcomes.read(dir))
            File(dir, "autodetect").mkdirs()
            File(dir, "autodetect/" + BoundsOutcomes.FILE).writeText("{ not json")
            assertEquals(emptyMap(), BoundsOutcomes.read(dir))
        } finally {
            dir.deleteRecursively()
        }
    }
}
