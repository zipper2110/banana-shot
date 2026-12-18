package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.File

/**
 * The lab replay of the serve rule (S5, 2026-12-18): the rule of the app ([RoughServe.doubles] or [RoughServe.singles],
 * then [RoughServe.faultRows]) on the people and the courts that a [ServeLabMain] run saved. The pose models are
 * pinned, so the replay gives the reads of a new run in seconds, with no pose step.
 * Arguments: the video (only for the probe: the picture of each second), the input JSON of ServeLabMain, the output
 * JSON, "singles" or "doubles". Output: the rows in the format of ServeLabMain (no people).
 */
object ServeReplayLabMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val mapper = ObjectMapper()
        val json = mapper.readTree(File(args[1]))
        val doubles = args[3] == "doubles"
        val layout = ApplicationLayout.current()
        val probe = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable).probe(File(args[0]))
        val k = probe.pictureOfSecond()
        val people = json["people"].properties().associate { (key, v) ->
            key.toInt() to v.map { p ->
                val f = FloatArray(p.size()) { p[it].floatValue() }
                RoughPose.Person(f[0], f[1], f[2], f[3], f[4], f.copyOfRange(5, f.size))
            }
        }
        val (w, h) = RoughMedia.frameSize(probe)
        val rows = json["rows"].toList()
        val serves = rows.map { r ->
            val a = Math.round(r["start"].asDouble()).toInt()
            val frames = RoughServe.WINDOW.map { a + it }.filter { it in 0 until k.size }
                .mapNotNull { s -> people[k[s]]?.let { RoughServe.Frame(s - a, it) } }
            if (!doubles) return@map RoughServe.singles(frames, w, h)
            val c = r["court"]?.takeIf { it.isArray }?.let { c -> DoubleArray(c.size()) { c[it].asDouble() } }
                ?: return@map RoughServe.Serve(null, null)
            RoughServe.doubles(frames, RoughServe.courtMap(
                listOf(doubleArrayOf(c[0], c[1]), doubleArrayOf(c[2], c[3]), doubleArrayOf(c[6], c[7]), doubleArrayOf(c[4], c[5])),
                RoughServe.SERVICE_CORNERS))
        }
        val removed = RoughServe.faultRows(rows.map { it["start"].asDouble() }.toDoubleArray(),
            rows.map { it["end"].asDouble() }.toDoubleArray(), serves, doubles)
        val out = linkedMapOf(
            "video" to File(args[0]).absolutePath,
            "replayOf" to File(args[1]).absolutePath,
            "rows" to rows.mapIndexed { i, r ->
                val s = serves[i]
                mapOf("start" to r["start"].asDouble(), "end" to r["end"].asDouble(), "near" to s.near, "side" to s.side,
                    "spotX" to s.spotX, "removed" to (i in removed), "court" to r["court"]?.takeIf { it.isArray }?.map { it.asDouble() })
            },
        )
        mapper.writerWithDefaultPrettyPrinter().writeValue(File(args[2]), out)
        println("rows ${rows.size}, sure ${serves.count { it.near != null && it.side != null }}, removed ${removed.size}")
    }
}
