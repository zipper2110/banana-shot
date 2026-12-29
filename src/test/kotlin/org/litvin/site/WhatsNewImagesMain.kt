package org.litvin.site

import org.litvin.OverlaySpan
import org.litvin.ScoreboardComponent
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.export.preview.ExportPreviewTimeline
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardLayouts
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.i18n.tr
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.Sport
import org.litvin.export.ExportReplay
import org.litvin.stats.StatsCard
import org.litvin.stats.StatsCardVideo
import org.litvin.stats.StatsReport
import org.litvin.stats.StatsSettingsV1
import org.litvin.points.ReplayV1
import org.litvin.media.VideoReadCheck
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.ScoreboardSceneImage
import org.litvin.ui.commons.Theme
import org.litvin.ui.commons.UiButton
import org.litvin.ui.tabs.export.ExportPreviewStrip
import org.litvin.ui.tabs.stats.StatsCardPreview
import org.litvin.ui.tabs.projects.components.NewProjectDialog
import org.litvin.ui.tabs.projects.components.NewProjectRequest
import org.litvin.ui.tabs.points.ui.TimelinePreviewSample
import org.kordamp.ikonli.feather.Feather
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.Graphics2D
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.BasicStroke
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.Window
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.random.Random

/**
 * Renders the images of the "What's new" pages (B-54) with the drawing code of the app:
 * - 1.5.0: the "New project" dialog with several files (B-49) and the export preview (B-75).
 * - 1.6.0: a table tennis match with the "Table Tennis" scoreboard (B-79).
 * - 2.0.0: the top of the Result step of a detection run (site decision 93): the fan of found clips, "It found 38
 *   points" and the chips. It comes from the page "5-result" of WizardScaleSnapshotMain (work area 1280x900: at
 *   1280x700 the longer Russian and German texts make the card TIGHT, and a TIGHT card has no picture;
 *   -Dsun.java2d.uiScale=1.0, -Dwizard.languages=<code>, -Dwizard.clipImages=<folder>), in the folder `<shots>/wiz`.
 *   The clips must show only public site stills: strip-02.jpg, strip-08.jpg and strip-05.jpg in the clip folder are
 *   site/public/assets/frames/hero.webp, scoring.webp and picture.webp (`ffmpeg -i <webp> -q:v 2 <jpg>`).
 *   Also the timeline zoom (option C of site decision 94): the Points timeline of TimelinePreviewSample (2.5 h,
 *   200 points), with a magnifier that shows the same place zoomed in. It needs no shots.
 * The images are 546 logical px wide, as the images of 1.4.0, on the background of the popup. Each image has two files
 * (site tasks 108 and 109): `zoom.png` (546 px) for the Markdown page and older apps, and `zoom@2x.png` (1092 px).
 * The app (since site task 109) loads the @2x file when it exists and shows it at 546 px, sharp on a scaled screen.
 * A language file `zoom.ru.png` gets `zoom.ru@2x.png`.
 *
 * Run it from the repository root (not headless, because the dialog needs a window peer):
 * ```
 * mvn -q test-compile exec:java -Dexec.classpathScope=test -Dapp.mainClass=org.litvin.site.WhatsNewImagesMainKt -Dexec.args="--release=1.6.0 --language=de"
 * ```
 * Options:
 * - `--release=<version>`: 1.5.0, 1.6.0, or 2.0.0. The default is 1.6.0.
 * - `--out=<folder>`: the output folder. The default is `site/public/changelog/<version>`.
 * - `--language=<code>`: the app language. The default is English. Other languages get the suffix `.<code>`.
 * - `--frame=<file.png>`: the video frame of the preview image. The default is `target/wn150/hero.png`
 *   (`ffmpeg -i site/public/assets/frames/hero.webp target/wn150/hero.png`).
 * - `--shots=<folder>`: 2.0.0 only, the folder with `wiz`. The default is `target/wn200`.
 */
