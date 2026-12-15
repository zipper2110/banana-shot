package org.litvin.ui.tabs.points.ui

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.HintRegistry
import java.awt.BorderLayout
import java.awt.Container
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Window
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.JWindow
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The one-time hint at the zoom buttons of the Points timeline. The frame is off screen and does not take the focus. */
class TimelineZoomHintTest {
    private val closed = mutableSetOf<HintId>()
    private val registry = object : HintRegistry {
        override fun isDismissed(hint: HintId) = hint in closed
        override fun dismiss(hint: HintId) {
            closed += hint
        }
        override fun resetAll() = closed.clear()
    }
    private val hints = HintController(registry)
    private var zoomsUsed = 0
    private lateinit var timeline: SwingTimelineComponent
    private var frame: JFrame? = null

    @BeforeEach
    fun setUp() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        SwingUtilities.invokeAndWait {
            timeline = SwingTimelineComponent(
                timeProvider = { 30 * 60_000L },
                durationProvider = { 60 * 60_000L },
                pointsProvider = { emptyList() },
                onSeekRequested = {},
                onZoomUsed = { zoomsUsed++ },
            )
            frame = JFrame().apply {
                isUndecorated = true
                isAutoRequestFocus = false
                contentPane.add(JPanel(), BorderLayout.CENTER)
                contentPane.add(timeline, BorderLayout.SOUTH)
                setBounds(-10_000, -10_000, 900, 500)
                isVisible = true
                validate()
            }
        }
    }

    @AfterEach
    fun tearDown() {
        SwingUtilities.invokeAndWait {
            hints.hide(HintId.TIMELINE_ZOOM)
            frame?.dispose()
        }
    }

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun balloon(): JWindow? =
        Window.getWindows().filterIsInstance<JWindow>().firstOrNull { it.name == HintBalloon.HOST_NAME && it.isVisible }

    @Test
    fun `the hint shows once above the zoom buttons, and not again after a close`() = onEdt {
        TimelineZoomHint.show(hints, timeline, 60 * 60_000L)
        assertEquals(HintId.TIMELINE_ZOOM, hints.shownHint)
        val window = assertNotNull(balloon())
        // The arrow points at the zoom buttons, not at the center of the timeline.
        val buttons = timeline.zoomButtonsArea()
        val target = Point(buttons.centerX.toInt(), buttons.y).also { SwingUtilities.convertPointToScreen(it, timeline) }
        assertTrue(target.x in window.x..window.x + window.width, "balloon ${window.bounds}, buttons at $target")
        assertTrue(window.x + window.width < timeline.locationOnScreen.x + timeline.width / 2, "balloon ${window.bounds}")
        assertEquals(target.y - 4, window.y + window.height)

        fun buttons(c: Container): List<JButton> =
            c.components.flatMap { child -> listOfNotNull(child as? JButton) + ((child as? Container)?.let(::buttons) ?: emptyList()) }
        buttons(window.contentPane).first { it.name == "hint-balloon-close" }.doClick()
        assertNull(hints.shownHint)
        assertTrue(registry.isDismissed(HintId.TIMELINE_ZOOM))
        TimelineZoomHint.show(hints, timeline, 60 * 60_000L)
        assertNull(hints.shownHint)
        assertNull(balloon())
    }

    @Test
    fun `a short video gets no hint`() = onEdt {
        TimelineZoomHint.show(hints, timeline, TimelineZoomHint.MIN_VIDEO_MS - 1)
        assertNull(hints.shownHint)
        TimelineZoomHint.show(hints, timeline, TimelineZoomHint.MIN_VIDEO_MS)
        assertEquals(HintId.TIMELINE_ZOOM, hints.shownHint)
    }

    @Test
    fun `the hint does not show with the hints of the tests`() = onEdt {
        TimelineZoomHint.show(HintController.NONE, timeline, 60 * 60_000L)
        assertNull(HintController.NONE.shownHint)
        assertNull(balloon())
    }

    @Test
    fun `a zoom or a scroll of the user tells the panel`() = onEdt {
        timeline.zoomIn()
        timeline.zoomOut()
        assertEquals(2, zoomsUsed)
    }
}
