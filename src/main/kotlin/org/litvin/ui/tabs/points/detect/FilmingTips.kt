package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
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
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import javax.swing.Box
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.Timer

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

/**
 * A169: a simple drawn picture of a filming [tip]: the TIPS pictures of design/detect-wizard-redesign/step-4-detection.html
 * (viewBox 240 x 150), in a box (--panel-dim, --line, radius 10). The picture keeps its aspect in the box.
 */
internal class FilmingTipPicture(var tip: FilmingTip) : JComponent() {
    override fun getPreferredSize() = Dimension(W, H)
    override fun getMinimumSize() = Dimension(0, 0)

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width - 1, height - 1, 10, Palette.PANEL_DIM, Palette.LINE)
            val s = minOf(width / W.toDouble(), height / H.toDouble())
            g2.translate((width - W * s) / 2, (height - H * s) / 2)
            g2.scale(s, s)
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

    private fun Graphics2D.line(x1: Double, y1: Double, x2: Double, y2: Double, color: Color, width: Float, round: Boolean = false) {
        this.color = color
        stroke = if (round) BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND) else BasicStroke(width)
        draw(Line2D.Double(x1, y1, x2, y2))
    }

    private fun Graphics2D.box(x: Double, y: Double, w: Double, h: Double, r: Double, fill: Color?, edge: Color? = null, width: Float = 2f) {
        val shape = RoundRectangle2D.Double(x, y, w, h, 2 * r, 2 * r)
        fill?.let { color = it; fill(shape) }
        edge?.let { color = it; stroke = BasicStroke(width); draw(shape) }
    }

    private fun path(vararg p: Double, close: Boolean = true) = Path2D.Double().apply {
        moveTo(p[0], p[1])
        var i = 2
        while (i < p.size) { lineTo(p[i], p[i + 1]); i += 2 }
        if (close) closePath()
    }

    /** A court seen from above, the camera behind the near baseline, and its view. */
    private fun behind(g: Graphics2D) = with(g) {
        box(84.0, 10.0, 72.0, 104.0, 2.0, Palette.COURT_HARD)
        color = Palette.withAlpha(Palette.PURE_WHITE, 217)
        stroke = BasicStroke(1.5f)
        draw(java.awt.geom.Rectangle2D.Double(90.0, 16.0, 60.0, 92.0))
        line(78.0, 62.0, 162.0, 62.0, Palette.PURE_WHITE, 2.5f)
        val faint = Palette.withAlpha(Palette.PURE_WHITE, 153)
        line(90.0, 40.0, 150.0, 40.0, faint, 1f)
        line(90.0, 84.0, 150.0, 84.0, faint, 1f)
        line(120.0, 40.0, 120.0, 84.0, faint, 1f)
        color = Palette.withAlpha(Palette.LIME, 20)
        fill(path(120.0, 132.0, 76.0, 6.0, 164.0, 6.0))
        color = Palette.LIME
        stroke = BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(4f, 4f), 0f)
        draw(path(120.0, 132.0, 76.0, 6.0, close = false))
        draw(path(120.0, 132.0, 164.0, 6.0, close = false))
        box(110.0, 126.0, 20.0, 14.0, 3.0, Palette.LIME_FILL)
        color = Palette.ON_LIME
        fill(Ellipse2D.Double(116.5, 129.5, 7.0, 7.0))
    }

    /** A phone in portrait with a cross, the turn arrow, and a phone in landscape with the court. */
    private fun landscape(g: Graphics2D) = with(g) {
        box(46.0, 30.0, 44.0, 80.0, 7.0, Palette.RAISED, Palette.LINE_5)
        line(50.0, 38.0, 86.0, 102.0, Palette.withAlpha(Palette.RED, 217), 2.5f)
        color = Palette.LIME
        stroke = BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        draw(java.awt.geom.QuadCurve2D.Double(100.0, 52.0, 120.0, 34.0, 140.0, 52.0))
        draw(path(136.0, 44.0, 141.0, 53.0, 131.0, 55.0, close = false))
        box(128.0, 64.0, 90.0, 50.0, 7.0, Palette.RAISED, Palette.LIME)
        box(136.0, 70.0, 74.0, 38.0, 2.0, Palette.COURT_HARD)
        color = Palette.PURE_WHITE
        stroke = BasicStroke(1.2f)
        draw(path(152.0, 104.0, 160.0, 74.0, 186.0, 74.0, 194.0, 104.0))
        line(156.0, 88.0, 190.0, 88.0, Palette.PURE_WHITE, 1.6f)
    }

    /**
     * A screen with the whole court in it, its corners marked, and the 1x lens. There is space behind each baseline,
     * and the two players stand in it (the user, 2026-12-27).
     */
    private fun court(g: Graphics2D) = with(g) {
        box(28.0, 20.0, 184.0, 110.0, 10.0, Palette.RAISED, Palette.LINE_5)
        box(38.0, 28.0, 164.0, 94.0, 3.0, Palette.COURT_SURROUND)
        val shape = path(65.0, 102.0, 90.0, 51.0, 150.0, 51.0, 175.0, 102.0)
        color = Palette.COURT_HARD
        fill(shape)
        color = Palette.PURE_WHITE
        stroke = BasicStroke(1.6f)
        draw(shape)
        line(79.0, 69.0, 161.0, 69.0, Palette.PURE_WHITE, 2.2f)
        player(106.0, 48.0, 14.0, Palette.PLAYER_2)
        player(138.0, 115.0, 27.0, Palette.PLAYER_1)
        color = Palette.LIME
        stroke = BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        draw(path(50.0, 46.0, 50.0, 36.0, 60.0, 36.0, close = false))
        draw(path(180.0, 36.0, 190.0, 36.0, 190.0, 46.0, close = false))
        draw(path(190.0, 104.0, 190.0, 114.0, 180.0, 114.0, close = false))
        draw(path(60.0, 114.0, 50.0, 114.0, 50.0, 104.0, close = false))
        box(186.0, 122.0, 26.0, 16.0, 8.0, Palette.LIME_FILL)
        val f = UiKit.font(10f, UiKit.Weight.BOLD)
        UiKit.drawText(this, "1x", f, Palette.ON_LIME, (199 - UiKit.textWidth("1x", f) / 2).toFloat(), 122f, 16f)
    }

    /** A player with a racket: the feet are at ([x], [feet]), and the figure is [size] high. */
    private fun Graphics2D.player(x: Double, feet: Double, size: Double, shirt: Color) {
        val saved = transform
        translate(x, feet)
        scale(size / 100, size / 100)
        line(-3.0, -44.0, -13.0, -4.0, Palette.NEUTRAL_LIGHT, 11f, round = true)
        line(3.0, -44.0, 13.0, -4.0, Palette.NEUTRAL_LIGHT, 11f, round = true)
        line(10.0, -68.0, 28.0, -52.0, Palette.NEUTRAL_LIGHT, 8f, round = true)
        line(28.0, -52.0, 36.0, -62.0, Palette.NEUTRAL_LIGHT, 5f, round = true)
        color = Palette.NEUTRAL_LIGHT
        stroke = BasicStroke(5f)
        draw(Ellipse2D.Double(32.0, -86.0, 20.0, 26.0))
        box(-14.0, -76.0, 28.0, 38.0, 9.0, shirt)
        color = Palette.NEUTRAL_LIGHT
        fill(Ellipse2D.Double(-10.0, -100.0, 20.0, 20.0))
        transform = saved
    }

    /** A ball, a speaker and 3 sound waves. */
    private fun sound(g: Graphics2D) = with(g) {
        color = Palette.YELLOW
        fill(Ellipse2D.Double(51.0, 62.0, 26.0, 26.0))
        color = Palette.withAlpha(Palette.CARD, 153)
        stroke = BasicStroke(1.6f)
        draw(java.awt.geom.QuadCurve2D.Double(54.0, 68.0, 64.0, 75.0, 54.0, 84.0))
        draw(java.awt.geom.QuadCurve2D.Double(74.0, 66.0, 64.0, 75.0, 74.0, 84.0))
        color = Palette.LINE_6
        fill(path(104.0, 60.0, 120.0, 60.0, 142.0, 42.0, 142.0, 108.0, 120.0, 90.0, 104.0, 90.0))
        color = Palette.LIME
        stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        draw(java.awt.geom.QuadCurve2D.Double(154.0, 62.0, 162.0, 75.0, 154.0, 88.0))
        draw(java.awt.geom.QuadCurve2D.Double(166.0, 52.0, 180.0, 75.0, 166.0, 98.0))
        draw(java.awt.geom.QuadCurve2D.Double(178.0, 42.0, 198.0, 75.0, 178.0, 108.0))
    }

    /** A camera on a tripod, and a crossed zoom glass: the camera does not move and does not zoom. */
    private fun still(g: Graphics2D) = with(g) {
        box(88.0, 22.0, 64.0, 38.0, 6.0, Palette.RAISED, Palette.LIME)
        box(94.0, 27.0, 52.0, 28.0, 2.0, Palette.COURT_HARD)
        color = Palette.LINE_6
        fill(java.awt.geom.Rectangle2D.Double(114.0, 60.0, 12.0, 12.0))
        line(120.0, 72.0, 92.0, 134.0, Palette.LINE_6, 4f, round = true)
        line(120.0, 72.0, 148.0, 134.0, Palette.LINE_6, 4f, round = true)
        line(120.0, 72.0, 120.0, 134.0, Palette.LINE_6, 4f, round = true)
        val saved = transform
        translate(186.0, 50.0)
        color = Palette.FG_2
        stroke = BasicStroke(2.5f)
        draw(Ellipse2D.Double(-16.0, -16.0, 32.0, 32.0))
        line(11.0, 11.0, 22.0, 22.0, Palette.FG_2, 3f, round = true)
        line(-7.0, 0.0, 7.0, 0.0, Palette.FG_2, 2.5f)
        line(0.0, -7.0, 0.0, 7.0, Palette.FG_2, 2.5f)
        line(-24.0, -24.0, 26.0, 26.0, Palette.RED, 3f, round = true)
        transform = saved
    }

    companion object {
        /** The size of the drawing (the viewBox of the mockup). */
        const val W = 240
        const val H = 150
    }
}

