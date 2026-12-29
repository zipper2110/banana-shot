package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.TexturePaint
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.swing.JComponent

/**
 * .clipdia of the mockup: a bar (34 px, --inset, --line-2, radius 6) with the time before the rally, the rally (lime)
 * and the time after it, and the captions "Clip start" and "Clip end" (11 px, --fg-3) under it, 6 px apart. A time
 * part is 9 % of the bar for each second, with lime stripes (135 degrees, 6 px each) and its time (11.5 px, 600, lime).
 * A time that does not fit on its part goes on the rally next to it (see [labelPlace]).
 */
internal class ClipDiagram(private val pads: () -> Pair<Int, Int>) : JComponent() {
    init {
        name = "detect-clip-diagram"
    }

    override fun getPreferredSize() = Dimension(300, HEIGHT)

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val (before, after) = pads()
            val w = width.toFloat()
            val bar = RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, TRACK - 1f, 12f, 12f)
            g2.color = Palette.INSET
            g2.fill(bar)
            val clip = g2.clip
            g2.clip(bar)
            val bw = w * before / 1000f * 0.09f
            val aw = w * after / 1000f * 0.09f
            if (bw > 0) pad(g2, 0f, bw)
            if (aw > 0) pad(g2, w - aw, aw)
            g2.color = Palette.LIME_FILL
            g2.fill(java.awt.geom.Rectangle2D.Float(bw, 0f, w - bw - aw, TRACK.toFloat()))
            val rally = tr("detect.players.clip.rally")
            val rallyFont = UiKit.font(12f, UiKit.Weight.BOLD)
            val rallyW = UiKit.textWidth(rally, rallyFont)
            val rallyX = bw + (w - bw - aw - rallyW) / 2f
            UiKit.drawText(g2, rally, rallyFont, Palette.ON_LIME, rallyX, 0f, TRACK.toFloat())
            val timeFont = UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)
            if (bw > 0) time(g2, before, timeFont, labelPlace(0f, bw, true, rallyX, rallyX + rallyW, before.timeWidth(timeFont)))
            if (aw > 0) time(g2, after, timeFont, labelPlace(w - aw, aw, false, rallyX, rallyX + rallyW, after.timeWidth(timeFont)))
            g2.clip = clip
            g2.color = Palette.LINE_2
            g2.draw(bar)
            val capFont = UiKit.font(11f)
            val start = tr("detect.players.clip.start")
            val end = tr("detect.players.clip.end")
            UiKit.drawText(g2, start, capFont, Palette.FG_3, 0f, (TRACK + GAP).toFloat(), CAPTION.toFloat())
            UiKit.drawText(g2, end, capFont, Palette.FG_3, w - UiKit.textWidth(end, capFont), (TRACK + GAP).toFloat(), CAPTION.toFloat())
        } finally {
            g2.dispose()
        }
    }

    private fun pad(g2: Graphics2D, x: Float, w: Float) {
        g2.paint = stripes()
        g2.fill(java.awt.geom.Rectangle2D.Float(x, 0f, w, TRACK.toFloat()))
    }

    private fun Int.timeWidth(font: java.awt.Font) = UiKit.textWidth(WizardTexts.seconds(this / 1000.0), font)

    /** The time of a part at [place]: lime on the stripes, dark on the lime rally. No place: no time. */
    private fun time(g2: Graphics2D, ms: Int, font: java.awt.Font, place: LabelPlace?) {
        if (place == null) return
        UiKit.drawText(g2, WizardTexts.seconds(ms / 1000.0), font, if (place.inside) Palette.LIME else Palette.ON_LIME,
            place.x, 0f, TRACK.toFloat())
    }

    /** Where a time label goes: its left edge, and if it is on its part (true) or on the rally next to it. */
    internal data class LabelPlace(val x: Float, val inside: Boolean)

    /** repeating-linear-gradient(135deg, --lime-tint-2 0 6px, --lime-tint 6px 12px): a tile of 2 stripes. */
    private fun stripes(): TexturePaint {
        val period = 12.0 * Math.sqrt(2.0)
        val size = Math.round(period).toInt().coerceAtLeast(1)
        val tile = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = tile.createGraphics()
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Palette.withAlpha(Palette.LIME, 20)
            g.fillRect(0, 0, size, size)
            g.color = Palette.withAlpha(Palette.LIME, 33)
            val s = size.toDouble()
            // The bands go from the bottom left to the top right ("/"), across the 135 degree direction
            for (k in 0..2) {
                val o = k * s
                g.fill(java.awt.geom.Path2D.Double().apply {
                    moveTo(o, 0.0); lineTo(o + s / 2, 0.0); lineTo(o + s / 2 - s, s); lineTo(o - s, s); closePath()
                })
            }
        } finally {
            g.dispose()
        }
        return TexturePaint(tile, java.awt.geom.Rectangle2D.Double(0.0, 0.0, size.toDouble(), size.toDouble()))
    }

    companion object {
        /** The free space between a time label and the edge of its part, or the rally text. */
        const val LABEL_PAD = 4f

        /**
         * S3 (2026-12-23): a short part (0.5 s is about 4.5 % of the bar) is narrower than its time ("0,5 с"), so the
         * time was cut off. The time goes on its part ([partX], [partW]) when it fits. Else it goes on the rally next
         * to the part ([before]: the part is on the left), when it does not touch the rally text ([rallyLeft] to
         * [rallyRight]). Else the bar shows no time; the field above shows the value.
         */
        internal fun labelPlace(partX: Float, partW: Float, before: Boolean, rallyLeft: Float, rallyRight: Float, textW: Float): LabelPlace? {
            if (textW + 2 * LABEL_PAD <= partW) return LabelPlace(partX + (partW - textW) / 2f, true)
            return if (before) {
                val x = partX + partW + LABEL_PAD
                LabelPlace(x, false).takeIf { x + textW + LABEL_PAD <= rallyLeft }
            } else {
                val x = partX - LABEL_PAD - textW
                LabelPlace(x, false).takeIf { x - LABEL_PAD >= rallyRight }
            }
        }

        const val TRACK = 34
        const val GAP = 6
        const val CAPTION = 16
        const val HEIGHT = TRACK + GAP + CAPTION
    }
}

