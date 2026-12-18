package org.litvin.ui.feedback

import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.feedback.FeedbackRules
import org.litvin.i18n.tr
import org.litvin.ui.commons.AuthorPortrait
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.Dialog
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Insets
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.awt.event.ActionEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JPanel
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.text.JTextComponent

/*
 * Release 2.0.0 (the author approved it, 2026-12-19): the request for a rating of the detection. [RatingPrompt] opens
 * it once, after the first detection review. Send goes through the feedback form ([FeedbackLauncher.sendNow]).
 */

/** The message to the author: the rating on the first line (English, for the author), then the text of the user. */
internal fun ratingMessage(rating: Int, text: String): String =
    "Detection rating: $rating/${StarRating.COUNT}" + text.trim().let { if (it.isEmpty()) "" else "\n\n$it" }

/**
 * Five stars for a rating from 1 to 5. The pointer on a star lights it and the stars before it; a click sets the
 * rating. [onRate] gets each new rating.
 */
internal class StarRating(private val onRate: (Int) -> Unit) : JPanel(null) {
    /** The rating, 0 before the first click. */
    var value = 0
        set(v) {
            field = v.coerceIn(0, COUNT)
            repaint()
        }

    private var hover = 0

    init {
        name = "rating-stars"
        isOpaque = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        toolTipText = ""
        getAccessibleContext().accessibleName = tr("rating.title")
        val mouse = object : MouseAdapter() {
            override fun mouseMoved(e: MouseEvent) {
                hover = starAt(e.x)
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hover = 0
                repaint()
            }

            override fun mouseClicked(e: MouseEvent) {
                starAt(e.x).takeIf { it > 0 }?.let(::rate)
            }
        }
        addMouseListener(mouse)
        addMouseMotionListener(mouse)
    }

    /** Sets the rating as a click on star [n] does. */
    fun rate(n: Int) {
        value = n
        getAccessibleContext().accessibleDescription = tr("rating.star", "n" to n)
        onRate(n)
    }

    private fun starAt(x: Int): Int = (x / (SIZE + GAP) + 1).takeIf { x >= 0 && x % (SIZE + GAP) < SIZE && it <= COUNT } ?: 0

    override fun getToolTipText(event: MouseEvent): String? = starAt(event.x).takeIf { it > 0 }?.let { tr("rating.star", "n" to it) }

    override fun getPreferredSize() = Dimension(COUNT * SIZE + (COUNT - 1) * GAP, SIZE)

    override fun getMinimumSize() = preferredSize

    override fun paintComponent(g: Graphics) {
        val lit = if (hover > 0) hover else value
        val g2 = UiKit.smooth(g)
        try {
            (1..COUNT).forEach { i ->
                val icon = if (i <= lit) UiKit.icon(Material2MZ.STAR, SIZE, Palette.YELLOW)
                else UiKit.icon(Material2MZ.STAR_BORDER, SIZE, Palette.FG_3)
                icon.paintIcon(this, g2, (i - 1) * (SIZE + GAP), 0)
            }
        } finally {
            g2.dispose()
        }
    }

    companion object {
        const val COUNT = 5
        const val SIZE = 36
        const val GAP = 6
    }
}

/** The author photo in a circle ([AuthorPortrait]) next to a short line of the author. */
private class AuthorLine(text: String) : JPanel(null), HeightForWidth {
    private val line = WrapText(text, UiKit.font(13f), Palette.FG_2, 1.45f, 300).apply { name = "rating-author-text" }

    init {
        isOpaque = false
        name = "rating-author"
        add(line)
    }

    private fun textWidth(width: Int) = width - PHOTO - GAP

    override fun heightForWidth(width: Int) = maxOf(PHOTO, heightAtWidth(line, textWidth(width)))

    override fun getPreferredSize() = Dimension(400, heightForWidth(400))

    override fun doLayout() {
        val w = textWidth(width)
        val h = heightAtWidth(line, w)
        line.setBounds(PHOTO + GAP, (height - h) / 2, w, h)
    }

    override fun paintComponent(g: Graphics) {
        val photo = AuthorPortrait.image ?: return
        val g2 = UiKit.smooth(g)
        try {
            g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g2.drawImage(photo, 0, (height - PHOTO) / 2, PHOTO, PHOTO, null)
        } finally {
            g2.dispose()
        }
    }

    companion object {
        const val PHOTO = 48
        const val GAP = 12
    }
}

/**
 * The rating form. First only the question and the stars, with "Not now". A click on a star (or a key 1 to 5 outside a
 * text field) opens the rest: the author line, "What could be improved?", the email for a reply with the check and the
 * notes of the feedback form, and Send. The stars stay and can change. [onSend] gets the rating, the text and the
 * email; [onSizeChanged] lets the window grow.
 */
