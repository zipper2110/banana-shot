package org.litvin.ui.tabs.points.detect

import org.litvin.points.PointV1

/**
 * B-87 (the author, 2026-12-23): the rules that tell "this detection went badly", for the three moments of the window
 * that asks the user to write to the author. No Swing. The limits come from the study of S3 on the lab matches
 * (`docs/backlog.md`, B-87).
 *
 * The repair share of a review: (declined + brought back + added by hand) / final points, with the counts of
 * [ReviewTally] (declined = detected - kept). Moved starts and ends do not count: they show the cut style of the user.
 */
internal object PoorDetection {
    /**
     * After the review: the repair share is bad at this percent or more (0.26). The worst real good match had 0.17.
     * Whole percents, so that the limit is exact (no floating point error at 26 of 100).
     */
    const val REPAIR_PERCENT = 26

    /** The user left the review early: the rule looks at the checked part only from this percent of the review items. */
    const val EARLY_PERCENT = 20

    /**
     * The review (finished, or the checked part of a review that the user left) must have this many review items or
     * more: with fewer, the repair share is only noise (S3: 10 to 20 points are not stable, about 30 are). For example
     * a second run that adds 4 points, and the user declines 1: 33 %.
     */
    const val MIN_REVIEW_ITEMS = 30

    /** Before the review: an almost empty result has fewer points than this for each hour of the range. Good: 81-127. */
    const val MIN_POINTS_PER_HOUR = 30.0

    /**
     * Before the review: no check for a shorter range (S2 proposal). At 20 min the limit is 10 points, and a good match
     * has 27 or more points in 20 min (81 for each hour): a long break of some minutes cannot make a good clip fire.
     * In a shorter clip a few points more or less decide, so the count tells nothing.
     */
    const val MIN_RANGE_S = 20 * 60

    /** [FAILED] (the author, 2026-12-27): the run ended with an error ([Facts.failure]). */
    enum class Moment { DETECTED, REVIEWED, LEFT, FAILED }

    /**
     * The facts of a poor detection, for the window (design option 2, "Facts first").
     * - [points]: the points that the detection found ([Moment.DETECTED]), or the final points of the review (or of the
     *   checked part).
     * - [rangeSeconds]: the length of the detected range (the video when the run had no range); 0 when not known.
     * - [declined], [back], [added], [kept]: the counts of the review (of the checked part, for [Moment.LEFT]); 0 before
     *   the review. [kept] is "right as found" (the detected points that stay, with their bounds moved or not).
     * - [moved]: the kept points with a start or an end moved by more than 1 s ([ReviewTally.moved]). Only for the
     *   window: moved bounds are not a repair of the rule.
     */
    data class Facts(
        val moment: Moment,
        val points: Int,
        val rangeSeconds: Int,
        val detected: Int = 0,
        val declined: Int = 0,
        val back: Int = 0,
        val added: Int = 0,
        val kept: Int = 0,
        val moved: Int = 0,
        val failure: Failure? = null,
    )

    /**
     * A failed detection for the window ([Moment.FAILED]).
     * - [count]: the failed detections in a row, 1 or more.
     * - [shown]: the error text that the failed page shows.
     * - [error], [log]: the error and the end of the log for the report, with no personal path and no video name
     *   ([org.litvin.feedback.DetectionReport]). They are read when the run fails, because a new run writes its log again.
     * - [source]: the object of this one failure (the state of the run, or a token of the import). The failed page finds
     *   with it that the user sent the report of this failure ([PoorDetectionAsk.isSent]).
     */
    data class Failure(val shown: String, val error: String?, val log: String?, val count: Int = 1, val source: Any? = null) {
        val facts: Facts get() = Facts(Moment.FAILED, points = 0, rangeSeconds = 0, failure = this)

        companion object {
            /** The failure of the ended run [state], or null for a stop by the user. */
            fun of(state: org.litvin.autodetect.DetectState.Failed): Failure? {
                val raw = state.message ?: return null
                return of(state.projectDir, raw, DetectTexts.error(raw), state.logFile, state.videos, state)
            }

            /** The failure with the text [raw] of the run (or of the import) and the text [shown] on the screen. */
            fun of(projectDir: java.io.File?, raw: String, shown: String, logFile: java.io.File?, videos: List<java.io.File>, source: Any? = null): Failure {
                val paths = org.litvin.feedback.PersonalPaths(videos, projectDir, logFile?.absoluteFile?.parentFile)
                return Failure(shown, org.litvin.feedback.DetectionReport.error(raw, shown, paths), org.litvin.feedback.DetectionReport.log(logFile, paths),
                    source = source)
            }
        }
    }

