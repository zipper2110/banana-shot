package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.material2.Material2OutlinedAL
import org.litvin.i18n.DisplayFormats
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.GradientPaint
import java.awt.Graphics
import java.awt.Rectangle
import java.awt.geom.RoundRectangle2D
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.Scrollable
import javax.swing.ScrollPaneConstants
import javax.swing.SwingConstants
import kotlin.math.ceil

// Option B of the wizard redesign ("Focus card", the user, 2026-12-16): the parts of the wizard steps 0 to 5. Each
// step is one card in the middle of the tab: a drawn picture with an eyebrow, a title and a short text at the top
// (FocusHero), the parts of the step (tiles, boxes, notes), and the action bar at the bottom (FocusFoot). Over the card,
// the progress of the six steps (FocusSteps).
//
// Fit (the user, 2026-12-17: each page fits the work areas 1280x700, 1366x728 and 1536x824 at 100 % in all languages):
// the action bar stays at the bottom of the card, and only the part above it can scroll. On a low tab the card first
// makes its picture smaller, then hides it.

/** The sizes of the focus pages. */
internal object FocusLayout {
    /** The widest card. The progress row has the width of the card. */
    const val CARD_MAX = 900

    /** The detection step has two columns, so its card is wider. */
    const val WIDE_CARD_MAX = 1040

    // The sizes of the option B mockups (design/detect-wizard-redesign/shared.css, .b-shell and .b-progress; S3 2026-12-17)
    const val PAGE_PAD_X = 32
    const val PAGE_TOP = 26
    const val PAGE_BOTTOM = 32
    const val STEPS_HEIGHT = 20
    const val STEPS_GAP = 18
    const val CARD_RADIUS = 14
    const val BOX_RADIUS = 10

    /** The gap between the parts of the card. */
    const val PART_GAP = 18

    /** The main button of a step (.btn-lg): higher than a dialog button, with a larger text. */
    const val BIG_BUTTON_HEIGHT = 40
    const val BIG_BUTTON_FONT = 14f

    /** A normal button of a card (.btn). */
    const val BUTTON_HEIGHT = 32
    const val BUTTON_FONT = 13f
}

/**
 * How much room a card takes. [FULL] has the large picture; [SMALL] a smaller picture and less padding; [TIGHT] no
 * picture and the least padding, for a low window.
 */
internal enum class Density(
    val pictureHeight: Int,
    /** The space over and under the texts of the hero. */
    val heroPadY: Int,
    /** The space over the main part. */
    val padY: Int,
    /** The space under the main part. */
    val mainBottom: Int,
    val padX: Int,
    val footPadY: Int,
) {
    // FULL: .b-hero padding 28 32, .b-main padding 24 32 28, .b-foot padding 16 32
    FULL(150, 28, 24, 28, 32, 16),
    SMALL(104, 16, 16, 16, 28, 12),
    TIGHT(0, 10, 10, 10, 24, 10),
}

/**
 * The color of a part: lime (good, next), yellow (warning), red (error), orange (a warning that is not an error: the
 * format mismatch), blue (information) or neutral.
 */
internal enum class Tone {
    LIME, YELLOW, RED, ORANGE, BLUE, NEUTRAL;

    /** The color of an icon, a bar or a dot. */
    val ink: Color
        get() = when (this) {
            LIME -> Palette.LIME
            YELLOW -> Palette.YELLOW
            RED -> Palette.RED
            ORANGE -> Palette.ORANGE
            BLUE -> Palette.BLUE
            NEUTRAL -> Palette.FG_3
        }

    /** The color of a title in a box of the tone (.callout b, .chip of the mockups). */
    val text: Color
        get() = when (this) {
            LIME -> Palette.LIME
            YELLOW -> Palette.YELLOW
            RED -> Palette.RED
            ORANGE -> Palette.ORANGE
            BLUE -> Palette.BLUE
            NEUTRAL -> Palette.FG
        }

    /** The background of a box: --lime-tint 8 %, --yellow-tint 9 %, --red-tint 10 %, orange 12 %, --blue-tint 12 %. */
    val fill: Color
        get() = when (this) {
            LIME -> Palette.withAlpha(ink, 20)
            YELLOW -> Palette.withAlpha(ink, 23)
            RED -> Palette.withAlpha(ink, 26)
            ORANGE -> Palette.withAlpha(ink, 31)
            BLUE -> Palette.withAlpha(ink, 31)
            NEUTRAL -> Palette.PANEL_DIM
        }

    /** The border of a box: --lime-edge 22 %, --yellow-line 35 %, --red-line 40 %, orange 45 %, blue 40 % (.callout.preview). */
    val line: Color
        get() = when (this) {
            LIME -> Palette.withAlpha(ink, 56)
            YELLOW -> Palette.withAlpha(ink, 89)
            RED -> Palette.withAlpha(ink, 102)
            ORANGE -> Palette.withAlpha(ink, 115)
            BLUE -> Palette.withAlpha(ink, 102)
            NEUTRAL -> Palette.LINE
        }

    /** The circle behind an icon. */
    val disc: Color get() = if (this == NEUTRAL) Palette.RAISED else Palette.withAlpha(ink, 56)
}

/** The state of one segment of the progress row or of the steps of a run. */
internal enum class SegState { DONE, NOW, TODO, FAILED, STOPPED, AGAIN }

private fun segColor(state: SegState): Color = when (state) {
    SegState.DONE -> Palette.LIME_LINE
    SegState.NOW -> Palette.LIME_FILL
    SegState.TODO -> Palette.TRACK
    SegState.FAILED -> Palette.RED
    SegState.STOPPED, SegState.AGAIN -> Palette.YELLOW
}

/** A small uppercase label over a title, for example "BEFORE YOU START". */
internal fun eyebrow(text: String, color: Color = Palette.LIME, id: String? = null): JLabel = object : JLabel(DisplayFormats.upper(text)) {
    // The label measures the text without the letter spacing, so it adds the width of the spacing.
    override fun getPreferredSize(): Dimension = super.getPreferredSize().let {
        Dimension(maxOf(ceil(UiKit.textWidth(this.text, font)).toInt() + 4, getFontMetrics(font).stringWidth(this.text) + 2), it.height)
    }
}.apply {
    name = id
    font = UiKit.trackedFont(10.5f, 0.12, UiKit.Weight.BOLD)
    foreground = color
}

/** The main button of a step: a large button. */
internal fun bigButton(text: String, id: String, ikon: Ikon? = null, kind: UiButton.Kind = UiButton.Kind.LIME, tip: String? = null, action: () -> Unit) =
    UiButton(text, ikon, kind, FocusLayout.BIG_BUTTON_HEIGHT, FocusLayout.BIG_BUTTON_FONT, padX = 20, iconSize = 18, gap = 7,
        disabledAlpha = 0.4f, weight = UiKit.Weight.SEMIBOLD).apply {
        name = id
        toolTipText = tip
        // The mockups put the arrow of "Next" after the text
        iconAfter = ikon == Material2OutlinedAL.ARROW_FORWARD
        addActionListener { action() }
    }

