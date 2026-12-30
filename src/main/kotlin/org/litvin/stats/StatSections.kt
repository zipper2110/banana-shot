package org.litvin.stats

import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectLevel
import org.litvin.i18n.tr
import org.litvin.scoring.Sport
import org.litvin.shared.util.Edition
import java.io.File

/**
 * The groups of the Stats tab with the Advanced numbers, in display order (design/stats-advanced/options-3.html, the
 * decision "Layout of the Stats tab with the Advanced numbers" of 2026-12-30). Serve and shots come first, because
 * players look at them most. The serve group has the return rows too, after the serve rows and before the serve maps,
 * so that all serve and return numbers are in one place (the user, 2026-12-31). [SHOTS] has only numbers from the
 * detection.
 * The ratings (experimental) come first, directly after the momentum chart: the overall picture of the match before
 * the details (the user, 2026-12-30).
 */
enum class StatSection(
    /** The group of the classic tab with the same title. */
    val classic: StatGroup,
) {
    RATINGS(StatGroup.RATINGS),
    OVERVIEW(StatGroup.OVERVIEW),
    SERVE(StatGroup.SERVE),
    SHOTS(StatGroup.SHOTS),
    ENDINGS(StatGroup.ENDINGS),
    PRESSURE(StatGroup.PRESSURE),
    POINT_LENGTH(StatGroup.POINT_LENGTH),
    TIME(StatGroup.TIME),
    ;

    fun title(sport: Sport): String = classic.title(sport)

    /** The name in the row of group names: short for the ratings, so that the row stays on one line. */
    fun chipTitle(sport: Sport): String = if (this == RATINGS) tr("stats.jump.ratings") else title(sport)

    /** True for a group with only numbers from the detection. */
    val detection: Boolean get() = this == SHOTS

    companion object {
        /** The return rows: in the serve group, after the serve rows. */
        private val RETURN_ROWS = listOf(
            MatchStat.RETURN_POINTS_WON,
            MatchStat.RETURN_GAMES_WON,
            MatchStat.FIRST_SERVE_RETURN_POINTS_WON,
            MatchStat.SECOND_SERVE_RETURN_POINTS_WON,
        )

        /** The rows that come first in the Serve group: the points and games on serve, as in the mockup. */
        private val SERVE_FIRST = listOf(MatchStat.SERVICE_POINTS_WON, MatchStat.SERVICE_GAMES_WON)

        fun of(stat: MatchStat): StatSection = entries.first { it.classic == stat.group }

        /** All rows in the order of the tab with the Advanced numbers: by group, then in the order of each group. */
        /** The rows where the smaller value is better in the tab with the Advanced numbers (the build spec of S7). */
        val LOWER_IS_BETTER: Set<MatchStat> = setOf(
            MatchStat.DOUBLE_FAULTS, MatchStat.FORCED_ERRORS, MatchStat.UNFORCED_ERRORS,
            MatchStat.ERRORS_NET, MatchStat.ERRORS_LONG, MatchStat.ERRORS_WIDE,
        )

        val ORDER: List<MatchStat> = entries.flatMap { section ->
            when (section) {
                SERVE -> SERVE_FIRST + MatchStat.entries.filter { of(it) == SERVE && it !in SERVE_FIRST + RETURN_ROWS } + RETURN_ROWS
                else -> MatchStat.entries.filter { of(it) == section }
            }
        }
    }
}

/**
 * Decides if the Stats tab shows the Advanced numbers: only in the paid app, and only when the newest import of the
 * project comes from an Advanced result. Else the tab stays the classic tab. The answer is kept for each import file,
 * because a result file can be large.
 */
object AdvancedStats {
    private data class Key(val file: String, val modified: Long, val paid: Boolean)

    @Volatile
    private var last: Pair<Key, Boolean>? = null

    fun applies(projectDir: File, paid: Boolean = Edition.isPaid): Boolean {
        if (!paid) return false
        val newest = File(projectDir, DetectImport.FOLDER)
            .listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name } ?: return false
        val key = Key(newest.absolutePath, newest.lastModified(), paid)
        last?.let { (k, value) -> if (k == key) return value }
        val value = DetectImport.newestRun(projectDir)?.second?.let { DetectImport.levelOf(it, paid) == DetectLevel.ADVANCED } == true
        synchronized(this) { last = key to value }
        return value
    }
}
