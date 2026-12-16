package org.litvin.autodetect.rough

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Psapi
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectProblem
import java.io.File

/**
 * The guard before the first ONNX Runtime load (Windows only). ONNX Runtime 1.32 stops the JVM with an access violation
 * in msvcp140.dll (the std::mutex fault) when the process uses a Microsoft C++ runtime older than [MIN]. A try/catch
 * cannot stop that fault. JDK 22 has msvcp140.dll 14.36 in its bin folder, and Windows loads that copy first when the
 * app runs on that JDK (the user, `mvn compile exec:java` with JAVA_HOME = jdk-22.0.2). Temurin 25.0.2 has 14.40.
 *
 * [check] finds the msvcp140.dll that ONNX Runtime will use ([candidates]): the copy that the process already loaded,
 * else the first copy that Windows finds (the folder of the program, the bin folder of the Java runtime, System32). When
 * its file version is older than [MIN], [check] throws a [DetectProblem] ([DetectErrors.CPP_RUNTIME]), and ONNX Runtime
 * does not load. A version that cannot be read does not stop the run. The result is kept for the process.
 */
object CppRuntime {
    private val logger = KotlinLogging.logger {}

    /** The oldest msvcp140.dll that ONNX Runtime can use. */
    val MIN = Version(14, 40, 0, 0)

    const val DLL = "msvcp140.dll"

    /** A file version: major.minor.build.revision. */
    data class Version(val major: Int, val minor: Int, val build: Int, val revision: Int) : Comparable<Version> {
        override fun compareTo(other: Version): Int =
            compareValuesBy(this, other, Version::major, Version::minor, Version::build, Version::revision)

        override fun toString(): String = "$major.$minor.$build.$revision"
    }

    private val result: Result<Unit> by lazy { runCatching { checkNow() } }

    /** Throws a [DetectProblem] when the C++ runtime of this process is too old for ONNX Runtime (see the class comment). */
    fun check() {
        result.getOrThrow()
    }

    private fun checkNow() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        val dll = runCatching { candidates(loadedPath(), programDir(), File(System.getProperty("java.home")), systemDir()) }
            .getOrElse { emptyList() }
            .firstOrNull { it.isFile } ?: return
        val version = runCatching { fileVersion(dll.readBytes()) }.getOrNull()
        logger.info { "C++ runtime for ONNX Runtime: $dll ${version ?: "(no version)"}" }
        if (version != null && version < MIN) throw DetectProblem(DetectErrors.cppRuntime(version.toString(), dll))
    }

    /**
     * The copies of msvcp140.dll in the order that Windows uses them: [loaded] (the copy in the process) alone when it is
     * there; else the folder of the program, the bin folder of the Java runtime [javaHome], and [systemDir].
     */
    internal fun candidates(loaded: File?, programDir: File?, javaHome: File?, systemDir: File?): List<File> =
        if (loaded != null) listOf(loaded)
        else listOfNotNull(programDir?.let { File(it, DLL) }, javaHome?.let { File(it, "bin/$DLL") }, systemDir?.let { File(it, DLL) })

    /** The path of the msvcp140.dll that the process loaded, or null. */
    private fun loadedPath(): File? {
        val k = Kernel32.INSTANCE
        val module = k.GetModuleHandle(DLL) ?: return null
        val buf = CharArray(1024)
        val n = Psapi.INSTANCE.GetModuleFileNameExW(k.GetCurrentProcess(), module, buf, buf.size)
        return if (n > 0) File(String(buf, 0, n)) else null
    }

    private fun programDir(): File? = ProcessHandle.current().info().command().orElse(null)?.let { File(it).parentFile }

    private fun systemDir(): File = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32")

    /**
     * The file version of a Windows DLL: the VS_FIXEDFILEINFO block of its version resource (the signature 0xFEEF04BD,
     * then the structure version 0x00010000, then the version as 2 numbers of 32 bits). Null when the block is not there.
     */
    internal fun fileVersion(bytes: ByteArray): Version? {
        fun int(at: Int): Int = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
            ((bytes[at + 2].toInt() and 0xff) shl 16) or ((bytes[at + 3].toInt() and 0xff) shl 24)
        var i = 0
        while (i + 16 <= bytes.size) {
            if (int(i) == SIGNATURE && int(i + 4) == STRUCT_VERSION) {
                val ms = int(i + 8)
                val ls = int(i + 12)
                return Version(ms ushr 16, ms and 0xffff, ls ushr 16, ls and 0xffff)
            }
            i++
        }
        return null
    }

    private const val SIGNATURE = 0xFEEF04BD.toInt()
    private const val STRUCT_VERSION = 0x00010000
}
