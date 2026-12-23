package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.autodetect.DetectSettings
import org.litvin.i18n.tr
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.TextRun
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.event.KeyEvent
import javax.accessibility.AccessibleContext
import javax.accessibility.AccessibleState
import javax.accessibility.AccessibleStateSet
import javax.swing.AbstractAction
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.KeyStroke
import kotlin.math.ceil

/**
 * The "More options" block of step 3 (the user, 2026-12-22, option C of design/detect-settings-options): the clip times
 * are in a block that is closed by default. Closed, the head has the title, and each setting on its own row as
 * "name: value" ([OptionsHead]). Open, the head has only the title, and the clip time fields and the clip diagram are under it.
 *
 * The user (2026-12-22): the open block shows the recommended value of each setting ([RecommendedLabel]): the value of a
 * new user ([DetectSettings.NEW_USER_PAD_BEFORE_MS], [DetectSettings.NEW_USER_PAD_AFTER_MS]), at the right of each field.
 *
 * B-83 (the user, 2026-12-22): [deep] is the switch "Look for missed points" ([SwitchRow]), under the clip times; null:
 * the runner has no deep search, so the block has no such switch.
 *
 * B-85 (the user, 2026-12-22): [gpu] is the switch "Use the GPU", and the last line says where the run goes ("Runs on:
 * NVIDIA GeForce RTX 3060"). [gpuView] decides both ([GpuView]): before the answer of the runner there is neither; with
 * no usable GPU there is no GPU row, and "Runs on" names the processor and the reason.
 *
 * Component IDs: detect-options, detect-options-head, detect-pad-before, detect-pad-after, detect-pad-before-recommended,
 * detect-pad-after-recommended, detect-clip-diagram, detect-deep-search (the switch), detect-deep-search-row,
 * detect-deep-search-recommended, detect-gpu (the switch), detect-gpu-row, detect-gpu-recommended, detect-runs-on.
 */