/** A normal button of a card (.btn of the mockups): 32 high, a 13 px text. */
internal fun focusButton(text: String, id: String, ikon: Ikon? = null, kind: UiButton.Kind = UiButton.Kind.SECONDARY, tip: String? = null, action: () -> Unit) =
    UiButton(text, ikon, kind, FocusLayout.BUTTON_HEIGHT, FocusLayout.BUTTON_FONT, padX = 14, iconSize = 18, gap = 7, disabledAlpha = 0.4f).apply {
        name = id
        toolTipText = tip
        iconAfter = ikon == Material2OutlinedAL.ARROW_FORWARD
        addActionListener { action() }
    }

/**
 * The progress of the six steps over the card: "Step 2 of 6 · Match range" at the left, a short segment for each step,
 * and "Next: Players and settings" at the right. A narrow row hides the "Next" text first.
 */
internal class FocusSteps : JPanel(null) {
    private val stepLabel = JLabel().apply {
        name = "detect-focus-step"
        font = UiKit.font(12.5f)
        foreground = Palette.FG_2
    }
    private val nameLabel = JLabel().apply {
        name = "detect-focus-name"
        font = UiKit.font(12.5f, UiKit.Weight.BOLD)
        foreground = Palette.FG
    }
    private val nextLabel = JLabel().apply {
        name = "detect-focus-next"
        font = UiKit.font(12.5f)
        foreground = Palette.FG_2
    }

    /** The state of each segment. */
    var segments: List<SegState> = emptyList()
        private set
    private var bar = Rectangle()

    init {
        name = "detect-wizard-steps"
        isOpaque = false
        add(stepLabel)
        add(nameLabel)
        add(nextLabel)
    }

    /** Shows "[step] [title]", the [segments], and "[next]" (null: no next text). */
    fun show(step: String, title: String, next: String?, segments: List<SegState>) {
        stepLabel.text = step
        nameLabel.text = title
        nextLabel.text = next.orEmpty()
        this.segments = segments
        revalidate()
        repaint()
    }

    /** The texts of the row, for the tests. */
    internal val texts: List<String> get() = listOf(stepLabel.text, nameLabel.text, nextLabel.text.takeIf { nextLabel.isVisible }.orEmpty())

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX, FocusLayout.STEPS_HEIGHT)

    override fun doLayout() {
        val s = stepLabel.preferredSize
        val n = nameLabel.preferredSize
        fun y(d: Dimension) = (height - d.height) / 2
        stepLabel.setBounds(0, y(s), s.width, s.height)
        nameLabel.setBounds(s.width + NAME_GAP, y(n), n.width, n.height)
        val left = s.width + NAME_GAP + n.width + GAP
        var right = width
        val next = nextLabel.preferredSize
        nextLabel.isVisible = nextLabel.text.isNotBlank() && right - left - next.width - GAP >= MIN_BAR
        if (nextLabel.isVisible) {
            nextLabel.setBounds(width - next.width, y(next), next.width, next.height)
            right = width - next.width - GAP
        }
        bar = Rectangle(left, height / 2 - 2, (right - left).coerceAtLeast(0), 5)
    }

    override fun paintComponent(g: Graphics) {
        if (segments.isEmpty() || bar.width <= 0) return
        val g2 = UiKit.smooth(g)
        try {
            val n = segments.size
            val w = (bar.width - SEG_GAP * (n - 1)).toDouble() / n
            segments.forEachIndexed { i, state ->
                val x = bar.x + i * (w + SEG_GAP)
                g2.color = segColor(state)
                g2.fill(RoundRectangle2D.Double(x, bar.y.toDouble(), w, bar.height.toDouble(), 6.0, 6.0))
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val NAME_GAP = 4
        const val GAP = 14
        const val SEG_GAP = 6
        const val MIN_BAR = 160
    }
}

/**
 * The top of a card: the picture [picture] at the left, and at the right an eyebrow, the title, a short text ([lede])
 * and [extras] (chips, a meta line, a choice). The background goes from [Palette.PANEL_DIM] to [Palette.CARD].
 */
internal class FocusHero(
    private val picture: JComponent?,
    eyebrow: String,
    title: String,
    lede: String?,
    extras: List<JComponent> = emptyList(),
    eyebrowColor: Color = Palette.LIME,
    /** The width of the picture for its height: most pictures are 220 x 150. */
    private val pictureAspect: Double = 220.0 / 150.0,
    titleId: String? = null,
    ledeId: String? = null,
    titleSize: Float = 24f,
    textGap: Int = TEXT_GAP,
    /**
     * The width of the text column, or null. With a column (.b3-hero of step 3: a grid of 1fr and 330 px, a gap of 26,
     * a padding of 22 28), the picture at FULL takes the rest of the width. A smaller density gives the picture
     * [SMALL_COLUMN_PICTURE] px of height and the texts the rest.
     */
    private val textColumn: Int? = null,
    /** The gap between the lede and the [extras]: step 5 (.b-hero .chips) adds a margin of 12 px to the 8 px gap. */
    extrasGap: Int = textGap,
    /**
     * True: a TIGHT card also shows the picture, as tall as the texts at its right, so the hero does not get higher
     * (step 1, the user 2026-12-17: "Let it have a small one"). False: a TIGHT card has no picture.
     */
    private val tightPicture: Boolean = false,
    /**
     * The height of the picture for the height of the density: step 0 shows a count under the clips, so its picture
     * is higher than the 150 px of the others (the author, 2026-12-18: design/detect-earlier-run).
     */
    private val pictureHeightFactor: Double = 1.0,
) : JPanel(null), HeightForWidth {
    private val texts = Stack(gap = textGap)

    /** The density of the card. [FocusCard.fit] sets it while it lays out the card, so a change does not revalidate. */
    var density = Density.FULL

    init {
        isOpaque = false
        // .eyebrow, .h1 (600 24px/1.25, -.01em, --fg) and .lede (14px/1.55, --fg-2), 8 px apart (.col.gap-8)
        texts.add(eyebrow(eyebrow, eyebrowColor, "detect-hero-eyebrow"))
        val titleText = WrapText(title, UiKit.trackedFont(titleSize, -0.01, UiKit.Weight.SEMIBOLD), Palette.FG, 1.25f, 520).apply { name = titleId }
        texts.add(titleText)
        lede?.let { texts.add(WrapText(it, UiKit.font(14f), Palette.FG_2, 1.55f, 520).apply { name = ledeId }) }
        // A larger gap before the extras: a spacer, which a TIGHT card does not show
        if (lede != null && extras.isNotEmpty() && extrasGap > textGap) {
            val extra = extrasGap - textGap
            texts.add(object : JComponent(), DensityAware {
                override var density = Density.FULL
                    set(v) {
                        field = v
                        isVisible = v != Density.TIGHT
                    }

                override fun getPreferredSize() = Dimension(1, extra - textGap)
            }, gapAfter = textGap)
        }
        extras.forEach { texts.add(it) }
        picture?.let { add(it) }
        add(texts)
    }

    private val padX get() = if (textColumn != null && density == Density.FULL) COLUMN_PAD_X else density.padX
    private val padY get() = if (textColumn != null && density == Density.FULL) COLUMN_PAD_Y else density.heroPadY
    private val smallTight get() = tightPicture && density == Density.TIGHT && textColumn == null
    private val gap get() = if (textColumn != null) COLUMN_GAP else if (smallTight) TIGHT_PICTURE_GAP else PICTURE_GAP

    private fun pictureSize(width: Int = this.width.takeIf { it > 0 } ?: FocusLayout.CARD_MAX): Dimension? {
        if (picture != null && smallTight) return tightPictureSize(width)
        if (picture == null || density.pictureHeight <= 0) return null
        val column = textColumn ?: (density.pictureHeight * pictureHeightFactor).toInt().let { h -> return Dimension((h * pictureAspect).toInt(), h) }
        val full = (width - 2 * padX - gap - column).coerceAtLeast(1)
        val w = if (density == Density.FULL) full else minOf(full, (SMALL_COLUMN_PICTURE * pictureAspect).toInt())
        return Dimension(w, (w / pictureAspect).toInt())
    }

    /**
     * The picture of a TIGHT card: as tall as the texts at its right. The texts get narrower by the width of the
     * picture, so their height is found again with that width, and the picture takes the smaller height.
     */
    private fun tightPictureSize(width: Int): Dimension? {
        fun textsHeight(pictureHeight: Int) =
            heightAtWidth(texts, (width - 2 * padX - (pictureHeight * pictureAspect).toInt() - gap).coerceAtLeast(160))
        val first = minOf(textsHeight(TIGHT_PICTURE_MIN), Density.SMALL.pictureHeight)
        val h = minOf(first, textsHeight(first))
        return if (h < TIGHT_PICTURE_MIN) null else Dimension((h * pictureAspect).toInt(), h)
    }

    private fun textWidth(width: Int): Int {
        val pic = pictureSize(width)
        return (width - 2 * padX - (if (pic != null) pic.width + gap else 0)).coerceAtLeast(160)
    }

    // + 1: the line under the hero (.b-hero border-bottom), as in the mockup
    override fun heightForWidth(width: Int): Int =
        2 * padY + maxOf(pictureSize(width)?.height ?: 0, heightAtWidth(texts, textWidth(width))) + LINE

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX, heightForWidth(FocusLayout.CARD_MAX))

    override fun doLayout() {
        val pic = pictureSize(width)
        val textW = textWidth(width)
        val textH = heightAtWidth(texts, textW)
        val inner = height - LINE - 2 * padY
        var x = padX
        if (picture != null) {
            picture.isVisible = pic != null
            if (pic != null) {
                picture.setBounds(x, padY + (inner - pic.height) / 2, pic.width, pic.height)
                x += pic.width + gap
            }
        }
        texts.setBounds(x, padY + (inner - textH) / 2, textW, textH)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.paint = GradientPaint(0f, 0f, Palette.PANEL_DIM, 0f, height.toFloat(), Palette.CARD)
            g2.fillRect(0, 0, width, height)
            g2.color = Palette.LINE
            g2.fillRect(0, height - 1, width, 1)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val LINE = 1
        const val PICTURE_GAP = 28
        /** The gap at the right of the small picture of a TIGHT card, and its smallest height. */
        const val TIGHT_PICTURE_GAP = 20
        const val TIGHT_PICTURE_MIN = 48
        const val TEXT_GAP = 8
        const val COLUMN_PAD_X = 28
        const val COLUMN_PAD_Y = 22
        const val COLUMN_GAP = 26
        const val SMALL_COLUMN_PICTURE = 150
    }
}

