package org.litvin.autodetect

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

/** The review record of the analytics (`review-stats.json`). */
class ReviewStatsRecordTest {
    private val project = createTempDirectory("review-stats").toFile()

    @Test
    fun `a file from before the detection steps loads with 0 active seconds`() {
        ReviewStatsRecord.file(project).apply { parentFile.mkdirs() }.writeText(
            """{"version": 1, "importFile": "import-1.json", "looked": ["a", "b"], "sent": false}""",
        )
        val record = ReviewStatsRecord.read(project)
        assertEquals(ReviewStatsRecord(importFile = "import-1.json", looked = setOf("a", "b")), record)
        assertEquals(0, record?.activeSeconds)
    }

    @Test
    fun `the active seconds stay after a write and a read`() {
        ReviewStatsRecord.write(project, ReviewStatsRecord(importFile = "import-2.json", activeSeconds = 754))
        assertEquals(754, ReviewStatsRecord.read(project)?.activeSeconds)
        assertEquals(true, File(project, DetectImport.FOLDER).isDirectory)
    }
}
