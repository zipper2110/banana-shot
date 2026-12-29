package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.TrimRange
import org.litvin.ui.commons.TrimClock
import org.litvin.ui.commons.TrimEnd
import java.awt.Component
import java.awt.Container
import java.io.File
import javax.swing.AbstractButton
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Tests of the match range step of the detection wizard (A81, A136, A138). */
class BeforeDetectionTest {
    private fun step(
        initial: TrimRange? = null,
        player: FakeMediaPlayer = FakeMediaPlayer(DURATION),
        points: List<Pair<Long, Long>> = emptyList(),
        onClose: () -> Unit = {},
    ) = BeforeDetection(RangeVideo(player, File("match.mov"), DURATION, initial, points = points, onClose = onClose))

    @Test
    fun `the step is the trim editor of the Trim sub-tab with the reason as a note`() {
        val player = FakeMediaPlayer(DURATION)
        SwingUtilities.invokeAndWait {
            val before = step(TrimRange(554_000, 5_320_000), player, points = listOf(100_000L to 150_000L, 3_000_000L to 3_050_000L))
            val view = before.component
            for (id in listOf("trim-panel", "trim-summary", "trim-start-card", "trim-end-card", "trim-reset", "detect-range-transport")) {
                assertNotNull(view.find(id), id)
            }
            assertTrue(view.find("trim-note") != null)
            // The playback bar of the Trim sub-tab: play and the seek buttons, no seek row.
            (view.find("detect-range-seek-forward-5s") as AbstractButton).doClick()
            assertTrue(player.timeMs > 554_000)
            // The range cuts off 1 of the 2 points: the banner of the Trim sub-tab shows.
            assertTrue(before.editor.controls.outsideBanner.isVisible)
            // "Reset all" gives the full video, as on the Trim sub-tab.
            before.editor.controls.resetButton.doClick()
            assertEquals(TrimRange(0, DURATION), before.range)
            assertFalse(before.editor.controls.outsideBanner.isVisible)
            assertEquals("All at default", before.editor.controls.statusText)
        }
    }

    @Test
    fun `the step starts with the trim of the project and shows it on the cards`() {
        val player = FakeMediaPlayer(DURATION)
        SwingUtilities.invokeAndWait {
            val before = step(TrimRange(554_000, 5_320_000), player)
            before.component
            assertEquals(File("match.mov"), player.loaded)
            assertEquals(TrimRange(554_000, 5_320_000), before.range)
            assertEquals(TrimClock.clock(554_000), before.cards.getValue(TrimEnd.START).timeText)
            assertEquals(554_000, player.timeMs)                              // the video shows the match start
        }
    }

    @Test
    fun `the end cards set the range at the playhead`() {
        SwingUtilities.invokeAndWait {
            val player = FakeMediaPlayer(DURATION)
            val before = step(player = player)
            before.component
            assertEquals(TrimRange(0, DURATION), before.range)                // no trim: the full video
            player.timeMs = 1_200_000
            before.cards.getValue(TrimEnd.START).setButton.doClick()
            player.timeMs = 5_000_000
            before.cards.getValue(TrimEnd.END).setButton.doClick()
            assertEquals(TrimRange(1_200_000, 5_000_000), before.range)
        }
    }

    @Test
    fun `an end cannot pass the other end`() {
        SwingUtilities.invokeAndWait {
            val before = step(TrimRange(100_000, 200_000))
            before.component
            before.setEnd(TrimEnd.START, 300_000)
            assertEquals(200_000 - TrimRange.MIN_LENGTH_MS, before.range.startMs)
            before.setEnd(TrimEnd.END, 10_000_000)
            assertEquals(DURATION, before.range.endMs)
        }
    }

    @Test
    fun `a range shorter than the minimum shows the reason until the range is long enough`() {
        SwingUtilities.invokeAndWait {
            // The user (2026-12-16): the trim of the project was 12.4 s to 20.5 s, and the runner needs 10 s
            val before = BeforeDetection(RangeVideo(FakeMediaPlayer(DURATION), File("match.mov"), DURATION, TrimRange(12_433, 20_542)), 10_000L)
            var changes = 0
            before.onChange = { changes++ }
            val view = before.component
            assertTrue(before.tooShort)
            val note = view.find("detect-range-short")
            assertNotNull(note)
            assertTrue(note.isVisible)
            before.setEnd(TrimEnd.END, 22_433)
            assertFalse(before.tooShort)
            assertFalse(note.isVisible)
            assertTrue(changes > 0)
            before.setEnd(TrimEnd.START, 21_000)
            assertTrue(before.tooShort)
            assertTrue(note.isVisible)
        }
    }

    @Test
    fun `the close of the video closes the player and gives the video back once`() {
        val player = FakeMediaPlayer(DURATION)
        var released = 0
        val video = RangeVideo(player, File("match.mov"), DURATION, null) { released++ }
        video.close()
        video.close()
        assertTrue(player.closed)
        assertEquals(1, released)
    }

    private fun Component.find(name: String): Component? {
        if (this.name == name) return this
        if (this is Container) components.forEach { child -> child.find(name)?.let { return it } }
        return null
    }

    private companion object {
        const val DURATION = 5_546_000L
    }
}