/**
 * The action bar at the bottom of a card: [left] parts at the left (for example "Erase"), [right] parts at the right
 * (the main button last), and a short [note]. With parts at the left, the note is next to the right parts; else it is
 * at the left. A note that does not fit in the row goes over the row. [detail] is a line over the row for a message of
 * the wizard (an error).
 */
internal class FocusFoot : JPanel(null), HeightForWidth {
    /** The message line of the wizard: hidden while it has no text. */
    val detail = JLabel(" ").apply {
        name = "detect-detail"
        font = UiKit.font(12.5f)
        isVisible = false
    }
    private var left: List<JComponent> = emptyList()
    private var right: List<JComponent> = emptyList()
    private var note: WrapText? = null
    private var noteIcon: JLabel? = null

    /** The density of the card. [FocusCard.fit] sets it while it lays out the card, so a change does not revalidate. */
    var density = Density.FULL

    init {
        name = "detect-button-row"
        isOpaque = false
        add(detail)
    }

    /** Sets the parts of the bar. */
    fun set(left: List<JComponent>, right: List<JComponent>, note: String? = null, noteColor: Color = Palette.FG_2, noteIcon: Ikon? = null) {
        (this.left + this.right).forEach(::remove)
        this.note?.let(::remove)
        this.noteIcon?.let(::remove)
        this.left = left
        this.right = right
        // .muted.small of the mockups: 12/1.45
        this.note = note?.takeIf { it.isNotBlank() }?.let {
            WrapText(it, UiKit.font(12f), noteColor, 1.45f, 400).apply { name = "detect-foot-note" }
        }
        // An icon before the note (18 px and a space), for example the warning of "below the minimum"
        this.noteIcon = noteIcon?.takeIf { this.note != null }?.let { JLabel(UiKit.icon(it, 18, noteColor)) }
        (left + right).forEach { add(it) }
        this.note?.let { add(it) }
        this.noteIcon?.let { add(it) }
        revalidate()
        repaint()
    }

    /** Shows [text] in [color] over the buttons; a blank text hides the line. */
    fun say(text: String, color: Color) {
        detail.text = text.ifBlank { " " }
        detail.foreground = if (color == Palette.RED) Palette.RED_TEXT else color
        detail.isVisible = text.isNotBlank()
        revalidate()
        repaint()
    }

    /** The room of the icon before the note. */
    private fun iconRoom() = noteIcon?.let { it.preferredSize.width + ICON_GAP } ?: 0

    /** The height of the note with its icon at [width]. */
    private fun noteHeight(n: WrapText, width: Int) = maxOf(heightAtWidth(n, width - iconRoom()), noteIcon?.preferredSize?.height ?: 0)

    private val shownLeft get() = left.filter { it.isVisible }
    private val shownRight get() = right.filter { it.isVisible }
    private fun rowWidth(parts: List<JComponent>) = parts.sumOf { it.preferredSize.width } + GAP * (parts.size - 1).coerceAtLeast(0)
    private fun rowHeight() = (shownLeft + shownRight).maxOfOrNull { it.preferredSize.height } ?: 0

    /** The room for the note in the row, between the left and the right parts. */
    private fun noteRoom(width: Int): Int {
        val inner = width - 2 * density.padX
        val l = rowWidth(shownLeft)
        val r = rowWidth(shownRight)
        return inner - l - r - (if (l > 0) NOTE_GAP else 0) - (if (r > 0) NOTE_GAP else 0)
    }

