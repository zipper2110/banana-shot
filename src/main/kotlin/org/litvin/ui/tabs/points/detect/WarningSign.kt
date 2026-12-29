package org.litvin.ui.tabs.points.detect

import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D

/**
 * The warning triangle with "!" of a point row (the user, 2026-12-27; design/review-warning-row, look A). The "!" is a
 * bar and a dot, not a letter. The tip, the bar and the dot have the same axis, in the middle of [WIDTH]: before, the tip
 * was on a whole pixel (6 of 13) and the letter was 0.6 px right of it, 1.4 screen pixels at the scale 2.5.
 */
internal object WarningSign {
    const val WIDTH = 15
    const val HEIGHT = 14

    /** Paints the sign with its left side at [x] and its middle at [midY]: the triangle in [fill], the "!" in [ink]. */
    fun paint(g2: Graphics2D, x: Double, midY: Double, fill: Color, ink: Color) {
        val axis = x + WIDTH / 2.0
        val top = midY - HEIGHT / 2.0
        g2.color = fill
        g2.fill(Path2D.Double().apply {
            moveTo(axis, top + 0.5)
            lineTo(axis + HALF_BASE, top + 13.5)
            lineTo(axis - HALF_BASE, top + 13.5)
            closePath()
        })
        g2.color = ink
        g2.fill(Rectangle2D.Double(axis - 0.75, top + 5, 1.5, 4.0))
        g2.fill(Ellipse2D.Double(axis - 0.9, top + 10.3, 1.8, 1.8))
    }

    private const val HALF_BASE = 7.25
}
