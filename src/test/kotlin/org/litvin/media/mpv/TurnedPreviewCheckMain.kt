package org.litvin.media.mpv

import org.litvin.ApplicationLayout
import org.litvin.ExportPresetsIO
import org.litvin.FFmpegCommandBuilder
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.export.ExportResolutionProbe
import org.litvin.export.ExportSourceProbe
import org.litvin.media.ReplayView
import org.litvin.points.PointV1
import org.litvin.points.ReplayZoom
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.system.exitProcess

/**
 * Manual check (not a unit test): the preview, the export and the thumbnails of a video with a rotation tag.
 *
 * It makes clips that look the same to the user: one with no tag, and one for each tag (180, 90, 270) with a stored
 * picture that is turned back. For each crop and zoom, the export of the clip with no tag is the reference. The
 * preview (the real player, in a window that is never visible), the export and the thumbnail of the clip with the tag
 * must show the same part. The sizes for the export come from the probe of the app.
 *
 * Give a work folder with -Dbananashot.appDataDir: the player writes its shader file there, and must not replace the
 * file of the installed app. Argument: the output folder. It gets one PNG for each picture and `sheet.png`.
 */
fun main(args: Array<String>) {
    val out = File(args[0]).apply { mkdirs() }
    check(System.getProperty("bananashot.appDataDir") != null) { "set -Dbananashot.appDataDir to a work folder" }
    val check = TurnedPreviewCheck(out)
    val ok = try {
        check.run()
    } catch (t: Throwable) {
        t.printStackTrace()
        false
    }
    println(if (ok) "ALL THE SAME" else "DIFFERENT")
    exitProcess(if (ok) 0 else 1)
}

private class TurnedPreviewCheck(private val out: File) {
    private class Case(val name: String, val adjustments: AdjustmentsV1, val zoom: ReplayZoom? = null)

    private val cases = listOf(
        Case("plain", AdjustmentsV1()),
        Case("crop", AdjustmentsV1(zoom = 2.0f, panX = -0.8f, panY = -0.6f)),
        Case("zoom", AdjustmentsV1(), ReplayZoom(0.05, 0.1, 0.4)),
        Case("rotate-crop-zoom", AdjustmentsV1(rotationDeg = 7.5f, zoom = 1.4f, panX = -0.3f, panY = 0.6f), ReplayZoom(0.5, 0.05, 0.45)),
    )

    fun run(): Boolean {
        val rows = mutableListOf<Pair<String, List<BufferedImage?>>>()
        var ok = true
        for ((width, height, tags) in listOf(Triple(1280, 720, listOf(0, 180)), Triple(720, 1280, listOf(90, 270)))) {
            val upright = clip(width, height, 0)
            for (tag in tags) {
                val video = if (tag == 0) upright else clip(width, height, tag)
                val previews = previews(video, tag)
                cases.forEachIndexed { i, case ->
                    val reference = export(upright, case, "reference-${width}x$height-${case.name}")
                    val export = runCatching { export(video, case, "export-$tag-${case.name}") }.onFailure {
                        println("tag $tag, ${case.name}: THE EXPORT FAILED: ${it.message?.lines()?.firstOrNull { line -> "Invalid" in line }}")
                        ok = false
                    }.getOrNull()
                    val thumbnail = if (case.zoom == null) thumbnail(video, case, "thumb-$tag-${case.name}") else null
                    val pictures = listOf("preview" to previews[i], "export" to export, "thumbnail" to thumbnail)
                    val line = pictures.mapNotNull { (what, picture) ->
                        picture ?: return@mapNotNull null
                        val difference = difference(reference, picture)
                        val shape = abs(picture.width.toDouble() / picture.height * reference.height / reference.width - 1) < 0.02
                        if (difference > LIMIT || !shape) ok = false
                        "$what ${"%.1f".format(difference)} (${picture.width}x${picture.height})" +
                            if (difference > LIMIT || !shape) " WRONG" else ""
                    }
                    println("tag $tag, ${case.name}: ${line.joinToString(", ")}")
                    rows += "tag $tag, ${case.name}" to listOf(reference, previews[i], export, thumbnail)
                }
            }
        }
        sheet(rows)
        return ok
    }