    private fun noteInRow(width: Int): Boolean {
        val n = note ?: return true
        val room = noteRoom(width)
        return room >= MIN_NOTE && noteHeight(n, room) <= maxOf(rowHeight(), 1) + 6
    }

    override fun heightForWidth(width: Int): Int {
        val inner = width - 2 * density.padX
        // the line over the foot (.b-foot border-top), as in the mockup
        var h = 1 + 2 * density.footPadY
        if (detail.isVisible) h += detail.preferredSize.height + LINE_GAP
        val n = note
        h += if (n != null && !noteInRow(width)) noteHeight(n, inner) + LINE_GAP + rowHeight() else maxOf(rowHeight(), n?.let { noteHeight(it, noteRoom(width)) } ?: 0)
        return h
    }

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX, heightForWidth(FocusLayout.CARD_MAX))

    override fun doLayout() {
        val inner = width - 2 * density.padX
        var y = 1 + density.footPadY
        if (detail.isVisible) {
            val h = detail.preferredSize.height
            detail.setBounds(density.padX, y, inner, h)
            y += h + LINE_GAP
        }
        val n = note
        val inRow = noteInRow(width)
        if (n != null && !inRow) {
            val h = noteHeight(n, inner)
            placeNote(n, density.padX, y, inner)
            y += h + LINE_GAP
        }
        val rowH = maxOf(rowHeight(), if (n != null && inRow) noteHeight(n, noteRoom(width)) else 0)
        var x = density.padX
        shownLeft.forEach { c ->
            val d = c.preferredSize
            c.setBounds(x, y + (rowH - d.height) / 2, d.width, d.height)
            x += d.width + GAP
        }
        var rx = width - density.padX
        shownRight.asReversed().forEach { c ->
            val d = c.preferredSize
            rx -= d.width
            c.setBounds(rx, y + (rowH - d.height) / 2, d.width, d.height)
            rx -= GAP
        }
        if (n != null && inRow) {
            val room = noteRoom(width)
            val textW = minOf(room, ceil(UiKit.textWidth(n.text, n.runs.first().font)).toInt() + 2 + iconRoom())
            val h = noteHeight(n, textW)
            val nx = if (shownLeft.isEmpty()) density.padX else rx + GAP - NOTE_GAP - textW
            placeNote(n, nx, y + (rowH - h) / 2, textW)
        }
    }

    /** Puts the icon and the note at [x], [y] in [width]. */
    private fun placeNote(n: WrapText, x: Int, y: Int, width: Int) {
        val icon = noteIcon
        val tw = width - iconRoom()
        val th = heightAtWidth(n, tw)
        if (icon != null) {
            val d = icon.preferredSize
            // the icon in the middle of the first line
            icon.setBounds(x, y + ((n.runs.first().font.size2D * 1.45f - d.height) / 2).toInt(), d.width, d.height)
        }
        n.setBounds(x + iconRoom(), y, tw, th)
    }

    override fun paintComponent(g: Graphics) {
        g.color = Palette.PANEL_DIM
        g.fillRect(0, 0, width, height)
        g.color = Palette.LINE
        g.fillRect(0, 0, width, 1)
    }

    private companion object {
        const val GAP = 10
        const val NOTE_GAP = 16
        const val LINE_GAP = 8
        const val MIN_NOTE = 140
        const val ICON_GAP = 4
    }
}

/**
 * One card of a step: [hero] at the top, [main] (the parts of the step) under it, and [foot] at the bottom. The hero and
 * the main part are in a scroll pane: when the tab is too low for them, they scroll and the foot stays in view. Before
 * that, [fit] makes the card smaller ([Density]).
 */
internal class FocusCard(
    val hero: FocusHero?,
    val main: JComponent?,
    val foot: FocusFoot?,
    id: String,
) : JPanel(null), HeightForWidth {
    private val body = Body()

    // A199 (S2): not a validate root. A part that changes its height later (the result of the computer check on
    // step 1) revalidates up to the page, and the layout of the page picks the density again ([fit]). As a validate
    // root, the scroll pane kept the old density and showed a scroll bar.
    private val scroll = object : JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
        override fun isValidateRoot() = false
    }.apply {
        border = BorderFactory.createEmptyBorder()
        isOpaque = false
        viewport.isOpaque = false
        verticalScrollBar.unitIncrement = 16
    }

    /** The density of the card and its parts. Set it with [fit]. */
    var density = Density.FULL
        private set(value) {
            field = value
            hero?.density = value
            foot?.density = value
            main?.let { spread(it, value) }
        }

    /** Gives [d] to each [DensityAware] part of [c]. */
    private fun spread(c: Component, d: Density) {
        if (c is DensityAware) c.density = d
        if (c is java.awt.Container) c.components.forEach { spread(it, d) }
    }

    init {
        name = id
        isOpaque = false
        add(scroll)
        foot?.let { add(it) }
    }

    /**
     * Picks the largest density at which the card fits [height] at [width]. A [FitTallest] part counts with its highest
     * state, so the density does not change when that state changes.
     */
    fun fit(width: Int, height: Int) {
        val before = density
        density = tallest {
            Density.entries.firstOrNull { d ->
                density = d
                heightForWidth(width) <= height
            } ?: Density.TIGHT
        }
        // The layout of the page calls this: the parts lay out again in the same pass
        if (density != before) listOfNotNull(hero, foot, main, body, scroll.viewport, scroll, this).forEach { it.invalidate() }
    }

    /** The height of the card at [width] with each [FitTallest] part in its highest state, for the room around the card. */
    fun fitHeightForWidth(width: Int): Int = tallest { heightForWidth(width) }

    private fun <T> tallest(measure: () -> T): T {
        val parts = mutableListOf<FitTallest>()
        fun collect(c: Component) {
            if (c is FitTallest) parts += c
            if (c is java.awt.Container) c.components.forEach(::collect)
        }
        listOfNotNull(hero, main, foot).forEach(::collect)
        parts.forEach { it.fitting = true }
        try {
            return measure()
        } finally {
            parts.forEach { it.fitting = false }
        }
    }

    private fun mainHeight(width: Int): Int =
        main?.let { density.padY + density.mainBottom + heightAtWidth(it, width - 2 * density.padX) } ?: 0

    private fun bodyHeight(width: Int): Int = (hero?.let { heightAtWidth(it, width) } ?: 0) + mainHeight(width)

    override fun heightForWidth(width: Int): Int = bodyHeight(width - 2) + (foot?.let { heightAtWidth(it, width - 2) } ?: 0) + 2

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX, heightForWidth(FocusLayout.CARD_MAX))

    override fun doLayout() {
        val footH = foot?.let { heightAtWidth(it, width - 2) } ?: 0
        scroll.setBounds(1, 1, width - 2, (height - 2 - footH).coerceAtLeast(0))
        foot?.setBounds(1, height - 1 - footH, width - 2, footH)
    }

    private fun shape() = RoundRectangle2D.Double(0.5, 0.5, width - 1.0, height - 1.0, 2.0 * FocusLayout.CARD_RADIUS, 2.0 * FocusLayout.CARD_RADIUS)

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.color = Palette.CARD
            g2.fill(shape())
        } finally {
            g2.dispose()
        }
    }

    // The parts paint inside the round corners, and the border comes over them.
    override fun paintChildren(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            g2.clip(shape())
            super.paintChildren(g2)
        } finally {
            g2.dispose()
        }
        val g3 = UiKit.smooth(g)
        try {
            // box-shadow: 0 1px 0 var(--highlight) inset: a light line under the top border
            g3.clip(shape())
            g3.color = Palette.HIGHLIGHT
            g3.fillRect(0, 1, width, 1)
            g3.clip = null
            g3.color = Palette.LINE
            g3.stroke = BasicStroke(1f)
            g3.draw(shape())
        } finally {
            g3.dispose()
        }
    }

    /** The scrolled part: the hero, then the main part with the padding of the density. */
    private inner class Body : JPanel(null), HeightForWidth, Scrollable {
        init {
            isOpaque = false
            hero?.let { add(it) }
            main?.let { add(it) }
        }

        override fun heightForWidth(width: Int) = bodyHeight(width)

        // The scroll pane shows its scroll bar when this height is more than the view. Measure at the width with no
        // scroll bar first: the width of the view with the bar makes a text wrap to one more line, and then the bar
        // stayed after the page got shorter (S3: German step 3, after "More options" was opened and closed).
        override fun getPreferredSize(): Dimension {
            // The parent of the parent, and not the field: the scroll pane asks for this size while it is made
            val pane = parent?.parent as? JScrollPane
            val full = pane?.width?.takeIf { it > 0 } ?: return Dimension(FocusLayout.CARD_MAX, bodyHeight(FocusLayout.CARD_MAX))
            val h = bodyHeight(full)
            if (h <= pane.height) return Dimension(full, h)
            val w = (full - pane.verticalScrollBar.preferredSize.width).coerceAtLeast(1)
            return Dimension(w, bodyHeight(w))
        }

        override fun doLayout() {
            var y = 0
            hero?.let {
                val h = heightAtWidth(it, width)
                it.setBounds(0, 0, width, h)
                y = h
            }
            main?.let {
                val w = width - 2 * density.padX
                it.setBounds(density.padX, y + density.padY, w, heightAtWidth(it, w))
            }
        }

        override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
        override fun getScrollableUnitIncrement(visibleRect: Rectangle?, orientation: Int, direction: Int) = 16
        override fun getScrollableBlockIncrement(visibleRect: Rectangle?, orientation: Int, direction: Int) = 64
        override fun getScrollableTracksViewportWidth() = true
        override fun getScrollableTracksViewportHeight() = false
    }
}

