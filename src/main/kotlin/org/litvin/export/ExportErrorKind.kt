package org.litvin.export

import org.litvin.MacSecurityBlock
import org.litvin.WindowsSecurityBlock

/**
 * The kind of the error of an export, from the exit code and the output of ffmpeg. The app shows a clear text for each
 * kind that it knows. For [OTHER], it opens the feedback form with the error, so that the author learns the cause.
 */
enum class ExportErrorKind {
    /** The disk of the output folder is full. */
    DISK,

    /** The system does not let ffmpeg read the source or write the output. */
    PERMISSION,
    MEMORY,

    /** ffmpeg cannot open the source video, for example a file that is damaged or not complete. */
    BAD_VIDEO,

    /** The encoder did not open or stopped. */
    ENCODER,

    /** A file could not be read or written, for example because the disk is not connected any more. */
    ACCESS_LOST,

    /** The system, the user or another program stopped ffmpeg. */
    STOPPED,

    /** Windows or macOS security blocked ffmpeg. */
    BLOCKED,
    OTHER,
    ;

    companion object {
        /** The kind for a fault of the app itself during the export, for example when it cannot write a file. */
        fun ofFault(cause: Throwable): ExportErrorKind {
            val text = generateSequence(cause) { it.cause }.take(5).joinToString(" ") { it.toString() }.lowercase(java.util.Locale.ROOT)
            return when {
                cause is OutOfMemoryError -> MEMORY
                "no space left" in text || "not enough space" in text -> DISK
                "accessdenied" in text || "access is denied" in text || "permission denied" in text -> PERMISSION
                else -> OTHER
            }
        }

        /** The kind for an ffmpeg that did not start. */
        fun ofStart(cause: Throwable, osName: String = System.getProperty("os.name").orEmpty()): ExportErrorKind = when {
            MacSecurityBlock.isMac(osName) && MacSecurityBlock.isLoadBlock(cause) -> BLOCKED
            WindowsSecurityBlock.isBlockError(WindowsSecurityBlock.createProcessError(cause)) -> BLOCKED
            else -> OTHER
        }

        /** The kind for an ffmpeg that stopped with [exitCode] and wrote [output]. */
        fun ofExit(exitCode: Int, output: String, osName: String = System.getProperty("os.name").orEmpty()): ExportErrorKind {
            if (MacSecurityBlock.isMac(osName) && MacSecurityBlock.isKilledAtStart(exitCode, output)) return BLOCKED
            val lines = FfmpegOutput.lastLines(output).map { it.lowercase(java.util.Locale.ROOT) }
            TEXTS.firstOrNull { (_, texts) -> lines.any { line -> texts.any { it in line } } }?.let { return it.first }
            return if (exitCode in KILL_CODES) STOPPED else OTHER
        }

        /** 128 and the number of the signal: SIGINT, SIGKILL and SIGTERM. A crash of ffmpeg (SIGSEGV) is not here. */
        private val KILL_CODES = setOf(130, 137, 143)

        /**
         * The texts of ffmpeg, in lower case. The first kind with a text wins: a full disk also gives errors of the
         * encoder. ffmpeg writes its system errors in English on all systems.
         */
        private val TEXTS = listOf(
            // NVIDIA also writes "out of memory" when too many programs use the encoder. The software encoder helps.
            ENCODER to listOf("openencodesessionex failed"),
            DISK to listOf("no space left on device", "disk quota exceeded"),
            PERMISSION to listOf("permission denied", "operation not permitted"),
            MEMORY to listOf("cannot allocate memory", "out of memory"),
            BAD_VIDEO to listOf(
                "moov atom not found", "error opening input: invalid data found",
                // A part of the video has no picture, because the file is cut off. ffmpeg cannot join it to the other parts.
                "do not match the corresponding output link",
            ),
            ACCESS_LOST to listOf("input/output error", "error opening input: no such file or directory"),
            ENCODER to listOf("error while opening encoder", "cannot create compression session", "error encoding frame", "error submitting video frame to the encoder"),
            STOPPED to listOf("exiting normally, received signal"),
        )
    }
}

/** Reads the end of the ffmpeg output. The app runs ffmpeg with `-progress`, so the output has many `key=value` lines. */
object FfmpegOutput {
    private const val LINES = 40
    private val PROGRESS = Regex("""^(frame=.*|[a-z_0-9]+=\S*)$""")
    private val ERROR = Regex("""error|fail|invalid|cannot|could not|unable|unsupported|exceeds|denied|no space|not divisible|not found|do not match""", RegexOption.IGNORE_CASE)

    /** The last lines without the progress values, oldest first. */
    fun lastLines(output: String, count: Int = LINES): List<String> =
        output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !PROGRESS.matches(it) }.toList().takeLast(count)

    /**
     * The line that tells the cause: the first error after the last progress report. The last line of ffmpeg is often
     * only "Conversion failed!". Without an error line, the result is the last line, or null for no text.
     */
    fun errorLine(output: String): String? =
        lastLines(output.substringAfterLast("progress=continue")).firstOrNull { ERROR.containsMatchIn(it) } ?: lastLines(output).lastOrNull()
}
