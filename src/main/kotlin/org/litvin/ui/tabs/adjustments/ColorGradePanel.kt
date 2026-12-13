package org.litvin.ui.tabs.adjustments

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.ui.commons.CardColumn
import org.litvin.ui.commons.NoticeBox
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.ResetAllButton
import org.litvin.ui.commons.SIDE_PANEL_WIDTH
import org.litvin.ui.commons.SidePanelHeader
import org.litvin.ui.commons.UiKit
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JSlider
import org.litvin.i18n.tr

/**
 * The Colors sub-tab of the Colors & Transform tab: a header with the changed count and "Reset all",
 * and the Light and Color cards with the six sliders.
 * When the player cannot show a live color preview, a yellow notice shows above the cards
 * and each slider tooltip tells it.
 */
internal class ColorGradePanel(liveSupported: Boolean) : JPanel(BorderLayout()) {
    val rows: Map<ColorControl, ColorRow> = ColorControl.entries.associateWith { control ->
        ColorRow(control, first = ColorControl.entries.first { it.group == control.group } == control)
    }

    val resetButton = ResetAllButton("colors-reset", tr("adjust.colorGrade.reset"))

    private val statusLabel = JLabel().apply { name = "colors-status" }
    private val header = SidePanelHeader(tr("adjust.colorGrade"), statusLabel, resetButton)

    private val notice = NoticeBox({ NOTICE_TEXT }).apply {
        name = "colors-live-preview-notice"
        isVisible = !liveSupported
    }

    fun slider(control: ColorControl): JSlider = rows.getValue(control).slider

    /** The number of controls that are not at the default 0. */
    val changedCount: Int get() = rows.values.count { it.isChanged }

    init {
        name = "adjust-colors"
        isOpaque = true
        background = Palette.BG
        preferredSize = Dimension(PANEL_WIDTH, 600)
        minimumSize = Dimension(PANEL_WIDTH, 360)

        if (!liveSupported) {
            rows.values.forEach { row -> row.slider.toolTipText = row.slider.toolTipText + "\n" + UNSUPPORTED_TIP }
        }
        rows.values.forEach { row -> row.slider.addChangeListener { refreshStatus() } }

        val column = CardColumn().apply {
            add(notice)
            ColorGroup.entries.forEach { group ->
                add(ColorGroupCard(group, rows.values.filter { it.control.group == group }))
            }
        }

        add(header, BorderLayout.NORTH)
        add(column.inScrollPane(), BorderLayout.CENTER)
        refreshStatus()
    }

    /** Updates the header text and the Reset all style after a slider change. */
    private fun refreshStatus() = header.showChanged(changedCount, rows.size)

    companion object {
        const val PANEL_WIDTH = SIDE_PANEL_WIDTH

        /** The tooltip note that each slider gets when the player cannot show a live color preview. */
        val UNSUPPORTED_TIP: String get() = tr("adjust.livePreview.tooltip")
        val NOTICE_TEXT: String get() = tr("adjust.livePreview.notice")
    }
}