internal class OptionsGroup(
    private val before: JComboBox<Int>,
    private val after: JComboBox<Int>,
    private val deep: javax.swing.AbstractButton? = null,
    private val gpu: javax.swing.AbstractButton? = null,
) : JPanel(null), HeightForWidth, FitTallest {
    /** True when the block shows its settings. A new wizard shows it closed. */
    var open = false
        set(value) {
            if (field == value) return
            field = value
            head.open = value
            showBody()
        }

    /** B-85: what the block tells about the GPU. A change shows or hides the GPU row and the "Runs on" line. */
    var gpuView: GpuView = GpuView.Unknown
        set(value) {
            if (field == value) return
            field = value
            showItems()
            showRunsOn()
            showBody()
        }

    val head = OptionsHead { open = !open }
    private val beforeLabel = label(WizardTexts.BEFORE)
    private val afterLabel = label(WizardTexts.AFTER)
    private val beforeRecommended = RecommendedLabel("detect-pad-before-recommended")
    private val afterRecommended = RecommendedLabel("detect-pad-after-recommended")
    private val diagram = ClipDiagram { (before.selectedItem as? Int ?: 0) to (after.selectedItem as? Int ?: 0) }
    private val deepRow = deep?.let {
        SwitchRow(WizardTexts.DEEP_SEARCH, WizardTexts.DEEP_SEARCH_HELP, it, DetectSettings.NEW_USER_DEEP_SEARCH, "detect-deep-search")
    }
    private val gpuRow = gpu?.let {
        SwitchRow(WizardTexts.USE_GPU, WizardTexts.USE_GPU_HELP, it, DetectSettings.NEW_USER_DETECT_GPU, "detect-gpu")
    }
    private val runsOn = RunsOnLine()
    private val body: List<JComponent> =
        listOf(beforeLabel, afterLabel, before, after, beforeRecommended, afterRecommended, diagram) + listOfNotNull(deepRow, gpuRow) + runsOn

    /** True when the GPU row shows: a GPU is there, or the setting turned it off. */
    private val gpuShown get() = gpuRow != null && (gpuView is GpuView.Gpu || gpuView == GpuView.Setting)

    /** The switch rows that show now. */
    private val switchRows: List<SwitchRow> get() = listOfNotNull(deepRow, gpuRow?.takeIf { gpuShown })

    private val runsOnShown get() = gpu != null && gpuView != GpuView.Unknown

    init {
        name = "detect-options"
        isOpaque = false
        add(head)
        body.forEach { add(it); it.isVisible = false }
        before.getAccessibleContext().accessibleName = WizardTexts.BEFORE
        after.getAccessibleContext().accessibleName = WizardTexts.AFTER
        listOf(before, after).forEach {
            it.addActionListener {
                diagram.repaint()
                showItems()
                showRecommended()
            }
        }
        deep?.addActionListener { showItems() }
        gpu?.addActionListener {
            showItems()
            showRunsOn()
        }
        showItems()
        showRecommended()
        showRunsOn()
    }

    private fun showBody() {
        body.forEach { it.isVisible = open }
        gpuRow?.isVisible = open && gpuShown
        runsOn.isVisible = open && runsOnShown
        revalidate()
        repaint()
    }

    /** B-85: the "Runs on" line: the GPU, the processor when the switch is off, or the processor and the reason. */
    private fun showRunsOn() {
        val view = gpuView
        runsOn.topLine = !gpuShown
        runsOn.show(when {
            view is GpuView.Gpu && gpu?.isSelected == true -> WizardTexts.runsOn(view.name)
            view is GpuView.Gpu || view == GpuView.Setting ->
                WizardTexts.runsOn(if (gpu?.isSelected == true) WizardTexts.RUNS_ON_CPU else WizardTexts.RUNS_ON_GPU_OFF)
            else -> WizardTexts.runsOnNoGpu(WizardTexts.RUNS_ON_CPU)
        })
    }

    /** The recommended clip times, and their texts as the descriptions of the fields for a screen reader. */
    private fun showRecommended() {
        for ((box, label, ms) in listOf(
            Triple(before, beforeRecommended, DetectSettings.NEW_USER_PAD_BEFORE_MS),
            Triple(after, afterRecommended, DetectSettings.NEW_USER_PAD_AFTER_MS),
        )) {
            label.showValue(WizardTexts.seconds(ms / 1000.0), changed = (box.selectedItem as? Int ?: 0) != ms)
            box.getAccessibleContext().accessibleDescription = label.text
        }
    }

    /**
     * The rows of the closed head. The user (2026-12-22): one entry for both clip times, "Add time before and after the
     * rally: 0.5 s / 0 s"; the open block has "Add time before the rally" and "Add time after the rally".
     */
    private fun showItems() {
        head.items = listOfNotNull(
            WizardTexts.BEFORE_AND_AFTER to WizardTexts.beforeAndAfter(before.selectedItem as? Int ?: 0, after.selectedItem as? Int ?: 0),
            deep?.let { WizardTexts.DEEP_SEARCH to WizardTexts.onOff(it.isSelected) },
            gpu?.takeIf { gpuShown }?.let { WizardTexts.USE_GPU to WizardTexts.onOff(it.isSelected) },
        )
    }

    private fun label(text: String) = WrapText(text, UiKit.font(12.5f), Palette.FG_2, 1.45f, LABEL_WIDTH)

    /** The height of a row of the fields: the field, or the wrapped label when it is higher. */
    private fun rowHeight(label: WrapText) = maxOf(FIELD_HEIGHT, label.heightForWidth(LABEL_WIDTH))

    private val recommendedWidth get() = maxOf(beforeRecommended.preferredSize.width, afterRecommended.preferredSize.width)
    private val fieldsWidth get() = LABEL_WIDTH + COLUMN_GAP + FIELD_WIDTH + COLUMN_GAP + recommendedWidth
    private val fieldsHeight get() = rowHeight(beforeLabel) + ROW_GAP + rowHeight(afterLabel)

    /** True when the diagram goes at the right of the fields. */
    private fun diagramAtRight(width: Int) = width - BODY_X - PAD_X - fieldsWidth - GRID_GAP >= MIN_DIAGRAM

    private fun clipsHeight(width: Int) =
        if (diagramAtRight(width)) maxOf(fieldsHeight, ClipDiagram.HEIGHT) else fieldsHeight + GRID_GAP / 2 + ClipDiagram.HEIGHT

    private val rowWidth: (Int) -> Int = { width -> width - BODY_X - PAD_X }

    private fun bodyHeight(width: Int) = clipsHeight(width) + switchRows.sumOf { SWITCH_GAP + it.heightForWidth(rowWidth(width)) } +
        (if (runsOnShown) SWITCH_GAP + runsOn.heightForWidth(rowWidth(width)) else 0)

    /**
     * True while the card picks its density: the block then gives its open height with each row that it can show. The
     * GPU row and the "Runs on" line count as soon as the block has the switch "Use the GPU", also before the answer of
     * the runner, so that the answer does not change the density.
     */
    override var fitting = false

    /** The open height with all rows that the block can show. */
    private fun tallestHeight(width: Int): Int {
        // "Runs on" under the GPU row: the GPU name, or the processor and the reason (the text before the answer)
        val runsOnHeight = maxOf(runsOn.heightUnderRow(WizardTexts.runsOnNoGpu(WizardTexts.RUNS_ON_CPU), rowWidth(width)),
            runsOn.heightUnderRow(runsOn.shownLine, rowWidth(width)))
        val rows = listOfNotNull(deepRow, gpuRow).sumOf { SWITCH_GAP + it.heightForWidth(rowWidth(width)) } +
            (if (gpu != null) SWITCH_GAP + runsOnHeight else 0)
        return BORDER + head.openHeight() + clipsHeight(width) + rows + BODY_BOTTOM
    }

    override fun heightForWidth(width: Int): Int {
        val headHeight = BORDER + head.heightForWidth(width - 2 * BORDER)
        val now = if (open) headHeight + bodyHeight(width) + BODY_BOTTOM else headHeight + BORDER
        return if (fitting) maxOf(now, tallestHeight(width)) else now
    }

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 64, heightForWidth(FocusLayout.CARD_MAX - 64))

    override fun doLayout() {
        val headHeight = head.heightForWidth(width - 2 * BORDER)
        head.setBounds(BORDER, BORDER, width - 2 * BORDER, headHeight)
        if (!open) return
        val top = BORDER + headHeight
        val right = diagramAtRight(width)
        val bodyH = if (right) maxOf(fieldsHeight, ClipDiagram.HEIGHT) else fieldsHeight
        var y = top + (bodyH - fieldsHeight) / 2
        for ((label, box, recommended) in listOf(Triple(beforeLabel, before, beforeRecommended), Triple(afterLabel, after, afterRecommended))) {
            val h = rowHeight(label)
            val lh = label.heightForWidth(LABEL_WIDTH)
            label.setBounds(BODY_X, y + (h - lh) / 2, LABEL_WIDTH, lh)
            val fieldX = BODY_X + LABEL_WIDTH + COLUMN_GAP
            box.setBounds(fieldX, y + (h - FIELD_HEIGHT) / 2, FIELD_WIDTH, FIELD_HEIGHT)
            val rh = recommended.preferredSize.height
            recommended.setBounds(fieldX + FIELD_WIDTH + COLUMN_GAP, y + (h - rh) / 2, recommendedWidth, rh)
            y += h + ROW_GAP
        }
        if (right) {
            val x = BODY_X + fieldsWidth + GRID_GAP
            diagram.setBounds(x, top + (bodyH - ClipDiagram.HEIGHT) / 2, width - PAD_X - x, ClipDiagram.HEIGHT)
        } else {
            diagram.setBounds(BODY_X, top + fieldsHeight + GRID_GAP / 2, width - BODY_X - PAD_X, ClipDiagram.HEIGHT)
        }
        var rowY = top + clipsHeight(width)
        for (row in switchRows) {
            rowY += SWITCH_GAP
            val h = row.heightForWidth(rowWidth(width))
            row.setBounds(BODY_X, rowY, rowWidth(width), h)
            rowY += h
        }
        if (runsOnShown) runsOn.setBounds(BODY_X, rowY + SWITCH_GAP, rowWidth(width), runsOn.heightForWidth(rowWidth(width)))
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width - 1, height - 1, FocusLayout.BOX_RADIUS, Palette.CARD, Palette.LINE)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val BORDER = 1
        const val PAD_X = 17
        /** The fields start under the title, at the right of the arrow. */
        const val BODY_X = BORDER + OptionsHead.TEXT_X
        const val BODY_BOTTOM = 17
        const val GRID_GAP = 28
        // .sel: columns of 150 and 120 px, gaps of 10 (rows) and 12 (columns)
        const val LABEL_WIDTH = 150
        const val FIELD_WIDTH = 120
        const val FIELD_HEIGHT = 32
        const val COLUMN_GAP = 12
        const val ROW_GAP = 10
        const val MIN_DIAGRAM = 220
        const val SWITCH_GAP = 12
    }
}

