package org.litvin.ui.commons

import java.awt.Color
import kotlin.math.roundToInt
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty
import org.litvin.i18n.MachineFormats

/**
 * The color scheme of the app. All UI code gets its colors from this object.
 * Do not write a color value in other UI files: add a token here, or use a token that has the same purpose.
 * ArchitectureDependencyHygieneTest finds color values outside this file.
 *
 * A token that has the same value as a different token refers to that token, for example [ROW_LINE] = [OVERLAY].
 * Thus a theme can change one purpose and keep the other.
 * The base values come from the shared.css files of the redesign folders in design/.
 *
 * Two seed colors can change at runtime, the [accent] and the [background]. Each [AppTheme] has its seeds.
 * The Test tab can also set other seeds.
 * A token that comes from a seed ("by surface", "by accentOf", ...) calculates its value again after [setSeeds].
 * Such a token is a live color: the same [Color] object always has the value of the current seeds. A component can
 * keep it, and the component gets the new value at its next repaint. [withAlpha] of a live color is also live.
 * The lime tokens have base values for [BASE_ACCENT]. With another accent seed, they follow the seed.
 * With the default background seed, each surface token has its base value. [Theme] changes the seeds and updates the open windows.
 */
internal object Palette {
    // ---- Seeds ----

    /** The accent that the base values of the lime tokens were made for: the lime of the redesign. */
    val BASE_ACCENT = Color(0xA1FE00)

    /** The default accent seed of the app. */
    val DEFAULT_ACCENT = Color(0xC8EC46)

    /** The default background seed: the base value of [BG]. */
    val DEFAULT_BACKGROUND = Color(0x0E0E0E)

    /** The background seed of the Mid theme. */
    val MID_BACKGROUND = Color(0x2E2E2E)

    /** The accent seed of the Light theme: the lime fill. The lime marks ([LIME]) are darker on a light background. */
    val LIGHT_ACCENT = Color(0xB4DF3C)

    /** The background seed of the Light theme. */
    val LIGHT_BACKGROUND = Color(0xF2F2F2)

    var accent: Color = DEFAULT_ACCENT
        private set

    var background: Color = DEFAULT_BACKGROUND
        private set

    /** Increases at each seed change. A token with an older generation calculates its value again. */
    @Volatile
    private var generation = 0

    /** Sets the seed colors. The alpha of the seeds is ignored. */
    fun setSeeds(accent: Color, background: Color) {
        this.accent = Color(accent.rgb and 0xFFFFFF)
        this.background = Color(background.rgb and 0xFFFFFF)
        generation++
    }

    /** True when the background seed is light. Then the text is dark and the surface steps go darker. */
    val isLightBackground: Boolean
        get() = isLight(background)

    // ---- Surfaces, from the darkest to the lightest ----

    /** The window, the tabs and the video area around the tables. */
    val BG by surface(0x0E0E0E)

    /** Areas below the surface: inputs, table heads, the sidebar, comment rows, the timeline gutter. */
    val INSET by surface(0x121212)

    /** Player rows of the score panel, layout tiles, group rows of the exports table. */
    val PANEL_DIM by surface(0x141414)

    /** Side panels and key chips. */
    val PANEL by surface(0x161616)

    /** The row under the pointer, the dialog footer and the active sidebar button. */
    val ROW_HOVER by surface(0x181818)

    val CARD by surface(0x1A1A1A)

    /** Dialogs, popups, the playback bar, and a tile or a button under the pointer. */
    val OVERLAY by surface(0x1C1C1C)

    /** Secondary buttons and other raised controls. */
    val RAISED by surface(0x202020)

    /** The selected row of a list. */
    val SELECTED by surface(0x242424)

    /** A raised control under the pointer, the selected segment of a segmented control, the sidebar button under the pointer. */
    val RAISED_2 by surface(0x2A2A2A)

    /** The raised control of the older screens (Test tab, transport bar). */
    val CONTROL by surface(0x303030)

    // ---- Lines and neutral marks, from the darkest to the lightest ----

    /** The line between two rows of a table. */
    val ROW_LINE by token { OVERLAY }

    /** The line between two slider rows of a group card. */
    val CARD_ROW_LINE by token { RAISED }

    /** Card borders and dividers. Also a placeholder fill (skeleton) and a quiet pill. */
    val LINE by surface(0x262626)

    /** Progress and bar tracks, hint lines and the step line of the workflow card. */
    val TRACK by surface(0x2C2C2C)

