package org.litvin.autodetect

import java.io.File

/**
 * The user (2026-12-14, "Singles or doubles, no names (user)"): the singles or doubles choice of the players step, saved
 * in the project (`autodetect/match-format.json`). Only this choice sets the format of a run ([DetectSettings.format]):
 * the names of the players do not. A project of before has no file, so the user picks on its next run.
 */
object MatchFormatChoice {
    const val FILE_NAME = "match-format.json"

    /** The file content. */
    data class Saved(val format: String? = null)

    /** The saved choice of the project in [projectDir] ([DetectSettings.FORMAT_SINGLES] or [DetectSettings.FORMAT_DOUBLES]), or null. */
    fun read(projectDir: File): String? = runCatching {
        val file = File(File(projectDir, DetectImport.FOLDER), FILE_NAME)
        if (!file.isFile) return null
        DetectJson.mapper.readValue(file, Saved::class.java).format?.takeIf(::valid)
    }.getOrNull()

    /** Saves the choice [format] of the project in [projectDir]. */
    fun write(projectDir: File, format: String) {
        require(valid(format)) { "format: $format" }
        val folder = File(projectDir, DetectImport.FOLDER).apply { mkdirs() }
        org.litvin.JsonFileIO.writeAtomically(DetectJson.mapper, File(folder, FILE_NAME).absolutePath, Saved(format))
    }

    private fun valid(format: String) = format == DetectSettings.FORMAT_SINGLES || format == DetectSettings.FORMAT_DOUBLES
}