fun main(args: Array<String>) {
    Locale.setDefault(Locale.US)
    val options = args.associate { arg ->
        require(arg.startsWith("--") && "=" in arg) { "Unknown argument: $arg. Use --release=, --out=, --language=, --frame=, or --shots=." }
        arg.removePrefix("--").substringBefore('=') to arg.substringAfter('=')
    }
    val unknown = options.keys - setOf("release", "out", "language", "frame", "shots")
    require(unknown.isEmpty()) { "Unknown options: $unknown. Use --release=, --out=, --language=, --frame=, or --shots=." }
    val release = options["release"] ?: "1.6.0"
    require(release in setOf("1.5.0", "1.6.0", "2.0.0")) { "Unknown release: $release. Use 1.5.0, 1.6.0, or 2.0.0." }
    val language = options["language"]?.let { code ->
        requireNotNull(AppLanguage.ofCode(code)) { "Unknown language: $code. Use one of ${AppLanguage.entries.map { it.code }}." }
    }
    language?.let { I18n.install(Messages.of(it)) }
    val suffix = language?.takeIf { it != AppLanguage.ENGLISH }?.let { ".${it.code}" }.orEmpty()
    val out = File(options["out"] ?: "site/public/changelog/$release").apply { mkdirs() }

    SwingUtilities.invokeAndWait {
        Theme.start(AppTheme.DARK)
        if (release == "1.5.0") {
            val frame = ImageIO.read(File(options["frame"] ?: "target/wn150/hero.png"))
            write({ WhatsNewImages.files() }, File(out, "several-files$suffix.png"))
            write({ WhatsNewImages.preview(frame) }, File(out, "export-preview$suffix.png"))
        } else if (release == "2.0.0") {
            val shots = File(options["shots"] ?: "target/wn200")
            val code = language?.code ?: AppLanguage.ENGLISH.code
            val tag = if (code == AppLanguage.ENGLISH.code) "" else "-$code"
            val result = ImageIO.read(File(shots, "wiz/detect-tab-1280x900-100$tag-5-result.png"))
            write({ WhatsNewImages.detectionResult(result) }, File(out, "detection$suffix.png"))
            write({ WhatsNewImages.zoomLens() }, File(out, "zoom$suffix.png"))
        } else {
            write({ WhatsNewImages.tableTennis() }, File(out, "table-tennis$suffix.png"))
        }
    }
    System.exit(0)
}

/** Writes [file] (1x) and its @2x file (`zoom.png` and `zoom@2x.png`) with the image of [make]. */
private fun write(make: () -> BufferedImage, file: File) {
    for (scale in listOf(1, 2)) {
        WhatsNewImages.scale = scale
        val image = make()
        val out = if (scale == 1) file else File(file.parentFile, file.name.removeSuffix(".png") + "@2x.png")
        ImageIO.write(image, "png", out)
        println("${out.path}: ${image.width} x ${image.height}")
    }
}

internal object WhatsNewImages {
    const val WIDTH = 546
    private const val PAD = 20

    /** The pixels for each logical px: 1 for the 1x file, 2 for the @2x file (site tasks 108 and 109). */
    var scale = 1
    private val BACKGROUND = Color(0x1D2126)
    private val FRAME_LINE = Color(0x2C3138)

    /** The "Video" field of the "New project" dialog with three files of one match. */
    fun files(): BufferedImage {
        val folder = "/Users/coach/Movies/Club final"
        val paths = listOf("GX010042.MP4", "GX020042.MP4", "GX030042.MP4").map { "$folder/$it" }
        val request = NewProjectRequest(name = "Club final", sourceVideoPath = paths.first(), sourceVideoPaths = paths)
        val constructor = NewProjectDialog::class.java.declaredConstructors.single { it.parameterCount == 4 }
        constructor.isAccessible = true
        val chooser: (Component, String) -> List<String>? = { _, _ -> null }
        val dialog = constructor.newInstance(null, request, chooser, VideoReadCheck { null }) as JDialog
        try {
            val content = dialog.contentPane as JComponent
            content.size = content.preferredSize
            layoutAll(content)
            val hint = find(content, "new-project-video-hint")
            val form = hint.parent
            val field = form.components[form.components.indexOf(hint) - 1]
            val top = SwingUtilities.convertRectangle(form, field.bounds, content)
            val bottom = SwingUtilities.convertRectangle(form, hint.bounds, content)
            val left = SwingUtilities.convertPoint(form, 0, 0, content).x
            val crop = Rectangle(left - 4, top.y - 8, form.width + 8, bottom.y + bottom.height - top.y + 16)
            return framed(paint(content, crop), Palette.BG)
        } finally {
            dialog.dispose()
        }
    }

