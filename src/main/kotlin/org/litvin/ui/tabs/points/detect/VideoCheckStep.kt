package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.autodetect.VideoCheckItem
import org.litvin.autodetect.VideoCheckOutcome
import org.litvin.autodetect.VideoCheckResult
import org.litvin.i18n.I18n
import org.litvin.i18n.tr
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Polygon
import java.awt.geom.Arc2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.text.NumberFormat
import javax.swing.Box
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.Timer
import kotlin.math.max
import kotlin.math.roundToInt

/** A169: the filming tips of the slideshow of the video check step, from the site guide record-tennis-match-with-phone. */
internal enum class FilmingTip(private val titleKey: String, private val textKey: String) {
    BEHIND("detect.vcheck.slide.behind.title", "detect.vcheck.slide.behind.text"),
    HIGH("detect.vcheck.slide.high.title", "detect.vcheck.slide.high.text"),
    LANDSCAPE("detect.vcheck.slide.landscape.title", "detect.vcheck.slide.landscape.text"),
    COURT("detect.vcheck.slide.court.title", "detect.vcheck.slide.court.text"),
    QUALITY("detect.vcheck.slide.quality.title", "detect.vcheck.slide.quality.text"),
    HDR("detect.vcheck.slide.hdr.title", "detect.vcheck.slide.hdr.text"),
    SOUND("detect.vcheck.slide.sound.title", "detect.vcheck.slide.sound.text"),
    POWER("detect.vcheck.slide.power.title", "detect.vcheck.slide.power.text"),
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
                FilmingTip.HIGH -> high(g2)
                FilmingTip.LANDSCAPE -> landscape(g2)
                FilmingTip.COURT -> court(g2)
                FilmingTip.QUALITY -> {
                    pill(g2, tr("detect.vcheck.badge.resolution"), 46, Palette.LIME)
                    pill(g2, tr("detect.vcheck.badge.fps"), 84, Palette.LIME)
                }
                FilmingTip.HDR -> {
                    pill(g2, tr("detect.vcheck.badge.hdr"), 66, Palette.FG_3)
                    g2.color = Palette.RED
                    g2.stroke = BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                    g2.drawLine(70, 104, 150, 36)
                }
                FilmingTip.SOUND -> sound(g2)
                FilmingTip.POWER -> power(g2)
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

