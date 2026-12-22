package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.File

/**
 * S5 lab check of [RoughDeepSearch] (B-83, 2026-12-22): the app class on the gaps of a lab run, for the comparison with
 * the lab dumps (ws/s5/a_cov: dense_trk6_* and dense_cf_ps6_*: the people of each picture, the tosses, the finds).
 * Arguments: the video, the gaps JSON ({"rows": [{"t0": .., "t1": ..}]}, seconds of the file), the rows JSON (the serve
 * rows as serve_m1220.json or a_wrist/replay_<m>.json: start, end, near, side, court), "singles" or "doubles", the output
 * JSON, the model folder, the most gaps (optional), the folder of the saved parts (optional).
 * Output: the people of each picture ("trigger" and "dense": time, near and far as x1, y1, x2, y2, score, 17 x (x, y,
 * conf); a missing player as an empty list), the finds, the dropped tosses, the counts and the wall time.
 */
object DeepSearchLabMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val mapper = ObjectMapper()
        val gapRows = mapper.readTree(File(args[1]))["rows"].toList()
        val rowsJson = mapper.readTree(File(args[2]))["rows"].toList()
        val doubles = args[3] == "doubles"
        val out = File(args[4])
        val models = File(args[5])
        val most = args.getOrNull(6)?.toInt() ?: Int.MAX_VALUE
        // the folder of the saved parts (optional; the resume check)
        val resume = args.getOrNull(7)?.let { File(it) }
        val layout = ApplicationLayout.current()
        val media = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable)
        val probe = media.probe(video)
        val file = RoughServeStage.FileRef(video, 0.0, probe.seconds, probe)
        val rows = rowsJson.map { RoughRows.Row(it["start"].asDouble(), it["end"].asDouble() + RoughRows.END_SHIFT_S, 0.0) }
        val serves = rowsJson.map { r ->
            RoughServe.Serve(r["near"]?.takeIf { !it.isNull }?.asBoolean(), r["side"]?.takeIf { !it.isNull }?.asText())
        }
        val courts = rowsJson.map { r -> r["court"]?.takeIf { it.isArray }?.map { it.asDouble() }?.toDoubleArray() }
        val removed = rowsJson.indices.filter { rowsJson[it]["removed"]?.asBoolean() == true }.toSet()
        val input = RoughDeepSearch.Input(listOf(file), rows, RoughServeStage.Output(serves, removed, 0, courts, doubles = doubles), emptyList(), doubles)
        val gaps = gapRows.take(most).map { RoughDeepSearch.Gap(0, it["t0"].asDouble(), it["t1"].asDouble()) }
        val trigger = ArrayList<List<Any>>()
        val dense = ArrayList<List<Any>>()
        fun personRow(p: RoughPose.Person?): List<Float> = if (p == null) emptyList() else listOf(p.x1, p.y1, p.x2, p.y2, p.score) + p.kp.toList()
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        // the memory: the committed memory of the process (Windows: the private bytes) at each picture, as ServeProfileMain
        val os = java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
        var peakCommitted = 0L
        val o = RoughDeepSearch(layout.ffmpegExecutable, layout.ffprobeExecutable, models, threads).runGaps(input, gaps, resume = resume, key = "lab",
            progress = { p -> System.err.print("\rprogress %.3f".format(java.util.Locale.ROOT, p)) },
            people = { part, _, t, n, f ->
                peakCommitted = maxOf(peakCommitted, os.committedVirtualMemorySize)
                (if (part == "trigger") trigger else dense).add(listOf(t, personRow(n), personRow(f)))
            })
        System.err.println()
        val heapPeak = java.lang.management.ManagementFactory.getMemoryPoolMXBeans().filter { it.type == java.lang.management.MemoryType.HEAP }
            .sumOf { it.peakUsage?.used ?: 0L }
        println("heap peak %.0f MB, max %.0f MB, process committed peak %.0f MB".format(java.util.Locale.ROOT,
            heapPeak / 1048576.0, Runtime.getRuntime().maxMemory() / 1048576.0, peakCommitted / 1048576.0))
        mapper.writeValue(out, mapOf(
            "video" to video.absolutePath, "doubles" to doubles, "threads" to threads, "wallS" to o.seconds, "triggerS" to o.triggerSeconds, "denseS" to o.denseSeconds, "gaps" to o.gaps,
            "gapSeconds" to o.gapSeconds, "groups" to o.groups, "pictures" to o.pictures, "detectorCalls" to o.detectorCalls,
            "finds" to o.finds.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "sure" to it.sure, "g0" to it.groupStart, "g1" to it.groupEnd) },
            "dropped" to o.dropped.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "why" to it.why.name) },
            "trigger" to trigger, "dense" to dense))
        println("gaps ${o.gaps} (%.0f s), groups ${o.groups}, finds ${o.finds.size}, dropped ${o.dropped.size}, pictures ${o.pictures}, detector calls ${o.detectorCalls}, wall %.1f s (trigger %.1f s, dense %.1f s)"
            .format(java.util.Locale.ROOT, o.gapSeconds, o.seconds, o.triggerSeconds, o.denseSeconds))
    }
}