/**
 * A169: the slideshow of the filming tips on the Detection step (option B, .card.tips): the head (a yellow light bulb
 * and "Tips for filming"), the picture (170 px high), the title and the text of the tip, and the navigation (the
 * arrows, a dot for each tip and "4 of 5"). It goes to the next tip every [AUTO_MS]; the user can page with the arrows.
 * All tips have the same size (the user, 2026-12-17: "all slides should have the same dimensions"): the texts take the
 * height of the tallest tip at the width of the card, so the page and the foot do not move when the tip changes. A
 * short tip has empty space under its text.
 */
internal class FilmingTips : JPanel(null), HeightForWidth, DensityAware {
    /** FULL: the picture is 170 px high; SMALL: 110 px; TIGHT: no picture. */
    override var density = Density.FULL

    private val pictureHeight get() = when (density) {
        Density.FULL -> PICTURE_HEIGHT
        Density.SMALL -> SMALL_PICTURE_HEIGHT
        Density.TIGHT -> 0
    }

    private val head = JLabel(DisplayFormats.upper(tr("detect.vcheck.tips")), UiKit.icon(Material2OutlinedAL.LIGHTBULB, 16, Palette.YELLOW), JLabel.LEFT).apply {
        font = UiKit.trackedFont(10.5f, 0.12, UiKit.Weight.BOLD)
        foreground = Palette.FG_3
        iconTextGap = 7
    }
    private val picture = FilmingTipPicture(FilmingTip.BEHIND).apply { name = "detect-tips-picture" }
    private val title = WrapText("", UiKit.font(14.5f, UiKit.Weight.BOLD), Palette.FG, 1.45f, 330).apply { name = "detect-tips-title" }
    private val text = WrapText("", UiKit.font(13f), Palette.FG_2, 1.5f, 330).apply { name = "detect-tips-text" }
    private val count = object : JLabel() {
        // A199 (S2): the card paints with fractional metrics, so the text is wider than Swing measures it ("4 of 5"
        // lost a pixel column of the "5"). The width comes from the painted text.
        override fun getPreferredSize(): Dimension = super.getPreferredSize().let {
            Dimension(maxOf(it.width, kotlin.math.ceil(UiKit.textWidth(text.orEmpty(), font)).toInt() + insets.left + insets.right + 1), it.height)
        }
    }.apply {
        name = "detect-tips-count"
        font = UiKit.font(12f)
        foreground = Palette.FG_3
    }
    private val previous = navButton(Material2OutlinedAL.CHEVRON_LEFT, "detect-tips-previous", tr("detect.vcheck.previous")) { page(-1) }
    private val next = navButton(Material2OutlinedAL.CHEVRON_RIGHT, "detect-tips-next", tr("detect.vcheck.next")) { page(1) }
    private val dots = object : JComponent() {
        override fun getPreferredSize() = Dimension(DOT_ON + (FilmingTip.entries.size - 1) * (DOT + DOT_GAP), DOT)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                var x = 0
                val y = (height - DOT) / 2
                FilmingTip.entries.indices.forEach { i ->
                    val w = if (i == index) DOT_ON else DOT
                    UiKit.paintBox(g2, x, y, w, DOT, 4, if (i == index) Palette.LIME_FILL else Palette.LINE_5, null)
                    x += w + DOT_GAP
                }
            } finally {
                g2.dispose()
            }
        }
    }
    private val nav = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
        isOpaque = false
        add(previous)
        add(Box.createHorizontalStrut(NAV_GAP + 6))
        add(JPanel(java.awt.GridBagLayout()).apply {
            isOpaque = false
            add(dots)
            preferredSize = Dimension(dots.preferredSize.width, NAV_HEIGHT)
        })
        add(Box.createHorizontalStrut(6 + NAV_GAP))
        add(next)
        add(Box.createHorizontalStrut(NAV_GAP))
        add(JPanel(java.awt.GridBagLayout()).apply {
            isOpaque = false
            add(count)
        })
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
        name = "detect-vcheck-tips"
        listOf(head, picture, title, text, nav).forEach { add(it) }
        showTip()
    }

    private fun navButton(ikon: org.kordamp.ikonli.Ikon, id: String, tip: String, action: () -> Unit) =
        UiButton("", ikon, UiButton.Kind.SECONDARY, NAV_HEIGHT, 12f, padX = 8, iconSize = 16, disabledAlpha = 0.4f).apply {
            name = id
            toolTipText = tip
            preferredSize = Dimension(32, NAV_HEIGHT)
            addActionListener { action() }
        }

    private fun page(step: Int, byUser: Boolean = true) {
        index += step
        if (byUser) timer.restart()
    }

    private fun showTip() {
        val tip = FilmingTip.entries[index]
        picture.tip = tip
        title.runs = listOf(TextRun(tip.title, UiKit.font(14.5f, UiKit.Weight.BOLD), Palette.FG))
        text.runs = listOf(TextRun(tip.text, UiKit.font(13f), Palette.FG_2))
        count.text = tr("detect.vcheck.count", "n" to index + 1, "of" to FilmingTip.entries.size)
        dots.repaint()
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

    private fun inner(width: Int) = (width - 2 * PAD).coerceAtLeast(120)

    /** Measures the texts of each tip. The texts come from the catalog each time, so a new language measures again. */
    private val measureTitle = WrapText("", UiKit.font(14.5f, UiKit.Weight.BOLD), Palette.FG, 1.45f, 330)
    private val measureText = WrapText("", UiKit.font(13f), Palette.FG_2, 1.5f, 330)
    private var measured: Pair<Pair<Int, List<String>>, Int>? = null

    /**
     * .tips .txt: the title and the text, 4 px apart, at least 64 px high. The height is that of the tallest tip at
     * the width [w], so that all tips have the same size.
     */
    private fun textsHeight(w: Int): Int {
        val texts = FilmingTip.entries.flatMap { listOf(it.title, it.text) }
        val key = w to texts
        measured?.takeIf { it.first == key }?.let { return it.second }
        val h = FilmingTip.entries.maxOf { tip ->
            measureTitle.runs = listOf(TextRun(tip.title, UiKit.font(14.5f, UiKit.Weight.BOLD), Palette.FG))
            measureText.runs = listOf(TextRun(tip.text, UiKit.font(13f), Palette.FG_2))
            heightAtWidth(measureTitle, w) + 4 + heightAtWidth(measureText, w)
        }
        return maxOf(TEXT_MIN, h).also { measured = key to it }
    }

    override fun heightForWidth(width: Int): Int {
        val w = inner(width)
        return 2 * PAD + head.preferredSize.height + GAP + pictureHeight + textsHeight(w) + GAP + NAV_HEIGHT
    }

    override fun getPreferredSize(): Dimension = Dimension(360, heightForWidth(if (width > 0) width else 360))

    override fun doLayout() {
        val w = inner(width)
        var y = PAD
        head.setBounds(PAD, y, w, head.preferredSize.height)
        y += head.preferredSize.height + GAP
        picture.isVisible = pictureHeight > 0
        picture.setBounds(PAD, y, w, pictureHeight)
        y += pictureHeight
        val th = heightAtWidth(title, w)
        title.setBounds(PAD, y, w, th)
        text.setBounds(PAD, y + th + 4, w, heightAtWidth(text, w))
        y += textsHeight(w) + GAP
        nav.setBounds(PAD, y, w, NAV_HEIGHT)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width - 1, height - 1, 10, Palette.CARD, Palette.LINE)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val AUTO_MS = 9_000
        /** .card.tips: padding 14 in a 1 px border; a gap of 12. */
        const val PAD = 15
        const val GAP = 12
        const val PICTURE_HEIGHT = 170
        const val SMALL_PICTURE_HEIGHT = 110
        const val TEXT_MIN = 64
        const val NAV_HEIGHT = 26
        const val NAV_GAP = 8
        const val DOT = 7
        const val DOT_ON = 20
        const val DOT_GAP = 6
    }
}

/** The block of the filming [tips]: option B draws the card in [FilmingTips] itself. */
internal fun filmingTipsGroup(tips: FilmingTips): JComponent = tips
