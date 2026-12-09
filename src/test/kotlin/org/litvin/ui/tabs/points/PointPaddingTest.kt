package org.litvin.ui.tabs.points

import org.litvin.points.PointV1
import org.litvin.scoring.Sport
import kotlin.test.Test
import kotlin.test.assertEquals

/** TT-16: the lead-in and the tail of a point that the user marks with the keys. */
class PointPaddingTest {
    private val points = listOf(PointV1("A", 10_000, 14_000), PointV1("B", 20_000, 24_000))

    @Test
    fun `no sport has a lead-in or a tail`() {
        // No padding for any sport since 2026-12-08.
        assertEquals(0L, PointPadding.leadInMs(Sport.TABLE_TENNIS))
        assertEquals(0L, PointPadding.tailMs(Sport.TABLE_TENNIS))
        listOf(Sport.TENNIS, Sport.PADEL, Sport.BEACH_TENNIS).forEach { sport ->
            assertEquals(0L, PointPadding.leadInMs(sport), "$sport")
            assertEquals(0L, PointPadding.tailMs(sport), "$sport")
        }
    }

    @Test
    fun `with no lead-in and no tail, the start and the end are the playhead`() {
        assertEquals(14_200L, PointPadding.start(14_200, 0, points))
        assertEquals(19_900L, PointPadding.end(19_900, 0, points, rangeEndMs = 30_000))
    }

    @Test
    fun `the start moves back by the lead-in, but not into the previous point or before the video`() {
        assertEquals(16_000L, PointPadding.start(17_000, 1_000, points))
        // The previous point ends at 14 000 ms.
        assertEquals(14_000L, PointPadding.start(14_400, 1_000, points))
        assertEquals(14_000L, PointPadding.start(14_000, 1_000, points))
        assertEquals(0L, PointPadding.start(600, 1_000, points))
        // A trim starts at 5 000 ms.
        assertEquals(5_000L, PointPadding.start(5_300, 1_000, points, rangeStartMs = 5_000))
    }

    @Test
    fun `a start inside a point stays at the playhead, so that the dispatcher refuses it`() {
        assertEquals(12_000L, PointPadding.start(12_000, 1_000, points))
    }

    @Test
    fun `a clip of zero length is a limit too`() {
        val withFault = points + PointV1("F", 16_000, 16_000)
        assertEquals(16_000L, PointPadding.start(16_500, 1_000, withFault))
        assertEquals(16_000L, PointPadding.end(15_800, 500, withFault, rangeEndMs = null))
    }

    @Test
    fun `the end moves forward by the tail, but not into the next point or after the video`() {
        assertEquals(17_500L, PointPadding.end(17_000, 500, points, rangeEndMs = 30_000))
        // The next point starts at 20 000 ms.
        assertEquals(20_000L, PointPadding.end(19_800, 500, points, rangeEndMs = 30_000))
        assertEquals(20_000L, PointPadding.end(20_000, 500, points, rangeEndMs = 30_000))
        // The video (or the trim) ends at 30 000 ms.
        assertEquals(30_000L, PointPadding.end(29_800, 500, points, rangeEndMs = 30_000))
        // An unknown length of the video does not limit the end.
        assertEquals(30_300L, PointPadding.end(29_800, 500, points, rangeEndMs = null))
    }
}
