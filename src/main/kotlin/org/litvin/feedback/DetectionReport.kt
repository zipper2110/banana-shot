package org.litvin.feedback

import java.io.File
import java.text.Normalizer

/**
 * B-87 (the author, 2026-12-27): takes the personal parts out of the error and the log of a failed detection before
 * they go into a report. Each part gets a short label:
 * - the folder of a video, the project folder, the work folder of the run, the temporary folder, the home folder;
 * - the name of a video: "<video>.mp4" (the extension stays, because it can be the cause);
 * - the folder of any user in another path ("C:\Users\<user>").
 *
 * A path matches with "/", "\" or "\\" between its parts, in capital or small letters, and with composed or decomposed
 * accents (macOS). The longest path goes first, so that a video folder in the home folder gets its own label.
 */
internal class PersonalPaths(
    videos: List<File>,
    project: File? = null,
    work: File? = null,
    temporary: File? = System.getProperty("java.io.tmpdir")?.let(::File),
    home: File? = System.getProperty("user.home")?.let(::File),
) {
    /** The label of each path and each video name, by [key]. */
    private val labels = LinkedHashMap<String, String>()
    private val pattern: Regex?

    init {
        val folders = videos.map { it.absoluteFile.parentFile to VIDEO_FOLDER } +
            listOf(project?.absoluteFile to PROJECT, work?.absoluteFile to WORK, temporary?.absoluteFile to TEMPORARY, home?.absoluteFile to HOME)
        // The root of a disk has no name: it is not personal
        val paths = folders.mapNotNull { (folder, label) -> folder?.takeIf { it.parentFile != null }?.let { it.path.trimEnd('/', '\\') to label } }
        val names = videos.mapIndexed { i, video -> video.name to nameLabel(video.name, if (videos.size > 1) i + 1 else null) }
        val parts = ArrayList<String>()
        paths.sortedByDescending { it.first.length }.forEach { (path, label) ->
            if (labels.putIfAbsent(key(path), label) == null) parts += forms(path).map { it + PATH_END }
        }
        names.filter { it.first.isNotBlank() }.sortedByDescending { it.first.length }.forEach { (name, label) ->
            if (labels.putIfAbsent(key(name), label) == null) parts += forms(name).map { NAME_START + it + NAME_END }
        }
        pattern = parts.takeIf { it.isNotEmpty() }?.joinToString("|")?.let { Regex(it, setOf(RegexOption.IGNORE_CASE)) }
    }

    /** [text] with the labels in place of the personal parts. */
    fun clean(text: String): String {
        val known = pattern?.replace(text) { labels[key(it.value)] ?: HIDDEN } ?: text
        return USER_FOLDER.replace(known) { it.groupValues[1] + USER }
    }

    private fun nameLabel(name: String, number: Int?): String {
        val extension = name.substringAfterLast('.', "").takeIf { EXTENSION.matches(it) && name.length > it.length + 1 }
        return (if (number == null) "<video>" else "<video $number>") + extension?.let { ".$it" }.orEmpty()
    }

    /** The patterns of [text]: composed and decomposed accents, and each separator of a path. */
    private fun forms(text: String): List<String> = listOf(Normalizer.Form.NFC, Normalizer.Form.NFD)
        .map { form -> Normalizer.normalize(text, form).split('/', '\\').joinToString(SEPARATOR) { if (it.isEmpty()) "" else Regex.escape(it) } }
        .distinct()

    private fun key(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFC).replace(Regex("""[\\/]+"""), "/").lowercase(java.util.Locale.ROOT)

    private companion object {
        const val VIDEO_FOLDER = "<video folder>"
        const val PROJECT = "<project>"
        const val WORK = "<work>"
        const val TEMPORARY = "<temp>"
        const val HOME = "<home>"
        const val USER = "<user>"
        const val HIDDEN = "<hidden>"
        const val SEPARATOR = """[\\/]{1,2}"""

        /** The end of a path: "C:\Users\ann" is not a part of "C:\Users\anna", "C:\Users\ann.b" or "C:\Users\ann-b". */
        const val PATH_END = """(?![\p{L}\p{N}_-]|\.[\p{L}\p{N}])"""
        const val NAME_START = """(?<![\p{L}\p{N}])"""
        const val NAME_END = """(?![\p{L}\p{N}])"""
        val EXTENSION = Regex("[A-Za-z0-9]{1,5}")

        /** The folder of a user in a path that is not under the known folders (also the short names of Windows). */
        val USER_FOLDER = Regex("""([\\/]{1,2}(?:Users|home|Documents and Settings)[\\/]{1,2})[^\\/\r\n:*?"<>|']+""", RegexOption.IGNORE_CASE)
    }
}

/** B-87: the error and the end of the detection log for a report of a failed detection, as the app sends them. */
internal object DetectionReport {
    /** The end of run.log: a run of one hour writes about 16 KB. */
    const val RUN_LOG_BYTES = 32 * 1024

    /** The start of error.log (the stack trace): the first lines name the fault. */
    const val ERROR_LOG_BYTES = 64 * 1024

    /**
     * The error text: the text of the run ([raw], an error code or a text), and under it the text on the screen
     * ([shown], in the app language) when it is different. Not longer than the limit of the contract.
     */
    fun error(raw: String, shown: String, paths: PersonalPaths): String? =
        FeedbackRules.errorText(paths.clean(if (shown.isBlank() || shown.trim() == raw.trim()) raw else "$raw\n\nOn the screen: $shown"))

    /**
     * The end of [runLog] and the stack trace of the run (error.log in the same folder), or null with no file. A run
     * writes the two files again, so read them before a new run starts.
     */
    fun log(runLog: File?, paths: PersonalPaths): String? {
        runLog ?: return null
        val run = FeedbackLog.tail(runLog, RUN_LOG_BYTES).toString(Charsets.UTF_8)
        val fault = runCatching {
            File(runLog.absoluteFile.parentFile, "error.log").takeIf { it.isFile }?.inputStream()?.use { it.readNBytes(ERROR_LOG_BYTES) }?.toString(Charsets.UTF_8)
        }.getOrNull().orEmpty()
        val parts = listOf("run.log" to run, "error.log" to fault).filter { it.second.isNotBlank() }
        if (parts.isEmpty()) return null
        return paths.clean(parts.joinToString("\n\n") { (name, text) -> "$name:\n${text.trim()}" }) + "\n"
    }
}
