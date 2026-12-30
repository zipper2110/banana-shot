package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities
import kotlin.test.assertEquals

/**
 * The bounds bar of the review ([ReviewBoundsBar], also in the release review [RoughReview]). The test was in
 * ReviewWindowTest; it moved here when the old lab review window was deleted (auto-detect, 2026-12-30).
 */
class ReviewBoundsBarTest {
    @Test
    fun `a drag of an edge of the bounds bar gives the new times`() {
        SwingUtilities.invokeAndWait {
            val commits = mutableListOf<Pair<Long, Long>>()
            val bar = ReviewBoundsBar(onPreview = {}, onCommit = { start, end -> commits += start to end }, onSeek = {})
            // 1020 px wide with a pad of 10 px: 1000 px for 20 s, so 50 px for each second.
            bar.setSize(1020, 62)
            bar.setState(0, 20_000, 8_000, 12_000, minStart = 5_000, maxEnd = 20_000, others = listOf(0L..5_000L))
            fun mouse(id: Int, x: Int) = bar.dispatchEvent(MouseEvent(bar, id, 0L, 0, x, 30, 1, false, MouseEvent.BUTTON1))

            mouse(MouseEvent.MOUSE_PRESSED, 610)
            mouse(MouseEvent.MOUSE_DRAGGED, 760)
            mouse(MouseEvent.MOUSE_RELEASED, 760)
            assertEquals(listOf(8_000L to 15_000L), commits)

            // The start edge stops at the end of the point before it.
            bar.setState(0, 20_000, 8_000, 15_000, minStart = 5_000, maxEnd = 20_000, others = listOf(0L..5_000L))
            mouse(MouseEvent.MOUSE_PRESSED, 410)
            mouse(MouseEvent.MOUSE_DRAGGED, 100)
            mouse(MouseEvent.MOUSE_RELEASED, 100)
            assertEquals(5_000L to 15_000L, commits.last())
        }
    }
}