    /** A clip that shows the pattern of [width] x [height] upright, with a stored picture that is turned back by [tag]. */
    private fun clip(width: Int, height: Int, tag: Int): File {
        val png = File(out, "pattern-${width}x$height.png")
        ImageIO.write(pattern(width, height), "png", png)
        val stored = File(out, "stored-${width}x$height-$tag.mp4")
        val back = mapOf(0 to "null", 180 to "hflip,vflip", 90 to "transpose=2", 270 to "transpose=1").getValue(tag)
        ffmpeg(
            "-loop", "1", "-i", png.path, "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo", "-t", "3", "-r", "30",
            "-vf", "$back,scale=out_color_matrix=bt709:out_range=tv,format=yuv420p", "-c:v", "libx264", "-crf", "12",
            "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-c:a", "aac", stored.path,
        )
        if (tag == 0) return stored
        val tagged = File(out, "clip-${width}x$height-$tag.mp4")
        ffmpeg("-display_rotation:v:0", (-tag).toString(), "-i", stored.path, "-c", "copy", tagged.path)
        return tagged
    }

    /** A different color in each corner, and a number in each cell, so that each part of the picture is different. */
    private fun pattern(width: Int, height: Int) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).also { image ->
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val cell = 80
        for (y in 0 until height / cell) for (x in 0 until width / cell) {
            val left = x < width / cell / 2
            val top = y < height / cell / 2
            val base = if (top) (if (left) Color(200, 40, 40) else Color(40, 160, 40)) else (if (left) Color(40, 70, 200) else Color(200, 180, 40))
            g.color = if ((x + y) % 2 == 0) base else base.darker()
            g.fillRect(x * cell, y * cell, cell, cell)
            g.color = Color.WHITE
            g.font = Font("Segoe UI", Font.BOLD, 28)
            g.drawString("$x.$y", x * cell + 12, y * cell + 50)
        }
        g.dispose()
    }

    private fun previews(video: File, tag: Int): List<BufferedImage> {
        val player = MpvSwingMediaPlayerAdapter()
        val ready = CountDownLatch(1)
        player.onReady = { ready.countDown() }
        lateinit var frame: JFrame
        SwingUtilities.invokeAndWait {
            frame = JFrame("turned preview check")
            frame.contentPane.add(player.component, BorderLayout.CENTER)
            frame.setSize(660, 700)
            // Native windows with no picture on the screen: the frame never gets visible.
            frame.addNotify()
            layOut(frame)
            player.load(video)
        }
        check(ready.await(20, TimeUnit.SECONDS)) { "mpv did not load $video" }
        Thread.sleep(1000)
        SwingUtilities.invokeAndWait {
            layOut(frame)
            player.seek(1000)
        }
        Thread.sleep(500)
        val size = checkNotNull(player.videoSize())
        println("tag $tag: mpv rotate=${player.debugProperty("video-params/rotate")}, stored ${player.debugProperty("video-params/w")}x" +
            "${player.debugProperty("video-params/h")}, videoSize ${size.width}x${size.height}, hwdec=${player.debugProperty("hwdec-current")}")
        val core = MpvSwingMediaPlayerAdapter::class.java.getDeclaredField("core").apply { isAccessible = true }.get(player) as MpvCore
        return cases.map { case ->
            SwingUtilities.invokeAndWait {
                player.applyPreviewAdjustments(case.adjustments)
                player.setReplayView(case.zoom?.let { ReplayView(it.x, it.y, it.width) })
            }
            Thread.sleep(500)
            // Not "screenshot-to-file": the libmpv of the app has no picture encoder.
            val window = checkNotNull(core.commandResult("screenshot-raw", "window", "bgr0", read = ::toImage))
            ImageIO.write(window, "png", File(out, "window-$tag-${case.name}.png"))
            // The part of the window with the video: mpv fits the turned picture into the window
            val scale = minOf(window.width.toDouble() / size.width, window.height.toDouble() / size.height)
            val w = (size.width * scale).roundToInt()
            val h = (size.height * scale).roundToInt()
            window.getSubimage((window.width - w) / 2, (window.height - h) / 2, w, h)
        }.also {
            SwingUtilities.invokeAndWait {
                player.close()
                frame.dispose()
            }
        }
    }

    /** Gives each part its size: a window that is not visible does not do it for a card that is not visible. */
    private fun layOut(container: java.awt.Container) {
        container.doLayout()
        for (child in container.components) {
            if (child.width <= 1) child.setBounds(0, 0, container.width, container.height)
            if (child is java.awt.Container) layOut(child)
            if (child is java.awt.Canvas) println("canvas ${child.width}x${child.height}, displayable ${child.isDisplayable}")
        }
    }

    /** The bytes B, G, R, 0 of each pixel, as in [MpvFrameReader]. */
    private fun toImage(node: MpvNode): BufferedImage {
        val values = node.map()
        val width = values.getValue("w").long()!!.toInt()
        val height = values.getValue("h").long()!!.toInt()
        val stride = values.getValue("stride").long()!!
        val data = values.getValue("data").bytes()!!
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val pixels = (image.raster.dataBuffer as DataBufferInt).data
        for (row in 0 until height) data.read(row * stride, pixels, row * width, width)
        return image
    }

    private fun export(video: File, case: Case, name: String): BufferedImage {
        val size = checkNotNull(ExportResolutionProbe.probe(video.path, ApplicationLayout.current().ffprobeExecutable))
        // The Export tab sends the stored size as the output size, also with a tag. ffmpeg makes the height from the frame.
        val output = checkNotNull(ExportSourceProbe.probe(video.path, ApplicationLayout.current().ffprobeExecutable).resolution)
        val presets = ExportPresetsIO.load()
        val file = File(out, "$name.mp4")
        val replay = case.zoom?.let {
            FFmpegCommandBuilder.ReplayRender(500, 1500, 1.0, it, zoomIn = false, muted = true, sourceFrameRate = null, sampleRate = 48000)
        }
        val command = FFmpegCommandBuilder.build(
            FFmpegCommandBuilder.BuildParams(
                sourcePath = video.path, outputPath = file.path,
                preset = presets[ExportPresetsIO.defaultBalancedIndex(presets)],
                outWidth = output.width, outHeight = output.height,
                keeps = listOf(PointV1(id = "a", startMs = 500, endMs = 1500)),
                adjustments = case.adjustments, sourceWidth = size.width, sourceHeight = size.height, replay = replay,
            ),
        ).args
        run(listOf(ApplicationLayout.current().ffmpegExecutable, "-y") + command)
        val png = File(out, "$name.png")
        ffmpeg("-ss", "0.5", "-i", file.path, "-vf", "scale=in_color_matrix=bt709:out_range=pc,format=rgb24", "-frames:v", "1", png.path)
        return ImageIO.read(png)
    }

    private fun thumbnail(video: File, case: Case, name: String): BufferedImage? {
        val size = checkNotNull(ExportResolutionProbe.probe(video.path, ApplicationLayout.current().ffprobeExecutable))
        val filters = FFmpegCommandBuilder.stillFrameFilters(
            atMs = 1000, width = 640, adjustments = case.adjustments, sourceWidth = size.width, sourceHeight = size.height, lgpl = true,
        )
        return MpvFrameReader().use { it.read(video.path, 900, filters) }?.also { ImageIO.write(it, "png", File(out, "$name.png")) }
    }

    /** The mean difference in RGB codes, with both pictures in the size of 160 x 160. */
    private fun difference(a: BufferedImage, b: BufferedImage): Double {
        val x = fit(a, 160, 160)
        val y = fit(b, 160, 160)
        var sum = 0L
        for (row in 0 until 160) for (column in 0 until 160) for (shift in listOf(0, 8, 16)) {
            sum += abs(((x.getRGB(column, row) shr shift) and 255) - ((y.getRGB(column, row) shr shift) and 255))
        }
        return sum / (160.0 * 160.0 * 3.0)
    }

    private fun fit(image: BufferedImage, width: Int, height: Int) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).also {
        val g: Graphics2D = it.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(image.getScaledInstance(width, height, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null)
        g.dispose()
    }

    private fun sheet(rows: List<Pair<String, List<BufferedImage?>>>) {
        val cell = 200
        val image = BufferedImage(220 + 4 * (cell + 10), 40 + rows.size * (cell + 10), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.font = Font("Segoe UI", Font.PLAIN, 18)
        listOf("reference", "preview", "export", "thumbnail").forEachIndexed { i, name -> g.drawString(name, 220 + i * (cell + 10), 26) }
        rows.forEachIndexed { r, (name, pictures) ->
            g.drawString(name, 6, 40 + r * (cell + 10) + cell / 2)
            pictures.forEachIndexed { i, picture ->
                picture ?: return@forEachIndexed
                val scale = cell.toDouble() / maxOf(picture.width, picture.height)
                g.drawImage(fit(picture, (picture.width * scale).roundToInt(), (picture.height * scale).roundToInt()), 220 + i * (cell + 10), 40 + r * (cell + 10), null)
            }
        }
        g.dispose()
        ImageIO.write(image, "png", File(out, "sheet.png"))
    }

    private fun ffmpeg(vararg arguments: String) =
        run(listOf(ApplicationLayout.current().ffmpegExecutable, "-y", "-v", "error") + arguments)

    private fun run(command: List<String>) {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "ffmpeg failed: ${command.joinToString(" ")}\n${text.takeLast(2000)}" }
    }

    private companion object {
        /** The scaling of the preview and the encoder change the codes a little. */
        const val LIMIT = 6.0
    }
}
