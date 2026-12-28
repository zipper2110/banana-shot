package org.litvin.ui.commons

import javax.swing.JLabel
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

/** The user (2026-12-28): with a window (the trim), the seek bar shows and seeks only in that part of the video. */
class VideoPlaybackBarWindowTest {
    private fun onEdt(body: () -> Unit) = SwingUtilities.invokeAndWait(body)

    private val seeks = mutableListOf<Long>()

    private fun bar() = VideoPlaybackBar("test", "test-bar", onTogglePlay = {}, onSeek = { seeks += it })

    @Test
    fun `the seek bar maps the trim to its full length, and a seek stays in the trim`() = onEdt {
        val bar = bar()
        bar.setTime(15_000, 100_000)
        assertEquals(1_500, bar.seekSlider.value)                // the full video: 15 percent
        bar.setWindow(10_000L..20_000L)
        assertEquals(5_000, bar.seekSlider.value)                // the knob moves at once: the middle of the trim
        bar.seekSlider.value = 0
        bar.seekSlider.value = 10_000
        assertEquals(listOf(10_000L, 20_000L), seeks)            // the trim start and the trim end
        bar.setTime(50_000, 100_000)                             // play after the trim end: the knob stays at the end
        assertEquals(10_000, bar.seekSlider.value)
        bar.setTime(1_000, 100_000)
        assertEquals(0, bar.seekSlider.value)
    }

    @Test
    fun `a trim to the end of the video seeks to the last frame at most, and no window gives the full video`() = onEdt {
        val bar = bar()
        bar.setTime(0, 100_000)
        bar.setWindow(90_000L..100_000L)
        bar.seekSlider.value = 10_000
        assertEquals(listOf(99_999L), seeks)
        bar.setWindow(null)
        bar.setTime(50_000, 100_000)
        assertEquals(5_000, bar.seekSlider.value)
        bar.seekSlider.value = 2_500
        assertEquals(25_000L, seeks.last())
    }

    @Test
    fun `the time at the right end of the bar is the trim end`() = onEdt {
        val bar = bar()
        val end = bar.components.filterIsInstance<JLabel>().single { it.name == "test-total-time" }
        bar.setTime(15_000, 100_000)
        assertEquals("00:01:40", end.text)
        bar.setWindow(10_000L..20_000L)
        assertEquals("00:00:20", end.text)
        bar.setTime(16_000, 100_000)
        assertEquals("00:00:20", end.text)
        bar.setWindow(null)
        assertEquals("00:01:40", end.text)
    }

    @Test
    fun `the marks outside the trim do not show`() = onEdt {
        val bar = bar()
        bar.setTime(0, 100_000)
        bar.setMarkers(listOf(5_000L, 15_000L, 25_000L))
        val ui = bar.seekSlider.ui as SeekSliderUI
        assertEquals(listOf(500, 1_500, 2_500), ui.markers)
        bar.setWindow(10_000L..20_000L)
        assertEquals(listOf(5_000), ui.markers)
    }
}