    /** Borders of controls and slider tracks. */
    val LINE_2 by surface(0x363636)

    /** Key chip borders, axis and tick lines, the track of a switch that is off, disabled fills. */
    val LINE_3 by surface(0x3A3A3A)

    /** The border of a control under the pointer. Also key chip borders and minor ticks. */
    val HOVER_LINE by surface(0x444444)

    /** Strong neutral marks: ticks, radio and check borders, the middle label of a slider. */
    val LINE_5 by surface(0x5A5A5A)

    /** A check border under the pointer and the "No point" fill. */
    val LINE_6 by surface(0x8A8A8A)

    // ---- Text ----

    val FG by text(0xE4E4E4)
    val FG_2 by text(0xADAAAA)
    val FG_3 by text(0x6A6A6A)

    /** The text with the most contrast: the leading value, and the text on a strong fill. */
    val FG_STRONG by text(0xFFFFFF)

    /** Light neutral marks: slider thumbs, the chart line, the "No point" color, the racket badge. */
    val NEUTRAL_LIGHT = Color(0xD8D8D8)

    /** Dark text on a light fill, for example on a light player color. */
    val ON_LIGHT = Color(0x111111)

    // ---- The lime accent ----

    /**
     * Lime marks on a surface: icons, text, lines, bars and small dots. On a dark background it is the accent seed.
     * On a light background it is darker, so that the marks have enough contrast.
     * An accent with too little contrast to the background (for example a dark gray accent on a dark theme) is mixed
     * with white or black.
     */
    val LIME by token { readable(if (isLight(background)) markOf(accent) else accent, MIN_ACCENT_MARK_CONTRAST) }

    /** A lime fill with [ON_LIME] text or icons on it: primary buttons, the play button, a checked box. The accent seed itself. */
    val LIME_FILL by token { accent }
    val LIME_HOVER by accentOf(0xB4FF33)
    val LIME_PRESSED by token { LIME_FILL.darker() }

    /** The light start of the lime gradient of the older primary buttons and the app mark. */
    val LIME_LIGHT by accentOf(0xDDFFB0)

    /** The dark start of the lime progress fill. */
    val LIME_DEEP by accentOf(0x7FCC00)

    /** Text and icons on a lime fill. Dark on a light accent, white on a dark accent. */
    val ON_LIME by token { if (needsLightInk(LIME_FILL)) PURE_WHITE else shiftAccent(Color(0x142000), keepBrightness = false) }

    /** Quiet text on a lime fill, for example "SPACE" under the play icon. */
    val ON_LIME_MUTED by token {
        if (needsLightInk(LIME_FILL)) withAlpha(PURE_WHITE, 170) else shiftAccent(Color(0x4D6B16), keepBrightness = false)
    }

    /** Lime tints, from the weakest to the strongest. */
    val LIME_WASH by token { withAlpha(LIME, 10) }
    val LIME_TINT by token { withAlpha(LIME, 18) }
    val LIME_TINT_2 by token { withAlpha(LIME, 28) }
    val LIME_EDGE by token { withAlpha(LIME, 48) }
    val LIME_GLOW by token { withAlpha(LIME, 64) }
    val LIME_LINE by token { withAlpha(LIME, 153) }

    /** The selected text of an input. */
    val SELECTION by token { LIME_GLOW }

    /** A row or a tile with a lime state: a running export, the selected scoreboard layout. */
    val LIME_ROW by accentSurface(0x1D2116)
    val LIME_ROW_HOVER by accentSurface(0x20251A)

    /** The border of a checked option card. */
    val LIME_DIM_LINE by accentSurface(0x3D4A2A)

    val SAGE by accentOf(0xA3C586)
    val SAGE_TINT by token { withAlpha(SAGE, 26) }

    // ---- Status colors. On a light background they are darker, so that text in these colors is clear. ----

    /** Favorites, warnings and notes. */
    val YELLOW by onBackground(dark = 0xF2D64B, light = 0xA88700)
    val YELLOW_TINT by token { withAlpha(YELLOW, 20) }
    val YELLOW_LINE by token { withAlpha(YELLOW, 89) }
    val YELLOW_TEXT by onBackground(dark = 0xF3E2A4, light = 0x6B5600)

