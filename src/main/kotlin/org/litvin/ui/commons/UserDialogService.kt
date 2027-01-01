package org.litvin.ui.commons

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import java.awt.Component
import org.litvin.i18n.tr

/**
 * The messages and confirmations of the app. The new methods have default bodies, so a fake of the tests
 * needs only the first three methods.
 */
interface UserDialogService {
    fun showInfo(parent: Component?, message: String, title: String = tr("dialog.info.title"))
    fun showError(parent: Component?, message: String, title: String = tr("dialog.error.title"))
    fun confirm(parent: Component?, message: String, title: String): Boolean

    /** A message about an action that the app cannot do now. The user did nothing wrong with the data. */
    fun showWarning(parent: Component?, message: String, title: String) = showInfo(parent, message, title)

    /**
     * An error message with the button "Report this problem" (T3 of B-8). After a click on it, the message closes and
     * [onReport] runs. Without [onReport], the message is a normal error.
     */
    fun showReportableError(parent: Component?, message: String, title: String, onReport: (() -> Unit)?) =
        showError(parent, message, title)

    /**
     * An error message with [buttons]. Returns the index of the clicked button. Enter clicks the button at [primary],
     * and Escape gives [cancel].
     */
    fun showErrorChoice(parent: Component?, message: String, title: String, buttons: List<String>, primary: Int, cancel: Int): Int {
        showError(parent, message, title)
        return cancel
    }

    /** A short tip about how to use the app. */
    fun showHint(parent: Component?, message: String, title: String = tr("dialog.hint.title")) = showInfo(parent, message, title)

    /**
     * Asks the user to confirm an action with a button that names the action, for example "Overwrite".
     * For a [destructive] action, the button is red, and the safe button has the focus.
     * With [confirmKeys], Enter and the Delete key do the action (see MessageDialog.confirm).
     */
    fun confirm(
        parent: Component?,
        message: String,
        title: String,
        confirmLabel: String,
        cancelLabel: String = tr("common.cancel"),
        destructive: Boolean = false,
        confirmKeys: Boolean = false,
    ): Boolean = confirm(parent, message, title)
}

class SwingUserDialogService : UserDialogService {
    override fun showInfo(parent: Component?, message: String, title: String) =
        MessageDialog.show(parent, MessageKind.INFO, title, message)

    override fun showError(parent: Component?, message: String, title: String) =
        MessageDialog.show(parent, MessageKind.ERROR, title, message)

    override fun showReportableError(parent: Component?, message: String, title: String, onReport: (() -> Unit)?) {
        if (onReport == null) return showError(parent, message, title)
        val buttons = listOf(MessageButton(tr("dialog.reportProblem")), MessageButton(tr("common.ok"), UiButton.Kind.LIME))
        val clicked = MessageDialog.show(parent, MessageKind.ERROR, title, message, buttons, defaultIndex = 1, cancelIndex = 1)
        if (clicked == 0) onReport()
    }

    override fun showErrorChoice(parent: Component?, message: String, title: String, buttons: List<String>, primary: Int, cancel: Int): Int =
        MessageDialog.show(
            parent, MessageKind.ERROR, title, message,
            buttons.mapIndexed { index, label -> MessageButton(label, if (index == primary) UiButton.Kind.LIME else UiButton.Kind.SECONDARY) },
            defaultIndex = primary, cancelIndex = cancel,
        )

    override fun showWarning(parent: Component?, message: String, title: String) =
        MessageDialog.show(parent, MessageKind.WARNING, title, message)

    override fun showHint(parent: Component?, message: String, title: String) =
        MessageDialog.show(parent, MessageKind.HINT, title, message)

    override fun confirm(parent: Component?, message: String, title: String): Boolean =
        MessageDialog.confirm(parent, title, message, confirmLabel = tr("common.ok"))

    override fun confirm(
        parent: Component?,
        message: String,
        title: String,
        confirmLabel: String,
        cancelLabel: String,
        destructive: Boolean,
        confirmKeys: Boolean,
    ): Boolean = MessageDialog.confirm(
        parent, title, message, confirmLabel, cancelLabel, destructive, glyph = glyphFor(confirmLabel, destructive), confirmKeys = confirmKeys,
    )

    /** A cancel action shows a cancel icon, and an overwrite shows a warning icon. A delete keeps the delete icon. */
    private fun glyphFor(confirmLabel: String, destructive: Boolean): Ikon? = when {
        !destructive -> null
        confirmLabel.startsWith(tr("common.cancel")) -> Material2AL.CANCEL
        confirmLabel == tr("common.overwrite") -> Material2MZ.WARNING
        else -> null
    }
}
