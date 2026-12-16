package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.i18n.tr
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Polygon
import java.awt.geom.Arc2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import javax.swing.Box
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.Timer
import kotlin.math.max
import kotlin.math.roundToInt

// A197: the filming tips (release and lab). The video check pages (lab only) stay in VideoCheckStep.kt.

/** A169: the filming tips of the slideshow of the video check step, from the site guide record-tennis-match-with-phone. */
internal enum class FilmingTip(private val titleKey: String, private val textKey: String) {
    BEHIND("detect.vcheck.slide.behind.title", "detect.vcheck.slide.behind.text"),
    LANDSCAPE("detect.vcheck.slide.landscape.title", "detect.vcheck.slide.landscape.text"),
    COURT("detect.vcheck.slide.court.title", "detect.vcheck.slide.court.text"),
    SOUND("detect.vcheck.slide.sound.title", "detect.vcheck.slide.sound.text"),

    /** A197 item 10 (the user, 2026-12-13): a tripod or a clamp, and no zoom. */
    STILL("detect.vcheck.slide.still.title", "detect.vcheck.slide.still.text"),
    ;

    val title: String get() = tr(titleKey)
    val text: String get() = tr(textKey)
}

/** A169: a simple drawn picture of a filming [tip]. */
internal class FilmingTipPicture(var tip: FilmingTip) : JComponent() {
    override fun getPreferredSize() = Dimension(W, H)
    override fun getMinimumSize() = preferredSize

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = Palette.INSET
            g2.fill(RoundRectangle2D.Double(0.0, 0.0, W - 1.0, H - 1.0, 14.0, 14.0))
            g2.color = Palette.LINE_2
            g2.draw(RoundRectangle2D.Double(0.0, 0.0, W - 1.0, H - 1.0, 14.0, 14.0))
            when (tip) {
                FilmingTip.BEHIND -> behind(g2)
                FilmingTip.LANDSCAPE -> landscape(g2)
                FilmingTip.COURT -> court(g2)
                FilmingTip.SOUND -> sound(g2)
                FilmingTip.STILL -> still(g2)
            }
        } finally {
            g2.dispose()
        }
    }

    /** A court seen from above, the camera behind the near baseline in the middle, and its view. */
    private fun behind(g: Graphics2D) {
        val left = 80
        val top = 12
        val w = 60
        val h = 100
        g.color = Palette.LIME_TINT
        g.fillPolygon(Polygon(intArrayOf(110, left - 6, left + w + 6), intArrayOf(126, top, top), 3))
        topCourt(g, left, top, w, h)
        g.color = Palette.LIME
        g.stroke = BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, floatArrayOf(4f, 4f), 0f)
        g.drawLine(110, 122, left - 6, top)
        g.drawLine(110, 122, left + w + 6, top)
        camera(g, 103, 120)
    }

    private fun topCourt(g: Graphics2D, left: Int, top: Int, w: Int, h: Int) {
        g.color = Palette.COURT_HARD
        g.fillRect(left, top, w, h)
        g.color = Palette.COURT_LINE
        g.stroke = BasicStroke(1.5f)
        g.drawRect(left, top, w, h)
        g.drawLine(left + 7, top, left + 7, top + h)
        g.drawLine(left + w - 7, top, left + w - 7, top + h)
        g.drawLine(left + 7, top + h / 4, left + w - 7, top + h / 4)
        g.drawLine(left + 7, top + 3 * h / 4, left + w - 7, top + 3 * h / 4)
        g.drawLine(left + w / 2, top + h / 4, left + w / 2, top + 3 * h / 4)
        g.stroke = BasicStroke(3f)
        g.drawLine(left - 4, top + h / 2, left + w + 4, top + h / 2)
    }

    /** A small camera with its lens to the court, with its top left corner at ([x], [y]). */
    private fun camera(g: Graphics2D, x: Int, y: Int) {
        g.color = Palette.LIME
        g.fillRoundRect(x, y, 14, 10, 4, 4)
        g.color = Palette.INSET
        g.fillOval(x + 4, y + 2, 6, 6)
    }



    /** A phone in landscape with a check mark, and a phone in portrait with a cross. */
    private fun landscape(g: Graphics2D) {
        phone(g, 22, 44, 96, 54, Palette.LIME)
        perspectiveCourt(g, 40, 52, 60, 40)
        g.color = Palette.LIME
        g.stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.drawPolyline(intArrayOf(58, 67, 84), intArrayOf(116, 125, 106), 3)
        phone(g, 156, 34, 40, 72, Palette.FG_3)
        g.color = Palette.RED
        g.drawLine(162, 52, 190, 88)
        g.drawLine(190, 52, 162, 88)
    }

    private fun phone(g: Graphics2D, x: Int, y: Int, w: Int, h: Int, edge: Color) {
        g.color = Palette.RAISED
        g.fillRoundRect(x, y, w, h, 10, 10)
        g.color = edge
        g.stroke = BasicStroke(2f)
        g.drawRoundRect(x, y, w, h, 10, 10)
    }

    /** A court in the view of a camera behind the near baseline, in the box at ([x], [y]) of [w] x [h]. */
    private fun perspectiveCourt(g: Graphics2D, x: Int, y: Int, w: Int, h: Int) {
        val farLeft = x + w * 0.28
        val farRight = x + w * 0.72
        val shape = Path2D.Double().apply {
            moveTo(farLeft, y.toDouble())
            lineTo(farRight, y.toDouble())
            lineTo((x + w).toDouble(), (y + h).toDouble())
            lineTo(x.toDouble(), (y + h).toDouble())
            closePath()
        }
        g.color = Palette.COURT_HARD
        g.fill(shape)
        g.color = Palette.COURT_LINE
        g.stroke = BasicStroke(1.2f)
        g.draw(shape)
        val netY = y + h * 0.38
        val netLeft = farLeft - (farLeft - x) * 0.38
        val netRight = farRight + (x + w - farRight) * 0.38
        g.stroke = BasicStroke(2f)
        g.drawLine(netLeft.roundToInt() - 2, netY.roundToInt(), netRight.roundToInt() + 2, netY.roundToInt())
    }

    /** The picture of the camera with the whole court in it, and the corners of the picture. */
    private fun court(g: Graphics2D) {
        g.color = Palette.RAISED
        g.fillRoundRect(30, 18, 160, 104, 8, 8)
        perspectiveCourt(g, 50, 34, 120, 76)
        g.color = Palette.LIME
        g.stroke = BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        val c = 14
        g.drawPolyline(intArrayOf(30, 30, 30 + c), intArrayOf(18 + c, 18, 18), 3)
        g.drawPolyline(intArrayOf(190 - c, 190, 190), intArrayOf(18, 18, 18 + c), 3)
        g.drawPolyline(intArrayOf(30, 30, 30 + c), intArrayOf(122 - c, 122, 122), 3)
        g.drawPolyline(intArrayOf(190 - c, 190, 190), intArrayOf(122, 122, 122 - c), 3)
    }


    /** A ball, a speaker and the sound waves. */
    private fun sound(g: Graphics2D) {
        g.color = Palette.BRAND_GOLD
        g.fillOval(30, 58, 24, 24)
        g.color = Palette.FG_2
        g.fillPolygon(Polygon(intArrayOf(84, 98, 120, 120, 98, 84), intArrayOf(60, 60, 42, 98, 80, 80), 6))
        g.color = Palette.LIME
        g.stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        for (r in listOf(16, 30, 44)) g.draw(Arc2D.Double(120.0 - r, 70.0 - r, 2.0 * r, 2.0 * r, -45.0, 90.0, Arc2D.OPEN))
    }

    /** A197: a phone in landscape on a tripod, and a lock mark: the camera does not move. */
    private fun still(g: Graphics2D) {
        g.color = Palette.FG_2
        g.stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.drawLine(100, 84, 70, 128)
        g.drawLine(100, 84, 130, 128)
        g.drawLine(100, 84, 100, 128)
        g.fillRoundRect(92, 76, 16, 10, 4, 4)
        phone(g, 60, 28, 80, 46, Palette.LIME)
        perspectiveCourt(g, 74, 35, 52, 32)
        g.color = Palette.LIME
        g.stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(Arc2D.Double(162.0, 40.0, 24.0, 28.0, 0.0, 180.0, Arc2D.OPEN))
        g.drawLine(162, 54, 162, 60)
        g.drawLine(186, 54, 186, 60)
        g.fillRoundRect(156, 58, 36, 28, 6, 6)
        g.color = Palette.INSET
        g.fillOval(170, 66, 8, 8)
        g.fillRect(172, 72, 4, 8)
    }

    companion object {
        const val W = 220
        const val H = 140
    }
}