    /** The export preview: a video frame with the scoreboard, and the item strip under it. */
    fun preview(frame: BufferedImage): BufferedImage {
        val inner = (WIDTH - 2 * PAD) * scale
        val videoH = inner * 9 / 16
        val video = BufferedImage(inner, videoH, BufferedImage.TYPE_INT_ARGB)
        video.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(frame, 0, 0, inner, videoH, null)
            val display = ScoreboardComponent.display(
                OverlaySpan(
                    startMs = 0L, endMs = 1L, text = "",
                    p1Name = "Edvard", p2Name = "Dima", p2ColorHex = "#FF3B3B",
                    p1Pts = 2, p2Pts = 1, gamesP1 = 4, gamesP2 = 3,
                    completedSets = listOf(6 to 4), server = 1,
                ),
            )
            val settings = ScoreboardSettingsV1(title = "Club final")
            val scene = ScoreboardLayouts.scene(display, settings)
            val place = ScoreboardAss.place(scene, settings, 0.0, 0.0, inner.toDouble(), videoH.toDouble())
            ScoreboardSceneImage.draw(this, scene, place.x, place.y, place.scale)
            dispose()
        }

        val card = StatsCardVideo(listOf(), pageDurationMs = 6_000L)
        val items = mutableListOf<ExportPreviewTimeline.Item>()
        var out = 0L
        val lengths = listOf(9_000L, 14_000L, 7_000L, 21_000L, 11_000L, 8_000L, 16_000L, 10_000L)
        lengths.forEachIndexed { index, length ->
            val start = 60_000L * (index + 1)
            items += ExportPreviewTimeline.Video(out, start, start + length, start, "p${index + 1}")
            out += length
            if (index == 3) {
                val replay = ExportReplay("p4", (start + length).toInt(), ReplayV1((start + length - 5_000).toInt(), (start + length).toInt()))
                items += ExportPreviewTimeline.Replay(out, replay)
                out += replay.playMs
            }
        }
        items += ExportPreviewTimeline.Card(out, card.copy(pages = List(2) { StatsCard.pages(sampleContent()).first() }), null, null)
        val timeline = ExportPreviewTimeline(items)
        val strip = ExportPreviewStrip(timeline, (1..lengths.size).associateBy { "p$it" }, onSelect = {})
        val current = items.indexOfFirst { it is ExportPreviewTimeline.Video && it.pointId == "p3" }
        strip.setPosition(current, items[current].outStartMs + 3_000L)

        val controls = JPanel(BorderLayout(10, 0)).apply {
            background = Palette.PANEL
            border = BorderFactory.createEmptyBorder(10, 0, 10, 0)
            add(UiButton(tr("export.preview.previous"), Feather.SKIP_BACK), BorderLayout.WEST)
            add(strip, BorderLayout.CENTER)
            add(UiButton(tr("export.preview.next"), Feather.SKIP_FORWARD), BorderLayout.EAST)
        }
        controls.size = Dimension(inner / scale, controls.preferredSize.height)
        layoutAll(controls)
        val controlsImage = paint(controls, Rectangle(0, 0, controls.width, controls.height))

