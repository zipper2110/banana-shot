package org.litvin.ui.tabs.points

import org.litvin.autodetect.DetectDeclined
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A197 item 25: the release writes the record of a deleted automatic clip, as the lab does. */
class DeclinedRecordTest {
    @Test
    fun `a deleted automatic clip gets a record in the project, Undo removes it, a manual clip gets none`() {
        val dir = Files.createTempDirectory("declined-record").toFile()
        try {
            DeclinedRecord.declined(dir, PointV1(id = "a", startMs = 1_000, endMs = 9_000, auto = AutoMarkV1()))
            DeclinedRecord.declined(dir, PointV1(id = "m", startMs = 20_000, endMs = 25_000))
            val record = DetectDeclined.read(dir).single()
            assertEquals("a", record.pointId)
            assertEquals(1_000 to 9_000, record.pointStartMs to record.pointEndMs)
            assertEquals("RALLY", record.kind)
            assertNull(record.winnerPercent)                    // Rough gives no winner
            assertNull(record.resultFile)                       // no import record in this project
            assertTrue(record.declined.isNotBlank())
            assertNull(record.reason)                           // A197 item 31: no reason outside label mode
            DeclinedRecord.restored(dir, "a")
            assertTrue(DetectDeclined.read(dir).isEmpty())
            DeclinedRecord.declined(dir, PointV1(id = "f", startMs = 1_000, endMs = 9_000, auto = AutoMarkV1()), "fault")
            assertEquals("fault", DetectDeclined.read(dir).single().reason)
        } finally {
            dir.deleteRecursively()
        }
    }
}
