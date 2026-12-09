package org.litvin.ui.commons

import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.i18n.tr
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.JPanel

/** The two ends of the trim (B-62). */
enum class TrimEnd { START, END }

/** The time texts of the trim UI (B-62), and the corner radius of its cards. */
internal object TrimClock {
    /** "H:MM:SS", for example "1:23:43". */
    fun clock(ms: Long): String {
        val seconds = ms.coerceAtLeast(0L) / 1000
        val text = StringBuilder().append(seconds / 3600).append(':')
        fun two(value: Long) = text.append(if (value < 10) "0" else "").append(value)
        two(seconds / 60 % 60).append(':')
        two(seconds % 60)
        return text.toString()
    }

    /** "M:SS" under one hour, else "H:MM:SS". For the time that the trim cuts off. */
    fun shortClock(ms: Long): String {
        if (ms >= 3_600_000) return clock(ms)
        val seconds = ms.coerceAtLeast(0L) / 1000
        val rest = seconds % 60
        return "${seconds / 60}:${if (rest < 10) "0" else ""}$rest"
    }

    const val CARD_RADIUS = 10
}

/**
 * The card of one end of the trim: the name and the time on the first line, and under it a large button that sets
 * the end to the playhead and a "Go" button that seeks to the end. The start button is lime, the end button has a
 * lime border, so the two ends look different.
 */
internal class TrimEndCard(val end: TrimEnd, onSet: () -> Unit, onGoTo: () -> Unit) : JPanel(null) {
    private val key = end.name.lowercase()

    val setButton = UiButton(
        tr(if (end == TrimEnd.START) "adjust.trim.startAtPosition" else "adjust.trim.endAtPosition"),
        kind = if (end == TrimEnd.START) UiButton.Kind.LIME else UiButton.Kind.LIME_OUTLINE,
        buttonHeight = BUTTON_HEIGHT,
        fontSize = 13.5f,
    ).apply {
        name = "trim-$key-set"
        // A long translation (de, qps) shows in 2 lines in a narrow column (A153).
        wrap = true
        toolTipText = tr("adjust.trim.setHere.tooltip")
        isFocusable = false
        addActionListener { onSet() }
    }

    val goButton = UiButton(tr("adjust.trim.go"), Material2OutlinedAL.ARROW_FORWARD, buttonHeight = BUTTON_HEIGHT).apply {
        name = "trim-$key-go"
        toolTipText = tr("adjust.trim.goTo.tooltip")
        isFocusable = false
        addActionListener { onGoTo() }
    }

    private val label = tr(if (end == TrimEnd.START) "adjust.trim.start" else "adjust.trim.end")
    private val labelFont = UiKit.font(13f)
    private val timeFont = UiKit.font(20f, UiKit.Weight.BOLD)

    /** The shown time, or null while the end of the source is not known. */
    var timeMs: Long? = null
        private set
    private var changed = false

    /** The time text, for example "0:04:12", or "-:--:--" while the time is not known. */
    val timeText: String get() = timeMs?.let { TrimClock.clock(it) } ?: "-:--:--"

    init {
        name = "trim-$key-card"
        isOpaque = false
        add(setButton)
        add(goButton)
    }

    fun show(ms: Long?, changed: Boolean) {
        if (timeMs == ms && this.changed == changed) return
        timeMs = ms
        this.changed = changed
        goButton.isEnabled = ms != null
        repaint()
    }

    override fun getPreferredSize() = Dimension(200, HEIGHT_PX)
    override fun getMinimumSize() = preferredSize
    override fun getMaximumSize() = Dimension(Int.MAX_VALUE, HEIGHT_PX)

    override fun doLayout() {
        val go = goButton.preferredSize.width + 8
        val top = BUTTON_TOP
        goButton.setBounds(width - PAD - go, top, go, BUTTON_HEIGHT)
        setButton.setBounds(PAD, top, width - PAD * 2 - go - GAP, BUTTON_HEIGHT)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width, height, TrimClock.CARD_RADIUS, Palette.CARD, Palette.LINE)
            UiKit.drawText(g2, label, labelFont, Palette.FG_2, PAD.toFloat(), 12f, 30f)
            val time = timeText
            val timeColor = if (changed) Palette.FG_STRONG else Palette.FG_3
            UiKit.drawText(g2, time, timeFont, timeColor, width - PAD - UiKit.textWidth(time, timeFont), 12f, 30f)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val HEIGHT_PX = 112
        const val PAD = 18
        const val GAP = 8
        const val BUTTON_TOP = 52
        const val BUTTON_HEIGHT = 42
    }
}
