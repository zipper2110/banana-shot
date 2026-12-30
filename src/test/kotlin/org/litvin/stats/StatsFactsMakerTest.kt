package org.litvin.stats

import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.ImportRecord
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class StatsFactsMakerTest {
    private val root = Files.createTempDirectory("stats-facts").toFile()
    private val project = File(root, "project").apply { mkdirs() }
    private val folder = File(project, DetectImport.FOLDER).apply { mkdirs() }
    private val work = File(root, "work").apply { mkdirs() }
    private val labDir = File(root, "lab").apply { mkdirs() }
    private val lab = DetectLab(python = "python", script = File(labDir, "detect.py").absolutePath, workRoot = root.absolutePath)
    private val calls = mutableListOf<List<String>>()

    init {
        File(labDir, StatsFactsMaker.SCRIPT).writeText("# test")
    }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** An import of result-20261230-035413.json, whose run had the work folder [workPath]. */
    private fun anImport(workPath: String? = work.absolutePath, created: String? = null) {
        DetectJson.mapper.writeValue(File(folder, RESULT), DetectResult(work = workPath, created = created))
        DetectJson.mapper.writeValue(File(folder, "import-20261230-115928.json"), ImportRecord("1", RESULT, DetectSettings(), emptyList()))
    }

    /** A script that writes [text] to its --out file, prints [lines] and ends with [exit]. */
    private fun script(text: String? = FACTS, lines: List<String> = emptyList(), exit: Int = 0): (List<String>, File, Map<String, String>) -> Process =
        { command, _, _ ->
            calls += command
            val out = File(command[command.indexOf("--out") + 1])
            if (text != null) out.writeText(text)
            FinishedProcess((lines + listOfNotNull("@facts $out".takeIf { text != null })).joinToString("\n"), exit)
        }

    @Test
    fun `it makes the facts file of the newest import, and no other file of the project changes`() {
        anImport()
        val before = folder.list()!!.toSet()

        val outcome = StatsFactsMaker(lab, script()).make(project)

        val made = assertIs<StatsFactsMaker.Outcome.Made>(outcome)
        assertEquals(File(folder, "facts-20261230-035413.json"), made.file)
        assertEquals(before + "facts-20261230-035413.json", folder.list()!!.toSet())
        assertEquals(FACTS, made.file.readText())
        val command = calls.single()
        assertEquals(work.absolutePath, command[command.indexOf("--work") + 1])
        assertEquals(File(folder, RESULT).absolutePath, command[command.indexOf("--result") + 1])
        // The script writes outside the project
        assertTrue(!File(command[command.indexOf("--out") + 1]).absolutePath.startsWith(project.absolutePath))
        assertEquals(1, DetectionFacts.forProject(project)?.shots?.size)
    }

    @Test
    fun `a facts file that is there already is kept and the script does not run`() {
        anImport()
        File(folder, "facts-20261230-035413.json").writeText(FACTS)

        assertIs<StatsFactsMaker.Outcome.Made>(StatsFactsMaker(lab, script(text = "{}")).make(project))
        assertEquals(emptyList(), calls)
        assertEquals(FACTS, File(folder, "facts-20261230-035413.json").readText())
    }

    @Test
    fun `facts of another result are made again, and the tab does not read them`() {
        anImport(created = "2026-12-30T03:54:12")
        val target = File(folder, "facts-20261230-035413.json")
        target.writeText(FACTS.replace("\"version\":1", "\"version\":1,\"result\":\"2026-12-29T10:00:00\""))
        assertEquals(null, DetectionFacts.forProject(project))

        val fresh = FACTS.replace("\"version\":1", "\"version\":1,\"result\":\"2026-12-30T03:54:12\"")
        assertIs<StatsFactsMaker.Outcome.Made>(StatsFactsMaker(lab, script(text = fresh)).make(project))
        assertEquals(1, calls.size)
        assertEquals(fresh, target.readText())
        assertEquals("2026-12-30T03:54:12", DetectionFacts.forProject(project)?.result)
        assertTrue("-B" in calls.single())
    }

    @Test
    fun `without the work folder or without a result it gives the reason and writes nothing`() {
        val maker = StatsFactsMaker(lab, script())
        assertEquals(StatsFactsMaker.Missing.NO_RESULT, assertIs<StatsFactsMaker.Outcome.Failed>(maker.make(project)).missing)

        anImport(workPath = File(root, "gone").absolutePath)
        val before = folder.list()!!.toSet()
        assertEquals(StatsFactsMaker.Missing.NO_WORK, assertIs<StatsFactsMaker.Outcome.Failed>(maker.make(project)).missing)
        assertEquals(before, folder.list()!!.toSet())
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `a failed script or a file of another format writes nothing into the project`() {
        anImport()
        val before = folder.list()!!.toSet()

        val failed = StatsFactsMaker(lab, script(text = null, lines = listOf("@error ValueError: no chain"), exit = 1)).make(project)
        assertEquals("ValueError: no chain", assertIs<StatsFactsMaker.Outcome.Failed>(failed).detail)
        val other = StatsFactsMaker(lab, script(text = """{"format":"other","version":1}""")).make(project)
        assertEquals(StatsFactsMaker.Missing.FAILED, assertIs<StatsFactsMaker.Outcome.Failed>(other).missing)

        assertEquals(before, folder.list()!!.toSet())
    }

    @Test
    fun `a lab without the script gives the reason`() {
        anImport()
        File(labDir, StatsFactsMaker.SCRIPT).delete()
        val outcome = StatsFactsMaker(lab, script()).make(project)
        assertEquals(StatsFactsMaker.Missing.NO_SCRIPT, assertIs<StatsFactsMaker.Outcome.Failed>(outcome).missing)
    }

    /** A process that has ended with [exit] and printed [output]. */
    private class FinishedProcess(output: String, private val exit: Int) : Process() {
        private val input = ByteArrayInputStream(output.toByteArray())

        override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int = exit
        override fun exitValue(): Int = exit
        override fun destroy() = Unit
    }

    private companion object {
        const val RESULT = "result-20261230-035413.json"
        const val FACTS = """{"format":"stats-facts","version":1,"shots":[{"t":10.5,"side":"near","serve":1,"kmh":150.0}],"bounces":[]}"""
    }
}
