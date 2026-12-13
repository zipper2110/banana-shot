package org.litvin.autodetect

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The contract between the lab script and the app (chain-inventory G14). */
/** A197: the lab part of DetectContractTest (lab files only; the release tree has no such file). */
class DetectContractLabTest {
    private fun video(name: String, byte: Int): File =
        File(Files.createTempDirectory("video").toFile(), name).apply { writeBytes(ByteArray(4000) { byte.toByte() }) }

    @Test
    fun `an overlay with a field that the app does not know reads`() {
        val file = File(Files.createTempDirectory("overlay").toFile(), "overlay.json")
        file.writeText("""{"version": 1, "flights": [{"t0": 1.0, "t1": 1.5, "good": true, "used": false, "newField": [1, 2]}]}""")
        val overlay = DetectOverlayData.read(file)
        assertEquals(1, overlay.flights.size)
        assertEquals(true, overlay.flights.single().good)        // G7 (d): "used" is a new field; "good" stays
    }

}