    /**
     * The card of a row to check in the review list (the user, 2026-12-27, design/review-possible-point/final.html): its
     * fill and its border on [PANEL], the muted text of its second line, the border of its quiet button, and the
     * borders of the key names in its buttons.
     */
    val YELLOW_CARD by token { withAlpha(YELLOW, 12) }
    val YELLOW_CARD_LINE by token { withAlpha(YELLOW, 50) }
    val YELLOW_MUTED by onBackground(dark = 0xA9A07A, light = 0x857334)
    val CARD_QUIET_LINE by surface(0x4A4A4A)
    val CARD_KEY_LINE by token { withAlpha(FG, 72) }
    val ON_LIME_KEY_LINE by token { withAlpha(ON_LIME, 128) }

    /**
     * The marks on the current point row of the review list, a row in [LIME_FILL] (the user, 2026-12-27, look D of
     * design/review-current-row): the dot of a point to review, the check mark, the star and the warning triangle (gold,
     * with its "!" in [ON_LIME_GOLD_INK]), and the overlap text. Dark marks on a light accent, light marks on a dark one.
     */
    val ON_LIME_BLUE by token { Color(if (needsLightInk(LIME_FILL)) 0xBFDDFF else 0x1C5FB0) }
    val ON_LIME_GREEN by token { Color(if (needsLightInk(LIME_FILL)) 0xB9F6CA else 0x1E6B1E) }
    val ON_LIME_GOLD by token { Color(if (needsLightInk(LIME_FILL)) 0xFFE082 else 0x7A5A00) }
    val ON_LIME_GOLD_INK by token { if (needsLightInk(LIME_FILL)) ON_LIGHT else PURE_WHITE }
    val ON_LIME_RED by token { Color(if (needsLightInk(LIME_FILL)) 0xFFCDD2 else 0x9A2A12) }

    /** The row of a point with a warning in the list of the detection review (the selected row is lime: [ON_LIME_GOLD]). */
    val WARNING_ROW by surface(0x3A3418)

    /**
     * The header of a game of the review list (the user, 2026-12-30, design/review-games/games-list.html): the band of
     * a game whose winners fit the change of the server, its left bar and its state text; and the band of a game to
     * check (its bar and text are [YELLOW]).
     */
    val GAME_FITS_ROW by surface(0x17231A)
    val GAME_FITS_LINE by onBackground(dark = 0x3F8F55, light = 0x3F8F55)
    val GAME_FITS_TEXT by onBackground(dark = 0x7FCE94, light = 0x2E7D44)
    val GAME_CHECK_ROW by surface(0x2C2611)

    /** The message of a game to check, under its header (the mockup: .hint). */
    val GAME_NOTE_ROW by surface(0x221E10)

    /** Quiet text on [WARNING_ROW], in place of [FG_3]. */
    val WARNING_ROW_TEXT by token { if (isLight(background)) Color(0x635A34) else shiftText(Color(0xA9A07A)) }

    /** Errors, failures and destructive actions. */
    val RED by onBackground(dark = 0xFF7351, light = 0xD9472A)
    val RED_TINT by token { withAlpha(RED, 26) }
    val RED_LINE by token { withAlpha(RED, 102) }
    val RED_LINE_2 by token { withAlpha(RED, 160) }
    val RED_TEXT by onBackground(dark = 0xFFB4A3, light = 0xA8321A)

    /** The dark fill of a quiet destructive button. */
    val RED_FILL by surface(0x3A1812)
    val RED_FILL_HOVER by surface(0x4A1D15)

    /** The fill of a strong destructive button. */
    val RED_SOLID = Color(0xC93D1C)
    val RED_SOLID_HOVER = Color(0xE0492A)

    /** A failed row of the exports table. */
    val RED_ROW by surface(0x221613)

    /** A warning that is not an error (the format mismatch of the detection): a 50 % mix of [RED] and [YELLOW]. */
    val ORANGE by onBackground(dark = 0xF8A44E, light = 0xC16715)

    /** Information. */
    val BLUE by onBackground(dark = 0x6FB5FF, light = 0x2A7AD4)
    val BLUE_TINT by token { withAlpha(BLUE, 31) }

    /**
     * The Detect tab colors of the Detect mockups where the shared token has an other hex (the manager, 2026-12-17: the
     * Detect tab has the exact mock colors; the other tabs keep [LIME_DEEP] and [SAGE]).
     */
    val DETECT_LIME_DEEP by accentOf(0x9FBE38)
    val DETECT_SAGE by accentOf(0xA7B78E)
    val DETECT_SAGE_TINT by token { withAlpha(DETECT_SAGE, 26) }

