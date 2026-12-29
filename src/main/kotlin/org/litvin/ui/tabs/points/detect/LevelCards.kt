package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.AdvancedOff
import org.litvin.i18n.tr
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Insets
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * Step 4 of the advanced detection plan (auto-detect, the S4 mockup design/advanced-review, views 1 to 4): the two level
 * cards on the step "Players and settings", over "More options". Only the paid app on a runner with an Advanced level
 * has them ([org.litvin.autodetect.DetectEngine.advancedLevel]); the free app has the page of 2.1.0.
 *
 * Each card has what the level finds and its time for this match. [off] puts Advanced off with the reason, and Basic is
 * selected. [onChange] runs when the user selects a level.
 */
internal class LevelCards(private val onChange: () -> Unit) : Stack(gap = 10) {
    /** True when Advanced is selected (and on). */
    val advancedSelected: Boolean get() = advanced.selected && off == null

    /** The reason why Advanced is off, or null when it can run. */
    var off: AdvancedOff? = null
        set(value) {
            if (field == value) return
            field = value
            offNote.isVisible = value != null
            offNote.set(value?.let(::offText).orEmpty(), NOTE_FONT, Palette.YELLOW_TEXT)
            advanced.enabledCard = value == null
            if (value != null) select(basic) else if (!chosenByUser) select(advanced)
            revalidate()
            repaint()
        }

    private var chosenByUser = false

    private val basic = Card(
        "detect-level-basic", tr("detect.levels.basic"), null, tr("detect.levels.basic.text"),
        listOf(tr("detect.levels.basic.item1"), tr("detect.levels.basic.item2"), tr("detect.levels.basic.item3")),
    )
    private val advanced = Card(
        "detect-level-advanced", tr("detect.levels.advanced"), tr("detect.levels.paid"), tr("detect.levels.advanced.text"),
        listOf(tr("detect.levels.advanced.item1"), tr("detect.levels.advanced.item2"), tr("detect.levels.advanced.item3")),
    )

    private val offNote = WrapText("", NOTE_FONT, Palette.YELLOW_TEXT, 1.45f, 520).apply {
        name = "detect-level-off"
        isVisible = false
    }

