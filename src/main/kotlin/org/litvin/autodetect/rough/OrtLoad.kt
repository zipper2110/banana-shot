package org.litvin.autodetect.rough

import ai.onnxruntime.OrtEnvironment
import com.sun.jna.platform.win32.Kernel32
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectProblem
import java.io.File

/**
 * The check at the start of a run that ONNX Runtime loads (B-85). The 2.0.0 Windows image had no msvcp140_1.dll: on a PC
 * without the Microsoft C++ runtime, onnxruntime.dll did not load ("Can't find dependent libraries"), and the run failed
 * at the picture stage with that raw text. A second try in the same process gave "Could not initialize class
 * ai.onnxruntime.OrtEnvironment".
 *
 * [verify] loads ONNX Runtime one time. When the load fails, it throws a [DetectProblem] with [DetectErrors.ORT_LOAD]
 * and the name of the file that Windows does not find ([missing]), and it throws the same problem at each later call.
 * Only on Windows ([windows]): on another system, [verify] does nothing, and a load fault comes up at the first model
 * load as before (the text of the code names a Windows file).
 */
class OrtLoad internal constructor(
    private val load: () -> Unit,
    private val windows: Boolean = true,
    private val missing: () -> String?,
) {
    @Volatile
    private var loaded = false

    @Volatile
    private var fault: String? = null

    @Synchronized
    fun verify() {
        if (!windows || loaded) return
        fault?.let { throw DetectProblem(it) }
        try {
            load()
            loaded = true
        } catch (e: LinkageError) {
            val file = runCatching { missing() }.getOrNull() ?: ORT_DLL
            val code = DetectErrors.ortLoad(file)
            logger.warn(e) { "ONNX Runtime does not load (missing: $file)" }
            fault = code
            throw DetectProblem(code, e)
        }
    }

    companion object {
        private val logger = KotlinLogging.logger {}

        private const val ORT_DLL = "onnxruntime.dll"
        private const val JNI_DLL = "onnxruntime4j_jni.dll"

        /** LoadLibraryEx: map the file only, with no code of it (Windows still searches the file in the usual folders). */
        private const val LOAD_LIBRARY_AS_DATAFILE = 0x2

        private val app = OrtLoad({ OrtEnvironment.getEnvironment() }, System.getProperty("os.name").orEmpty().startsWith("Windows")) {
            System.getProperty("onnxruntime.native.path")?.let(::File)?.let { missing(it, ::windowsFinds) }
        }

        /** The check of the app (see the class comment). Call it after [OnnxRoughRunner.nativePath]. */
        fun check() = app.verify()

        /**
         * The first DLL that onnxruntime.dll or onnxruntime4j_jni.dll in [dir] imports and that [finds] does not find,
         * or null. A DLL in [dir] and an API set (api-ms-*, ext-ms-*) count as found.
         */
        internal fun missing(dir: File, finds: (String) -> Boolean): String? =
            listOf(ORT_DLL, JNI_DLL).map { File(dir, it) }.filter { it.isFile }.firstNotNullOfOrNull { dll ->
                imports(dll.readBytes()).firstOrNull { name ->
                    !name.lowercase().startsWith("api-ms-") && !name.lowercase().startsWith("ext-ms-") &&
                        !File(dir, name).isFile && !finds(name)
                }
            }

        /** True when Windows finds the DLL [name] in the search folders of this process. */
        private fun windowsFinds(name: String): Boolean {
            val module = Kernel32.INSTANCE.LoadLibraryEx(name, null, LOAD_LIBRARY_AS_DATAFILE) ?: return false
            Kernel32.INSTANCE.FreeLibrary(module)
            return true
        }

        /**
         * The DLL names of the import table and of the delay-load import table of a 64-bit PE file, or an empty list
         * for another file.
         */
        internal fun imports(b: ByteArray): List<String> {
            fun u16(at: Int) = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8)
            fun u32(at: Int) = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
            if (b.size < 0x40 || u16(0) != 0x5A4D) return emptyList()
            val pe = u32(0x3C).toInt()
            if (pe <= 0 || pe + 24 > b.size || u32(pe) != 0x4550L) return emptyList()
            val sections = u16(pe + 6)
            val optional = pe + 24
            if (u16(optional) != 0x20B) return emptyList()
            val table = optional + u16(pe + 20)
            fun offset(rva: Long): Int? {
                for (i in 0 until sections) {
                    val s = table + 40 * i
                    val va = u32(s + 12)
                    val size = maxOf(u32(s + 8), u32(s + 16))
                    if (rva >= va && rva < va + size) return (rva - va + u32(s + 20)).toInt()
                }
                return null
            }
            fun text(rva: Long): String? {
                val start = offset(rva) ?: return null
                var end = start
                while (end < b.size && b[end] != 0.toByte()) end++
                return String(b, start, end - start, Charsets.US_ASCII)
            }
            val names = ArrayList<String>()
            // directory 1: the import table (20 bytes for each DLL, the name at +12); directory 13: the delay-load
            // table (32 bytes for each DLL, the name at +4)
            for ((directory, size, name) in listOf(Triple(1, 20, 12), Triple(13, 32, 4))) {
                val rva = u32(optional + 112 + 8 * directory)
                if (rva == 0L) continue
                var at = offset(rva) ?: continue
                while (at + size <= b.size) {
                    val nameRva = u32(at + name)
                    if (nameRva == 0L) break
                    text(nameRva)?.let(names::add)
                    at += size
                }
            }
            return names
        }
    }
}