/**
 * A switch setting of the "More options" block (the user, 2026-12-22): a line on top, the title (13 px, 600) with the
 * switch at the top right, the help text (12.5 px, --fg-2) under it, and [RecommendedLabel] at the bottom right, on the
 * last line of the help text. The label has a column of its own, so the help text wraps before it in each language.
 * The help text and the recommended value are the description of the switch for a screen reader.
 */
internal class SwitchRow(
    title: String,
    private val help: String,
    val box: javax.swing.AbstractButton,
    private val recommended: Boolean,
    id: String,
) : JPanel(null), HeightForWidth {
    private val titleText = WrapText(title, UiKit.font(13f, UiKit.Weight.SEMIBOLD), Palette.FG, 1.4f)
    private val helpText = WrapText(help, UiKit.font(12.5f), Palette.FG_2, 1.45f)
    val recommendedLabel = RecommendedLabel("$id-recommended")

    init {
        name = "$id-row"
        isOpaque = false
        box.name = id
        box.getAccessibleContext().accessibleName = title
        listOf(titleText, box, helpText, recommendedLabel).forEach { add(it) }
        box.addActionListener { showRecommended() }
        showRecommended()
    }

    private fun showRecommended() {
        recommendedLabel.showValue(WizardTexts.onOff(recommended), changed = box.isSelected != recommended)
        box.getAccessibleContext().accessibleDescription = "$help ${recommendedLabel.text}"
    }

    private val switchWidth get() = box.preferredSize.width
    private val recommendedWidth get() = recommendedLabel.preferredSize.width
    private fun titleWidth(width: Int) = (width - switchWidth - GAP).coerceAtLeast(1)
    private fun helpWidth(width: Int) = (width - recommendedWidth - GAP).coerceAtLeast(1)
    private fun headHeight(width: Int) = maxOf(titleText.heightForWidth(titleWidth(width)), box.preferredSize.height)

    override fun heightForWidth(width: Int): Int = TOP + headHeight(width) + HELP_GAP + helpText.heightForWidth(helpWidth(width))

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 120, heightForWidth(FocusLayout.CARD_MAX - 120))

    override fun doLayout() {
        val head = headHeight(width)
        val th = titleText.heightForWidth(titleWidth(width))
        titleText.setBounds(0, TOP + (head - th) / 2, titleWidth(width), th)
        val bh = box.preferredSize.height
        box.setBounds(width - switchWidth, TOP + (head - bh) / 2, switchWidth, bh)
        val helpTop = TOP + head + HELP_GAP
        val hh = helpText.heightForWidth(helpWidth(width))
        helpText.setBounds(0, helpTop, helpWidth(width), hh)
        // The bottom right corner: the label ends with the last line of the help text
        val rh = recommendedLabel.preferredSize.height
        recommendedLabel.setBounds(width - recommendedWidth, helpTop + hh - rh, recommendedWidth, rh)
    }

    override fun paintComponent(g: Graphics) {
        g.color = Palette.LINE
        g.fillRect(0, 0, width, 1)
    }

    private companion object {
        const val TOP = 10
        const val HELP_GAP = 3
        const val GAP = 14
    }
}