    /**
     * Before the review: the points that the detection found in its range: the rallies of [result] as the import reads
     * them, with no rally outside [rangeMs] (the trim that the import uses). Not the points that the import added: the
     * import skips a rally at a point of the project and fills older clips, so a good second run can add few or none.
     */
    fun foundPoints(result: org.litvin.autodetect.DetectResult, rangeMs: LongRange? = result.rangeMs()): Int =
        org.litvin.autodetect.DetectImport.importRallies(result).count { rally ->
            val start = Math.round(rally.start * 1000)
            val end = Math.round(rally.end * 1000)
            rangeMs == null || (start >= rangeMs.first && end <= rangeMs.last)
        }

    /** The length of the detected range of [result] in whole seconds: the range, or the video when the run had none. */
    fun rangeSeconds(result: org.litvin.autodetect.DetectResult): Int =
        result.range?.takeIf { it.size == 2 }?.let { (it[1] - it[0]).toInt() } ?: result.videoSeconds

    /** Before the review: the facts when [points] in [rangeSeconds] are fewer than [MIN_POINTS_PER_HOUR], else null. */
    fun detected(points: Int, rangeSeconds: Int): Facts? {
        if (rangeSeconds < MIN_RANGE_S) return null
        // points / hours < limit, with no division
        if (points * 3600.0 >= MIN_POINTS_PER_HOUR * rangeSeconds) return null
        return Facts(Moment.DETECTED, points, rangeSeconds)
    }

    /**
     * After a finished review: the facts when [tally] has [MIN_REVIEW_ITEMS] review items or more and its repair share is
     * [REPAIR_PERCENT] or more, else null. A bad almost empty result still fires when the user adds many points: each
     * added point is an item.
     */
    fun reviewed(tally: ReviewTally, rangeSeconds: Int): Facts? = repairs(tally, Moment.REVIEWED, rangeSeconds)

    /**
     * The user left the review: the rule of [reviewed] on the checked part ([checked], see [checkedPart]), only when the
     * checked part has [MIN_REVIEW_ITEMS] review items or more and [EARLY_PERCENT] or more of the items of [all].
     */
    fun leftEarly(checked: ReviewTally, all: ReviewTally, rangeSeconds: Int): Facts? {
        val items = items(checked)
        if (items * 100L < EARLY_PERCENT.toLong() * items(all)) return null
        return repairs(checked, Moment.LEFT, rangeSeconds)
    }

    /** The review items: each detected point (kept or declined), each point brought back, and each point added. */
    fun items(tally: ReviewTally): Int = tally.detected + tally.back + tally.added

    /**
     * The repair share rule, only with [MIN_REVIEW_ITEMS] review items or more. Zero final points (the user deleted all
     * detected points and added none): the share has no value, so the rule needs no division: with 30 items or more it
     * is bad (all of them were repairs).
     */
    private fun repairs(tally: ReviewTally, moment: Moment, rangeSeconds: Int): Facts? {
        if (items(tally) < MIN_REVIEW_ITEMS) return null
        val declined = tally.detected - tally.kept
        val repairs = declined + tally.back + tally.added
        if (repairs == 0) return null
        // repairs / final >= limit, with no division (final 0: bad)
        if (repairs * 100L < REPAIR_PERCENT.toLong() * tally.final) return null
        return Facts(moment, tally.final, rangeSeconds, tally.detected, declined, tally.back, tally.added, tally.kept, tally.moved)
    }

    /**
     * The checked part of a review that the user left: the time from the start up to the start of the first open
     * detected point (an automatic point that is not checked). With no open point, the whole list. Returns the end (ms)
     * of the part; null when the list has no point.
     */
    fun checkedPartEnd(points: List<PointV1>): Int? {
        if (points.isEmpty()) return null
        return points.filter { it.auto?.checked == false }.minOfOrNull { it.startMs } ?: Int.MAX_VALUE
    }

    /**
     * The [ReviewTally] of the part before [end] ([checkedPartEnd]): the points of the list that start before it, and the
     * detected points that start before it (a deleted point by its bounds at the first open of the review).
     */
    fun checkedPart(
        end: Int,
        detectedIds: List<String>,
        existingIds: Set<String>,
        backIds: Set<String>,
        firstBounds: Map<String, List<Int>>,
        points: List<PointV1>,
    ): ReviewTally {
        val part = points.filter { it.startMs < end }
        val inList = points.associateBy { it.id }
        val detected = detectedIds.filter { id ->
            val start = inList[id]?.startMs ?: firstBounds[id]?.firstOrNull() ?: return@filter false
            start < end
        }
        return ReviewTally.of(detected, existingIds, backIds, firstBounds, part, serveReads = 0, serveMatched = 0)
    }
}
