package org.litvin.ui.feedback

import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.feedback.FeedbackRules
import org.litvin.feedback.failedDetectionMessage
import org.litvin.feedback.poorDetectionMessage
import org.litvin.i18n.tr
import org.litvin.ui.commons.AuthorPortrait
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.SwitchBox
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import org.litvin.ui.tabs.points.detect.PoorDetection
import org.litvin.ui.tabs.points.detect.PoorDetection.Moment
import java.awt.BorderLayout
import java.awt.Dialog
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Insets
import java.awt.Window
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.text.JTextComponent

/*
 * B-87 (the author, 2026-12-23, design option 2 "Facts first", version 2: `design/poor-detection-window/final.html`):
 * the window after a poor detection. Moment A: the run is added and the result is almost empty. Moment B: the review is
 * finished (or the user left it, with the numbers of the checked part) and the repair share is high. The window asks
 * the user to write to the author. [PoorDetectionPrompt] opens it; Send goes through the feedback form.
 * The author, 2026-12-27: the third moment is a failed detection. There the window shows the error, and in place of the
 * video share it has a switch for the error and the end of the log, with "Show the data".
 */

/** How the window closed. */
internal enum class PoorDetectionOutcome { SENT, CLOSED, STOPPED }

/** The texts of the window that need a calculation. */
internal object PoorDetectionTexts {
    /** Points for each hour of a good match: the lowest value of the good lab matches (S3). */
    const val GOOD_POINTS_PER_HOUR = 81

    /** The length of [seconds] as hours and minutes ("1 h 35 min"), or minutes only under 1 h. */
    fun length(seconds: Int): String {
        val minutes = seconds / 60
        return if (minutes >= 60) tr("detect.poor.length.hm", "h" to minutes / 60, "m" to minutes % 60)
        else tr("detect.poor.length.m", "m" to minutes)
    }

    /**
     * The points that a good match of [seconds] has at least (81 for each hour), rounded down to a round number: to
     * tens under 100, to fifties from 100. For example 1 h 35 min: 128, so "more than 100".
     */
    fun usualPoints(seconds: Int): Int {
        val n = (GOOD_POINTS_PER_HOUR.toLong() * seconds / 3600).toInt()
        return if (n < 100) n / 10 * 10 else n / 50 * 50
    }

    /** The longest error text of the box. The failed page shows the full text. */
    const val MAX_ERROR = 300

    /** The error of a failed detection for "What the app sees": the text of the failed page, cut to [MAX_ERROR]. */
    fun error(shown: String): String = if (shown.length <= MAX_ERROR) shown else FeedbackRules.cut(shown, MAX_ERROR).trimEnd() + "…"

    /** The lines of "What the app sees" before the review, or after a failed detection. */
    fun seen(facts: PoorDetection.Facts): List<String> = facts.failure?.let { listOf(error(it.shown)) } ?: listOf(
        if (facts.points == 0) tr("detect.poor.none", "length" to length(facts.rangeSeconds))
        else tr("detect.poor.found", "count" to facts.points, "length" to length(facts.rangeSeconds)),
        tr("detect.poor.usual", "n" to usualPoints(facts.rangeSeconds)),
    )

    /**
     * "Only 82 of the 120 points it found were real points", or null when over 90 % of them were real: there the fault
     * is the missed points (the card "added by hand" shows them), and "only 40 of the 40" would be wrong.
     */
    fun real(facts: PoorDetection.Facts): String? {
        if (facts.kept * 10L > facts.detected * 9L || facts.detected == 0) return null
        val key = if (facts.moment == Moment.LEFT) "detect.poor.real.left" else "detect.poor.real"
        return tr(key, "kept" to facts.kept, "found" to facts.detected)
    }
}

/** A text area with a gray example text while it is empty. */
private class ExampleTextArea(private val example: String) : JTextArea(3, 40) {
    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        if (text.isNotEmpty()) return
        val g2 = UiKit.smooth(g)
        try {
            val m = g2.getFontMetrics(font)
            val i = insets
            g2.font = font
            g2.color = Palette.FG_3
            g2.drawString(example, i.left, i.top + m.ascent)
        } finally {
            g2.dispose()
        }
    }
}

/** The box "What the app sees": a yellow tint with a title and the lines. */
private class SeenBox(lines: List<String>) : JPanel(null), HeightForWidth {
    private val title = WrapText(tr("detect.poor.sees"), UiKit.font(12f, UiKit.Weight.SEMIBOLD), Palette.YELLOW, 1.4f)
    private val items = lines.map { WrapText(it, UiKit.font(13f), Palette.FG, 1.45f) }

