package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/** The guard before the first ONNX Runtime load: the file version of msvcp140.dll and the copy that Windows uses. */
class CppRuntimeTest {
    /** The bytes of a VS_FIXEDFILEINFO block at [at] (not a multiple of 4) in [size] bytes of noise. */
    private fun dll(version: IntArray, at: Int = 1003, size: Int = 4096): ByteArray {
        val b = ByteArray(size) { (it * 31 + 7).toByte() }
        fun put(i: Int, v: Int) {
            for (k in 0 until 4) b[i + k] = (v ushr (8 * k)).toByte()
        }
        put(at, 0xFEEF04BD.toInt())
        put(at + 4, 0x00010000)
        put(at + 8, (version[0] shl 16) or version[1])
        put(at + 12, (version[2] shl 16) or version[3])
        return b
    }

    @Test
    fun `the file version comes from the fixed file info block`() {
        assertEquals(CppRuntime.Version(14, 36, 32532, 0), CppRuntime.fileVersion(dll(intArrayOf(14, 36, 32532, 0))))
        assertEquals(CppRuntime.Version(14, 40, 33810, 0), CppRuntime.fileVersion(dll(intArrayOf(14, 40, 33810, 0), at = 16)))
        assertNull(CppRuntime.fileVersion(ByteArray(4096) { 1 }))
        assertNull(CppRuntime.fileVersion(ByteArray(0)))
    }

    @Test
    fun `14_36 is too old for ONNX Runtime, 14_40 and later are not`() {
        assertTrue(CppRuntime.Version(14, 36, 32532, 0) < CppRuntime.MIN)
        assertTrue(CppRuntime.Version(14, 39, 99999, 0) < CppRuntime.MIN)
        assertTrue(CppRuntime.Version(14, 40, 33810, 0) >= CppRuntime.MIN)
        assertTrue(CppRuntime.Version(14, 52, 0, 0) >= CppRuntime.MIN)
        assertEquals("14.36.32532.0", CppRuntime.Version(14, 36, 32532, 0).toString())
    }

    @Test
    fun `the copy that the process loaded wins, else the program folder, the Java runtime, System32`() {
        val loaded = File("C:/jdk22/bin/msvcp140.dll")
        assertEquals(listOf(loaded), CppRuntime.candidates(loaded, File("C:/p"), File("C:/j"), File("C:/s")))
        assertEquals(
            listOf(File("C:/p/msvcp140.dll"), File("C:/j/bin/msvcp140.dll"), File("C:/s/msvcp140.dll")),
            CppRuntime.candidates(null, File("C:/p"), File("C:/j"), File("C:/s")),
        )
        assertEquals(listOf(File("C:/s/msvcp140.dll")), CppRuntime.candidates(null, null, null, File("C:/s")))
    }

    @Test
    fun `the real DLLs of JDK 22 and Temurin 25 on the dev PC (when they are there)`() {
        val old = File("C:/Program Files/Java/jdk-22.0.2/bin/msvcp140.dll")
        val new = File(System.getProperty("user.home"), ".jdks/temurin-25.0.2/bin/msvcp140.dll")
        assumeTrue(old.isFile || new.isFile)
        if (old.isFile) assertTrue(CppRuntime.fileVersion(old.readBytes())!! < CppRuntime.MIN)
        if (new.isFile) assertTrue(CppRuntime.fileVersion(new.readBytes())!! >= CppRuntime.MIN)
    }

    @Test
    fun `the check of this test JVM passes (the tests run on JDK 25)`() {
        CppRuntime.check()
    }
}