/** B-85: what "More options" tells about the GPU, from [org.litvin.autodetect.rough.OrtSelector.Preview]. */
internal sealed interface GpuView {
    /** No answer of the runner yet, or a runner that does not tell: no GPU row and no "Runs on" line. */
    data object Unknown : GpuView

    /** The run will try the GPU [name]: the GPU row, and "Runs on: <name>" while the switch is on. */
    data class Gpu(val name: String) : GpuView

    /** The setting turned the GPU off: the GPU row with the switch off, and "Runs on: the processor (...)". */
    data object Setting : GpuView

    /** No usable GPU: no GPU row, and "Runs on" names the processor and the reason. */
    data object None : GpuView

    companion object {
        /** The view of a [preview], or [None] when the question failed ([fault]). */
        fun of(preview: org.litvin.autodetect.rough.OrtSelector.Preview?, fault: Throwable? = null): GpuView = when {
            fault != null || preview == null -> None
            preview.name != null -> Gpu(preview.name)
            preview.off == org.litvin.autodetect.rough.OrtSelector.Off.SETTING -> Setting
            else -> None
        }
    }
}

/**
 * The last line of "More options" (the mock, option C): a chip icon (16 px, sage) and "Runs on: <device>" in 12.5 px,
 * --fg-2, with the device in 600 and --fg. With no GPU row, a line above it ([topLine]) ends the switch rows.
 */