    init {
        isOpaque = false
        name = "poor-seen"
        add(title)
        items.forEachIndexed { i, item -> add(item.apply { name = "poor-seen-$i" }) }
    }

    private val parts get() = listOf(title) + items

    /** The text width of [part]: the items have room for the bullet on the left. */
    private fun partWidth(part: JComponent, width: Int) = width - PAD * 2 - if (part === title) 0 else BULLET

    override fun heightForWidth(width: Int) = PAD * 2 + parts.sumOf { heightAtWidth(it, partWidth(it, width)) } + GAP * items.size

    override fun getPreferredSize() = Dimension(400, heightForWidth(400))

    override fun doLayout() {
        var y = PAD
        parts.forEach { part ->
            val w = partWidth(part, width)
            val h = heightAtWidth(part, w)
            part.setBounds(width - PAD - w, y, w, h)
            y += h + GAP
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width, height, 6, Palette.YELLOW_TINT, Palette.YELLOW_LINE)
            g2.color = Palette.FG_2
            val line = g2.getFontMetrics(UiKit.font(13f)).height
            items.forEach { item -> g2.fill(java.awt.geom.Ellipse2D.Double(PAD + 3.0, item.y + line / 2.0 - 2.0, 4.0, 4.0)) }
        } finally {
            g2.dispose()
        }
    }

    companion object {
        const val PAD = 10
        const val GAP = 2
        const val BULLET = 14
    }
}

/** The three numbers of the review side by side, each in a card with its label. */
private class NumberCards(values: List<Pair<Int, String>>) : JPanel(null), HeightForWidth {
    private val numbers = values.map { (n, _) -> WrapText(n.toString(), UiKit.font(18f, UiKit.Weight.SEMIBOLD), Palette.FG, 1.2f) }
    private val labels = values.map { (_, label) -> WrapText(label, UiKit.font(11.5f), Palette.FG_2, 1.35f) }

    init {
        isOpaque = false
        name = "poor-numbers"
        numbers.forEachIndexed { i, it -> add(it.apply { name = "poor-number-$i" }) }
        labels.forEach { add(it) }
    }

    private fun cell(width: Int) = (width - GAP * (numbers.size - 1)) / numbers.size

    override fun heightForWidth(width: Int): Int {
        val inner = cell(width) - PAD * 2
        return PAD * 2 + numbers.indices.maxOf { heightAtWidth(numbers[it], inner) + heightAtWidth(labels[it], inner) }
    }

    override fun getPreferredSize() = Dimension(400, heightForWidth(400))

    override fun doLayout() {
        val w = cell(width)
        numbers.indices.forEach { i ->
            val x = i * (w + GAP) + PAD
            val nh = heightAtWidth(numbers[i], w - PAD * 2)
            numbers[i].setBounds(x, PAD, w - PAD * 2, nh)
            labels[i].setBounds(x, PAD + nh, w - PAD * 2, heightAtWidth(labels[i], w - PAD * 2))
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val w = cell(width)
            numbers.indices.forEach { i -> UiKit.paintBox(g2, i * (w + GAP), 0, w, height, 6, Palette.CARD, Palette.LINE) }
        } finally {
            g2.dispose()
        }
    }

    companion object {
        const val PAD = 9
        const val GAP = 8
    }
}

/** The author photo in a circle ([AuthorPortrait]) next to the note of the author, with an optional signature under it. */
private class AuthorNote(runs: List<TextRun>, sign: String?) : JPanel(null), HeightForWidth {
    private val line = WrapText(runs, 1.45f, 300).apply { name = "poor-author-text" }
    private val signature = sign?.let { WrapText(it, UiKit.font(12f), Palette.FG_3, 1.4f).apply { name = "poor-author-sign" } }

    init {
        isOpaque = false
        name = "poor-author"
        add(line)
        signature?.let { add(it) }
    }

    private fun textWidth(width: Int) = width - PHOTO - GAP

    private fun textHeight(width: Int) = heightAtWidth(line, textWidth(width)) + (signature?.let { SIGN_GAP + heightAtWidth(it, textWidth(width)) } ?: 0)

    override fun heightForWidth(width: Int) = maxOf(PHOTO, textHeight(width))

    override fun getPreferredSize() = Dimension(400, heightForWidth(400))

    override fun doLayout() {
        val w = textWidth(width)
        val h = heightAtWidth(line, w)
        val top = (height - textHeight(width)) / 2
        line.setBounds(PHOTO + GAP, top, w, h)
        signature?.setBounds(PHOTO + GAP, top + h + SIGN_GAP, w, heightAtWidth(signature, w))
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
        const val SIGN_GAP = 4
    }
}

