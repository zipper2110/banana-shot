package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.TrimRange
import org.litvin.ui.commons.TrimClock
import org.litvin.ui.commons.TrimEnd
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tests of the match range step of the detection wizard (A81, A136). */
class BeforeDetectionTest {
    private fun step(initial: TrimRange? = null, player: FakeMediaPlayer = FakeMediaPlayer(DURATION), onClose: () -> Unit = {}) =
        BeforeDetection(RangeVideo(player, File("match.mov"), DURATION, initial, onClose = onClose))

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
    fun `the close of the video closes the player and gives the video back once`() {
        val player = FakeMediaPlayer(DURATION)
        var released = 0
        val video = RangeVideo(player, File("match.mov"), DURATION, null) { released++ }
        video.close()
        video.close()
        assertTrue(player.closed)
        assertEquals(1, released)
    }

    private companion object {
        const val DURATION = 5_546_000L
    }
}