internal class RunsOnLine : JPanel(null), HeightForWidth {
    private val icon = javax.swing.JLabel(UiKit.icon(org.kordamp.ikonli.material2.Material2MZ.MEMORY, ICON, Palette.SAGE))
    private val text = WrapText(emptyList(), 1.45f)

    /** True: a line on top (no GPU row above). */
    var topLine = false

    init {
        name = "detect-runs-on"
        isOpaque = false
        add(icon)
        add(text)
    }

    /** Shows [line]: the text with [MARK] parts around the device ([WizardTexts.runsOn]). */
    fun show(line: Pair<String, String>) {
        shownLine = line
        text.runs = runsOf(line)
        // getAccessibleContext(): the field "accessibleContext" of Component is null until the first call
        getAccessibleContext().accessibleName = text.text
    }

    /** The plain text, for tests. */
    val lineText: String get() = text.text

    /** The line of the last [show]. */
    var shownLine: Pair<String, String> = "" to ""
        private set

    private fun runsOf(line: Pair<String, String>): List<TextRun> {
        val (template, device) = line
        val plain = UiKit.font(12.5f)
        return listOf(
            TextRun(template.substringBefore(MARK), plain, Palette.FG_2),
            TextRun(device, UiKit.font(12.5f, UiKit.Weight.SEMIBOLD), Palette.FG),
            TextRun(template.substringAfter(MARK, ""), plain, Palette.FG_2),
        ).filter { it.text.isNotEmpty() }
    }

    /** The height of [line] at [width] under a GPU row (no top line), with no change of the shown text. */
    fun heightUnderRow(line: Pair<String, String>, width: Int): Int =
        maxOf(ICON, WrapText(runsOf(line), 1.45f).heightForWidth(textWidth(width)))

    private val top get() = if (topLine) LINE_GAP else 0
    private fun textWidth(width: Int) = (width - ICON - GAP).coerceAtLeast(1)

