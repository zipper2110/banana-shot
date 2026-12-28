package org.litvin.ui.tabs.projects.components

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.ui.UiStyles
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.ToolTipManager
import kotlin.math.ceil
import org.litvin.ui.commons.Palette
import org.litvin.i18n.tr

/**
 * The "New project" block of the start panel: the workflow of the app in short steps, and the "Import new match" button.
 * The steps come from the Overview help page. Each step shows the tab where the user does it.
 */
internal class NewProjectBlock(contentWidth: Int, onImportNewMatch: () -> Unit) : JPanel() {
    val importButton: JButton = ProjectsButton(tr("projects.import"), Material2AL.ADD, ProjectsButton.Kind.LIME, 38, 13f).apply {
        name = "projects-import-match"
        toolTipText = tr("projects.import.tooltip")
        stretch = true
        alignmentX = Component.LEFT_ALIGNMENT
        addActionListener { onImportNewMatch() }
    }

    init {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        alignmentX = Component.LEFT_ALIGNMENT
        border = BorderFactory.createEmptyBorder(PADDING, PADDING, PADDING, PADDING)
        val innerWidth = contentWidth - 2 * PADDING
        add(WrapLabel(tr("projects.workflow.intro"), ProjectsUi.font(12f), Palette.FG_2, innerWidth, 1.4f))
        add(Gap(0, 10).leftAligned())
        add(WorkflowSteps(innerWidth))
        add(Gap(0, 14).leftAligned())
        add(importButton)
    }

    override fun getMaximumSize(): Dimension = Dimension(Int.MAX_VALUE, preferredSize.height)

    override fun paintComponent(g: Graphics) {
        val g2 = ProjectsUi.smooth(g)
        try {
            ProjectsUi.paintBox(g2, 0, 0, width, height, 8, Palette.INSET, Palette.LINE)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        // The 14 px padding of the design and the 1 px border.
        const val PADDING = 15
    }
}

/** One step of the workflow: the text and the tabs where the user does the step. */
private data class WorkflowStep(val text: String, val chips: List<Pair<String, Icon>>)

/** A tab name with the icon of its sidebar button, the `.chip` element of the design. */
private object Chips {
    const val HEIGHT = 20
    private const val ICON = 13
    private val chipFont = ProjectsUi.font(10.5f)

    fun width(label: String): Int = 6 + ICON + 3 + ceil(ProjectsUi.textWidth(label, chipFont)).toInt() + 7

    fun paint(g2: Graphics2D, c: Component, label: String, icon: Icon, x: Int, y: Int, highlighted: Boolean) {
        val w = width(label)
        ProjectsUi.paintBox(
            g2, x, y, w, HEIGHT, 4, Palette.OVERLAY,
            if (highlighted) Palette.LIME_LINE else Palette.TRACK,
        )
        icon.paintIcon(c, g2, x + 6, y + (HEIGHT - icon.iconHeight) / 2)
        ProjectsUi.drawText(
            g2, label, chipFont, if (highlighted) Palette.FG else Palette.FG_2,
            (x + 6 + ICON + 3).toFloat(), y.toFloat(), HEIGHT.toFloat(),
        )
    }
}

/**
 * The numbered steps with a line that joins the numbers. The first step is the step of this tab, so it is lime.
 * The last step is optional: it has a dashed circle and its tabs on a separate line.
 * A text that does not fit before its tab name goes to a second line, and its row is taller. The fonts of macOS are
 * wider than the fonts of Windows, so the same text can have one line on Windows and two lines on macOS.
 */
private class WorkflowSteps(private val contentWidth: Int) : JComponent() {
    private val steps = listOf(
        WorkflowStep(tr("projects.workflow.import"), listOf(tr("nav.projects") to UiStyles.folderIcon(13))),
        WorkflowStep(tr("projects.workflow.mark"), listOf(tr("nav.points") to UiStyles.pointsIcon(13))),
        WorkflowStep(tr("projects.workflow.score"), listOf(tr("nav.points") to UiStyles.pointsIcon(13))),
        WorkflowStep(tr("projects.workflow.review"), listOf(tr("nav.stats") to UiStyles.statsIcon(13))),
        WorkflowStep(tr("projects.workflow.export"), listOf(tr("nav.export") to UiStyles.exportIcon(13))),
        WorkflowStep(tr("projects.workflow.thumbnail"), listOf(tr("nav.thumbnail") to UiStyles.thumbnailIcon(13))),
    )
    private val optional = WorkflowStep(
        tr("projects.workflow.tune"),
        listOf(tr("tab.adjust") to UiStyles.cropRotateIcon(13)),
    )
    private val stepFont = ProjectsUi.font(12.5f)
    private val numberFont = ProjectsUi.font(11f, ProjectsUi.Weight.BOLD)
    private val scheduleIcon = ProjectsUi.icon(Material2OutlinedMZ.SCHEDULE, 13, Palette.FG_3)

    /** The text lines of each step. The width leaves room for the scroll bar, so the lines do not change when it shows. */
    private val stepLines = steps.map { textLines(it.text, chipsWidth(it) + TEXT_GAP) }
    private val optionalNote = tr("projects.workflow.optional")

    /** The lines of the optional step. The last one is the note "(optional)" when it does not fit after the text. */
    private val optionalLines = textLines(optional.text, 0)
    private val noteFits = optionalLines.size == 1 &&
        ProjectsUi.textWidth("${optional.text} $optionalNote", stepFont) <= textRoom(0)
    private val optionalRow = rowHeight(optionalLines.size + if (noteFits) 0 else 1)

