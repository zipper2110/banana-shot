package org.litvin.ui.tabs.points.detect

import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Insets
import javax.swing.DefaultListCellRenderer
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.autodetect.DetectProgress
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.i18n.tr
import org.litvin.points.PointV1
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth

// A197 (way B): the pages and parts that the lab wizard (DetectWizard) and the release wizard (RoughWizard) both use.
// They were private parts of DetectWizard; the code is the same, and the state of the wizard comes as parameters.

/** The sizes of the wizard window and of its pages (A147, A151). */
internal object WizardLayout {
    /** The gap over the button row of a step, and under it. */
    const val ACTIONS_TOP = 18
    const val ACTIONS_BOTTOM = 16
    const val BUTTON_GAP = 10
    const val DETAIL_GAP = 8

    /** The column of a page: at least [BODY_WIDTH], [SCREEN_PART_BODY] of the window width, at most [MAX_BODY_WIDTH]. */
    const val BODY_WIDTH = 640
    const val MAX_BODY_WIDTH = 1000
    const val SCREEN_PART_BODY = 0.62
    const val NOTICE_WIDTH = BODY_WIDTH - 48

    /** The part of the screen that the window takes (A147 (3)). */
    const val SCREEN_PART = 0.8
    const val MIN_WIDTH = 960
    const val MIN_HEIGHT = 600

    /**
     * S6 (the user, 2026-12-15): on a small work area (a 1440x900 Mac with the Dock has 1440x780), [SCREEN_PART] gives
     * a window that is too low for the pages. The window is then at least [COMFORT_WIDTH] x [COMFORT_HEIGHT], and it
     * keeps [SCREEN_MARGIN] free in the work area. The user (2026-12-15): the Mac window uses the free height (740 of 780).
     */
    const val COMFORT_WIDTH = 1280
    const val COMFORT_HEIGHT = 740
    const val SCREEN_MARGIN = 40

    /** The bounds of the wizard window in the work area [area] of the screen, in its middle. */
    fun window(area: java.awt.Rectangle): java.awt.Rectangle {
        fun size(free: Int, comfort: Int) = minOf(maxOf((free * SCREEN_PART).toInt(), comfort), free - SCREEN_MARGIN).coerceAtLeast(minOf(free, 1))
        val w = size(area.width, COMFORT_WIDTH)
        val h = size(area.height, COMFORT_HEIGHT)
        return java.awt.Rectangle(area.x + (area.width - w) / 2, area.y + (area.height - h) / 2, w, h)
    }

    /**
     * S6 (the user, 2026-12-15): a page has two columns. The guide column at the left (about 1/3: [GUIDE_MIN] to
     * [GUIDE_MAX]) has the general and helping information. The work column at the right has the controls of the step
     * (at most [WORK_MAX]). A width less than [SPLIT_MIN_WIDTH] gives one column: the guide part over the work part.
     */
    const val GUIDE_MIN = 260
    const val GUIDE_MAX = 420
    const val SPLIT_GAP = 40
    const val WORK_MAX = 820
    const val SPLIT_MIN_WIDTH = 820
    const val STACKED_GAP = 18

    /** The places of the two columns in a page of [width]. In one column ([stacked]), both have the same place. */
    data class SplitBox(val guideX: Int, val guideWidth: Int, val workX: Int, val workWidth: Int, val stacked: Boolean) {
        /** The full width of the page: from the guide column to the end of the work column. */
        val fullWidth get() = if (stacked) workWidth else workX + workWidth - guideX
    }

    fun split(width: Int): SplitBox {
        if (width < SPLIT_MIN_WIDTH) {
            val w = minOf(width, (width * SCREEN_PART_BODY).toInt().coerceIn(BODY_WIDTH, MAX_BODY_WIDTH))
            val x = (width - w) / 2
            return SplitBox(x, w, x, w, stacked = true)
        }
        val guide = ((width - SPLIT_GAP) / 3).coerceIn(GUIDE_MIN, GUIDE_MAX)
        val work = minOf(width - SPLIT_GAP - guide, WORK_MAX)
        val x = (width - guide - SPLIT_GAP - work) / 2
        return SplitBox(x, guide, x + guide + SPLIT_GAP, work, stacked = false)
    }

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