        val body = BufferedImage(inner, videoH + controlsImage.height, BufferedImage.TYPE_INT_ARGB)
        body.createGraphics().apply {
            color = Palette.PANEL
            fillRect(0, 0, body.width, body.height)
            drawImage(video, 0, 0, null)
            drawImage(controlsImage, 0, videoH, null)
            dispose()
        }
        return framed(body, Palette.PANEL, padding = 0)
    }

    /**
     * A table tennis match (B-79): the table of the Stats tab as the video frame, and the "Table Tennis" scoreboard
     * with the finished games 11–7, 9–11, 11–6, and 10–8 with GAME POINT in the fourth game.
     */
    fun tableTennis(): BufferedImage {
        val inner = (WIDTH - 2 * PAD) * scale
        val videoH = inner * 9 / 16
        val video = BufferedImage(inner, videoH, BufferedImage.TYPE_INT_ARGB)
        video.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            val drawTable = StatsCardPreview::class.java.getDeclaredMethod(
                "drawTable", Graphics2D::class.java,
                Double::class.javaPrimitiveType, Double::class.javaPrimitiveType,
                Double::class.javaPrimitiveType, Double::class.javaPrimitiveType,
            )
            drawTable.isAccessible = true
            drawTable.invoke(StatsCardPreview(), this, 0.0, 0.0, inner.toDouble(), videoH.toDouble())
            val finished = listOf(11 to 7, 9 to 11, 11 to 6)
            val display = ScoreboardComponent.display(
                OverlaySpan(
                    startMs = 0L, endMs = 1L, text = "",
                    p1Name = "Lena", p2Name = "Marco", p2ColorHex = "#FF3B3B",
                    sport = Sport.TABLE_TENNIS,
                    isTiebreak = true, tbP1 = 10, tbP2 = 8, p1Pts = 10, p2Pts = 8,
                    setsP1 = 2, setsP2 = 1,
                    completedSets = finished, completedSetTiebreaks = finished.map { null },
                    server = 1,
                    badge = DisplayFormats.upper(tr("video.badge.gamePoint")),
                ),
            )
            // The largest size of the app (200 %), so that the scoreboard is easy to read in the popup.
            val settings = ScoreboardSettingsV1(title = "Club league", sizePercent = ScoreboardSettingsV1.MAX_SIZE_PERCENT)
                .forNewProject(Sport.TABLE_TENNIS)
            val scene = ScoreboardLayouts.scene(display, settings)
            val place = ScoreboardAss.place(scene, settings, 0.0, 0.0, inner.toDouble(), videoH.toDouble())
            ScoreboardSceneImage.draw(this, scene, place.x, place.y, place.scale)
            dispose()
        }
        return framed(video, Palette.PANEL)
    }

    /**
     * 2.0.0: the top of the Result step (the page "5-result" of WizardScaleSnapshotMain at 1280x900 and 100 %): the
     * fan of found clips, the title with the count of points, and the chips, down to the line above "In the review".
     * The header is taller in some languages (German: 12 px less), so the crop finds the lines (38, 38, 38) of the
     * card: its top line, the line under the header, and its left and right lines.
     */
    fun detectionResult(tab: BufferedImage): BufferedImage {
        fun c(x: Int, y: Int) = tab.getRGB(x, y) and 0xFFFFFF
        val line = 0x262626
        val probe = 240
        val top = (40 until tab.height).first { c(probe, it) == line }
        val bottom = (top + 2 until tab.height).first { c(probe, it) == line }
        val row = top + 40
        val left = (0 until tab.width / 2).first { c(it, row) == line }
        val right = (tab.width - 1 downTo tab.width / 2).first { c(it, row) == line }
        return framed(scaled(tab.getSubimage(left, top, right - left + 1, bottom - top + 1)), Palette.PANEL)
    }

    /**
     * 2.0.0: the timeline zoom. The Points timeline of [TimelinePreviewSample] in the fit view, and a magnifier that
     * shows 10 min around the playhead from the zoomed-in view, with its points and their numbers.
     */
    fun zoomLens(): BufferedImage {
        val inner = WIDTH - 2 * PAD
        val sample = TimelinePreviewSample()
        val timeline = sample.timeline().apply { setSize(inner, preferredSize.height) }
        val fit = TimelinePreviewSample.render(timeline, scale.toDouble())
        timeline.showSourceRangeForTest(sample.timeMs - 300_000, sample.timeMs + 300_000)
        val zoom = TimelinePreviewSample.render(timeline, scale.toDouble())
        val strip = framed(fit, Palette.PANEL)
        val image = BufferedImage(WIDTH * scale, 196 * scale, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.scale(scale.toDouble(), scale.toDouble())
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.color = BACKGROUND
        g.fillRect(0, 0, WIDTH, 196)
        drawPixels(g, strip, 0.0, 0.0)
        // The lens: center (338, 92), radius 62, a ring of 4 px, a soft shadow under it and a handle at the lower right
        val cx = 338.0
        val cy = 92.0
        val r = 62.0
        for (i in 16 downTo 1) {
            g.color = Color(0, 0, 0, 12)
            g.fill(Ellipse2D.Double(cx - r - i, cy + 10 - r - i, 2 * (r + i), 2 * (r + i)))
        }
        g.color = Palette.DEFAULT_ACCENT
        g.stroke = BasicStroke(9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(Line2D.Double(384.0, 140.0, 414.0, 172.0))
        val lens = Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r)
        g.color = Palette.PANEL
        g.fill(lens)
        val saved = g.clip
        g.clip(lens)
        // The zoomed-in view, placed so that the playhead and the points #30 to #32 are in the lens
        drawPixels(g, zoom, 5.0, 18.0)
        g.clip = saved
        g.color = Palette.DEFAULT_ACCENT
        g.stroke = BasicStroke(4f)
        g.draw(Ellipse2D.Double(cx - r - 2, cy - r - 2, 2 * r + 4, 2 * r + 4))
        g.dispose()
        return image
    }

    /** [image] scaled down to the inner width of the popup images, with area averaging for small text. */
    private fun scaled(image: BufferedImage): BufferedImage {
        val inner = (WIDTH - 2 * PAD) * scale
        val height = image.height * inner / image.width
        val out = BufferedImage(inner, height, BufferedImage.TYPE_INT_ARGB)
        out.createGraphics().apply {
            drawImage(image.getScaledInstance(inner, height, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null)
            dispose()
        }
        return out
    }

    private fun sampleContent() = StatsCard.content(
        sampleReport(),
        StatsSettingsV1(
            videoStats = listOf("rating_overall", "rating_serve", "rating_return", "rating_pressure"),
            cardGroupTitles = false,
        ),
    )

    /** A close basic match with a server mark on the first point. Edvard wins about 53% of the points. */
    private fun sampleReport(): StatsReport {
        val random = Random(SEED)
        val points = (1..240).map { PointV1(id = "p$it", startMs = it * 20_000, endMs = it * 20_000 + 6_000) }
        val outcomes = points.associate { it.id to if (random.nextDouble() < 0.53) Outcome.P1 else Outcome.P2 }
        val score = ScoreV1(
            player1Name = "Edvard", player2Name = "Dima", player2ColorHex = "#FF3B3B",
            outcomes = outcomes, serverMarks = mapOf("p1" to Outcome.P1),
        )
        return StatsReport.build(EdlV1(points = points), score)
    }

    var SEED = System.getProperty("seed")?.toInt() ?: 34

    /** [content] in a rounded frame with a line, on the background of the popup. */
    private fun framed(content: BufferedImage, fill: Color, padding: Int = 0): BufferedImage {
        // [content] has [scale] pixels for each logical px; the frame is in logical px.
        val boxW = content.width.toDouble() / scale + 2 * padding
        val boxH = content.height.toDouble() / scale + 2 * padding
        val height = kotlin.math.ceil(boxH).toInt() + 2 * PAD
        val image = BufferedImage(WIDTH * scale, height * scale, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.scale(scale.toDouble(), scale.toDouble())
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = BACKGROUND
        g.fillRect(0, 0, WIDTH, height)
        val x = (WIDTH - boxW) / 2.0
        val shape = RoundRectangle2D.Double(x, PAD.toDouble(), boxW, boxH, 12.0, 12.0)
        g.color = fill
        g.fill(shape)
        val saved = g.clip
        g.clip(shape)
        drawPixels(g, content, kotlin.math.floor((x + padding) * scale) / scale, (PAD + padding).toDouble())
        g.clip = saved
        g.color = FRAME_LINE
        g.draw(shape)
        g.dispose()
        return image
    }

    /** [image] at the logical place ([x], [y]) of [g], which has the transform scale [scale]: 1:1 in pixels. */
    private fun drawPixels(g: Graphics2D, image: BufferedImage, x: Double, y: Double) {
        val s = 1.0 / scale
        g.drawImage(image, java.awt.geom.AffineTransform(s, 0.0, 0.0, s, x, y), null)
    }

    /** [area] of [component] (logical px) as an image with [scale] pixels for each logical px. */
    private fun paint(component: JComponent, area: Rectangle): BufferedImage {
        val image = BufferedImage(area.width * scale, area.height * scale, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics() as Graphics2D
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB)
        g.scale(scale.toDouble(), scale.toDouble())
        g.translate(-area.x, -area.y)
        component.printAll(g)
        g.dispose()
        return image
    }

    private fun layoutAll(container: Container) {
        container.doLayout()
        container.components.filterIsInstance<Container>().forEach(::layoutAll)
    }

    private fun find(root: Container, name: String): Component =
        root.components.firstNotNullOfOrNull { child ->
            if (child.name == name) child else (child as? Container)?.let { runCatching { find(it, name) }.getOrNull() }
        } ?: error("No component $name")

    @Suppress("unused")
    private fun owner(): Window? = null
}
