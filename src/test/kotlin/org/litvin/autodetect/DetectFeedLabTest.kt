package org.litvin.autodetect

import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A194: the shared state of a run (DetectFeed) and the lab switch of the lab file. */
/** A197: the lab part of DetectFeedTest (lab files only; the release tree has no such file). */
class DetectFeedLabTest {
    private val dir = File("project")

    @Test
    fun `the lab file shows the lab tools by default, and labTools false gives the release view`() {
        val root = Files.createTempDirectory("detect-lab").toFile()
        try {
            val python = File(root, "python.exe").apply { writeText("") }
            val script = File(root, "detect.py").apply { writeText("") }
            fun lab(extra: String): DetectLab? {
                val json = """{"python": ${quote(python)}, "script": ${quote(script)}, "workRoot": ${quote(root)}$extra}"""
                File(root, DetectLab.FILE_NAME).writeText(json)
                return DetectLab.load(root)
            }
            val lab = lab("")!!
            assertTrue(lab.labTools)
            assertFalse(lab.roughOnly)
            assertTrue(lab(""", "labTools": false""")!!.roughOnly)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun quote(file: File) = "\"" + file.absolutePath.replace("\\", "\\\\") + "\""
}