/**
 * A page of the focus layout: the progress row [steps] (or none) and the card [card], in the middle of the tab, at most
 * [maxWidth] wide. The card gets at most the free height of the tab; it then fits itself ([FocusCard.fit]).
 */
internal class FocusPage(
    private val steps: FocusSteps?,
    private val card: FocusCard,
    private val maxWidth: Int = FocusLayout.CARD_MAX,
) : JPanel(null) {
    init {
        isOpaque = false
        name = "detect-focus-page"
        steps?.let { add(it) }
        add(card)
    }

    private fun columnWidth() = minOf(width - 2 * FocusLayout.PAGE_PAD_X, maxWidth).coerceAtLeast(320)

    // The shadow of the card (.b-card box-shadow 0 18px 40px -18px var(--shade-2))
    override fun paintComponent(g: Graphics) {
        val r = card.bounds.takeIf { it.width > 0 && it.height > 0 } ?: return
        val g2 = UiKit.smooth(g)
        try {
            paintShadow(g2, r)
        } finally {
            g2.dispose()
        }
    }

    override fun getPreferredSize(): Dimension {
        val top = FocusLayout.PAGE_TOP + (if (steps != null) FocusLayout.STEPS_HEIGHT + FocusLayout.STEPS_GAP else 0)
        return Dimension(maxWidth + 2 * FocusLayout.PAGE_PAD_X, top + card.heightForWidth(maxWidth) + FocusLayout.PAGE_BOTTOM)
    }

    override fun doLayout() {
        val w = columnWidth()
        val x = (width - w) / 2
        // A low tab: less room around the card when the card does not fit with its smallest density
        fun cardTop(top: Int, gap: Int) = top + (if (steps != null) FocusLayout.STEPS_HEIGHT + gap else 0)
        var top = FocusLayout.PAGE_TOP
        var gap = FocusLayout.STEPS_GAP
        var bottom = FocusLayout.PAGE_BOTTOM
        card.fit(w, (height - cardTop(top, gap) - bottom).coerceAtLeast(0))
        // The highest state of the card (S3: "More options" open), so the room around the card does not change either
        if (card.fitHeightForWidth(w) > height - cardTop(top, gap) - bottom) {
            top = TIGHT_TOP
            gap = TIGHT_GAP
            bottom = TIGHT_BOTTOM
            card.fit(w, (height - cardTop(top, gap) - bottom).coerceAtLeast(0))
        }
        steps?.setBounds(x, top, w, FocusLayout.STEPS_HEIGHT)
        val y = cardTop(top, gap)
        val free = (height - y - bottom).coerceAtLeast(0)
        card.setBounds(x, y, w, minOf(card.heightForWidth(w), free))
    }

    private companion object {
        const val TIGHT_TOP = 10
        const val TIGHT_GAP = 8
        const val TIGHT_BOTTOM = 8
    }
}

/** A round icon with a tinted circle behind it, in [color]. */
internal class Disc(private val ikon: Ikon?, private val color: Color, private val size: Int = 36, private val solid: Boolean = false,
                    private val iconSize: Int = (size * 0.55).toInt()) : JComponent() {
    var number: String? = null

    init {
        preferredSize = Dimension(size, size)
        minimumSize = preferredSize
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            if (solid) {
                g2.color = color
                g2.fillOval(0, 0, size - 1, size - 1)
            } else {
                g2.color = Palette.withAlpha(color, 46)
                g2.fillOval(0, 0, size - 1, size - 1)
                g2.color = Palette.withAlpha(color, 102)
                g2.drawOval(0, 0, size - 1, size - 1)
            }
            val ink = if (solid) Palette.ON_LIME else color
            number?.let { n ->
                g2.font = UiKit.font(size * 0.45f, UiKit.Weight.BOLD)
                g2.color = if (solid) ink else Palette.FG
                val fm = g2.fontMetrics
                g2.drawString(n, (size - fm.stringWidth(n)) / 2f, size / 2f + (fm.ascent - fm.descent) / 2f)
                return
            }
            ikon?.let {
                val icon = UiKit.icon(it, iconSize, ink)
                icon.paintIcon(this, g2, (size - icon.iconWidth) / 2, (size - icon.iconHeight) / 2)
            }
        } finally {
            g2.dispose()
        }
    }
}

