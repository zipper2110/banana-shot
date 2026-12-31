package org.litvin.stats

import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.ImportRecord
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatSectionsTest {
    @Test
    fun `the groups have the order of the approved mockup`() {
        assertEquals(
            listOf("RATINGS", "OVERVIEW", "SERVE", "SHOTS", "ENDINGS", "PRESSURE", "POINT_LENGTH", "TIME"),   // Serve has the return rows
            StatSection.entries.map { it.name },
        )
    }

    @Test
    fun `each row is in the order one time`() {
        assertEquals(MatchStat.entries.toSet(), StatSection.ORDER.toSet())
        assertEquals(MatchStat.entries.size, StatSection.ORDER.size)
    }

    @Test
    fun `the order goes group by group`() {
        val sections = StatSection.ORDER.map { StatSection.of(it).ordinal }
        assertEquals(sections.sorted(), sections)
    }

    @Test
    fun `the serve group starts with the points and games on serve and ends with the return rows`() {
        assertEquals(StatSection.SERVE, StatSection.of(MatchStat.RETURN_POINTS_WON))
        assertEquals(StatSection.SERVE, StatSection.of(MatchStat.RETURN_GAMES_WON))
        assertEquals(StatSection.SERVE, StatSection.of(MatchStat.SECOND_SERVE_RETURN_POINTS_WON))
        assertEquals(StatSection.SERVE, StatSection.of(MatchStat.ACES))
        val serve = StatSection.ORDER.filter { StatSection.of(it) == StatSection.SERVE }
        assertEquals(listOf(MatchStat.SERVICE_POINTS_WON, MatchStat.SERVICE_GAMES_WON), serve.take(2))
        assertEquals(
            listOf(MatchStat.RETURN_POINTS_WON, MatchStat.RETURN_GAMES_WON, MatchStat.FIRST_SERVE_RETURN_POINTS_WON,
                MatchStat.SECOND_SERVE_RETURN_POINTS_WON),
            serve.takeLast(4),
        )
        assertEquals(MatchStat.entries.size, StatSection.ORDER.toSet().size)
        assertEquals(StatSection.ENDINGS, StatSection.of(MatchStat.ERRORS_WIDE))
        assertEquals(StatSection.RATINGS, StatSection.of(MatchStat.RATING_OVERALL))
    }

    @Test
    fun `only the shots group has only numbers from the detection`() {
        assertEquals(listOf(StatSection.SHOTS), StatSection.entries.filter { it.detection })
    }

    @Test
    fun `the Advanced numbers show only in the paid app and only for an Advanced result`() {
        val dir = Files.createTempDirectory("advanced-stats").toFile()
        try {
            assertFalse(AdvancedStats.applies(dir, paid = true))                     // no detection
            writeRun(dir, "1", "basic")
            assertFalse(AdvancedStats.applies(dir, paid = true))                     // a Basic result
            writeRun(dir, "2", "advanced")
            assertTrue(AdvancedStats.applies(dir, paid = true))                      // the newest import is Advanced
            assertFalse(AdvancedStats.applies(dir, paid = false))                    // the free app
            writeRun(dir, "3", "basic")
            assertFalse(AdvancedStats.applies(dir, paid = true))                     // a newer Basic import
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun writeRun(dir: File, stamp: String, level: String) {
        val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
        DetectJson.mapper.writeValue(File(folder, "result-$stamp.json"), DetectResult(settings = mapOf("level" to level)))
        DetectJson.mapper.writeValue(File(folder, "import-$stamp.json"), ImportRecord(stamp, "result-$stamp.json", DetectSettings(), emptyList()))
    }
}
