package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import java.awt.Component
import java.awt.Container
import javax.swing.JButton
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The user (2026-12-15): step 1 of the detection wizard has a note on the limits of the detection, and its "Send
 * feedback" opens the feedback window. The note replaces the popup at the first use. Since 2026-12-29 the note does not
 * say that the detection is a preview.
 */
class WizardPreviewNoteTest {
    private fun find(root: Component, name: String): Component? {
        if (root.name == name) return root
        return (root as? Container)?.components?.firstNotNullOfOrNull { find(it, name) }
    }

    @Test
    fun `step 1 shows the preview note`() {
        val page = FocusPages.noticeTiles {}
        assertNotNull(find(page, "detect-notice-preview"))
        assertTrue(tr("detect.focus.notice.previewText").isNotBlank())
    }

    @Test
    fun `Send feedback gives the start of the feedback text`() {
        val sent = mutableListOf<String>()
        val page = FocusPages.noticeTiles { sent += it }
        val button = assertNotNull(find(page, "detect-notice-feedback") as? JButton)
        assertEquals(tr("detect.preview.feedback"), button.text)
        button.doClick()
        assertEquals(listOf(tr("detect.preview.report") + " "), sent)
    }
}