    fun fact(text: String, id: String, color: Color = Palette.FG) =
        WrapText(text, UiKit.font(13.5f), color, 1.4f, WizardLayout.NOTICE_WIDTH / 2).apply { name = id }

    /** The facts and the review card of the earlier-run step have one label width, so that their values align. */
    private fun earlierLabelWidth() = rowLabelWidth(WizardTexts.EARLIER_STATE, WizardTexts.EARLIER_ERROR, WizardTexts.EARLIER_DONE, WizardTexts.EARLIER_AGAIN, WizardTexts.EARLIER_DETECTED, WizardTexts.EARLIER_ADDED, WizardTexts.EARLIER_TIME, WizardTexts.REVIEW_POINTS, WizardTexts.REVIEW_STATE)

    /** "4 of 9 steps done" of [run]. A194: [rough] (the release view) counts the Rough stages only. */
    fun doneSteps(run: EarlierRun, rough: Boolean, serve: Boolean = true): String =
        if (rough) {
            // A197 item 32: the serve step only when the runner has it ([serve]); a finished run did all its steps
            val stages = DetectStage.ROUGH.filter { serve || it != DetectStage.SERVE }
            WizardTexts.doneSteps(if (run.finished) stages.size else run.doneStages.count { it in stages }, stages.size)
        } else {
            WizardTexts.doneSteps(run.doneStages.size, DetectStage.LAB.size)
        }

