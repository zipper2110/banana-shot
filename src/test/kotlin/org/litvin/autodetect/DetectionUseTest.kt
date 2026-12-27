package org.litvin.autodetect

import org.junit.jupiter.api.io.TempDir
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.Sport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The detection is only for tennis (the author, 2026-12-27, B-87), and an added detection of another sport keeps its review. */
class DetectionUseTest {
    @TempDir
    lateinit var dir: File

    private fun sport(sport: Sport) = ScoreIO.writeForProjectDir(dir.absolutePath, ScoreV1(sport = sport))

    private fun point(checked: Boolean?) = EdlIO.writeForProjectDir(
        dir.absolutePath,
        EdlV1(points = listOf(PointV1(id = "a", startMs = 0, endMs = 1_000, auto = checked?.let { AutoMarkV1(AutoKind.RALLY, checked = it) }))),
    )

    @Test
    fun `only tennis has the detection`() {
        assertEquals(listOf(Sport.TENNIS), Sport.entries.filter { it.hasDetection })
        // A project with no score file is a tennis project
        assertEquals(DetectionUse.RUN, DetectionUse.of(dir))
        for (sport in Sport.entries) {
            sport(sport)
            assertEquals(if (sport == Sport.TENNIS) DetectionUse.RUN else DetectionUse.NONE, DetectionUse.of(dir), "$sport")
        }
    }

    @Test
    fun `an import record keeps the review of a project of another sport`() {
        sport(Sport.PADEL)
        val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
        // A run with no import is not an added detection
        File(folder, "result-1.json").writeText("{}")
        assertEquals(DetectionUse.NONE, DetectionUse.of(dir))
        DetectJson.mapper.writeValue(File(folder, "import-1.json"), ImportRecord("1", "result-1.json", DetectSettings(), emptyList()))
        assertEquals(DetectionUse.REVIEW_ONLY, DetectionUse.of(dir))
        sport(Sport.TENNIS)
        assertEquals(DetectionUse.RUN, DetectionUse.of(dir))
    }

    @Test
    fun `a detected point that is not reviewed keeps the review with no import record`() {
        sport(Sport.TABLE_TENNIS)
        point(checked = null)
        assertEquals(DetectionUse.NONE, DetectionUse.of(dir))
        point(checked = false)
        assertEquals(DetectionUse.REVIEW_ONLY, DetectionUse.of(dir))
    }
}
