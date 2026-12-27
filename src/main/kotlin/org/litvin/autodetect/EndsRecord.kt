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
 * - [switches] (A197 item 34): the answers "They stayed on their ends" (changes = false: from that game on the players
 *   keep their ends) and "They changed ends here" (changes = true: from that game on the standard end changes again).
 *   Each switch has its point and the game of the point (counted from 0) when the user answered. Since 2026-12-17 the
 *   user's "Dismiss" of a warning across games added a switch with the same rule: from that game on the review takes the
 *   ends that the video shows in that game as right. Since 2026-12-27 (the user) the answer "Players didn't change ends"
 *   or "Players changed ends" adds that switch, and "Dismiss" adds none.
 * - [dismissed] (the user, 2026-12-17): the points whose end warnings the user closed with "Dismiss" (the server end
 *   inside a game, and the check across games at that point). They stay closed after the review opens again. Since
 *   2026-12-27 the check across games goes past a dismissed point with the expected ends of the rule.
 * - [dismissedChecks] (the user, 2026-12-18): the facts of the serve side warnings and the server changes inside a game
 *   that the user closed with "Dismiss". A warning stays closed while its facts are the same: the kind, the point, the
 *   serve side of the video and of the score (or the two servers), and the points before it in its game with their
 *   winners.
 */
data class EndsRecord(
    val version: Int = 1,
    val firstPoint: String? = null,
    val firstServer: Int? = null,
    val skipped: Boolean = false,
    val switches: List<EndsSwitch> = emptyList(),
    val dismissed: List<String> = emptyList(),
    val dismissedChecks: List<String> = emptyList(),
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

/** A197 item 34: a switch of the end rule at the game of [point] ([game] when the user answered; see [EndsRecord]). */
data class EndsSwitch(val point: String = "", val game: Int = 0, val changes: Boolean = false)