/** A switch on the left, its title (semibold) and the note under it, and an optional [action] at the right end. */
private class SwitchRow(val box: SwitchBox, id: String, titleText: String, noteText: String, private val action: JComponent? = null) : JPanel(null), HeightForWidth {
    private val title = WrapText(titleText, UiKit.font(13f, UiKit.Weight.SEMIBOLD), Palette.FG, 1.4f)
    private val note = WrapText(noteText, UiKit.font(12f), Palette.FG_3, 1.4f)

    init {
        isOpaque = false
        name = "$id-row"
        box.name = id
        box.getAccessibleContext().accessibleName = titleText
        box.getAccessibleContext().accessibleDescription = noteText
        add(box)
        add(title)
        add(note)
        action?.let { add(it) }
    }

    private fun textWidth(width: Int) = width - box.preferredSize.width - GAP - (action?.let { it.preferredSize.width + GAP } ?: 0)

    override fun heightForWidth(width: Int) = heightAtWidth(title, textWidth(width)) + heightAtWidth(note, textWidth(width))

    override fun getPreferredSize() = Dimension(400, heightForWidth(400))

    override fun doLayout() {
        val bw = box.preferredSize.width
        val w = textWidth(width)
        val th = heightAtWidth(title, w)
        box.setBounds(0, (th - box.preferredSize.height) / 2, bw, box.preferredSize.height)
        title.setBounds(bw + GAP, 0, w, th)
        note.setBounds(bw + GAP, th, w, heightAtWidth(note, w))
        action?.let {
            val a = it.preferredSize
            it.setBounds(width - a.width, (height - a.height) / 2, a.width, a.height)
        }
    }

    companion object {
        const val GAP = 10
    }
}

/**
 * The form of the window for [facts]. [showStop]: "Don't show again" shows (after 3 windows in a row with no message).
 * Send checks the form ([check]) and gives the message and the email to [onSend]; "Not now" and "Don't show again" give
 * [onClose] their outcome. [onShowData]: "Show the data" of a failed detection, with the report of the form now.
 */