    override fun heightForWidth(width: Int) = top + maxOf(ICON, text.heightForWidth(textWidth(width)))

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 120, heightForWidth(FocusLayout.CARD_MAX - 120))

    override fun doLayout() {
        icon.setBounds(0, top + 1, ICON, ICON)
        text.setBounds(ICON + GAP, top, textWidth(width), text.heightForWidth(textWidth(width)))
    }

    override fun paintComponent(g: Graphics) {
        if (!topLine) return
        g.color = Palette.LINE
        g.fillRect(0, 0, width, 1)
    }

    companion object {
        /** The place of the device name in a "Runs on" template. */
        const val MARK = "\u0000"
        private const val ICON = 16
        private const val GAP = 7
        private const val LINE_GAP = 12
    }
}

/**
 * The recommended value of a setting (the user, 2026-12-22): "Recommended: 0.5 s" in small, quiet text (11.5 px,
 * --fg-3), always shown in the open block. When the value of the setting is different, the text is a little stronger
 * (--fg, no warning color), so that the user finds it.
 */
internal class RecommendedLabel(id: String) : javax.swing.JLabel() {
    /** True when the value of the setting is different from the recommended one. */
    var changed = false
        private set

    init {
        name = id
        font = UiKit.font(11.5f)
        foreground = Palette.FG_3
    }

    fun showValue(value: String, changed: Boolean) {
        text = WizardTexts.recommended(value)
        this.changed = changed
        foreground = if (changed) Palette.FG else Palette.FG_3
    }

    // The app paints with fractional widths: the width of a JLabel (whole pixels) can be too small for its text.
    // S3 (2026-12-23): JLabel cuts the text by the width of its FontMetrics, which can be 3 px more than the fractional
    // width ("Рекомендуется: 0,5 с" showed "0,…"), so the label gets the larger of the two.
    override fun getPreferredSize(): java.awt.Dimension = super.getPreferredSize().let {
        java.awt.Dimension(if (text.isNullOrEmpty()) 0 else maxOf(it.width, kotlin.math.ceil(UiKit.textWidth(text, font)).toInt() + 2), it.height)
    }
}

/**
 * The head of the "More options" block: a button that opens and closes the block (a click, Space or Enter). It shows an
 * arrow (right when closed, down when open) and the title. The user (2026-12-22): closed, each setting is on its own row
 * under the title, as "name: value" ([rows]). A row that is wider than the head wraps between its words.
 *
 * A screen reader gets the title as the name, the rows as the description, and the state expanded or collapsed.
 */
