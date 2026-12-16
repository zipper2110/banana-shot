package org.litvin.ui.commons

/**
 * The last video position of the open project (the user, 2026-12-16). The Points tab and the Colors & Transform tab
 * have their own players. When the user leaves a tab, its player writes its position here ([leave]). When the user
 * opens the other tab, its player shows the frame at this position, paused ([position], [clamp]). So the user can
 * see a place on the Points tab, open the Transform sub-tab, and rotate at that place with no seek.
 *
 * The app has one instance; a project change resets it ([reset]). The tabs use it on the event thread only.
 */
class SharedPlayhead {
    /** The position of the player that the user used last, in ms of the source video, or null when no tab wrote it. */
    var position: Long? = null
        private set

    /** The player of the tab that the user leaves is at [ms]. */
    fun leave(ms: Long) {
        position = ms.coerceAtLeast(0L)
    }

    /** A new project: no position. */
    fun reset() {
        position = null
    }

    companion object {
        /**
         * [ms] in the range that a tab can show, from [first] to [last]: a position before the range goes to its start,
         * and a position after it goes to its end. A null [last]: the end is not known yet.
         */
        fun clamp(ms: Long, first: Long, last: Long?): Long {
            val low = ms.coerceAtLeast(first)
            return if (last == null || last < first) low else low.coerceAtMost(last)
        }
    }
}
