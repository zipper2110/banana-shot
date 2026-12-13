package org.litvin.autodetect

import com.fasterxml.jackson.annotation.JsonIgnore
import org.litvin.JsonFileIO
import java.io.File

/**
 * A197 item 33 (the user, gap-program row "Serve check across games"): the answers of the release review for the ends
 * of the players, in `autodetect/ends.json` of the project.
 * - [firstPoint], [firstServer]: the first point with a sure server end, and the player (1 or 2) that serves there.
 *   With this answer the review checks the server end of each game against the end changes of the rules.
 * - [skipped]: the user skipped the question. Then there is no check across games.
 * - [stayed]: the points where the user said "They stayed on their ends". From the game of the first of them on, the
 *   expected ends follow the video: no check across games.
 */
data class EndsRecord(
    val version: Int = 1,
    val firstPoint: String? = null,
    val firstServer: Int? = null,
    val skipped: Boolean = false,
    val stayed: List<String> = emptyList(),
) {
    @get:JsonIgnore
    val answered: Boolean get() = firstPoint != null && firstServer != null

    companion object {
        fun file(projectDir: File) = File(File(projectDir, DetectImport.FOLDER), "ends.json")

        /** The record of the project, or an empty record when there is none or it does not open. */
        fun read(projectDir: File): EndsRecord = runCatching {
            file(projectDir).takeIf { it.isFile }?.let { DetectJson.mapper.readValue(it, EndsRecord::class.java) }
        }.getOrNull() ?: EndsRecord()

        fun write(projectDir: File, record: EndsRecord) {
            val file = file(projectDir).apply { parentFile.mkdirs() }
            JsonFileIO.writeAtomically(DetectJson.mapper, file.absolutePath, record)
        }
    }
}
