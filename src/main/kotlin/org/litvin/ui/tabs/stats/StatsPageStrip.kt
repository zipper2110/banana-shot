package org.litvin.ui.tabs.stats

import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.ScoreboardSceneImage
import org.litvin.ui.commons.UiKit
import java.awt.BasicStroke
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Rectangle
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent

/**
 * The small pictures of all card pages above the preview (the build spec of S7, "Page pictures"): one line of 4 to
 * [MAX_COLUMNS] columns (more pages make more lines), 16 : 9,
 * the page number at the bottom left. The shown page has a lime edge. A click shows that page in the preview.
 * Only the tab with the Advanced numbers shows the strip.
 */
internal class StatsPageStrip(private val preview: StatsCardPreview, onPage: (Int) -> Unit) : JComponent() {
    init {
        name = "stats-page-strip"
        isVisible = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                val index = (0 until preview.pages.size).firstOrNull { cell(it, width).contains(e.point) } ?: return
                onPage(index)
            }
        })
    }

    /** The columns: as many as the pages, from 4 to [MAX_COLUMNS], so that 5 or 6 pages stay on one line (S7). */
    private val columns: Int get() = preview.pages.size.coerceIn(COLUMNS, MAX_COLUMNS)

    /** The height of the strip at [width]. */
    fun heightAt(width: Int): Int {
        val count = preview.pages.size
        if (count <= 1) return 0
        val lines = (count + columns - 1) / columns
        return lines * cellHeight(width) + (lines - 1) * GAP
    }

    private fun cellWidth(width: Int) = ((width - (columns - 1) * GAP) / columns).coerceAtLeast(1)

    private fun cellHeight(width: Int) = cellWidth(width) * 9 / 16

    private fun cell(index: Int, width: Int): Rectangle {
        val w = cellWidth(width)
        val h = cellHeight(width)
        return Rectangle((index % columns) * (w + GAP), (index / columns) * (h + GAP), w, h)
    }

    override fun getPreferredSize() = Dimension(width, heightAt(width))

    override fun paintComponent(g: Graphics) {
        val pages = preview.pages
        if (pages.size <= 1) return
        val g2 = UiKit.smooth(g)
        try {
            pages.forEachIndexed { index, scene ->
                val r = cell(index, width)
                val shape = RoundRectangle2D.Double(r.x + 0.5, r.y + 0.5, r.width - 1.0, r.height - 1.0, RADIUS, RADIUS)
                val clip = g2.clip
                g2.clip(shape)
                g2.color = Palette.COURT_HARD_SURROUND
                g2.fill(r)
                ScoreboardSceneImage.draw(g2, scene, r.x.toDouble() + (r.width - r.height * scene.width / scene.height) / 2, r.y.toDouble(),
                    r.height / scene.height)
                // The page number at the bottom left
                val label = (index + 1).toString()
                val font = UiKit.font(10.5f, UiKit.Weight.SEMIBOLD)
                val labelWidth = UiKit.textWidth(label, font) + 8
                g2.color = Palette.SCRIM
                g2.fill(Rectangle2D.Double(r.x.toDouble(), r.y + r.height - 15.0, labelWidth.toDouble(), 15.0))
                UiKit.drawText(g2, label, font, Palette.COURT_TEXT, r.x + 4f, r.y + r.height - 15f, 15f)
                g2.clip = clip
                val shown = index == preview.page
                g2.color = if (shown) Palette.LIME else Palette.LINE_2
                g2.stroke = BasicStroke(if (shown) 2f else 1f)
                g2.draw(shape)
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val COLUMNS = 4
        const val MAX_COLUMNS = 6
        const val GAP = 8
        const val RADIUS = 4.0
    }
}
