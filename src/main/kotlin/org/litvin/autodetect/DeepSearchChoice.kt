package org.litvin.autodetect

import java.io.File

/**
 * B-83 (the author, 2026-12-21): the deep search setting of one match, saved in the project
 * (`autodetect/deep-search.json`), next to the singles or doubles choice ([MatchFormatChoice]). Off by default: a project
 * with no file (all projects of before) reads as off. The run gets it in [DetectSettings.deepSearch]. The app has no
 * control for it yet (the place and the text of the control are open for the author).
 */
object DeepSearchChoice {
    const val FILE_NAME = "deep-search.json"

    /** The file content. */
    data class Saved(val on: Boolean = false)

    /** True when the deep search is on for the project in [projectDir]; false with no file or a file that cannot be read. */
    fun read(projectDir: File): Boolean = runCatching {
        val file = File(File(projectDir, DetectImport.FOLDER), FILE_NAME)
        file.isFile && DetectJson.mapper.readValue(file, Saved::class.java).on
    }.getOrDefault(false)

    /** Saves the setting [on] of the project in [projectDir]. */
    fun write(projectDir: File, on: Boolean) {
        val folder = File(projectDir, DetectImport.FOLDER).apply { mkdirs() }
        org.litvin.JsonFileIO.writeAtomically(DetectJson.mapper, File(folder, FILE_NAME).absolutePath, Saved(on))
    }
}
