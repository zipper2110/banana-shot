package org.litvin.ui.tabs.export

import org.litvin.export.description.VideoDescriptionTexts
import java.awt.Container
import javax.swing.AbstractButton
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CopyDescriptionButtonTest {
    private val copied = mutableListOf<String>()

    private fun button(texts: VideoDescriptionTexts, success: Boolean = true) =
        CopyDescriptionButton(texts, "copy") { copied += it; success }

    private fun Container.named(name: String) = components.first { it.name == name } as AbstractButton

    @Test
    fun aProjectWithAScoreHasAMenuWithTwoTexts() = SwingUtilities.invokeAndWait {
        val panel = button(VideoDescriptionTexts("with", "without"))

        panel.popup!!.named("copy-result").doClick()
        panel.popup!!.named("copy-no-result").doClick()

        assertEquals(listOf("with", "without"), copied)
        assertEquals("Description copied", panel.named("copy").toolTipText)
    }

    @Test
    fun aProjectWithoutAScoreCopiesAtOnce() = SwingUtilities.invokeAndWait {
        val panel = button(VideoDescriptionTexts("only"))

        panel.named("copy").doClick()

        assertNull(panel.popup)
        assertEquals(listOf("only"), copied)
    }

    @Test
    fun aFailedCopyDoesNotShowTheCheckMark() = SwingUtilities.invokeAndWait {
        val panel = button(VideoDescriptionTexts("only"), success = false)

        panel.named("copy").doClick()

        assertEquals("Copy video description", panel.named("copy").toolTipText)
    }
}
