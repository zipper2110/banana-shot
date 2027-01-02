package org.litvin.narration

import org.litvin.OverlaySpan
import org.litvin.export.narrator.MotionClock
import org.litvin.points.PointV1

/** The text of one narrator line (B-71), in the video language. */
data class NarrationLine(
    val text: String,
    /** The number of the line, for example "2" of the 2nd break point, or null. */
    val value: String? = null,
    /** The second line of a pop-up, for example the name of the player. */
    val detail: String? = null,
    /** The player (1 or 2) of the line. It sets the color. 0 when the line is for the two players. */
    val player: Int = 0,
    /** True for a break of serve. The tag then shows its text in green. */
    val good: Boolean = false,
)

enum class NarrationPlace { TAG, POPUP }

/**
 * A line with its time in an [OverlaySpan]. [fromMs] and [toMs] are times from the start of the span. [enters] is false
 * when the span before shows the same tag: then the tag does not come in again. [leaves] is the same for the end.
 */
data class NarrationCue(
    val place: NarrationPlace,
    val line: NarrationLine,
    val fromMs: Long,
    val toMs: Long,
    val enters: Boolean = true,
    val leaves: Boolean = true,
) {
    /** The time in the cue at [spanMs] after the start of the span. */
    fun clockAt(spanMs: Long) = MotionClock(spanMs - fromMs, toMs - fromMs, enters, leaves)

    /** The clock of an export event: libass counts the time from the start of the event. */
    fun exportClock() = MotionClock(null, toMs - fromMs, enters, leaves)
}

/** The cue of [place] on screen at [timeMs] of the time of the span, or null. */
fun OverlaySpan.cueAt(place: NarrationPlace, timeMs: Long): NarrationCue? =
    narration.firstOrNull { it.place == place && timeMs - startMs >= it.fromMs && timeMs - startMs < it.toMs }

/** A part of a span with one state of the board: with the tag [cue], or with no tag. */
data class BoardPart(val startMs: Long, val endMs: Long, val cue: NarrationCue?)

/** The parts of the span, in time order. A span with no tag is one part. */
fun OverlaySpan.boardParts(): List<BoardPart> {
    val parts = ArrayList<BoardPart>()
    var at = startMs
    for (cue in narration.filter { it.place == NarrationPlace.TAG }.sortedBy { it.fromMs }) {
        val from = (startMs + cue.fromMs).coerceIn(at, endMs)
        val to = (startMs + cue.toMs).coerceIn(from, endMs)
        if (to <= from) continue
        if (from > at) parts += BoardPart(at, from, null)
        parts += BoardPart(from, to, cue)
        at = to
    }
    if (at < endMs) parts += BoardPart(at, endMs, null)
    return parts
}

/**
 * The part of the span from [fromMs] to [toMs]. The narrator lines keep their time in the video: a line before [fromMs]
 * goes away, and a line that is on screen at [fromMs] comes in there.
 */
fun OverlaySpan.cutTo(fromMs: Long, toMs: Long): OverlaySpan {
    if (narration.isEmpty()) return copy(startMs = fromMs, endMs = toMs)
    val cut = fromMs - startMs
    val length = toMs - fromMs
    return copy(
        startMs = fromMs,
        endMs = toMs,
        narration = narration.mapNotNull { cue ->
            val from = (cue.fromMs - cut).coerceAtLeast(0L)
            val to = (cue.toMs - cut).coerceAtMost(length)
            if (to > from) cue.copy(fromMs = from, toMs = to) else null
        },
    )
}

/** The lines of one clip. [before] shows during the clip. [after] and [popup] show after it, because they tell its result. */
data class ClipLines(
    val before: NarrationLine? = null,
    /** True when [before] is a break point, a set point or a match point. It is then more important than [after]. */
    val beforeIsChance: Boolean = false,
    val after: NarrationLine? = null,
    val popup: NarrationLine? = null,
    /** True when the clip has a winner. */
    val scored: Boolean = false,
)

