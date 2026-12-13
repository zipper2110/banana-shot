package org.litvin.autodetect.rough

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A192: the portable test kit runs [KitRunMain] and [RoughOutput] on the release runtime. */
class KitRunMainTest {
    /** The release runtime has no java.management module (Build-AppImage.ps1), so the kit classes must not use it. */
    @Test
    fun `the kit classes do not use java management`() {
        val dir = File(File(KitRunMain::class.java.protectionDomain.codeSource.location.toURI()), "org/litvin/autodetect/rough")
        val classes = dir.listFiles { f -> f.name.endsWith(".class") && !f.name.startsWith("KitRunMainTest") &&
            (f.name.startsWith("KitRunMain") || f.name.startsWith("RoughOutput")) }!!
        assertTrue(classes.size >= 2, "kit classes: ${classes.map { it.name }}")
        for (c in classes) {
            assertFalse(String(c.readBytes(), Charsets.ISO_8859_1).contains("java/lang/management"), "${c.name} uses java.lang.management")
        }
    }

    @Test
    fun `an npy file has a header of 64 bytes or more and the float values`(@TempDir dir: File) {
        val file = File(dir, "a.npy")
        RoughOutput.npy(file, arrayOf(floatArrayOf(1f, 2f, 3f), floatArrayOf(4f, 5f, 6f)))
        val bytes = file.readBytes()
        val headerLength = (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
        assertEquals(0, (10 + headerLength) % 64)
        val header = String(bytes, 10, headerLength, Charsets.US_ASCII)
        assertTrue(header.contains("'shape': (2, 3)"), header)
        val values = ByteBuffer.wrap(bytes, 10 + headerLength, 24).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f, 6f), List(6) { values.float })
    }
}
