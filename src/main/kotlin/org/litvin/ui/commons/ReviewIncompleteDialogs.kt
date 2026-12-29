package org.litvin.ui.commons

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.i18n.tr
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Insets
import java.awt.event.ActionEvent
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.MouseEvent
import java.awt.geom.Ellipse2D
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.ToolTipManager

/** The answer of the dialog of the Points tab when the review of the detected points is not complete. */
enum class ReviewIncompleteChoice {
    /** "Go to review": the review opens. */
    REVIEW,

    /** "Accept N points" in the confirmation step: the points that are not reviewed get the mark "reviewed". */
    ACCEPT,

    /** "Dismiss", Esc or the close button of the window. */
    DISMISS,
}

/** The answer of the check before an export when the review of the detected points is not complete. */
enum class ExportReviewChoice {
    /** "Export anyway". */
    EXPORT,

    /** "Go to review". */
    REVIEW,

    /** Esc or the close button of the window: no export. */
    CANCEL,
}

/** Asks what to do with a review that is not complete. Tests replace the dialog with a fake. */
fun interface ReviewIncompleteAsk {
    /** [open] points of [total] are not reviewed. */
    fun ask(parent: Component, open: Int, total: Int): ReviewIncompleteChoice
}

/** Asks if an export can start when the review is not complete. Tests replace the dialog with a fake. */
fun interface ExportReviewAsk {
    /** [open] points of [total] are not reviewed. */
    fun ask(parent: Component, open: Int, total: Int): ExportReviewChoice
}

/**
 * The dialogs for a review of the detected points that is not complete (the author, 2026-12-18; the mockups in
 * design/review-incomplete-dialog). They use the message box design with the "pending actions" icon (a clipboard with
 * a clock) in a yellow rounded square.
 *
 * - [points]: shows when the Points tab opens. "Accept all points as is" replaces the content of the same window with
 *   a confirmation step (a lime check icon), with "Back" (Esc) and "Accept N points".
 * - [export]: shows before an export starts.
 */
internal object ReviewIncompleteDialogs {
    /** The dialog of the Points tab. */
    val points = ReviewIncompleteAsk { parent, open, total ->
        var result = ReviewIncompleteChoice.DISMISS
        val dialog = buildPoints(parent, open, total) { result = it }
        show(dialog, parent)
        result
    }

    /** The check before an export. */
    val export = ExportReviewAsk { parent, open, total ->
        var result = ExportReviewChoice.CANCEL
        val dialog = buildExport(parent, open, total) { result = it }
        show(dialog, parent)
        result
    }

    private fun show(dialog: JDialog, parent: Component) {
        dialog.setLocationRelativeTo(SwingUtilities.getWindowAncestor(parent) ?: parent)
        DialogKit.showModal(dialog)
    }

    /** Builds the packed dialog of the Points tab without showing it. [onChoice] gets the answer before the dialog closes. */
    fun buildPoints(parent: Component?, open: Int, total: Int, onChoice: (ReviewIncompleteChoice) -> Unit): JDialog {
        val title = tr("review.incomplete.title")
        val dialog = DialogKit.modal(parent, title)
        dialog.name = "review-incomplete-dialog"
        fun close(choice: ReviewIncompleteChoice) {
            onChoice(choice)
            dialog.dispose()
        }
        var confirmStep = false
        lateinit var showFirst: () -> Unit

        fun showConfirm() {
            confirmStep = true
            val back = UiButton(tr("review.incomplete.confirm.back")).apply {
                name = "review-incomplete-back"
                keys = listOf(ESC)
                addActionListener { showFirst() }
            }
            val accept = UiButton(tr("review.incomplete.confirm.accept", "count" to open), kind = UiButton.Kind.LIME).apply {
                name = "review-incomplete-accept-confirm"
                addActionListener { close(ReviewIncompleteChoice.ACCEPT) }
            }
            val footer = DialogKit.footer(right = listOf(back, accept))
            val width = widthFor(footer)
            val textWidth = MessageDialog.textWidthOf(width)
            val parts = listOf(
                MessageDialog.paragraph(tr("review.incomplete.confirm.changes"), width),
                bullets(
                    listOf(
                        tr("review.incomplete.confirm.points", "count" to open),
                        tr("review.incomplete.confirm.same"),
                    ),
                    textWidth,
                ),
            )
            dialog.title = tr("review.incomplete.confirm.title")
            replace(
                dialog,
                MessageDialog.content(MessageKind.HINT, tr("review.incomplete.confirm.title"), parts, footer, width, Material2AL.CHECK, square = true),
                accept,
            )
        }

        showFirst = {
            confirmStep = false
            val accept = UiButton(tr("review.incomplete.accept")).apply {
                name = "review-incomplete-accept"
                addActionListener { showConfirm() }
            }
            val help = HelpMark(tr("review.incomplete.acceptTip", "count" to open)).apply { name = "review-incomplete-accept-help" }
            val dismiss = UiButton(tr("review.incomplete.dismiss")).apply {
                name = "review-incomplete-dismiss"
                keys = listOf(ESC)
                addActionListener { close(ReviewIncompleteChoice.DISMISS) }
            }
            val review = UiButton(tr("review.incomplete.goToReview") + ARROW, kind = UiButton.Kind.LIME).apply {
                name = "review-incomplete-review"
                addActionListener { close(ReviewIncompleteChoice.REVIEW) }
            }
            val footer = DialogKit.footer(left = listOf(accept, help), right = listOf(dismiss, review))
            val width = widthFor(footer)
            val parts = listOf(
                countPill(open, total),
                MessageDialog.paragraph(tr("review.incomplete.why"), width),
                MessageDialog.paragraph(tr("review.incomplete.suggest"), width),
            )
            dialog.title = title
            replace(dialog, MessageDialog.content(MessageKind.WARNING, title, parts, footer, width, Material2MZ.PENDING_ACTIONS, square = true), review)
        }
        showFirst()
        // Esc: Dismiss in the first step, Back in the confirmation step
        DialogKit.onEscape(dialog) { if (confirmStep) showFirst() else close(ReviewIncompleteChoice.DISMISS) }
        dialog.isResizable = false
        return dialog
    }

