package org.litvin.media.mpv

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import java.awt.Canvas
import java.awt.CardLayout
import java.awt.Component
import java.awt.Container
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The video canvas of a player follows the showing state of the player panel (the black area over the Detect tab on
 * macOS). The test loads no video, so mpv does not start.
 */
class MpvCanvasVisibilityTest {
    private var frame: JFrame? = null
    private var player: MpvSwingMediaPlayerAdapter? = null

    @AfterEach
    fun tearDown() {
        SwingUtilities.invokeAndWait {
            player?.close()
            frame?.dispose()
        }
    }

    private fun canvasOf(adapter: MpvSwingMediaPlayerAdapter): Component = findCanvas(adapter.component as Container)

    private fun findCanvas(container: Container): Component = container.components.firstNotNullOf { child ->
        when (child) {
            is Canvas -> child
            is Container -> runCatching { findCanvas(child) }.getOrNull()
            else -> null
        }
    }

    /** A frame with two tab cards: "player" and "other". [first] is the card that shows at the start. */
    private fun open(first: String, adapter: MpvSwingMediaPlayerAdapter): Pair<JPanel, CardLayout> {
        val cards = CardLayout()
        val tabs = JPanel(cards).apply {
            add(JPanel().apply { add(adapter.component) }, "player")
            add(JPanel(), "other")
        }
        cards.show(tabs, first)
        frame = JFrame().apply {
            focusableWindowState = false
            contentPane.add(tabs)
            setBounds(-3000, -3000, 400, 300)
            isVisible = true
        }
        return tabs to cards
    }

    @Test
    fun `the canvas hides with its tab and shows again with it`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        SwingUtilities.invokeAndWait {
            val adapter = MpvSwingMediaPlayerAdapter().also { player = it }
            val (tabs, cards) = open("player", adapter)
            val canvas = canvasOf(adapter)
            assertTrue(canvas.isVisible, "the player tab shows")
            cards.show(tabs, "other")
            frame!!.validate()
            assertFalse(canvas.isVisible, "the other tab shows")
            cards.show(tabs, "player")
            frame!!.validate()
            assertTrue(canvas.isVisible, "the player tab shows again")
        }
    }

    @Test
    fun `a player in a hidden tab keeps its canvas hidden`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        SwingUtilities.invokeAndWait {
            val adapter = MpvSwingMediaPlayerAdapter().also { player = it }
            val (tabs, cards) = open("other", adapter)
            val canvas = canvasOf(adapter)
            frame!!.validate()
            assertTrue(canvas.isDisplayable, "the canvas has its native peer")
            assertFalse(canvas.isVisible, "the player tab is hidden")
            cards.show(tabs, "player")
            assertTrue(canvas.isVisible, "the player tab shows")
        }
    }
}
