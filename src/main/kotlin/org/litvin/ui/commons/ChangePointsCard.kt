package org.litvin.ui.commons

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.shared.util.Timecode
import java.awt.BorderLayout
import java.awt.Component
import java.awt.FlowLayout
import javax.swing.BorderFactory
import javax.swing.JLabel
import javax.swing.JPanel
import org.litvin.i18n.tr

/**
 * The change points of a tab (B-47) and the playhead. The active change point is the last one at or before the
 * playhead, or -1 before the first one.
 *
 * [window] is the part of the video that the seek bar shows: the trim (the user, 2026-12-28), or null for the full
 * video. The change points outside it stay, and the first one before the window still sets the values at the window
 * start, so it can be the active change point. "Previous" and "Next" skip the change points outside the window, so
 * that the playhead stays in it.
 */
data class ChangePointsState(val times: List<Long> = emptyList(), val playheadMs: Long = 0L, val window: LongRange? = null) {
    val activeIndex: Int get() = times.indexOfLast { it <= playheadMs }
    val canAdd: Boolean get() = times.none { it == playheadMs }
    val canRemove: Boolean get() = activeIndex >= 0
    val previousMs: Long? get() = times.lastOrNull { it < playheadMs && inWindow(it) }
    val nextMs: Long? get() = times.firstOrNull { it > playheadMs && inWindow(it) }

    /** True when the active change point is outside the [window]: the seek bar has no mark of it. */
    val activeOutsideWindow: Boolean get() = activeIndex >= 0 && !inWindow(times[activeIndex])

    private fun inWindow(ms: Long): Boolean = window == null || ms in window
}

/**
 * The card with the change points of the Colors & Transform tab (B-47). The wind can move the phone, and the
 * light can change during a recording. A change point sets other values from its time on. The status shows
 * which values the controls edit. The card shows the change points of the open sub-tab, so [setHint] changes
 * the hint with the sub-tab. The components are named "<namePrefix>-change-status", "-add", "-remove",
 * "-previous", "-next" and "-hint".
 */
internal class ChangePointsCard private constructor(private val parts: Parts) :
    GroupCard("${parts.namePrefix}-group-change-points", tr("changePoints.title"), Material2MZ.TIMELINE, parts.rows, ROW_HEIGHT) {

    constructor(
        namePrefix: String,
        hint: String,
        onAdd: () -> Unit,
        onRemove: () -> Unit,
        onPrevious: () -> Unit,
        onNext: () -> Unit,
    ) : this(Parts(namePrefix, hint, onAdd, onRemove, onPrevious, onNext))

    internal val statusLabel: JLabel get() = parts.status
    internal val addButton: UiButton get() = parts.add
    internal val removeButton: UiButton get() = parts.remove
    internal val previousButton: UiButton get() = parts.previous
    internal val nextButton: UiButton get() = parts.next

    /** Sets the hint. A "\n" in [hint] starts a new line. */
    fun setHint(hint: String) {
        parts.hintText.runs = listOf(TextRun(hint, HINT_FONT, Palette.FG_3))
        revalidate()
    }

    fun render(state: ChangePointsState) {
        val times = state.times
        val index = state.activeIndex
        parts.status.text = when {
            times.isEmpty() -> tr("changePoints.none")
            index < 0 -> tr("changePoints.beforeFirst")
            // The user must know which change point "Remove" removes, also when the seek bar has no mark of it.
            state.activeOutsideWindow ->
                tr("changePoints.current.outsideTrim", "number" to index + 1, "count" to times.size, "time" to format(times[index]))
            else -> tr("changePoints.current", "number" to index + 1, "count" to times.size, "time" to format(times[index]))
        }
        parts.status.foreground = if (index >= 0) Palette.YELLOW else Palette.FG_2
        parts.add.isEnabled = state.canAdd
        parts.remove.isEnabled = state.canRemove
        parts.previous.isEnabled = state.previousMs != null
        parts.next.isEnabled = state.nextMs != null
    }

    /** The rows of the card: the status, the buttons, and a short hint. */
    private class Parts(
        val namePrefix: String,
        hint: String,
        onAdd: () -> Unit,
        onRemove: () -> Unit,
        onPrevious: () -> Unit,
        onNext: () -> Unit,
    ) {
        val status = JLabel().apply {
            name = "$namePrefix-change-status"
            font = UiKit.font(12.5f, UiKit.Weight.SEMIBOLD)
            foreground = Palette.FG_2
        }
        val add = button("add", tr("changePoints.add"), Material2AL.ADD, tr("changePoints.add.tooltip"), onAdd)
        val remove = button("remove", tr("changePoints.remove"), Material2AL.DELETE, tr("changePoints.remove.tooltip"), onRemove)
        val previous = button("previous", "", Material2AL.CHEVRON_LEFT, tr("changePoints.previous.tooltip"), onPrevious)
        val next = button("next", "", Material2AL.CHEVRON_RIGHT, tr("changePoints.next.tooltip"), onNext)

        private val buttons = JPanel(FlowLayout(FlowLayout.LEFT, BUTTON_GAP, (ROW_HEIGHT - UiButton.SMALL_HEIGHT) / 2)).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(0, PAD_X - BUTTON_GAP, 0, PAD_X)
            listOf(add, remove, previous, next).forEach { add(it) }
        }

        // The hint wraps. A longer translation gets a third line, and the card grows (B-11 E3-T22).
        val hintText = WrapText(hint, HINT_FONT, Palette.FG_3, lineFactor = HINT_LINE_FACTOR).apply {
            name = "$namePrefix-change-hint"
        }

        val rows = listOf(padded(status), buttons, HintRow(hintText))

        private fun button(suffix: String, text: String, ikon: Ikon, tooltip: String, action: () -> Unit) =
            UiButton(text, ikon, buttonHeight = UiButton.SMALL_HEIGHT).apply {
                name = "$namePrefix-change-$suffix"
                toolTipText = tooltip
                // Space must stay the play hotkey, so these buttons never keep the focus.
                isFocusable = false
                addActionListener { action() }
            }

        private fun padded(content: Component) = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(0, PAD_X, 0, PAD_X)
            add(content, BorderLayout.CENTER)
        }
    }

    /** The hint row: the hint with the padding of the card, as high as the lines of the hint. */
    private class HintRow(private val text: WrapText) : JPanel(null), HeightForWidth {
        init {
            isOpaque = false
            add(text)
        }

        override fun heightForWidth(width: Int): Int = text.heightForWidth((width - PAD_X * 2).coerceAtLeast(1)) + HINT_PAD_Y * 2

        override fun doLayout() {
            val textWidth = (width - PAD_X * 2).coerceAtLeast(1)
            val h = text.heightForWidth(textWidth)
            text.setBounds(PAD_X, (height - h) / 2, textWidth, h)
        }
    }

    private companion object {
        const val ROW_HEIGHT = 40
        const val PAD_X = 14
        const val BUTTON_GAP = 6
        const val HINT_PAD_Y = 4
        const val HINT_LINE_FACTOR = 1.35f
        val HINT_FONT = UiKit.font(11.5f)

        fun format(ms: Long): String = Timecode.format(ms.coerceAtLeast(0L)).substring(0, 8)
    }
}
