package org.litvin.ui.tabs.points.ui

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * The zoom and the scroll of the Points timeline. The view is a window on the play time of the timeline. All times
 * here are offsets from the left edge of the timeline: from 0 to the total play time. The view starts [offsetMs]
 * after the left edge and is [spanMs] long. A view of the total play time is the fit view (zoom 1).
 *
 * The view keeps its values when the total changes, for example after a new replay. The getters clamp the values to
 * the total. The shortest view is [MIN_SPAN_MS].
 */
internal class TimelineView {
    private var offset = 0L

    /** The length of the view, or null for the fit view. */
    private var span: Long? = null

    fun spanMs(totalMs: Long): Long = span?.coerceIn(minSpanMs(totalMs), max(1L, totalMs)) ?: max(1L, totalMs)

    fun offsetMs(totalMs: Long): Long = offset.coerceIn(0L, max(0L, totalMs - spanMs(totalMs)))

    fun isFit(totalMs: Long): Boolean = spanMs(totalMs) >= totalMs

    /** True when the view cannot zoom in more. */
    fun isMaxZoom(totalMs: Long): Boolean = spanMs(totalMs) <= minSpanMs(totalMs)

    /** True when a part of [fromMs]..[toMs] is in the view. */
    fun shows(fromMs: Long, toMs: Long, totalMs: Long): Boolean {
        val start = offsetMs(totalMs)
        return toMs >= start && fromMs <= start + spanMs(totalMs)
    }

    /**
     * Zooms by [factor] (more than 1 zooms in). The time at [anchor] stays at the same place: 0 is the left edge,
     * 1 is the right edge. Returns true when the view changed.
     */
    fun zoomAt(factor: Double, anchor: Double, totalMs: Long): Boolean {
        val oldSpan = spanMs(totalMs)
        val at = anchor.coerceIn(0.0, 1.0)
        val anchorMs = offsetMs(totalMs) + at * oldSpan
        // The clamp comes first, so that a zoom at the limit does not move the view.
        val newSpan = (oldSpan / factor).roundToLong().coerceIn(minSpanMs(totalMs), max(1L, totalMs))
        return set((anchorMs - at * newSpan).roundToLong(), newSpan, totalMs)
    }

    /** Moves the view by [deltaMs]. A positive value moves to later times. */
    fun scrollBy(deltaMs: Long, totalMs: Long): Boolean = set(offsetMs(totalMs) + deltaMs, spanMs(totalMs), totalMs)

    /** Moves the left edge of the view to [offsetMs]. */
    fun scrollTo(offsetMs: Long, totalMs: Long): Boolean = set(offsetMs, spanMs(totalMs), totalMs)

    /** Shows [fromMs]..[toMs] across the track. */
    fun showRange(fromMs: Long, toMs: Long, totalMs: Long): Boolean = set(fromMs, toMs - fromMs, totalMs)

    fun fit(): Boolean {
        val changed = span != null || offset != 0L
        span = null
        offset = 0L
        return changed
    }

    /**
     * Brings [fromMs]..[toMs] into the view, when no part of it is in the view. A range that fits goes to the center.
     * A longer range starts near the left edge.
     */
    fun reveal(fromMs: Long, toMs: Long, totalMs: Long): Boolean {
        if (shows(fromMs, toMs, totalMs)) return false
        val viewSpan = spanMs(totalMs)
        val start = if (toMs - fromMs <= viewSpan) (fromMs + toMs) / 2 - viewSpan / 2 else fromMs - lead(viewSpan)
        return scrollTo(start, totalMs)
    }

    /** Pages the view during play: [atMs] goes near the left edge. */
    fun pageTo(atMs: Long, totalMs: Long): Boolean = scrollTo(atMs - lead(spanMs(totalMs)), totalMs)

    private fun lead(viewSpan: Long): Long = (viewSpan * PAGE_LEAD).roundToLong()

    private fun set(newOffset: Long, newSpan: Long, totalMs: Long): Boolean {
        val before = offsetMs(totalMs) to spanMs(totalMs)
        val clamped = newSpan.coerceIn(minSpanMs(totalMs), max(1L, totalMs))
        span = if (clamped >= totalMs) null else clamped
        offset = newOffset.coerceIn(0L, max(0L, totalMs - clamped))
        return before != offsetMs(totalMs) to spanMs(totalMs)
    }

    companion object {
        /** The shortest view: about 10 s across the width of the track. */
        const val MIN_SPAN_MS = 10_000L

        /** The zoom of one click on a zoom button. */
        const val BUTTON_ZOOM = 2.0

        /** The zoom of one step of the mouse wheel. */
        const val WHEEL_ZOOM = 1.25

        /** The part of the view that one step of the mouse wheel scrolls. */
        const val WHEEL_SCROLL = 0.1

        /** After a page, the playhead is this part of the view after the left edge. */
        const val PAGE_LEAD = 0.05

        fun minSpanMs(totalMs: Long): Long = min(MIN_SPAN_MS, max(1L, totalMs))
    }
}

/** The ticks of the timeline ruler. The step adapts to the zoom. */
internal object TimelineTicks {
    private val STEPS_MS = longArrayOf(
        1_000, 2_000, 5_000, 10_000, 15_000, 30_000,
        60_000, 120_000, 300_000, 600_000, 900_000, 1_800_000,
        3_600_000, 7_200_000, 18_000_000,
    )

    /** The smallest step whose ticks are [minPx] or more apart, when one pixel is [msPerPx] long. */
    fun step(msPerPx: Double, minPx: Double): Long = STEPS_MS.firstOrNull { it / msPerPx >= minPx } ?: STEPS_MS.last()

    /** The ticks from [fromMs] to [toMs]: the whole multiples of [stepMs]. */
    fun ticks(fromMs: Long, toMs: Long, stepMs: Long): List<Long> {
        val first = (fromMs + stepMs - 1).floorDiv(stepMs) * stepMs
        return if (first > toMs) emptyList() else (first..toMs step stepMs).toList()
    }
}
