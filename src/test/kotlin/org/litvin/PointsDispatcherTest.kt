package org.litvin

import org.litvin.points.components.PointsDispatcher

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PointsDispatcherTest {

    private fun newDispatcher(): PointsDispatcher {
        val d = PointsDispatcher()
        // drain potential messages
        d.consumeUserMessage()
        return d
    }

    @Test
    fun onPointEnd_returnsTrueOnlyWhenItCreatesAPoint() {
        val d = newDispatcher()
        assertEquals(false, d.onPointEnd(1000), "no start")
        d.onPointStart(1000)
        assertEquals(false, d.onPointEnd(1100), "too short")
        assertEquals(true, d.onPointEnd(2000))
        d.onPointStart(500)
        assertEquals(false, d.onPointEnd(1500), "overlap")
    }

    @Test
    fun setReplaysFitsTheReplaysToThePointAndNotifies() {
        val d = newDispatcher()
        d.onPointStart(10_000)
        d.onPointEnd(14_000)
        val id = d.getCompletedPoints().single().id
        var changes = 0
        d.onPointsChanged = { changes++ }

        // The second part is outside the window of 3 s around the point, so the dispatcher removes it.
        val saved = d.setReplays(id, listOf(org.litvin.points.ReplayV1(11_000, 13_000), org.litvin.points.ReplayV1(30_000, 31_000)))

        assertTrue(saved)
        assertEquals(listOf(org.litvin.points.ReplayV1(11_000, 13_000)), d.getCompletedPoints().single().replays)
        assertEquals(1, changes)
        assertEquals(false, d.setReplays("missing", emptyList()))
    }

    @Test
    fun create_point_happyPath_and_adjacent_allowed() {
        val d = newDispatcher()
        // First point: [0, 1000)
        d.onPointStart(0)
        d.onPointEnd(1000)
        assertEquals(1, d.getCompletedPoints().size)
        assertNull(d.getPendingStart())

        // Adjacent start at 1000 is allowed (half-open)
        d.onPointStart(1000)
        d.onPointEnd(1500)
        assertEquals(2, d.getCompletedPoints().size)
        val p1 = d.getCompletedPoints()[0]
        val p2 = d.getCompletedPoints()[1]
        assertEquals(0, p1.startMs)
        assertEquals(1000, p1.endMs)
        assertEquals(1000, p2.startMs)
        assertEquals(1500, p2.endMs)
    }

    @Test
    fun start_inside_existing_is_blocked() {
        val d = newDispatcher()
        d.onPointStart(0)
        d.onPointEnd(2000)
        assertEquals(1, d.getCompletedPoints().size)

        // Try to place Start at 1000 which is inside existing [0,2000)
        d.onPointStart(1000)
        // Should not set pending start
        assertNull(d.getPendingStart())
        val msg = d.consumeUserMessage()
        assertTrue(msg != null && msg.contains("inside a point"), "Expect hint about inside existing interval, but was: $msg")
    }

    @Test
    fun overlap_on_finalize_is_blocked_and_too_short_rejected() {
        val d = newDispatcher()
        d.onPointStart(0)
        d.onPointEnd(2000)
        assertEquals(1, d.getCompletedPoints().size)

        // Create another existing point after a gap: [3000, 4000)
        d.onPointStart(3000)
        d.onPointEnd(4000)
        assertEquals(2, d.getCompletedPoints().size)

        // Overlap attempt: start in the gap [2000,3000), but end crosses into [3000,4000)
        d.onPointStart(2500)
        d.onPointEnd(3500)
        // Not created
        assertEquals(2, d.getCompletedPoints().size)
        var msg = d.consumeUserMessage()
        assertTrue(msg != null && msg.contains("Overlap blocked"), "Expect overlap hint, but was: $msg")

        // Too short: duration < 200 ms rejected (start in gap)
        d.onPointStart(2100)
        d.onPointEnd(2250)
        assertEquals(2, d.getCompletedPoints().size)
        msg = d.consumeUserMessage()
        assertTrue(msg != null && msg.contains("200 ms"), "Expect duration hint, but was: $msg")

        // Negative or zero duration: End <= Start rejected (outside all points)
        d.onPointStart(4500)
        d.onPointEnd(4400)
        assertEquals(2, d.getCompletedPoints().size)
        msg = d.consumeUserMessage()
        assertTrue(msg != null && msg.contains("The end must be after the start"), "Expect invalid end/start hint, but was: $msg")
    }

    @Test
    fun clearPending_removesThePendingStartAndKeepsThePoints() {
        val d = newDispatcher()
        d.onPointStart(1000)
        d.onPointEnd(2000)
        d.onPointStart(3000)
        var changes = 0
        d.onPointsChanged = { changes++ }

        d.clearPending()

        assertNull(d.getPendingStart())
        assertEquals(listOf(1000 to 2000), d.getCompletedPoints().map { it.startMs to it.endMs })
        assertEquals(1, changes)
        // The next End does not use the cancelled Start.
        assertEquals(false, d.onPointEnd(4000))
    }

    @Test
    fun setPoints_keepsThePendingStart() {
        // The Points tab loads the points again each time it opens. A pending Start stays until a project opens.
        val d = newDispatcher()
        d.onPointStart(3000)

        d.setPoints(emptyList())

        assertEquals(3000, d.getPendingStart())
    }

    @Test
    fun addZeroLengthPoint_addsAFaultClipOfZeroLengthOutsideTheOtherClips() {
        // B-68: X with no open point adds a fault clip of zero length at the playhead.
        val d = newDispatcher()
        d.onPointStart(1000)
        d.onPointEnd(2000)

        val id = d.addZeroLengthPoint(3004)

        assertEquals(listOf(1000 to 2000, 3000 to 3000), d.getCompletedPoints().map { it.startMs to it.endMs })
        assertEquals(id, d.getCompletedPoints().last().id)
        assertNull(d.addZeroLengthPoint(1500), "inside a clip")
        assertNull(d.addZeroLengthPoint(3000), "a clip of zero length is already there")
        assertEquals(2, d.getCompletedPoints().size)
    }

    @Test
    fun zeroLengthClip_staysInTheTimeOrderAndKeepsItsLengthInAnEdit() {
        val d = newDispatcher()
        val id = d.addZeroLengthPoint(3000)!!
        d.onPointStart(3000)
        d.onPointEnd(4000)
        // The clip of zero length comes before the clip that starts at the same time.
        assertEquals(listOf(3000 to 3000, 3000 to 4000), d.getCompletedPoints().map { it.startMs to it.endMs })

        assertTrue(d.updatePoint(id, 3000, 3000, "fault"))
        assertEquals("fault", d.getCompletedPoints().first().label)
        // A clip with a length cannot become a clip of zero length.
        val other = d.getCompletedPoints().last().id
        assertEquals(false, d.updatePoint(other, 3000, 3000, null))
    }

    @Test
    fun restorePointPutsBackADeletedPointWithItsIdAndMark() {
        val d = newDispatcher()
        val mark = org.litvin.points.AutoMarkV1(checked = false, nearPlayer = 2)
        d.setPoints(listOf(org.litvin.points.PointV1(id = "a", startMs = 1000, endMs = 5000, auto = mark), org.litvin.points.PointV1(id = "b", startMs = 8000, endMs = 9000)))
        val a = d.getCompletedPoints().first()
        var changes = 0
        d.onPointsChanged = { changes++ }

        assertTrue(d.deletePoint("a"))
        assertTrue(d.restorePoint(a))
        assertEquals(listOf("a", "b"), d.getCompletedPoints().map { it.id })
        assertEquals(mark, d.getCompletedPoints().first().auto)
        assertEquals(2, changes)
        assertEquals(false, d.restorePoint(a), "the id is used")
        // The user (2026-12-17): the review saves overlaps, so Undo can put back a point over another point
        assertTrue(d.restorePoint(a.copy(id = "c", startMs = 8500, endMs = 9500)), "over another point")
    }

    @Test
    fun theReviewSavesAnOverlapAndAnEditInThePointsTabCanFixIt() {
        val d = newDispatcher()
        d.setPoints(listOf(org.litvin.points.PointV1(id = "a", startMs = 1000, endMs = 5000), org.litvin.points.PointV1(id = "b", startMs = 6000, endMs = 9000)))
        // The Points tab cannot make a new overlap
        assertEquals(false, d.updatePoint("a", 1000, 7000, null))
        assertTrue(d.consumeUserMessage()!!.contains("overlaps"))
        // The review can (the detection split one point into two)
        assertTrue(d.updatePoint("a", 1000, 7000, null, allowOverlap = true))
        assertEquals(listOf(1000 to 7000, 6000 to 9000), d.getCompletedPoints().map { it.startMs to it.endMs })
        // An edit of a point with an overlap that it has already: a label change and a fix go through
        assertTrue(d.updatePoint("a", 1000, 7000, "long"))
        assertTrue(d.updatePoint("b", 6500, 9000, null))
        assertTrue(d.updatePoint("a", 1000, 6500, "long"))
        // A grow into a third point is a new overlap
        assertTrue(d.restorePoint(org.litvin.points.PointV1(id = "c", startMs = 9500, endMs = 10000)))
        assertEquals(false, d.updatePoint("b", 6500, 9800, null))
    }
}