    /** Builds the packed check before an export without showing it. [onChoice] gets the answer before the dialog closes. */
    fun buildExport(parent: Component?, open: Int, total: Int, onChoice: (ExportReviewChoice) -> Unit): JDialog {
        val title = tr("review.incomplete.export.title")
        val dialog = DialogKit.modal(parent, title)
        dialog.name = "export-review-dialog"
        fun close(choice: ExportReviewChoice) {
            onChoice(choice)
            dialog.dispose()
        }
        val anyway = UiButton(tr("review.incomplete.export.anyway")).apply {
            name = "export-review-anyway"
            addActionListener { close(ExportReviewChoice.EXPORT) }
        }
        val review = UiButton(tr("review.incomplete.goToReview") + ARROW, kind = UiButton.Kind.LIME).apply {
            name = "export-review-review"
            addActionListener { close(ExportReviewChoice.REVIEW) }
        }
        val footer = DialogKit.footer(right = listOf(anyway, review))
        val width = widthFor(footer)
        val parts = listOf(countPill(open, total), MessageDialog.paragraph(tr("review.incomplete.export.text"), width))
        replace(dialog, MessageDialog.content(MessageKind.WARNING, title, parts, footer, width, Material2MZ.PENDING_ACTIONS, square = true), review)
        DialogKit.onEscape(dialog) { close(ExportReviewChoice.CANCEL) }
        dialog.isResizable = false
        return dialog
    }

    /** Puts [content] in [dialog], packs it, and keeps its center. [main] is the default button and gets the focus. */
    private fun replace(dialog: JDialog, content: JPanel, main: UiButton) {
        val center = if (dialog.isShowing) dialog.bounds.let { java.awt.Point(it.centerX.toInt(), it.centerY.toInt()) } else null
        dialog.contentPane = content
        dialog.rootPane.defaultButton = main
        dialog.pack()
        if (center != null) dialog.setLocation(center.x - dialog.width / 2, center.y - dialog.height / 2)
        SwingUtilities.invokeLater { main.requestFocusInWindow() }
    }

    /** The width of the dialog: [DialogKit.WIDE], or more when the buttons need more room in one row (up to [MAX_WIDTH]). */
    private fun widthFor(footer: JComponent): Int =
        (footer.preferredSize.width).coerceIn(DialogKit.WIDE, MAX_WIDTH)

