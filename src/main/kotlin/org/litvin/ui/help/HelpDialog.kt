package org.litvin.ui.help

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.feather.Feather
import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.AppInfo
import org.litvin.ui.commons.DetectIcon
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.FullTextLabel
import org.litvin.ui.commons.KeyChip
import org.litvin.ui.commons.KeyChipStyle
import org.litvin.ui.commons.LeadRow
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.ToolCard
import org.litvin.ui.commons.ToolNav
import org.litvin.ui.commons.ToolNavItem
import org.litvin.ui.commons.ToolPage
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Insets
import java.awt.Window
import java.awt.geom.Ellipse2D
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import org.litvin.i18n.tr

/**
 * The Help window. It does not block the app. The layout comes from design/dialogs-redesign/help.html:
 * the page list with the icons and the groups of the sidebar on the left, and the page on the right.
 * [onTellUs] opens the feedback form with the topic "Question" (T3 of B-8). Without it, the pages have no such line.
 */
class HelpDialog(
    owner: Window?,
    onTellUs: (() -> Unit)? = null,
    /** Opens the intro video of the Detect tab. The Detect page shows a button for it. */
    onDetectIntro: (() -> Unit)? = null,
) : JDialog(owner, tr("help.window.title", "app" to AppInfo.NAME), ModalityType.MODELESS) {
    private val helpPanel = HelpPanel(onTellUs, onDetectIntro)

    init {
        defaultCloseOperation = WindowConstants.HIDE_ON_CLOSE
        contentPane = helpPanel
        val area = workArea(owner)
        size = fittedSize(area)
        // A small screen (1280x700 at 125 %: about 1024x560) gets a smaller minimum too, so the window fits it
        minimumSize = Dimension(minOf(720, size.width), minOf(520, size.height))
        setLocationRelativeTo(owner)
        if (area != null) DialogKit.keepOnScreen(this)
        // S3 (2026-12-23): Esc closes the window, as in the other dialogs
        DialogKit.onEscape(this) { isVisible = false }
    }

    companion object {
        /** The size of the window: 900 x 650, but not larger than the work area (S3, 2026-12-17). */
        internal fun fittedSize(area: java.awt.Rectangle?): Dimension =
            if (area == null) Dimension(900, 650) else Dimension(minOf(900, area.width), minOf(650, area.height))

        /** The screen area of [owner] without the taskbar, the menu bar and the Dock, or null when there is no screen. */
        private fun workArea(owner: Window?): java.awt.Rectangle? = runCatching {
            val config = owner?.graphicsConfiguration
                ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
            val insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(config)
            val b = config.bounds
            java.awt.Rectangle(b.x + insets.left, b.y + insets.top, b.width - insets.left - insets.right, b.height - insets.top - insets.bottom)
        }.getOrNull()
    }

    val selectedPage: HelpPage
        get() = helpPanel.selectedPage

    /** Shows [page]. [currentTab] is the page of the tab that is open in the app; the list marks it with "This tab". */
    fun open(page: HelpPage, currentTab: HelpPage? = page) {
        helpPanel.currentTab = currentTab?.takeIf { it != HelpPage.OVERVIEW }
        helpPanel.selectPage(page)
        if (!isVisible) isVisible = true
        toFront()
        requestFocus()
    }
}

