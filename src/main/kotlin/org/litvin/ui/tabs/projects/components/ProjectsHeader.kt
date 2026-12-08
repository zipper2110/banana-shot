package org.litvin.ui.tabs.projects.components

import org.litvin.AppInfo
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.scoring.Sport
import org.litvin.ui.commons.AnimatedAppMark
import org.litvin.ui.commons.MarkBall
import java.awt.AlphaComposite
import java.awt.Component
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.Timer
import kotlin.math.ceil
import org.litvin.ui.commons.Palette

/**
 * The brand at the top of the start panel: the app mark, the app name and the tagline.
 *
 * The header shows the sports one after the other (the author's review of 2026-12-08, decision 8 in
 * docs/table-tennis.md): the tagline names the sport, for example "Table Tennis Video Editor", and the mark shows the
 * ball of the sport. Tennis, padel, and beach tennis show the tennis ball. Table tennis shows a table tennis ball.
 */
class ProjectsHeader : JPanel() {
    private val taglines: List<String> = SPORTS.map { DisplayFormats.upper(tagline(it)) }
    private val tagline = BrandText(taglines.first(), ProjectsUi.trackedFont(11f, 0.12), 15, false, taglines)

    init {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.X_AXIS)
        val titleText = Box.createVerticalBox().apply {
            add(BrandText(AppInfo.NAME.uppercase(), ProjectsUi.trackedFont(20f, 0.06, ProjectsUi.Weight.BOLD), 24, true))
            add(tagline.apply { name = "projects-app-tagline" })
            alignmentY = Component.CENTER_ALIGNMENT
        }
        val balls = SPORTS.map { if (it.usesRallyScoring) MarkBall.TABLE_TENNIS else MarkBall.TENNIS }
        add(AnimatedAppMark(LOGO_SIZE, balls = balls, onBallChange = { index -> tagline.show(taglines[index]) }).apply {
            name = "projects-app-logo"
            alignmentY = Component.CENTER_ALIGNMENT
        })
        add(Box.createHorizontalStrut(12))
        add(titleText)
        add(Box.createHorizontalGlue())
        alignmentX = Component.LEFT_ALIGNMENT
    }

    override fun getMaximumSize(): Dimension = Dimension(Int.MAX_VALUE, preferredSize.height)

    /** The text of the tagline now. Tests read it. */
    internal val taglineText: String get() = tagline.text

    private companion object {
        const val LOGO_SIZE = 44

        /** The sports of the header, in the order of the app. */
        val SPORTS: List<Sport> = Sport.entries

        fun tagline(sport: Sport): String = when (sport) {
            Sport.TENNIS -> tr("app.tagline.tennis")
            Sport.PADEL -> tr("app.tagline.padel")
            Sport.BEACH_TENNIS -> tr("app.tagline.beachTennis")
            Sport.TABLE_TENNIS -> tr("app.tagline.tableTennis")
        }

        const val FADE_MILLIS = 300
    }

    /**
     * One line of the brand. It paints its own text, so the text never gets "...". Its width is the width of the
     * longest text of [texts], so that the layout does not move when the text changes. A new text fades in.
     */
    private class BrandText(
        var text: String,
        private val textFont: Font,
        private val lineHeight: Int,
        private val primary: Boolean,
        private val texts: List<String> = listOf(text),
    ) : JComponent() {
        private var fadeStart = 0L
        private val fade = Timer(16) {
            repaint()
            if (System.currentTimeMillis() - fadeStart >= FADE_MILLIS) (it.source as Timer).stop()
        }

        init {
            alignmentX = Component.LEFT_ALIGNMENT
        }

        /** Shows [value] with a short fade in. */
        fun show(value: String) {
            if (value == text) return
            text = value
            fadeStart = System.currentTimeMillis()
            fade.restart()
            repaint()
        }

        override fun removeNotify() {
            fade.stop()
            super.removeNotify()
        }

        override fun getPreferredSize() =
            Dimension(ceil(texts.maxOf { ProjectsUi.textWidth(it, textFont) }).toInt() + 4, lineHeight)
        override fun getMinimumSize() = preferredSize
        override fun getMaximumSize() = preferredSize

        override fun paintComponent(g: Graphics) {
            val g2 = ProjectsUi.smooth(g)
            try {
                val alpha = ((System.currentTimeMillis() - fadeStart).toFloat() / FADE_MILLIS).coerceIn(0f, 1f)
                if (alpha < 1f) g2.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha)
                ProjectsUi.drawText(
                    g2, text, textFont, if (primary) Palette.FG else Palette.FG_2, 0f, 0f, height.toFloat(),
                )
            } finally {
                g2.dispose()
            }
        }
    }
}
