package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.ChainShot
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.ShotChain
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.ui.commons.Palette
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Color
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The bounds of a point decide which shots count (the user, 2026-12-30): [PointBounds]. */
class PointBoundsTest {
    private val players = ScorePlayers("Dima", "Alex", Color(0x4DA3FF), Color(0xFF6B6B))

    /** A clip from 10 s to 16 s. The chain has a shot after the end of the clip (17 s), as 22 shots of the Oksana run. */
    private val rally = DetectedRally(
        start = 10.0,
        end = 16.0,
        chain = ShotChain(
            shots = listOf(
                ChainShot(t = 10.2, near = false, how = "first", end = "in", court = listOf(-2.0, -4.0), margin = 1.5, tLast = 11.5, tEnd = 11.0),
                ChainShot(t = 12.0, near = true, how = "hit", end = "in", court = listOf(1.0, 8.0), margin = 1.0, tLast = 13.4, tEnd = 13.0),
                ChainShot(t = 14.0, near = false, how = "hit", end = "out", court = listOf(3.0, 13.0), margin = -0.6, tLast = 15.6, tEnd = 15.2),
                ChainShot(t = 17.5, near = true, how = "hit", end = "in", court = listOf(0.0, 5.0), margin = 2.0, tLast = 18.6, tEnd = 18.3),
            ),
        ),
    )

    @BeforeTest
    fun setUp() = I18n.install(Messages.english())

    @Test
    fun `the clip bounds keep the shots of the clip and leave out the shot after the end`() {
        val shots = PointBounds.shots(rally, near = 1, players, 10_000, 16_000)
        assertEquals(listOf(10_200L, 12_000L, 14_000L), shots.map { it.startMs })
        assertEquals(listOf(1, 2, 3), shots.map { it.number })
        assertTrue(shots.none { it.afterPoint })
    }

    @Test
    fun `a longer point picks up the known shot after the old end as a normal shot`() {
        val before = ShotViews.of(rally, near = 1, players)
        assertTrue(before[3].afterPoint, "with the old end, the shot at 17.5 s is after the point")

        val shots = PointBounds.shots(rally, near = 1, players, 10_000, 19_000)
        assertEquals(4, shots.size)
        val last = shots[3]
        assertFalse(last.afterPoint)
        assertEquals(18_300L, last.endMs)
        assertEquals(Palette.GREEN, last.endColor)
        assertEquals(players.p1Color, last.color)
    }

    @Test
    fun `a later start leaves out the serve and numbers the shots from 1`() {
        val shots = PointBounds.shots(rally, near = 1, players, 11_500, 16_000)
        assertEquals(listOf(12_000L, 14_000L), shots.map { it.startMs })
        assertEquals(listOf(1, 2), shots.map { it.number })
    }

    @Test
    fun `a hit inside with its bounce after the end keeps its outcome text but shows no end`() {
        // The user (2026-12-30): the last bounce counts after the end of a point, shots do not. The display shows
        // nothing outside the bounds. The end at 15 s: the hit at 14 s is inside, its bounce at 15.2 s is after the end.
        val shots = PointBounds.shots(rally, near = 1, players, 10_000, 15_000)
        assertEquals(listOf(10_200L, 12_000L, 14_000L), shots.map { it.startMs })
        val last = shots.last()
        assertNull(last.endMs)
        assertNull(last.court)
        assertEquals("Out by 0.6\u00a0m", last.outcome)
        assertTrue(last.untilMs <= 15_000 && last.trackedMs <= 15_000)
        assertEquals(13_000L, shots[1].endMs, "a bounce inside the point keeps its end")
    }

    @Test
    fun `ball handling after the shot that decides does not count, and a shot after the clip end counts in a longer point`() {
        // S5 (2026-12-30): the shot at 14 s is ball handling after the shot that decides (index 1)
        val decided = rally.copy(chain = rally.chain!!.copy(last = 1))
        assertEquals(listOf(10_200L, 12_000L), PointBounds.shots(decided, near = 1, players, 10_000, 16_000).map { it.startMs })
        assertEquals(listOf(10_200L, 12_000L, 17_500L), PointBounds.shots(decided, near = 1, players, 10_000, 19_000).map { it.startMs })
        // The new outcome of the longer point decides at index 1: the shot at 17.5 s is ball handling too
        assertEquals(listOf(10_200L, 12_000L), PointBounds.shots(decided, near = 1, players, 10_000, 19_000, judged = true).map { it.startMs })
        // The marks under the bar show these hits dimmed: each known hit inside the bounds (the manager, 2026-12-30)
        assertEquals(listOf(14_000L), PointBounds.notCounting(decided, near = 1, players, 10_000, 16_000).map { it.startMs })
        assertEquals(listOf(14_000L, 17_500L), PointBounds.notCounting(decided, near = 1, players, 10_000, 19_000, judged = true).map { it.startMs })
        assertEquals(emptyList<Long>(), PointBounds.notCounting(decided, near = 1, players, 10_000, 13_000).map { it.startMs }, "nothing outside the bounds")
    }

    @Test
    fun `a time is inside the bounds, and no bounds take all times`() {
        assertTrue(PointBounds.inside(10.0, 10_000L..16_000L))
        assertTrue(PointBounds.inside(16.0, 10_000L..16_000L))
        assertFalse(PointBounds.inside(16.001, 10_000L..16_000L))
        assertFalse(PointBounds.inside(9.9, 10_000L..16_000L))
        assertTrue(PointBounds.inside(99.0, null))
    }
}