    /** A side view: a high pole behind the court, the camera on its top, and the lines to both ends of the court. */
    private fun high(g: Graphics2D) {
        g.color = Palette.LINE_6
        g.stroke = BasicStroke(1.5f)
        g.drawLine(8, 116, 212, 116)
        g.color = Palette.COURT_HARD
        g.fillRect(64, 112, 142, 4)
        g.color = Palette.COURT_LINE
        g.drawLine(135, 116, 135, 104)
        g.color = Palette.LINE_6
        g.stroke = BasicStroke(3f)
        g.drawLine(40, 116, 40, 26)
        g.color = Palette.LIME
        g.stroke = BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, floatArrayOf(4f, 4f), 0f)
        g.drawLine(46, 26, 64, 112)
        g.drawLine(46, 26, 206, 112)
        camera(g, 36, 16)
        arrow(g, 20, 96, 20, 34)
    }

    private fun arrow(g: Graphics2D, x1: Int, y1: Int, x2: Int, y2: Int) {
        g.color = Palette.LIME
        g.stroke = BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.drawLine(x1, y1, x2, y2)
        g.drawLine(x2, y2, x2 - 7, y2 + 9)
        g.drawLine(x2, y2, x2 + 7, y2 + 9)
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

    private fun pill(g: Graphics2D, text: String, y: Int, edge: Color) {
        val font = UiKit.font(17f, UiKit.Weight.BOLD)
        val w = max(90, UiKit.textWidth(text, font).roundToInt() + 32)
        val x = (W - w) / 2
        g.color = Palette.RAISED
        g.fillRoundRect(x, y - 16, w, 32, 32, 32)
        g.color = edge
        g.stroke = BasicStroke(2f)
        g.drawRoundRect(x, y - 16, w, 32, 32, 32)
        g.font = font
        g.color = Palette.FG_STRONG
        val m = g.fontMetrics
        g.drawString(text, x + (w - m.stringWidth(text)) / 2, y + (m.ascent - m.descent) / 2)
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

    /** A full battery with a charge mark. */
    private fun power(g: Graphics2D) {
        g.color = Palette.FG_2
        g.stroke = BasicStroke(3f)
        g.drawRoundRect(60, 44, 92, 52, 10, 10)
        g.fillRoundRect(153, 60, 7, 20, 4, 4)
        g.color = Palette.LIME
        g.fillRoundRect(66, 50, 80, 40, 6, 6)
        g.color = Palette.INSET
        g.fillPolygon(Polygon(intArrayOf(110, 94, 104, 98, 116, 106), intArrayOf(54, 72, 72, 86, 66, 66), 6))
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
    private val previous = UiButton("", Material2AL.CHEVRON_LEFT).apply {
        name = "detect-tips-previous"
        toolTipText = tr("detect.vcheck.previous")
        addActionListener { page(-1) }
    }
    private val next = UiButton("", Material2AL.CHEVRON_RIGHT).apply {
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

    private fun textWidth(width: Int) = (width - FilmingTipPicture.W - GAP).coerceAtLeast(120)

    /** The height of the texts of the longest tip at [width]. */
    private fun textsHeight(width: Int): Int {
        val w = textWidth(width)
        return FilmingTip.entries.maxOf { tip ->
            WrapText(tip.title, UiKit.font(14.5f, UiKit.Weight.SEMIBOLD), Palette.FG_STRONG, 1.35f, w).heightForWidth(w) + 6 +
                WrapText(tip.text, UiKit.font(13.5f), Palette.FG, 1.45f, w).heightForWidth(w)
        }
    }

    override fun heightForWidth(width: Int): Int =
        max(FilmingTipPicture.H, textsHeight(width)) + NAV_GAP + nav.preferredSize.height

    override fun getPreferredSize(): Dimension = Dimension(FilmingTipPicture.W + GAP + 300, heightForWidth(if (width > 0) width else 600))

    override fun doLayout() {
        picture.setBounds(0, 0, FilmingTipPicture.W, FilmingTipPicture.H)
        val x = FilmingTipPicture.W + GAP
        val w = textWidth(width)
        val th = heightAtWidth(title, w)
        title.setBounds(x, 0, w, th)
        text.setBounds(x, th + 6, w, heightAtWidth(text, w))
        val navY = max(FilmingTipPicture.H, textsHeight(width)) + NAV_GAP
        nav.setBounds(0, navY, width, nav.preferredSize.height)
    }

    private companion object {
        const val AUTO_MS = 9_000
        const val GAP = 18
        const val NAV_GAP = 12
    }
}

/** A169: the texts and the parts of the video check step. */
internal object VideoCheckTexts {
    /** The step row label (WizardTexts.ROW_*). */
    val ROW get() = tr("detect.wiz.row.videoCheck")

    /** The catalog key of the name of each check of the A168 contract. */
    private val CHECK_KEYS = mapOf(
        "fps" to "detect.vcheck.check.fps",
        "resolution" to "detect.vcheck.check.resolution",
        "hdr" to "detect.vcheck.check.hdr",
        "audio" to "detect.vcheck.check.audio",
        "hits" to "detect.vcheck.check.hits",
        "court" to "detect.vcheck.check.court",
        "court-size" to "detect.vcheck.check.courtSize",
        "view" to "detect.vcheck.check.view",
        "camera-height" to "detect.vcheck.check.cameraHeight",
        "tilt" to "detect.vcheck.check.tilt",
        "ball" to "detect.vcheck.check.ball",
        "players" to "detect.vcheck.check.players",
    )

    /** The catalog key of the text of each tip id of the A168 contract. */
    private val TIP_KEYS = mapOf(
        "fps-low" to "detect.vcheck.tip.fpsLow",
        "resolution-low" to "detect.vcheck.tip.resolutionLow",
        "hdr-unknown" to "detect.vcheck.tip.hdrUnknown",
        "no-audio" to "detect.vcheck.tip.noAudio",
        "hits-quiet" to "detect.vcheck.tip.hitsQuiet",
        "court-not-found" to "detect.vcheck.tip.courtNotFound",
        "court-small" to "detect.vcheck.tip.courtSmall",
        "court-large" to "detect.vcheck.tip.courtLarge",
        "view-side" to "detect.vcheck.tip.viewSide",
        "camera-low" to "detect.vcheck.tip.cameraLow",
        "tilt" to "detect.vcheck.tip.tilt",
        "ball-not-seen" to "detect.vcheck.tip.ballNotSeen",
        "players-not-seen" to "detect.vcheck.tip.playersNotSeen",
    )

    private val VIEW_KEYS = mapOf("behind" to "detect.vcheck.value.view.behind", "side" to "detect.vcheck.value.view.side")

    /** The name of the level [key] of the check: "Medium", or "Basic (Rough)". */
    fun levelName(key: String): String = when (key) {
        "basic-rough" -> tr("detect.vcheck.level.basicRough")
        "basic-precise" -> tr("detect.vcheck.level.basicPrecise")
        "advanced" -> tr("detect.level.advanced")
        else -> tr("detect.level.medium")
    }

    /** The name of the check [id]; an unknown id (a newer check script) shows as it is. */
    fun checkName(id: String): String = CHECK_KEYS[id]?.let { tr(it) } ?: id

    /** The text of the tip [id], or null for an unknown id. */
    fun tip(id: String): String? = TIP_KEYS[id]?.let { tr(it) }

    private fun number(value: Double, digits: Int): String =
        NumberFormat.getNumberInstance(I18n.language.locale).apply {
            maximumFractionDigits = digits
            minimumFractionDigits = 0
        }.format(value)

    /** The measured value of [item] in plain words, or null when there is no value to show. */
    fun value(item: VideoCheckItem): String? {
        val v = item.value ?: return null
        if (v is String) {
            return when (item.id) {
                "view" -> VIEW_KEYS[v]?.let { tr(it) } ?: v
                else -> v.uppercase()
            }
        }
        val n = (v as? Double) ?: return null
        return when (item.id) {
            "audio" -> null
            "resolution" -> tr("detect.vcheck.value.p", "n" to number(n, 0))
            else -> when (item.unit) {
                "fps" -> tr("detect.vcheck.value.fps", "n" to number(n, 0))
                "px" -> tr("detect.vcheck.value.px", "n" to number(n, 0))
                "deg" -> tr("detect.vcheck.value.deg", "n" to number(n, 0))
                "m" -> tr("detect.vcheck.value.m", "n" to number(n, 1))
                "%" -> tr("detect.vcheck.value.percent", "n" to number(n, 0))
                "/min" -> tr("detect.vcheck.value.perMin", "n" to number(n, 0))
                else -> number(n, 1)
            }
        }
    }

    /** The line of the score of the level [key]. */
    /** A195: the score line of the release view (Rough only), with no level name. */
    fun roughScoreLine(score: String?): String = when (score) {
        VideoCheckResult.GOOD -> tr("detect.vcheck.rough.good")
        VideoCheckResult.SO_SO -> tr("detect.vcheck.rough.soSo")
        VideoCheckResult.POOR -> tr("detect.vcheck.rough.poor")
        else -> tr("detect.vcheck.rough.unknown")
    }

    fun scoreLine(score: String?, key: String): String = when (score) {
        VideoCheckResult.GOOD -> tr("detect.vcheck.score.good", "level" to levelName(key))
        VideoCheckResult.SO_SO -> tr("detect.vcheck.score.soSo", "level" to levelName(key))
        VideoCheckResult.POOR -> tr("detect.vcheck.score.poor", "level" to levelName(key))
        else -> tr("detect.vcheck.score.unknown", "level" to levelName(key))
    }

    fun scoreWord(score: String?): String = when (score) {
        VideoCheckResult.GOOD -> tr("detect.vcheck.word.good")
        VideoCheckResult.SO_SO -> tr("detect.vcheck.word.soSo")
        VideoCheckResult.POOR -> tr("detect.vcheck.word.poor")
        else -> tr("detect.vcheck.word.unknown")
    }

    fun scoreColor(score: String?): Color = when (score) {
        VideoCheckResult.GOOD -> Palette.LIME
        VideoCheckResult.SO_SO -> Palette.YELLOW
        VideoCheckResult.POOR -> Palette.RED
        else -> Palette.FG_2
    }

    /** A better level for this video than [key] (B-83: "this video suits Basic only"), or null. */
    fun betterLevel(result: VideoCheckResult, key: String): String? {
        if (result.scoreFor(key) == VideoCheckResult.GOOD) return null
        return VideoCheckResult.KEYS.firstOrNull { it != key && result.scoreFor(it) == VideoCheckResult.GOOD }
    }

    /** The line of an outcome with no result. */
    fun noResult(outcome: VideoCheckOutcome?): String = when (outcome) {
        VideoCheckOutcome.Unavailable -> tr("detect.vcheck.unavailable")
        VideoCheckOutcome.TooSlow -> tr("detect.vcheck.tooSlow")
        is VideoCheckOutcome.Failed -> tr("detect.vcheck.failed")
        else -> tr("detect.vcheck.notRun")
    }
}

/**
 * A169: the content of the video check step. [running] is the page while the check runs: a progress line and the
 * slideshow. [result] is the page after it: the score, the found problems and their tips.
 */
internal object VideoCheckPage {
    private const val TEXT_WIDTH = 560

    private fun wrap(text: String, name: String, size: Float = 13.5f, color: Color = Palette.FG, weight: UiKit.Weight? = null) =
        WrapText(text, if (weight == null) UiKit.font(size) else UiKit.font(size, weight), color, 1.45f, TEXT_WIDTH).apply { this.name = name }

    /** The page while the check runs. [bar] and [count] are the progress parts that the wizard updates. */
    fun running(key: String, bar: ProgressLine, count: JLabel, tips: FilmingTips, rough: Boolean = false): JComponent {
        val line = if (rough) tr("detect.vcheck.rough.running") else tr("detect.vcheck.running", "level" to VideoCheckTexts.levelName(key))
        val check = DialogGroup(tr("detect.vcheck.title"), Material2MZ.VIDEOCAM, "detect-vcheck").apply {
            text(wrap(line, "detect-vcheck-text"))
            indented(JPanel(BorderLayout(10, 0)).apply {
                isOpaque = false
                add(bar, BorderLayout.CENTER)
                add(count, BorderLayout.EAST)
            }, 14, 12)
        }
        return Stack(gap = 12).apply {
            name = "detect-video-check"
            add(check)
            add(tipsGroup(tips))
        }
    }

    private fun tipsGroup(tips: FilmingTips) = DialogGroup(tr("detect.vcheck.tips"), Material2AL.LIGHTBULB, "detect-vcheck-tips").apply {
        indented(tips, 14, 12)
    }

    /**
     * The page after the check, for the level [key], with the [close] note under it. With no result (no check script,
     * a failed or a too slow check), the filming [tips] stay on the page.
     */
    fun result(outcome: VideoCheckOutcome?, key: String, close: String, tips: FilmingTips, rough: Boolean = false): JComponent {
        val result = (outcome as? VideoCheckOutcome.Done)?.result
        return Stack(gap = 12).apply {
            name = "detect-video-check"
            if (result == null) {
                add(DialogGroup(tr("detect.vcheck.title"), Material2MZ.VIDEOCAM, "detect-vcheck").apply {
                    text(wrap(VideoCheckTexts.noResult(outcome), "detect-vcheck-text"))
                })
                add(tipsGroup(tips))
            } else {
                add(scoreGroup(result, key, rough))
                add(problemsGroup(result, key))
                val score = result.scoreFor(key)
                if (score == VideoCheckResult.POOR) {
                    add(Callout(Material2MZ.WARNING, tr("detect.vcheck.poorWarning"), tr("detect.vcheck.poorStill")).apply {
                        name = "detect-vcheck-warning"
                    })
                }
            }
            add(WrapText(close, UiKit.font(13.5f), Palette.FG_2, 1.45f, TEXT_WIDTH).apply { name = "detect-notice-close" })
        }
    }

    /** [rough] (A194, A195: the release view, Rough only): no level names and no tip of a better level. */
    private fun scoreGroup(result: VideoCheckResult, key: String, rough: Boolean): DialogGroup {
        val score = result.scoreFor(key)
        return DialogGroup(tr("detect.vcheck.title"), Material2MZ.VIDEOCAM, "detect-vcheck").apply {
            showNote(VideoCheckTexts.scoreWord(score))
            note.foreground = VideoCheckTexts.scoreColor(score)
            note.name = "detect-vcheck-score"
            val line = if (rough) VideoCheckTexts.roughScoreLine(score) else VideoCheckTexts.scoreLine(score, key)
            text(wrap(line, "detect-vcheck-text", 14.5f, Palette.FG_STRONG, UiKit.Weight.SEMIBOLD))
            VideoCheckTexts.betterLevel(result, key)?.takeIf { !rough }?.let { better ->
                text(wrap(tr("detect.vcheck.better", "level" to VideoCheckTexts.levelName(better)), "detect-vcheck-better"))
            }
        }
    }

    private fun problemsGroup(result: VideoCheckResult, key: String): DialogGroup {
        val problems = result.problems(key)
        return DialogGroup(tr("detect.vcheck.problems"), Material2AL.LIGHTBULB, "detect-vcheck-problems").apply {
            if (problems.isEmpty()) {
                text(wrap(tr("detect.vcheck.noProblems"), "detect-vcheck-none"))
            }
            problems.forEachIndexed { i, item -> indented(problemRow(item, item.statusFor(key), i), 14, 10) }
            val unsure = result.unsure(key)
            if (unsure.isNotEmpty()) {
                val names = unsure.joinToString(", ") { VideoCheckTexts.checkName(it.id) }
                text(wrap(tr("detect.vcheck.unsure", "checks" to names), "detect-vcheck-unsure", 12.5f, Palette.FG_2))
            }
        }
    }

    /** One found problem: a colored mark, the check and its value, and the tip for the next video. */
    private fun problemRow(item: VideoCheckItem, status: String, index: Int): JComponent {
        val bad = status == VideoCheckItem.BAD
        val mark = JLabel(UiKit.icon(if (bad) Material2AL.ERROR else Material2MZ.WARNING, 18, if (bad) Palette.RED else Palette.YELLOW)).apply {
            verticalAlignment = JLabel.TOP
        }
        val head = VideoCheckTexts.value(item)?.let { tr("detect.vcheck.problem", "check" to VideoCheckTexts.checkName(item.id), "value" to it) }
            ?: VideoCheckTexts.checkName(item.id)
        val texts = Stack(gap = 2).apply {
            add(wrap(head, "detect-vcheck-problem-$index", 13.5f, Palette.FG_STRONG, UiKit.Weight.SEMIBOLD))
            (item.tipId?.let(VideoCheckTexts::tip))?.let { add(wrap(it, "detect-vcheck-tip-$index")) }
        }
        return object : JPanel(BorderLayout(10, 0)), HeightForWidth {
            override fun heightForWidth(width: Int): Int =
                max(mark.preferredSize.height, heightAtWidth(texts, (width - mark.preferredSize.width - 10 - 14).coerceAtLeast(1)))

            override fun getPreferredSize(): Dimension = super.getPreferredSize().let {
                if (width > 0) Dimension(it.width, heightForWidth(width)) else it
            }
        }.apply {
            isOpaque = false
            name = "detect-vcheck-row-$index"
            add(mark, BorderLayout.WEST)
            add(texts, BorderLayout.CENTER)
        }
    }
}