/** All the lines of a match, by the clip id. [Narrator] makes them. */
class Narration(private val lines: Map<String, ClipLines>) {
    val isEmpty: Boolean get() = lines.isEmpty()

    fun of(clipId: String): ClipLines? = lines[clipId]

    /**
     * Adds the cues to [spans]. Each span has the index of its clip in [ordered].
     *
     * The lines after a clip show at the start of the next span. In a full video, this is right after the clip. In a
     * video of only the points, it is the start of the next point. When the video does not show the clip, its lines do
     * not show. A double fault of zero length has no video, but the viewer must see why the score changes.
     */
    fun addTo(spans: List<IndexedValue<OverlaySpan>>, ordered: List<PointV1>): List<OverlaySpan> {
        if (isEmpty) return spans.map { it.value }
        val shown = spans.mapTo(HashSet()) { it.index }
        val out = ArrayList<OverlaySpan>(spans.size)
        var told = -1
        for ((index, span) in spans) {
            val last = (index - 1 downTo told + 1).firstOrNull { lines[ordered[it].id]?.scored == true }
            var result: ClipLines? = null
            if (last != null) {
                told = last
                val clip = ordered[last]
                if (last in shown || clip.endMs <= clip.startMs) result = lines[clip.id]
            }
            val cues = cues(lines[ordered[index].id], result, span.endMs - span.startMs)
            out += joined(out, span.copy(narration = cues))
        }
        return out
    }

    private fun cues(own: ClipLines?, result: ClipLines?, lengthMs: Long): List<NarrationCue> {
        val before = own?.before
        val after = result?.after
        val cues = ArrayList<NarrationCue>(3)
        fun tag(line: NarrationLine, from: Long, to: Long) {
            if (to > from) cues += NarrationCue(NarrationPlace.TAG, line, from, to)
        }
        when {
            after == null -> before?.let { tag(it, 0L, lengthMs) }
            before == null -> tag(after, 0L, minOf(AFTER_MS, lengthMs))
            lengthMs >= AFTER_MS + MIN_BEFORE_MS -> {
                tag(after, 0L, AFTER_MS)
                tag(before, AFTER_MS, lengthMs)
            }
            // A short clip has time for one tag only.
            own.beforeIsChance -> tag(before, 0L, lengthMs)
            else -> tag(after, 0L, minOf(AFTER_MS, lengthMs))
        }
        result?.popup?.let { line ->
            val to = minOf(POPUP_DELAY_MS + POPUP_MS, lengthMs)
            if (to - POPUP_DELAY_MS >= MIN_POPUP_MS) cues += NarrationCue(NarrationPlace.POPUP, line, POPUP_DELAY_MS, to)
        }
        return cues
    }

    /** [next] after the last span of [out]: a tag that goes on over the two spans does not move at the border. */
    private fun joined(out: MutableList<OverlaySpan>, next: OverlaySpan): OverlaySpan {
        val previous = out.lastOrNull() ?: return next
        val first = next.narration.firstOrNull { it.place == NarrationPlace.TAG && it.fromMs == 0L } ?: return next
        val last = previous.narration.lastOrNull { it.place == NarrationPlace.TAG && it.toMs == previous.endMs - previous.startMs }
        if (last == null || last.line != first.line || previous.endMs != next.startMs) return next
        out[out.lastIndex] = previous.copy(narration = previous.narration.map { if (it === last) it.copy(leaves = false) else it })
        return next.copy(narration = next.narration.map { if (it === first) it.copy(enters = false) else it })
    }

    companion object {
        val NONE = Narration(emptyMap())

        /** The time of a tag that tells a result, for example "BREAK". */
        const val AFTER_MS = 4_500L

        /** The smallest time for the tag of the next point after the tag of the result. */
        private const val MIN_BEFORE_MS = 2_500L

        const val POPUP_DELAY_MS = 300L
        const val POPUP_MS = 4_000L
        private const val MIN_POPUP_MS = 2_000L
    }
}
