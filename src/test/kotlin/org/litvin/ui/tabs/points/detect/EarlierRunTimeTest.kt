package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.AdvancedRunner
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.ResultRunTime
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The run time of an Advanced run on the Result page and in step 0 (auto-detect, the user's Oksana run, 2026-12-30: the
 * page showed 15 min, the Basic part only; the run took 2 h 58 min). Synthetic files with the times of that run.
 */
class EarlierRunTimeTest {
    private lateinit var root: File
    private lateinit var project: File
    private lateinit var work: File

    @BeforeTest
    fun setUp() {
        I18n.install(Messages.english())
        root = Files.createTempDirectory("earlier-run-time").toFile()
        project = File(root, "project").apply { mkdirs() }
        // The work folder of the Basic part: its log and stage times have the Basic part only
        work = File(root, "work").apply { mkdirs() }
        File(work, "run.log").writeText("@stage media start\n@stage media done\n@stage image start\n@stage image done\n@result result.json\n")
        File(work, "stage_times.json").writeText("""{"media": 40.0, "image": 900.0}""")
    }

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun result(name: String, json: Map<String, Any?>): File =
        File(File(project, DetectImport.FOLDER).apply { mkdirs() }, name).also { DetectJson.mapper.writeValue(it, json) }

    private fun basic(created: String = "2026-12-30T01:11:52", warnings: List<String> = emptyList(), name: String = BASIC): File = result(name, mapOf(
        "version" to 2, "video" to "match.mp4", "created" to created, "thisRunSeconds" to 942.5,
        "stageSeconds" to mapOf("media" to 40.0, "image" to 900.0), "warnings" to warnings,
    ))

    private fun advanced(): File = result(ADVANCED, mapOf(
        "version" to 2, "video" to "match.mp4", "created" to "2026-12-30T03:54:12", "thisRunSeconds" to 9729.4,
        "stageSeconds" to mapOf("media" to 294.3, "court" to 2014.3, "ball" to 5265.9, "pose" to 1138.3),
        // the path of the user's PC: the run time reads the file of this name in the project
        "rowsFrom" to mapOf("file" to "C:\\Users\\someone\\projects\\match\\autodetect\\$BASIC", "clips" to 112),
        "rallies" to listOf(mapOf("start" to 10.0, "end" to 20.0, "winner" to "a")),
    ))

    @Test
    fun `an Advanced run shows the time of the Basic part and of the lab script`() {
        basic()
        val file = advanced()
        val run = EarlierRun.read(project, work)!!
        assertTrue(run.finished)
        assertEquals(10671L, run.runSeconds, "942.5 s of the Basic part + 9729.4 s of the lab script")
        assertEquals("2 h 57 min", DetectTexts.duration(run.runSeconds!!))
        val status = DetectTexts.result(DetectResult.read(file), project)
        assertTrue(status.contains("2 h 57 min"), status)
    }

    @Test
    fun `an Advanced run with a ready Basic result shows the time of the lab script only`() {
        basic(created = "2026-12-29T20:00:00")
        advanced()
        assertEquals(9729L, EarlierRun.read(project, work)!!.runSeconds)
    }

    @Test
    fun `an Advanced run whose Basic result is gone adds the time of the Basic log`() {
        advanced()
        assertEquals(10669L, EarlierRun.read(project, work)!!.runSeconds, "9729.4 s + 940 s of the log")
    }

    @Test
    fun `a failed Advanced run that kept the Basic result shows no time`() {
        basic()
        val kept = basic(warnings = listOf("${AdvancedRunner.ADVANCED_FAILED_WARNING} the ball model failed"), name = "result-20261230-020000.json")
        assertNull(EarlierRun.read(project, work)!!.runSeconds)
        assertNull(ResultRunTime.seconds(project, DetectResult.read(kept)))
    }

    @Test
    fun `a Basic run keeps the time of its log`() {
        basic()
        assertEquals(940L, EarlierRun.read(project, work)!!.runSeconds)
    }

    private companion object {
        const val BASIC = "result-20261230-011152.json"
        const val ADVANCED = "result-20261230-035413.json"
    }
}