    /**
     * Step 0: the facts of the earlier run [run]. [done] is the text of the done steps ([doneSteps]), [review] the review
     * card ([reviewGroup]) of a finished run, and [checking] is true while the plan of the run is read.
     */
    fun earlier(run: EarlierRun, done: String, review: JComponent?, checking: Boolean): JComponent {
        val stage = run.openStage?.let(DetectTexts::stage)
        val state = when {
            run.finished && run.partial -> WizardTexts.STATE_PARTIAL
            run.finished -> WizardTexts.STATE_FINISHED
            run.failed -> WizardTexts.stateFailed(stage)
            stage == null && run.nextStage != null -> WizardTexts.stoppedBefore(DetectTexts.stage(run.nextStage))
            else -> WizardTexts.stateStopped(stage)
        }
        val facts = DialogGroup(WizardTexts.ROW_EARLIER, Material2AL.HISTORY, labelWidth = earlierLabelWidth()).apply {
            row(WizardTexts.EARLIER_STATE, fact(state, "detect-earlier-state", if (run.failed) Palette.RED_TEXT else Palette.FG))
            run.error?.let { row(WizardTexts.EARLIER_ERROR, fact(it, "detect-earlier-error", Palette.RED_TEXT)) }
            row(WizardTexts.EARLIER_DONE, fact(done, "detect-earlier-done"))
            if (run.runAgain.isNotEmpty()) {
                row(WizardTexts.EARLIER_AGAIN, fact(WizardTexts.runsAgain(run.runAgain), "detect-earlier-again", Palette.YELLOW_TEXT))
            }
            run.rallies?.let { row(WizardTexts.EARLIER_DETECTED, fact(WizardTexts.rallies(it), "detect-earlier-rallies")) }
            if (run.finished) {
                row(WizardTexts.EARLIER_ADDED, fact(if (run.imported) WizardTexts.YES else WizardTexts.NOT_YET, "detect-earlier-added"))
            }
            run.runSeconds?.let { row(WizardTexts.EARLIER_TIME, fact(DetectTexts.duration(it), "detect-earlier-time")) }
        }
        val title = if (run.finished) WizardTexts.EARLIER_TITLE_FINISHED else WizardTexts.EARLIER_TITLE
        val guide = Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
            add(WrapText(title, UiKit.font(20f, UiKit.Weight.BOLD), Palette.FG_STRONG, 1.3f, WizardLayout.NOTICE_WIDTH)
                .apply { name = "detect-earlier-title" })
            if (checking) add(JLabel(WizardTexts.EARLIER_CHECKING).apply {
                name = "detect-earlier-checking"
                font = UiKit.font(12.5f)
                foreground = Palette.FG_3
            })
        }
        val work = Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
            review?.let { add(it) }
            add(facts)
        }
        return Split(guide, work).apply { name = "detect-earlier" }
    }

    /**
     * A155: the review of the points of a finished run, or null when the project has no automatic points (the result
     * is not added). The counts are the counts of the review button of the Points tab: the automatic clips [auto], and
     * the reviewed ones. [onOpen] opens the review window.
     */
    fun reviewGroup(auto: List<PointV1>, onOpen: () -> Unit): JComponent? {
        if (auto.isEmpty()) return null
        val reviewed = auto.count { it.auto?.checked == true }
        val done = reviewed == auto.size
        val label = when {
            done -> WizardTexts.BACK_TO_REVIEW
            reviewed == 0 -> WizardTexts.START_REVIEW
            else -> WizardTexts.CONTINUE_REVIEW
        }
        val open = button(label, "detect-earlier-review-open", if (done) UiButton.Kind.SECONDARY else UiButton.Kind.LIME_OUTLINE, action = onOpen)
        return DialogGroup(WizardTexts.REVIEW_GROUP, Material2AL.FACT_CHECK, "detect-earlier-review", earlierLabelWidth()).apply {
            row(WizardTexts.REVIEW_POINTS, fact(WizardTexts.reviewCounts(auto.size, reviewed), "detect-earlier-review-counts"))
            row(WizardTexts.REVIEW_STATE, Stack(pad = Insets(2, 0, 2, 0), gap = 10).apply {
                val text = if (done) WizardTexts.REVIEW_DONE else WizardTexts.REVIEW_ASK
                add(fact(text, "detect-earlier-review-text", if (done) Palette.FG else Palette.YELLOW_TEXT))
                add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                    isOpaque = false
                    add(open)
                })
            })
        }
    }

    /**
     * Step 1: the notice and the computer check [computerCheck]. The preview note ends the notice (the user, 2026-12-15:
     * it replaces the popup at the first use). Its "Send feedback" runs [onFeedback] with the start of the feedback text.
     */
    fun notice(computerCheck: JComponent?, onFeedback: (message: String) -> Unit = {}): JComponent = Split(Stack(pad = Insets(18, 0, 8, 0), gap = 14).apply {
        name = "detect-notice-guide"
        // The user (2026-12-15): the preview note joined this column, so the big icon above the title went (the page
        // must fit 1280x700 at 125 % with no scroll).
        add(WrapText(WizardTexts.NOTICE_TITLE, UiKit.font(22f, UiKit.Weight.BOLD), Palette.FG_STRONG, 1.3f, WizardLayout.NOTICE_WIDTH)
            .apply { name = "detect-notice-title" })
        add(noticeLine(Material2AL.APPS, WizardTexts.NOTICE_APPS, "detect-notice-apps"))
        // A197 item 27: the detection works best for singles (E467: doubles miss more short points, same false points)
        add(noticeLine(Material2AL.INFO, WizardTexts.NOTICE_DOUBLES, "detect-notice-doubles"))
        add(previewNote(onFeedback))
    }, Stack(pad = Insets(18, 0, 8, 0), gap = 18).apply {
        // The user (2026-12-14): a card that says that the detection runs on this computer
        add(localCard())
        // The computer check shows its own note when the computer is below the minimum (A148). The user (2026-12-11):
        // no time and no mode on this step; the run time is only on the settings step.
        computerCheck?.let { add(it) }
    }).apply { name = "detect-notice" }

    /**
     * The card of step 1 that says that the detection runs on this computer: the look of the computer check card
     * ([ComputerCheckPanel.ClassCard]: [Palette.CARD], [Palette.LINE], corner 10). The only detection engine
     * ([org.litvin.autodetect.rough.OnnxRoughRunner]) reads the video with the local ffmpeg and runs the local models.
     */
    private fun localCard(): JComponent = object : JPanel(BorderLayout(14, 0)) {
        override fun paintComponent(g: java.awt.Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                UiKit.paintBox(g2, 0, 0, width - 1, height - 1, 10, Palette.CARD, Palette.LINE)
            } finally {
                g2.dispose()
            }
        }
    }.apply {
        name = "detect-notice-local"
        isOpaque = false
        border = javax.swing.BorderFactory.createEmptyBorder(14, 16, 14, 16)
        val textWidth = WizardLayout.NOTICE_WIDTH - 32 - 40
        add(
            JLabel(UiKit.icon(org.kordamp.ikonli.material2.Material2OutlinedAL.LAPTOP, 26, Palette.FG_2)).apply { verticalAlignment = SwingConstants.TOP },
            BorderLayout.WEST,
        )
        add(JPanel(BorderLayout(0, 4)).apply {
            isOpaque = false
            add(WrapText(WizardTexts.NOTICE_LOCAL_TITLE, UiKit.font(16f, UiKit.Weight.BOLD), Palette.FG_STRONG, 1.3f, textWidth)
                .apply { name = "detect-notice-local-title" }, BorderLayout.NORTH)
            add(WrapText(WizardTexts.NOTICE_LOCAL_TEXT, UiKit.font(15f), Palette.FG, 1.45f, textWidth)
                .apply { name = "detect-notice-local-text" }, BorderLayout.CENTER)
        }, BorderLayout.CENTER)
    }

    /** The preview note of step 1: the feature is new and can make errors, and a "Send feedback" button. */
    private fun previewNote(onFeedback: (message: String) -> Unit): JComponent = Stack(gap = 8).apply {
        name = "detect-notice-preview-block"
        add(noticeLine(Material2MZ.SCIENCE, WizardTexts.NOTICE_PREVIEW, "detect-notice-preview", size = 14f))
        val feedback = UiButton(WizardTexts.SEND_FEEDBACK, Material2AL.FEEDBACK, UiButton.Kind.QUIET).apply {
            name = "detect-notice-feedback"
            addActionListener { onFeedback(WizardTexts.FEEDBACK_START + " ") }
        }
        // The button is under the text, after the icon column of the line (icon 26 px and gap 14 px).
        add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            isOpaque = false
            border = javax.swing.BorderFactory.createEmptyBorder(0, 40, 0, 0)
            add(feedback)
        })
    }

    private fun noticeLine(icon: Ikon, text: String, id: String, color: Color = Palette.FG, size: Float = 16f) =
        JPanel(BorderLayout(14, 0)).apply {
            isOpaque = false
            add(JLabel(UiKit.icon(icon, 26, Palette.FG_2)).apply { verticalAlignment = SwingConstants.TOP }, BorderLayout.WEST)
            add(WrapText(text, UiKit.font(size), color, 1.45f, WizardLayout.NOTICE_WIDTH - 40).apply { name = id }, BorderLayout.CENTER)
        }

    /** The block of the clip times before and after a rally. */
    fun clips(padBefore: JComboBox<Int>, padAfter: JComboBox<Int>) =
        DialogGroup(WizardTexts.CLIPS, Material2AL.ADD, labelWidth = rowLabelWidth(WizardTexts.BEFORE, WizardTexts.AFTER)).apply {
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
            DialogKit.styleCombo(this)
            renderer = object : DefaultListCellRenderer() {
                override fun getListCellRendererComponent(list: JList<*>?, value: Any?, index: Int, isSelected: Boolean, cellHasFocus: Boolean): Component =
                    super.getListCellRendererComponent(list, (value as? Int)?.let { WizardTexts.seconds(it / 1000.0) } ?: value, index, isSelected, cellHasFocus)
            }
            selectedItem = WizardLayout.padItem(ms)
            maximumRowCount = 13
        }

    /**
     * The end step of a failed or [stopped] run: the facts of the run [run] (its work files), and the error of [state].
     * [rough] (the release view) counts the Rough stages only.
     */
    fun failed(
        run: EarlierRun?,
        stopped: Boolean,
        state: DetectState.Failed?,
        rough: Boolean,
        serve: Boolean = true,
        note: String = WizardTexts.SAVED_NOTE,
        /** The error of a failed import (S5): it takes the place of the error of the run. */
        errorText: String? = null,
    ): JComponent {
        val stage = run?.openStage?.takeIf { errorText == null }?.let(DetectTexts::stage)
        val error = errorText ?: state?.message?.let(DetectTexts::error) ?: run?.error
        val facts = DialogGroup(
            WizardTexts.WHAT_HAPPENED,
            Material2AL.ERROR_OUTLINE,
            labelWidth = rowLabelWidth(WizardTexts.STOPPED_STEP, WizardTexts.FAILED_STEP, WizardTexts.EARLIER_ERROR, WizardTexts.EARLIER_DONE, WizardTexts.LOG_FILE),
        ).apply {
            stage?.let { row(if (stopped) WizardTexts.STOPPED_STEP else WizardTexts.FAILED_STEP, fact(it, "detect-failed-stage")) }
            if (!stopped && error != null) row(WizardTexts.EARLIER_ERROR, fact(error, "detect-failed-error", Palette.RED_TEXT))
            run?.let { row(WizardTexts.EARLIER_DONE, fact(doneSteps(it, rough, serve), "detect-failed-done")) }
            run?.runSeconds?.let { row(WizardTexts.EARLIER_TIME, fact(DetectTexts.duration(it), "detect-failed-time")) }
            state?.logFile?.let { row(WizardTexts.LOG_FILE, fact(it.absolutePath, "detect-failed-log", Palette.FG_2)) }
        }
        val guide = Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
            add(JLabel(UiKit.icon(Material2AL.ERROR_OUTLINE, 48, Palette.RED)).apply { horizontalAlignment = SwingConstants.LEFT })
            add(WrapText(if (stopped) WizardTexts.STOPPED_TITLE else WizardTexts.FAILED_TITLE, UiKit.font(20f, UiKit.Weight.BOLD),
                Palette.FG_STRONG, 1.3f, WizardLayout.NOTICE_WIDTH).apply { name = "detect-failed-title" })
            add(WrapText(note, UiKit.font(13.5f), Palette.FG_2, 1.45f, WizardLayout.NOTICE_WIDTH).apply { name = "detect-failed-note" })
        }
        return Split(guide, Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply { add(facts) }).apply { name = "detect-failed" }
    }

    /**
     * A197 item 13 (the user, 2026-12-13): the Result step of the release wizard, after the import of [count] points. It
     * says what the review window is for and how to use it. The review opens only with Next.
     */
    /**
     * The Result step: [count] points. [format]: the match format of the run (the user, 2026-12-14): a line with the
     * format that the video looks like, and a warning when it is not the format that the user chose. Nothing when the
     * run does not know it.
     */
    fun result(count: Int, format: org.litvin.autodetect.ResultFormat? = null): JComponent = Split(Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
        name = "detect-result-guide"
        add(JLabel(UiKit.icon(Material2AL.CHECK_CIRCLE, 48, Palette.LIME)).apply {
            name = "detect-result-icon"
            horizontalAlignment = SwingConstants.LEFT
        })
        add(WrapText(tr("detect.result.title", "count" to count), UiKit.font(20f, UiKit.Weight.BOLD), Palette.FG_STRONG, 1.3f,
            WizardLayout.NOTICE_WIDTH).apply { name = "detect-result-title" })
        add(WrapText(tr("detect.result.text"), UiKit.font(15f), Palette.FG, 1.45f, WizardLayout.NOTICE_WIDTH)
            .apply { name = "detect-result-text" })
        resultFormatLine(format)?.let { line ->
            add(WrapText(line, UiKit.font(15f, UiKit.Weight.SEMIBOLD), Palette.FG, 1.45f, WizardLayout.NOTICE_WIDTH).apply { name = "detect-result-format" })
        }
        resultMismatchText(format)?.let { text ->
            add(Callout(Material2AL.ERROR_OUTLINE, tr("detect.result.mismatch.title"), text).apply { name = "detect-result-mismatch" })
        }
    }, Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
        listOf("detect.result.step1", "detect.result.step2", "detect.result.step3").forEachIndexed { i, key ->
            add(resultStep(i + 1, tr(key), "detect-result-step${i + 1}"))
        }
        // A197 item 16 (the user, 2026-12-13): the detection can miss points and add false points; how to fix both
        add(Callout(Material2AL.INFO, tr("detect.result.limits.title"), resultLimitsText()).apply { name = "detect-result-limits" })
        add(WrapText(tr("detect.result.next"), UiKit.font(13.5f), Palette.FG_2, 1.45f, WizardLayout.NOTICE_WIDTH)
            .apply { name = "detect-result-hint" })
    }).apply { name = "detect-result" }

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

    /** A numbered line of the Result step: the number in a circle, and the text. */
    private fun resultStep(number: Int, text: String, id: String) = JPanel(BorderLayout(14, 0)).apply {
        isOpaque = false
        add(object : JComponent() {
            init {
                preferredSize = Dimension(26, 26)
            }

            override fun paintComponent(g: java.awt.Graphics) {
                val g2 = g.create() as java.awt.Graphics2D
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g2.color = Palette.LINE_6
                g2.drawOval(1, 1, 23, 23)
                g2.font = UiKit.font(13f, UiKit.Weight.SEMIBOLD)
                g2.color = Palette.FG
                val s = number.toString()
                val m = g2.fontMetrics
                g2.drawString(s, 13 - m.stringWidth(s) / 2, 13 + (m.ascent - m.descent) / 2)
                g2.dispose()
            }
        }.let { circle -> JPanel(BorderLayout()).apply { isOpaque = false; add(circle, BorderLayout.NORTH) } }, BorderLayout.WEST)
        add(WrapText(text, UiKit.font(15f), Palette.FG, 1.45f, WizardLayout.NOTICE_WIDTH - 40).apply { name = id }, BorderLayout.CENTER)
    }

    /** The end page of an import that added no point (A147 (12)). */
    fun noPoints(plan: ImportPlan): JComponent = Stack(pad = Insets(18, 0, 8, 0), gap = 16).apply {
        name = "detect-no-points"
        add(Callout(Material2AL.INFO, WizardTexts.NO_POINTS_TITLE, WizardTexts.noPointsWhy(plan)))
    }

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