/**
 * A tile of a row of tiles ([TileRow]): a round [head] at the left (an icon or a number, [iconHead], [numberHead]),
 * and at its right a quiet [badge] word ("optional"), a [title], a [text] and an [extra] part (a link button). The
 * head is next to the texts, not over them, so that a tile is low (the user: each page fits 1280x700).
 */
internal class FocusTile(
    private val head: JComponent,
    title: String?,
    text: String,
    extra: JComponent? = null,
    id: String? = null,
    textId: String? = null,
    badge: String? = null,
    /**
     * True: the tile of the mockups (.tile: the icon over the title, padding 16, gap 8, the title 650 13 px, the text
     * 12.5/1.5) while the card is at full density. When the card must be lower, the icon goes at the left.
     */
    private val stackable: Boolean = false,
) : JPanel(null), HeightForWidth, DensityAware {
    override var density = Density.FULL
        set(value) {
            field = value
            if (::textPart.isInitialized) textPart.lineFactor = when {
                value == Density.TIGHT -> TIGHT_LINE
                stackable -> 1.5f
                else -> 1.4f
            }
        }

    private val stacked get() = stackable && density == Density.FULL

    /** The manager (2026-12-18, step 1 at 1280x700): a TIGHT card has less padding in its tiles. */
    private val padY get() = if (density == Density.TIGHT) TIGHT_PAD_Y else PAD_Y

    private val texts = Stack(gap = if (stackable) STACK_GAP else 6).apply {
        badge?.let { add(JLabel(it).apply { font = UiKit.font(12f); foreground = Palette.FG_3 }, gapAfter = 2) }
        title?.let {
            add(if (stackable) WrapText(it, UiKit.font(13f, UiKit.Weight.BOLD), Palette.FG, 1.45f, 220)
                else WrapText(it, UiKit.font(13.5f, UiKit.Weight.BOLD), Palette.FG_STRONG, 1.3f, 220))
        }
        add(WrapText(text, UiKit.font(12.5f), Palette.FG_2, if (stackable) 1.5f else 1.4f, 220).apply { name = textId }.also { textPart = it })
        extra?.let { add(it) }
    }

    /** The text of the tile: a TIGHT card has lower lines. */
    private lateinit var textPart: WrapText

    init {
        name = id
        isOpaque = false
        add(head)
        add(texts)
    }

    private fun textWidth(width: Int) = (width - 2 * PAD_X - head.preferredSize.width - GAP).coerceAtLeast(60)

    override fun heightForWidth(width: Int) = if (stacked) {
        2 * STACK_PAD + head.preferredSize.height + STACK_GAP + heightAtWidth(texts, width - 2 * STACK_PAD)
    } else {
        2 * padY + maxOf(head.preferredSize.height, heightAtWidth(texts, textWidth(width)))
    }

    override fun getPreferredSize() = Dimension(280, heightForWidth(280))

    override fun doLayout() {
        val d = head.preferredSize
        if (stacked) {
            head.setBounds(STACK_PAD, STACK_PAD, d.width, d.height)
            val w = width - 2 * STACK_PAD
            texts.setBounds(STACK_PAD, STACK_PAD + d.height + STACK_GAP, w, heightAtWidth(texts, w))
            return
        }
        head.setBounds(PAD_X, padY, d.width, d.height)
        val w = textWidth(width)
        texts.setBounds(PAD_X + d.width + GAP, padY, w, heightAtWidth(texts, w))
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            UiKit.paintBox(g2, 0, 0, width - 1, height - 1, FocusLayout.BOX_RADIUS, Palette.PANEL_DIM, Palette.LINE)
        } finally {
            g2.dispose()
        }
    }

    companion object {
        private const val PAD_X = 14
        private const val PAD_Y = 11
        private const val TIGHT_PAD_Y = 8

        /** The line height of the texts in a TIGHT card ([TightColumn] too). */
        const val TIGHT_LINE = 1.32f
        private const val GAP = 12

        /** The padding of a stacked tile (16 px in the 1 px border) and the gap of its parts. */
        private const val STACK_PAD = 17
        private const val STACK_GAP = 8

        /** The head of a tile: an icon in a circle of [color]. */
        fun iconHead(ikon: Ikon, color: Color): JComponent = Disc(ikon, color, 32)

        /** The head of a numbered tile: the number in a circle. */
        fun numberHead(number: Int): JComponent = Disc(null, Palette.FG_2, 26).apply { this.number = number.toString() }
    }
}

/** Tiles side by side in equal columns. All tiles of the row have the height of the highest one. */
internal class TileRow(private val tiles: List<JComponent>, private val gap: Int = 12) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        tiles.forEach { add(it) }
    }

    private fun columnWidth(width: Int) = (width - gap * (tiles.size - 1)) / tiles.size.coerceAtLeast(1)

    override fun heightForWidth(width: Int): Int = tiles.maxOfOrNull { heightAtWidth(it, columnWidth(width)) } ?: 0

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 64, heightForWidth(FocusLayout.CARD_MAX - 64))

    override fun doLayout() {
        val w = columnWidth(width)
        tiles.forEachIndexed { i, t -> t.setBounds(i * (w + gap), 0, w, height) }
    }
}

/** The round photo of the author with the diameter [size], in the place of a [Disc]. */
private class AuthorDisc(private val size: Int) : JComponent() {
    init {
        name = "author-portrait"
        preferredSize = Dimension(size, size)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            org.litvin.ui.commons.AuthorPortrait.paint(g2, 0, 0, size)
        } finally {
            g2.dispose()
        }
    }
}

/**
 * A box with a tinted background in the color of [tone], a round icon at the left, a [title], a [text], and [buttons]
 * at the right: the one next action of a step ("Next: continue the run"). [active] false shows it quiet (the check of
 * the run is not done yet). A narrow box puts the buttons under the texts. With no [ikon], the round photo of the author is
 * at the left: a personal request of the author.
 */
