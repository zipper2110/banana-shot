package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2AL
import org.litvin.i18n.tr
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.MessageDialog
import org.litvin.ui.commons.MessageKind
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.Graphics
import java.awt.event.ActionEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.SwingUtilities

/** The answer of the window at the end of the review ([ReviewFinishDialog]). */
internal enum class ReviewFinishChoice {
    /** "Finish review" or "Finish anyway": the review closes as done. */
    FINISH,

    /** "Check possible points", Esc or the close button of the window: the user stays in the review. */
    CHECK,
}

/**
 * What the window at the end of the review tells: all [points] points are reviewed, and [possible] possible points are
 * not checked. [warnings]: the points with a warning of the score. [score]: the result of the score ([ReviewFinish.text]),
 * or null when the score is not known; the window then says nothing about the score.
 */
internal data class ReviewFinishFacts(val points: Int, val possible: Int, val warnings: Int, val score: String?)

/** Asks if the review is finished while possible points are open. Tests replace the window with a fake. */
internal fun interface ReviewFinishAsk {
    fun ask(parent: Component, facts: ReviewFinishFacts): ReviewFinishChoice
}

/** The result of the score for the window at the end of the review. */
internal object ReviewFinish {
    /**
     * The result of the game and set ends [marks] (in the order of the points), or null with no finished game. A match
     * that ends with a set and has a leader names the winner: "Anna won 6–4, 3–6, 7–5". Else the text has the two names
     * and the sets with the open set: "Anna – Bea: 6–4, 2–3". [ended]: no point has a winner after the last mark; else
     * the next set has started, so the text names no winner. [name]: the name of player 1 or 2.
     */
    fun text(marks: List<ReviewGameMarks.Mark>, ended: Boolean, name: (Int) -> String): String? {
        val last = marks.lastOrNull() ?: return null
        val sets = marks.filter { it.set != null } + listOfNotNull(last.takeIf { it.set == null })
        val lead = marks.count { it.set != null && it.winner == 1 } - marks.count { it.set != null && it.winner == 2 }
        val winner = if (!ended || last.set == null || lead == 0) null else if (lead > 0) 1 else 2
        // The games of each set, first the games of the winner (or of player 1)
        val games = sets.joinToString(", ") { if (it.winner == (winner ?: 1)) "${it.won}–${it.lost}" else "${it.lost}–${it.won}" }
        return if (winner != null) tr("review.finish.score.won", "name" to name(winner), "sets" to games)
        else tr("review.finish.score.open", "first" to name(1), "second" to name(2), "sets" to games)
    }
}

/**
 * The window at the end of the review (the user, 2026-12-27; design/review-finish): all points are reviewed, and possible
 * points are open. A user who is happy with the points must not check each possible point.
 *
 * - With no warning of the score, "Finish review" is the main button.
 * - With warnings, a point can be missing, so "Check possible points" is the main button.
 *
 * Enter presses no button, because Enter also accepts the last point: the window has no default button, and the focus
 * is not on a button at the start. Esc and the close button mean "Check possible points".
 */
internal object ReviewFinishDialog : ReviewFinishAsk {
    override fun ask(parent: Component, facts: ReviewFinishFacts): ReviewFinishChoice {
        // A review that is not on the screen (a tool, a test) has no window
        if (!parent.isShowing) return ReviewFinishChoice.CHECK
        var result = ReviewFinishChoice.CHECK
        val dialog = build(parent, facts) { result = it }
        dialog.setLocationRelativeTo(SwingUtilities.getWindowAncestor(parent) ?: parent)
        DialogKit.showModal(dialog)
        return result
    }