/** The progress step: the state line, the bar of the stage and the total bar, and the load note. */
internal class ProgressView {
    private val stepText = progressLabel("detect-step")
    private val stepPercent = progressLabel("detect-step-percent")
    private val stepBar = ProgressLine("detect-step-bar")
    private val totalText = progressLabel("detect-total")
    private val totalPercent = progressLabel("detect-total-percent")
    private val totalBar = ProgressLine("detect-total-bar")
    private val runState = JLabel(" ").apply {
        name = "detect-run-state"
        font = UiKit.font(13f)
        foreground = Palette.FG
    }

    /**
     * The page of the step. [liveLoad] is the live load strip (A148), or null. [tips] (the filming tips) are in the guide
     * column, so that the user can read them while the run works (the user, 2026-12-15).
     */
    fun page(liveLoad: JComponent?, tips: JComponent? = null): JComponent {
        fun line(left: JComponent, right: JComponent) = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            add(left, BorderLayout.CENTER)
            add(right, BorderLayout.EAST)
        }
        // The filming tips are the guide column; the load note is under the bars, next to the load of the computer.
        val guide = Stack(pad = Insets(6, 0, 6, 0), gap = 8).apply { tips?.let { add(it) } }
        return Split(guide, Stack(pad = Insets(6, 0, 6, 0), gap = 8).apply {
            add(runState)
            add(line(stepText, stepPercent))
            add(stepBar)
            add(JPanel().apply { isOpaque = false; preferredSize = Dimension(1, 4) })
            add(line(totalText, totalPercent))
            add(totalBar, gapAfter = 18)
            add(Callout(Material2MZ.SPEED, DetectTexts.RUN_LOAD, WizardTexts.NOTICE_CLOSE).apply { name = "detect-load-note" }, gapAfter = 10)
            liveLoad?.let { add(it) }
        }).apply { name = "detect-run" }
    }

    /** The bars of the run [state] of the project. */
    fun showRun(state: DetectState.Running) {
        val progress = DetectProgress.of(state)
        runState.isVisible = false
        // A197 item 29: a video of several files says which file the run reads ("file 2 of 3")
        val file = state.fileNumber?.takeIf { (state.fileCount ?: 0) > 1 }
            ?.let { tr("detect.wiz.filePart", "n" to it, "count" to state.fileCount!!) }
        stepText.text = listOfNotNull(DetectTexts.step(state, progress), file).joinToString(" · ")
        stepPercent.text = DetectTexts.percent(progress.stepPart)
        stepBar.part = progress.stepPart
        totalText.text = WizardTexts.TOTAL
        // The user (2026-12-10): the run time is in the Total line, before the time estimate, in the normal color.
        val runTime = tr("detect.wizard.runTime", "time" to DetectTexts.duration((System.currentTimeMillis() - state.startedAtMs) / 1000))
        totalPercent.text = listOf(DetectTexts.percent(progress.totalPart), runTime, DetectTexts.left(progress.leftSeconds))
            .filter { it.isNotBlank() }.joinToString(" · ")
        totalBar.part = progress.totalPart
    }

    /** The state line [text] when no run of the project is active. */
    fun showState(text: String) {
        runState.isVisible = true
        runState.text = text
    }
}