    init {
        name = "detect-levels"
        add(JLabel(tr("detect.levels.title")).apply { font = UiKit.font(13f, UiKit.Weight.BOLD); foreground = Palette.FG })
        add(TileRow(listOf(basic, advanced), gap = 16))
        add(offNote)
        listOf(basic, advanced).forEach { card ->
            card.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    if (!card.enabledCard) return
                    chosenByUser = true
                    select(card)
                    onChange()
                }
            })
        }
        select(advanced)
    }

    /**
     * The times of the two cards. [basicSeconds]: the Basic run, or null (not known yet); [addedSeconds]: the Advanced
     * part; [basicReady]: the Basic result of this match is ready, so Advanced adds only its part. [estimating]: the
     * estimate runs.
     */
    fun showTimes(basicSeconds: Double?, addedSeconds: Double?, basicReady: Boolean, estimating: Boolean) {
        fun about(seconds: Double) = tr("detect.time.about", "time" to DetectTexts.duration(seconds.toLong()))
        when {
            basicReady -> basic.time(tr("detect.levels.ready"), tr("detect.levels.basic.readyNote"))
            estimating -> basic.time(tr("detect.level.estimating"), "")
            basicSeconds != null -> basic.time(about(basicSeconds), tr("detect.levels.basic.note"))
            else -> basic.time("", "")
        }
        val total = when {
            addedSeconds == null -> null
            basicReady -> addedSeconds
            basicSeconds != null -> basicSeconds + addedSeconds
            else -> null
        }
        when {
            off != null -> advanced.time("", "")
            basicReady && total != null -> advanced.time("+ " + about(total), tr("detect.levels.advanced.readyNote", "time" to DetectTexts.duration(total.toLong())))
            estimating -> advanced.time(tr("detect.level.estimating"), "")
            total != null -> advanced.time(about(total), tr("detect.levels.advanced.note"))
            else -> advanced.time("", "")
        }
        revalidate()
        repaint()
    }

    private fun select(card: Card) {
        basic.selected = card === basic
        advanced.selected = card === advanced
    }

    private fun offText(off: AdvancedOff): String = when (off.kind) {
        AdvancedOff.Kind.NO_LAB, AdvancedOff.Kind.NO_CUDA -> tr("detect.levels.off.computer")
        AdvancedOff.Kind.DOUBLES -> tr("detect.levels.off.doubles")
        AdvancedOff.Kind.SEVERAL_FILES -> tr("detect.levels.off.files", "count" to off.files)
    }

    private companion object {
        val TEXT_FONT: java.awt.Font = UiKit.font(13.5f)
        val ITEM_FONT: java.awt.Font = UiKit.font(13f)
        val NOTE_FONT: java.awt.Font = UiKit.font(12.5f)
    }

    /** One level card (.level of the mockup): the radio mark, the name, the tag, the text, the list and the time. */
    private class Card(id: String, title: String, tag: String?, private val text: String, private val items: List<String>) : JPanel(null), HeightForWidth {
        var selected = false
            set(value) {
                field = value
                repaint()
            }

        var enabledCard = true
            set(value) {
                field = value
                cursor = Cursor.getPredefinedCursor(if (value) Cursor.HAND_CURSOR else Cursor.DEFAULT_CURSOR)
                val color = if (value) Palette.FG else Palette.FG_3
                titleLabel.foreground = color
                textPart.set(text, TEXT_FONT, if (value) Palette.FG_2 else Palette.FG_3)
                itemParts.forEachIndexed { i, part -> part.set(item(items[i]), ITEM_FONT, color) }
                repaint()
            }

        private val titleLabel = JLabel(title).apply { font = UiKit.font(17f, UiKit.Weight.BOLD); foreground = Palette.FG }
        private val tagLabel = tag?.let {
            JLabel(org.litvin.i18n.DisplayFormats.upper(it)).apply { font = UiKit.font(10.5f, UiKit.Weight.BOLD); foreground = Palette.LIME }
        }
        private val textPart = WrapText(text, TEXT_FONT, Palette.FG_2, 1.45f, 360)
        private val itemParts = items.map { WrapText(item(it), ITEM_FONT, Palette.FG, 1.4f, 360) }

        private fun item(text: String) = "\u2713  $text"
        private val timeValue = JLabel().apply { font = UiKit.font(18f, UiKit.Weight.BOLD); foreground = Palette.FG; name = "$id-time" }
        private val timeNote = WrapText("", NOTE_FONT, Palette.FG_2, 1.4f, 260).apply { name = "$id-time-note" }
        private val body = Stack(pad = Insets(0, INDENT, 0, 0), gap = 8).apply {
            add(textPart, gapAfter = 10)
            itemParts.forEach { add(it, gapAfter = 2) }
        }

        init {
            name = id
            isOpaque = false
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            add(titleLabel)
            tagLabel?.let { add(it) }
            add(body)
            add(timeValue)
            add(timeNote)
        }

        fun time(value: String, note: String) {
            timeValue.text = value
            timeNote.set(note, NOTE_FONT, Palette.FG_2)
            timeValue.isVisible = value.isNotEmpty()
            timeNote.isVisible = note.isNotEmpty()
        }

        private val hasTime get() = timeValue.isVisible || timeNote.isVisible

        private fun timeHeight(width: Int): Int {
            if (!hasTime) return 0
            val noteW = (width - 2 * PAD_X - INDENT - timeValue.preferredSize.width - 18).coerceAtLeast(80)
            return 12 + 1 + 12 + maxOf(timeValue.preferredSize.height, if (timeNote.isVisible) heightAtWidth(timeNote, noteW) else 0)
        }

        override fun heightForWidth(width: Int): Int =
            PAD_TOP + titleLabel.preferredSize.height + 10 + heightAtWidth(body, width - 2 * PAD_X) + timeHeight(width) + PAD_BOTTOM

        override fun getPreferredSize() = Dimension(420, heightForWidth(420))

        override fun doLayout() {
            val w = width - 2 * PAD_X
            val t = titleLabel.preferredSize
            titleLabel.setBounds(PAD_X + INDENT, PAD_TOP, t.width, t.height)
            tagLabel?.let { val d = it.preferredSize; it.setBounds(width - PAD_X - d.width - 8, PAD_TOP + (t.height - d.height) / 2, d.width, d.height) }
            var y = PAD_TOP + t.height + 10
            val bh = heightAtWidth(body, w)
            body.setBounds(PAD_X, y, w, bh)
            y += bh
            lineY = y + 12
            if (hasTime) {
                y += 25
                val v = timeValue.preferredSize
                timeValue.setBounds(PAD_X + INDENT, y, v.width, v.height)
                val nx = PAD_X + INDENT + v.width + 18
                val nw = (width - PAD_X - nx).coerceAtLeast(80)
                timeNote.setBounds(nx, y + 4, nw, heightAtWidth(timeNote, nw))
            }
        }

        private var lineY = 0

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val fill = when {
                    !enabledCard -> Palette.PANEL_DIM
                    selected -> Palette.LIME_TINT
                    else -> Palette.CARD
                }
                val line = if (selected && enabledCard) Palette.LIME_LINE else Palette.LINE_2
                UiKit.paintBox(g2, 0, 0, width - 1, height - 1, RADIUS, fill, line)
                // the radio mark
                val r = 9
                val cx = PAD_X + r
                val cy = PAD_TOP + titleLabel.preferredSize.height / 2
                g2.color = if (selected && enabledCard) Palette.LIME else if (enabledCard) Palette.LINE_5 else Palette.LINE_3
                g2.stroke = java.awt.BasicStroke(2f)
                g2.drawOval(cx - r, cy - r, 2 * r, 2 * r)
                if (selected && enabledCard) g2.fillOval(cx - 5, cy - 5, 10, 10)
                tagLabel?.let {
                    g2.color = Palette.LIME_TINT_2
                    val b = it.bounds
                    g2.fillRoundRect(b.x - 8, b.y - 3, b.width + 16, b.height + 6, 20, 20)
                }
                if (hasTime) {
                    g2.color = Palette.LINE_2
                    g2.fillRect(PAD_X + INDENT, lineY, width - 2 * PAD_X - INDENT, 1)
                }
            } finally {
                g2.dispose()
            }
        }

        private companion object {
            const val PAD_X = 20
            const val PAD_TOP = 18
            const val PAD_BOTTOM = 16
            const val INDENT = 32
            const val RADIUS = 12
        }
    }
}

/** Sets the one text of [this] with [font] and [color]. */
private fun WrapText.set(text: String, font: java.awt.Font, color: java.awt.Color) {
    runs = listOf(TextRun(text, font, color))
}
