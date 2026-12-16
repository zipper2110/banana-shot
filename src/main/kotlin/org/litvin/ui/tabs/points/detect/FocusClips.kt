package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.i18n.tr
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.TexturePaint
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * The "Clips" block of step 3 (option B, .group with .clip-grid): the head (the add icon and "Clips"), then the two
 * clip time fields at the left (labels in a 150 px column, the fields 120 x 32) and the clip diagram at the right.
 * A narrow block puts the diagram under the fields. A label that does not fit in 150 px wraps.
 */
internal class ClipsGroup(private val before: JComboBox<Int>, private val after: JComboBox<Int>) : JPanel(null), HeightForWidth {
    private val head = JLabel(WizardTexts.CLIPS, UiKit.icon(Material2OutlinedAL.ADD, 16, Palette.FG_3), JLabel.LEFT).apply {
        font = UiKit.font(14f, UiKit.Weight.SEMIBOLD)
        foreground = Palette.FG
        iconTextGap = 8
    }
    private val beforeLabel = label(WizardTexts.BEFORE)
    private val afterLabel = label(WizardTexts.AFTER)
    private val diagram = ClipDiagram { (before.selectedItem as? Int ?: 0) to (after.selectedItem as? Int ?: 0) }

    init {
        name = "detect-clips"
        isOpaque = false
        listOf(head, beforeLabel, afterLabel, before, after, diagram).forEach { add(it) }
        listOf(before, after).forEach { it.addActionListener { diagram.repaint() } }
    }

    private fun label(text: String) = WrapText(text, UiKit.font(12.5f), Palette.FG_2, 1.45f, LABEL_WIDTH)

    /** The height of a row of the fields: the field, or the wrapped label when it is higher. */
    private fun rowHeight(label: WrapText) = maxOf(FIELD_HEIGHT, label.heightForWidth(LABEL_WIDTH))

    private val fieldsWidth get() = LABEL_WIDTH + COLUMN_GAP + FIELD_WIDTH
    private val fieldsHeight get() = rowHeight(beforeLabel) + ROW_GAP + rowHeight(afterLabel)

    /** True when the diagram goes at the right of the fields. */
    private fun diagramAtRight(width: Int) = width - 2 * PAD_X - fieldsWidth - GRID_GAP >= MIN_DIAGRAM

    private val headHeight get() = HEAD_TOP + head.preferredSize.height + HEAD_BOTTOM

    override fun heightForWidth(width: Int): Int {
        val body = if (diagramAtRight(width)) maxOf(fieldsHeight, ClipDiagram.HEIGHT) else fieldsHeight + GRID_GAP / 2 + ClipDiagram.HEIGHT
        return headHeight + BODY_TOP + body + BODY_BOTTOM
    }

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 64, heightForWidth(FocusLayout.CARD_MAX - 64))

    override fun doLayout() {
        head.setBounds(PAD_X, HEAD_TOP, width - 2 * PAD_X, head.preferredSize.height)
        val top = headHeight + BODY_TOP
        val right = diagramAtRight(width)
        val bodyH = if (right) maxOf(fieldsHeight, ClipDiagram.HEIGHT) else fieldsHeight
        var y = top + (bodyH - fieldsHeight) / 2
        for ((label, box) in listOf(beforeLabel to before, afterLabel to after)) {
            val h = rowHeight(label)
            val lh = label.heightForWidth(LABEL_WIDTH)
            label.setBounds(PAD_X, y + (h - lh) / 2, LABEL_WIDTH, lh)
            box.setBounds(PAD_X + LABEL_WIDTH + COLUMN_GAP, y + (h - FIELD_HEIGHT) / 2, FIELD_WIDTH, FIELD_HEIGHT)
            y += h + ROW_GAP
        }
        if (right) {
            val x = PAD_X + fieldsWidth + GRID_GAP
            diagram.setBounds(x, top + (bodyH - ClipDiagram.HEIGHT) / 2, width - PAD_X - x, ClipDiagram.HEIGHT)
        } else {
            diagram.setBounds(PAD_X, top + fieldsHeight + GRID_GAP / 2, width - 2 * PAD_X, ClipDiagram.HEIGHT)
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width - 1, height - 1, FocusLayout.BOX_RADIUS, Palette.CARD, Palette.LINE)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        // .group-head: padding 12 16 6 (+1 for the border); .clip-grid: padding 12 16 16, a gap of 28
        const val PAD_X = 17
        const val HEAD_TOP = 13
        const val HEAD_BOTTOM = 6
        const val BODY_TOP = 12
        const val BODY_BOTTOM = 17
        const val GRID_GAP = 28
        // .sel: columns of 150 and 120 px, gaps of 10 (rows) and 12 (columns)
        const val LABEL_WIDTH = 150
        const val FIELD_WIDTH = 120
        const val FIELD_HEIGHT = 32
        const val COLUMN_GAP = 12
        const val ROW_GAP = 10
        const val MIN_DIAGRAM = 220
    }
}

/**
 * .clipdia of the mockup: a bar (34 px, --inset, --line-2, radius 6) with the time before the rally, the rally (lime)
 * and the time after it, and the captions "Clip start" and "Clip end" (11 px, --fg-3) under it, 6 px apart. A time
 * part is 9 % of the bar for each second, with lime stripes (135 degrees, 6 px each) and its time (11.5 px, 600, lime).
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
            if (bw > 0) pad(g2, 0f, bw, before)
            if (aw > 0) pad(g2, w - aw, aw, after)
            g2.color = Palette.LIME_FILL
            g2.fill(java.awt.geom.Rectangle2D.Float(bw, 0f, w - bw - aw, TRACK.toFloat()))
            val rally = tr("detect.players.clip.rally")
            val rallyFont = UiKit.font(12f, UiKit.Weight.BOLD)
            UiKit.drawText(g2, rally, rallyFont, Palette.ON_LIME, bw + (w - bw - aw - UiKit.textWidth(rally, rallyFont)) / 2f, 0f, TRACK.toFloat())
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

    private fun pad(g2: Graphics2D, x: Float, w: Float, ms: Int) {
        g2.paint = stripes()
        g2.fill(java.awt.geom.Rectangle2D.Float(x, 0f, w, TRACK.toFloat()))
        val text = WizardTexts.seconds(ms / 1000.0)
        val font = UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)
        UiKit.drawText(g2, text, font, Palette.LIME, x + (w - UiKit.textWidth(text, font)) / 2f, 0f, TRACK.toFloat())
    }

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