    /** The colors of player 1 and player 2 in the Detect wizard (--p1 and --p2 of the Detect mockups). */
    val PLAYER_1 by onBackground(dark = 0x4DA3FF, light = 0x2A7AD4)
    val PLAYER_2 by onBackground(dark = 0xFF6B81, light = 0xD93A55)

    /** Marked points on the timeline. */
    val GREEN = Color(0x4CAF50)

    // ---- Shades and highlights on any surface ----

    val SHADE = withAlpha(Color.BLACK, 40)
    val SHADE_2 = withAlpha(Color.BLACK, 89)
    val SCRIM = withAlpha(Color.BLACK, 150)
    val SCRIM_2 = withAlpha(Color.BLACK, 184)
    val HIGHLIGHT = withAlpha(Color.WHITE, 14)
    val HIGHLIGHT_2 = withAlpha(Color.WHITE, 31)
    val HIGHLIGHT_3 = withAlpha(Color.WHITE, 64)

    // ---- Video and timeline ----

    /** The area around the video frame. */
    val VIDEO_BG: Color = Color.BLACK

    /** The video range on the timeline. */
    val VIDEO_RANGE by token { withAlpha(BLUE, 140) }

    val PLAYHEAD by token { RED }

    // ---- Pictures of a court (previews that stand in for a video frame) ----

    val COURT_GRASS = Color(0x3A6E46)
    val COURT_GRASS_DARK = Color(0x1D3F28)
    val COURT_SURROUND = Color(0x2E4B3A)
    val COURT_HARD = Color(0x3D6B8C)
    val COURT_LINE = withAlpha(Color.WHITE, 70)
    val COURT_LINE_2 = withAlpha(Color.WHITE, 140)
    /** The outer lines of the court of the Detect step 3 (rgba(255,255,255,.75)), and its net band (rgba(16,21,28,.45)). */
    val COURT_LINE_3 = withAlpha(Color.WHITE, 191)
    val COURT_NET_BAND = withAlpha(Color(0x10151C), 115)
    /** The maps of the Stats tab (the build spec of S7): the area around the court, the net band, the lines, and the edge of a bounce dot. */
    val COURT_HARD_SURROUND = Color(0x2E5573)
    val COURT_NET_DARK = withAlpha(Color(0x10151C), 217)
    val COURT_MAP_LINE = withAlpha(Color.WHITE, 230)
    val COURT_DOT_EDGE = withAlpha(Color(0x0B0F14), 128)
    /** The line around the service box of the serve direction map, and the white texts on its zones. */
    val SERVE_BOX_LINE = Color(0xE9E9E9)
    val COURT_TEXT: Color = Color.WHITE
    /** The blue turf of a padel court. */
    val COURT_PADEL = Color(0x2C5DA0)
    /** The glass walls of a padel court: a light tint and a brighter edge. */
    val COURT_GLASS = withAlpha(Color.WHITE, 36)
    val COURT_GLASS_EDGE = withAlpha(Color.WHITE, 120)
    /** The sand of a beach tennis court, and the darker sand around it. */
    val COURT_SAND = Color(0xC9A86A)
    val COURT_SAND_SURROUND = Color(0x9C7F4C)
    /** The blue tape lines of a beach tennis court. */
    val COURT_TAPE = Color(0x1F4F8F)
    /** A net that shows the court behind it. */
    val COURT_NET = withAlpha(Color(0x10151C), 110)
    /** A table tennis table: the blue top, its darker front edge, the dark floor, and the white lines (TT-19). */
    val COURT_TABLE = Color(0x1F5A9E)
    val COURT_TABLE_EDGE = Color(0x143C6B)
    val COURT_TABLE_FLOOR = Color(0x24282E)
    val COURT_TABLE_LINE = withAlpha(Color.WHITE, 230)

    /** The warm stop of the app mark gradient. */
    val BRAND_GOLD = Color(0xEDE450)

    /** The white of the intro video captions, as in promo A (the key words are [DEFAULT_ACCENT]). */
    val INTRO_CAPTION = Color(0xE6E4E0)

    /** The soft light on the table tennis ball of the app mark: white with 25 % opacity. */
    val BRAND_BALL_LIGHT = Color(255, 255, 255, 64)

    // ---- Fixed colors for color math. A theme does not change them. ----

