package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.File

/**
 * The lab check of the serve step (E468, E470): the step of the app on the rows of a lab rally curve.
 * Arguments: video, prob.npy (the lab rally probability of each second) or a result JSON of the app (its rows: the
 * user's Set 2 and Set 3, 2026-12-18), output JSON, "singles" or "doubles" (the
 * format of the settings; the people vote is only reported, E493),
 * the court corners JSON ([[x, y] x 4] in the pixels of the 1920 px frame, or "-"), t0, t1 (the rows that end after
 * t0 and start before t1, as the lab eval span), the model folder.
 * Doubles: the court of each row comes from the court detection (E472); the court corners file is then only a start
 * court for a file where the detection finds none.
 * Output: the rows, the serve and the court of each row, the removed rows, the people of each picture, the seconds and
 * the pictures.
 */
fun main(args: Array<String>) {
    val video = File(args[0])
    val out = File(args[2])
    val doubles = args[3] == "doubles"
    val mapper = ObjectMapper()
    val court = args[4].takeIf { it != "-" }?.let { f ->
        RoughCourt(mapper.readTree(File(f)).map { c -> doubleArrayOf(c[0].asDouble(), c[1].asDouble()) }, RoughServe.DOUBLES_CORNERS)
    }
    val t0 = args[5].toDouble()
    val t1 = args[6].toDouble()
    val models = File(args[7])
    val layout = ApplicationLayout.current()
    val t = System.nanoTime()
    val media = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable)
    val probe = media.probe(video)
    val all = if (args[1].endsWith(".json")) {
        mapper.readTree(File(args[1]))["rallies"].map { RoughRows.Row(it["start"].asDouble(), it["end"].asDouble(), it["prob"]?.asDouble() ?: 1.0) }
    } else {
        RoughRows.rows(Npy.read1(File(args[1])))
    }
    val rows = all.filter { it.end > t0 && it.start < t1 }
    val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
    val pics = LinkedHashMap<Int, List<List<Float>>>()
    val tStep = System.nanoTime()
    val r = RoughServeStage(layout.ffmpegExecutable, layout.ffprobeExecutable, models, threads).run(
        rows, listOf(RoughServeStage.FileRef(video, 0.0, probe.seconds, probe)), doubles, court,
        progress = { p -> if ((p * 100).toInt() % 10 == 0) println("serve %.0f %%".format(java.util.Locale.ROOT, p * 100)) },
        people = { _, pic, ppl -> pics[pic] = ppl.map { p -> listOf(p.x1, p.y1, p.x2, p.y2, p.score) + p.kp.toList() } },
    )
    val stepS = (System.nanoTime() - tStep) / 1e9
    val json = linkedMapOf(
        "video" to video.absolutePath,
        "threads" to threads,
        "rows" to rows.mapIndexed { i, row ->
            val s = r.serves[i]
            mapOf("start" to row.start, "end" to row.end, "near" to s.near, "side" to s.side, "spotX" to s.spotX, "removed" to (i in r.removed),
                "court" to r.courts.getOrNull(i)?.toList())
        },
        "format" to OnnxRoughRunner.formatJson(doubles, r),
        "pictures" to r.pictures,
        "stepSeconds" to stepS,
        "courtSeconds" to r.courtSeconds,
        "probeSeconds" to (tStep - t) / 1e9,
        "peakJvmBytes" to java.lang.management.ManagementFactory.getMemoryPoolMXBeans().sumOf { it.peakUsage?.used ?: 0L },
        "pictureTimes" to pics.keys.associate { it.toString() to probe.pictureTimes[it] },
        "people" to pics.mapKeys { it.key.toString() },
    )
    mapper.writerWithDefaultPrettyPrinter().writeValue(out, json)
    println("rows ${rows.size}, pictures ${r.pictures}, removed ${r.removed.size}, step %.1f s".format(java.util.Locale.ROOT, stepS))
}
