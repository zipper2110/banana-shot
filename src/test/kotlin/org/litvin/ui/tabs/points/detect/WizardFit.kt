package org.litvin.ui.tabs.points.detect

import org.litvin.ui.commons.UiKit
import java.awt.Component
import java.awt.Container
import java.awt.Rectangle
import javax.swing.AbstractButton
import javax.swing.JButton
import javax.swing.JLabel
import javax.swing.JViewport
import javax.swing.SwingUtilities
import javax.swing.text.JTextComponent

/** The fit checks of the wizard windows (A153; A197: a release test helper, moved from DetectWizardFitTest). */
internal object WizardFit {
    /**
     * The fit problems in [root]: a label or a button narrower or lower than its text, a component outside its
     * parent (a scrolled view is not), and two shown sibling controls on each other. Hidden parts are not checked.
     */
    fun fitProblems(root: Container): List<String> {
        val out = mutableListOf<String>()
        fun walk(c: Container) {
            val shown = c.components.filter { it.isVisible && it.width > 0 && it.height > 0 }
            for (child in shown) {
                val label = describe(child)
                if (c !is JViewport) {
                    val inside = Rectangle(0, 0, c.width, c.height)
                    val r = child.bounds
                    if (r.x < -1 || r.y < -1 || r.x + r.width > inside.width + 1 || r.y + r.height > inside.height + 1) {
                        out += "$label is outside its parent ${describe(c)} ($r in ${c.width}x${c.height})"
                    }
                }
                when (child) {
                    is JLabel, is AbstractButton -> {
                        val text = if (child is JLabel) child.text else (child as AbstractButton).text
                        if (!text.isNullOrBlank() && !text.startsWith("<html", ignoreCase = true)) {
                            val pref = child.preferredSize
                            // A label or a button 1 px narrower than its text already ends it with "…": no tolerance for the width
                            // An EllipsisLabel ends its text with "…" on purpose (its tooltip gives the full text)
                            if (child.width < pref.width && child !is org.litvin.ui.commons.EllipsisLabel) {
                                out += "$label cuts its text (${child.width} < ${pref.width} px)"
                            }
                            if (child.height < pref.height - 1) out += "$label cuts its text height (${child.height} < ${pref.height} px)"
                        }
                    }
                }
            }
            if (c !is JViewport && c.layout != null) {
                val controls = shown.filter { it is AbstractButton || it is JTextComponent || it is javax.swing.JComboBox<*> || it is JLabel }
                for (i in controls.indices) for (j in i + 1 until controls.size) {
                    val a = controls[i]
                    val b = controls[j]
                    if (a.bounds.intersects(b.bounds)) out += "${describe(a)} is on ${describe(b)}"
                }
            }
            for (child in shown) if (child is Container) walk(child)
        }
        walk(root)
        return out
    }

