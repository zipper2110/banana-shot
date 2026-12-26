package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.File
import kotlin.math.abs

/**
 * Lab check (2026-12-27): the court scan of the place rule ([CourtTrack.scan]) at given moments of a video.
 * Usage: CourtScanLabMain <video> <input JSON> <output JSON>. Input: a list of [second, 8 corners of the start court].
 * Output: for each one [second of the picture, corners or null, ms of the fit, clear].
 */
object CourtScanLabMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val mapper = ObjectMapper()
        val layout = ApplicationLayout.current()
        val media = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable)
        val probe = media.probe(video)
        val start = media.startTime(video)
        val (w, h) = RoughMedia.frameSize(probe)
        val track = CourtTrack(CourtDetect(w, h), 0) { null }
        val out = mapper.readTree(File(args[1])).map { x ->
            val t = probe.frameTimes.minBy { abs(it - x[0].asDouble()) }
            val img = media.framesAt(video, probe, doubleArrayOf(t), false, start).firstOrNull()
            val t0 = System.nanoTime()
            val c = img?.let { track.scan(it, DoubleArray(8) { i -> x[1][i].asDouble() }) }
            listOf(t, c?.corners?.toList(), (System.nanoTime() - t0) / 1e6, c?.clear)
        }
        mapper.writeValue(File(args[2]), out)
        println("scans ${out.size}, trusted ${out.count { it[1] != null }}, clear ${out.count { it[3] == true }}")
    }
}
