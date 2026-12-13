package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.DetectLab
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A197: the app finds the lab setup by its class name, so that no release file refers to a lab file. */
class DetectSetupTest {
    private fun withRoot(block: (File) -> Unit) {
        val root = Files.createTempDirectory("detect-setup").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    /** Writes the lab file of [root]; [extra]: more fields of the JSON. */
    private fun labFile(root: File, extra: String = "") {
        fun quote(file: File) = "\"" + file.absolutePath.replace("\\", "/") + "\""
        val python = File(root, "python.exe").apply { writeText("") }
        val script = File(root, "detect.py").apply { writeText("") }
        val work = File(root, "work").apply { mkdirs() }
        File(root, DetectLab.FILE_NAME).writeText("""{"python": ${quote(python)}, "script": ${quote(script)}, "workRoot": ${quote(work)}$extra}""")
    }

    @Test
    fun `the lab setup class has the name that the release looks for`() {
        assertEquals(DetectSetups.LAB_CLASS, LabDetectSetups::class.java.name)
        assertSame(LabDetectSetups, Class.forName(DetectSetups.LAB_CLASS).getField("INSTANCE").get(null))
    }

    @Test
    fun `a PC with the lab file gets the lab setup, with the switch of the release view`() = withRoot { root ->
        labFile(root, ", \"labTools\": false")
        val setup = assertIs<LabDetectSetup>(DetectSetups.load(root))
        assertTrue(setup.roughOnly)
        assertSame(setup.runner, setup.engine)
        labFile(root)
        assertFalse(assertIs<LabDetectSetup>(DetectSetups.load(root)).roughOnly)
    }

    @Test
    fun `the kept choices of the review are the same file for the lab runner and the release`() = withRoot { root ->
        labFile(root)
        val lab = assertIs<LabDetectSetup>(DetectSetups.load(root))
        lab.prefs.saveOverlayLayers(setOf("FAST_REVIEW"))
        assertEquals(setOf("FAST_REVIEW"), org.litvin.autodetect.DetectPrefs(root).loadOverlayLayers())
        assertEquals(setOf("FAST_REVIEW"), lab.runner.loadOverlayLayers())
    }
}
