package org.litvin.media.mpv

import org.litvin.ApplicationLayout
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * Manual check (not a unit test): the preview shows the correct picture of a video at a time.
 *
 * For some times in each video, it reads the picture with the mpv frame reader, and it decodes all pictures near this
 * time with ffmpeg. ffmpeg starts some seconds before, so that it has all pictures also for a file with no index
 * (MTS). The most similar picture tells the time that the preview shows. A difference of more than one picture is a
 * fault.
 *
 * Arguments: the video files. Set FFMPEG_PATH as for the app.
 */
fun main(args: Array<String>) {
    val faults = args.sumOf { PreviewTimeCheck.check(File(it)) }
    println(if (faults == 0) "ALL TIMES ARE CORRECT" else "$faults WRONG TIMES")
    exitProcess(if (faults == 0) 0 else 1)
}

private object PreviewTimeCheck {
    private const val WIDTH = 160
    private const val HEIGHT = 90
    private const val LEAD_S = 4.0
    private const val NEAR_S = 1.5
    private val PICTURE_TIME = Regex("""Parsed_showinfo.* pts_time:\s*(-?[\d.]+)""")

    fun check(video: File): Int {
        val seconds = run(ApplicationLayout.current().ffprobeExecutable, "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", video.path)
            .first.toString(Charsets.UTF_8).trim().lines().first().toDouble()
        var faults = 0
        println("${video.name}, %.1f s".format(Locale.US, seconds))
        MpvFrameReader().use { reader ->
            for (part in listOf(0.1, 0.33, 0.47, 0.61, 0.83)) {
                val at = Math.round(seconds * part * 1000)
                val shown = reader.read(video.path, at, "scale=$WIDTH:$HEIGHT,format=gray")
                if (shown == null) {
                    println("  at $at ms: NO PICTURE")
                    faults++
                    continue
                }
                val gray = IntArray(WIDTH * HEIGHT) { shown.getRGB(it % WIDTH, it / WIDTH) and 0xFF }
                val pictures = picturesNear(video, at / 1000.0)
                val expected = pictures.indexOfFirst { it.first >= at / 1000.0 - 0.0005 }
                val actual = pictures.indices.minBy { i -> difference(gray, pictures[i].second) }
                val ok = abs(actual - expected) <= 1
                if (!ok) faults++
                println(
                    "  at %d ms: shows %.3f, expected %.3f, difference %.2f %s".format(
                        Locale.US, at, pictures[actual].first, pictures.getOrNull(expected)?.first ?: -1.0,
                        difference(gray, pictures[actual].second), if (ok) "" else "WRONG",
                    )
                )
            }
        }
        return faults
    }

    /** The pictures near [at] with their times in seconds. */
    private fun picturesNear(video: File, at: Double): List<Pair<Double, ByteArray>> {
        val from = (at - LEAD_S).coerceAtLeast(0.0)
        val (bytes, log) = run(
            ApplicationLayout.current().ffmpegExecutable, "-hide_banner", "-nostats", "-ss", from.toString(),
            "-t", (at - from + NEAR_S).toString(), "-i", video.path, "-an", "-fps_mode", "passthrough",
            "-vf", "scale=$WIDTH:$HEIGHT,format=gray,showinfo", "-f", "rawvideo", "-",
        )
        val times = PICTURE_TIME.findAll(log).map { from + it.groupValues[1].toDouble() }.toList()
        val size = WIDTH * HEIGHT
        return times.mapIndexed { i, time -> time to bytes.copyOfRange(i * size, (i + 1) * size) }.filter { it.first >= at - NEAR_S }
    }

    private fun difference(a: IntArray, b: ByteArray): Double =
        a.indices.sumOf { abs(a[it] - (b[it].toInt() and 0xFF)) }.toDouble() / a.size

    private fun run(vararg command: String): Pair<ByteArray, String> {
        val process = ProcessBuilder(*command).start()
        var log = ""
        val reader = Thread { log = process.errorStream.bufferedReader().readText() }.apply { start() }
        val bytes = process.inputStream.readBytes()
        reader.join()
        check(process.waitFor() == 0) { log.takeLast(500) }
        return bytes to log
    }
}