internal class PoorDetectionPanel(
    private val facts: PoorDetection.Facts,
    savedEmail: String,
    showStop: Boolean,
    private val onSend: (PoorDetectionReport) -> Unit,
    private val onClose: (PoorDetectionOutcome) -> Unit,
    private val onShowData: (PoorDetectionReport) -> Unit = {},
) : JPanel(BorderLayout()) {
    private val failure = facts.failure
    private val before = facts.moment == Moment.DETECTED
    private val left = facts.moment == Moment.LEFT

    private val title = WrapText(
        if (failure != null) tr("detect.poor.title.failed", "count" to failure.count)
        else tr(if (before) "detect.poor.title.detected" else if (left) "detect.poor.title.left" else "detect.poor.title.reviewed"),
        UiKit.font(16f, UiKit.Weight.SEMIBOLD), Palette.FG, 1.35f,
    ).apply { name = "poor-title" }

    val text: JTextArea = ExampleTextArea(
        tr(if (failure != null) "detect.poor.example.failed" else if (before) "detect.poor.example.detected" else "detect.poor.example.reviewed"),
    ).apply {
        name = "poor-text"
        lineWrap = true
        wrapStyleWord = true
        onEdit { if (errorsShown) check() }
    }
    private val textError = DialogKit.errorLine("poor-text-error")

    val email = JTextField(savedEmail, 30).apply {
        name = "poor-email"
        onEdit { if (errorsShown) check() }
    }
    private val emailError = DialogKit.errorLine("poor-email-error")
    private val emailNote = optionalNote("poor-email-optional")

    /** "optional" at the message: only after a failed detection, while the error and the log go with the report. */
    private val textNote = optionalNote("poor-text-optional").apply { isVisible = failure != null }

    val share = SwitchBox("").apply {
        isSelected = false
        addActionListener {
            emailNote.isVisible = !isSelected
            if (errorsShown) check()
        }
    }

    /** The switch of a failed detection: the error and the end of the log go with the report. On at the start. */
    val attach = SwitchBox("").apply {
        isSelected = true
        addActionListener {
            textNote.isVisible = isSelected
            if (errorsShown) check()
        }
    }

    private val showData = UiButton(tr("feedback.showData"), Material2MZ.VISIBILITY, UiButton.Kind.GHOST, buttonHeight = UiButton.SMALL_HEIGHT).apply {
        name = "poor-show-data"
        toolTipText = tr("feedback.showData.tooltip")
        addActionListener { if (check()) onShowData(report()) }
    }

    /** True after the first Send with an error: then each edit checks the form again. */
    private var errorsShown = false

    private val notNow = UiButton(tr("rating.notNow"), kind = UiButton.Kind.GHOST, buttonHeight = UiButton.SMALL_HEIGHT).apply {
        name = "poor-not-now"
        addActionListener { onClose(PoorDetectionOutcome.CLOSED) }
    }

    private val stop = UiButton(tr("hint.toast.dontShowAgain"), kind = UiButton.Kind.GHOST, buttonHeight = UiButton.SMALL_HEIGHT).apply {
        name = "poor-stop"
        isVisible = showStop
        addActionListener { onClose(PoorDetectionOutcome.STOPPED) }
    }

    val send = UiButton(tr("feedback.send"), Material2MZ.SEND, UiButton.Kind.LIME).apply {
        name = "poor-send"
        addActionListener { if (check()) onSend(report()) }
    }

    init {
        name = "poor-panel"
        getAccessibleContext().accessibleName = tr("detect.poor.window")
        val inner = DialogKit.WIDE - 2 * DialogKit.PAD_X
        val body = Stack(pad = Insets(20, DialogKit.PAD_X, 12, DialogKit.PAD_X), gap = 12).apply {
            add(title.apply { wrapWidth = inner })
            if (before || failure != null) {
                add(SeenBox(PoorDetectionTexts.seen(facts)))
            } else {
                add(
                    NumberCards(
                        listOf(
                            facts.declined to tr("detect.poor.deleted"),
                            facts.added to tr("detect.poor.added"),
                            facts.moved to tr("detect.poor.moved"),
                        ),
                    ),
                )
                PoorDetectionTexts.real(facts)?.let { line ->
                    add(WrapText(line, UiKit.font(13f), Palette.FG_2, 1.45f, inner).apply { name = "poor-real" })
                }
            }
            add(authorNote())
            add(field(tr("detect.poor.message"), textNote, DialogKit.inputBox(text, boxHeight = 84, padding = 6) { textError.text.isNotBlank() }), gapAfter = 2)
            add(textError, gapAfter = 6)
            add(field(tr("detect.poor.email"), emailNote, DialogKit.inputBox(email) { emailError.text.isNotBlank() }), gapAfter = 2)
            add(emailError, gapAfter = 6)
            add(
                if (failure != null) SwitchRow(attach, "poor-attach", tr("detect.poor.log"), tr("detect.poor.logNote"), showData)
                else SwitchRow(share, "poor-share", tr("detect.poor.share"), tr("detect.poor.shareNote")),
            )
        }
        add(DialogKit.content(DialogKit.WIDE, null, body, DialogKit.footer(left = listOf(notNow, stop), right = listOf(send))), BorderLayout.CENTER)
    }

    private fun authorNote(): JComponent {
        val normal = UiKit.font(13f)
        return if (before || failure != null) {
            AuthorNote(
                listOf(
                    TextRun(tr("detect.poor.author.hi") + " ", UiKit.font(13f, UiKit.Weight.SEMIBOLD), Palette.FG),
                    TextRun(tr(if (failure != null) "detect.poor.author.failed" else "detect.poor.author.detected"), normal, Palette.FG_2),
                ),
                sign = null,
            )
        } else {
            AuthorNote(
                listOf(TextRun(tr(if (left) "detect.poor.author.left" else "detect.poor.author.reviewed"), normal, Palette.FG_2)),
                sign = tr("detect.poor.sign"),
            )
        }
    }

    private fun optionalNote(id: String) = JLabel("  " + tr("feedback.optional")).apply {
        name = id
        font = UiKit.font(11f)
        foreground = Palette.FG_3
    }

    /** A field with the name [label] and [note] ("optional") next to it; the form shows and hides the note. */
    private fun field(label: String, note: JLabel, input: JComponent): JComponent = JPanel(BorderLayout(0, 5)).apply {
        isOpaque = false
        add(JPanel(BorderLayout(0, 0)).apply {
            isOpaque = false
            add(JLabel(label).apply {
                font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
                foreground = Palette.FG_2
            }, BorderLayout.WEST)
            add(note, BorderLayout.CENTER)
        }, BorderLayout.NORTH)
        add(input, BorderLayout.CENTER)
    }

    /**
     * The rules of the form. The email: necessary while the share switch is on; else empty or valid. The text: it can be
     * empty only while the share switch is on with a valid email (the user offers the video and the author can reply).
     * After a failed detection, the email is optional, and the text can be empty while the error and the log go with it.
     */
    fun check(): Boolean {
        errorsShown = true
        val mail = email.text.trim()
        val emailText = when {
            failure == null && share.isSelected && mail.isEmpty() -> tr("detect.poor.error.email")
            mail.isNotEmpty() && !FeedbackRules.isValidEmail(mail) -> tr("feedback.error.email")
            else -> " "
        }
        val length = message().length
        val textText = when {
            text.text.isBlank() && failure != null && !attach.isSelected -> tr("detect.poor.error.textOrLog")
            text.text.isBlank() && failure == null && !share.isSelected -> tr("detect.poor.error.text")
            length > FeedbackRules.MAX_MESSAGE -> tr("feedback.error.tooLong", "length" to length, "max" to FeedbackRules.MAX_MESSAGE)
            else -> " "
        }
        emailError.text = emailText
        textError.text = textText
        repaint()
        return emailText.isBlank() && textText.isBlank()
    }

    /** The message to the author ([poorDetectionMessage], [failedDetectionMessage]). */
    fun message(): String = if (failure != null) failedDetectionMessage(failure.count, text.text, attach.isSelected)
    else poorDetectionMessage(facts, text.text, share.isSelected)

    /** The report of the form now. The error and the log go only with the switch of a failed detection on. */
    fun report(): PoorDetectionReport {
        val sent = failure?.takeIf { attach.isSelected }
        return PoorDetectionReport(message(), email.text.trim(), sent?.error, sent?.log, failed = failure != null)
    }

    /** For tests: the error lines, blank when the form is OK. */
    val textErrorText: String get() = textError.text
    val emailErrorText: String get() = emailError.text

    /** For tests: "optional" shows at the email field. */
    val emailOptional: Boolean get() = emailNote.isVisible

    /** For tests: "optional" shows at the message. */
    val textOptional: Boolean get() = textNote.isVisible

    /** For tests: "Don't show again" shows. */
    val stopShown: Boolean get() = stop.isVisible

    /** For tests and the snapshots: the switch as a click sets it. */
    fun setShare(on: Boolean) {
        if (share.isSelected != on) share.doClick()
    }

    /** For tests: the switch for the error and the log, as a click sets it. */
    fun setAttach(on: Boolean) {
        if (attach.isSelected != on) attach.doClick()
    }

    /** For tests: "Show the data", as a click. */
    fun showData() = showData.doClick()

    /** For tests: "Not now" and "Don't show again", as a click. */
    fun notNow() = notNow.doClick()
    fun stop() = stop.doClick()

    private fun JTextComponent.onEdit(action: () -> Unit) {
        document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) = action()
            override fun removeUpdate(e: DocumentEvent?) = action()
            override fun changedUpdate(e: DocumentEvent?) = action()
        })
    }

}