/**
 * .btn-start of step 3 (option B): the lime Start button with the run time in it, so that the user sees the cost of the
 * click on the button. The play icon (24 px), then 2 lines: the text (14 px, 600) and [estimate] with a clock icon
 * (11.5 px, 500, --on-lime-muted). At least 48 px high, padding 6 22 6 16. With no estimate it has one line.
 */
internal class StartButton(text: String) : javax.swing.JButton(text) {
    /** The run time ("about 6 min"), or an empty text. */
    var estimate: String = ""
        set(value) {
            if (field == value) return
            field = value
            revalidate()
            repaint()
        }

    init {
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        isOpaque = false
        isRolloverEnabled = true
        cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
    }

    private val mainFont get() = UiKit.font(14f, UiKit.Weight.SEMIBOLD)
    // keep: no 500 weight in the font (Q-F); the regular weight
    private val smallFont get() = UiKit.font(11.5f)

    private fun linesWidth(): Float = maxOf(
        UiKit.textWidth(text, mainFont),
        if (estimate.isEmpty()) 0f else SMALL_ICON + SMALL_GAP + UiKit.textWidth(estimate, smallFont),
    )

    override fun getPreferredSize() = Dimension(PAD_LEFT + ICON + GAP + kotlin.math.ceil(linesWidth()).toInt() + PAD_RIGHT, HEIGHT)
    override fun getMinimumSize() = preferredSize
    override fun getMaximumSize() = preferredSize

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            if (!isEnabled) g2.composite = java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, 0.4f)
            val hover = model.isRollover && isEnabled
            UiKit.paintBox(g2, 0, 0, width, height, 4, if (hover) Palette.LIME_HOVER else Palette.LIME_FILL, null)
            UiKit.icon(org.kordamp.ikonli.material2.Material2OutlinedMZ.PLAY_ARROW, ICON, Palette.ON_LIME)
                .paintIcon(this, g2, PAD_LEFT, (height - ICON) / 2)
            val x = (PAD_LEFT + ICON + GAP).toFloat()
            val mainH = 14f * 1.2f
            if (estimate.isEmpty()) {
                UiKit.drawText(g2, text, mainFont, Palette.ON_LIME, x, 0f, height.toFloat())
            } else {
                val smallH = 11.5f * 1.2f
                val top = (height - mainH - smallH) / 2f
                UiKit.drawText(g2, text, mainFont, Palette.ON_LIME, x, top, mainH)
                // .btn-start:disabled small { color: inherit }
                val muted = if (isEnabled) Palette.ON_LIME_MUTED else Palette.ON_LIME
                UiKit.icon(org.kordamp.ikonli.material2.Material2OutlinedMZ.SCHEDULE, SMALL_ICON, muted)
                    .paintIcon(this, g2, x.toInt(), (top + mainH + (smallH - SMALL_ICON) / 2f).toInt())
                UiKit.drawText(g2, estimate, smallFont, muted, x + SMALL_ICON + SMALL_GAP, top + mainH, smallH)
            }
            if (isFocusOwner) {
                g2.composite = java.awt.AlphaComposite.SrcOver
                UiKit.paintBox(g2, 0, 0, width, height, 4, null, Palette.LIME_LINE)
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val HEIGHT = 48
        const val PAD_LEFT = 16
        const val PAD_RIGHT = 22
        const val ICON = 24
        const val GAP = 7
        const val SMALL_ICON = 13
        const val SMALL_GAP = 4
    }
}