class HelpPanel(
    private val onTellUs: (() -> Unit)? = null,
    /** Opens the intro video (the author, 2026-12-19). The Detect page shows a button for it. */
    private val onDetectIntro: (() -> Unit)? = null,
) : JPanel(BorderLayout()) {
    private val navigation = ToolNav(
        "help-navigation",
        // The free version does not list the pages about paid features (docs/paid-features.md).
        HelpPage.shown.map { page ->
            // The Detect page has the drawn icon of the Detect tab in the sidebar
            ToolNavItem(page, page.title, iconOf(page), captionOf(page), painted = if (page == HelpPage.DETECT) ::DetectIcon else null)
        },
        markerText = tr("help.thisTab"),
    ) { renderPage(it) }
    private val page = ToolPage().apply { name = "help-content" }
    private val scroll = page.inScrollPane()

    var selectedPage: HelpPage = HelpPage.OVERVIEW
        private set

    /** The page of the tab that is open in the app. The list marks it with "This tab". */
    var currentTab: HelpPage?
        get() = navigation.marked
        set(value) {
            navigation.marked = value
        }

    init {
        background = Palette.BG
        add(navigation, BorderLayout.WEST)
        add(scroll, BorderLayout.CENTER)
        selectPage(HelpPage.OVERVIEW)
    }

    /** Shows [page]. A page that this edition of the app does not have shows the Overview. */
    fun selectPage(page: HelpPage) {
        val shown = if (page.available) page else HelpPage.OVERVIEW
        navigation.selected = shown
        renderPage(shown)
    }

    fun pageTitles(): List<String> = HelpPage.shown.map { it.title }

    private fun renderPage(help: HelpPage) {
        selectedPage = help
        val content = HelpCatalog.content(help)
        val column = page.column
        column.removeAll()
        column.add(ToolPage.title(help.title), gapAfter = 6)
        column.add(WrapText(content.summary, UiKit.font(15f), Palette.FG_2, 1.55f, ToolPage.MAX_WIDTH), gapAfter = 20)
        // The author, 2026-12-19: Help > Detect opens the intro video again
        if (help == HelpPage.DETECT) onDetectIntro?.let { open ->
            column.add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                isOpaque = false
                add(UiButton(tr("help.detect.intro"), Material2MZ.PLAY_CIRCLE_OUTLINE, UiButton.Kind.LIME_OUTLINE).apply {
                    name = "help-detect-intro"
                    addActionListener { open() }
                })
            }, gapAfter = 20)
        }

        section(column, tr("help.section.workflow"), Material2MZ.TIMELINE, content.workflow.mapIndexed { index, step ->
            LeadRow(StepNumber(index + 1), bodyText(step), 26, 10, Insets(6, 0, 6, 0))
        })
        section(column, tr("help.section.actions"), Material2MZ.TOUCH_APP, content.actions.map { action ->
            LeadRow(bulletIcon(Material2AL.CHEVRON_RIGHT, Palette.FG_3), bodyText(action), 18, 8, Insets(5, 0, 5, 0))
        })
        section(column, tr("help.section.notes"), Material2AL.LIGHTBULB, content.goodToKnow.map { fact ->
            LeadRow(bulletIcon(Material2AL.INFO, Palette.SAGE), bodyText(fact), 18, 8, Insets(5, 0, 5, 0))
        })
        if (content.shortcuts.isNotEmpty()) {
            section(column, tr("help.section.shortcuts"), Material2AL.KEYBOARD, listOf(shortcutTable(content.shortcuts)))
        }
        onTellUs?.let { column.add(tellUsRow(it)) }

        page.revalidate()
        page.repaint()
        SwingUtilities.invokeLater { scroll.verticalScrollBar.value = 0 }
    }

    /** A caption and its rows. An empty section does not show. */
    private fun section(column: Stack, caption: String, ikon: Ikon, rows: List<JComponent>) {
        if (rows.isEmpty()) return
        column.add(ToolPage.caption(caption, ikon), gapAfter = 8)
        rows.forEachIndexed { index, row -> column.add(row, gapAfter = if (index == rows.lastIndex) 22 else 2) }
    }

    /** The last line of each page: "Is something not clear? Tell us." The link opens the feedback form. */
    private fun tellUsRow(onClick: () -> Unit): JComponent = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
        name = "help-tell-us-row"
        isOpaque = false
        (layout as FlowLayout).alignOnBaseline = true
        add(FullTextLabel(tr("help.notClear")).apply {
            font = UiKit.font(14f)
            foreground = Palette.FG_2
        })
        add(UiButton(tr("help.tellUs"), kind = UiButton.Kind.GHOST, fontSize = 14f).apply {
            name = "help-tell-us"
            toolTipText = tr("help.tellUs.tooltip")
            addActionListener { onClick() }
        })
    }

    private fun bodyText(text: String) = WrapText(text, UiKit.font(14f), Palette.FG, 1.5f, ToolPage.MAX_WIDTH - 40)

    private fun bulletIcon(ikon: Ikon, color: Color): JComponent = JLabel(UiKit.icon(ikon, 16, color)).apply {
        preferredSize = Dimension(18, 21)
        verticalAlignment = JLabel.CENTER
    }

    /** The shortcuts in a card: the keys on the left, the action on the right. */
    private fun shortcutTable(shortcuts: List<HelpShortcut>): JComponent = ToolCard(Insets(1, 1, 1, 1), 0).apply {
        shortcuts.forEachIndexed { index, shortcut ->
            val keys = JPanel(FlowLayout(FlowLayout.LEFT, 3, 0)).apply {
                isOpaque = false
                shortcut.keys.forEach { add(KeyChip(it, KEY_STYLE)) }
                preferredSize = Dimension(150, KEY_STYLE.height)
            }
            val row = LeadRow(keys, bodyText(shortcut.action), 150, 12, Insets(8, 12, 8, 12))
            add(if (index == 0) row else RowLine(row))
        }
    }

    /** A row with a line at the top, between two rows of the shortcut table. */
    private class RowLine(private val row: LeadRow) : JPanel(BorderLayout()), HeightForWidth {
        init {
            isOpaque = false
            add(row, BorderLayout.CENTER)
        }

        override fun heightForWidth(width: Int) = row.heightForWidth(width)

        override fun paintComponent(g: Graphics) {
            g.color = Palette.LINE
            g.fillRect(0, 0, width, 1)
        }
    }

    /** The number of a workflow step in a lime circle. */
    private class StepNumber(private val number: Int) : JComponent() {
        override fun getPreferredSize() = Dimension(22, 22)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = Palette.LIME_TINT
                g2.fill(Ellipse2D.Double(0.0, 0.0, 22.0, 22.0))
                g2.color = Palette.LIME_LINE
                g2.draw(Ellipse2D.Double(0.5, 0.5, 21.0, 21.0))
                val font = UiKit.font(11.5f, UiKit.Weight.BOLD)
                val text = number.toString()
                UiKit.drawText(g2, text, font, Palette.LIME, (22 - UiKit.textWidth(text, font)) / 2f, 0f, 22f)
            } finally {
                g2.dispose()
            }
        }
    }

    private companion object {
        val KEY_STYLE = KeyChipStyle(fill = Palette.RAISED_2, border = Palette.LINE_3, text = Palette.YELLOW, height = 24, fontSize = 12.5f)

        /** The icons of the sidebar buttons, so the user finds the same tab in the list. */
        fun iconOf(page: HelpPage): Ikon = when (page) {
            HelpPage.OVERVIEW -> Material2AL.HOME
            HelpPage.PROJECTS -> Material2MZ.SOURCE
            HelpPage.DETECT -> Material2AL.INSIGHTS
            HelpPage.POINTS -> Material2MZ.SPORTS_TENNIS
            HelpPage.ADVANCED_SCORING -> Material2AL.FACT_CHECK
            HelpPage.STATISTICS -> Material2AL.BAR_CHART
            HelpPage.COLORS -> Material2AL.COLOR_LENS
            HelpPage.CROP -> Material2AL.CROP_ROTATE
            HelpPage.EXPORT -> Feather.FILM
            HelpPage.SHARE -> Material2AL.IMAGE
        }

        /** The group captions of the sidebar. */
        fun captionOf(page: HelpPage): String? = when (page) {
            HelpPage.DETECT -> tr("nav.group.match")
            HelpPage.COLORS -> tr("nav.group.video")
            HelpPage.EXPORT -> " "
            else -> null
        }
    }
}