    private val optionalTop = stepLines.sumOf { rowHeight(it.size) } + 4

    init {
        alignmentX = Component.LEFT_ALIGNMENT
        name = "projects-workflow"
        ToolTipManager.sharedInstance().registerComponent(this)
    }

    override fun getPreferredSize() = Dimension(contentWidth, optionalTop + optionalRow + 5 + Chips.HEIGHT)
    override fun getMinimumSize() = preferredSize
    override fun getMaximumSize() = Dimension(Int.MAX_VALUE, preferredSize.height)

    override fun getToolTipText(event: MouseEvent): String? =
        if (event.y >= optionalTop) tr("projects.workflow.tune.tooltip") else null

    override fun paintComponent(g: Graphics) {
        val g2 = ProjectsUi.smooth(g)
        try {
            val textX = TEXT_X.toFloat()
            // The line that joins the step numbers. The circles paint over it.
            g2.color = Palette.TRACK
            g2.fillRect(CIRCLE / 2 - 1, ROW / 2, 1, optionalTop + optionalRow / 2 - ROW / 2)
            var top = 0
            steps.forEachIndexed { index, step ->
                val lines = stepLines[index]
                val rowHeight = rowHeight(lines.size)
                val here = index == 0
                val circleY = top + (rowHeight - CIRCLE) / 2
                g2.color = if (here) Palette.LIME_FILL else Palette.LINE
                g2.fillOval(0, circleY, CIRCLE, CIRCLE)
                val number = (index + 1).toString()
                val numberX = (CIRCLE - ProjectsUi.textWidth(number, numberFont)) / 2f
                ProjectsUi.drawText(
                    g2, number, numberFont, if (here) Palette.ON_LIME else Palette.FG,
                    numberX, circleY.toFloat(), CIRCLE.toFloat(),
                )
                val chipsWidth = chipsWidth(step)
                val chipY = top + (rowHeight - Chips.HEIGHT) / 2
                paintChips(g2, step, width - chipsWidth, chipY, here)
                paintLines(g2, lines, Palette.FG, top, rowHeight)
                top += rowHeight
            }
            // The optional step: a dashed circle with a clock, the text, and its tabs on a separate line.
            top = optionalTop
            val circleY = top + (optionalRow - CIRCLE) / 2
            g2.color = Palette.INSET
            g2.fillOval(0, circleY, CIRCLE, CIRCLE)
            g2.color = Palette.HOVER_LINE
            g2.stroke = BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(2.5f, 2f), 0f)
            g2.drawOval(0, circleY, CIRCLE - 1, CIRCLE - 1)
            scheduleIcon.paintIcon(this, g2, (CIRCLE - scheduleIcon.iconWidth) / 2, circleY + (CIRCLE - scheduleIcon.iconHeight) / 2)
            if (noteFits) {
                paintLines(g2, optionalLines, Palette.FG_2, top, optionalRow)
                val noteX = textX + ProjectsUi.textWidth(optional.text, stepFont)
                ProjectsUi.drawText(g2, " $optionalNote", stepFont, Palette.FG_3, noteX, top.toFloat(), optionalRow.toFloat())
            } else {
                paintLines(g2, optionalLines, Palette.FG_2, top, optionalRow - LINE)
                val noteTop = top + (optionalRow + (optionalLines.size - 1) * LINE) / 2f
                ProjectsUi.drawText(g2, optionalNote, stepFont, Palette.FG_3, textX, noteTop, LINE.toFloat())
            }
            paintChips(g2, optional, TEXT_X, top + optionalRow + 5, false)
        } finally {
            g2.dispose()
        }
    }

    /** The width for a text that has [taken] pixels of other parts at its right. */
    private fun textRoom(taken: Int): Float = (contentWidth - SCROLL_BAR - TEXT_X - taken).toFloat()

    private fun textLines(text: String, taken: Int): List<String> = ProjectsUi.wrapWords(text, stepFont, textRoom(taken))

    /** A row with two lines is only a little taller, so that the Import button stays visible in a low window. */
    private fun rowHeight(lines: Int): Int = maxOf(ROW, lines * LINE + LINES_PAD)

    /** Paints [lines] at the text column, centered in the row from [top] with [height]. */
    private fun paintLines(g2: Graphics2D, lines: List<String>, color: Color, top: Int, height: Int) {
        val first = top + (height - lines.size * LINE) / 2f
        lines.forEachIndexed { index, line ->
            ProjectsUi.drawText(g2, line, stepFont, color, TEXT_X.toFloat(), first + index * LINE, LINE.toFloat())
        }
    }

    private fun chipsWidth(step: WorkflowStep): Int =
        step.chips.sumOf { Chips.width(it.first) } + (step.chips.size - 1) * CHIP_GAP

    private fun paintChips(g2: Graphics2D, step: WorkflowStep, startX: Int, y: Int, highlighted: Boolean) {
        var x = startX
        step.chips.forEach { (label, icon) ->
            Chips.paint(g2, this, label, icon, x, y, highlighted)
            x += Chips.width(label) + CHIP_GAP
        }
    }

    private companion object {
        /** The height of a row with one line of text, the height of a line, and the space around two or more lines. */
        const val ROW = 30
        const val LINE = 15
        const val LINES_PAD = 6
        const val CIRCLE = 22
        const val CHIP_GAP = 4
        const val TEXT_X = CIRCLE + 10
        const val TEXT_GAP = 10

        /** The width of the scroll bar of the start panel. It shows when the window is low. */
        const val SCROLL_BAR = 10
    }
}
