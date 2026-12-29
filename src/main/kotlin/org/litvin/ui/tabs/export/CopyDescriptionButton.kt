package org.litvin.ui.tabs.export

import com.formdev.flatlaf.FlatClientProperties
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.export.description.VideoDescriptionTexts
import org.litvin.i18n.tr
import org.litvin.ui.commons.Palette
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.Timer

/**
 * Copies the description of an exported video. When the project has a score, a click opens a menu with two texts: with
 * the scores and the winners, and without the result. Without a score, a click copies the only text.
 *
 * The button does not depend on the exports table, so another tab can show it. [copy] tells if the copy was successful.
 */
internal class CopyDescriptionButton(description: VideoDescriptionTexts, componentName: String, private val copy: (String) -> Boolean) :
    JPanel(BorderLayout()) {
    private val button = IconButton(Material2AL.CONTENT_COPY, tr("export.copyDescription")).apply { name = componentName }
    private val reset = Timer(COPIED_MS) { button.show(Material2AL.CONTENT_COPY, tr("export.copyDescription")) }.apply { isRepeats = false }

    /** The menu with the two texts, or null when there is only one text. */
    val popup: JPopupMenu? = description.withoutResult?.let { withoutResult ->
        JPopupMenu().apply {
            name = "$componentName-menu"
            background = Palette.RAISED
            putClientProperty(FlatClientProperties.POPUP_BORDER_CORNER_RADIUS, 8)
            add(
                item(
                    Material2OutlinedAL.EMOJI_EVENTS, tr("export.copyDescription.result"), tr("export.copyDescription.result.text"),
                    "$componentName-result", description.withResult,
                ),
            )
            add(
                item(
                    Material2OutlinedMZ.VISIBILITY_OFF, tr("export.copyDescription.noResult"), tr("export.copyDescription.noResult.text"),
                    "$componentName-no-result", withoutResult,
                ),
            )
        }
    }

    init {
        isOpaque = false
        add(button)
        button.addActionListener {
            val menu = popup ?: return@addActionListener copyText(description.withResult)
            // The button is at the right edge of the table, so the menu opens to the left.
            menu.show(button, button.width - menu.preferredSize.width, button.height + 4)
        }
    }

    private fun item(ikon: org.kordamp.ikonli.Ikon, title: String, note: String, componentName: String, text: String) =
        ExportMenuItem(ikon, title, note).apply {
            name = componentName
            itemWidth = MENU_WIDTH
            addActionListener { copyText(text) }
        }

    private fun copyText(text: String) {
        if (!copy(text)) return
        button.show(Material2AL.CHECK, tr("export.copyDescription.done"))
        reset.restart()
    }

    override fun getPreferredSize(): Dimension = button.preferredSize

    private companion object {
        const val COPIED_MS = 2_000
        const val MENU_WIDTH = 340
    }
}
