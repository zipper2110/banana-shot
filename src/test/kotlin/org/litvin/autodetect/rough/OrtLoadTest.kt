package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectProblem
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The check at the start of a run that ONNX Runtime loads (B-85): the same error code at each try. */
class OrtLoadTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `a load fault gives the missing file, and each later try gives the same problem`() {
        var tries = 0
        val check = OrtLoad({ tries++; if (tries == 1) throw UnsatisfiedLinkError("onnxruntime.dll: Can't find dependent libraries") else throw NoClassDefFoundError("Could not initialize class ai.onnxruntime.OrtEnvironment") }) { "MSVCP140_1.dll" }
        repeat(3) {
            val e = assertFailsWith<DetectProblem> { check.verify() }
            assertEquals(DetectErrors.ortLoad("MSVCP140_1.dll"), e.message)
        }
        assertEquals(1, tries)
        assertTrue(DetectErrors.text(DetectErrors.ortLoad("MSVCP140_1.dll"))!!.contains("MSVCP140_1.dll"))
    }

    @Test
    fun `with no known missing file the text names onnxruntime dll`() {
        val check = OrtLoad({ throw UnsatisfiedLinkError("no onnxruntime") }) { error("no PE file") }
        assertEquals(DetectErrors.ortLoad("onnxruntime.dll"), assertFailsWith<DetectProblem> { check.verify() }.message)
    }

    @Test
    fun `outside Windows the check does nothing, and a load fault comes up at the first model load as before`() {
        var tries = 0
        val check = OrtLoad({ tries++; throw UnsatisfiedLinkError("libonnxruntime.dylib") }, windows = false) { error("not necessary") }
        repeat(2) { check.verify() }
        assertEquals(0, tries)
    }

    @Test
    fun `a good load runs one time, and another error is not changed`() {
        var tries = 0
        val check = OrtLoad({ tries++ }) { error("not necessary") }
        repeat(2) { check.verify() }
        assertEquals(1, tries)
        val other = OrtLoad({ throw IllegalStateException("other") }) { null }
        assertEquals("other", assertFailsWith<IllegalStateException> { other.verify() }.message)
    }

    @Test
    fun `the import table names the DLLs that a Windows DLL needs`() {
        val javaDll = File(System.getProperty("java.home"), "bin/java.dll")
        assumeTrue(javaDll.isFile, "a Windows JDK")
        val names = OrtLoad.imports(javaDll.readBytes()).map { it.lowercase() }
        assertTrue("jvm.dll" in names && "kernel32.dll" in names, names.toString())
        assertEquals(emptyList(), OrtLoad.imports("not a PE file".toByteArray()))
        assertEquals(emptyList(), OrtLoad.imports(ByteArray(0)))

        // java.dll as onnxruntime.dll: the first import that is not found, not in the folder and not an API set
        javaDll.copyTo(File(dir, "onnxruntime.dll"))
        assertEquals("jvm.dll", OrtLoad.missing(dir) { it.lowercase() != "jvm.dll" }?.lowercase())
        File(dir, "jvm.dll").writeText("")
        assertNull(OrtLoad.missing(dir) { it.lowercase() != "jvm.dll" })
        assertNull(OrtLoad.missing(File(dir, "none")) { false })
    }
}