/**
 * A page with one part: it takes the full width of the two columns of [Split] ([WizardLayout.split]), so that its edges
 * are the edges of the other pages. One column: [WizardLayout.BODY_WIDTH] at least, [WizardLayout.SCREEN_PART_BODY] of
 * the window width, and [WizardLayout.MAX_BODY_WIDTH] at most (A147 (3)).
 */
internal class Column(private val child: JComponent) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(child)
    }

    override fun getPreferredSize() = Dimension(WizardLayout.BODY_WIDTH, heightAtWidth(child, WizardLayout.BODY_WIDTH))

    override fun heightForWidth(width: Int): Int = heightAtWidth(child, WizardLayout.split(width).fullWidth)

    override fun doLayout() {
        val box = WizardLayout.split(width)
        child.setBounds(box.guideX, 0, box.fullWidth, height)
    }
}

/**
 * S6 (the user, 2026-12-15): a page in two columns ([WizardLayout.split]). [guide] is at the left: the general and
 * helping information of the step. [work] is at the right: the controls, the bars and the facts of the step. In a
 * narrow window, [guide] is over [work] in one column.
 */
internal class Split(private val guide: JComponent, private val work: JComponent) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(guide)
        add(work)
    }

    override fun getPreferredSize() = Dimension(WizardLayout.BODY_WIDTH, heightForWidth(WizardLayout.BODY_WIDTH))

    override fun heightForWidth(width: Int): Int {
        val box = WizardLayout.split(width)
        val g = heightAtWidth(guide, box.guideWidth)
        val w = heightAtWidth(work, box.workWidth)
        return if (box.stacked) g + WizardLayout.STACKED_GAP + w else maxOf(g, w)
    }

    override fun doLayout() {
        val box = WizardLayout.split(width)
        val g = heightAtWidth(guide, box.guideWidth)
        guide.setBounds(box.guideX, 0, box.guideWidth, g)
        val workY = if (box.stacked) g + WizardLayout.STACKED_GAP else 0
        work.setBounds(box.workX, workY, box.workWidth, heightAtWidth(work, box.workWidth))
    }
}

