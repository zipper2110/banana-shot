package org.litvin.ui.feedback.presenter

import org.litvin.feedback.FeedbackFailure
import org.litvin.feedback.FeedbackPreferences
import org.litvin.feedback.FeedbackReport
import org.litvin.feedback.FeedbackRules
import org.litvin.feedback.FeedbackSendResult
import org.litvin.feedback.FeedbackSender
import org.litvin.feedback.FeedbackSystemInfo
import java.net.URI
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Executor
import org.litvin.i18n.tr

/**
 * The feedback form (T2 of B-8). It keeps the draft while the dialog is closed, so the user does not lose the text.
 *
 * The send and the read of the log run on [background]. [ui] runs the result on the UI thread. One report ID stays
 * until the author has the report, so "Try again" sends the same `report_id`.
 *
 * @param sender null when the build has no endpoint. Then the user can only copy the report or write an email.
 * @param readLog the log text of decision 12, or null when there is no log file.
 */
class DefaultFeedbackPresenter(
    private val sender: FeedbackSender?,
    private val readLog: () -> String?,
    private val preferences: FeedbackPreferences,
    private val system: FeedbackSystemInfo,
    private val contactEmail: String,
    private val copyToClipboard: (String) -> Unit,
    private val openMail: (URI) -> Boolean,
    private val background: Executor,
    private val ui: (Runnable) -> Unit,
    private val newReportId: () -> UUID = UUID::randomUUID,
) : FeedbackPresenter {
    private var view: FeedbackView? = null
    private var reportId: UUID = newReportId()

    /** The log of [reportId]. "Show the data" and "Send" use the same text. */
    private var log: CachedLog? = null

    private class CachedLog(val reportId: UUID, val text: String?)

    /** The failure of the last send, or null. */
    private var failure: FeedbackFailure? = null

    /** B-87: the report ID of the next report that is alone: [dataText] shows it before the send. */
    private var aloneId: UUID? = null

    /** B-87: true while the draft is a report that is alone ([FeedbackRequest.alone]). */
    private var alone = false

    /** B-87: [FeedbackRequest.onSent] of the report that is alone. */
    private var aloneSent: (() -> Unit)? = null

    /** B-87: the draft that waits until the report that is alone is sent, or null. */
    private var waiting: WaitingDraft? = null

    private class WaitingDraft(val state: FeedbackViewState, val reportId: UUID)

    var state: FeedbackViewState = derive(emptyDraft())
        private set

    private fun emptyDraft() = FeedbackViewState(
        email = preferences.email,
        systemSummary = system.summary,
        contactEmail = contactEmail,
        canSendOnline = sender != null,
    )

    override fun attach(view: FeedbackView) {
        this.view = view
        view.render(state)
    }

    override fun detach() {
        view = null
    }

    override fun onIntent(intent: FeedbackIntent) {
        when (intent) {
            is FeedbackIntent.Open -> open(intent.request)
            is FeedbackIntent.SelectTopic -> edit { copy(topic = intent.topic) }
            is FeedbackIntent.EditMessage -> edit { copy(message = intent.text) }
            is FeedbackIntent.EditEmail -> edit { copy(email = intent.text) }
            is FeedbackIntent.SetAttachLog -> edit { copy(attachLog = intent.attach) }
            FeedbackIntent.RemoveError -> edit { copy(error = null) }
            FeedbackIntent.Send -> send()
            FeedbackIntent.ShowData -> showData()
            FeedbackIntent.CopyReport -> copyReport()
            FeedbackIntent.WriteEmail -> writeEmail()
        }
    }

    private fun open(request: FeedbackRequest) {
        if (state.phase == FeedbackPhase.SENDING) return
        if (request.alone) return openAlone(request)
        // A request with no values (the sidebar button) keeps the draft as it is.
        if (request.topic == null && request.error == null && request.message == null) return
        update(
            state.copy(
                topic = request.topic ?: state.topic,
                message = startMessage(state.message, request.message),
                error = FeedbackRules.errorText(request.error) ?: state.error,
                attachLog = request.attachLog || state.attachLog,
                // Another problem asks for the log files of the app
                logText = if (request.attachLog) request.log else state.logText,
            ),
        )
    }

    /** B-87: a new report with only the values of [request]. The present draft waits for the end of it. */
    private fun openAlone(request: FeedbackRequest) {
        if (!alone && (state.message.isNotBlank() || state.error != null)) waiting = WaitingDraft(state, reportId)
        alone = true
        aloneSent = request.onSent
        reportId = nextAloneId()
        aloneId = null
        log = null
        failure = null
        update(aloneDraft(request))
    }

    private fun nextAloneId(): UUID = aloneId ?: newReportId().also { aloneId = it }

    private fun aloneDraft(request: FeedbackRequest) = emptyDraft().copy(
        topic = request.topic,
        message = request.message.orEmpty().trim(),
        error = FeedbackRules.errorText(request.error),
        attachLog = request.attachLog,
        logText = request.log,
    )

    override fun dataText(request: FeedbackRequest, email: String): String =
        FeedbackReport.dataText(report(aloneDraft(request).copy(email = email), request.log.takeIf { request.attachLog }, nextAloneId()))

    private fun startMessage(draft: String, start: String?): String = when {
        start.isNullOrBlank() || start.trim() in draft -> draft
        draft.isBlank() -> start.trim()
        else -> draft.trimEnd() + "\n\n" + start.trim()
    }

    private fun edit(change: FeedbackViewState.() -> FeedbackViewState) {
        if (!state.inputsEnabled) return
        val changed = state.change()
        // A change after a failure goes back to a normal draft. The report ID stays.
        update(if (changed.phase == FeedbackPhase.FAILED) changed.copy(phase = FeedbackPhase.EDITING, status = "", statusIsError = false) else changed)
    }

    private fun send() {
        if (!state.sendEnabled && !state.showTryAgain) return
        val sender = sender ?: return
        val draft = state
        preferences.email = draft.email
        update(draft.copy(phase = FeedbackPhase.SENDING, status = tr("feedback.status.sending"), statusIsError = false))
        val id = reportId
        background.execute {
            val result = runCatching { sender.send(report(draft, logFor(id, draft), id)) }
                .getOrElse { FeedbackSendResult.Failed(FeedbackFailure.NO_CONNECTION) }
            ui.invoke(Runnable { onSent(id, draft, result) })
        }
    }

    private fun onSent(id: UUID, draft: FeedbackViewState, result: FeedbackSendResult) {
        if (id != reportId) return
        when (result) {
            FeedbackSendResult.Sent -> {
                // The next open starts a new report. The email address stays in the preferences.
                val sent = aloneSent
                newReport()
                view?.renderEffect(FeedbackViewEffect.Sent(thanks(id, draft.email)))
                sent?.invoke()
            }
            is FeedbackSendResult.Failed -> {
                failure = result.failure
                update(state.copy(phase = FeedbackPhase.FAILED, status = failureText(result.failure), statusIsError = true))
            }
        }
    }

    private fun showData() {
        if (!state.showDataEnabled) return
        val draft = state
        val id = reportId
        background.execute {
            val text = FeedbackReport.dataText(report(draft, logFor(id, draft), id))
            ui.invoke(Runnable { view?.renderEffect(FeedbackViewEffect.ShowData(text)) })
        }
    }

    private fun copyReport() {
        copyToClipboard(plainText(state))
        update(state.copy(status = tr("feedback.status.copied", "email" to contactEmail), statusIsError = false))
    }

    private fun writeEmail() {
        val text = plainText(state)
        val body = if (text.length <= MAIL_BODY_LIMIT) text else {
            copyToClipboard(text)
            FeedbackRules.cut(text, MAIL_BODY_LIMIT) + "\n\n[" + tr("feedback.mail.tooLong") + "]"
        }
        val subject = "BananaShot: " + (state.topic?.title ?: "Feedback")
        val opened = openMail(URI("mailto:$contactEmail?subject=${encode(subject)}&body=${encode(body)}"))
        update(
            if (opened) state.copy(status = tr("feedback.status.mailOpened"), statusIsError = false)
            else state.copy(status = tr("feedback.status.mailFailed", "email" to contactEmail), statusIsError = true),
        )
    }

    private fun newReport() {
        val draft = waiting
        waiting = null
        alone = false
        aloneSent = null
        reportId = draft?.reportId ?: newReportId()
        log = null
        failure = null
        update(draft?.state?.copy(phase = FeedbackPhase.EDITING, status = "", statusIsError = false) ?: emptyDraft())
    }

    private fun logFor(id: UUID, draft: FeedbackViewState): String? {
        if (!draft.attachLog) return null
        draft.logText?.let { return it }
        synchronized(this) {
            log?.takeIf { it.reportId == id }?.let { return it.text }
        }
        val text = runCatching { readLog() }.getOrNull()
        synchronized(this) { log = CachedLog(id, text) }
        return text
    }

    private fun report(draft: FeedbackViewState, logText: String?, id: UUID) = FeedbackReport(
        reportId = id,
        topic = draft.topic!!,
        message = draft.message.trim(),
        email = draft.email.trim().ifEmpty { null },
        system = system,
        error = draft.error,
        log = logText,
    )

    private fun plainText(draft: FeedbackViewState): String = buildString {
        appendLine("Topic: ${draft.topic?.title ?: "-"}")
        appendLine("Report ID: $reportId")
        appendLine("App: ${draft.systemSummary}")
        appendLine()
        appendLine(draft.message.trim())
        draft.error?.let {
            appendLine()
            appendLine("Error:")
            appendLine(it)
        }
    }.trimEnd()

    private fun update(next: FeedbackViewState) {
        state = derive(next)
        view?.render(state)
    }

    /** The values that follow from the others. */
    private fun derive(s: FeedbackViewState): FeedbackViewState {
        val email = s.email.trim()
        val emailError = if (email.isEmpty() || FeedbackRules.isValidEmail(email)) null
        else tr("feedback.error.email")
        val messageError = if (s.message.length > FeedbackRules.MAX_MESSAGE)
            tr("feedback.error.tooLong", "length" to s.message.length, "max" to FeedbackRules.MAX_MESSAGE) else null
        val complete = s.topic != null && s.message.isNotBlank() && messageError == null && emailError == null
        val editable = s.phase == FeedbackPhase.EDITING || s.phase == FeedbackPhase.FAILED
        val tryAgain = s.phase == FeedbackPhase.FAILED && failure?.canTryAgain == true && complete
        return s.copy(
            emailError = emailError,
            messageError = messageError,
            inputsEnabled = editable,
            // After a failure, only "Try again" sends, and only when a new try can succeed. An edit enables Send again.
            sendEnabled = s.canSendOnline && s.phase == FeedbackPhase.EDITING && complete,
            showTryAgain = tryAgain,
            showFallbacks = !s.canSendOnline || s.phase == FeedbackPhase.FAILED,
            showDataEnabled = editable && complete,
            status = if (!s.canSendOnline && s.status.isEmpty()) NO_ENDPOINT else s.status,
        )
    }

    private fun thanks(id: UUID, email: String): String = buildString {
        append(tr("feedback.thanks", "id" to id.toString()))
        append(" ")
        if (email.isBlank()) append(tr("feedback.thanks.noEmail"))
        else append(tr("feedback.thanks.email", "email" to email.trim()))
    }

    private companion object {
        /** An email app can refuse a longer `mailto:` link. */
        const val MAIL_BODY_LIMIT = 1500
        val NO_ENDPOINT: String get() = tr("feedback.status.noEndpoint")

        fun failureText(failure: FeedbackFailure): String = when (failure) {
            FeedbackFailure.NO_CONNECTION -> tr("feedback.failure.connection")
            FeedbackFailure.SERVER -> tr("feedback.failure.server")
            FeedbackFailure.DISABLED -> tr("feedback.failure.disabled")
            FeedbackFailure.RATE_LIMITED -> tr("feedback.failure.rateLimited")
            FeedbackFailure.REFUSED -> tr("feedback.failure.refused")
        } + " " + tr("feedback.failure.keepsText")

        fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")
    }
}