internal class NextBox(
    ikon: Ikon?,
    title: String,
    text: String?,
    private val buttons: List<JComponent>,
    private val tone: Tone = Tone.LIME,
    private val active: Boolean = true,
    id: String? = null,
) : JPanel(null), HeightForWidth {
    // .next of the mockups: a 44 px lime disc with a 22 px icon, the title 600 16px/1.3, the text 13 px --fg-2
    private val disc: JComponent = if (ikon == null) AuthorDisc(DISC)
    else Disc(ikon, if (active) tone.ink else Palette.FG_3, DISC, solid = active, iconSize = 22)
    private val texts = Stack(gap = 3).apply {
        add(WrapText(title, UiKit.font(16f, UiKit.Weight.SEMIBOLD), Palette.FG, 1.3f, 400).apply { name = id?.let { "$it-title" } })
        text?.let { add(WrapText(it, UiKit.font(13f), Palette.FG_2, 1.45f, 400).apply { name = id?.let { "$it-text" } }) }
    }

    init {
        name = id
        isOpaque = false
        add(disc)
        add(texts)
        buttons.forEach { add(it) }
    }

    private fun buttonsWidth() = buttons.sumOf { it.preferredSize.width } + GAP * (buttons.size - 1).coerceAtLeast(0)
    private fun buttonsHeight() = buttons.maxOfOrNull { it.preferredSize.height } ?: 0
    private fun textX() = PAD_X + DISC + DISC_GAP

    /** True when the buttons fit at the right of the texts. */
    private fun side(width: Int) = width - textX() - PAD_X - buttonsWidth() - DISC_GAP >= MIN_TEXT

    private fun textWidth(width: Int) = if (side(width)) width - textX() - PAD_X - buttonsWidth() - DISC_GAP else width - textX() - PAD_X

    override fun heightForWidth(width: Int): Int {
        val t = heightAtWidth(texts, textWidth(width))
        val inner = if (side(width)) maxOf(t, buttonsHeight(), DISC) else maxOf(t + GAP + buttonsHeight(), DISC)
        return 2 * PAD_Y + inner
    }

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 64, heightForWidth(FocusLayout.CARD_MAX - 64))

    override fun doLayout() {
        val inner = height - 2 * PAD_Y
        val tw = textWidth(width)
        val th = heightAtWidth(texts, tw)
        if (side(width)) {
            disc.setBounds(PAD_X, PAD_Y + (inner - DISC) / 2, DISC, DISC)
            texts.setBounds(textX(), PAD_Y + (inner - th) / 2, tw, th)
            var x = width - PAD_X
            buttons.asReversed().forEach { b ->
                val d = b.preferredSize
                x -= d.width
                b.setBounds(x, PAD_Y + (inner - d.height) / 2, d.width, d.height)
                x -= GAP
            }
        } else {
            disc.setBounds(PAD_X, PAD_Y, DISC, DISC)
            texts.setBounds(textX(), PAD_Y, tw, th)
            var x = textX()
            buttons.forEach { b ->
                val d = b.preferredSize
                b.setBounds(x, PAD_Y + th + GAP, d.width, d.height)
                x += d.width + GAP
            }
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            // border: --lime-line (60 %) for the lime box
            UiKit.paintBox(g2, 0, 0, width - 1, height - 1, FocusLayout.BOX_RADIUS,
                if (active) tone.fill else Palette.PANEL_DIM, if (!active) Palette.LINE else if (tone == Tone.LIME) Palette.LIME_LINE else tone.line)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        // the CSS padding (18 20) is inside the 1 px border
        const val PAD_X = 21
        const val PAD_Y = 19
        const val DISC = 44
        const val DISC_GAP = 16
        const val GAP = 10
        const val MIN_TEXT = 220
    }
}

/**
 * The steps of a run in a row: a short bar for each step in the color of its state, and the name of the step under
 * it ("Reading the video", "Sound analysis", ...). The current step has a bold name.
 */
internal class StageStrip(private val items: List<Pair<String, SegState>>, id: String? = null) : JPanel(null), HeightForWidth {
    private val labels = items.map { (text, state) ->
        // .pipe .seg-s span: 11.5 px, --fg-3; done --fg-2; stopped and again --yellow; failed --red 600
        val color = when (state) {
            SegState.DONE -> Palette.FG_2
            SegState.FAILED -> Palette.RED
            SegState.STOPPED, SegState.AGAIN -> Palette.YELLOW
            SegState.NOW -> Palette.FG
            SegState.TODO -> Palette.FG_3
        }
        val bold = state == SegState.FAILED || state == SegState.NOW
        WrapText(text, UiKit.font(11.5f, if (bold) UiKit.Weight.SEMIBOLD else UiKit.Weight.REGULAR), color, 1.3f, 140)
    }

    init {
        name = id
        isOpaque = false
        labels.forEach { add(it) }
    }

    private fun columnWidth(width: Int) = (width - GAP * (items.size - 1)) / items.size.coerceAtLeast(1)

    override fun heightForWidth(width: Int): Int = BAR + LABEL_GAP + (labels.maxOfOrNull { heightAtWidth(it, columnWidth(width)) } ?: 0)

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 64, heightForWidth(FocusLayout.CARD_MAX - 64))

    override fun doLayout() {
        val w = columnWidth(width)
        labels.forEachIndexed { i, l -> l.setBounds(i * (w + GAP), BAR + LABEL_GAP, w, heightAtWidth(l, w)) }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val w = columnWidth(width)
            items.forEachIndexed { i, (_, state) ->
                val x = i * (w + GAP)
                val bar = RoundRectangle2D.Double(x.toDouble(), 0.0, w.toDouble(), BAR.toDouble(), 6.0, 6.0)
                if (state == SegState.AGAIN) {
                    // A step that runs again: --yellow-line stripes (135°, 5 px of each 10 px) on no fill, with a 1 px
                    // --yellow-line outline inside the bar
                    val clip = g2.clip
                    g2.clip(bar)
                    g2.color = Palette.YELLOW_LINE
                    // 135°: the stripes go from the bottom left to the top right; 10 px along the gradient line
                    val step = 10 * Math.sqrt(2.0)
                    var sx = x - BAR - step
                    while (sx < x + w + BAR) {
                        val p = java.awt.geom.Path2D.Double().apply {
                            moveTo(sx, BAR.toDouble()); lineTo(sx + step / 2, BAR.toDouble()); lineTo(sx + step / 2 + BAR, 0.0); lineTo(sx + BAR, 0.0); closePath()
                        }
                        g2.fill(p)
                        sx += step
                    }
                    g2.clip = clip
                    g2.draw(RoundRectangle2D.Double(x + 0.5, 0.5, w - 1.0, BAR - 1.0, 5.0, 5.0))
                } else {
                    g2.color = segColor(state)
                    g2.fill(bar)
                }
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val BAR = 6
        const val LABEL_GAP = 6
        const val GAP = 6
    }
}

/** A small round chip with an icon and a text in the color of [tone], for example "Singles: confirmed by the detection". */
internal class Chip(text: String, ikon: Ikon?, private val tone: Tone, id: String? = null) :
    JLabel(text, ikon?.let { UiKit.icon(it, 15, if (tone == Tone.NEUTRAL) Palette.FG_2 else tone.ink) }, SwingConstants.LEFT) {
    // .chip of the mockups: 24 px high, padding 0 9, radius 12, 12 px text, a 15 px icon 5 px before the text
    init {
        name = id
        font = UiKit.font(12f)
        foreground = if (tone == Tone.NEUTRAL) Palette.FG_2 else tone.text
        iconTextGap = 5
        border = BorderFactory.createEmptyBorder(0, 10, 0, 10)
        isOpaque = false
    }

    override fun getPreferredSize(): Dimension = super.getPreferredSize().let { Dimension(it.width, HEIGHT_PX) }

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val arc = height.toDouble()
            g2.color = if (tone == Tone.NEUTRAL) Palette.RAISED else tone.fill
            g2.fill(RoundRectangle2D.Double(0.5, 0.5, width - 1.0, height - 1.0, arc, arc))
            // .chip.orange: a 40 % border (the orange callout has 45 %)
            g2.color = when (tone) {
                Tone.NEUTRAL -> Palette.LINE_2
                Tone.ORANGE -> Palette.withAlpha(Palette.ORANGE, 102)
                else -> tone.line
            }
            g2.draw(RoundRectangle2D.Double(0.5, 0.5, width - 1.0, height - 1.0, arc, arc))
        } finally {
            g2.dispose()
        }
        super.paintComponent(g)
    }

    private companion object {
        const val HEIGHT_PX = 24
    }
}

