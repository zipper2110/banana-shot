package org.litvin.ui.tabs.points.ui

import org.litvin.ui.commons.ClickListener
import org.litvin.ui.commons.CommentDialog
import org.litvin.ui.commons.CommentInput
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.applyDarkScrollbar
import org.litvin.ui.tabs.points.CommentDto
import org.litvin.ui.tabs.points.CommentPatch
import org.litvin.ui.tabs.points.PointEventDto
import org.litvin.ui.tabs.points.PointsActions
import org.litvin.ui.tabs.points.PointsViewState
import org.litvin.ui.tabs.points.TimelineEventDto
import org.litvin.ui.tabs.points.detect.ReviewGameMarks
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.Graphics
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JViewport
import javax.swing.ScrollPaneConstants
import javax.swing.Scrollable
import javax.swing.SwingUtilities
import org.litvin.i18n.tr

/**
 * The points table of the side column: one row for each marked point and each comment, in time order.
 * A click on a row selects it and seeks to its start. The pending point is not a row; [PointStartButton] shows it.
 * Each instant replay is a lower sub-row right under its point (B-50). A replay row is not a timeline event: it has no
 * visual index, and a click on it opens the replay editor.
 * The user (2026-12-15, "Game rows on the Points tab"): a [GameRow] comes after the last point of each game (after the
 * replay rows of the point), as in the review window. It is not a timeline event either: the selection, the keys and a
 * click skip it. [scoreChanged] builds the rows again when a new winner or score changes the game ends.
 */
