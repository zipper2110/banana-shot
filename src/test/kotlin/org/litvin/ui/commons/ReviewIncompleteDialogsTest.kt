package org.litvin.ui.commons

import org.junit.jupiter.api.Assumptions.assumeFalse
import org.litvin.i18n.tr
import java.awt.Component
import java.awt.Container
import java.awt.GraphicsEnvironment
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import javax.swing.AbstractButton
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.KeyStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The dialogs for a detection review that is not complete (the author, 2026-12-18). */
class ReviewIncompleteDialogsTest {
    private fun all(root: Component): List<Component> =
        listOf(root) + ((root as? Container)?.components?.flatMap { all(it) } ?: emptyList())

    private fun JDialog.find(name: String) = all(contentPane).firstOrNull { it.name == name }

    private fun JDialog.click(name: String) = (find(name) as AbstractButton).doClick()

    private fun JDialog.escape() {
        val stroke = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)
        val key = rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(stroke)
        rootPane.actionMap.get(key).actionPerformed(ActionEvent(this, ActionEvent.ACTION_PERFORMED, ""))
    }

    private fun texts(dialog: JDialog) = all(dialog.contentPane).mapNotNull {
        when (it) {
            is WrapText -> it.runs.joinToString("") { run -> run.text }
            is javax.swing.JLabel -> it.text
            else -> null
        }
    }.joinToString(" | ")

    /** The text of the count box: its labels in one line. */
    private fun count(dialog: JDialog) = all(dialog.find("review-incomplete-count")!!).filterIsInstance<javax.swing.JLabel>().joinToString("") { it.text.orEmpty() }

    @Test
    fun `in the Points tab dialog, Go to review is the main button, and Dismiss and Esc dismiss`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        var choice: ReviewIncompleteChoice? = null
        val dialog = ReviewIncompleteDialogs.buildPoints(null, 9, 12) { choice = it }
        assertEquals(tr("review.incomplete.title"), dialog.title)
        assertEquals("review-incomplete-review", dialog.rootPane.defaultButton.name)
        val text = texts(dialog)
        assertEquals("9 of 12 points are not reviewed yet", count(dialog))
        assertTrue(text.contains(tr("review.incomplete.suggest")), text)
        // The help of "Accept all points as is" is the tooltip of the "?" mark, with the count
        val help = dialog.find("review-incomplete-accept-help") as JComponent
        assertTrue(help.isFocusable)
        assertTrue(help.toolTipText.contains("Marks the 9 points that are not reviewed as reviewed."), help.toolTipText)
        dialog.escape()
        assertEquals(ReviewIncompleteChoice.DISMISS, choice)

        choice = null
        val second = ReviewIncompleteDialogs.buildPoints(null, 9, 12) { choice = it }
        second.click("review-incomplete-review")
        assertEquals(ReviewIncompleteChoice.REVIEW, choice)
    }

    @Test
    fun `Accept all points as is shows the confirmation step in the same window, and Back and Esc return`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        var choice: ReviewIncompleteChoice? = null
        val dialog = ReviewIncompleteDialogs.buildPoints(null, 9, 12) { choice = it }
        dialog.click("review-incomplete-accept")
        assertNull(choice)
        assertEquals(tr("review.incomplete.confirm.title"), dialog.title)
        assertEquals("review-incomplete-accept-confirm", dialog.rootPane.defaultButton.name)
        assertEquals("Accept 9 points", (dialog.find("review-incomplete-accept-confirm") as AbstractButton).text)
        val text = texts(dialog)
        assertTrue(text.contains("9 points that are not reviewed get the mark \"reviewed\", as they are."), text)
        assertTrue(text.contains(tr("review.incomplete.confirm.same")), text)
        // Esc goes back to the first step, and does not close the dialog
        dialog.escape()
        assertNull(choice)
        assertNotNull(dialog.find("review-incomplete-accept"))
        dialog.click("review-incomplete-accept")
        dialog.click("review-incomplete-back")
        assertNull(choice)
        assertEquals(tr("review.incomplete.title"), dialog.title)
        dialog.click("review-incomplete-accept")
        dialog.click("review-incomplete-accept-confirm")
        assertEquals(ReviewIncompleteChoice.ACCEPT, choice)
    }

    @Test
    fun `in the check before an export, Go to review is the main button, and Esc cancels the export`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        var choice: ExportReviewChoice? = null
        val dialog = ReviewIncompleteDialogs.buildExport(null, 1, 12) { choice = it }
        assertEquals(tr("review.incomplete.export.title"), dialog.title)
        assertEquals("export-review-review", dialog.rootPane.defaultButton.name)
        val text = texts(dialog)
        assertEquals("1 of 12 points is not reviewed yet", count(dialog))
        assertTrue(text.contains(tr("review.incomplete.export.text")), text)
        dialog.escape()
        assertEquals(ExportReviewChoice.CANCEL, choice)
        val second = ReviewIncompleteDialogs.buildExport(null, 1, 12) { choice = it }
        second.click("export-review-anyway")
        assertEquals(ExportReviewChoice.EXPORT, choice)
    }
}
