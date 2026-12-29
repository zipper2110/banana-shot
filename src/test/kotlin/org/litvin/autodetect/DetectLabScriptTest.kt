package org.litvin.autodetect

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Step 4, part 1 of the advanced detection plan: the path of detect.py. */
class DetectLabScriptTest {
    @Test
    fun `the script is the property, then the checkout of the working folder, then the script of the file`() = withRoot { root ->
        val python = file(root, "venv/python.exe")
        val fileScript = file(root, "lab/detect.py")
        val appData = File(root, "appdata").apply { mkdirs() }
        File(appData, DetectLab.FILE_NAME).writeText(
            """{"python": ${json(python)}, "script": ${json(fileScript)}, "workRoot": ${json(File(root, "work"))}}""",
        )
        val checkout = File(root, "checkout").apply { mkdirs() }

        assertEquals(fileScript.absolutePath, DetectLab.load(appData, checkout, property = null)?.script)
        val checkoutScript = file(checkout, DetectLab.CHECKOUT_SCRIPT)
        assertEquals(checkoutScript.absolutePath, DetectLab.load(appData, checkout, property = null)?.script)
        val propertyScript = file(root, "test/detect.py")
        assertEquals(propertyScript.absolutePath, DetectLab.load(appData, checkout, property = propertyScript.path)?.script)
        // A property that names a missing file does not count
        assertEquals(checkoutScript.absolutePath, DetectLab.load(appData, checkout, property = File(root, "missing.py").path)?.script)
        // The file of the user does not change
        assertEquals(fileScript.absolutePath, DetectJson.mapper.readValue(File(appData, DetectLab.FILE_NAME), DetectLab::class.java).script)
    }

    @Test
    fun `no lab with no file, and no lab with no script at all`() = withRoot { root ->
        val appData = File(root, "appdata").apply { mkdirs() }
        assertNull(DetectLab.load(appData, root, property = null))
        File(appData, DetectLab.FILE_NAME).writeText(
            """{"python": ${json(file(root, "python.exe"))}, "script": ${json(File(root, "gone.py"))}, "workRoot": "w"}""",
        )
        assertNull(DetectLab.load(appData, root, property = null))
    }

    private fun file(dir: File, path: String) = File(dir, path).apply { parentFile.mkdirs(); writeText("x") }

    private fun json(file: File) = DetectJson.mapper.writeValueAsString(file.absolutePath)

    private fun withRoot(block: (File) -> Unit) {
        val root = Files.createTempDirectory("detect-lab-script").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }
}