    val PURE_BLACK: Color = Color.BLACK
    val PURE_WHITE: Color = Color.WHITE
    val CLEAR = Color(0, 0, 0, 0)

    // ---- Seed math ----

    /**
     * A color that has the value of the current seeds. [compute] runs again after a seed change.
     * Java2D, Swing and FlatLaf read a color with [getRGB] when they paint, so a kept live color follows the theme.
     */
    private class LiveColor(private val compute: () -> Color) : Color(0, true) {
        @Volatile
        private var cachedRgb = 0

        @Volatile
        private var cachedGeneration = -1

        override fun getRGB(): Int {
            val current = generation
            if (cachedGeneration != current) {
                cachedRgb = compute().rgb
                cachedGeneration = current
            }
            return cachedRgb
        }

        // Color.hashCode() returns the value from the constructor. A live color must agree with equals(), which uses getRGB().
        override fun hashCode(): Int = rgb
    }

    /** A token: a live color that the object properties give out. */
    private class Token(compute: () -> Color) : ReadOnlyProperty<Any?, Color> {
        private val color = LiveColor(compute)

        override fun getValue(thisRef: Any?, property: KProperty<*>): Color = color
    }

    private fun token(compute: () -> Color) = Token(compute)

    /** A surface, a line or a dark tinted fill. It follows the background seed. */
    private fun surface(rgb: Int) = token { shiftSurface(Color(rgb)) }

    /** A text color. It follows the background seed. On a light background it is dark. */
    private fun text(rgb: Int) = token { shiftText(Color(rgb)) }

    /** A color for a dark background and a different color for a light background. */
    private fun onBackground(dark: Int, light: Int) = token { Color(if (isLight(background)) light else dark) }

    /** An accent color. It follows the hue, the saturation and the brightness of the accent seed. */
    private fun accentOf(rgb: Int) = token { shiftAccent(Color(rgb), keepBrightness = false) }

    /** A surface with an accent tint. The brightness follows the background seed. The tint follows the accent seed. */
    private fun accentSurface(rgb: Int) = token { shiftAccent(shiftSurface(Color(rgb)), keepBrightness = true) }

    /**
     * Moves [color] from the default background to the background seed. The distance from the default background stays
     * the same. On a light background the gray part of the distance is negative, so that the steps go darker.
     */
    private fun shiftSurface(color: Color, seed: Color = background): Color {
        if (seed == DEFAULT_BACKGROUND) return color
        val base = DEFAULT_BACKGROUND
        val dr = color.red - base.red
        val dg = color.green - base.green
        val db = color.blue - base.blue
        val gray = (dr + dg + db) / 3
        val step = if (isLight(seed)) -gray else gray
        return Color(
            (seed.red + step + dr - gray).coerceIn(0, 255),
            (seed.green + step + dg - gray).coerceIn(0, 255),
            (seed.blue + step + db - gray).coerceIn(0, 255),
        )
    }

    /**
     * Moves the text color [color] from the default background to the background seed. The text keeps its relative
     * position between the background and the strongest text. The strongest text is white on a dark background
     * and black on a light background.
     */
    private fun shiftText(color: Color, seed: Color = background): Color {
        if (seed == DEFAULT_BACKGROUND) return color
        val base = DEFAULT_BACKGROUND
        val end = if (isLight(seed)) 0 else 255
        fun channel(value: Int, baseValue: Int, seedValue: Int): Int {
            val share = (value - baseValue).toDouble() / (255 - baseValue)
            return (seedValue + (end - seedValue) * share).roundToInt().coerceIn(0, 255)
        }
        return Color(
            channel(color.red, base.red, seed.red),
            channel(color.green, base.green, seed.green),
            channel(color.blue, base.blue, seed.blue),
        )
    }

    /** A darker version of the accent [color] for marks on a light surface. Hue and saturation stay. */
    private fun markOf(color: Color): Color {
        val hsb = Color.RGBtoHSB(color.red, color.green, color.blue, null)
        return Color(Color.HSBtoRGB(hsb[0], hsb[1], minOf(hsb[2], MARK_BRIGHTNESS_ON_LIGHT)) and 0xFFFFFF)
    }

    private const val MARK_BRIGHTNESS_ON_LIGHT = 0.52f