internal class OptionsHead(private val toggle: () -> Unit) : JButton(WizardTexts.MORE_OPTIONS), HeightForWidth {
    /** The settings of the closed head: the name and the value of each, one row for each. */
    var items: List<Pair<String, String>> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            rows.forEach { remove(it) }
            rows = value.map { (name, setting) -> row(name, setting).also { add(it); it.isVisible = !open } }
            getAccessibleContext().accessibleDescription = summaryText
            revalidate()
            repaint()
        }

    var open = false
        set(value) {
            if (field == value) return
            field = value
            rows.forEach { it.isVisible = !value }
            revalidate()
            repaint()
        }

    /** The rows of the closed head, in the order of [items]. */
    private var rows: List<WrapText> = emptyList()

    private val titleFont get() = UiKit.font(14f, UiKit.Weight.SEMIBOLD)
    private val titleHeight get() = ceil(14f * 1.35f).toInt()

    init {
        name = "detect-options-head"
        layout = null
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        isOpaque = false
        isRolloverEnabled = true
        horizontalAlignment = LEFT
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addActionListener { toggle() }
        // A button reacts to Space; the head also reacts to Enter
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "detect-options-toggle")
        actionMap.put("detect-options-toggle", object : AbstractAction() {
            override fun actionPerformed(e: java.awt.event.ActionEvent?) = doClick()
        })
    }

    /** The rows as one text, one row on each line: "Add time before and after the rally: 0.5 s / 0 s". */
    val summaryText: String get() = items.joinToString("\n") { (name, value) -> tr("detect.wiz.options.item", "name" to name, "value" to value) }

    /** A row: the name in --fg-3 and the value in --fg-2 (600). The order of the name and the value comes from the language. */
    private fun row(label: String, value: String): WrapText {
        val text = tr("detect.wiz.options.item", "name" to label, "value" to MARK)
        val font = UiKit.font(12f)
        val runs = listOf(
            TextRun(text.substringBefore(MARK), font, Palette.FG_3),
            TextRun(value, UiKit.font(12f, UiKit.Weight.SEMIBOLD), Palette.FG_2),
            TextRun(text.substringAfter(MARK, ""), font, Palette.FG_3),
        ).filter { it.text.isNotEmpty() }
        return WrapText(runs, ROW_LINE).apply { this.name = "detect-options-row" }
    }

    /** The lines of the closed rows at the head width [width], for tests. */
    internal fun summaryLines(width: Int): List<String> = rows.flatMap { it.lineTexts(textWidth(width)) }

    private fun textWidth(width: Int) = (width - TEXT_X - PAD_RIGHT).coerceAtLeast(1)

    /** The height of the open head: the title only. */
    fun openHeight(): Int = TOP + titleHeight + OPEN_BOTTOM

    override fun heightForWidth(width: Int): Int {
        if (open || rows.isEmpty()) return TOP + titleHeight + if (open) OPEN_BOTTOM else BOTTOM
        return TOP + titleHeight + LINE_GAP + rows.sumOf { it.heightForWidth(textWidth(width)) } + BOTTOM
    }

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 66, heightForWidth(FocusLayout.CARD_MAX - 66))
    override fun getMinimumSize() = Dimension(0, preferredSize.height)

    override fun doLayout() {
        var y = TOP + titleHeight + LINE_GAP
        val w = textWidth(width)
        for (row in rows) {
            val h = row.heightForWidth(w)
            row.setBounds(TEXT_X, y, w, h)
            y += h
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            if (isFocusOwner) UiKit.paintBox(g2, 0, 0, width - 1, height - 1, FocusLayout.BOX_RADIUS - 1, null, Palette.LIME_LINE)
            val arrow = if (open) Material2OutlinedAL.EXPAND_MORE else Material2OutlinedAL.CHEVRON_RIGHT
            val color = if (model.isRollover) Palette.FG else Palette.FG_2
            UiKit.icon(arrow, ARROW, color).paintIcon(this, g2, PAD_LEFT, TOP + (titleHeight - ARROW) / 2)
            UiKit.drawText(g2, text, titleFont, Palette.FG, TEXT_X.toFloat(), TOP.toFloat(), titleHeight.toFloat())
        } finally {
            g2.dispose()
        }
    }

    private val headContext by lazy { AccessibleHead() }

    override fun getAccessibleContext(): AccessibleContext = headContext

    /** The button with the state expanded or collapsed. */
    private inner class AccessibleHead : AccessibleJButton() {
        override fun getAccessibleStateSet(): AccessibleStateSet = super.getAccessibleStateSet().apply {
            add(AccessibleState.EXPANDABLE)
            add(if (open) AccessibleState.EXPANDED else AccessibleState.COLLAPSED)
        }
    }

    companion object {
        /** The arrow (20 px) and the gap after it: the title and the rows start at [TEXT_X]. */
        private const val PAD_LEFT = 14
        private const val ARROW = 20
        const val TEXT_X = PAD_LEFT + ARROW + 8
        private const val PAD_RIGHT = 16
        private const val TOP = 11
        private const val LINE_GAP = 2
        private const val BOTTOM = 12
        private const val OPEN_BOTTOM = 10
        private const val ROW_LINE = 1.55f
        /** A mark for the value in the text of the language; no text has it. */
        private const val MARK = "\u0000"
    }
}
