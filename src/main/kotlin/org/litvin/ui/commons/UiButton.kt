package org.litvin.ui.commons

import org.kordamp.ikonli.Ikon
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.GraphicsEnvironment
import java.awt.geom.RoundRectangle2D
import javax.swing.Icon
import javax.swing.JButton
import kotlin.math.ceil

/**
 * A text button of the dialogs and the tab bars, the `.btn` element of the designs.
 * [Kind.SECONDARY] is the dark default. [Kind.LIME] is the main action of a dialog.
 * [Kind.DANGER] deletes or cancels work. [Kind.GHOST] has no box until the user moves the pointer on it.
 * [Kind.QUIET] has only a thin border, for a less important action such as "Reset to default".
 * [Kind.LIME_OUTLINE] is a main action with a lime border and lime text, next to a [Kind.LIME] button.
 */
internal class UiButton(
    text: String,
    ikon: Ikon? = null,
    kind: Kind = Kind.SECONDARY,
    private val buttonHeight: Int = HEIGHT,
    private val fontSize: Float = 12.5f,
    /** The space at each side of the content. Null: 10 or 12, from the height. */
    private val padX: Int? = null,
    private val iconSize: Int = ICON_SIZE,
    private val gap: Int = GAP,
    private val disabledAlpha: Float = 0.35f,
    /** The weight of the text of the kinds that are not lime. Null: the weight of the kind. */
    private val weight: UiKit.Weight? = null,
) : JButton(text) {
    enum class Kind { SECONDARY, LIME, DANGER, GHOST, QUIET, LIME_OUTLINE, DANGER_GHOST }

    /** The look of the button. A change can show a new state, for example a done task (A155). */
    var kind: Kind = kind
        set(value) {
            if (field == value) return
            field = value
            cachedIcon = null
            revalidate()
            repaint()
        }

    private val textFont
        get() = when (kind) {
            Kind.LIME, Kind.LIME_OUTLINE -> UiKit.font(fontSize, UiKit.Weight.BOLD)
            Kind.DANGER -> UiKit.font(fontSize, weight ?: UiKit.Weight.SEMIBOLD)
            else -> UiKit.font(fontSize, weight ?: UiKit.Weight.REGULAR)
        }

    /** True: the icon is after the text, for example the arrow of "Next" (the Detect mockups, S3 2026-12-17). */
    var iconAfter = false
        set(value) {
            field = value
            repaint()
        }

    private var cachedIcon: Pair<Color, Icon>? = null

    /** The icon in front of the text. Null shows no icon. A change can show a new state, for example Play and Stop. */
    var ikon: Ikon? = ikon
        set(value) {
            if (field == value) return
            field = value
            cachedIcon = null
            revalidate()
            repaint()
        }

    /** A color square in front of the text, for a color button. Null shows no square. */
    var swatch: Color? = null
        set(value) {
            field = value
            revalidate()
            repaint()
        }

    /** A short text after the main text in a monospace font, for example the hex code of a color. */
    var detail: String? = null
        set(value) {
            field = value
            revalidate()
            repaint()
        }

    /** The key chips of the hotkey after the text, for example listOf("R"). Empty shows no chip. */
    var keys: List<String> = emptyList()
        set(value) {
            field = value
            revalidate()
            repaint()
        }

    /** True: the button fills the width that the layout gives it. */
    var stretch = false

    /**
     * The done part (0 to 1) of a task that the button stands for, painted as a lime fill from the left edge under the
     * text, for example a detection run (A154). Null: no fill.
     */
    var progress: Double? = null
        set(value) {
            if (field == value) return
            field = value
            repaint()
        }

    /**
     * True: a text that is wider than the button shows in 2 lines, split at a space (A153, long translations). Only for a
     * button with a text and no icon, detail or keys. The preferred width is then the width of the 2 lines, and a text
     * that fits shows in 1 line as before.
     */
    var wrap = false
        set(value) {
            if (field == value) return
            field = value
            revalidate()
            repaint()
        }

    /** The 2 lines of the text with the smallest width, or null when the text has no space or [wrap] is off. */
    private fun twoLines(text: String?): Pair<String, String>? {
        if (!wrap || text.isNullOrBlank() || ikon != null || swatch != null || detail != null || keys.isNotEmpty()) return null
        val spaces = text.indices.filter { text[it] == ' ' }
        return spaces.map { text.substring(0, it) to text.substring(it + 1) }
            .minByOrNull { (a, b) -> maxOf(UiKit.textWidth(a, textFont), UiKit.textWidth(b, textFont)) }
    }

    /**
     * A text that sets the smallest width of the button. A text that changes often, for example a percent, then does not
     * move the layout. Null: the width of the text.
     */
    var widthText: String? = null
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
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    }

    /**
     * A drawn icon at the size and in the color, in place of the glyph of [ikon] (the Detect tab: [DetectIcon]). [ikon]
     * must still be set: the layout reserves its place.
     */
    var painted: ((size: Int, color: Color) -> Icon)? = null
        set(value) {
            field = value
            cachedIcon = null
            repaint()
        }

    private fun iconFor(color: Color): Icon? {
        val source = ikon ?: return null
        cachedIcon?.let { (c, icon) -> if (c == color) return icon }
        return (painted?.invoke(iconSize, color) ?: UiKit.icon(source, iconSize, color)).also { cachedIcon = color to it }
    }

    private fun leadingWidth(text: String?) = when {
        swatch != null -> SWATCH + SWATCH_GAP
        ikon != null -> iconSize + if (text.isNullOrEmpty()) 0 else gap
        else -> 0
    }

    private fun detailWidth(): Float = detail?.let { DETAIL_GAP + UiKit.textWidth(it, DETAIL_FONT) } ?: 0f

    private fun keysWidth(): Float =
        if (keys.isEmpty()) 0f else KEYS_GAP + keys.sumOf { KeyChips.width(it, KEY_STYLE) } + KEY_GAP * (keys.size - 1f)

    private fun contentWidth(text: String? = this.text): Float =
        leadingWidth(text) + UiKit.textWidth(text.orEmpty(), textFont) + detailWidth() + keysWidth()

    /** The preferred width of this button with [text]. An empty text gives the width of the icon button. */
    fun preferredWidthFor(text: String?): Int {
        val padding = padX ?: if (buttonHeight < HEIGHT) 10 else 12
        return ceil(contentWidth(text)).toInt() + padding * 2 + 2
    }

    override fun getPreferredSize(): Dimension {
        val lines = twoLines(text)
        val textWidth = if (lines != null) {
            maxOf(preferredWidthFor(lines.first), preferredWidthFor(lines.second))
        } else {
            preferredWidthFor(text)
        }
        return Dimension(maxOf(textWidth, widthText?.let(::preferredWidthFor) ?: 0), buttonHeight)
    }

    override fun getMinimumSize() = preferredSize
    override fun getMaximumSize() = if (stretch) Dimension(Int.MAX_VALUE, buttonHeight) else preferredSize

    override fun paintComponent(g: Graphics) {
        val g2 = UiKit.smooth(g)
        try {
            val hover = model.isRollover && isEnabled
            val fill: Color?
            val border: Color?
            val fg: Color
            val iconColor: Color
            when (kind) {
                Kind.SECONDARY -> {
                    fill = if (hover) Palette.RAISED_2 else Palette.RAISED
                    border = if (hover) Palette.HOVER_LINE else Palette.LINE_2
                    fg = Palette.FG
                    iconColor = Palette.FG_2
                }
                Kind.LIME -> {
                    fill = if (hover) Palette.LIME_HOVER else Palette.LIME_FILL
                    border = null
                    fg = Palette.ON_LIME
                    iconColor = Palette.ON_LIME
                }
                Kind.DANGER -> {
                    fill = if (hover) Palette.RED_FILL_HOVER else Palette.RED_FILL
                    border = if (hover) Palette.RED else Palette.RED_LINE_2
                    fg = if (hover) Palette.FG_STRONG else Palette.RED_TEXT
                    iconColor = fg
                }
                Kind.GHOST -> {
                    fill = if (hover) Palette.RAISED else null
                    border = if (hover) Palette.LINE_2 else null
                    fg = if (hover) Palette.FG else Palette.FG_2
                    iconColor = fg
                }
                Kind.QUIET -> {
                    fill = if (hover) Palette.RAISED else null
                    border = Palette.LINE
                    fg = if (hover) Palette.FG else Palette.FG_2
                    iconColor = fg
                }
                Kind.DANGER_GHOST -> {
                    // .btn-danger-ghost of the Detect mockups: --red-text on no box; the box shows on hover
                    fill = if (hover) Palette.RED_TINT else null
                    border = if (hover) Palette.RED_LINE else null
                    fg = Palette.RED_TEXT
                    iconColor = fg
                }
                Kind.LIME_OUTLINE -> {
                    fill = if (hover) Palette.LIME_TINT else null
                    border = Palette.LIME
                    fg = Palette.LIME
                    iconColor = Palette.LIME
                }
            }
            val alpha = if (isEnabled) 1f else disabledAlpha
            if (alpha < 1f) g2.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha)
            val part = progress
            if (part == null) {
                UiKit.paintBox(g2, 0, 0, width, height, 4, fill, border)
            } else {
                UiKit.paintBox(g2, 0, 0, width, height, 4, fill, null)
                val clip = g2.clip
                g2.clip(RoundRectangle2D.Float(0f, 0f, width.toFloat(), height.toFloat(), 8f, 8f))
                g2.color = Palette.LIME_GLOW
                g2.fillRect(0, 0, (width * part.coerceIn(0.0, 1.0)).toInt(), height)
                g2.clip = clip
                UiKit.paintBox(g2, 0, 0, width, height, 4, null, Palette.LIME_LINE)
            }
            var x = (width - contentWidth()) / 2f
            val color = swatch
            val icon = iconFor(iconColor)
            if (color != null) {
                UiKit.paintBox(g2, x.toInt(), (height - SWATCH) / 2, SWATCH, SWATCH, 3, color, Palette.HIGHLIGHT_3)
                x += SWATCH + SWATCH_GAP
            } else if (icon != null && !iconAfter) {
                icon.paintIcon(this, g2, x.toInt(), (height - icon.iconHeight) / 2)
                x += iconSize + gap
            } else if (icon != null) {
                // The icon goes after the text: the text starts at the left of the content
                icon.paintIcon(this, g2, (x + UiKit.textWidth(text.orEmpty(), textFont) + gap).toInt(), (height - icon.iconHeight) / 2)
            }
            // 2 lines only when the 1-line text does not fit in the button; a text that fits looks as before.
            val lines = twoLines(text)?.takeIf { contentWidth() + WRAP_MARGIN * 2 > width }
            if (lines != null) {
                // Two lines in the center of the button (A153).
                val lineHeight = height / 2f - 2f
                val top = (height - 2 * lineHeight) / 2f
                listOf(lines.first, lines.second).forEachIndexed { i, line ->
                    val lx = (width - UiKit.textWidth(line, textFont)) / 2f
                    UiKit.drawText(g2, line, textFont, fg, lx, top + i * lineHeight + (if (i == 0) 2f else -2f), lineHeight)
                }
            } else {
                UiKit.drawText(g2, text.orEmpty(), textFont, fg, x, 0f, height.toFloat())
            }
            detail?.let {
                x += UiKit.textWidth(text.orEmpty(), textFont) + DETAIL_GAP
                UiKit.drawText(g2, it, DETAIL_FONT, Palette.FG_2, x, 0f, height.toFloat())
            }
            if (keys.isNotEmpty()) {
                x = (width + contentWidth()) / 2f - keysWidth() + KEYS_GAP
                for (key in keys) {
                    KeyChips.paint(g2, key, x.toInt(), (height - KEY_STYLE.height) / 2, KEY_STYLE)
                    x += KeyChips.width(key, KEY_STYLE) + KEY_GAP
                }
            }
            if (isFocusOwner) {
                g2.composite = AlphaComposite.SrcOver
                UiKit.paintBox(g2, 0, 0, width, height, 4, null, Palette.LIME_LINE)
            }
        } finally {
            g2.dispose()
        }
    }

    companion object {
        /** The smallest space on each side of a text in 1 line, before the text of a [wrap] button goes to 2 lines. */
        private const val WRAP_MARGIN = 4

        /** The height of a dialog button. */
        const val HEIGHT = 30

        /** The height of a small button, for example in a card of the More window. */
        const val SMALL_HEIGHT = 26

        private const val GAP = 6
        private const val ICON_SIZE = 17
        private const val SWATCH = 16
        private const val SWATCH_GAP = 8
        private const val DETAIL_GAP = 8
        private val DETAIL_FONT get() = MonoFont.of(12f)
        private const val KEYS_GAP = 8
        private const val KEY_GAP = 3
        private val KEY_STYLE get() = KeyChipStyle.SMALL
    }
}

/** The monospace font of paths and color codes: Consolas when the PC has it. */
internal object MonoFont {
    private val fonts = HashMap<Float, Font>()

    private val family: String by lazy {
        try {
            val names = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
            listOf("Consolas", "Cascadia Mono").firstOrNull { it in names } ?: Font.MONOSPACED
        } catch (_: Throwable) {
            Font.MONOSPACED
        }
    }

    fun of(size: Float): Font = fonts.getOrPut(size) { UiFonts.withFallback(family, Font.PLAIN, size) }
}
