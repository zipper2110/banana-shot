package org.litvin.ui.tabs.points.detect

import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import javax.swing.DefaultListCellRenderer
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.SwingUtilities
import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.autodetect.DetectStage
import org.litvin.i18n.tr
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.UiButton

// A197 (way B): the shared parts of the wizard steps. Option B (the user, 2026-12-16): the cards of the steps are in
// FocusPages; this file has the clip times, the texts of the Result step and the erase question.

/** The sizes of the wizard pages (A147, A151). */
internal object WizardLayout {
    /** The width of a text column with no card (the range step with no video). */
    const val BODY_WIDTH = 640

    const val MAX_PAD_MS = 6_000
    const val PAD_STEP_MS = 500
    const val PAD_BOX_WIDTH = 110

    /** The item of the clip time drop-down for [ms]: the nearest 0.5 s step from 0 to 6 s. */
    fun padItem(ms: Int): Int = ((ms.coerceIn(0, MAX_PAD_MS) + PAD_STEP_MS / 2) / PAD_STEP_MS) * PAD_STEP_MS
}

/** The shared pages of the wizard steps. */
internal object WizardPages {
    fun button(text: String, id: String, kind: UiButton.Kind? = null, tip: String? = null, action: () -> Unit) =
        (if (kind == null) UiButton(text) else UiButton(text, kind = kind)).apply {
            name = id
            toolTipText = tip
            addActionListener { action() }
        }

    /** "4 of 9 steps done" of [run]. A194: [rough] (the release view) counts the Rough stages only. */
    fun doneSteps(run: EarlierRun, rough: Boolean, serve: Boolean = true): String =
        if (rough) {
            // A197 item 32: the serve step only when the runner has it ([serve]); a finished run did all its steps
            val stages = DetectStage.ROUGH.filter { serve || it != DetectStage.SERVE }
            WizardTexts.doneSteps(if (run.finished) stages.size else run.doneStages.count { it in stages }, stages.size)
        } else {
            WizardTexts.doneSteps(run.doneStages.size, DetectStage.LAB.size)
        }

    /** The block of the clip times before and after a rally. */
    fun clips(padBefore: JComboBox<Int>, padAfter: JComboBox<Int>) =
        DialogGroup(WizardTexts.CLIPS, Material2OutlinedAL.ADD, labelWidth = rowLabelWidth(WizardTexts.BEFORE, WizardTexts.AFTER)).apply {
            row(WizardTexts.BEFORE, leftAligned(padBefore))
            row(WizardTexts.AFTER, leftAligned(padAfter))
        }

    /** [box] at its own width, at the left of its row. */
    private fun leftAligned(box: JComponent): JComponent = JPanel(BorderLayout()).apply {
        isOpaque = false
        box.preferredSize = Dimension(WizardLayout.PAD_BOX_WIDTH, box.preferredSize.height)
        add(box, BorderLayout.WEST)
    }

    /** A drop-down of the clip time: 0 to 6 s in steps of 0.5 s (A147 (5)). The items are ms. */
    fun padChoice(id: String, ms: Int): JComboBox<Int> =
        JComboBox((0..WizardLayout.MAX_PAD_MS step WizardLayout.PAD_STEP_MS).toList().toTypedArray()).apply {
            name = id
            DialogKit.styleCombo(this, flat = true)
            renderer = object : DefaultListCellRenderer() {
                override fun getListCellRendererComponent(list: JList<*>?, value: Any?, index: Int, isSelected: Boolean, cellHasFocus: Boolean): Component =
                    super.getListCellRendererComponent(list, (value as? Int)?.let { WizardTexts.seconds(it / 1000.0) } ?: value, index, isSelected, cellHasFocus)
            }
            selectedItem = WizardLayout.padItem(ms)
            maximumRowCount = 13
        }

    /** The line of the format that the video looks like, or null when the run does not know it. */
    fun resultFormatLine(format: org.litvin.autodetect.ResultFormat?): String? = when (format?.seen) {
        org.litvin.autodetect.DetectSettings.FORMAT_SINGLES -> tr("detect.result.format.singles")
        org.litvin.autodetect.DetectSettings.FORMAT_DOUBLES -> tr("detect.result.format.doubles")
        else -> null
    }

    /** The warning text when the video looks like the other format than the one that the user chose, or null. */
    fun resultMismatchText(format: org.litvin.autodetect.ResultFormat?): String? = when {
        format == null || !format.mismatch -> null
        format.chosen == org.litvin.autodetect.DetectSettings.FORMAT_SINGLES && format.seen == org.litvin.autodetect.DetectSettings.FORMAT_DOUBLES ->
            tr("detect.result.mismatch.singles")
        format.chosen == org.litvin.autodetect.DetectSettings.FORMAT_DOUBLES && format.seen == org.litvin.autodetect.DetectSettings.FORMAT_SINGLES ->
            tr("detect.result.mismatch.doubles")
        else -> null
    }

    /** The text of the limits note (the user, 2026-12-14: "Result step warning text (user)"). */
    fun resultLimitsText(): String = tr("detect.result.limits.text")

    /** The erase question of step 0: a red "Erase and start over" button; the safe button has the focus. */
    fun askErase(parent: Component): Boolean {
        var yes = false
        val dialog = eraseDialog(parent) { yes = it == 1 }
        dialog.setLocationRelativeTo(SwingUtilities.getWindowAncestor(parent) ?: parent)
        dialog.isVisible = true
        return yes
    }

    fun eraseDialog(parent: Component?, onClick: (Int) -> Unit): javax.swing.JDialog = org.litvin.ui.commons.MessageDialog.build(
        parent, org.litvin.ui.commons.MessageKind.DANGER, tr("detect.erase.title"), tr("detect.erase.question"),
        listOf(org.litvin.ui.commons.MessageButton(tr("common.cancel")),
            org.litvin.ui.commons.MessageButton(tr("detect.erase.confirm"), UiButton.Kind.DANGER)),
        defaultIndex = 0, onClick = onClick,
    )
}
