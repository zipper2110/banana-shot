package org.litvin.ui.commons

import com.formdev.flatlaf.ui.FlatArrowButton
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.JComboBox
import javax.swing.JPanel
import kotlin.math.ceil
import org.litvin.SessionSettings
import org.litvin.i18n.tr
import org.litvin.i18n.DisplayFormats

/**
 * "Speed", the speed list, and the Up and Down key chips. A [compact] control shows the list only. A [Form.MINI] control
 * shows the list with no arrow: only the speed ("1×"). A click opens the list in each form.
 * [listName] is the component name of the speed list. Each tab gives its own name, because the names must be unique.
 */
internal class SpeedControl(listName: String, onSpeedIndex: (Int) -> Unit) : JPanel(null) {
    val combo = object : JComboBox<String>(LABELS) {
        override fun updateUI() {
            super.updateUI()
            // A new UI makes a new arrow button, so the offset is set again after each UI change.
            components.filterIsInstance<FlatArrowButton>().forEach { it.xOffset = ARROW_X_OFFSET }
        }

        // The mini form gives the arrow no width: the list shows the speed in its full width.
        override fun doLayout() {
            super.doLayout()
            if (form == Form.MINI) components.filterIsInstance<FlatArrowButton>().forEach { it.setBounds(width, 0, 0, height) }
        }
    }.apply {
        name = listName
        toolTipText = tr("speed.tooltip")
        font = UiKit.font(12.5f)
        // Up and Down must stay the speed hotkeys of the tab, so the list never keeps the focus.
        isFocusable = false
        Theme.themedStyle(this) {
            "arc: 8; background: ${Palette.hex(Palette.INSET)}; foreground: ${Palette.hex(Palette.FG)}; " +
                "borderColor: ${Palette.hex(Palette.LINE_2)}; buttonBackground: ${Palette.hex(Palette.INSET)}; " +
                "buttonArrowColor: ${Palette.hex(Palette.FG_2)}; buttonStyle: none; padding: 0,6,0,4"
        }
    }
    private val captionFont get() = UiKit.font(12f)
    private var updating = false

    /** The forms of the control, from the widest to the narrowest. */
    enum class Form { FULL, COMPACT, MINI }

    var form = Form.FULL
        set(value) {
            if (field == value) return
            field = value
            revalidate()
            repaint()
        }

    /** True when the control shows the list only (no caption and no key chips). */
    val compact: Boolean get() = form != Form.FULL

    init {
        isOpaque = false
        toolTipText = tr("speed.tooltip")
        add(combo)
        combo.addActionListener { if (!updating) onSpeedIndex(combo.selectedIndex) }
    }

    /** Shows the speed preset [index] without a callback. */
    fun setSpeedIndex(index: Int) {
        if (combo.selectedIndex == index) return
        updating = true
        try {
            combo.selectedIndex = index
        } finally {
            updating = false
        }
    }

    private fun captionWidth(form: Form = this.form) =
        if (form != Form.FULL) 0 else ceil(UiKit.textWidth(CAPTION, captionFont)).toInt() + GAP
    private fun keysWidth(form: Form = this.form) =
        if (form != Form.FULL) 0 else GAP + KEYS.sumOf { KeyChips.width(it) } + KEY_GAP

    /** The width of the list: in the mini form, the widest speed and the padding of the list, with no arrow. */
    private fun comboWidth(form: Form = this.form) =
        if (form != Form.MINI) COMBO_WIDTH else ceil(LABELS.maxOf { UiKit.textWidth(it, combo.font) }).toInt() + MINI_PADDING

    /** The preferred width of the control in [form], for a layout that selects the form that fits. */
    fun preferredWidth(form: Form) = captionWidth(form) + comboWidth(form) + keysWidth(form)

    override fun getPreferredSize() = Dimension(preferredWidth(form), COMBO_HEIGHT)

    override fun doLayout() {
        combo.setBounds(captionWidth(), 0, comboWidth(), COMBO_HEIGHT)
    }

    override fun paintComponent(g: Graphics) {
        if (form != Form.FULL) return
        val g2 = UiKit.smooth(g)
        try {
            UiKit.drawText(g2, CAPTION, captionFont, Palette.FG_2, 0f, 0f, height.toFloat())
            var x = captionWidth() + COMBO_WIDTH + GAP
            for (key in KEYS) {
                KeyChips.paint(g2, key, x, (height - KeyChips.HEIGHT) / 2)
                x += KeyChips.width(key) + KEY_GAP
            }
        } finally {
            g2.dispose()
        }
    }

    companion object {
        /** The labels of SessionSettings.speedPresets, from high to low. */
        val LABELS: Array<String>
            get() = SessionSettings.speedPresets
                .map { tr("speed.factor", "factor" to DisplayFormats.decimal(it.toDouble(), 0, 2)) }.toTypedArray()
        val CAPTION: String get() = tr("speed.caption")
        val KEYS = listOf("↑", "↓")
        const val GAP = 6
        const val KEY_GAP = 3
        const val COMBO_WIDTH = 64
        const val COMBO_HEIGHT = 32

        /** The padding of the list (0,6,0,4) and its border, around the speed in the mini form. */
        const val MINI_PADDING = 14

        /** Moves the list arrow 2 px left, away from the right border. */
        const val ARROW_X_OFFSET = -2f
    }
}