/**
 * The window over [owner], modal, with no title (the panel has the accessible name). Esc, the close button and "Not
 * now" give [PoorDetectionOutcome.CLOSED]; Send closes it and gives [onDone] SENT with the report. [dataText]: the exact
 * data of a report, for "Show the data" after a failed detection.
 */
internal class PoorDetectionDialog(
    owner: Window?,
    facts: PoorDetection.Facts,
    savedEmail: String,
    showStop: Boolean,
    dataText: (PoorDetectionReport) -> String = { "" },
    onDone: (PoorDetectionOutcome, PoorDetectionReport?) -> Unit,
) : JDialog(owner, "", Dialog.ModalityType.APPLICATION_MODAL) {
    private var done = false

    private fun finish(outcome: PoorDetectionOutcome, report: PoorDetectionReport?, call: (PoorDetectionOutcome, PoorDetectionReport?) -> Unit) {
        if (done) return
        done = true
        dispose()
        call(outcome, report)
    }

    val panel: PoorDetectionPanel = PoorDetectionPanel(
        facts, savedEmail, showStop,
        onSend = { report -> finish(PoorDetectionOutcome.SENT, report, onDone) },
        onClose = { outcome -> finish(outcome, null, onDone) },
        onShowData = { report -> DataWindow(this, dataText(report)).isVisible = true },
    )

    init {
        name = "poor-dialog"
        getAccessibleContext().accessibleName = tr("detect.poor.window")
        defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
        DialogKit.onEscape(this) { finish(PoorDetectionOutcome.CLOSED, null, onDone) }
        addWindowListener(object : java.awt.event.WindowAdapter() {
            override fun windowClosing(e: java.awt.event.WindowEvent?) = finish(PoorDetectionOutcome.CLOSED, null, onDone)
        })
        contentPane = panel
        pack()
        setLocationRelativeTo(owner)
        SwingUtilities.invokeLater { panel.text.requestFocusInWindow() }
    }
}
