package org.litvin.ui.tabs.points.detect

import java.awt.BorderLayout
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import javax.swing.JComponent
import javax.swing.JPanel
import kotlin.math.max

/**
 * A wizard page that takes the full free height of the window, above the buttons of the step (S6, the user
 * 2026-12-15: all content of each page fits, with no scroll). Its parts that can shrink (the video of the match range
 * step) take the free height, and the parts with a fixed height (the range bar, the play controls) always show.
 *
 * [PageAndActions] sets [offered]: the height that the window gives the page. The page is never lower than
 * [minHeight]. When the window is lower than that, the page scrolls, as other pages do, and the size check of the
 * wizard (WizardScaleSnapshotMain) reports it.
 */
internal class FillPage(content: JComponent, private val minHeight: () -> Int) : JPanel(BorderLayout()) {
    /** The height that the window gives the page, or null before the first layout. */
    var offered: Int? = null

    init {
        isOpaque = false
        add(content, BorderLayout.CENTER)
    }

    /** The lowest height at which all parts of the page show. */
    fun minimumPageHeight(): Int = minHeight()

    override fun getPreferredSize(): Dimension {
        val size = super.getPreferredSize()
        return Dimension(size.width, offered?.let { max(it, minHeight()) } ?: size.height)
    }

    override fun getMinimumSize(): Dimension = Dimension(super.getMinimumSize().width, minHeight())

    internal companion object {
        /** The first shown [FillPage] in [root], or null. */
        fun find(root: Component?): FillPage? = when {
            root == null || !root.isVisible -> null
            root is FillPage -> root
            root is Container -> root.components.firstNotNullOfOrNull(::find)
            else -> null
        }
    }
}