/** Parts in a row that wraps to a new line when the width ends, for example chips. */
internal class WrapRow(private val parts: List<JComponent>, private val gap: Int = 8, private val lineGap: Int = 6) : JPanel(null), HeightForWidth {
    init {
        isOpaque = false
        parts.forEach { add(it) }
    }

    private fun places(width: Int): List<Rectangle> {
        var x = 0
        var y = 0
        var line = 0
        return parts.map { p ->
            val d = p.preferredSize
            val w = minOf(d.width, width)
            if (x > 0 && x + w > width) {
                x = 0
                y += line + lineGap
                line = 0
            }
            Rectangle(x, y, w, d.height).also {
                x += w + gap
                line = maxOf(line, d.height)
            }
        }
    }

    override fun heightForWidth(width: Int): Int = places(width).maxOfOrNull { it.y + it.height } ?: 0

    override fun getPreferredSize(): Dimension {
        val w = parts.sumOf { it.preferredSize.width } + gap * (parts.size - 1).coerceAtLeast(0)
        return Dimension(w, heightForWidth(if (width > 0) width else w))
    }

    override fun doLayout() {
        places(width).forEachIndexed { i, r -> parts[i].bounds = r }
    }
}

/** A part with a fixed [height] and no content: a space between other parts. */
internal fun gapPart(height: Int): JComponent = JPanel().apply {
    isOpaque = false
    preferredSize = Dimension(1, height)
}

/** [component] at its own width, at the left of a full-width row. */
/**
 * The manager (2026-12-18): step 1 must fit at 1280x700 in all languages. A column of [parts] with [gap] between them,
 * and [TIGHT_GAP] in a TIGHT card.
 */
internal class TightColumn(private val parts: List<JComponent>, private val gap: Int = FocusLayout.PART_GAP) : JPanel(null), HeightForWidth, DensityAware {
    override var density = Density.FULL

    private val space get() = if (density == Density.TIGHT) TIGHT_GAP else gap

    init {
        isOpaque = false
        parts.forEach { add(it) }
    }

    private val shown get() = parts.filter { it.isVisible }

    override fun heightForWidth(width: Int): Int =
        shown.sumOf { heightAtWidth(it, width) } + space * (shown.size - 1).coerceAtLeast(0)

    override fun getPreferredSize() = Dimension(FocusLayout.CARD_MAX - 64, heightForWidth(FocusLayout.CARD_MAX - 64))

    override fun doLayout() {
        var y = 0
        shown.forEach {
            val h = heightAtWidth(it, width)
            it.setBounds(0, y, width, h)
            y += h + space
        }
    }

    companion object {
        const val TIGHT_GAP = 10
    }
}

/** A part of a card that changes its layout with the density of the card ([FocusCard.fit]). */
internal interface DensityAware {
    var density: Density
}

/**
 * A part of a card that gets higher in one of its states, for example "More options" when it is open. While the card
 * picks its density ([FocusCard.fit]), [fitting] is true and the part gives the height of its highest state. The page
 * then does not jump at the change of the state (S3, option A, 2026-12-22: before, the court picture of step 3 got
 * smaller or went away at the click on "More options").
 */
internal interface FitTallest {
    var fitting: Boolean
}

/** A text link with an icon (.link of the mockups: lime, 600, no box), for example "Send feedback". */
internal fun focusLink(text: String, ikon: Ikon?, id: String, size: Float = 12f, action: () -> Unit): JButton =
    object : JButton(text, ikon?.let { UiKit.icon(it, 16, Palette.LIME) }) {
        // A199 (S2): the card paints its parts with fractional metrics (UiKit.smooth). The semibold text is then wider
        // than Swing measures it, and the last letter was cut ("Send feedbac"). The width comes from the painted text.
        override fun getPreferredSize(): Dimension {
            val base = super.getPreferredSize()
            val text = this.text ?: return base
            val need = kotlin.math.ceil(UiKit.textWidth(text, font)).toInt() + (icon?.let { it.iconWidth + iconTextGap } ?: 0) +
                insets.left + insets.right + 1
            return Dimension(maxOf(base.width, need), base.height)
        }
    }.apply {
        name = id
        font = UiKit.font(size, UiKit.Weight.SEMIBOLD)
        foreground = Palette.LIME
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        isOpaque = false
        border = BorderFactory.createEmptyBorder()
        margin = java.awt.Insets(0, 0, 0, 0)
        iconTextGap = 3
        cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
        addActionListener { action() }
    }

internal fun leftOf(component: Component): JComponent = JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0)).apply {
    isOpaque = false
    add(component)
}

/**
 * Paints the CSS shadow `0 [offsetY]px [blur]px [spread]px [shade]` of a box at [r] with the radius of the
 * card: the box moved down by [offsetY] and grown by [spread] (a negative spread makes it smaller), blurred with a
 * Gaussian of a sigma of half the blur. Layers of round rectangles build the blur.
 */
internal fun paintShadow(g2: java.awt.Graphics2D, r: Rectangle, offsetY: Int = 18, blur: Int = 40, spread: Int = -18, shade: Color = Palette.SHADE_2) {
    val sigma = blur / 2.0
    val x0 = r.x - spread.toDouble()
    val y0 = r.y + offsetY - spread.toDouble()
    val w0 = r.width + 2.0 * spread
    val h0 = r.height + 2.0 * spread
    if (w0 <= 0 || h0 <= 0) return
    var before = 0.0
    // From the outside in: each layer adds the coverage between its distance and the distance of the layer before
    for (i in blur downTo -blur step 2) {
        val cover = 1.0 - phi(i / sigma)
        val add = ((cover - before) / (1.0 - before)).coerceAtLeast(0.0)
        before = cover
        val a = (shade.alpha * add).toInt()
        if (a <= 0) continue
        g2.color = Palette.withAlpha(shade, a.coerceAtMost(255))
        val e = i.toDouble()
        val arc = 2.0 * (FocusLayout.CARD_RADIUS + e).coerceAtLeast(0.0)
        g2.fill(RoundRectangle2D.Double(x0 - e, y0 - e, w0 + 2 * e, h0 + 2 * e, arc, arc))
    }
}

/** The normal distribution function, for the blur of [paintShadow]. */
private fun phi(x: Double): Double {
    val t = 1.0 / (1.0 + 0.2316419 * kotlin.math.abs(x))
    val d = 0.3989423 * kotlin.math.exp(-x * x / 2)
    val p = d * t * (0.3193815 + t * (-0.3565638 + t * (1.781478 + t * (-1.821256 + t * 1.330274))))
    return if (x >= 0) 1 - p else p
}
