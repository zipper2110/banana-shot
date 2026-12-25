package org.litvin.ui.intro

import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.i18n.tr
import org.litvin.media.PlayerStatus
import org.litvin.media.ReplaySound
import org.litvin.media.SwingMediaPlayer
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.File
import java.util.prefs.Preferences
import javax.imageio.ImageIO
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JPanel
import javax.swing.Timer

/*
 * The intro video of the detection (gap-program rows bbd216ec, 4241b00f, ab4c2329, 58296da3 and 000837de; the author,
 * 2026-12-19): a short video in the app package (S7 made it). A modal window opens on a poster frame with a large play
 * button. A click plays the video with the app's mpv player, with sound (music only, no voice); then "Mute" and "Play
 * again" show. The words are in subtitles in the app language. The window opens once, at the first start of the 2.0
 * app, before the "What's new" popup, and Help > Detect opens it again. It sends nothing.
 */

/** The files of the intro in the app (the resources in `intro/`). To use a new video, replace the files there. */
object DetectIntroMedia {
    const val VIDEO = "intro/detect-intro.mp4"
    const val STILL = "intro/detect-intro.jpg"

    /**
     * The subtitles: the start and the end in ms, and the catalog key of the text. The times follow the video; the
     * texts are in the catalogs, so each language has its subtitles.
     */
    val CUES: List<Triple<Long, Long, String>> = listOf(
        Triple(300L, 2_000L, "intro.cue.1"),
        Triple(2_000L, 4_000L, "intro.cue.2"),
        Triple(4_000L, 5_600L, "intro.cue.3"),
        Triple(5_600L, 7_000L, "intro.cue.4"),
        Triple(7_000L, 11_000L, "intro.cue.5"),
        Triple(11_000L, 14_000L, "intro.cue.6"),
        Triple(14_000L, 17_000L, "intro.cue.7"),
        Triple(17_000L, 18_900L, "intro.cue.8"),
        Triple(18_900L, 20_000L, "intro.cue.9"),
        Triple(20_000L, 22_600L, "intro.cue.10"),
    )

    /** Copies the video to [dir], for mpv. Null when the app has no video. */
    fun video(dir: File): File? = copy(VIDEO, File(dir, "detect-intro.mp4"))

    /** The poster frame (at 1 s): the window opens on it, and shows it when the video cannot play. */
    fun still(): BufferedImage? = runCatching {
        DetectIntroMedia::class.java.classLoader.getResourceAsStream(STILL)?.use(ImageIO::read)
    }.getOrNull()

    /**
     * The captions in the app language, as an ASS file in [dir]: the look of promo A (the author, 2026-12-19). Inter
     * Bold (the app bundles it; mpv reads the bundled fonts), white, the key words in lime. Fonts without a glyph (for
     * example CJK) fall back to a system font.
     */
    fun subtitles(dir: File, language: String): File? = runCatching {
        dir.mkdirs()
        File(dir, "detect-intro-$language.ass").apply { writeText(ass(), Charsets.UTF_8) }
    }.getOrNull()

    /**
     * The ASS text of [CUES] in the app language. In the catalog texts, `*words*` are the key words: they get the
     * lime color. The rest is white.
     */
    internal fun ass(): String = buildString {
        append(ASS_HEAD)
        for ((start, end, key) in CUES) {
            append("Dialogue: 0,").append(assTime(start)).append(',').append(assTime(end))
            append(",Caption,,0,0,0,,{\\blur6}").append(assText(tr(key))).append('\n')
        }
    }

    /** The catalog text with the `*key words*` in lime. Braces and backslashes of the text cannot start an ASS tag. */
    internal fun assText(text: String): String {
        val plain = text.replace("\\", "\u29F5").replace("{", "(").replace("}", ")")
        val parts = plain.split('*')
        return parts.mapIndexed { index, part -> if (index % 2 == 1) "{\\c${assColor(LIME)}}$part{\\c${assColor(WHITE)}}" else part }
            .joinToString("")
    }

    private val LIME get() = org.litvin.ui.commons.Palette.DEFAULT_ACCENT
    private val WHITE get() = org.litvin.ui.commons.Palette.INTRO_CAPTION

    /** An ASS color: &HBBGGRR&. */
    private fun assColor(color: java.awt.Color) = "&H%02X%02X%02X&".format(java.util.Locale.ROOT, color.blue, color.green, color.red)