/**
 * A169: the slideshow of the filming tips while the video check runs. It goes to the next tip every [AUTO_MS]; the
 * user can page with the arrows. The height is the height of the longest tip, so the page does not jump.
 */
internal class FilmingTips : JPanel(null), HeightForWidth {
    private val picture = FilmingTipPicture(FilmingTip.BEHIND).apply { name = "detect-tips-picture" }
    private val title = WrapText("", UiKit.font(14.5f, UiKit.Weight.SEMIBOLD), Palette.FG_STRONG, 1.35f, 380).apply { name = "detect-tips-title" }
    private val text = WrapText("", UiKit.font(13.5f), Palette.FG, 1.45f, 380).apply { name = "detect-tips-text" }
    private val count = JLabel().apply {
        name = "detect-tips-count"
        font = UiKit.font(12.5f)
        foreground = Palette.FG_2
    }
    private val previous = UiButton("", Material2OutlinedAL.CHEVRON_LEFT).apply {
        name = "detect-tips-previous"
        toolTipText = tr("detect.vcheck.previous")
        addActionListener { page(-1) }
    }
    private val next = UiButton("", Material2OutlinedAL.CHEVRON_RIGHT).apply {
        name = "detect-tips-next"
        toolTipText = tr("detect.vcheck.next")
        addActionListener { page(1) }
    }
    private val nav = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
        isOpaque = false
        add(previous)
        add(Box.createHorizontalStrut(10))
        add(count)
        add(Box.createHorizontalStrut(10))
        add(next)
    }
    private val timer = Timer(AUTO_MS) { page(1, byUser = false) }

    /** The index of the shown tip. */
    var index = 0
        set(value) {
            field = Math.floorMod(value, FilmingTip.entries.size)
            showTip()
        }

    init {
        isOpaque = false
        name = "detect-tips"
        add(picture)
        add(title)
        add(text)
        add(nav)
        showTip()
    }

    private fun page(step: Int, byUser: Boolean = true) {
        index += step
        if (byUser) timer.restart()
    }

    private fun showTip() {
        val tip = FilmingTip.entries[index]
        picture.tip = tip
        title.runs = listOf(TextRun(tip.title, title.runs.firstOrNull()?.font ?: UiKit.font(14.5f, UiKit.Weight.SEMIBOLD), Palette.FG_STRONG))
        text.runs = listOf(TextRun(tip.text, UiKit.font(13.5f), Palette.FG))
        count.text = tr("detect.vcheck.count", "n" to index + 1, "of" to FilmingTip.entries.size)
        revalidate()
        repaint()
    }

    override fun addNotify() {
        super.addNotify()
        timer.start()
    }

    override fun removeNotify() {
        timer.stop()
        super.removeNotify()
    }

    /** S6: in a narrow column (the guide column of [Split]), the texts are under the picture, at the full width. */
    private fun narrow(width: Int) = width < FilmingTipPicture.W + GAP + MIN_TEXT_WIDTH

    private fun textWidth(width: Int) = if (narrow(width)) width.coerceAtLeast(120) else (width - FilmingTipPicture.W - GAP).coerceAtLeast(120)

    /** The height of the picture and the texts at [width]: side by side, or the texts under the picture. */
    private fun contentHeight(width: Int) =
        if (narrow(width)) FilmingTipPicture.H + GAP + textsHeight(width) else max(FilmingTipPicture.H, textsHeight(width))

    /** The height of the texts of the longest tip at [width]. */
    private fun textsHeight(width: Int): Int {
        val w = textWidth(width)
        return FilmingTip.entries.maxOf { tip ->
            WrapText(tip.title, UiKit.font(14.5f, UiKit.Weight.SEMIBOLD), Palette.FG_STRONG, 1.35f, w).heightForWidth(w) + 6 +
                WrapText(tip.text, UiKit.font(13.5f), Palette.FG, 1.45f, w).heightForWidth(w)
        }
    }

    override fun heightForWidth(width: Int): Int =
        contentHeight(width) + NAV_GAP + nav.preferredSize.height

    override fun getPreferredSize(): Dimension = Dimension(FilmingTipPicture.W + GAP + 300, heightForWidth(if (width > 0) width else 600))

    override fun doLayout() {
        picture.setBounds(0, 0, FilmingTipPicture.W, FilmingTipPicture.H)
        val x = if (narrow(width)) 0 else FilmingTipPicture.W + GAP
        val y = if (narrow(width)) FilmingTipPicture.H + GAP else 0
        val w = textWidth(width)
        val th = heightAtWidth(title, w)
        title.setBounds(x, y, w, th)
        text.setBounds(x, y + th + 6, w, heightAtWidth(text, w))
        val navY = contentHeight(width) + NAV_GAP
        nav.setBounds(0, navY, width, nav.preferredSize.height)
    }

    private companion object {
        const val AUTO_MS = 9_000
        const val GAP = 18
        const val MIN_TEXT_WIDTH = 240
        const val NAV_GAP = 12
    }
}

/** The block of the filming [tips] (the slideshow), as the video check step shows it. */
internal fun filmingTipsGroup(tips: FilmingTips) = DialogGroup(tr("detect.vcheck.tips"), Material2OutlinedAL.LIGHTBULB, "detect-vcheck-tips").apply {
    indented(tips, 14, 12)
}