    /**
     * A199 (S2): the shown labels and buttons with an HTML text that is higher, at the width of the component, than
     * the component (the last lines are cut), or with a word wider than the component. [fitProblems] does not check
     * HTML texts. Hidden parts are not checked.
     */
    fun htmlCuts(root: Container): List<String> {
        val out = mutableListOf<String>()
        fun walk(c: Container) {
            for (child in c.components) {
                if (!child.isVisible || child.width <= 0 || child.height <= 0) continue
                val view = (child as? javax.swing.JComponent)?.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey) as? javax.swing.text.View
                if (view != null && (child is JLabel || child is AbstractButton)) {
                    val insets = child.insets
                    val room = child.width - insets.left - insets.right
                    // An icon at the side of the text takes width from it; an icon above or under the text does not
                    val side = ((child as? JLabel)?.horizontalTextPosition ?: (child as AbstractButton).horizontalTextPosition) != javax.swing.SwingConstants.CENTER
                    val icon = ((child as? JLabel)?.icon ?: (child as? AbstractButton)?.icon)?.takeIf { side }
                        ?.let { it.iconWidth + ((child as? JLabel)?.iconTextGap ?: (child as AbstractButton).iconTextGap) } ?: 0
                    val textRoom = (room - icon).coerceAtLeast(1)
                    view.setSize(textRoom.toFloat(), 0f)
                    val need = kotlin.math.ceil(view.getPreferredSpan(javax.swing.text.View.Y_AXIS)).toInt() + insets.top + insets.bottom
                    val word = kotlin.math.ceil(view.getMinimumSpan(javax.swing.text.View.X_AXIS)).toInt()
                    if (child.height < need - 1) out += "${describe(child)} cuts its HTML text height (${child.height} < $need px at $textRoom px)"
                    if (word > textRoom + 1) out += "${describe(child)} has a word wider than its room ($word > $textRoom px)"
                }
                if (child is Container) walk(child)
            }
        }
        walk(root)
        return out
    }

    /**
     * A199 (S2): a [FocusCard] paints its parts with fractional metrics (UiKit.smooth), and Swing measures the
     * labels and buttons without them. The shown labels and buttons in a card with a plain text that is wider, as
     * painted, than its room and its right padding: the last letters are cut. A [org.litvin.ui.commons.UiButton]
     * measures and paints its text itself, so it is not checked.
     */
    fun fractionalCuts(root: Container): List<String> {
        val out = mutableListOf<String>()
        fun walk(c: Container, inCard: Boolean) {
            for (child in c.components) {
                if (!child.isVisible || child.width <= 0 || child.height <= 0) continue
                val card = inCard || child is FocusCard
                val text = (child as? JLabel)?.text ?: (child as? AbstractButton)?.text
                if (card && !text.isNullOrBlank() && !text.startsWith("<html", ignoreCase = true) && (child is JLabel || child is AbstractButton) &&
                    child !is org.litvin.ui.commons.UiButton) {
                    val insets = (child as javax.swing.JComponent).insets
                    val side = ((child as? JLabel)?.horizontalTextPosition ?: (child as AbstractButton).horizontalTextPosition) != javax.swing.SwingConstants.CENTER
                    val icon = ((child as? JLabel)?.icon ?: (child as? AbstractButton)?.icon)?.takeIf { side }
                        ?.let { it.iconWidth + ((child as? JLabel)?.iconTextGap ?: (child as AbstractButton).iconTextGap) } ?: 0
                    val room = child.width - insets.left - insets.right - icon
                    val need = UiKit.textWidth(text, child.font)
                    // The text paints over the right padding of the component, but not over its edge
                    if (need > room + insets.right + 0.5f) out += "${describe(child)} paints its text wider than its room (${"%.1f".format(java.util.Locale.ROOT, need)} > $room px)"
                }
                if (child is Container) walk(child, card)
            }
        }
        walk(root, root is FocusCard)
        return out
    }

    /** The shown buttons of the window that are not in the scrolled page must be in the window. */
    fun buttonsOutOfView(content: Container): List<String> {
        val out = mutableListOf<String>()
        fun walk(c: Container) {
            for (child in c.components) {
                // A scroll bar has arrow buttons of 0 px: they are not buttons of the window.
                if (!child.isVisible || child is JViewport || child is javax.swing.JScrollBar) continue
                if (child is JButton && child.width > 0 && child.height > 0) {
                    val r = SwingUtilities.convertRectangle(child.parent, child.bounds, content)
                    if (!Rectangle(0, 0, content.width, content.height).contains(r)) out += "${describe(child)} is out of the window ($r)"
                }
                if (child is Container) walk(child)
            }
        }
        walk(content)
        return out
    }

    /**
     * The step row labels touch when a line of a label is wider than its slot (a long label takes two lines), and
     * the second line is cut when the row did not get the height of two lines.
     */
    fun stepRowProblems(row: StepRow): List<String> {
        if (row.labels.isEmpty() || row.width <= 0) return emptyList()
        val slot = row.width / row.labels.size
        val metrics = row.getFontMetrics(UiKit.font(11.5f, UiKit.Weight.SEMIBOLD))
        val wide = row.labels.flatMap { label -> StepRow.lines(label, slot, metrics).filter { metrics.stringWidth(it) > slot - StepRow.LABEL_GAP } }
            .map { "the step row label line \"$it\" (${metrics.stringWidth(it)} px) is wider than its slot ($slot px)" }
        val twoLines = row.labels.any { StepRow.lines(it, slot, metrics).size > 1 }
        val cut = if (twoLines && row.height < StepRow.ROW_HEIGHT + StepRow.LINE_HEIGHT) listOf("the step row has two lines of labels, but only ${row.height} px") else emptyList()
        return wide + cut
    }

    /**
     * The controls that take no keyboard focus on purpose, for now. Open item (A199, the user reviews it apart):
     * "step 2 trim and play controls take no keyboard focus (as on the Trim tab)". The focus checks skip these ids
     * only; each other control that takes no focus is a problem.
     */
    val KNOWN_NO_FOCUS = setOf(
        "detect-range-seek-back-5s", "detect-range-seek-back-1s", "detect-range-seek-forward-1s", "detect-range-seek-forward-5s",
        "detect-range-play-pause", "trim-reset", "trim-start-set", "trim-start-go", "trim-end-set", "trim-end-go",
    )

    fun describe(c: Component): String {
        val text = (c as? JLabel)?.text ?: (c as? AbstractButton)?.text
        return (c.name ?: c.javaClass.simpleName.ifBlank { c.javaClass.name.substringAfterLast('.') }) +
            (text?.takeIf { it.isNotBlank() }?.let { " \"${it.take(40)}\"" } ?: "")
    }
}