/**
 * The buttons of a step under the work column of [Split] ([WizardLayout.split]), or under the full width of a page
 * with one part ([full]).
 */
internal class WorkColumn(private val child: JComponent, private val full: Boolean = false) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        add(child)
    }

    private fun place(width: Int): Pair<Int, Int> {
        val box = WizardLayout.split(width)
        return if (full) box.guideX to box.fullWidth else box.workX to box.workWidth
    }

    override fun getPreferredSize() = Dimension(WizardLayout.BODY_WIDTH, heightAtWidth(child, WizardLayout.BODY_WIDTH))

    override fun heightForWidth(width: Int): Int = heightAtWidth(child, place(width).second)

    override fun doLayout() {
        val (x, w) = place(width)
        child.setBounds(x, 0, w, height)
    }
}

/**
 * The page and, right under it, the buttons of the step (A151). A page that is taller than the window scrolls, and
 * the buttons then stay at the bottom edge of the window, in view. Under a short page the rest of the window is
 * empty.
 */
internal class PageAndActions(private val scroll: JScrollPane, private val actions: JComponent) : JPanel(null) {
    init {
        isOpaque = false
        add(scroll)
        add(actions)
    }

    override fun getPreferredSize(): Dimension {
        val page = scroll.preferredSize
        val buttons = actions.preferredSize
        return Dimension(maxOf(page.width, buttons.width), page.height + buttons.height)
    }

    override fun doLayout() {
        val buttons = heightAtWidth(actions, width).coerceAtMost(height)
        // S6: a FillPage takes the free height above the buttons, less the padding around it
        FillPage.find(scroll.viewport.view)?.let { fill ->
            val around = (scroll.viewport.view?.let { heightAtWidth(it, width) } ?: 0) - fill.preferredSize.height
            fill.offered = height - buttons - around
            scroll.viewport.invalidate()
        }
        val page = scroll.viewport.view?.let { heightAtWidth(it, width) } ?: 0
        val pageHeight = minOf(page, height - buttons).coerceAtLeast(0)
        scroll.setBounds(0, 0, width, pageHeight)
        actions.setBounds(0, pageHeight, width, buttons)
    }
}