    /** Builds the packed window without showing it. [onChoice] gets the answer before the window closes. */
    fun build(parent: Component?, facts: ReviewFinishFacts, onChoice: (ReviewFinishChoice) -> Unit): JDialog {
        val clean = facts.warnings == 0
        val title = tr(if (clean) "review.finish.title" else "detect.review.allReviewed", "count" to facts.points)
        val dialog = DialogKit.modal(parent, title)
        dialog.name = "review-finish-dialog"
        fun button(text: String, id: String, main: Boolean, choice: ReviewFinishChoice) =
            UiButton(text, kind = if (main) UiButton.Kind.LIME else UiButton.Kind.SECONDARY).apply {
                name = id
                addActionListener {
                    onChoice(choice)
                    dialog.dispose()
                }
                ignoreEnter(this, JComponent.WHEN_FOCUSED)
            }
        val check = button(tr("review.finish.check"), "review-finish-check", !clean, ReviewFinishChoice.CHECK)
        val finish = button(tr(if (clean) "review.finish.finish" else "review.finish.anyway"), "review-finish-finish", clean, ReviewFinishChoice.FINISH)
        val footer = DialogKit.footer(right = if (clean) listOf(check, finish) else listOf(finish, check))
        val width = footer.preferredSize.width.coerceIn(DialogKit.WIDE, MAX_WIDTH)
        val textWidth = MessageDialog.textWidthOf(width)
        val scoreRow = when {
            !clean -> FactRow("review-finish-score", Material2AL.ERROR, Palette.YELLOW, tr("review.finish.score.warnings", "count" to facts.warnings), textWidth)
            facts.score != null -> FactRow("review-finish-score", Material2AL.CHECK_CIRCLE, Palette.LIME, tr("review.finish.score.clean", "score" to facts.score), textWidth)
            else -> null
        }
        val possibleRow = FactRow("review-finish-possible", Material2AL.HELP, Palette.FG_3, tr("review.finish.possible", "count" to facts.possible), textWidth)
        val texts = when {
            !clean -> listOf(tr("review.finish.suggest"))
            facts.score != null -> listOf(tr("review.finish.happy"), tr("review.finish.missing"))
            else -> listOf(tr("review.finish.happyPoints"), tr("review.finish.missing"))
        }
        val parts = listOfNotNull(scoreRow, possibleRow) + MessageDialog.paragraph(texts.joinToString("\n"), width)
        val content = MessageDialog.content(MessageKind.HINT, title, parts, footer, width, Material2AL.CHECK)
        dialog.contentPane = content
        dialog.rootPane.defaultButton = null
        ignoreEnter(dialog.rootPane, JComponent.WHEN_IN_FOCUSED_WINDOW)
        // The focus is on the text and not on a button: Space plays the video in the review, and it must press nothing here
        content.isFocusable = true
        dialog.addWindowListener(object : WindowAdapter() {
            override fun windowOpened(e: WindowEvent) {
                content.requestFocusInWindow()
            }
        })
        DialogKit.onEscape(dialog) {
            onChoice(ReviewFinishChoice.CHECK)
            dialog.dispose()
        }
        dialog.isResizable = false
        dialog.pack()
        return dialog
    }

    /** Enter does nothing in [component]. Some looks press the focused button at Enter. */
    private fun ignoreEnter(component: JComponent, condition: Int) {
        component.getInputMap(condition).put(KeyStroke.getKeyStroke("ENTER"), "review-finish-ignore")
        component.actionMap.put("review-finish-ignore", object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent?) = Unit
        })
    }

    /** One fact in a dark box: a round [ikon] in [color] and the [text] ("**" marks are bold), which can wrap. */
    private class FactRow(id: String, ikon: Ikon, color: Color, text: String, private val rowWidth: Int) : JPanel(null), HeightForWidth {
        private val icon = UiKit.icon(ikon, ICON, color)
        private val label = WrapText(MessageDialog.runsOf(text, Palette.FG_2), 1.35f, rowWidth - TEXT_X - PAD_X)

        init {
            name = id
            isOpaque = false
            add(label)
        }

        override fun heightForWidth(width: Int) = label.heightForWidth(width - TEXT_X - PAD_X) + 2 * PAD_Y
        override fun getPreferredSize() = Dimension(rowWidth, heightForWidth(if (width > 0) width else rowWidth))
        override fun doLayout() = label.setBounds(TEXT_X, PAD_Y, width - TEXT_X - PAD_X, height - 2 * PAD_Y)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                UiKit.paintBox(g2, 0, 0, width, height, 6, Palette.INSET, Palette.LINE)
                icon.paintIcon(this, g2, PAD_X, (height - icon.iconHeight) / 2)
            } finally {
                g2.dispose()
            }
        }
    }

    private const val MAX_WIDTH = 640
    private const val ICON = 17
    private const val PAD_X = 10
    private const val PAD_Y = 8
    private const val TEXT_X = PAD_X + ICON + 9
}
