package org.litvin.ui.expiry

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.site.WhatsNewImages
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Theme
import org.litvin.ui.commons.UiKit
import java.awt.Dimension
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import javax.swing.JEditorPane
import javax.swing.SwingUtilities
import javax.swing.text.html.HTMLEditorKit

/**
 * Site task 108: the images of the "What's new" popup on scaled screens. For each screen scale (100, 125, 150 and
 * 200 %) it paints the page with one image in two ways:
 * - `old`: the plain image view of `JEditorPane`, as in the installed apps up to now (no smoothing).
 * - `new`: [SharpImageView] (the popup of this version).
 * and with two images: the 1x image (546 px) and the 2x image (1092 px) of [WhatsNewImages]. The page is 546 logical
 * px wide, as in the popup. It writes `<out>/<image>-<drawing>-<image size>-<scale>.png` at the screen pixels, and
 * `<out>/index.html`, a page that shows them side by side at their true pixels.
 *
 * Run it from the repository root:
 * ```
 * mvn -q test-compile exec:java -Dexec.classpathScope=test -Dapp.mainClass=org.litvin.ui.expiry.WhatsNewSharpnessMainKt -Dexec.args="target/whats-new-sharpness"
 * ```
 * The second argument is the app language (the default is English).
 */
fun main(args: Array<String>) {
    Locale.setDefault(Locale.US)
    val out = File(args.getOrNull(0) ?: "target/whats-new-sharpness").apply { mkdirs() }
    args.getOrNull(1)?.let { code -> I18n.install(Messages.of(requireNotNull(AppLanguage.ofCode(code)) { "Unknown language: $code." })) }
    val scales = listOf(1.0, 1.25, 1.5, 2.0)
    val rows = mutableListOf<String>()
    SwingUtilities.invokeAndWait {
        Theme.start(AppTheme.DARK)
        val sources = listOf("zoom" to { WhatsNewImages.zoomLens() }, "table-tennis" to { WhatsNewImages.tableTennis() })
        for ((name, make) in sources) {
            val files = listOf(1, 2).associateWith { size ->
                WhatsNewImages.scale = size
                File(out, "$name-${size}x-source.png").also { ImageIO.write(make(), "png", it) }
            }
            val logical = ImageIO.read(files.getValue(1)).let { Dimension(it.width, it.height) }
            rows += "<h2>$name</h2>"
            for (scale in scales) {
                val cells = mutableListOf<String>()
                for ((drawing, kit) in listOf<Pair<String, () -> HTMLEditorKit>>("old" to { oldKit() }, "new" to { WhatsNewDialog.pageKit() })) {
                    for (size in listOf(1, 2)) {
                        val image = paint(kit(), files.getValue(size), logical, scale)
                        val file = "$name-$drawing-${size}x-${(scale * 100).toInt()}.png"
                        ImageIO.write(image, "png", File(out, file))
                        cells += cell(file, label(drawing, size))
                    }
                }
                rows += "<h3>${(scale * 100).toInt()} %</h3><div class=\"row\">${cells.joinToString("")}</div>"
            }
        }
    }
    File(out, "index.html").writeText(page(rows))
    println("${File(out, "index.html").path}")
    System.exit(0)
}

/** The kit of the installed apps: the same style sheet, the plain views. */
private fun oldKit(): HTMLEditorKit {
    val sheet = WhatsNewDialog.pageKit().styleSheet
    return object : HTMLEditorKit() {
        override fun getStyleSheet() = sheet
    }
}

/** The page with the image at [logical] size, painted at the screen [scale]. */
private fun paint(kit: HTMLEditorKit, file: File, logical: Dimension, scale: Double): BufferedImage {
    val pane = JEditorPane().apply {
        isEditable = false
        putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true)
        font = UiKit.font(13f)
        background = Palette.BG
        editorKit = kit
        text = "<html><body><img src=\"${file.toURI()}\" width=\"${logical.width}\" height=\"${logical.height}\"></body></html>"
        size = Dimension(WhatsNewDialog.IMAGE_WIDTH, 400)
        size = Dimension(WhatsNewDialog.IMAGE_WIDTH, preferredSize.height)
    }
    // The plain view loads the image in the background: paint until two paints give the same pixels.
    var last: BufferedImage? = null
    repeat(20) {
        val image = BufferedImage((pane.width * scale).toInt(), (pane.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.scale(scale, scale)
        pane.paint(g)
        g.dispose()
        if (last != null && same(last!!, image)) return image
        last = image
        Thread.sleep(150)
    }
    return last!!
}

private fun same(a: BufferedImage, b: BufferedImage): Boolean {
    if (a.width != b.width || a.height != b.height) return false
    for (y in 0 until a.height) for (x in 0 until a.width) if (a.getRGB(x, y) != b.getRGB(x, y)) return false
    return true
}

private fun label(drawing: String, size: Int) = when (drawing to size) {
    "old" to 1 -> "Installed app, 1x image (before)"
    "old" to 2 -> "Installed app, 2x image"
    "new" to 1 -> "New popup, 1x image"
    else -> "New popup, 2x image (after)"
}

private fun cell(file: String, label: String) =
    "<figure><figcaption>$label</figcaption><img class=\"px\" src=\"$file\"><div class=\"lens\" style=\"background-image:url('$file')\"></div></figure>"

private fun page(rows: List<String>) = """
<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>What's new images on scaled screens</title>
<style>
body { background: #15181c; color: #d6dbe1; font: 14px/1.45 "Segoe UI", sans-serif; margin: 24px; }
h1 { font-size: 20px; } h2 { margin-top: 32px; } h3 { margin: 18px 0 6px; color: #a9b98a; }
.row { display: flex; flex-wrap: wrap; gap: 18px; }
figure { margin: 0; } figcaption { color: #9aa3ad; margin-bottom: 4px; }
.lens { width: 360px; height: 180px; margin-top: 6px; image-rendering: pixelated; background-repeat: no-repeat;
  border: 1px solid #2c3138; }
</style></head><body>
<h1>What's new images on scaled screens (site task 108)</h1>
<p>Each image shows at its true screen pixels (the page sets the size for the scale of your screen). The box under
each image shows a part of it 4 times larger, so you can see the pixels.</p>
${rows.joinToString("\n")}
<script>
// One image pixel = one screen pixel. The lens shows the area around the middle of the image, 4 times larger.
for (const img of document.querySelectorAll('img.px')) {
  const set = () => {
    img.style.width = (img.naturalWidth / devicePixelRatio) + 'px';
    const lens = img.nextElementSibling;
    const z = 4 / devicePixelRatio;
    lens.style.backgroundSize = (img.naturalWidth * z) + 'px ' + (img.naturalHeight * z) + 'px';
    const cx = img.naturalWidth * 0.62, cy = img.naturalHeight * 0.45;
    lens.style.backgroundPosition = (180 - cx * z) + 'px ' + (90 - cy * z) + 'px';
  };
  if (img.complete) set(); else img.onload = set;
}
</script>
</body></html>
""".trimIndent()
