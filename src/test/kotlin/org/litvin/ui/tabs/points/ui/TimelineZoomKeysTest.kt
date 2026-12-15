package org.litvin.ui.tabs.points.ui

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.litvin.i18n.tr
import java.awt.BorderLayout
import java.awt.GraphicsEnvironment
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JTabbedPane
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The zoom keys of the Points timeline: Ctrl (Cmd on macOS) with +, - and 0. The keys go through the window key
 * bindings of Swing, as in the app. The frame is off screen and does not take the focus when it shows. The frame
 * must be focusable: Swing keeps the window keys only for a focusable window.
 */
class TimelineZoomKeysTest {
    private val mask = TimelineZoomKeys.MASK
    private var timeMs = 50_000L
    private lateinit var timeline: SwingTimelineComponent
    private lateinit var pointList: JList<String>
    private lateinit var otherTabButton: JButton
    private lateinit var tabs: JTabbedPane
    private var frame: JFrame? = null

    @BeforeEach
    fun setUp() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        SwingUtilities.invokeAndWait {
            timeline = SwingTimelineComponent(
                timeProvider = { timeMs },
                durationProvider = { 100_000L },
                pointsProvider = { emptyList() },
                onSeekRequested = {},
            )
            pointList = JList(arrayOf("Point 1", "Point 2"))
            val pointsRoot = JPanel(BorderLayout()).apply {
                add(pointList, BorderLayout.CENTER)
                add(timeline, BorderLayout.SOUTH)
            }
            TimelineZoomKeys.install(pointsRoot, timeline)
            otherTabButton = JButton("Other")
            tabs = JTabbedPane().apply {
                addTab("Points", pointsRoot)
                addTab("Other", JPanel().apply { add(otherTabButton) })
            }
            frame = JFrame().apply {
                isUndecorated = true
                isAutoRequestFocus = false
                contentPane.add(tabs)
                setBounds(-10_000, -10_000, 800, 300)
                isVisible = true
            }
        }
    }

    @AfterEach
    fun tearDown() {
        SwingUtilities.invokeAndWait { frame?.dispose() }
    }

    /** A key press on [source], through the key bindings of Swing. Returns true when a binding ran. */
    private fun press(source: JComponent, keyCode: Int, modifiers: Int): Boolean =
        SwingUtilities.processKeyBindings(KeyEvent(source, KeyEvent.KEY_PRESSED, 0, modifiers, keyCode, KeyEvent.CHAR_UNDEFINED))

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    @Test
    fun `the plus keys zoom in at the playhead, also when the point list has the focus`() = onEdt {
        val plusKeys = listOf(
            KeyEvent.VK_EQUALS to mask,
            KeyEvent.VK_EQUALS to (mask or InputEvent.SHIFT_DOWN_MASK),
            KeyEvent.VK_PLUS to mask,
            KeyEvent.VK_ADD to mask,
        )
        for ((key, modifiers) in plusKeys) {
            timeline.zoomToFit()
            assertTrue(press(pointList, key, modifiers), "key ${KeyEvent.getKeyText(key)}")
            assertEquals(25_000L to 75_000L, timeline.viewForTest(), "key ${KeyEvent.getKeyText(key)}")
        }
    }

    @Test
    fun `the minus keys zoom out, the main row and the numpad`() = onEdt {
        timeline.zoomIn()
        timeline.zoomIn()
        assertEquals(37_500L to 62_500L, timeline.viewForTest())
        assertTrue(press(pointList, KeyEvent.VK_MINUS, mask))
        assertEquals(25_000L to 75_000L, timeline.viewForTest())
        assertTrue(press(timeline, KeyEvent.VK_SUBTRACT, mask))
        assertEquals(0L to 100_000L, timeline.viewForTest())
    }

    @Test
    fun `the 0 keys show the whole timeline, the main row and the numpad`() = onEdt {
        timeline.zoomIn()
        assertTrue(press(pointList, KeyEvent.VK_0, mask))
        assertEquals(0L to 100_000L, timeline.viewForTest())
        timeline.zoomIn()
        assertTrue(press(pointList, KeyEvent.VK_NUMPAD0, mask))
        assertEquals(0L to 100_000L, timeline.viewForTest())
    }

    @Test
    fun `the keys without Ctrl or Cmd do nothing`() = onEdt {
        assertFalse(press(pointList, KeyEvent.VK_EQUALS, 0))
        assertFalse(press(pointList, KeyEvent.VK_ADD, 0))
        assertEquals(0L to 100_000L, timeline.viewForTest())
    }

    @Test
    fun `the keys do nothing on another tab`() = onEdt {
        tabs.selectedIndex = 1
        assertFalse(press(otherTabButton, KeyEvent.VK_EQUALS, mask))
        assertEquals(0L to 100_000L, timeline.viewForTest())
        tabs.selectedIndex = 0
        assertTrue(press(pointList, KeyEvent.VK_EQUALS, mask))
        assertEquals(25_000L to 75_000L, timeline.viewForTest())
    }

    @Test
    fun `the tooltips of the zoom buttons show the keys`() = onEdt {
        val withKey = if (mask == InputEvent.META_DOWN_MASK) "key.withCmd" else "key.withCtrl"
        assertTrue(tr(withKey, "key" to "+") in timeline.zoomTooltipForTest("IN"))
        assertTrue(tr(withKey, "key" to "-") in timeline.zoomTooltipForTest("OUT"))
        assertTrue(tr(withKey, "key" to "0") in timeline.zoomTooltipForTest("FIT"))
    }
}
