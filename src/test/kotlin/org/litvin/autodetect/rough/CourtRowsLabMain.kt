package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.File

/**
 * S5 lab check (the user's Set 2 and Set 3, 2026-12-18): the court track of the doubles serve step (plan (b)) on the row
 * starts of a result JSON of the app, with the debug log of [CourtTrack]: the start court ([CourtTrack.startAt]) and the
 * fit of each row ([CourtTrack.rowAt]), as [RoughServeStage.run] does it for one file.
 * Usage: CourtRowsLabMain <video> <result JSON, or a lab prob.npy> <output JSON>. Output: the log lines and, for each row, its second, ok,
 * how, check cost and corners (the service-line corners, [CourtDetect.COURT4] order, 1920 px frame).
 */
object CourtRowsLabMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val mapper = ObjectMapper()
        val starts = if (args[1].endsWith(".npy")) RoughRows.rows(Npy.read1(File(args[1]))).map { it.start }
            else mapper.readTree(File(args[1]))["rallies"].map { it["start"].asDouble() }
        val layout = ApplicationLayout.current()
        val media = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable)
        val probe = media.probe(video)
        val k = probe.pictureOfSecond()
        val t0 = media.startTime(video)
        val (w, h) = RoughMedia.frameSize(probe)
        fun picture(s: Int): ByteArray? =
            if (s !in k.indices) null else media.framesAt(video, probe, doubleArrayOf(probe.pictureTimes[k[s]]), !probe.fps1, t0).firstOrNull()
        val log = ArrayList<String>()
        val det = CourtDetect(w, h)
        det.log = { line -> log.add("detect: $line"); println("detect: $line") }
        val track = CourtTrack(det, minOf(probe.seconds, k.size)) { s -> picture(s) }
        track.log = { line -> log.add(line); println(line) }
        val seconds = starts.map { Math.round(it).toInt() }
        val started = track.startAt(seconds, null)
        val rows = seconds.map { a ->
            val win = track.rowAt(a, a + 1, picture(a))
            mapOf("second" to a, "ok" to win.ok, "how" to win.how, "cost" to win.cost, "corners" to win.corners.toList())
        }
        mapper.writerWithDefaultPrettyPrinter().writeValue(File(args[2]), mapOf("started" to started, "log" to log, "rows" to rows))
        println("rows ${rows.size}, ok ${rows.count { it["ok"] == true }}")
    }
}