    /** Turns the hue of [color] by the hue difference between the base accent and the accent seed. Scales the saturation. */
    private fun shiftAccent(color: Color, keepBrightness: Boolean): Color {
        val seed = accent
        if (seed == BASE_ACCENT) return color
        val from = Color.RGBtoHSB(BASE_ACCENT.red, BASE_ACCENT.green, BASE_ACCENT.blue, null)
        val to = Color.RGBtoHSB(seed.red, seed.green, seed.blue, null)
        val hsb = Color.RGBtoHSB(color.red, color.green, color.blue, null)
        val hue = hsb[0] + to[0] - from[0]
        val saturation = (hsb[1] * to[1] / from[1]).coerceIn(0f, 1f)
        val brightness = if (keepBrightness) hsb[2] else (hsb[2] * to[2] / from[2]).coerceIn(0f, 1f)
        return Color(Color.HSBtoRGB(hue, saturation, brightness) and 0xFFFFFF)
    }

    private fun isLight(color: Color) = 0.299 * color.red + 0.587 * color.green + 0.114 * color.blue > 128

    /**
     * [color] as a mark on the surfaces of the app, for example a player name in the player color. When [color] has
     * too little contrast with [BG], it is mixed with white on a dark background, or with black on a light background.
     * The hue stays. The result is live, so it follows a theme change.
     */
    fun readableOnSurface(color: Color): Color {
        val base = Color(color.rgb and 0xFFFFFF)
        return LiveColor { readable(base) }
    }

    private fun readable(color: Color, minContrast: Double = MIN_MARK_CONTRAST): Color {
        val bg = luminance(BG)
        val toward = if (isLight(background)) PURE_BLACK else PURE_WHITE
        var part = 0.0
        var mixed = color
        while (contrast(luminance(mixed), bg) < minContrast && part < 1.0) {
            part += 0.01
            mixed = mix(color, toward, part)
        }
        return mixed
    }

    /** The minimum WCAG contrast of [readableOnSurface] (level AA for text). */
    private const val MIN_MARK_CONTRAST = 4.5

    /** The minimum WCAG contrast of [LIME] with [BG] (level AA for icons and large text). */
    private const val MIN_ACCENT_MARK_CONTRAST = 3.0

    /** True when white text has more contrast on [fill] than the dark lime text. */
    private fun needsLightInk(fill: Color): Boolean {
        val l = luminance(fill)
        return contrast(l, 1.0) > contrast(l, luminance(shiftAccent(Color(0x142000), keepBrightness = false)))
    }

    /** The relative luminance of the WCAG definition, from 0 (black) to 1 (white). */
    private fun luminance(color: Color): Double {
        fun channel(value: Int): Double {
            val v = value / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    private fun contrast(a: Double, b: Double) = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)

    private fun mix(from: Color, to: Color, part: Double): Color {
        fun channel(a: Int, b: Int) = (a + (b - a) * part).roundToInt().coerceIn(0, 255)
        return Color(channel(from.red, to.red), channel(from.green, to.green), channel(from.blue, to.blue))
    }

    /** The colors of a small picture of the app with the background seed [background], for the theme control. */
    data class ThemePreviewColors(val background: Color, val sidebar: Color, val border: Color, val text: Color, val quietText: Color)

    /** The preview colors for the background seed [background]. They do not depend on the current seeds. */
    fun previewColors(background: Color): ThemePreviewColors {
        val seed = Color(background.rgb and 0xFFFFFF)
        return ThemePreviewColors(
            background = seed,
            sidebar = shiftSurface(Color(0x1C1C1C), seed),
            border = shiftSurface(Color(0x363636), seed),
            text = shiftText(Color(0xE4E4E4), seed),
            quietText = shiftText(Color(0x6A6A6A), seed),
        )
    }

    /** [color] with the opacity [alpha] (0 to 255). For a live [color] the result is also live. */
    fun withAlpha(color: Color, alpha: Int): Color =
        if (color is LiveColor) LiveColor { fixedAlpha(color, alpha) } else fixedAlpha(color, alpha)

    private fun fixedAlpha(color: Color, alpha: Int) = Color(color.red, color.green, color.blue, alpha.coerceIn(0, 255))

    /** [color] as "#RRGGBB", or as "#RRGGBBAA" when it is not opaque. For FlatLaf style strings. */
    fun hex(color: Color): String =
        if (color.alpha == 255) MachineFormats.format("#%06X", color.rgb and 0xFFFFFF)
        else MachineFormats.format("#%06X%02X", color.rgb and 0xFFFFFF, color.alpha)
}