    private fun assTime(ms: Long): String =
        "%d:%02d:%02d.%02d".format(java.util.Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000 / 10)

    /** The head of the ASS file: the style of S7 (Inter Bold 84 at 1920x1080, bottom center, a soft shadow). */
    private val ASS_HEAD: String
        get() {
            val white = assColor(WHITE).removeSuffix("&").removePrefix("&H")
            return "[Script Info]\nScriptType: v4.00+\nPlayResX: 1920\nPlayResY: 1080\nWrapStyle: 0\nScaledBorderAndShadow: yes\n\n" +
                "[V4+ Styles]\nFormat: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, " +
                "Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, " +
                "MarginL, MarginR, MarginV, Encoding\n" +
                "Style: Caption,${org.litvin.shared.util.BundledFonts.INTER},84,&H00$white,&H00$white,&H90000000,&H70000000,-1,0,0,0,100,100,-1,0,1,3,3,2,80,80,70,1\n\n" +
                "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"
        }

    private fun copy(resource: String, target: File): File? = runCatching {
        val stream = DetectIntroMedia::class.java.classLoader.getResourceAsStream(resource) ?: return null
        target.parentFile.mkdirs()
        stream.use { input -> target.outputStream().use { input.copyTo(it) } }
        target
    }.getOrNull()
}

/** Keeps that the intro opened one time. "Show all hints again" does not reset it. */
interface IntroMemory {
    fun isShown(): Boolean
    fun shown()
}

class PreferencesIntroMemory(private val preferences: Preferences) : IntroMemory {
    override fun isShown() = preferences.getBoolean(KEY, false)

    override fun shown() = preferences.putBoolean(KEY, true)

    companion object {
        /** The preference key. The tests that start the app set it, so the intro does not open over them. */
        const val KEY = "intro.detect.shown"
    }
}

/**
 * The intro at the first start of the 2.0 app, for new and updated users. [start] opens it once, when no hint, toast or
 * modal dialog is on the screen ([HintController.whenFree]): the app calls it after the statistics question. The
 * dialogs that must come after the intro ("What's new") wait in [afterIntro] until it closes. [open] shows the window
 * and calls its argument when the window closes. "Got it", the close button and Esc all end it for good.
 */
class StartupIntro(
    private val memory: IntroMemory,
    private val hints: HintController,
    private val open: (onClosed: () -> Unit) -> Unit,
) {
    private var done = memory.isShown()
    private val waiting = ArrayList<() -> Unit>()

    /** True while the intro must still show or shows now. */
    val pending: Boolean get() = !done

    /** Opens the intro if it did not show before, then runs [then]. Without the intro, [then] runs at once. */
    fun start(owner: JComponent, then: () -> Unit = {}) {
        if (done) {
            then()
            return
        }
        hints.whenFree(owner) {
            if (memory.isShown()) {
                finish()
                then()
            } else {
                memory.shown()
                open {
                    finish()
                    then()
                }
            }
        }
    }

    /** Runs [action] after the intro closed, or at once when there is no intro. */
    fun afterIntro(action: () -> Unit) {
        if (done) action() else waiting += action
    }

    private fun finish() {
        if (done) return
        done = true
        val actions = waiting.toList()
        waiting.clear()
        actions.forEach { it() }
    }
}

/**
 * The intro window. It opens on [still] (the poster frame) with a large play button. A click plays [video] with sound
 * and [subtitles]; then "Mute" and "Play again" show under the video (the video of mpv is a native window and covers
 * the parts on it). When the video cannot play (no file, an error of the player, or no picture after
 * [START_LIMIT_MS]), the window keeps the poster frame and has no play button. The sound plays at [VOLUME] (the author,
 * 2026-12-19): half of the full output of mpv. The system volume and the other players do not change.
 */
