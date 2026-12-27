package org.litvin.autodetect

import org.litvin.i18n.tr
import java.io.File
import java.io.IOException

/**
 * A fault of a run with a known cause. [message] is an error code of [DetectErrors] (the "@error" line of run.log), so
 * that the failed page shows the text in the app language.
 */
class DetectProblem(code: String, cause: Throwable? = null) : Exception(code, cause)

/**
 * The error codes of the Rough runner and their texts (the "@error" line of a run, and the warnings of a result). A code
 * is a word, then its values separated by spaces; a file or a folder is the last value (it can have spaces). The disk
 * code "disk <free GB> <need GB> <stage>" of the lab script has its text in the UI ([of] uses it for a full disk).
 */
object DetectErrors {
    /** "cpp-runtime <version> <path of msvcp140.dll>": the C++ runtime is too old for ONNX Runtime. */
    const val CPP_RUNTIME = "cpp-runtime"

    /** "ort-load <file name>": ONNX Runtime does not load, because Windows does not find this file (B-85, [OrtLoad]). */
    const val ORT_LOAD = "ort-load"

    /** "tool-start <ffmpeg or ffprobe> <Windows error number or ->": the program did not start. */
    const val TOOL_START = "tool-start"

    /** "bad-video <file name>": ffprobe or ffmpeg could not read the video. */
    const val BAD_VIDEO = "bad-video"

    /** "no-pictures <file name>": the video has no pictures that the run can use (too short or damaged). */
    const val NO_PICTURES = "no-pictures"

    /** "no-sound [<file name>]": the video (with a name) or all files of the match (no name) have no sound. */
    const val NO_SOUND = "no-sound"

    /** "no-models <folder>": the model files are not there. */
    const val NO_MODELS = "no-models"

    /** "work-folder <folder>": the run cannot write to its work folder. */
    const val WORK_FOLDER = "work-folder"

    /** "memory": the Java heap was full. */
    const val MEMORY = "memory"

    /** The warning of a result when the serve step stopped with an error: the rows stay, with no server and no side. */
    const val SERVE_FAILED = "serve-failed"

    /**
     * The start of the text for a match range that is outside the video or too short. It is a text and not a code, so the
     * failed page shows it as it is; the statistics know it by this start.
     */
    const val RANGE_TEXT = "The match range "

    /** The first word of the disk code. */
    const val DISK = "disk"

    /** Windows error 4551: an App Control policy blocked the program (a tester PC: unsigned bundled programs). */
    const val APP_CONTROL_BLOCK = 4551

    /** The free space under which a write fault counts as a full disk. */
    const val FULL_DISK_BYTES = 64L * 1024 * 1024

    fun cppRuntime(version: String, dll: File) = "$CPP_RUNTIME $version ${dll.absolutePath}"

    fun ortLoad(file: String) = "$ORT_LOAD $file"

    /** Windows and Linux write "error=2"; macOS writes "Exec failed, error: 2". */
    fun toolStart(tool: String, e: IOException): String =
        "$TOOL_START $tool ${Regex("error(?:=|:\\s*)(\\d+)").find(e.message.orEmpty())?.groupValues?.get(1) ?: "-"}"

    fun badVideo(video: File) = "$BAD_VIDEO ${video.name}"

    fun noPictures(video: File) = "$NO_PICTURES ${video.name}"

    fun noSound(video: File?) = if (video == null) NO_SOUND else "$NO_SOUND ${video.name}"

    fun noModels(folder: File) = "$NO_MODELS ${folder.absolutePath}"

    fun workFolder(folder: File) = "$WORK_FOLDER ${folder.absolutePath}"

    /**
     * The "@error" text of the fault [e] of a run with the work folder [work] in the stage [stage] (a stage code; empty:
     * the start): the code of a [DetectProblem]; [MEMORY] for a full Java heap; the disk code "disk - - <stage>" for a
     * write fault when the disk of [work] has less than [FULL_DISK_BYTES] free; else the message of [e].
     */
    fun of(e: Throwable, work: File, stage: String, free: (File) -> Long = { it.usableSpace }): String = when {
        e is DetectProblem -> e.message.orEmpty()
        e is OutOfMemoryError -> MEMORY
        e is IOException && runCatching { free(work) }.getOrDefault(Long.MAX_VALUE) in 0 until FULL_DISK_BYTES ->
            "$DISK - - ${stage.ifEmpty { "-" }}"
        else -> e.message ?: e.javaClass.simpleName
    }

    /** The text of an error code or of a warning code in the app language; null when [raw] is not a code of this object. */
    fun text(raw: String): String? {
        val words = raw.trim().split(' ')
        val rest = { from: Int -> words.drop(from).joinToString(" ") }
        return when (words[0]) {
            CPP_RUNTIME -> if (words.size >= 2) tr("detect.error.cppRuntime", "version" to words[1]) else null
            ORT_LOAD -> if (words.size >= 2) tr("detect.error.ortLoad", "file" to rest(1)) else null
            TOOL_START -> if (words.size < 3) null
                else if (words[2] == APP_CONTROL_BLOCK.toString()) tr("detect.error.toolBlocked", "tool" to words[1])
                else tr("detect.error.toolStart", "tool" to words[1], "code" to if (words[2] == "-") "?" else words[2])
            BAD_VIDEO -> if (words.size >= 2) tr("detect.error.badVideo", "file" to rest(1)) else null
            NO_PICTURES -> if (words.size >= 2) tr("detect.error.noPictures", "file" to rest(1)) else null
            NO_SOUND -> if (words.size >= 2) tr("detect.error.noSound", "file" to rest(1)) else tr("detect.error.noSoundAll")
            NO_MODELS -> if (words.size >= 2) tr("detect.error.noModels", "folder" to rest(1)) else null
            WORK_FOLDER -> if (words.size >= 2) tr("detect.error.workFolder", "folder" to rest(1)) else null
            MEMORY -> if (words.size == 1) tr("detect.error.memory") else null
            SERVE_FAILED -> if (words.size == 1) tr("detect.wiz.serveFailed") else null
            else -> null
        }
    }
}
