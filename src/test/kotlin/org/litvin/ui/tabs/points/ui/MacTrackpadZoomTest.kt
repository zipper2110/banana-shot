package org.litvin.ui.tabs.points.ui

import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The trackpad pinch zoom of the Points timeline on macOS: the zoom factor of a pinch step, and the zoom at the pointer. */
class MacTrackpadZoomTest {
    @Test
    fun `a pinch out zooms in, a pinch in zooms out, and one step is small`() {
        assertEquals(1.0, MacTrackpadZoom.factor(0.0))
        assertTrue(MacTrackpadZoom.factor(0.02) in 1.02..1.04)
        assertTrue(MacTrackpadZoom.factor(-0.02) in 0.96..0.98)
        // A pinch out and the same pinch in come back to the same view.
        assertEquals(1.0, MacTrackpadZoom.factor(0.03) * MacTrackpadZoom.factor(-0.03), 1e-12)
    }

    @Test
    fun `a step that is too large or not a number does not jump`() {
        assertEquals(exp(MacTrackpadZoom.PINCH_GAIN * MacTrackpadZoom.MAX_STEP), MacTrackpadZoom.factor(5.0), 1e-12)
        assertEquals(exp(-MacTrackpadZoom.PINCH_GAIN * MacTrackpadZoom.MAX_STEP), MacTrackpadZoom.factor(-5.0), 1e-12)
        assertEquals(1.0, MacTrackpadZoom.factor(Double.NaN))
    }

    @Test
    fun `a pinch zooms at the pointer, as the wheel does`() = onEdt {
        val timeline = timeline(100_000)
        // The pointer is at a quarter of the track: at 25 s. The time under the pointer stays at its place.
        timeline.zoomAtX(1.25, GUTTER + LANES / 4)
        assertEquals(5_000L to 85_000L, timeline.viewForTest())
        timeline.zoomAtX(1 / 1.25, GUTTER + LANES / 4)
        assertEquals(0L to 100_000L, timeline.viewForTest())
    }

    @Test
    fun `a pinch stops at 10 s and at the whole timeline`() = onEdt {
        val timeline = timeline(100_000)
        repeat(200) { timeline.zoomAtX(MacTrackpadZoom.factor(0.05), GUTTER + LANES / 2) }
        val (start, end) = timeline.viewForTest()
        assertEquals(TimelineView.MIN_SPAN_MS, end - start)
        repeat(200) { timeline.zoomAtX(MacTrackpadZoom.factor(-0.05), GUTTER + LANES / 2) }
        assertEquals(0L to 100_000L, timeline.viewForTest())
    }

    @Test
    fun `the install does not fail without the option of the launcher`() = onEdt {
        // The tests run without --add-exports, and other systems have no gesture class: the pinch is off, and no error comes.
        val on = MacTrackpadZoom.install(JPanel()) { _, _ -> }
        val exported = runCatching {
            Class.forName("com.apple.eawt.event.GestureUtilities").module.isExported("com.apple.eawt.event", javaClass.module)
        }.getOrDefault(false)
        if (!exported) assertFalse(on)
    }

    private fun timeline(durationMs: Long) = SwingTimelineComponent(
        timeProvider = { 0L },
        durationProvider = { durationMs },
        pointsProvider = { emptyList() },
        onSeekRequested = {},
    ).apply { setSize(GUTTER + LANES, preferredSize.height) }

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private companion object {
        val GUTTER = SwingTimelineComponent.GUTTER
        const val LANES = 200
    }
}
