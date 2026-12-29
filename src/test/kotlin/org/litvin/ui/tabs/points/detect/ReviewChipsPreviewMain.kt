package org.litvin.ui.tabs.points.detect

import org.litvin.OverlaySpan
import org.litvin.ScoreboardComponent
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardLayouts
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.shared.util.BundledFonts
import java.awt.geom.Rectangle2D
import java.io.File

/**
 * S2 (the user, 2026-12-18): the chips of the review over a real video frame with the scoreboard, drawn by libass
 * (FFmpeg), as mpv draws the review overlay. For each corner of the board it writes "before" (the chips at the top
 * right, as before the rule) and "after" (the chips away from the board, [ReviewChipsAss.place] with the box of the
 * board). The frame is 960 x 540, about the size of the video in the review; the chips have the scale 1.
 *
 * Usage: ReviewChipsPreviewMain <video> <time in s> <out folder>. Set `-Dbananashot.appDataDir` to a work folder: the
 * bundled fonts go there.
 */
object ReviewChipsPreviewMain {
    private const val WIDTH = 960
    private const val HEIGHT = 540

    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val seconds = args[1]
        val out = File(args[2]).apply { mkdirs() }
        val fonts = BundledFonts.directoryOrNull()
        val chips = listOf(VideoChip("Point 1 of 146", VideoChip.Kind.POINT), VideoChip("Deuce side", VideoChip.Kind.SIDE))
        val display = ScoreboardComponent.display(
            OverlaySpan(startMs = 0L, endMs = 1L, text = "", p1Name = "Adriano", p2Name = "Matias", p1Pts = 1, p2Pts = 2,
                gamesP1 = 1, gamesP2 = 0, server = 1),
        )
        val area = Rectangle2D.Double(0.0, 0.0, WIDTH.toDouble(), HEIGHT.toDouble())
        for (corner in listOf(ScoreboardPosition.TOP_LEFT, ScoreboardPosition.TOP_RIGHT)) {
            val settings = ScoreboardSettingsV1(position = corner)
            val scene = ScoreboardLayouts.scene(display, settings)
            val at = ScoreboardAss.place(scene, settings, area.x, area.y, area.width, area.height)
            val board = Rectangle2D.Double(at.x, at.y, scene.width * at.scale, scene.height * at.scale)
            for ((name, avoid) in listOf("before" to null, "after" to board)) {
                val events = ScoreboardAss.events(scene, at) + ReviewChipsAss.events(chips, area, 1.0, avoid)
                val ass = File(out, "chips-${corner.name.lowercase()}-$name.ass")
                ass.writeText(buildString {
                    appendLine("[Script Info]")
                    appendLine("ScriptType: v4.00+")
                    appendLine("PlayResX: $WIDTH")
                    appendLine("PlayResY: $HEIGHT")
                    appendLine("ScaledBorderAndShadow: yes")
                    appendLine("YCbCr Matrix: None")
                    appendLine()
                    appendLine("[V4+ Styles]")
                    appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
                    appendLine("Style: Default,Arial,20,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,0,0,7,0,0,0,0")
                    appendLine()
                    appendLine("[Events]")
                    appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
                    events.forEachIndexed { layer, text -> appendLine("Dialogue: $layer,0:00:00.00,0:00:10.00,Default,,0,0,0,,$text") }
                }, Charsets.UTF_8)
                val png = File(out, "chips-${corner.name.lowercase()}-$name.png")
                val filter = "scale=$WIDTH:$HEIGHT,ass=${ass.name}" + (fonts?.let { ":fontsdir='${escape(it)}'" } ?: "")
                val code = ProcessBuilder("ffmpeg", "-v", "error", "-y", "-ss", seconds, "-i", video.absolutePath, "-frames:v", "1", "-vf", filter, png.name)
                    .directory(out).inheritIO().start().waitFor()
                println("${if (code == 0) "OK  " else "FAIL"} ${png.absolutePath}")
            }
        }
    }

    private fun escape(file: File) = file.absolutePath.replace('\\', '/').replace(":", "\\:")
}
