package org.litvin.autodetect

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** The cache keys of the detection (chain-inventory G12): the video identity, the work name, the overlay of a result. */
/** A197: the lab part of DetectCacheTest (lab files only; the release tree has no such file). */
class DetectCacheLabTest {
    private fun file(size: Int): File {
        val f = Files.createTempFile("video", ".bin").toFile().apply { deleteOnExit() }
        f.writeBytes(ByteArray(size) { i -> ((i * 7 + 3) % 256).toByte() })
        return f
    }

    @Test
    fun `the overlay belongs to the result of the newest import`() {
        val project = Files.createTempDirectory("project").toFile()
        val folder = File(project, DetectImport.FOLDER).apply { mkdirs() }
        File(folder, "result-20261120-100000.json").writeText("{}")
        File(folder, "overlay-20261120-100000.json").writeText("{}")
        File(folder, "result-20261121-100000.json").writeText("{}")   // this run wrote no overlay
        assertNull(DetectImportLab.overlayOfResult(project))
        File(folder, "import-20261121-110000.json").writeText(
            DetectJson.mapper.writeValueAsString(ImportRecord("20261121-110000", "result-20261120-100000.json", DetectSettings(), emptyList())),
        )
        assertEquals("overlay-20261120-100000.json", DetectImportLab.overlayOfResult(project)?.name)
    }
}
