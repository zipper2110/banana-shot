package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.AdvancedRunner
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectPrefs
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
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

    /** The released detection of a test: a runner that does nothing. */
    private class Basic : DetectEngine {
        override val state: DetectState = DetectState.Idle
        override fun listen(listener: (DetectState) -> Unit): () -> Unit = {}
        override fun start(projectDir: File, workName: String, video: File, settings: DetectSettings, videoSeconds: Double?, rangeMs: LongRange?) = false
        override fun stop() {}
        override fun reset() {}
    }

    private fun basic(root: File) = RoughSetup(Basic(), File(root, DetectSetups.WORK_FOLDER), DetectPrefs(root))

    @Test
    fun `a PC with the lab file gets the lab setup on top of the released detection, with the switch of the release view`() = withRoot { root ->
        labFile(root, ", \"labTools\": false")
        val base = basic(root)
        val setup = assertIs<LabDetectSetup>(LabDetectSetups.load(root, base))
        assertTrue(setup.roughOnly)
        assertIs<AdvancedRunner>(setup.engine)
        assertSame(base.prefs, setup.prefs)
        labFile(root)
        assertFalse(assertIs<LabDetectSetup>(LabDetectSetups.load(root, basic(root))).roughOnly)
    }

    @Test
    fun `step 4 - with no released detection, the lab alone gives no setup`() = withRoot { root ->
        labFile(root)
        assertNull(LabDetectSetups.load(root, null))
        assertNull(LabDetectSetups.load(root))
    }

    @Test
    fun `the kept choices of the review are the same file for the lab runner and the release`() = withRoot { root ->
        labFile(root)
        val lab = assertIs<LabDetectSetup>(LabDetectSetups.load(root, basic(root)))
        lab.prefs.saveOverlayLayers(setOf("FAST_REVIEW"))
        assertEquals(setOf("FAST_REVIEW"), org.litvin.autodetect.DetectPrefs(root).loadOverlayLayers())
        assertEquals(setOf("FAST_REVIEW"), lab.runner.loadOverlayLayers())
    }
}
