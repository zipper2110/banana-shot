package org.litvin.ui.commons

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import javax.swing.Icon

/**
 * The icon of the Detect tab (the author, 2026-12-19, option A): the laptop of step 1 of the detection, with 3 point
 * marks under the video and the scan line. It is drawn on the 24-unit grid of the Material icons of the other sidebar
 * buttons (2-unit lines and filled parts), at [size] px in [color].
 */
internal class DetectIcon(private val size: Int, val color: Color) : Icon {
    override fun getIconWidth() = size
    override fun getIconHeight() = size

    /** The same icon in [other] color, for example grey for a locked button. */
    fun withColor(other: Color) = DetectIcon(size, other)

    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g2.translate(x, y)
            g2.scale(size / GRID, size / GRID)
            g2.color = color
            g2.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            // The screen
            g2.draw(RoundRectangle2D.Double(4.0, 5.0, 16.0, 11.0, 2.0, 2.0))
            // The 3 points under the video, as the lit marks of the step 1 picture
            bar(g2, 6.5, 11.5, 3.0)
            bar(g2, 10.5, 11.5, 2.0)
            bar(g2, 13.5, 11.5, 4.0)
            // The scan line of the picture
            g2.fill(RoundRectangle2D.Double(11.2, 7.2, 1.2, 3.0, 0.8, 0.8))
            // The base
            g2.fill(Path2D.Double().apply { moveTo(1.5, 18.0); lineTo(22.5, 18.0); lineTo(21.0, 20.5); lineTo(3.0, 20.5); closePath() })
        } finally {
            g2.dispose()
        }
    }

    private fun bar(g: Graphics2D, x: Double, y: Double, w: Double) = g.fill(RoundRectangle2D.Double(x, y, w, 2.2, 1.2, 1.2))

    private companion object {
        const val GRID = 24.0
    }
}
