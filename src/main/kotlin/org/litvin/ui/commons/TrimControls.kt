package org.litvin.ui.commons

import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.TrimRange
import org.litvin.i18n.tr
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * The side panel of the trim editor ([TrimEditor]), on the Trim sub-tab of the Colors & Transform tab (B-62) and in
 * the match range step of the detection wizard (A138): a header with the changed count and "Reset all", a card with
 * the length that the video keeps, and a card for each end of the trim. An end card shows the time, a large button
 * that sets the end to the playhead, and a "Go" button that seeks to the end. The trim has no change points.
 * [note] is a text above the cards, for example why the wizard asks for the range.
 * Component IDs: trim-panel, trim-reset, trim-status, trim-note, trim-summary, trim-start-card, trim-end-card,
 * trim-start-set, trim-end-set, trim-start-go, trim-end-go, trim-outside-banner, trim-hint
 */
internal class TrimControls(
    private val onSet: (TrimEnd) -> Unit,
    private val onGoTo: (TrimEnd) -> Unit,
    private val onReset: () -> Unit,
    note: String? = null,
    /** False: the hint under the cards does not show here (the detection wizard shows it above the video). */
    hintInPanel: Boolean = true,
    /** False: the yellow banner ([outsideBanner]) is not in this panel; the detection wizard shows it above the video. */
    bannerInPanel: Boolean = true,
) : JPanel(BorderLayout()) {
    internal val resetButton = ResetAllButton("trim-reset", tr("adjust.trim.reset")).apply { addActionListener { onReset() } }

    private val statusLabel = JLabel().apply { name = "trim-status" }
    private val header = SidePanelHeader(tr("adjust.trim"), statusLabel, resetButton)

    internal val summary = TrimSummary()

    internal val cards: Map<TrimEnd, TrimEndCard> = TrimEnd.entries.associateWith { end ->
        TrimEndCard(end, onSet = { onSet(end) }, onGoTo = { onGoTo(end) })
    }

    /** The number of points that the trim cuts off. The banner shows while it is more than 0. */
    private var outsideCount = 0

    /** The yellow banner: the trim cuts off points. The points stay in the project (B-62). */
    internal val outsideBanner = NoticeBox(
        text = { tr("adjust.trim.outside", "count" to outsideCount) },
        ikon = Material2OutlinedMZ.WARNING,
    ).apply {
        name = "trim-outside-banner"
        isVisible = false
    }

    /** The header status: "All at default" or "1 of 2 changed". */
    internal val statusText: String get() = statusLabel.text

    init {
        name = "trim-panel"
        isOpaque = true
        background = Palette.BG
        val hint = WrapText(tr("adjust.trim.hint"), UiKit.font(12f), Palette.FG_3).apply { name = "trim-hint" }
        val column = CardColumn().apply {
            if (note != null) add(WrapText(note, UiKit.font(13f), Palette.FG_2).apply { name = "trim-note" })
            add(summary)
            if (bannerInPanel) add(outsideBanner)
            TrimEnd.entries.forEach { add(cards.getValue(it)) }
            if (hintInPanel) add(hint)
        }
        add(header, BorderLayout.NORTH)
        add(column.inScrollPane(), BorderLayout.CENTER)
        render(AdjustmentsV1(), 0L, 0, 0)
    }

    /**
     * Shows the trim of [adjustments] on a source of [durationMs]. A duration of 0 or less is not known yet.
     * [pointCount] is the number of points of the project, and [pointsOutside] the number that the trim cuts off.
     */
    fun render(adjustments: AdjustmentsV1, durationMs: Long, pointCount: Int, pointsOutside: Int) {
        if (pointsOutside != outsideCount || outsideBanner.isVisible != (pointsOutside > 0)) {
            outsideCount = pointsOutside
            outsideBanner.isVisible = pointsOutside > 0
            outsideBanner.revalidate()
            outsideBanner.repaint()
        }
        val range = if (durationMs > 0) TrimRange.of(adjustments, durationMs) else null
        cards.getValue(TrimEnd.START).show(range?.startMs ?: adjustments.trimStartMs ?: 0L, changed = adjustments.trimStartMs != null)
        cards.getValue(TrimEnd.END).show(range?.endMs ?: adjustments.trimEndMs, changed = adjustments.trimEndMs != null)
        summary.show(range, durationMs, pointCount, pointsOutside)
        val changed = listOf(adjustments.trimStartMs, adjustments.trimEndMs).count { it != null }
        header.showChanged(changed, TrimEnd.entries.size)
    }

    internal companion object {
        /** "H:MM:SS", for example "1:23:43" ([TrimClock.clock]). */
        fun clock(ms: Long): String = TrimClock.clock(ms)

        /** "M:SS" under one hour, else "H:MM:SS" ([TrimClock.shortClock]). */
        fun shortClock(ms: Long): String = TrimClock.shortClock(ms)

        const val CARD_RADIUS = TrimClock.CARD_RADIUS
    }
}

/** The card "The video keeps": the kept length in large text, and the time cut off and the points under it. */
internal class TrimSummary : JComponent() {
    private val labelFont = UiKit.font(12.5f)
    private val bigFont = UiKit.font(32f, UiKit.Weight.BOLD)
    private val lineFont = UiKit.font(12.5f)

    /** The kept length, for example "1:23:43", or "--:--:--" while the source length is not known. */
    var keptText: String = UNKNOWN
        private set

    /** The line under the length, for example "8:57 cut off · all 46 points kept". */
    var detailText: String = ""
        private set

    private var outside = false

    init {
        name = "trim-summary"
        isOpaque = false
    }

    fun show(range: TrimRange?, durationMs: Long, pointCount: Int, pointsOutside: Int) {
        keptText = range?.let { TrimControls.clock(it.durationMs) } ?: UNKNOWN
        val cut = range?.let { tr("adjust.trim.cutOff", "cut" to TrimControls.shortClock(durationMs - it.durationMs)) }
        val points = when {
            pointsOutside > 0 -> tr("adjust.trim.pointsOutside", "count" to pointsOutside)
            pointCount > 0 -> tr("adjust.trim.allKept", "count" to pointCount)
            else -> null
        }
        detailText = listOfNotNull(cut, points).joinToString(" · ")
        outside = pointsOutside > 0
        repaint()
    }

    override fun getPreferredSize() = Dimension(200, HEIGHT_PX)
    override fun getMinimumSize() = preferredSize
    override fun getMaximumSize() = Dimension(Int.MAX_VALUE, HEIGHT_PX)

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width, height, TrimControls.CARD_RADIUS, Palette.CARD, Palette.LINE)
            UiKit.drawText(g2, tr("adjust.trim.keeps"), labelFont, Palette.FG_2, PAD, 14f, 18f)
            UiKit.drawText(g2, keptText, bigFont, Palette.FG_STRONG, PAD, 34f, 42f)
            if (detailText.isNotEmpty()) {
                UiKit.drawText(g2, detailText, lineFont, if (outside) Palette.RED_TEXT else Palette.FG_3, PAD, 80f, 18f)
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val HEIGHT_PX = 112
        const val PAD = 18f
        const val UNKNOWN = "-:--:--"
    }
}