    /** "● 9 of 12 points are not reviewed yet" in a dark box, with the count in bold. */
    private fun countPill(open: Int, total: Int): JComponent {
        val text = tr("review.incomplete.count", "open" to open, "total" to total)
        val pill = object : JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)) {
            override fun paintComponent(g: Graphics) {
                val g2 = UiKit.smooth(g)
                try {
                    UiKit.paintBox(g2, 0, 0, width, height, 6, Palette.INSET, Palette.LINE)
                } finally {
                    g2.dispose()
                }
            }
        }.apply {
            name = "review-incomplete-count"
            isOpaque = false
            border = BorderFactory.createEmptyBorder(6, 10, 6, 12)
            add(JLabel(Dot).apply { border = BorderFactory.createEmptyBorder(0, 0, 0, 8) })
            MessageDialog.runsOf(text, Palette.FG_2).forEach { run ->
                add(FullTextLabel(run.text).apply {
                    font = run.font
                    foreground = run.color
                })
            }
        }
        // The box is as wide as its text, at the left of the text column
        return JPanel(BorderLayout()).apply {
            isOpaque = false
            add(pill, BorderLayout.WEST)
        }
    }

    /** A list with a bullet before each line. The lines wrap under their own text. */
    private fun bullets(lines: List<String>, width: Int): JComponent = Stack(pad = Insets(2, 0, 0, 0)).apply {
        lines.forEachIndexed { index, line ->
            val row = object : JPanel(BorderLayout(8, 0)), HeightForWidth {
                val text = WrapText(MessageDialog.runsOf(line, Palette.FG_2), 1.55f, width - BULLET_WIDTH)
                override fun heightForWidth(width: Int) = text.heightForWidth(width - BULLET_WIDTH)
                override fun getPreferredSize() = Dimension(width, heightForWidth(width))
            }.apply {
                isOpaque = false
                add(JLabel("•").apply {
                    font = UiKit.font(13f)
                    foreground = Palette.FG_2
                    verticalAlignment = JLabel.TOP
                    preferredSize = Dimension(BULLET_WIDTH - 8, 20)
                }, BorderLayout.WEST)
                add(text, BorderLayout.CENTER)
            }
            add(row, gapAfter = if (index == lines.lastIndex) 0 else 4)
        }
    }

    /** The blue dot of the count box. */
    private object Dot : Icon {
        override fun getIconWidth() = 7
        override fun getIconHeight() = 7
        override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = Palette.BLUE
                g2.fill(Ellipse2D.Double(x.toDouble(), y.toDouble(), 7.0, 7.0))
            } finally {
                g2.dispose()
            }
        }
    }

    /**
     * A small round "?" mark. Its tooltip shows on mouse hover and when it gets the keyboard focus (Tab), because the
     * author wants no visible help line.
     */
    private class HelpMark(tip: String) : JComponent() {
        init {
            toolTipText = Html.wrappedTooltip(tip, TIP_WIDTH)
            isFocusable = true
            isOpaque = false
            preferredSize = Dimension(SIZE + 8, SIZE)
            addFocusListener(object : FocusAdapter() {
                override fun focusGained(e: FocusEvent) {
                    repaint()
                    showTip()
                }

                override fun focusLost(e: FocusEvent) {
                    repaint()
                    ToolTipManager.sharedInstance().mouseExited(mouse(MouseEvent.MOUSE_EXITED))
                }
            })
            // Space on the focused mark shows the tooltip again
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("SPACE"), "show-tip")
            actionMap.put("show-tip", object : AbstractAction() {
                override fun actionPerformed(e: ActionEvent) = showTip()
            })
        }

        /** Shows the tooltip now: the tooltip manager gets a mouse entry at the center, with no wait. */
        fun showTip() {
            if (!isShowing) return
            val manager = ToolTipManager.sharedInstance()
            val delay = manager.initialDelay
            manager.initialDelay = 0
            manager.mouseEntered(mouse(MouseEvent.MOUSE_ENTERED))
            manager.mouseMoved(mouse(MouseEvent.MOUSE_MOVED))
            manager.initialDelay = delay
        }

        private fun mouse(id: Int) = MouseEvent(this, id, System.currentTimeMillis(), 0, width / 2, height / 2, 0, false)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val x = 4
                val y = (height - SIZE) / 2
                g2.color = if (isFocusOwner) Palette.LIME else Palette.LINE_2
                g2.stroke = java.awt.BasicStroke(1.2f)
                g2.draw(Ellipse2D.Double(x + 0.6, y + 0.6, SIZE - 1.2, SIZE - 1.2))
                val font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
                g2.font = font
                g2.color = Palette.FG_2
                val metrics = g2.fontMetrics
                g2.drawString("?", x + (SIZE - metrics.stringWidth("?")) / 2f, y + (SIZE + metrics.ascent - metrics.descent) / 2f)
            } finally {
                g2.dispose()
            }
        }

        companion object {
            const val SIZE = 22
            const val TIP_WIDTH = 300
        }
    }

    /** The key chip of Escape, from the catalog. */
    private val ESC get() = AppShortcuts.displayName("ESCAPE")
    private const val ARROW = " →"
    private const val MAX_WIDTH = 640
    private const val BULLET_WIDTH = 18
}
