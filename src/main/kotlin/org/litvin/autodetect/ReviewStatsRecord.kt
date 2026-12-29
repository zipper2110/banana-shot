package org.litvin.autodetect

import org.litvin.JsonFileIO
import java.io.File

/**
 * The review accuracy (the user, 2026-12-15): what the release review keeps for the analytics of one detection run, in
 * `autodetect/review-stats.json` of the project. Only the analytics of the app read it.
 * - [importFile]: the run, as the name of its import record. A newer import starts a new record.
 * - [bounds]: the bounds (start and end in ms) of each detected point at the first open of the review for the run.
 *   The import record has no bounds, so the "moved by more than 1 s" check compares with these.
 * - [looked]: the points that the user selected in the list, in all opens of the review for the run.
 * - [gapAdded]: the points that the user added at a gap row of the review (not by "Add point after").
 * - [sent]: the finished review went to the analytics. A run sends once.
 * - [activeSeconds]: the active seconds of all opens of the review for the run (detection steps, the author
 *   2026-12-18). An older file has no value: 0.
 */
data class ReviewStatsRecord(
    val version: Int = 1,
    val importFile: String? = null,
    val bounds: Map<String, List<Int>> = emptyMap(),
    val looked: Set<String> = emptySet(),
    val gapAdded: Set<String> = emptySet(),
    val sent: Boolean = false,
    val activeSeconds: Long = 0,
) {
    companion object {
        fun file(projectDir: File) = File(File(projectDir, DetectImport.FOLDER), "review-stats.json")

        /** The record of the project, or null when there is none or it does not open. */
        fun read(projectDir: File): ReviewStatsRecord? = runCatching {
            file(projectDir).takeIf { it.isFile }?.let { DetectJson.mapper.readValue(it, ReviewStatsRecord::class.java) }
        }.getOrNull()

        fun write(projectDir: File, record: ReviewStatsRecord) {
            val file = file(projectDir).apply { parentFile.mkdirs() }
            JsonFileIO.writeAtomically(DetectJson.mapper, file.absolutePath, record)
        }

        /** The newest import record of the project and its file name, or null. The same file as [DetectImport.newestRun]. */
        fun newestImport(projectDir: File): Pair<String, ImportRecord>? = runCatching {
            val file = File(projectDir, DetectImport.FOLDER)
                .listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
                ?.maxByOrNull { it.name } ?: return null
            file.name to DetectJson.mapper.readValue(file, ImportRecord::class.java)
        }.getOrNull()
    }
}