internal class DetectIntroDialog(
    owner: Window?,
    private val player: SwingMediaPlayer?,
    private val video: File?,
    private val subtitles: File?,
    still: BufferedImage?,
) : JDialog(owner, tr("intro.window"), ModalityType.APPLICATION_MODAL) {
    private val cards = CardLayout()
    private val poster = Poster(still) { play() }
    private val area = JPanel(cards).apply {
        name = "intro-video"
        background = Palette.BG
        preferredSize = Dimension(VIDEO_W, VIDEO_H)
        border = BorderFactory.createLineBorder(Palette.LINE)
        add(poster, STILL_CARD)
        player?.let { add(JPanel(BorderLayout()).apply { add(it.component, BorderLayout.CENTER) }, VIDEO_CARD) }
    }
    private val progress = ProgressLine()
    private var muted = false
    private var loaded = false
    private var ready = false
    private var playRequested = false
    private var started = false
    private var failed = false

    val muteButton = UiButton(tr("intro.mute"), Material2MZ.VOLUME_UP, UiButton.Kind.GHOST).apply {
        name = "intro-mute"
        addActionListener { setMuted(!muted) }
    }
    val replayButton = UiButton(tr("intro.replay"), Material2MZ.REPLAY, UiButton.Kind.GHOST).apply {
        name = "intro-replay"
        addActionListener { replay() }
    }
    private val controls = JPanel(BorderLayout()).apply {
        isOpaque = false
        add(progress, BorderLayout.NORTH)
        add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 6)).apply {
            isOpaque = false
            add(muteButton)
            add(DialogKit.gap(4))
            add(replayButton)
        }, BorderLayout.CENTER)
    }
    private val gotIt = UiButton(tr("intro.gotIt"), kind = UiButton.Kind.LIME).apply {
        name = "intro-got-it"
        addActionListener { close() }
    }
    private val startLimit = Timer(START_LIMIT_MS) { if (!started) fail() }.apply { isRepeats = false }

    init {
        name = "intro-dialog"
        // The space of the video controls stays while they are hidden, so the window keeps its size at the first play
        controls.preferredSize = controls.preferredSize
        // B-88: a click on Mute or Replay does not take the focus, so that Space does not press the button again
        org.litvin.ui.commons.PageFocus.noFocusOnClick(controls)
        muteButton.isVisible = false
        replayButton.isVisible = false
        progress.isVisible = false
        val body = JPanel(BorderLayout(0, 0)).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(4, DialogKit.PAD_X, 14, DialogKit.PAD_X)
            add(area, BorderLayout.NORTH)
            add(controls, BorderLayout.CENTER)
            add(WrapText(tr("intro.text"), UiKit.font(13f), Palette.FG_2, 1.45f, VIDEO_W).apply {
                border = BorderFactory.createEmptyBorder(6, 0, 0, 0)
            }, BorderLayout.SOUTH)
        }
        val footer = DialogKit.footer(
            left = listOf(javax.swing.JLabel(tr("intro.again")).apply {
                font = UiKit.font(12f)
                foreground = Palette.FG_3
            }),
            right = listOf(gotIt),
        )
        contentPane = DialogKit.content(VIDEO_W + DialogKit.PAD_X * 2, DialogKit.head(tr("intro.title")), body, footer)
        defaultCloseOperation = DO_NOTHING_ON_CLOSE
        addWindowListener(object : java.awt.event.WindowAdapter() {
            override fun windowClosing(e: java.awt.event.WindowEvent?) = close()
        })
        DialogKit.onEscape(this) { close() }
        rootPane.defaultButton = gotIt
        isResizable = false
        pack()
        setLocationRelativeTo(owner)
        if (player == null || video == null) fail()
    }

    /** The play button of the poster: loads the video and plays it with sound. */
    fun play() {
        val player = player ?: return
        val video = video ?: return
        if (failed || playRequested) return
        playRequested = true
        poster.playable = false
        player.onReady = { EventQueue.invokeLater(::onReady) }
        player.onStatusChanged = { status -> EventQueue.invokeLater { statusChanged(status) } }
        player.onTimeChanged = { ms -> EventQueue.invokeLater { progress.at(ms, player.totalDurationMs()) } }
        cards.show(area, VIDEO_CARD)
        muteButton.isVisible = true
        replayButton.isVisible = true
        progress.isVisible = true
        if (!loaded) {
            loaded = true
            player.load(video)
        }
        startLimit.start()
        if (ready) onReady()
    }

    private fun onReady() {
        val player = player ?: return
        ready = true
        if (failed || !isDisplayable || !playRequested) return
        subtitles?.let(player::setSubtitleFile)
        player.setReplaySound(ReplaySound(1.0, muted, VOLUME))
        player.play()
    }

    private fun statusChanged(status: PlayerStatus) {
        when (status) {
            PlayerStatus.PLAYING -> started = true
            PlayerStatus.ERROR -> fail()
            else -> Unit
        }
    }

    /** "Mute" and "Sound on". */
    fun setMuted(value: Boolean) {
        muted = value
        muteButton.text = tr(if (muted) "intro.unmute" else "intro.mute")
        muteButton.ikon = if (muted) Material2MZ.VOLUME_OFF else Material2MZ.VOLUME_UP
        if (!failed && loaded) player?.setReplaySound(ReplaySound(1.0, muted, VOLUME))
    }

    /** "Play again": from the start. At the end mpv stays at the last frame. */
    private fun replay() {
        val player = player ?: return
        if (failed) return
        player.seek(0)
        player.play()
    }

    /** The video cannot play: the poster frame stays, with no play button and no video controls. */
    private fun fail() {
        if (failed) return
        failed = true
        startLimit.stop()
        if (loaded) player?.pause()
        poster.playable = false
        cards.show(area, STILL_CARD)
        muteButton.isVisible = false
        replayButton.isVisible = false
        progress.isVisible = false
    }

    /** For tests: true when the window shows the poster frame because the video cannot play. */
    val showsStill: Boolean get() = failed

    /** For tests: true while the poster with the play button shows. */
    val showsPlayButton: Boolean get() = poster.playable && poster.isShowing

    fun close() {
        startLimit.stop()
        player?.let {
            it.onReady = null
            it.onStatusChanged = null
            it.onTimeChanged = null
            if (loaded) {
                it.setReplaySound(null)
                it.pause()
            }
            it.close()
        }
        dispose()
    }

    /** The poster frame, scaled to the area, with a large play button while [playable]. A click plays. */
    private class Poster(private val image: BufferedImage?, onPlay: () -> Unit) : JPanel() {
        var playable = true
            set(value) {
                field = value
                cursor = if (value) java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR) else null
                repaint()
            }

        init {
            name = "intro-poster"
            background = Palette.BG
            toolTipText = tr("intro.play")
            getAccessibleContext().accessibleName = tr("intro.play")
            cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
            addMouseListener(object : java.awt.event.MouseAdapter() {
                override fun mouseClicked(e: java.awt.event.MouseEvent) {
                    if (playable) onPlay()
                }
            })
            // Space and Enter on the poster play too
            isFocusable = true
            getInputMap(WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke("SPACE"), "intro-play")
            actionMap.put("intro-play", object : javax.swing.AbstractAction() {
                override fun actionPerformed(e: java.awt.event.ActionEvent?) {
                    if (playable) onPlay()
                }
            })
        }

        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            val g2 = g.create() as Graphics2D
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            image?.let { g2.drawImage(it, 0, 0, width, height, null) }
            if (playable) {
                g2.color = Palette.SHADE_2
                g2.fillRect(0, 0, width, height)
                val d = PLAY_SIZE.toDouble()
                val cx = width / 2.0
                val cy = height / 2.0
                g2.color = Palette.LIME
                g2.fill(java.awt.geom.Ellipse2D.Double(cx - d / 2, cy - d / 2, d, d))
                g2.color = Palette.ON_LIME
                g2.fill(java.awt.geom.Path2D.Double().apply {
                    moveTo(cx - d * 0.14, cy - d * 0.22)
                    lineTo(cx + d * 0.25, cy)
                    lineTo(cx - d * 0.14, cy + d * 0.22)
                    closePath()
                })
            }
            g2.dispose()
        }
    }

    /** The part of the video that played, as a thin line under the video. */
    private class ProgressLine : JComponent() {
        private var fraction = 0.0

        init {
            preferredSize = Dimension(VIDEO_W, 3)
        }

        fun at(ms: Long, total: Long) {
            fraction = if (total > 0) (ms.toDouble() / total).coerceIn(0.0, 1.0) else 0.0
            repaint()
        }

        override fun paintComponent(g: Graphics) {
            g.color = Palette.TRACK
            g.fillRect(0, 0, width, height)
            g.color = Palette.LIME
            g.fillRect(0, 0, (width * fraction).toInt(), height)
        }
    }

    companion object {
        const val VIDEO_W = 600
        const val VIDEO_H = 338
        private const val VIDEO_CARD = "video"
        private const val STILL_CARD = "still"
        private const val PLAY_SIZE = 76

        /** No picture after this time from the click on play: the window keeps the poster frame. */
        const val START_LIMIT_MS = 8_000

        /** The mpv volume of the intro: 50 percent of the full output (the author, 2026-12-19). */
        const val VOLUME = 50
    }
}
