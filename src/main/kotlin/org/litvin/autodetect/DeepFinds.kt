package org.litvin.autodetect

/**
 * B-83: one find of the deep search, in `result.json` ("deepSearch" > "finds"). The deep search reads the gaps between
 * the rows and finds a serve: [toss] is the time of the toss on the timeline in s, [end] the end of the possible point
 * in s ([DeepFinds.pointEnd]). [serverNear] and [serveSide] ("deuce" or "ad") are there only when the deep search is
 * sure of both ([serveSure] true); else they are null. [r1Start] and [r1End]: the R1 row of the run whose start the toss
 * is (the engine joins them, S5); the review then gives the serve to that R1 row and shows no second row.
 */
data class DeepFind(
    val toss: Double = 0.0,
    val end: Double = 0.0,
    val serverNear: Boolean? = null,
    val serveSide: String? = null,
    val serveSure: Boolean? = null,
    val r1Start: Double? = null,
    val r1End: Double? = null,
)

/**
 * B-83: the record of the deep search of a run (`result.json` "deepSearch"). [ran]: the deep search ran in this run (the
 * setting was on). [failed]: the deep search had a fault (no finds; the rows stay). [engine]: the id of the engine.
 * [gaps] and [gapSeconds]: the gaps that it read. [skippedGaps] and [skippedSeconds]: the complete gaps that it did not
 * read (0 in a result of before). [finds]: its finds in time order. A result with
 * no "deepSearch" is of a run with the setting off (or of before). The accuracy numbers of the lab read the runs with
 * the deep search apart with [ran].
 */
data class DeepSearchRecord(
    val ran: Boolean = false,
    val engine: String? = null,
    val failed: Boolean = false,
    val gaps: Int = 0,
    val gapSeconds: Double = 0.0,
    val skippedGaps: Int = 0,
    val skippedSeconds: Double = 0.0,
    val finds: List<DeepFind> = emptyList(),
)

/**
 * B-83: the only place of the rules of the deep search finds in the review. A find is a possible point, as an R1
 * candidate ([WarningCandidates]). Nothing goes into the points without the review.
 */
object DeepFinds {
    /**
     * The serve motion before the toss time of a find. S3 lab (start-facts.html): toss - 0.56 s cuts no toss in 89
     * points (the manager, 2026-12-22).
     */
    const val TOSS_LEAD_S = 0.56

    /**
     * The start of the possible point of a find with the toss at [toss] s. The user's "Time before the rally" comes on
     * top of it when the user makes it a point, as for the rows. The only place of this rule: a change here changes all
     * finds, also of results of before.
     */
    fun pointStart(toss: Double): Double = toss - TOSS_LEAD_S

    /**
     * The longest possible point of a find, from the toss (a temporary value, as [pointStart]). S3 lab (the m1220 tosses
     * against the truth points): the end of the point is median 6.45 s and at most 9.7 s after the toss (S5, 2026-12-22).
     */
    const val MAX_LEN_S = 9.0

    /**
     * The end of the possible point of a find with the toss at [toss] s: [limit] (the start of the next row, or the end
     * of the match range), at most [MAX_LEN_S] after the toss.
     */
    fun pointEnd(toss: Double, limit: Double): Double = minOf(limit, toss + MAX_LEN_S)

    /** The start of the point id of a possible point of the deep search: `cand:deep:<toss ms>`. */
    const val DEEP_ID = "cand:deep:"

    /** The name of the rule in the records of the review. */
    const val RULE = "deepSearch"

    /**
     * The find of [finds] that S5 joined to the R1 row [startMs] to [endMs] (its [DeepFind.r1Start] to [DeepFind.r1End]
     * overlaps the row), or null.
     */
    fun joined(finds: List<DeepFind>, startMs: Long, endMs: Long): DeepFind? = finds.firstOrNull { f ->
        val a = f.r1Start ?: return@firstOrNull false
        val b = f.r1End ?: return@firstOrNull false
        Math.round(a * 1000) < endMs && startMs < Math.round(b * 1000)
    }

    /** A possible point of a find: [startMs] to [endMs] on the timeline, and the [find]. */
    data class Candidate(val startMs: Long, val endMs: Long, val find: DeepFind) {
        val id: String get() = DEEP_ID + Math.round(find.toss * 1000)
    }

    /**
     * The possible points of [finds] that overlap none of [blocked] (start to end in ms, the end not included): the rows
     * of the run, the points, the warning and R1 candidates and the decided records. So a find never shows a second
     * time for a time that the review shows already. A find whose start is not before its end goes. In time order.
     */
    fun candidates(finds: List<DeepFind>, blocked: List<LongRange>): List<Candidate> =
        finds.map { f -> Candidate(maxOf(0L, Math.round(pointStart(f.toss) * 1000)), Math.round(f.end * 1000), f) }
            .filter { c -> c.endMs > c.startMs && blocked.none { c.startMs < it.last && it.first < c.endMs } }
            .sortedBy { it.startMs }
}