internal class RatingPanel(
    private val contactEmail: String,
    private val systemSummary: String,
    savedEmail: String,
    private val onSend: (message: String, email: String) -> Unit,
    private val onClose: () -> Unit,
    private val onSizeChanged: () -> Unit = {},
) : JPanel(BorderLayout()) {
    private val stars = StarRating { expand() }

    private val title = WrapText(tr("rating.title"), UiKit.font(16f, UiKit.Weight.SEMIBOLD), Palette.FG, 1.35f, WIDTH - 2 * DialogKit.PAD_X).apply {
        name = "rating-title"
        centered = true
    }

    val text = JTextArea(4, 40).apply {
        name = "rating-text"
        lineWrap = true
        wrapStyleWord = true
    }

    val email = JTextField(savedEmail, 30).apply {
        name = "rating-email"
        onEdit { checkEmail() }
    }
    private val emailError = DialogKit.errorLine("rating-email-error")

    private fun paragraph(value: String, id: String) =
        WrapText(listOf(TextRun(value, UiKit.font(12f), Palette.FG_3)), 1.45f, WIDTH - 2 * DialogKit.PAD_X).apply { name = id }

    /** The parts that show after the first rating. */
    private val more: List<JComponent> = listOf(
        AuthorLine(tr("rating.author")),
        DialogKit.field(tr("rating.improve"), DialogKit.inputBox(text, boxHeight = 96, padding = 6)),
        DialogKit.field(tr("rating.email"), DialogKit.inputBox(email) { emailError.text.isNotBlank() }, note = tr("feedback.optional")),
        paragraph(tr("feedback.replyNote", "email" to contactEmail), "rating-reply-note"),
        emailError,
        paragraph(tr("feedback.appAdds", "system" to "BananaShot $systemSummary"), "rating-system"),
    ).onEach { it.isVisible = false }

    private val notNow = UiButton(tr("rating.notNow"), kind = UiButton.Kind.GHOST, buttonHeight = UiButton.SMALL_HEIGHT).apply {
        name = "rating-not-now"
        addActionListener { onClose() }
    }

    private val send = UiButton(tr("feedback.send"), Material2MZ.SEND, UiButton.Kind.LIME).apply {
        name = "rating-send"
        isVisible = false
        addActionListener { if (checkEmail()) onSend(message(), this@RatingPanel.email.text.trim()) }
    }

    /** True after the first rating: the form shows all its parts. */
    val expanded: Boolean get() = send.isVisible

    init {
        name = "rating-panel"
        val starsRow = JPanel(java.awt.FlowLayout(java.awt.FlowLayout.CENTER, 0, 0)).apply {
            isOpaque = false
            add(stars)
        }
        val top = Stack(pad = Insets(20, DialogKit.PAD_X, 4, DialogKit.PAD_X), gap = 14).apply {
            add(title)
            add(starsRow)
        }
        val body = Stack(pad = Insets(6, DialogKit.PAD_X, 10, DialogKit.PAD_X), gap = 10).apply {
            more.forEach { part -> add(part, gapAfter = if (part === emailError) 0 else null) }
        }
        add(DialogKit.content(WIDTH, top, body, DialogKit.footer(right = listOf(notNow, send))), BorderLayout.CENTER)
        // Keys 1 to 5 set the rating, but not while a text field has the focus (there a digit is text)
        (1..StarRating.COUNT).forEach { n ->
            val id = "rating.$n"
            getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(('0' + n).toString()), id)
            getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("NUMPAD$n"), id)
            actionMap.put(id, object : AbstractAction() {
                override fun actionPerformed(e: ActionEvent?) {
                    if (KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner !is JTextComponent) stars.rate(n)
                }
            })
        }
    }

    /** Shows the rest of the form after the first rating. */
    private fun expand() {
        if (expanded) return
        more.forEach { it.isVisible = true }
        send.isVisible = true
        SwingUtilities.getRootPane(this)?.defaultButton = send
        revalidate()
        onSizeChanged()
        SwingUtilities.invokeLater { text.requestFocusInWindow() }
    }

    /** The check of the feedback form: an empty email is OK, else it must be valid. */
    fun checkEmail(): Boolean {
        val value = email.text.trim()
        val ok = value.isEmpty() || FeedbackRules.isValidEmail(value)
        emailError.text = if (ok) " " else tr("feedback.error.email")
        return ok
    }

    /** The message to the author ([ratingMessage]). */
    fun message(): String = ratingMessage(stars.value, text.text)

    /** For tests: the rating, 0 before the first click. */
    val rating: Int get() = stars.value

    /** For tests: the text under the email field, a blank line when the email is OK. */
    val emailErrorText: String get() = emailError.text

    /** Sets the rating as a click does (for the snapshots and the tests). */
    fun rate(n: Int) = stars.rate(n)

    private fun JTextComponent.onEdit(action: () -> Unit) {
        document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) = action()
            override fun removeUpdate(e: DocumentEvent?) = action()
            override fun changedUpdate(e: DocumentEvent?) = action()
        })
    }

    companion object {
        const val WIDTH = 460
    }
}

/**
 * The window of the rating form over [owner]. It is modal, so no hint shows over it. Esc, the close button and "Not
 * now" close it. Send closes it and gives the message and the email to [onSend].
 */
internal class RatingDialog(
    owner: Window?,
    contactEmail: String,
    systemSummary: String,
    savedEmail: String,
    onSend: (message: String, email: String) -> Unit,
) : JDialog(owner, tr("rating.window"), Dialog.ModalityType.APPLICATION_MODAL) {
    val panel = RatingPanel(
        contactEmail, systemSummary, savedEmail,
        onSend = { message, email ->
            dispose()
            onSend(message, email)
        },
        onClose = { dispose() },
        onSizeChanged = { if (isDisplayable) repack() },
    )

    init {
        name = "rating-dialog"
        defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
        DialogKit.onEscape(this) { dispose() }
        contentPane = panel
        pack()
        setLocationRelativeTo(owner)
    }

    /** A new size after the form grows; the window keeps its center. */
    private fun repack() {
        val center = java.awt.Point(x + width / 2, y + height / 2)
        pack()
        setLocation(center.x - width / 2, center.y - height / 2)
    }
}