class PointsTableView(
    private val actions: PointsActions,
) : JPanel(BorderLayout()) {

    private val header = TableHeaderRow()
    private val rowsPanel = RowsPanel()
    private val scroll = JScrollPane(rowsPanel).apply {
        border = BorderFactory.createEmptyBorder()
        horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
    }

    private val rows = mutableListOf<TableRow>()

    /** The winner color of a point, or null for a point without a score. */
    var winnerColor: (pointId: String) -> java.awt.Color? = { null }

    /** The game, set and serve marks of a point, or null for a point without marks. */
    internal var pointMarks: (pointId: String) -> PointMarks? = { null }

    /** The pack number, the pack position, and the label of a point row in advanced mode (B-68), or null. */
    internal var pointRowInfo: (pointId: String) -> PointRowInfo? = { null }

    /** The game ends and the set ends of the score, by the id of the last point of the game. */
    internal var gameMarks: () -> Map<String, ReviewGameMarks.Mark> = { emptyMap() }

    /** The name and the color of side 1 or 2, for the game rows. */
    internal var sideName: (Int) -> String = { "" }
    internal var sideColor: (Int) -> java.awt.Color = { Palette.FG }

    /** The game marks of the last rebuild. */
    private var shownMarks: Map<String, ReviewGameMarks.Mark> = emptyMap()
    private var lastState: PointsViewState? = null
    private var hoveredRow: TableRow? = null

    private val hoverListener = object : MouseAdapter() {
        override fun mouseEntered(event: MouseEvent) {
            rowOf(event.component)?.let(::setHovered)
        }

        override fun mouseExited(event: MouseEvent) {
            val row = rowOf(event.component) ?: return
            // The pointer can go from the row into one of its buttons. Keep the hover while it is inside the row.
            SwingUtilities.invokeLater {
                val inside = runCatching {
                    val pointer = MouseInfo.getPointerInfo()?.location ?: return@runCatching false
                    row.isShowing && Rectangle(row.locationOnScreen, row.size).contains(pointer)
                }.getOrDefault(false)
                if (!inside && hoveredRow === row) setHovered(null)
            }
        }
    }

    private val clickListener = ClickListener { event ->
        if (!SwingUtilities.isLeftMouseButton(event)) return@ClickListener
        val row = event.component as? TableRow ?: return@ClickListener
        if (row is GameRow) return@ClickListener
        if (row is ReplayRow) {
            row.open()
            return@ClickListener
        }
        actions.selectByVisualIndex(row.visualIndex)
        actions.seekTo(row.startMs)
    }

    init {
        isOpaque = true
        background = Palette.BG
        add(header, BorderLayout.NORTH)
        add(scroll, BorderLayout.CENTER)
        runCatching { applyDarkScrollbar(scroll, Palette.BG) }
        scroll.verticalScrollBar.unitIncrement = TableRow.HEIGHT
        scroll.verticalScrollBar.addComponentListener(object : ComponentAdapter() {
            override fun componentShown(e: ComponentEvent) = syncHeader()
            override fun componentHidden(e: ComponentEvent) = syncHeader()
            override fun componentResized(e: ComponentEvent) = syncHeader()
        })
    }

    private fun syncHeader() {
        header.scrollBarWidth = if (scroll.verticalScrollBar.isVisible) scroll.verticalScrollBar.width else 0
    }

    fun setState(state: PointsViewState) {
        val previousKeys = lastState?.events.orEmpty().map { it.stableKey }.toSet()
        lastState = state
        val ordered = orderedEvents(state)
        val newIndex = ordered.indexOfLast { it.stableKey !in previousKeys }
            .takeIf { previousKeys.isNotEmpty() && it >= 0 }

        rebuild(state, ordered)
        newIndex?.let { index -> SwingUtilities.invokeLater { scrollToVisualIndex(index) } }
    }

    /**
     * The score changed (a winner, an override, the rules or the names). New game ends build the rows again; else the
     * rows only paint again (the winner strips, the marks and the names).
     */
    fun scoreChanged() {
        val state = lastState
        if (state != null && gameMarks() != shownMarks) rebuild(state, orderedEvents(state)) else repaint()
    }

    fun updateSelection(selectedIndex: Int) {
        lastState = lastState?.copy(selectedVisualIndex = selectedIndex)
        rows.forEach { it.selected = it.visualIndex != TableRow.NO_INDEX && it.visualIndex == selectedIndex }
    }

    /** Scrolls the row into view. An index without a row, such as the pending point, does nothing. */
    fun scrollToVisualIndex(index: Int) {
        val position = rows.indexOfFirst { it.visualIndex == index && index != TableRow.NO_INDEX }
        if (position < 0) return
        // Calculate the rectangle from the row heights. After a rebuild, the new rows have empty bounds until the next
        // layout, and a scroll to an empty rectangle at (0, 0) moves the list to the top.
        rowsPanel.scrollRectToVisible(rowRect(position))
    }

    /** The row of the first marked point, or null when the list has no point or the row is scrolled out of view. */
    fun firstPointRowInView(): JComponent? {
        val position = rows.indexOfFirst { it is PointRow }
        if (position < 0) return null
        // The rectangle comes from the row heights, so it is correct also before the next layout.
        return rows[position].takeIf { scroll.viewport.viewRect.intersects(rowRect(position)) }
    }

    /** The bounds of the row at [position] in the list, from the heights of the rows above it and the pack gaps. */
    private fun rowRect(position: Int): Rectangle =
        Rectangle(0, rowTops()[position], rowsPanel.width.coerceAtLeast(1), rows[position].rowHeight)

    /** The top of each row and, as the last value, the height of all rows. A pack gap comes before some rows (B-68). */
    private fun rowTops(): IntArray {
        val tops = IntArray(rows.size + 1)
        var y = 0
        rows.forEachIndexed { index, row ->
            y += packGapBefore(index)
            tops[index] = y
            y += row.rowHeight
        }
        tops[rows.size] = y
        return tops
    }

    /**
     * The gap before the row at [index]: a pack with two clips or more has a gap before its first row and after its
     * last row (B-68). The replay rows of the last clip stay under it, so the gap comes after them.
     */
    private fun packGapBefore(index: Int): Int {
        if (index == 0) return 0
        val row = rows[index]
        // A game row stays under the last point of its game, as a replay row does.
        if (row is ReplayRow || row is GameRow) return 0
        if (row.packPosition == PackPosition.FIRST) return TableRow.PACK_GAP
        val previous = rows.subList(0, index).lastOrNull { it !is ReplayRow && it !is GameRow } ?: return 0
        return if (previous.packPosition == PackPosition.LAST) TableRow.PACK_GAP else 0
    }

    internal fun visibleTitles(): List<String> = rows.map { it.title }

    internal fun visibleText(): String = rows.joinToString("\n") {
        when (it) {
            is CommentRow -> it.comment.text
            is PointRow -> it.point.label.orEmpty()
            else -> ""
        }
    }

    /** The labels of the point rows in advanced mode (B-68), or null for a row with no label. */
    internal fun visibleLabels(): List<String?> = rows.filterIsInstance<PointRow>().map { it.labelText }

    /** Title of the selected row, or null when no row shows the selected state. */
    internal fun selectedTitle(): String? = rows.firstOrNull { it.selected && it.selectable }?.title

    internal fun rowCount(): Int = rows.size

    /** The texts of the game rows, in list order. For the tests. */
    internal fun gameRowTexts(): List<String> = rows.filterIsInstance<GameRow>().map { it.title }

    /** The titles of the point rows and the game rows ("#3", "Game · Dima 1–0"), in list order. For the tests. */
    internal fun pointAndGameTitles(): List<String> = rows.filter { it is PointRow || it is GameRow }.map { it.title }

    private fun rebuild(state: PointsViewState, ordered: List<TimelineEventDto>) {
        rowsPanel.removeAll()
        rows.clear()
        hoveredRow = null
        val marks = gameMarks()
        shownMarks = marks

        var pointNumber = 0
        ordered.forEachIndexed { visualIndex, event ->
            val row = when (event) {
                is PointEventDto -> {
                    pointNumber++
                    // In advanced mode, the numbers go over the packs and the W clips (B-68).
                    val number = pointRowInfo(event.point.id)?.number ?: pointNumber
                    PointRow(
                        visualIndex = visualIndex,
                        number = number,
                        point = event.point,
                        stripColor = { winnerColor(event.point.id) },
                        marks = { pointMarks(event.point.id) },
                        info = { pointRowInfo(event.point.id) },
                        onToggleFavorite = { actions.toggleFavorite(event.point.id) },
                        onEdit = { EditPointDialog.show(this, event.point, number, actions) },
                        onDelete = {
                            actions.selectByVisualIndex(visualIndex)
                            actions.deletePoint(event.point.id)
                        },
                    )
                }
                is CommentDto -> CommentRow(
                    visualIndex = visualIndex,
                    comment = event,
                    onEdit = { editComment(event) },
                    onDelete = { actions.deleteComment(event.id) },
                )
            }
            add(row, selected = visualIndex == state.selectedVisualIndex)
            if (event is PointEventDto) {
                val point = event.point
                point.replays.forEach { replay ->
                    add(
                        ReplayRow(
                            pointId = point.id,
                            replay = replay,
                            pointEndMs = point.endMs ?: point.startMs,
                            onOpen = { actions.openReplays(point.id, replay.index) },
                            onDelete = { actions.deleteReplay(point.id, replay.index) },
                            onMove = { delta -> actions.moveReplay(point.id, replay.index, delta) },
                            isFirst = replay.index == 0,
                            isLast = replay.index == point.replays.lastIndex,
                        ),
                        selected = false,
                    )
                }
                marks[point.id]?.let { mark ->
                    add(GameRow(point.id, mark, point.endMs ?: point.startMs, { side -> sideName(side) }, { side -> sideColor(side) }), selected = false)
                }
            }
        }
        rowsPanel.revalidate()
        rowsPanel.repaint()
        // A click on a star rebuilds the rows. The pointer stays on the new row, but Swing sends no enter event.
        SwingUtilities.invokeLater(::restoreHover)
    }

    private fun add(row: TableRow, selected: Boolean) {
        row.selected = selected
        row.addMouseListener(hoverListener)
        row.addMouseListener(clickListener)
        row.components.forEach { it.addMouseListener(hoverListener) }
        rows += row
        rowsPanel.add(row)
    }

    private fun editComment(comment: CommentDto) {
        val current = CommentInput(
            comment.startMs, comment.durationMs, comment.text, comment.colorHex, comment.style, comment.sizePercent,
            comment.opacityPercent, comment.rotationDeg, comment.animation,
        )
        CommentDialog.showEdit(this, "points", comment.id, current, onPreview = { actions.previewComment(comment.id, it) }) { saved ->
            // The style, the size, and the opacity are in the patch only when the user changed them,
            // so that the panel remembers only a new choice.
            val style = saved.style.takeIf { it != comment.style }
            val size = saved.sizePercent.takeIf { it != comment.sizePercent }
            val opacity = saved.opacityPercent.takeIf { it != comment.opacityPercent }
            val animation = saved.animation.takeIf { it != comment.animation }
            val patch = CommentPatch(saved.startMs, saved.durationMs, saved.text, saved.colorHex, style, size, opacity, saved.rotationDeg)
                .copy(animation = animation)
            actions.editComment(comment.id, patch)
        }
    }

    private fun restoreHover() {
        val pointer = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: return
        if (!rowsPanel.isShowing) return
        val local = pointer.location.also { SwingUtilities.convertPointFromScreen(it, rowsPanel) }
        if (!rowsPanel.visibleRect.contains(local)) return
        setHovered(rows.firstOrNull { it.bounds.contains(local) })
    }

    private fun setHovered(row: TableRow?) {
        if (hoveredRow === row) return
        hoveredRow?.hovered = false
        hoveredRow = row
        row?.hovered = true
    }

    private fun rowOf(component: Component): TableRow? =
        component as? TableRow ?: SwingUtilities.getAncestorOfClass(TableRow::class.java, component) as? TableRow

    private fun orderedEvents(state: PointsViewState): List<TimelineEventDto> =
        state.events.sortedWith(compareBy<TimelineEventDto> { it.startMs }.thenBy { it.stableKey })

    /** The rows, one under the other. It follows the viewport width and shows the empty text without rows. */
    private inner class RowsPanel : JPanel(null), Scrollable {
        init {
            isOpaque = true
            background = Palette.BG
        }

        override fun doLayout() {
            val tops = rowTops()
            rows.forEachIndexed { index, row -> row.setBounds(0, tops[index], width, row.rowHeight) }
        }

        override fun getPreferredSize(): Dimension {
            val viewportWidth = (parent as? JViewport)?.width ?: 0
            return Dimension(viewportWidth, if (componentCount == 0) EMPTY_HEIGHT else rowTops()[rows.size])
        }

        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            // A change of the score can change the packs without a rebuild of the rows. Then the gaps move (B-68).
            val tops = rowTops()
            if (rows.indices.any { rows[it].y != tops[it] }) {
                revalidate()
                repaint()
            }
            if (componentCount > 0) return
            val g2 = UiKit.smooth(g)
            try {
                val font = UiKit.font(13f)
                UiKit.drawText(g2, EMPTY_TEXT, font, Palette.FG_3, (width - UiKit.textWidth(EMPTY_TEXT, font)) / 2f, 28f, 18f)
            } finally {
                g2.dispose()
            }
        }

        override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
        override fun getScrollableUnitIncrement(visibleRect: Rectangle, orientation: Int, direction: Int) = TableRow.HEIGHT
        override fun getScrollableBlockIncrement(visibleRect: Rectangle, orientation: Int, direction: Int) = visibleRect.height
        override fun getScrollableTracksViewportWidth() = true
        override fun getScrollableTracksViewportHeight() = false
    }

    private companion object {
        val EMPTY_TEXT: String get() = tr("points.empty")
        const val EMPTY_HEIGHT = 80
    }
}