/**
 * The "lively" progress bar of the Detection step (.b4 .bar with i.live): the fill goes from --lime-deep to --lime-fill
 * with moving white stripes and a soft glow, and a pulsing head at its front edge. [thick] is the total bar (16 px, a
 * mark at each 10 %, a 16 px head); else the bar of the step now (8 px, a 10 px head). The glow and the head go out of
 * the bar, so the component has [MARGIN] px around the bar. The bar moves only while it is shown.
 */
internal class LiveBar(componentName: String, private val thick: Boolean) : JComponent() {
    var part: Double? = null
        set(value) {
            field = value
            repaint()
        }

    /** The time of the stripes and the head, or null for the clock (the compare snapshots set it). */
    internal var frozenMs: Long? = null

    private val barHeight get() = if (thick) 16 else 8
    private val head get() = if (thick) 16 else 10
    private val timer = javax.swing.Timer(40) { if (isShowing) repaint() }

    init {
        name = componentName
        isOpaque = false
    }

    override fun getPreferredSize() = Dimension(200, barHeight + 2 * MARGIN)
    override fun getMinimumSize() = Dimension(0, barHeight + 2 * MARGIN)

    override fun addNotify() {
        super.addNotify()
        timer.start()
    }

    override fun removeNotify() {
        timer.stop()
        super.removeNotify()
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val x0 = MARGIN.toFloat()
            val y0 = MARGIN.toFloat()
            val w = (width - 2 * MARGIN).toFloat().coerceAtLeast(1f)
            val h = barHeight.toFloat()
            val r = h
            val track = RoundRectangle2D.Float(x0, y0, w, h, r, r)
            g2.color = Palette.TRACK
            g2.fill(track)
            val clip = g2.clip
            g2.clip(track)
            if (thick) {
                // a thin mark at each 10 % (--line-2)
                g2.color = Palette.LINE_2
                for (k in 1..9) g2.fill(java.awt.geom.Rectangle2D.Float(x0 + w * k / 10f - 1f, y0, 1f, h))
            }
            // box-shadow: inset 0 1px 2px --shade-2
            g2.color = Palette.SHADE_2
            g2.fill(java.awt.geom.Rectangle2D.Float(x0, y0, w, 1f))
            g2.clip = clip
            val p = (part ?: return).coerceIn(0.0, 1.0)
            val fw = (w * p).toFloat()
            if (fw <= 0f) return
            val ms = frozenMs ?: System.currentTimeMillis()
            val fill = RoundRectangle2D.Float(x0, y0, fw.coerceAtLeast(h), h, r, r)
            // box-shadow: 0 0 14px --lime-glow
            for (i in 1..5) {
                g2.color = Palette.withAlpha(Palette.LIME, 14 - 2 * i)
                val e = i * 2.2f
                g2.fill(RoundRectangle2D.Float(x0 - e, y0 - e, fill.width + 2 * e, h + 2 * e, r + 2 * e, r + 2 * e))
            }
            g2.paint = java.awt.GradientPaint(x0, 0f, Palette.DETECT_LIME_DEEP, x0 + fill.width, 0f, Palette.LIME_FILL)
            g2.fill(fill)
            // repeating-linear-gradient(-45deg, transparent 0 7px, rgba(255,255,255,.26) 7px 14px), moving 19.8 px in 0.9 s
            val shift = (ms % 900L) / 900f * STRIPE_PERIOD
            g2.clip(fill)
            g2.color = Palette.withAlpha(Palette.PURE_WHITE, 66)
            // The bands go from the bottom left to the top right ("/")
            var sx = x0 - STRIPE_PERIOD + shift
            while (sx < x0 + fill.width + h) {
                g2.fill(java.awt.geom.Path2D.Float().apply {
                    moveTo(sx + STRIPE_PERIOD / 2f, y0); lineTo(sx + STRIPE_PERIOD, y0)
                    lineTo(sx + STRIPE_PERIOD - h, y0 + h); lineTo(sx + STRIPE_PERIOD / 2f - h, y0 + h); closePath()
                })
                sx += STRIPE_PERIOD
            }
            g2.clip = clip
            // the head: a lime dot with a glow ring that pulses (3 px to 7 px in 1.4 s)
            val phase = (ms % 1400L) / 1400.0
            val pulse = (0.5 - 0.5 * Math.cos(phase * 2 * Math.PI)).toFloat()
            val ring = 3f + 4f * pulse
            val hx = x0 + fill.width
            val hy = y0 + h / 2f
            val hr = head / 2f
            g2.color = Palette.withAlpha(Palette.LIME, (71 * (1f - pulse)).toInt())
            g2.fill(java.awt.geom.Ellipse2D.Float(hx - hr - ring, hy - hr - ring, 2 * (hr + ring), 2 * (hr + ring)))
            g2.color = Palette.LIME_FILL
            g2.fill(java.awt.geom.Ellipse2D.Float(hx - hr, hy - hr, 2 * hr, 2 * hr))
        } finally {
            g2.dispose()
        }
    }

    companion object {
        /** The room around the bar for the glow and the head. */
        const val MARGIN = 8
        private const val STRIPE_PERIOD = 19.8f
    }
}
