package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File

/**
 * S5 lab check of the deep search speed-ups (gap program, 2026-12-25): [RoughDeepSearch.runGaps] on the gaps of a match
 * context (ws/s5/a_base/ctx_<m>.json: video, doubles, range, court, the serve rows of a full run), with each player of
 * each picture in the output. The old and the new build run this same class; deep_cmp.py compares the 2 outputs.
 * Arguments: <natives (ffmpeg/bin and models)> <context JSON> <out JSON> [the most gaps, or "-" for all] [steps, for example
 * "1-2-4"] [stop | all] [open | every] (the stepped quick look, [RoughDeepSearch.Steps]; default "1": the method of today).
 * Since 2026-12-26 the removed rows of the context (key "removed") go to the serve output, and each picture record has its
 * step rate and the near and the far wrist height ([RoughServe.wristUp], null: none).
 */
object DeepSpeedCheckMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val natives = File(args[0])
        val mapper = ObjectMapper()
        val j = mapper.readTree(File(args[1]))
        val most = args.getOrNull(3)?.toIntOrNull() ?: Int.MAX_VALUE
        val steps = RoughDeepSearch.Steps.parse(args.getOrNull(4) ?: "1", args.getOrNull(5) != "all", args.getOrNull(6) == "open")
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath
        val video = File(j["video"].asText())
        val probe = RoughMedia(ffmpeg, ffprobe).probe(video)
        val file = RoughServeStage.FileRef(video, 0.0, probe.seconds, probe)
        val rowsJ = j["rows"].toList()
        val rows = rowsJ.map { RoughRows.Row(it["start"].asDouble(), it["end"].asDouble(), 0.0) }
        val serves = rowsJ.map { RoughServe.Serve(it["near"]?.takeIf { n -> !n.isNull }?.asBoolean(), it["side"]?.takeIf { s -> !s.isNull }?.asText()) }
        val court = j["court"]?.takeIf { it.isArray }?.map { it.asDouble() }?.toDoubleArray()
        val doubles = j["doubles"].asBoolean()
        val input = RoughDeepSearch.Input(listOf(file), rows, RoughServeStage.Output(serves,
            rowsJ.indices.filter { rowsJ[it]["removed"]?.asBoolean() == true }.toSet(), 0, rows.map { court }, doubles = doubles),
            emptyList(), doubles, j["range"][0].asDouble()..j["range"][1].asDouble())
        val gaps = RoughDeepSearch.gaps(input).take(most)
        fun person(p: RoughPose.Person?): List<Float> = if (p == null) emptyList() else listOf(p.x1, p.y1, p.x2, p.y2, p.score) + p.kp.toList()
        fun up(p: RoughPose.Person?): Double? = p?.let { RoughServe.wristUp(it) }?.takeIf { !it.isNaN() }
        fun rateOf(part: String): Int = part.removePrefix("trigger").removePrefix("dense").toIntOrNull() ?: 1
        val trigger = ArrayList<List<Any>>()
        val dense = ArrayList<List<Any>>()
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        val o = RoughDeepSearch(ffmpeg, ffprobe, File(natives, "models"), threads).runGaps(input, gaps,
            people = { part, _, t, n, f ->
                (if (part.startsWith("trigger")) trigger else dense).add(listOf(t, person(n), person(f), rateOf(part), up(n) ?: "", up(f) ?: ""))
            }, steps = steps)
        println(RoughDeepSearch.summary(o))
        mapper.writeValue(File(args[2]), linkedMapOf("seconds" to o.seconds, "triggerS" to o.triggerSeconds, "denseS" to o.denseSeconds,
            "gaps" to o.gaps, "gapSeconds" to o.gapSeconds, "groups" to o.groups, "pictures" to o.pictures, "detectorCalls" to o.detectorCalls,
            "finds" to o.finds.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "sure" to it.sure, "g0" to it.groupStart, "g1" to it.groupEnd) },
            "dropped" to o.dropped.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "why" to it.why.name) },
            "steps" to mapOf("rates" to steps.rates, "stop" to steps.stop, "openOnly" to steps.openOnly),
            "open" to o.open,
            "variants" to o.variants.mapValues { (_, v) -> v.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "sure" to it.sure, "g0" to it.groupStart, "g1" to it.groupEnd) } },
            "stepGaps" to o.stepGaps.map { mapOf("rate" to it.rate, "gap" to it.gap, "pictures" to it.pictures, "withPerson" to it.withPerson,
                "calls" to it.calls, "decodeS" to it.decodeSeconds, "modelS" to it.modelSeconds) },
            "looks" to o.looks.map { l -> mapOf("rate" to l.rate, "gap" to l.gap, "g0" to l.start, "g1" to l.end, "skip" to l.skip,
                "toss" to l.toss?.let { mapOf("t" to it.t, "near" to it.near, "side" to it.side) },
                "all" to l.all?.map { listOf(it.t, it.near) }, "calls" to l.calls, "seconds" to l.seconds) },
            "trigger" to trigger, "dense" to dense))
    }
}
